/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.unix.aix;

import static oshi.ffm.platform.unix.aix.AixLibcFunctions.RLIMIT_LAYOUT;
import static oshi.ffm.platform.unix.aix.AixLibcFunctions.RLIMIT_NOFILE;
import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.driver.common.unix.aix.PsInfo;
import oshi.driver.unix.ProcAddressSpaceFFM;
import oshi.driver.unix.aix.perfstat.PerfstatCpuFFM;
import oshi.ffm.platform.unix.PosixLibcFunctions;
import oshi.software.common.os.unix.aix.AixOSProcess;
import oshi.util.tuples.Quartet;

/**
 * FFM-backed AIX OSProcess.
 */
@ThreadSafe
public final class AixOSProcessFFM extends AixOSProcess {

    private final Supplier<Long> affinityMask = memoize(PerfstatCpuFFM::queryCpuAffinityMask, defaultExpiration());

    public AixOSProcessFFM(int pid, Quartet<Long, Long, Long, Long> cpuMem, AixOperatingSystemFFM os) {
        super(pid, cpuMem, os);
    }

    @Override
    protected @Nullable ProcAddressSpace openAddressSpace(long pageSize) {
        return ProcAddressSpaceFFM.open(getProcessID(), pageSize, PsInfo.MAX_ARG_BYTES);
    }

    @Override
    protected long getCpuAffinityMask() {
        return affinityMask.get();
    }

    @Override
    protected long queryRlimitNofile(boolean soft) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment rlim = arena.allocate(RLIMIT_LAYOUT);
            if (PosixLibcFunctions.getrlimit(RLIMIT_NOFILE, rlim) == 0) {
                return soft ? PosixLibcFunctions.rlimitCur(rlim) : PosixLibcFunctions.rlimitMax(rlim);
            }
        } catch (Throwable _) {
            // fall through
        }
        return -1L;
    }
}
