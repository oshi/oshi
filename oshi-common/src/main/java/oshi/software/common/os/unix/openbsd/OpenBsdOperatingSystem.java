/*
 * Copyright 2021-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.openbsd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.os.unix.bsd.BsdOperatingSystem;
import oshi.software.common.os.unix.bsd.BsdPsKeyword;
import oshi.software.common.os.unix.bsd.PkgInfoInstalledApps;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.OSProcess;
import oshi.software.os.OSThread;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * Abstract base shared by the OpenBSD OperatingSystem implementations (JNA and FFM). The cross-BSD-common pieces live
 * in {@link BsdOperatingSystem}; this layer adds the OpenBSD {@code ps} process enumeration, the {@code ps -axHo tid}
 * thread count, the text-parsed boot time, and the (non-native) internet protocol stats and network params. The native
 * bits (the {@link OSProcess} and {@code FileSystem} factories, {@code getpid}/{@code getthrid}, and the sysctl version
 * query) are provided by the JNA and FFM subclasses.
 */
@ThreadSafe
public abstract class OpenBsdOperatingSystem extends BsdOperatingSystem {

    // OpenBSD sysctl(2) MIB identifiers (from <sys/sysctl.h>)
    private static final int CTL_KERN = 1;
    private static final int KERN_OSTYPE = 1;
    private static final int KERN_OSRELEASE = 2;
    private static final int KERN_VERSION = 4;

    @Override
    public Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
        return buildFamilyVersionInfo(querySysctl(new int[] { CTL_KERN, KERN_OSTYPE }, "OpenBSD"),
                querySysctl(new int[] { CTL_KERN, KERN_OSRELEASE }, ""),
                querySysctl(new int[] { CTL_KERN, KERN_VERSION }, ""));
    }

    /**
     * Reads a string-valued sysctl by its MIB identifier array.
     *
     * @param mib the sysctl MIB (e.g. {@code {CTL_KERN, KERN_OSTYPE}})
     * @param def the default value if the sysctl can't be read
     * @return the sysctl value, or {@code def}
     */
    protected abstract String querySysctl(int[] mib, String def);

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new OpenBsdInternetProtocolStats();
    }

    @Override
    protected List<OSProcess> getProcessListFromPS(int pid) {
        List<OSProcess> procs = new ArrayList<>();
        // https://man.openbsd.org/ps#KEYWORDS
        // missing are threadCount and kernelTime which is included in cputime
        // Select one process by -p alone: FreeBSD 15 and later list every process matching -a OR -p
        String psCommand = pid < 0 ? "ps -awwxo " + OpenBsdOSProcess.PS_COMMAND_ARGS
                : "ps -wwxo " + OpenBsdOSProcess.PS_COMMAND_ARGS + " -p " + pid;
        List<String> procList = ExecutingCommand.runNative(psCommand);
        if (procList.isEmpty() || procList.size() < 2) {
            return procs;
        }

        // ps has no nlwp column, so one thread listing supplies every process's count; without it, each process would
        // run its own ps to count its threads. A single process runs that query.
        Map<String, Integer> threadCounts = pid < 0 ? countThreadsByPid(ExecutingCommand.runNative("ps -axHo pid"))
                : Collections.emptyMap();
        // remove header row
        procList.remove(0);
        // Fill list
        for (String proc : procList) {
            Map<BsdPsKeyword, String> psMap = ParseUtil.stringToEnumMap(BsdPsKeyword.class,
                    OpenBsdOSProcess.PS_KEYWORDS, proc.trim(), ' ');
            if (pid < 0) {
                putThreadCount(psMap, threadCounts);
            }
            // Check if last (thus all) value populated
            if (psMap.containsKey(BsdPsKeyword.ARGS)) {
                procs.add(createProcess(pid < 0 ? ParseUtil.parseIntOrDefault(psMap.get(BsdPsKeyword.PID), 0) : pid,
                        psMap));
            }
        }
        return procs;
    }

    /**
     * Counts the threads of each process in {@code ps -axHo pid} output, which lists one row per thread.
     * Package-private for testing.
     *
     * @param psThreads the output, header first
     * @return the number of threads of each process ID
     */
    static Map<String, Integer> countThreadsByPid(List<String> psThreads) {
        Map<String, Integer> counts = new HashMap<>();
        for (String line : psThreads.subList(Math.min(1, psThreads.size()), psThreads.size())) {
            String pid = line.trim();
            if (!pid.isEmpty()) {
                counts.merge(pid, 1, Integer::sum);
            }
        }
        return counts;
    }

    /**
     * Supplies a process listing row's thread count, the {@code nlwp} column OpenBSD's {@code ps} lacks, from a thread
     * listing. Package-private for testing.
     * <p>
     * A process missing from the thread listing is a zombie, which has no threads to list, or exited or started between
     * the two listings. The listing's own {@code ps} is always one of them, having exited before the thread listing
     * ran. Each is given one thread rather than a {@code ps} of its own to count them, which finds none and reports one
     * too. An empty thread listing means the command failed, and adds nothing, leaving each process to count its own.
     *
     * @param psMap        the parsed process row
     * @param threadCounts the number of threads of each process ID
     */
    static void putThreadCount(Map<BsdPsKeyword, String> psMap, Map<String, Integer> threadCounts) {
        if (threadCounts.isEmpty()) {
            return;
        }
        Integer threads = threadCounts.get(ParseUtil.getStringValueOrEmpty(psMap.get(BsdPsKeyword.PID)));
        psMap.put(BsdPsKeyword.NLWP, threads == null ? "1" : Integer.toString(threads));
    }

    @Override
    public OSThread getCurrentThread() {
        OSProcess proc = getCurrentProcess();
        final int tid = getThreadId();
        return proc.getThreadDetails().stream().filter(t -> t.getThreadId() == tid).findFirst()
                .orElse(new OpenBsdOSThread(proc.getProcessID(), tid));
    }

    @Override
    public int getThreadCount() {
        // -H "Also display information about kernel visible threads"
        // -k "Also display information about kernel threads"
        // column TID holds thread ID
        List<String> threadList = ExecutingCommand.runNative("ps -axHo tid");
        if (!threadList.isEmpty()) {
            // Subtract 1 for header
            return threadList.size() - 1;
        }
        return 0;
    }

    @Override
    protected long queryBootTime() {
        // Boot time will be the first consecutive string of digits.
        return ParseUtil.parseLongOrDefault(
                ExecutingCommand.getFirstAnswer("sysctl -n kern.boottime").split(",", -1)[0].replaceAll("\\D", ""),
                System.currentTimeMillis() / 1000);
    }

    /**
     * Creates a backend-specific {@link OSProcess} from a parsed {@code ps} row.
     *
     * @param pid   the process ID
     * @param psMap the parsed {@code ps} columns for this process
     * @return a new OSProcess
     */
    protected abstract OSProcess createProcess(int pid, Map<BsdPsKeyword, String> psMap);

    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        return PkgInfoInstalledApps.queryInstalledApps(PkgInfoInstalledApps.OPENBSD_PKG_DB, true);
    }
}
