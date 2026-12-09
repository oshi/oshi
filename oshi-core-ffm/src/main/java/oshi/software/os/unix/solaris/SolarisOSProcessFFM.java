/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.unix.solaris;

import static oshi.ffm.ForeignFunctions.callInArenaLongOrDefault;
import static oshi.util.LogLevel.WARN;

import java.lang.foreign.MemorySegment;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.driver.common.unix.solaris.PsInfo;
import oshi.driver.unix.ProcAddressSpaceFFM;
import oshi.ffm.platform.unix.PosixLibcFunctions;
import oshi.ffm.platform.unix.solaris.SolarisLibcFunctions;
import oshi.software.common.os.unix.solaris.SolarisOSProcess;
import oshi.software.os.OSThread;

/**
 * FFM-backed Solaris OSProcess.
 */
@ThreadSafe
public final class SolarisOSProcessFFM extends SolarisOSProcess {

    private static final Logger LOG = LoggerFactory.getLogger(SolarisOSProcessFFM.class);

    private final SolarisOperatingSystemFFM os;

    public SolarisOSProcessFFM(int pid, SolarisOperatingSystemFFM os) {
        super(pid);
        this.os = os;
        updateAttributes();
    }

    @Override
    protected @Nullable ProcAddressSpace openAddressSpace(long pageSize) {
        return ProcAddressSpaceFFM.open(getProcessID(), pageSize, PsInfo.MAX_ARG_BYTES);
    }

    @Override
    protected OSThread createThread(int lwpid) {
        return new SolarisOSThreadFFM(getProcessID(), lwpid);
    }

    @Override
    public long getSoftOpenFileLimit() {
        if (getProcessID() == this.os.getProcessId()) {
            return rlimitNofile(true);
        } else {
            return getProcessOpenFileLimit(1);
        }
    }

    @Override
    public long getHardOpenFileLimit() {
        if (getProcessID() == this.os.getProcessId()) {
            return rlimitNofile(false);
        } else {
            return getProcessOpenFileLimit(2);
        }
    }

    private static long rlimitNofile(boolean soft) {
        return callInArenaLongOrDefault(arena -> {
            MemorySegment rlim = arena.allocate(PosixLibcFunctions.RLIMIT_LAYOUT);
            if (PosixLibcFunctions.getrlimit(SolarisLibcFunctions.RLIMIT_NOFILE, rlim) != 0) {
                return -1L;
            }
            return soft ? PosixLibcFunctions.rlimitCur(rlim) : PosixLibcFunctions.rlimitMax(rlim);
        }, LOG, WARN, "getrlimit failed", -1L);
    }
}
