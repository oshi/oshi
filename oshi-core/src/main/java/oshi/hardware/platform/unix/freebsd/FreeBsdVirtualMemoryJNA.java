/*
 * Copyright 2019-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.unix.freebsd;

import com.sun.jna.Memory;
import com.sun.jna.platform.unix.LibCAPI.size_t;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.common.platform.unix.freebsd.FreeBsdGlobalMemory;
import oshi.hardware.common.platform.unix.freebsd.FreeBsdVirtualMemory;
import oshi.jna.ByRef.CloseableSizeTByReference;
import oshi.jna.platform.unix.FreeBsdLibc;
import oshi.util.platform.unix.freebsd.BsdSysctlUtil;

/**
 * JNA-backed FreeBSD virtual memory. Native sysctl reads use {@link BsdSysctlUtil}; the public API and the swapinfo
 * command-line parsing live on {@link FreeBsdVirtualMemory}.
 */
@ThreadSafe
final class FreeBsdVirtualMemoryJNA extends FreeBsdVirtualMemory {

    FreeBsdVirtualMemoryJNA(FreeBsdGlobalMemory global) {
        super(global);
    }

    @Override
    protected long querySwapTotal() {
        return BsdSysctlUtil.sysctl("vm.swap_total", 0L);
    }

    @Override
    protected long querySwapSizePages() {
        return BsdSysctlUtil.sysctl("vm.swap_size", 0L);
    }

    @Override
    protected long querySwapFreePages() {
        return BsdSysctlUtil.sysctl("vm.swap_free", -1L);
    }

    @Override
    protected long querySwapInfoUsedPages() {
        int[] mib = new int[3];
        try (Memory mibp = new Memory(2L * Integer.BYTES);
                CloseableSizeTByReference miblen = new CloseableSizeTByReference(2)) {
            if (FreeBsdLibc.INSTANCE.sysctlnametomib("vm.swap_info", mibp, miblen) != 0
                    || miblen.getValue().intValue() != 2) {
                return -1L;
            }
            mib[0] = mibp.getInt(0);
            mib[1] = mibp.getInt(Integer.BYTES);
        }
        long pages = 0L;
        try (Memory xswdev = new Memory(XSWDEV_SIZE)) {
            for (int dev = 0;; dev++) {
                mib[2] = dev;
                try (CloseableSizeTByReference size = new CloseableSizeTByReference(XSWDEV_SIZE)) {
                    if (FreeBsdLibc.INSTANCE.sysctl(mib, mib.length, xswdev, size, null, size_t.ZERO) != 0) {
                        // The table ends at the first device number that is not there
                        return pages;
                    }
                    long used = xswdevUsedPages(xswdev.getByteBuffer(0, size.getValue().longValue()));
                    if (used < 0L) {
                        return -1L;
                    }
                    pages += used;
                }
            }
        }
    }

    @Override
    protected long queryPagesIn() {
        return BsdSysctlUtil.sysctl("vm.stats.vm.v_swappgsin", 0L);
    }

    @Override
    protected long queryPagesOut() {
        return BsdSysctlUtil.sysctl("vm.stats.vm.v_swappgsout", 0L);
    }
}
