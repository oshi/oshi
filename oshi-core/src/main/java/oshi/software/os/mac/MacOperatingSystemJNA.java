/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.mac;

import java.util.Arrays;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.sun.jna.ptr.IntByReference;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.mac.Who;
import oshi.driver.mac.WindowInfo;
import oshi.jna.Struct;
import oshi.jna.Struct.CloseableTimeval;
import oshi.jna.platform.mac.SystemB;
import oshi.software.common.os.mac.MacOperatingSystem;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSDesktopWindow;
import oshi.software.os.OSProcess;
import oshi.software.os.OSSession;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.platform.mac.SysctlUtil;

/**
 * macOS, previously Mac OS X and later OS X) is a series of proprietary graphical operating systems developed and
 * marketed by Apple Inc. since 2001. It is the primary operating system for Apple's Mac computers.
 */
@ThreadSafe
public class MacOperatingSystemJNA extends MacOperatingSystem {

    private static final long BOOTTIME;
    static {
        try (CloseableTimeval tv = new CloseableTimeval()) {
            if (!SysctlUtil.sysctl("kern.boottime", tv) || tv.tv_sec.longValue() == 0L) {
                // Usually this works. If it doesn't, fall back to text parsing.
                // Boot time will be the first consecutive string of digits.
                BOOTTIME = ParseUtil
                        .parseLongOrDefault(ExecutingCommand.getFirstAnswer("sysctl -n kern.boottime").split(",", -1)[0]
                                .replaceAll("\\D", ""), System.currentTimeMillis() / 1000);
            } else {
                // tv now points to a 64-bit timeval structure for boot time.
                // First 4 bytes are seconds, second 4 bytes are microseconds
                // (we ignore)
                BOOTTIME = tv.tv_sec.longValue();
            }
        }
    }

    public MacOperatingSystemJNA() {
        super();
    }

    @Override
    public long getSystemBootTime() {
        return BOOTTIME;
    }

    @Override
    public FileSystem getFileSystem() {
        return new MacFileSystemJNA();
    }

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new MacInternetProtocolStatsJNA(isElevated());
    }

    @Override
    protected String querySysctl(String name, String def) {
        return SysctlUtil.sysctl(name, def);
    }

    @Override
    protected List<OSSession> queryWhoSessions() {
        return Who.queryUtxent();
    }

    @Override
    protected int[] queryPids(int type, int typeinfo) {
        // A null buffer returns a padded estimate of the space needed, not a count; fill a buffer to count
        int[] pids = new int[SystemB.INSTANCE.proc_listpids(type, typeinfo, null, 0) / SystemB.INT_SIZE + 10];
        int count = SystemB.INSTANCE.proc_listpids(type, typeinfo, pids, pids.length * SystemB.INT_SIZE)
                / SystemB.INT_SIZE;
        return Arrays.copyOf(pids, Math.max(0, Math.min(count, pids.length)));
    }

    @Override
    public @Nullable OSProcess getProcess(int pid) {
        OSProcess proc = new MacOSProcessJNA(pid, this.major, this.minor, this);
        return proc.getState().equals(OSProcess.State.INVALID) ? null : proc;
    }

    @Override
    public int getProcessId() {
        return SystemB.INSTANCE.getpid();
    }

    @Override
    protected int queryProcessorSetThreadCount() {
        SystemB lib = SystemB.INSTANCE;
        int host = lib.mach_host_self();
        try {
            IntByReference pset = new IntByReference();
            if (lib.processor_set_default(host, pset) != 0) {
                return -1;
            }
            try {
                int[] info = new int[SystemB.PROCESSOR_SET_LOAD_INFO_COUNT];
                IntByReference count = new IntByReference(info.length);
                if (lib.processor_set_statistics(pset.getValue(), SystemB.PROCESSOR_SET_LOAD_INFO, info, count) != 0
                        || count.getValue() < 2) {
                    return -1;
                }
                return info[1];
            } finally {
                lib.mach_port_deallocate(lib.mach_task_self(), pset.getValue());
            }
        } finally {
            lib.mach_port_deallocate(lib.mach_task_self(), host);
        }
    }

    @Override
    protected int sumProcessThreadCounts() {
        // Get current pids, then slightly pad in case new process starts while
        // allocating array space
        int[] pids = new int[getProcessCount() + 10];
        int numberOfProcesses = SystemB.INSTANCE.proc_listpids(SystemB.PROC_ALL_PIDS, 0, pids,
                pids.length * SystemB.INT_SIZE) / SystemB.INT_SIZE;
        int numberOfThreads = 0;
        try (Struct.CloseableProcTaskInfo taskInfo = new Struct.CloseableProcTaskInfo()) {
            for (int i = 0; i < numberOfProcesses; i++) {
                int exit = SystemB.INSTANCE.proc_pidinfo(pids[i], SystemB.PROC_PIDTASKINFO, 0, taskInfo,
                        taskInfo.size());
                // Only accumulate when proc_pidinfo actually populated the struct. A zero return leaves the reused
                // buffer holding the previous process's data, which must not be counted (matches the FFM backend).
                if (exit > 0) {
                    numberOfThreads += taskInfo.pti_threadnum;
                }
            }
        }
        return numberOfThreads;
    }

    @Override
    public NetworkParams getNetworkParams() {
        return new MacNetworkParamsJNA();
    }

    @Override
    public List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
        return WindowInfo.queryDesktopWindows(visibleOnly);
    }

}
