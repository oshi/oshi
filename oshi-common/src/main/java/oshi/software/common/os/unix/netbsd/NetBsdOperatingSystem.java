/*
 * Copyright 2021-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.os.unix.bsd.BsdOperatingSystem;
import oshi.software.common.os.unix.bsd.BsdPsKeyword;
import oshi.software.common.os.unix.bsd.PkgInfoInstalledApps;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.software.os.OSThread;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.Memoizer;
import oshi.util.ParseUtil;
import oshi.util.common.platform.unix.bsd.BsdSysctlUtil;
import oshi.util.tuples.Pair;

/**
 * NetBsd is a free and open-source Unix-like operating system descended from the Berkeley Software Distribution (BSD),
 * which was based on Research Unix.
 * <p>
 * The cross-BSD-common pieces live in {@link BsdOperatingSystem}. This class needs no native access: it provides the
 * {@code ps} process enumeration, the text-parsed boot time, the current-thread factory, and the sysctl version /
 * file-system / network queries by running commands. The JNA and FFM subclasses replace a few of these with native
 * calls when their native access is available, and fall back to this class otherwise.
 */
@ThreadSafe
public class NetBsdOperatingSystem extends BsdOperatingSystem {

    // NetBSD's procfs answers both self and curproc with the reading process's ID, with or without its Linux mode
    private static final String PROC_SELF = "/proc/self";

    // The ID does not change; a failed read is 0 and is tried again
    private static final Supplier<Integer> PROCESS_ID = Memoizer.memoizeOnceValid(NetBsdOperatingSystem::queryProcessId,
            pid -> pid > 0, Memoizer.defaultExpiration());

    @Override
    public Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
        String family = BsdSysctlUtil.sysctl("kern.ostype", "NetBSD");
        String version = BsdSysctlUtil.sysctl("kern.osrelease", "");
        String versionInfo = BsdSysctlUtil.sysctl("kern.version", "");
        String buildNumber = versionInfo.split(":", -1)[0].replace(family, "").replace(version, "").trim();

        return new Pair<>(family, new OSVersionInfo(version, null, buildNumber));
    }

    @Override
    public FileSystem getFileSystem() {
        return new NetBsdFileSystem();
    }

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new NetBsdInternetProtocolStats();
    }

    @Override
    public NetworkParams getNetworkParams() {
        return new NetBsdNetworkParams();
    }

    @Override
    protected List<OSProcess> getProcessListFromPS(int pid) {
        List<OSProcess> procs = new ArrayList<>();
        // https://man.netbsd.org/ps#KEYWORDS
        // missing are threadCount and kernelTime which is included in cputime
        // Select one process by -p alone: FreeBSD 15 and later list every process matching -a OR -p
        String psCommand = pid < 0 ? "ps -awwxo " + NetBsdOSProcess.PS_COMMAND_ARGS
                : "ps -wwxo " + NetBsdOSProcess.PS_COMMAND_ARGS + " -p " + pid;
        List<String> procList = ExecutingCommand.runNative(psCommand);
        if (procList.isEmpty() || procList.size() < 2) {
            return procs;
        }

        // remove header row
        procList.remove(0);
        // Fill list
        for (String proc : procList) {
            Map<BsdPsKeyword, String> psMap = ParseUtil.stringToEnumMap(BsdPsKeyword.class, NetBsdOSProcess.PS_KEYWORDS,
                    proc.trim(), ' ');
            // Check if last (thus all) value populated
            if (psMap.containsKey(BsdPsKeyword.ARGS)) {
                procs.add(createProcess(pid < 0 ? ParseUtil.parseIntOrDefault(psMap.get(BsdPsKeyword.PID), 0) : pid,
                        psMap));
            }
        }
        return procs;
    }

    /**
     * Creates a process object from parsed {@code ps} output. Overridden by the JNA and FFM subclasses to return a
     * native-capable {@link NetBsdOSProcess} implementation.
     *
     * @param pid   the process ID
     * @param psMap the parsed {@code ps} columns for the process
     * @return a new {@link OSProcess}
     */
    protected OSProcess createProcess(int pid, Map<BsdPsKeyword, String> psMap) {
        return new NetBsdOSProcess(pid, psMap, this);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Without native access the ID is read once, from procfs where it is mounted and otherwise from a shell's parent
     * process ID, and kept. {@code RuntimeMXBean.getName()} is not used: the JDK builds it by resolving the local host
     * name on every call, which blocks for as long as an unanswering resolver takes to give up, and every process in a
     * listing is compared with this ID.
     */
    @Override
    public int getProcessId() {
        return PROCESS_ID.get();
    }

    private static int queryProcessId() {
        int pid = parseProcessIdLink(FileUtil.readSymlinkTarget(new File(PROC_SELF)));
        if (pid > 0) {
            return pid;
        }
        // A shell started by this JVM has the JVM as its parent
        List<String> ppid = ExecutingCommand.runNative(new String[] { "/bin/sh", "-c", "echo $PPID" });
        return ppid.isEmpty() ? 0 : ParseUtil.parseIntOrDefault(ppid.get(0).trim(), 0);
    }

    /**
     * Parses the target of procfs's {@code self} link, which names the directory of the process reading it.
     *
     * @param target the link's target, or {@code null} if it could not be read
     * @return the process ID, or 0 if there is none
     */
    static int parseProcessIdLink(@Nullable String target) {
        return target == null ? 0 : ParseUtil.parseIntOrDefault(FileUtil.getFileName(target), 0);
    }

    @Override
    public int getThreadId() {
        // The kernel LWP ID needs _lwp_self(); without a native call it is unknown. Java's own thread ID is a
        // different numbering and could match another LWP in getCurrentThread().
        return 0;
    }

    @Override
    public OSThread getCurrentThread() {
        OSProcess proc = getCurrentProcess();
        final int tid = getThreadId();
        return proc.getThreadDetails().stream().filter(t -> t.getThreadId() == tid).findFirst()
                .orElse(new NetBsdOSThread(proc.getProcessID(), tid));
    }

    @Override
    protected long queryBootTime() {
        // Boot time will be the first consecutive string of digits.
        return ParseUtil.parseLongOrDefault(
                ExecutingCommand.getFirstAnswer("sysctl -n kern.boottime").split(",", -1)[0].replaceAll("\\D", ""),
                System.currentTimeMillis() / 1000);
    }

    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        return PkgInfoInstalledApps.queryInstalledApps(pkgDb(), false);
    }

    @Override
    protected AvailableUpdates queryAvailableUpdates() {
        return NetBsdAvailableUpdates.queryAvailableUpdates(pkgDb(), this::getInstalledApplications);
    }

    private static String pkgDb() {
        // Before NetBSD 9 the package database was in /var/db/pkg, as on OpenBSD
        return new File(PkgInfoInstalledApps.NETBSD_PKG_DB).isDirectory() ? PkgInfoInstalledApps.NETBSD_PKG_DB
                : PkgInfoInstalledApps.OPENBSD_PKG_DB;
    }
}
