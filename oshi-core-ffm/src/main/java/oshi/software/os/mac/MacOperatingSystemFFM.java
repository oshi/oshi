/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.mac;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.callInArenaIntOrDefault;
import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.ffm.platform.mac.MacSystem.INT_SIZE;
import static oshi.ffm.platform.mac.MacSystem.PROCESSOR_SET_LOAD_INFO;
import static oshi.ffm.platform.mac.MacSystem.PROCESSOR_SET_LOAD_INFO_COUNT;
import static oshi.ffm.platform.mac.MacSystem.PROC_ALL_PIDS;
import static oshi.ffm.platform.mac.MacSystem.PROC_PIDTASKINFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_TASK_INFO;
import static oshi.ffm.platform.mac.MacSystem.PTI_THREADNUM;
import static oshi.ffm.platform.mac.MacSystem.TIMEVAL;
import static oshi.ffm.platform.mac.MacSystemFunctions.getpid;
import static oshi.ffm.platform.mac.MacSystemFunctions.mach_host_self;
import static oshi.ffm.platform.mac.MacSystemFunctions.mach_port_deallocate;
import static oshi.ffm.platform.mac.MacSystemFunctions.mach_task_self;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_listpids;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_pidinfo;
import static oshi.ffm.platform.mac.MacSystemFunctions.processor_set_default;
import static oshi.ffm.platform.mac.MacSystemFunctions.processor_set_statistics;
import static oshi.util.ExceptionUtil.getIntOrDefault;
import static oshi.util.LogLevel.WARN;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.mac.WhoFFM;
import oshi.driver.mac.WindowInfoFFM;
import oshi.ffm.util.platform.mac.SysctlUtilFFM;
import oshi.software.common.os.mac.MacOperatingSystem;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSDesktopWindow;
import oshi.software.os.OSProcess;
import oshi.software.os.OSProcess.State;
import oshi.software.os.OSSession;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * macOS, previously Mac OS X and later OS X) is a series of proprietary graphical operating systems developed and
 * marketed by Apple Inc. since 2001. It is the primary operating system for Apple's Mac computers.
 */
@ThreadSafe
public class MacOperatingSystemFFM extends MacOperatingSystem {

    private static final Logger LOG = LoggerFactory.getLogger(MacOperatingSystemFFM.class);

    private static final long BOOTTIME;
    static {
        long bootTime = 0L;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment timeval = arena.allocate(TIMEVAL);
            if (SysctlUtilFFM.sysctl("kern.boottime", timeval)) {
                bootTime = timeval.get(JAVA_LONG, 0L);
            }
        } catch (Throwable _) {
            // do nothing, the bootTime == 0 conditional will handle
        }
        // Usually this works. If it doesn't, fall back to text parsing.
        // Boot time will be the first consecutive string of digits.
        if (bootTime == 0) {
            bootTime = ParseUtil.parseLongOrDefault(
                    ExecutingCommand.getFirstAnswer("sysctl -n kern.boottime").split(",", -1)[0].replaceAll("\\D", ""),
                    System.currentTimeMillis() / 1000);
        }
        BOOTTIME = bootTime;
    }

    public MacOperatingSystemFFM() {
        super();
    }

    @Override
    public FileSystem getFileSystem() {
        return new MacFileSystemFFM();
    }

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new MacInternetProtocolStatsFFM(isElevated());
    }

    @Override
    protected String querySysctl(String name, String def) {
        return SysctlUtilFFM.sysctl(name, def);
    }

    @Override
    protected List<OSSession> queryWhoSessions() {
        return WhoFFM.queryUtxent();
    }

    // capacity is a process count (thousands at most), can't overflow int when scaled by INT_SIZE
    @SuppressWarnings("NarrowCalculation")
    @Override
    protected int[] queryPids(int type, int typeinfo) {
        // A null buffer returns a padded estimate of the space needed, not a count; fill a buffer to count
        return callInArenaOrDefault(arena -> {
            int capacity = proc_listpids(type, typeinfo, MemorySegment.NULL, 0) / INT_SIZE + 10;
            MemorySegment pidSegment = arena.allocate(JAVA_INT, capacity);
            int count = Math.max(0,
                    Math.min(proc_listpids(type, typeinfo, pidSegment, capacity * INT_SIZE) / INT_SIZE, capacity));
            return pidSegment.asSlice(0, (long) count * INT_SIZE).toArray(JAVA_INT);
        }, LOG, WARN, "Failed to query processes", new int[0]);
    }

    @Override
    public @Nullable OSProcess getProcess(int pid) {
        OSProcess proc = new MacOSProcessFFM(pid, this.major, this.minor, this);
        return proc.getState().equals(State.INVALID) ? null : proc;
    }

    @Override
    public int getProcessId() {
        return getIntOrDefault(() -> getpid(), 0, LOG, "Failed to get current pid");
    }

    @Override
    protected int queryProcessorSetThreadCount() {
        return callInArenaIntOrDefault(arena -> {
            int host = mach_host_self();
            try {
                MemorySegment pset = arena.allocate(JAVA_INT);
                if (processor_set_default(host, pset) != 0) {
                    return -1;
                }
                int psetPort = pset.get(JAVA_INT, 0);
                try {
                    MemorySegment info = arena.allocate(JAVA_INT, PROCESSOR_SET_LOAD_INFO_COUNT);
                    MemorySegment count = arena.allocate(JAVA_INT);
                    count.set(JAVA_INT, 0, PROCESSOR_SET_LOAD_INFO_COUNT);
                    if (processor_set_statistics(psetPort, PROCESSOR_SET_LOAD_INFO, info, count) != 0
                            || count.get(JAVA_INT, 0) < 2) {
                        return -1;
                    }
                    return info.getAtIndex(JAVA_INT, 1);
                } finally {
                    mach_port_deallocate(mach_task_self(), psetPort);
                }
            } finally {
                mach_port_deallocate(mach_task_self(), host);
            }
        }, LOG, WARN, "Failed to query processor set statistics", -1);
    }

    @Override
    protected int sumProcessThreadCounts() {
        return callInArenaIntOrDefault(arena -> {
            int capacity = proc_listpids(PROC_ALL_PIDS, 0, MemorySegment.NULL, 0) / INT_SIZE + 10;
            MemorySegment pidSegment = arena.allocate(JAVA_INT, capacity);
            int numberOfProcesses = Math
                    .min(proc_listpids(PROC_ALL_PIDS, 0, pidSegment, capacity * INT_SIZE) / INT_SIZE, capacity);
            int[] pids = pidSegment.asSlice(0, (long) numberOfProcesses * INT_SIZE).toArray(ValueLayout.JAVA_INT);
            MemorySegment buffer = arena.allocate(PROC_TASK_INFO);
            int numberOfThreads = 0;
            for (int pid : pids) {
                if (proc_pidinfo(pid, PROC_PIDTASKINFO, 0L, buffer, (int) PROC_TASK_INFO.byteSize()) > 0) {
                    numberOfThreads += buffer.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_THREADNUM));
                }
            }
            return numberOfThreads;
        }, LOG, WARN, "Failed to query thread count", 0);
    }

    @Override
    public long getSystemBootTime() {
        return BOOTTIME;
    }

    @Override
    public NetworkParams getNetworkParams() {
        return new MacNetworkParamsFFM();
    }

    @Override
    public List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
        return WindowInfoFFM.queryDesktopWindows(visibleOnly);
    }

}
