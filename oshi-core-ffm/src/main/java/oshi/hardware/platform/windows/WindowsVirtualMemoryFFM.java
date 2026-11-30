/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.windows;

import java.util.Map;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.perfmon.MemoryInformation.PageSwapProperty;
import oshi.driver.common.windows.perfmon.PagingFile.PagingPercentProperty;
import oshi.driver.windows.perfmon.MemoryInformationFFM;
import oshi.driver.windows.perfmon.PagingFileFFM;
import oshi.hardware.common.platform.windows.WindowsVirtualMemory;
import oshi.util.tuples.Pair;

/**
 * Virtual memory obtained from Performance Info using FFM.
 */
@ThreadSafe
final class WindowsVirtualMemoryFFM extends WindowsVirtualMemory {

    WindowsVirtualMemoryFFM(WindowsGlobalMemoryFFM windowsGlobalMemory) {
        super(windowsGlobalMemory);
    }

    @Override
    protected long querySwapUsed() {
        return PagingFileFFM.querySwapUsed().getOrDefault(PagingPercentProperty.PERCENTUSAGE, 0L);
    }

    @Override
    protected Pair<Long, Long> queryPageSwaps() {
        Map<PageSwapProperty, Long> valueMap = MemoryInformationFFM.queryPageSwaps();
        return new Pair<>(valueMap.getOrDefault(PageSwapProperty.PAGESINPUTPERSEC, 0L),
                valueMap.getOrDefault(PageSwapProperty.PAGESOUTPUTPERSEC, 0L));
    }
}
