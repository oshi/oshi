/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.freebsd;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.function.Supplier;

import oshi.hardware.common.AbstractVirtualMemory;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.PlatformEnum;

/**
 * Abstract base for the FreeBSD and DragonFly BSD VirtualMemory. Swap total, swap usage and the paging counters come
 * from the sysctl hooks the subclasses implement. Swap usage falls back to {@code swapinfo -k} if they cannot be read.
 */
public abstract class FreeBsdVirtualMemory extends AbstractVirtualMemory {

    private final FreeBsdGlobalMemory global;

    // These classes serve DragonFly BSD too, whose swap sysctls differ. Choosing by platform rather than by trying
    // each sysctl avoids the warning a missing one logs on every poll
    private static final boolean DRAGONFLY = PlatformEnum.getCurrentPlatform() == PlatformEnum.DRAGONFLYBSD;

    /** The size of FreeBSD's {@code struct xswdev}, the element of the {@code vm.swap_info} table. */
    protected static final int XSWDEV_SIZE = 32;

    // struct xswdev { u_int xsw_version; dev_t xsw_dev; int xsw_flags; int xsw_nblks; int xsw_used; } in
    // vm/vm_param.h. The version is 2 since dev_t became 64 bits, which put the counts at these offsets.
    private static final int XSWDEV_VERSION = 2;
    private static final int XSWDEV_USED_OFFSET = 24;

    private final Supplier<Long> used = memoize(this::querySwapUsed, defaultExpiration());
    private final Supplier<Long> total = memoize(this::swapTotal, defaultExpiration());
    private final Supplier<Long> pagesIn = memoize(this::queryPagesIn, defaultExpiration());
    private final Supplier<Long> pagesOut = memoize(this::queryPagesOut, defaultExpiration());

    /**
     * Constructs a new {@code FreeBsdVirtualMemory}.
     *
     * @param global the backing global memory
     */
    protected FreeBsdVirtualMemory(FreeBsdGlobalMemory global) {
        this.global = global;
    }

    @Override
    public long getSwapUsed() {
        return used.get();
    }

    @Override
    public long getSwapTotal() {
        return total.get();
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
        return pagesIn.get();
    }

    @Override
    public long getSwapPagesOut() {
        return pagesOut.get();
    }

    private long swapTotal() {
        // DragonFly BSD has no vm.swap_total; it reports vm.swap_size in pages instead.
        return DRAGONFLY ? querySwapSizePages() * global.getPageSize() : querySwapTotal();
    }

    /**
     * Reads {@code vm.swap_total} via the subclass's sysctl mechanism.
     *
     * @return the total swap size in bytes, or 0 if unavailable
     */
    protected abstract long querySwapTotal();

    /**
     * Reads {@code vm.swap_size} via the subclass's sysctl mechanism. DragonFly BSD reports total swap here, in pages,
     * instead of {@code vm.swap_total}.
     *
     * @return the total swap size in pages, or 0 if unavailable
     */
    protected abstract long querySwapSizePages();

    /**
     * Reads {@code vm.stats.vm.v_swappgsin} via the subclass's sysctl mechanism.
     *
     * @return the cumulative pages-in count
     */
    protected abstract long queryPagesIn();

    /**
     * Reads {@code vm.stats.vm.v_swappgsout} via the subclass's sysctl mechanism.
     *
     * @return the cumulative pages-out count
     */
    protected abstract long queryPagesOut();

    private long querySwapUsed() {
        // DragonFly BSD counts the free swap pages; FreeBSD keeps each swap device's use in the vm.swap_info table
        long pages = -1L;
        if (DRAGONFLY) {
            pages = dragonFlySwapUsedPages();
        } else {
            pages = querySwapInfoUsedPages();
        }
        if (pages >= 0L) {
            return pages * global.getPageSize();
        }
        // swapinfo -k prints the used KB in column 2
        return sumSwapUsed(ExecutingCommand.runNative("swapinfo -k"));
    }

    private long dragonFlySwapUsedPages() {
        // swapon raises both counters, so a free count read across a change in size would count the added swap as
        // used. Read the size on both sides of the free count, and use the pair only if the size held
        for (int attempt = 0; attempt < 3; attempt++) {
            long size = querySwapSizePages();
            long free = querySwapFreePages();
            if (free >= 0L && size >= free && size == querySwapSizePages()) {
                return size - free;
            }
        }
        return -1L;
    }

    /**
     * Reads {@code vm.swap_free} via the subclass's sysctl mechanism. DragonFly BSD reports free swap here, in pages;
     * FreeBSD has no such sysctl.
     *
     * @return the free swap in pages, or a negative value if unavailable
     */
    protected abstract long querySwapFreePages();

    /**
     * Sums the pages in use on every swap device, from the {@code vm.swap_info.<n>} entries FreeBSD's {@code swapinfo}
     * reads, each a {@code struct xswdev} that {@link #xswdevUsedPages(ByteBuffer)} parses. The entries are numbered
     * from 0 and end where the sysctl fails.
     *
     * @return the pages in use, 0 if there are no swap devices, or a negative value if the table cannot be read
     */
    protected abstract long querySwapInfoUsedPages();

    /**
     * Reads the pages in use from one FreeBSD {@code struct xswdev}.
     *
     * @param xswdev the structure as the kernel returned it, in native byte order, positioned at its start
     * @return the pages in use, or a negative value if the structure is too short or of a version not parsed here
     */
    protected static long xswdevUsedPages(ByteBuffer xswdev) {
        ByteBuffer buf = xswdev.duplicate().order(ByteOrder.nativeOrder());
        if (buf.remaining() < XSWDEV_SIZE || buf.getInt(buf.position()) != XSWDEV_VERSION) {
            return -1L;
        }
        return Integer.toUnsignedLong(buf.getInt(buf.position() + XSWDEV_USED_OFFSET));
    }

    /**
     * Aggregates the "Used" column across every {@code swapinfo -k} device row. If a "Total" summary row is present
     * (e.g. when invoked with {@code -h} or {@code -T}) its value takes precedence; otherwise per-device rows are
     * summed. The header row and blank lines are skipped.
     *
     * @param swapInfoLines all lines from {@code swapinfo -k}, including the header
     * @return the total bytes of swap currently in use
     */
    static long sumSwapUsed(List<String> swapInfoLines) {
        long sum = 0L;
        long totalRow = -1L;
        for (String line : swapInfoLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("Device")) {
                continue;
            }
            if (trimmed.startsWith("Total")) {
                totalRow = parseSwapUsed(trimmed);
                continue;
            }
            sum += parseSwapUsed(trimmed);
        }
        return totalRow >= 0L ? totalRow : sum;
    }

    /**
     * Extracts the "Used" column (index 2) from a single {@code swapinfo -k} data row and converts the KB value to
     * bytes. Returns 0 when the line is too short to be valid (fewer than 5 whitespace-separated columns).
     *
     * @param swapInfoRow a single data row from {@code swapinfo -k} (caller should trim leading whitespace)
     * @return the bytes used on this swap device
     */
    static long parseSwapUsed(String swapInfoRow) {
        String[] split = ParseUtil.whitespaces.split(swapInfoRow, -1);
        if (split.length < 5) {
            return 0L;
        }
        return ParseUtil.parseLongOrDefault(split[2], 0L) << 10;
    }
}
