/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.unix.freebsd;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static oshi.ffm.ForeignFunctions.CAPTURED_STATE_LAYOUT;
import static oshi.ffm.ForeignFunctions.callInArenaLongOrDefault;
import static oshi.ffm.platform.unix.freebsd.FreeBsdLibcFunctions.SIZE_T;
import static oshi.util.LogLevel.DEBUG;

import java.lang.foreign.MemorySegment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.ffm.platform.unix.freebsd.FreeBsdLibcFunctions;
import oshi.ffm.util.platform.unix.freebsd.BsdSysctlUtilFFM;
import oshi.hardware.common.platform.unix.freebsd.FreeBsdGlobalMemory;
import oshi.hardware.common.platform.unix.freebsd.FreeBsdVirtualMemory;

/**
 * FFM-backed FreeBSD virtual memory. Native sysctl reads use {@link BsdSysctlUtilFFM} and {@link FreeBsdLibcFunctions};
 * the public API, the {@code xswdev} parsing and the swapinfo fallback live on {@link FreeBsdVirtualMemory}.
 */
@ThreadSafe
final class FreeBsdVirtualMemoryFFM extends FreeBsdVirtualMemory {

    private static final Logger LOG = LoggerFactory.getLogger(FreeBsdVirtualMemoryFFM.class);

    FreeBsdVirtualMemoryFFM(FreeBsdGlobalMemory global) {
        super(global);
    }

    @Override
    protected long querySwapTotal() {
        return BsdSysctlUtilFFM.sysctl("vm.swap_total", 0L);
    }

    @Override
    protected long querySwapSizePages() {
        return BsdSysctlUtilFFM.sysctl("vm.swap_size", 0L);
    }

    @Override
    protected long querySwapFreePages() {
        return BsdSysctlUtilFFM.sysctl("vm.swap_free", -1L);
    }

    @Override
    protected long querySwapInfoUsedPages() {
        return callInArenaLongOrDefault(arena -> {
            MemorySegment mib = arena.allocate(JAVA_INT, 3);
            MemorySegment miblen = arena.allocateFrom(SIZE_T, 2L);
            if (FreeBsdLibcFunctions.sysctlnametomib(arena.allocateFrom("vm.swap_info"), mib, miblen) != 0
                    || miblen.get(SIZE_T, 0) != 2L) {
                return -1L;
            }
            MemorySegment xswdev = arena.allocate(XSWDEV_SIZE);
            MemorySegment size = arena.allocate(SIZE_T);
            MemorySegment callState = arena.allocate(CAPTURED_STATE_LAYOUT);
            long pages = 0L;
            for (int dev = 0;; dev++) {
                mib.setAtIndex(JAVA_INT, 2, dev);
                size.set(SIZE_T, 0, XSWDEV_SIZE);
                if (FreeBsdLibcFunctions.sysctl(callState, mib, 3, xswdev, size, MemorySegment.NULL, 0L) != 0) {
                    // The table ends at the first device number that is not there
                    return pages;
                }
                long used = xswdevUsedPages(xswdev.asSlice(0, size.get(SIZE_T, 0)).asByteBuffer());
                if (used < 0L) {
                    return -1L;
                }
                pages += used;
            }
        }, LOG, DEBUG, "Failed to read vm.swap_info", -1L);
    }

    @Override
    protected long queryPagesIn() {
        return BsdSysctlUtilFFM.sysctl("vm.stats.vm.v_swappgsin", 0L);
    }

    @Override
    protected long queryPagesOut() {
        return BsdSysctlUtilFFM.sysctl("vm.stats.vm.v_swappgsout", 0L);
    }
}
