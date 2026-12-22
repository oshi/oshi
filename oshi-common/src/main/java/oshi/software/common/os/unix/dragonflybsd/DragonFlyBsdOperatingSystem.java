/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.dragonflybsd;

import static oshi.software.os.OperatingSystem.ProcessFiltering.VALID_PROCESS;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.os.unix.bsd.BsdOperatingSystem;
import oshi.software.common.os.unix.bsd.BsdPsKeyword;
import oshi.software.common.os.unix.freebsd.FreeBsdAvailableUpdates;
import oshi.software.common.os.unix.freebsd.FreeBsdInstalledApps;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.OSProcess;
import oshi.software.os.OSThread;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.driver.unix.KernBoottime;
import oshi.util.tuples.Pair;

/**
 * Abstract base shared by the DragonFly BSD OperatingSystem implementations (JNA and FFM). The cross-BSD-common pieces
 * live in {@link BsdOperatingSystem}; this layer adds the DragonFly {@code ps} process enumeration (which filters out
 * the kernel threads that report a negative PID) and the current-thread factory. The native bits (the
 * {@link OSProcess}/{@code FileSystem}/{@code NetworkParams}/{@code InternetProtocolStats} factories,
 * {@code getpid}/{@code lwp_gettid}, and sysctl version and boot-time queries) are provided by the JNA and FFM
 * subclasses.
 * <p>
 * Sessions come from the {@code who} command. DragonFly's {@code struct utmpx} has a different layout and different
 * entry type numbers from FreeBSD's, and its utmpx table also lists the {@code getty} on each idle terminal.
 */
@ThreadSafe
public abstract class DragonFlyBsdOperatingSystem extends BsdOperatingSystem {

    @Override
    protected List<OSProcess> getProcessListFromPS(int pid) {
        // Select one process by -p alone: FreeBSD 15 and later list every process matching -a OR -p
        String psCommand = pid < 0 ? "ps -awwxo " + DragonFlyBsdOSProcess.PS_COMMAND_ARGS
                : "ps -wwxo " + DragonFlyBsdOSProcess.PS_COMMAND_ARGS + " -p " + pid;

        Predicate<Map<BsdPsKeyword, String>> hasKeywordCommand = psMap -> psMap.containsKey(BsdPsKeyword.COMMAND);
        return ExecutingCommand.runNative(psCommand).stream().skip(1).parallel()
                .map(proc -> ParseUtil
                        .stringToEnumMap(BsdPsKeyword.class, DragonFlyBsdOSProcess.PS_KEYWORDS, proc.trim(), ' '))
                .filter(hasKeywordCommand)
                .map(psMap -> createProcess(pid < 0 ? ParseUtil.parseIntOrDefault(psMap.get(BsdPsKeyword.PID), 0) : pid,
                        psMap))
                // DragonFlyBSD kernel threads report PID -1; filter them out
                .filter(proc -> proc.getProcessID() > 0).filter(VALID_PROCESS).collect(Collectors.toList());
    }

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new DragonFlyBsdInternetProtocolStats();
    }

    @Override
    public OSThread getCurrentThread() {
        OSProcess proc = getCurrentProcess();
        final int tid = getThreadId();
        return proc.getThreadDetails().stream().filter(t -> t.getThreadId() == tid).findFirst()
                .orElse(new DragonFlyBsdOSThread(proc.getProcessID(), tid));
    }

    @Override
    public Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
        return buildFamilyVersionInfo(querySysctl("kern.ostype", "DragonFly"), querySysctl("kern.osrelease", ""),
                querySysctl("kern.version", ""));
    }

    @Override
    protected long queryBootTime() {
        long bootSeconds = queryKernBoottimeSeconds();
        return bootSeconds > 0 ? bootSeconds : KernBoottime.queryBootTime();
    }

    @Override
    protected long queryUptime() {
        // Read afresh each time: the kernel moves kern.boottime when the clock is set
        return uptimeFromKernelBootTime(queryKernBoottimeSeconds());
    }

    /**
     * Creates a backend-specific {@link OSProcess} from a parsed {@code ps} row.
     *
     * @param pid   the process ID
     * @param psMap the parsed {@code ps} columns for this process
     * @return a new OSProcess
     */
    protected abstract OSProcess createProcess(int pid, Map<BsdPsKeyword, String> psMap);

    /**
     * Reads a string-valued sysctl by name.
     *
     * @param name the sysctl name (e.g. {@code "kern.ostype"})
     * @param def  the default value if the sysctl can't be read
     * @return the sysctl value, or {@code def}
     */
    protected abstract String querySysctl(String name, String def);

    /**
     * Reads the boot time (seconds since the epoch) from the native {@code kern.boottime} sysctl.
     *
     * @return the boot time in seconds, or {@code 0} if the sysctl is unavailable
     */
    protected abstract long queryKernBoottimeSeconds();

    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        // DragonFly's DPorts packages are managed by FreeBSD's pkg
        return FreeBsdInstalledApps.queryInstalledApps();
    }

    @Override
    protected AvailableUpdates queryAvailableUpdates() {
        // DPorts packages are managed by FreeBSD's pkg
        return FreeBsdAvailableUpdates.queryAvailableUpdates(this::getInstalledApplications);
    }
}
