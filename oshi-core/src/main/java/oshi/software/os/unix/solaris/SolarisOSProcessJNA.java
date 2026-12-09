/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.unix.solaris;

import org.jspecify.annotations.Nullable;

import com.sun.jna.platform.unix.Resource;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.driver.common.unix.solaris.PsInfo;
import oshi.driver.unix.ProcAddressSpaceReader;
import oshi.jna.platform.unix.SolarisLibc;
import oshi.software.common.os.unix.solaris.SolarisOSProcess;
import oshi.software.os.OSThread;

/**
 * JNA-backed Solaris OSProcess.
 */
@ThreadSafe
public final class SolarisOSProcessJNA extends SolarisOSProcess {

    private final SolarisOperatingSystemJNA os;

    public SolarisOSProcessJNA(int pid, SolarisOperatingSystemJNA os) {
        super(pid);
        this.os = os;
        updateAttributes();
    }

    @Override
    protected @Nullable ProcAddressSpace openAddressSpace(long pageSize) {
        return ProcAddressSpaceReader.open(SolarisLibc.INSTANCE, getProcessID(), pageSize, PsInfo.MAX_ARG_BYTES);
    }

    @Override
    protected OSThread createThread(int lwpid) {
        return new SolarisOSThreadJNA(getProcessID(), lwpid);
    }

    @Override
    public long getSoftOpenFileLimit() {
        if (getProcessID() == this.os.getProcessId()) {
            final Resource.Rlimit rlimit = new Resource.Rlimit();
            if (SolarisLibc.INSTANCE.getrlimit(SolarisLibc.RLIMIT_NOFILE, rlimit) == 0) {
                return rlimit.rlim_cur;
            }
            return -1L;
        } else {
            return getProcessOpenFileLimit(1);
        }
    }

    @Override
    public long getHardOpenFileLimit() {
        if (getProcessID() == this.os.getProcessId()) {
            final Resource.Rlimit rlimit = new Resource.Rlimit();
            if (SolarisLibc.INSTANCE.getrlimit(SolarisLibc.RLIMIT_NOFILE, rlimit) == 0) {
                return rlimit.rlim_max;
            }
            return -1L;
        } else {
            return getProcessOpenFileLimit(2);
        }
    }
}
