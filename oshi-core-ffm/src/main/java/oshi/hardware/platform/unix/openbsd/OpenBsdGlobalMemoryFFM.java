/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.unix.openbsd;

import static oshi.ffm.platform.unix.openbsd.OpenBsdLibcFunctions.CTL_VFS;
import static oshi.ffm.platform.unix.openbsd.OpenBsdLibcFunctions.VFS_BCACHESTAT;
import static oshi.ffm.platform.unix.openbsd.OpenBsdLibcFunctions.VFS_GENERIC;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.bsd.Vmstat;
import oshi.ffm.platform.unix.openbsd.OpenBsdLibcFunctions;
import oshi.ffm.util.platform.unix.openbsd.OpenBsdSysctlUtilFFM;
import oshi.hardware.VirtualMemory;
import oshi.hardware.common.platform.unix.openbsd.OpenBsdVirtualMemory;
import oshi.util.ParseUtil;
import oshi.util.common.platform.unix.bsd.BsdSysctlUtil;

@ThreadSafe
final class OpenBsdGlobalMemoryFFM extends oshi.hardware.common.platform.unix.openbsd.OpenBsdGlobalMemory {

    @Override
    protected long queryAvailable() {
        long free = 0L;
        long inactive = 0L;
        // Read now rather than from the shared output, as the free pages must be counted at the same moment as the
        // buffer cache pages read below, which the kernel takes from them
        for (String line : Vmstat.queryFreshSummary()) {
            if (line.endsWith("pages free")) {
                free = ParseUtil.getFirstIntValue(line);
            } else if (line.endsWith("pages inactive")) {
                inactive = ParseUtil.getFirstIntValue(line);
            }
        }
        long bufPages = 0L;
        int[] mib = { CTL_VFS, VFS_GENERIC, VFS_BCACHESTAT };
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment seg = arena.allocate(OpenBsdLibcFunctions.BCACHESTATS_LAYOUT);
            if (OpenBsdSysctlUtilFFM.sysctl(mib, seg)) {
                bufPages = OpenBsdLibcFunctions.bcachestatsNumbufpages(seg);
            }
        }
        return (bufPages + free + inactive) * getPageSize();
    }

    @Override
    protected long queryPhysMem() {
        return BsdSysctlUtil.sysctl("hw.physmem", 0L);
    }

    @Override
    protected long queryPageSize() {
        return BsdSysctlUtil.sysctl("hw.pagesize", 4096L);
    }

    @Override
    protected VirtualMemory createVirtualMemory() {
        return new OpenBsdVirtualMemory(this);
    }
}
