/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.aix;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatDisk;
import oshi.driver.common.unix.aix.Ls;
import oshi.driver.common.unix.aix.Lscfg;
import oshi.driver.common.unix.aix.Lspv;
import oshi.hardware.HWDiskStore;
import oshi.hardware.common.AbstractHWDiskStore;
import oshi.util.Constants;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * AIX HWDiskStore. The JNA and FFM backends supply the {@code perfstat_disk} rows; the read/write split from total
 * transfers and block counts, and the monotonic-increase enforcement, are shared.
 */
@ThreadSafe
public final class AixHWDiskStore extends AbstractHWDiskStore {

    private final Supplier<AixPerfstatDisk[]> diskStats;

    private AixHWDiskStore(String name, String model, String serial, long size, Supplier<AixPerfstatDisk[]> diskStats) {
        super(name, model, serial, size);
        this.diskStats = diskStats;
    }

    /**
     * Gets the disks on this machine.
     *
     * @param diskStats memoized supplier of the {@code perfstat_disk} rows
     * @return a list of {@link HWDiskStore} objects
     */
    public static List<HWDiskStore> getDisks(Supplier<AixPerfstatDisk[]> diskStats) {
        Map<String, Pair<Integer, Integer>> majMinMap = Ls.queryDeviceMajorMinor();
        List<AixHWDiskStore> storeList = new ArrayList<>();
        for (AixPerfstatDisk disk : diskStats.get()) {
            Pair<@Nullable String, @Nullable String> ms = Lscfg.queryModelSerial(disk.name);
            String model = ms.getA() == null ? disk.description : ms.getA();
            String serial = ParseUtil.getStringValueOrUnknown(ms.getB());
            AixHWDiskStore store = new AixHWDiskStore(disk.name, model.isEmpty() ? Constants.UNKNOWN : model, serial,
                    disk.size << 20, diskStats);
            store.setPartitionList(Lspv.queryLogicalVolumes(disk.name, majMinMap));
            store.updateAttributes();
            storeList.add(store);
        }
        return storeList.stream()
                .sorted(Comparator.comparingInt(
                        s -> s.getPartitions().isEmpty() ? Integer.MAX_VALUE : s.getPartitions().get(0).getMajor()))
                .collect(Collectors.toList());
    }

    @Override
    public synchronized boolean updateAttributes() {
        AixPerfstatDisk stats = queryStats();
        if (stats == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        long blks = stats.rblks + stats.wblks;
        if (blks == 0L) {
            // No block-split info: attribute all transfers to reads, but stay monotonic with the
            // non-zero branch below — never decrease a previously-reported counter.
            if (stats.xfers > getReads()) {
                this.reads = stats.xfers;
            }
        } else {
            long approximateReads = Math.round(stats.xfers * stats.rblks / (double) blks);
            long approximateWrites = stats.xfers - approximateReads;
            if (approximateReads > getReads()) {
                this.reads = approximateReads;
            }
            if (approximateWrites > getWrites()) {
                this.writes = approximateWrites;
            }
        }
        this.readBytes = stats.rblks * stats.bsize;
        this.writeBytes = stats.wblks * stats.bsize;
        this.currentQueueLength = stats.qdepth;
        this.transferTime = stats.time;
        this.timeStamp = now;
        return true;
    }

    private @Nullable AixPerfstatDisk queryStats() {
        for (AixPerfstatDisk stat : diskStats.get()) {
            if (stat.name.equals(this.getName())) {
                return stat;
            }
        }
        return null;
    }
}
