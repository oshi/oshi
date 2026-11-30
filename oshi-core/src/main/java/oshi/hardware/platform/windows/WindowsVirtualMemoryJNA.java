/*
 * Copyright 2019-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.windows;

import java.util.Map;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.perfmon.MemoryInformation.PageSwapProperty;
import oshi.driver.common.windows.perfmon.PagingFile.PagingPercentProperty;
import oshi.driver.windows.perfmon.MemoryInformationJNA;
import oshi.driver.windows.perfmon.PagingFileJNA;
import oshi.hardware.common.platform.windows.WindowsVirtualMemory;
import oshi.util.tuples.Pair;

/**
 * Memory obtained from WMI
 */
@ThreadSafe
final class WindowsVirtualMemoryJNA extends WindowsVirtualMemory {

    /**
     * Constructor for WindowsVirtualMemoryJNA.
     *
     * @param windowsGlobalMemory The parent global memory class instantiating this
     */
    WindowsVirtualMemoryJNA(WindowsGlobalMemoryJNA windowsGlobalMemory) {
        super(windowsGlobalMemory);
    }

    @Override
    protected long querySwapUsed() {
        return PagingFileJNA.querySwapUsed().getOrDefault(PagingPercentProperty.PERCENTUSAGE, 0L);
    }

    @Override
    protected Pair<Long, Long> queryPageSwaps() {
        Map<PageSwapProperty, Long> valueMap = MemoryInformationJNA.queryPageSwaps();
        return new Pair<>(valueMap.getOrDefault(PageSwapProperty.PAGESINPUTPERSEC, 0L),
                valueMap.getOrDefault(PageSwapProperty.PAGESOUTPUTPERSEC, 0L));
    }
}
