/*
 * Copyright 2019-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.solaris;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.common.AbstractVirtualMemory;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * Memory obtained by kstat and swap
 */
@ThreadSafe
public class SolarisVirtualMemory extends AbstractVirtualMemory {

    private static final Pattern SWAP_INFO = Pattern.compile(".+\\s(\\d+)K\\s+(\\d+)K$");

    private final SolarisGlobalMemory global;

    // Swap
    private final Supplier<Pair<Long, Long>> usedTotal = memoize(SolarisVirtualMemory::querySwapInfo,
            defaultExpiration());

    private final Supplier<Pair<Long, Long>> pagesInOut;

    /**
     * Constructor for SolarisVirtualMemory.
     *
     * @param solarisGlobalMemory The parent global memory class instantiating this
     */
    public SolarisVirtualMemory(SolarisGlobalMemory solarisGlobalMemory) {
        this.global = solarisGlobalMemory;
        this.pagesInOut = memoize(solarisGlobalMemory::querySwapPagesInOut, defaultExpiration());
    }

    @Override
    public long getSwapUsed() {
        return usedTotal.get().getA();
    }

    @Override
    public long getSwapTotal() {
        return usedTotal.get().getB();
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
        return pagesInOut.get().getA();
    }

    @Override
    public long getSwapPagesOut() {
        return pagesInOut.get().getB();
    }

    private static Pair<Long, Long> querySwapInfo() {
        return parseSwapInfo(ExecutingCommand.runNative("swap -lk"));
    }

    /**
     * Parses {@code swap -lk} output into swap used and swap total values, summed over every swap area it lists. A host
     * may have more than one.
     *
     * @param swapLines the lines emitted by {@code swap -lk}, header included
     * @return a {@link Pair} of (swap used, swap total) in bytes
     */
    static Pair<Long, Long> parseSwapInfo(List<String> swapLines) {
        long swapTotal = 0L;
        long swapFree = 0L;
        // The header carries no sizes, so it fails the match rather than needing to be counted off
        for (String swapLine : swapLines) {
            Matcher m = SWAP_INFO.matcher(swapLine);
            if (m.matches()) {
                swapTotal += ParseUtil.parseLongOrDefault(m.group(1), 0L) << 10;
                swapFree += ParseUtil.parseLongOrDefault(m.group(2), 0L) << 10;
            }
        }
        return new Pair<>(swapTotal - swapFree, swapTotal);
    }
}
