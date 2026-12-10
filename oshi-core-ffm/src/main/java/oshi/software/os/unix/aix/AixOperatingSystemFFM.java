/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.unix.aix;

import static oshi.util.Memoizer.memoize;

import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatProcess;
import oshi.driver.unix.aix.perfstat.PerfstatConfigFFM;
import oshi.driver.unix.aix.perfstat.PerfstatProcessFFM;
import oshi.driver.unix.aix.perfstat.PerfstatProtocolFFM;
import oshi.ffm.platform.unix.PosixLibcFunctions;
import oshi.ffm.platform.unix.aix.AixLibcFunctions;
import oshi.software.common.os.unix.aix.AixInternetProtocolStats;
import oshi.software.common.os.unix.aix.AixOperatingSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.util.tuples.Quartet;

/**
 * FFM-backed AIX OperatingSystem.
 */
@ThreadSafe
public final class AixOperatingSystemFFM extends AixOperatingSystem {

    private final Supplier<PerfstatConfigFFM.PartitionConfig> config = memoize(PerfstatConfigFFM::queryConfig);

    @Override
    protected AixPerfstatProcess[] queryPerfstatProcesses() {
        return PerfstatProcessFFM.queryProcesses();
    }

    @Override
    protected @Nullable AixPerfstatProcess queryPerfstatProcess(int pid) {
        return PerfstatProcessFFM.queryProcess(pid);
    }

    @Override
    protected int queryPerfstatProcessCount() {
        return PerfstatProcessFFM.queryProcessCount();
    }

    @Override
    protected String queryOsBuildRaw() {
        return config.get().OSBuild;
    }

    @Override
    protected boolean is64BitKernel() {
        // 9th bit of conf is 64-bit kernel
        return (config.get().conf & 0x0080_0000) > 0;
    }

    @Override
    protected OSProcess createProcess(int pid, Quartet<Long, Long, Long, Long> cpuMem) {
        return new AixOSProcessFFM(pid, cpuMem, this);
    }

    @Override
    public int getProcessId() {
        try {
            return PosixLibcFunctions.getpid();
        } catch (Throwable _) {
            return 0;
        }
    }

    @Override
    public int getThreadId() {
        try {
            // OSThread.getThreadId() is int, so narrow at the API boundary
            return (int) AixLibcFunctions.thread_self();
        } catch (Throwable _) {
            return 0;
        }
    }

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new AixInternetProtocolStats(PerfstatProtocolFFM::queryProtocols);
    }

    @Override
    public NetworkParams getNetworkParams() {
        return new AixNetworkParamsFFM();
    }
}
