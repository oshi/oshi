/*
 * Copyright 2019-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.windows;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.function.Supplier;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.common.AbstractVirtualMemory;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Quintet;

/**
 * Common Windows virtual memory logic shared between JNA and FFM implementations. Subclasses supply the native queries
 * (paging usage, performance info, page swaps) via the {@code protected abstract} hooks; the memoization and page-size
 * scaling live here.
 */
@ThreadSafe
public abstract class WindowsVirtualMemory extends AbstractVirtualMemory {

    private final WindowsGlobalMemory global;

    private final Supplier<Long> used = memoize(this::querySwapUsed, defaultExpiration());

    private final Supplier<Pair<Long, Long>> swapInOut = memoize(this::queryPageSwaps, defaultExpiration());

    /**
     * Constructor.
     *
     * @param global the parent global memory instance, used to scale results by the page size
     */
    protected WindowsVirtualMemory(WindowsGlobalMemory global) {
        this.global = global;
    }

    @Override
    public long getSwapUsed() {
        return this.global.getPageSize() * used.get();
    }

    @Override
    public long getSwapTotal() {
        // The paging files hold what the commit limit allows beyond physical memory
        Quintet<Long, Long, Long, Long, Long> info = this.global.perfInfo();
        return info.getA() * (info.getD() - info.getC());
    }

    @Override
    public long getVirtualMax() {
        Quintet<Long, Long, Long, Long, Long> info = this.global.perfInfo();
        return info.getA() * info.getD();
    }

    @Override
    public long getVirtualInUse() {
        Quintet<Long, Long, Long, Long, Long> info = this.global.perfInfo();
        return info.getA() * info.getE();
    }

    @Override
    public long getSwapPagesIn() {
        return swapInOut.get().getA();
    }

    @Override
    public long getSwapPagesOut() {
        return swapInOut.get().getB();
    }

    /**
     * Queries the swap (paging file) usage.
     *
     * @return the swap used, in pages
     */
    protected abstract long querySwapUsed();

    /**
     * Queries the page swap-in and swap-out rates.
     *
     * @return a pair of (pages in, pages out)
     */
    protected abstract Pair<Long, Long> queryPageSwaps();
}
