/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.netbsd;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.List;
import java.util.function.Supplier;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.bsd.Vmstat;
import oshi.hardware.common.AbstractVirtualMemory;
import oshi.util.ParseUtil;
import oshi.util.tuples.Quartet;

/**
 * Memory info on NetBSD
 */
@ThreadSafe
final class NetBsdVirtualMemory extends AbstractVirtualMemory {

    private final NetBsdGlobalMemory global;

    private final Supplier<Quartet<Long, Long, Long, Long>> swapInfo = memoize(NetBsdVirtualMemory::queryVmstat,
            defaultExpiration());

    NetBsdVirtualMemory(NetBsdGlobalMemory netBsdGlobalMemory) {
        this.global = netBsdGlobalMemory;
    }

    @Override
    public long getSwapUsed() {
        return swapInfo.get().getA() * global.getPageSize();
    }

    @Override
    public long getSwapTotal() {
        return swapInfo.get().getB() * global.getPageSize();
    }

    @Override
    public long getVirtualMax() {
        return this.global.getTotal() + getSwapTotal();
    }

    @Override
    public long getVirtualInUse() {
        return this.global.getTotal() - this.global.getAvailable() + getSwapUsed();
    }

    @Override
    public long getSwapPagesIn() {
        return swapInfo.get().getC();
    }

    @Override
    public long getSwapPagesOut() {
        return swapInfo.get().getD();
    }

    private static Quartet<Long, Long, Long, Long> queryVmstat() {
        return parseVmstat(Vmstat.querySummary());
    }

    /**
     * Parses the swap counters from {@code vmstat -s}.
     *
     * @param vmstat the lines of {@code vmstat -s} output
     * @return swap pages in use, total swap pages, pagein requests and pageout requests
     */
    static Quartet<Long, Long, Long, Long> parseVmstat(List<String> vmstat) {
        long used = 0L;
        long total = 0L;
        long swapIn = 0L;
        long swapOut = 0L;
        for (String line : vmstat) {
            if (line.contains("swap pages in use")) {
                used = parseLeadingLong(line);
            } else if (line.contains("swap pages")) {
                total = parseLeadingLong(line);
            } else if (line.contains("pagein")) {
                swapIn = parseLeadingLong(line);
            } else if (line.contains("pageout")) {
                swapOut = parseLeadingLong(line);
            }
        }
        return new Quartet<>(used, total, swapIn, swapOut);
    }

    private static long parseLeadingLong(String line) {
        return ParseUtil.parseLongOrDefault(ParseUtil.whitespaces.split(line.trim(), 2)[0], 0L);
    }
}
