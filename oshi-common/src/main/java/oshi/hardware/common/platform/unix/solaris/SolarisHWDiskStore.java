/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.solaris;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.solaris.disk.Iostat;
import oshi.driver.common.unix.solaris.disk.Lshal;
import oshi.driver.common.unix.solaris.disk.Prtvtoc;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HWPartition;
import oshi.hardware.common.AbstractHWDiskStore;
import oshi.hardware.common.DiskInfoCache;
import oshi.util.tuples.Quintet;

/**
 * Abstract base for Solaris HWDiskStore. The disk enumeration ({@link #getDisks}) and partition assembly are shared and
 * call the common {@code iostat}/{@code lshal}/{@code prtvtoc} drivers; the {@code kstat}-based per-disk I/O stats are
 * native and fetched by the JNA and FFM subclasses via {@link #queryStats()}.
 */
@ThreadSafe
public abstract class SolarisHWDiskStore extends AbstractHWDiskStore {

    /** Per-disk I/O stats the Solaris HAL reads. Both JNA and FFM concrete subclasses populate this. */
    public static final class DiskStats {
        public long reads;
        public long writes;
        public long readBytes;
        public long writeBytes;
        public long currentQueueLength;
        public long transferTime;
        public long timeStamp;
    }

    private static final DiskInfoCache<DiskInfo> DISK_INFO = new DiskInfoCache<>(info -> true);

    /** Creates a concrete (JNA or FFM) Solaris disk store. */
    @FunctionalInterface
    protected interface DiskStoreFactory {
        /**
         * Creates a platform-specific instance.
         *
         * @param name   the disk name
         * @param model  the model
         * @param serial the serial number
         * @param size   the size in bytes
         * @return the new instance
         */
        SolarisHWDiskStore create(String name, String model, String serial, long size);
    }

    /**
     * Constructs a new {@code SolarisHWDiskStore}.
     *
     * @param name   the disk name
     * @param model  the model
     * @param serial the serial number
     * @param size   the size in bytes
     */
    protected SolarisHWDiskStore(String name, String model, String serial, long size) {
        super(name, model, serial, size);
    }

    @Override
    public synchronized boolean updateAttributes() {
        this.timeStamp = System.currentTimeMillis();
        DiskStats stats = queryStats();
        if (stats == null) {
            return false;
        }
        this.reads = stats.reads;
        this.writes = stats.writes;
        this.readBytes = stats.readBytes;
        this.writeBytes = stats.writeBytes;
        this.currentQueueLength = stats.currentQueueLength;
        this.transferTime = stats.transferTime;
        this.timeStamp = stats.timeStamp;
        return true;
    }

    /**
     * Gets the disks on this machine, building each store with the given concrete factory.
     * <p>
     * Each call lists the disks with {@code iostat -er}. Their models, serial numbers, sizes and partitions take
     * several more commands, {@code prtvtoc} once a disk, so they are read once and read again only when the set of
     * disks changes. A disk relabeled while the same disks stay attached keeps the partitions read before. A read that
     * misses a listed disk, as when {@code iostat -Er} fails, is not kept.
     *
     * @param factory creates the platform-specific store instances
     * @return a list of {@link HWDiskStore} objects representing the disks
     */
    protected static List<HWDiskStore> getDisks(DiskStoreFactory factory) {
        List<String> diskList = Iostat.queryDiskList();
        Map<String, DiskInfo> infos = DISK_INFO.get(Iostat.parseDiskNames(diskList), n -> queryDiskInfo(diskList));
        List<HWDiskStore> storeList = new ArrayList<>();
        for (Entry<String, DiskInfo> entry : infos.entrySet()) {
            DiskInfo info = entry.getValue();
            SolarisHWDiskStore store = factory.create(entry.getKey(), info.model, info.serial, info.size);
            store.setPartitionList(info.partitions);
            store.updateAttributes();
            storeList.add(store);
        }
        return storeList;
    }

    private static Map<String, DiskInfo> queryDiskInfo(List<String> diskList) {
        // Create map to correlate disk name with block device mount point for later use in partition info
        Map<String, String> deviceMap = Iostat.queryPartitionToMountMap(diskList);

        // Run lshal, if available, to get block device major (we'll use partition # for minor)
        Map<String, Integer> majorMap = Lshal.queryDiskToMajorMap();

        // Create map of model, vendor, product, serial, size
        // We'll use Model if available, otherwise Vendor+Product
        Map<String, Quintet<String, String, String, String, Long>> deviceStringMap = Iostat
                .queryDeviceStrings(deviceMap.keySet());

        Map<String, DiskInfo> infos = new HashMap<>();
        for (Entry<String, Quintet<String, String, String, String, Long>> entry : deviceStringMap.entrySet()) {
            String storeName = entry.getKey();
            Quintet<String, String, String, String, Long> val = entry.getValue();
            String model = val.getA().isEmpty() ? (val.getB() + " " + val.getC()).trim() : val.getA();
            List<HWPartition> partitions = Collections.unmodifiableList(
                    Prtvtoc.queryPartitions(deviceMap.getOrDefault(storeName, ""), majorMap.getOrDefault(storeName, 0))
                            .stream().sorted(Comparator.comparing(HWPartition::getName)).collect(Collectors.toList()));
            infos.put(storeName, new DiskInfo(model, val.getD(), val.getE(), partitions));
        }
        return infos;
    }

    /** A disk's model, serial number, size and partitions. */
    private static final class DiskInfo {
        private final String model;
        private final String serial;
        private final long size;
        private final List<HWPartition> partitions;

        private DiskInfo(String model, String serial, long size, List<HWPartition> partitions) {
            this.model = model;
            this.serial = serial;
            this.size = size;
            this.partitions = partitions;
        }
    }

    /**
     * Looks up this disk's per-disk I/O stats from the subclass's kstat data source.
     *
     * @return stats POJO, or {@code null} if no entry was found for this disk name
     */
    protected abstract @Nullable DiskStats queryStats();
}
