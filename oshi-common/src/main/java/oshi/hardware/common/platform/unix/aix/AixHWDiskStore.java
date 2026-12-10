/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.aix;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatDisk;
import oshi.driver.common.unix.aix.Ls;
import oshi.driver.common.unix.aix.Lscfg;
import oshi.driver.common.unix.aix.Lspv;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HWPartition;
import oshi.hardware.common.AbstractHWDiskStore;
import oshi.hardware.common.DiskInfoCache;
import oshi.util.Constants;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * AIX HWDiskStore. The JNA and FFM backends supply the {@code perfstat_disk} rows; the read/write split from total
 * transfers and block counts, and the monotonic-increase enforcement, are shared.
 */
@ThreadSafe
public final class AixHWDiskStore extends AbstractHWDiskStore {

    private static final DiskInfoCache<DiskInfo> DISK_INFO = new DiskInfoCache<>(info -> info.complete);

    private final Supplier<AixPerfstatDisk[]> diskStats;

    private AixHWDiskStore(String name, String model, String serial, long size, Supplier<AixPerfstatDisk[]> diskStats) {
        super(name, model, serial, size);
        this.diskStats = diskStats;
    }

    /**
     * Gets the disks on this machine.
     * <p>
     * The model, serial number and partitions come from {@code lscfg}, {@code lspv} and {@code ls}, which take tens of
     * milliseconds a disk, so they are read once and read again only when the set of disks changes.
     *
     * @param diskStats memoized supplier of the {@code perfstat_disk} rows
     * @return a list of {@link HWDiskStore} objects
     */
    public static List<HWDiskStore> getDisks(Supplier<AixPerfstatDisk[]> diskStats) {
        AixPerfstatDisk[] disks = diskStats.get();
        Set<String> names = new HashSet<>();
        for (AixPerfstatDisk disk : disks) {
            names.add(disk.name);
        }
        Map<String, DiskInfo> infos = DISK_INFO.get(names, n -> queryDiskInfo(disks));
        List<AixHWDiskStore> storeList = new ArrayList<>();
        for (AixPerfstatDisk disk : disks) {
            DiskInfo info = infos.get(disk.name);
            if (info == null) {
                continue;
            }
            AixHWDiskStore store = new AixHWDiskStore(disk.name, info.model, info.serial, disk.size << 20, diskStats);
            store.setPartitionList(info.partitions);
            store.updateAttributes();
            storeList.add(store);
        }
        return storeList.stream()
                .sorted(Comparator.comparingInt(
                        s -> s.getPartitions().isEmpty() ? Integer.MAX_VALUE : s.getPartitions().get(0).getMajor()))
                .collect(Collectors.toList());
    }

    private static Map<String, DiskInfo> queryDiskInfo(AixPerfstatDisk[] disks) {
        Map<String, Pair<Integer, Integer>> majMinMap = Ls.queryDeviceMajorMinor();
        Map<String, DiskInfo> infos = new HashMap<>();
        for (AixPerfstatDisk disk : disks) {
            List<String> lscfg = Lscfg.queryDevice(disk.name);
            Pair<@Nullable String, @Nullable String> ms = Lscfg.parseModelSerial(lscfg, disk.name);
            String model = ms.getA() == null ? disk.description : ms.getA();
            infos.put(disk.name,
                    new DiskInfo(model.isEmpty() ? Constants.UNKNOWN : model,
                            ParseUtil.getStringValueOrUnknown(ms.getB()),
                            Lspv.queryLogicalVolumes(disk.name, majMinMap), !lscfg.isEmpty()));
        }
        return infos;
    }

    /** A disk's model, serial number and partitions, and whether {@code lscfg} answered for it. */
    private static final class DiskInfo {
        private final String model;
        private final String serial;
        private final List<HWPartition> partitions;
        private final boolean complete;

        private DiskInfo(String model, String serial, List<HWPartition> partitions, boolean complete) {
            this.model = model;
            this.serial = serial;
            this.partitions = partitions;
            this.complete = complete;
        }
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
