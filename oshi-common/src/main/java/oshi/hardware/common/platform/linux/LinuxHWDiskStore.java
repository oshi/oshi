/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HWPartition;
import oshi.hardware.common.AbstractHWDiskStore;
import oshi.util.FileUtil;
import oshi.util.Memoizer;
import oshi.util.ParseUtil;
import oshi.util.Util;
import oshi.util.linux.DevPath;
import oshi.util.linux.ProcPath;
import oshi.util.linux.SysPath;

/**
 * Linux hard disk implementation.
 */
@ThreadSafe
public abstract class LinuxHWDiskStore extends AbstractHWDiskStore {

    /** Sysfs block device type. */
    protected static final String BLOCK = "block";
    /** Sysfs disk device type. */
    protected static final String DISK = "disk";
    /** Sysfs partition device type. */
    protected static final String PARTITION = "partition";

    /** Sysfs stat file name. */
    protected static final String STAT = "stat";
    /** Sysfs size file name. */
    protected static final String SIZE = "size";
    /** Udev MINOR property. */
    protected static final String MINOR = "MINOR";
    /** Udev MAJOR property. */
    protected static final String MAJOR = "MAJOR";

    /** Udev filesystem type property. */
    protected static final String ID_FS_TYPE = "ID_FS_TYPE";
    /** Udev filesystem UUID property. */
    protected static final String ID_FS_UUID = "ID_FS_UUID";
    /** Udev filesystem label property. */
    protected static final String ID_FS_LABEL = "ID_FS_LABEL";
    /** Udev model property. */
    protected static final String ID_MODEL = "ID_MODEL";
    /** Udev serial number property. */
    protected static final String ID_SERIAL_SHORT = "ID_SERIAL_SHORT";

    /** Device-mapper UUID property. */
    protected static final String DM_UUID = "DM_UUID";
    /** Device-mapper name property. */
    protected static final String DM_NAME = "DM_NAME";
    /** Device-mapper volume group name property. */
    protected static final String DM_VG_NAME = "DM_VG_NAME";
    /** Device-mapper logical volume name property. */
    protected static final String DM_LV_NAME = "DM_LV_NAME";
    /** Logical volume group description string. */
    protected static final String LOGICAL_VOLUME_GROUP = "Logical Volume Group";
    /** Encrypted volume description string. */
    protected static final String ENCRYPTED_VOLUME = "Encrypted Volume";
    /** Device-mapper description string. */
    protected static final String DEVICE_MAPPER = "Device Mapper";

    /** Sector size in bytes. */
    protected static final int SECTORSIZE = 512;

    /** Ordering array for parsing udev stat fields. */
    protected static final int[] UDEV_STAT_ORDERS = buildUdevStatOrders();

    // UdevStat.ordinal() only indexes this class's own lookup table, built from UdevStat.values() itself
    @SuppressWarnings("EnumOrdinal")
    private static int[] buildUdevStatOrders() {
        int[] orders = new int[UdevStat.values().length];
        for (UdevStat stat : UdevStat.values()) {
            orders[stat.ordinal()] = stat.getOrder();
        }
        return orders;
    }

    /** Number of fields in udev stat output. */
    protected static final int UDEV_STAT_LENGTH;
    static {
        String stat = FileUtil.getStringFromFile(ProcPath.DISKSTATS);
        int statLength = 11;
        if (!stat.isEmpty()) {
            statLength = ParseUtil.countStringToLongArray(stat, ' ');
        }
        UDEV_STAT_LENGTH = statLength;
    }

    private final Supplier<Optional<List<String>>> backingStores = Memoizer
            .memoize(() -> readBackingStores(SysPath.BLOCK, getName()));

    /**
     * Creates a LinuxHWDiskStore with unknown disk type.
     *
     * @param name   the disk name
     * @param model  the disk model
     * @param serial the serial number
     * @param size   the disk size in bytes
     */
    protected LinuxHWDiskStore(String name, String model, String serial, long size) {
        super(name, model, serial, size);
        setPartitionList(new ArrayList<>());
    }

    /**
     * Creates a LinuxHWDiskStore.
     *
     * @param name     the disk name
     * @param model    the disk model
     * @param serial   the serial number
     * @param size     the disk size in bytes
     * @param diskType the disk type
     */
    protected LinuxHWDiskStore(String name, String model, String serial, long size, String diskType) {
        super(name, model, serial, size, diskType);
        setPartitionList(new ArrayList<>());
    }

    @Override
    public Optional<List<String>> getBackingStores() {
        return backingStores.get();
    }

    /**
     * Reads the stores a disk is built on from its sysfs {@code slaves} directory, which the kernel populates for a
     * device-mapper, md RAID, or other stacked block device. A slave that has its own {@code /sys/block} entry is a
     * whole disk; any other is a partition. Package-private for testing.
     *
     * Entries are device names below {@link DevPath#NODE_ROOT}, matching the names every backend gives its disks and
     * partitions.
     *
     * @param sysBlock the sysfs block directory, normally {@link SysPath#BLOCK}
     * @param name     the disk name, a device node path such as {@code /dev/dm-0}
     * @return the backing stores, sorted, or empty if the disk's sysfs entry could not be read
     */
    static Optional<List<String>> readBackingStores(String sysBlock, String name) {
        if (!name.startsWith(DevPath.NODE_ROOT)) {
            return Optional.empty();
        }
        File[] slaves = new File(sysBlock + toSysfsName(name.substring(DevPath.NODE_ROOT.length())) + "/slaves")
                .listFiles();
        if (slaves == null) {
            return Optional.empty();
        }
        List<String> stores = new ArrayList<>();
        for (File slave : slaves) {
            String slaveName = slave.getName();
            StoreKind kind = new File(sysBlock + slaveName).exists() ? StoreKind.DISK : StoreKind.PARTITION;
            stores.add(kind.entry(DevPath.NODE_ROOT + toDevName(slaveName)));
        }
        stores.sort(null);
        return Optional.of(Collections.unmodifiableList(stores));
    }

    /**
     * Converts a sysfs block device name to its path below the device root. sysfs spells a slash in a device name as
     * {@code !}, as in {@code cciss!c0d0} for {@code /dev/cciss/c0d0}.
     *
     * @param sysfsName the name of the device's sysfs entry
     * @return the device's path relative to the device root
     */
    protected static String toDevName(String sysfsName) {
        return sysfsName.replace('!', '/');
    }

    /**
     * Converts a device's path below the device root to the name of its sysfs entry; the inverse of
     * {@link #toDevName(String)}.
     *
     * @param devName the device's path relative to the device root
     * @return the name of the device's sysfs entry
     */
    protected static String toSysfsName(String devName) {
        return devName.replace('/', '!');
    }

    /**
     * Gets the mutable partition list for building.
     *
     * @return the mutable partition list
     */
    protected List<HWPartition> getMutablePartitionList() {
        return getPartitions();
    }

    /**
     * Computes and sets disk statistics from a stat string.
     *
     * @param store   the disk store to update
     * @param devstat the stat string from sysfs or /proc/diskstats
     */
    // UdevStat.ordinal() only indexes UDEV_STAT_ORDERS/devstatArray, both built from UdevStat.values() itself
    @SuppressWarnings("EnumOrdinal")
    protected static void computeDiskStats(LinuxHWDiskStore store, String devstat) {
        long[] devstatArray = ParseUtil.parseStringToLongArray(devstat, UDEV_STAT_ORDERS, UDEV_STAT_LENGTH, ' ');
        store.setDiskStats(devstatArray[UdevStat.READS.ordinal()],
                devstatArray[UdevStat.READ_BYTES.ordinal()] * SECTORSIZE, devstatArray[UdevStat.WRITES.ordinal()],
                devstatArray[UdevStat.WRITE_BYTES.ordinal()] * SECTORSIZE,
                devstatArray[UdevStat.QUEUE_LENGTH.ordinal()], devstatArray[UdevStat.ACTIVE_MS.ordinal()],
                System.currentTimeMillis());
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads this disk's own {@code stat} file in sysfs, whichever way the disk was enumerated: udev's {@code stat}
     * attribute is that same file, and enumerating every block device again to find this one costs far more.
     */
    @Override
    public synchronized boolean updateAttributes() {
        return updateAttributes(SysPath.BLOCK);
    }

    /**
     * Updates this disk's statistics from its {@code stat} file under the given sysfs block directory. Package-private
     * for testing.
     *
     * @param sysBlock the sysfs block directory, normally {@link SysPath#BLOCK}
     * @return true if the statistics were read, false if the disk's {@code stat} file is missing or empty
     */
    synchronized boolean updateAttributes(String sysBlock) {
        String sysfsName = toSysfsName(getName().substring(DevPath.NODE_ROOT.length()));
        String statStr = FileUtil.getStringFromFile(sysBlock + sysfsName + "/" + STAT).trim();
        if (statStr.isEmpty()) {
            return false;
        }
        computeDiskStats(this, statStr);
        return true;
    }

    /**
     * Reads /proc/mounts into a map of device to mount point.
     *
     * @return a map of device paths to mount points
     */
    protected static Map<String, String> readMountsMap() {
        return parseMountsMap(FileUtil.readFile(ProcPath.MOUNTS));
    }

    /**
     * Parses {@code /proc/mounts} lines into a map of device to mount point. A device mounted more than once maps to
     * its first mount, which precedes any bind mounts of it. Package-private for testing.
     *
     * @param mounts the lines of {@code /proc/mounts}
     * @return a map of device paths to mount points, with the kernel's octal escapes decoded
     */
    static Map<String, String> parseMountsMap(List<String> mounts) {
        Map<String, String> mountsMap = new HashMap<>();
        for (String mount : mounts) {
            String[] split = ParseUtil.whitespaces.split(mount, -1);
            if (split.length < 2 || !split[0].startsWith(DevPath.NODE_ROOT)) {
                continue;
            }
            mountsMap.putIfAbsent(ParseUtil.unescapeOctal(split[0]), ParseUtil.unescapeOctal(split[1]));
        }
        return mountsMap;
    }

    /**
     * Splits an LVM device-mapper name into its volume group and logical volume names, as {@code dmsetup splitname}
     * does for the udev rules that set {@link #DM_VG_NAME} and {@link #DM_LV_NAME}. A single hyphen separates the
     * names, and a doubled hyphen stands for a hyphen within one, so {@code my--vg-root} is volume group {@code my-vg}
     * and logical volume {@code root}. Any further component is an LVM layer such as {@code real} or {@code cow}, which
     * is not part of either name.
     *
     * @param dmName the device-mapper name
     * @return the volume group and logical volume names, either of which is empty if the name does not carry it
     */
    protected static String[] splitLvmDmName(String dmName) {
        String[] names = { "", "" };
        StringBuilder sb = new StringBuilder();
        int component = 0;
        int i = 0;
        while (i < dmName.length() && component < names.length) {
            char c = dmName.charAt(i++);
            if (c != '-') {
                sb.append(c);
            } else if (i < dmName.length() && dmName.charAt(i) == '-') {
                sb.append('-');
                i++;
            } else {
                names[component++] = sb.toString();
                sb.setLength(0);
            }
        }
        if (component < names.length) {
            names[component] = sb.toString();
        }
        return names;
    }

    /**
     * Gets the partition name for a device-mapper device.
     *
     * @param vgName the volume group name
     * @param lvName the logical volume name
     * @return the partition name path
     */
    protected static String getPartitionNameForDmDevice(String vgName, String lvName) {
        return DevPath.NODE_ROOT + vgName + '/' + lvName;
    }

    /**
     * Gets the mount point path for a device-mapper device.
     *
     * @param vgName the volume group name
     * @param lvName the logical volume name
     * @return the mount point path
     */
    protected static String getMountPointOfDmDevice(String vgName, String lvName) {
        return DevPath.MAPPER + vgName + '-' + lvName;
    }

    /**
     * Gets the model description for a device-mapper device.
     *
     * @param dmUuid the device-mapper UUID
     * @return the model description
     */
    protected static String getModelForDmDevice(@Nullable String dmUuid) {
        if (isLogicalVolume(dmUuid)) {
            return LOGICAL_VOLUME_GROUP;
        } else if (isEncryptedVolume(dmUuid)) {
            return ENCRYPTED_VOLUME;
        }
        return DEVICE_MAPPER;
    }

    /**
     * Checks whether a device-mapper UUID identifies an LVM logical volume.
     *
     * @param dmUuid the device-mapper UUID
     * @return whether the UUID identifies an LVM logical volume
     */
    protected static boolean isLogicalVolume(@Nullable String dmUuid) {
        return dmUuid != null && dmUuid.startsWith("LVM-");
    }

    /**
     * Checks whether a device-mapper UUID identifies an encrypted volume.
     *
     * @param dmUuid the device-mapper UUID
     * @return whether the UUID identifies an encrypted volume
     */
    protected static boolean isEncryptedVolume(@Nullable String dmUuid) {
        return dmUuid != null && dmUuid.startsWith("CRYPT-");
    }

    /**
     * Gets the preferred path for a device-mapper device.
     *
     * @param dmName  the device-mapper name
     * @param devnode the device node path
     * @return the device path
     */
    protected static String getDmDevicePath(@Nullable String dmName, String devnode) {
        return Util.isBlank(dmName) ? devnode : DevPath.MAPPER + dmName;
    }

    /**
     * Gets the mount point for a device-mapper device.
     *
     * @param mountsMap the map of device paths to mount points
     * @param dmName    the device-mapper name, or {@code null} if unnamed
     * @param devnode   the device node path
     * @param sysPath   the sysfs path for the device
     * @return the mount point or dependent device names
     */
    protected static String getMountPointForDmDevice(Map<String, String> mountsMap, @Nullable String dmName,
            String devnode, String sysPath) {
        String devicePath = getDmDevicePath(dmName, devnode);
        String mountPoint = mountsMap.get(devicePath);
        if (mountPoint != null) {
            return mountPoint;
        }
        if (!devicePath.equals(devnode)) {
            mountPoint = mountsMap.get(devnode);
            if (mountPoint != null) {
                return mountPoint;
            }
        }
        return getDependentNamesFromHoldersDirectory(sysPath);
    }

    /**
     * Adds a partition entry for a supported device-mapper device.
     *
     * @param store     the disk store to update
     * @param mountsMap the map of device paths to mount points
     * @param dmUuid    the device-mapper UUID, or {@code null} if the device has none
     * @param vgName    the LVM volume group name, or {@code null} if not an LVM volume
     * @param lvName    the LVM logical volume name, or {@code null} if not an LVM volume
     * @param dmName    the device-mapper name
     * @param devnode   the device node path
     * @param sysname   the sysfs device name
     * @param sysPath   the sysfs path for the device
     * @param fsType    the filesystem type, or {@code null} if unknown
     * @param fsUuid    the filesystem UUID, or {@code null} if unknown
     * @param fsLabel   the filesystem label, or {@code null} if unknown
     * @param size      the partition size in bytes
     * @param major     the major device ID
     * @param minor     the minor device ID
     */
    protected static void addDeviceMapperPartition(LinuxHWDiskStore store, Map<String, String> mountsMap,
            @Nullable String dmUuid, @Nullable String vgName, @Nullable String lvName, @Nullable String dmName,
            String devnode, String sysname, String sysPath, @Nullable String fsType, @Nullable String fsUuid,
            @Nullable String fsLabel, long size, int major, int minor) {
        if (isLogicalVolume(dmUuid) && !Util.isBlank(vgName) && !Util.isBlank(lvName)) {
            // The isBlank guards above already establish these, but a predicate does not narrow for the analyzer;
            // the normalizer's return type does.
            String vg = ParseUtil.getStringValueOrEmpty(vgName);
            String lv = ParseUtil.getStringValueOrEmpty(lvName);
            store.getMutablePartitionList().add(new HWPartition(getPartitionNameForDmDevice(vg, lv), sysname,
                    fsType == null ? PARTITION : fsType, ParseUtil.getStringValueOrEmpty(fsUuid),
                    ParseUtil.getStringValueOrEmpty(fsLabel), size, major, minor, getMountPointOfDmDevice(vg, lv)));
        } else if (isEncryptedVolume(dmUuid)) {
            String name = getDmDevicePath(dmName, devnode);
            store.getMutablePartitionList()
                    .add(new HWPartition(name, sysname, fsType == null ? PARTITION : fsType,
                            ParseUtil.getStringValueOrEmpty(fsUuid), ParseUtil.getStringValueOrEmpty(fsLabel), size,
                            major, minor, getMountPointForDmDevice(mountsMap, dmName, devnode, sysPath)));
        }
    }

    /**
     * Gets dependent device names from the holders directory.
     *
     * @param sysPath the sysfs path for the device
     * @return space-separated holder names, or empty string
     */
    protected static String getDependentNamesFromHoldersDirectory(String sysPath) {
        File holdersDir = new File(sysPath + "/holders");
        File[] holders = holdersDir.listFiles();
        if (holders != null) {
            return Arrays.stream(holders).map(File::getName).collect(Collectors.joining(" "));
        }
        return "";
    }

    /**
     * Sorts and makes partition lists unmodifiable for all disk stores.
     *
     * @param result the list of disk stores to finalize
     */
    protected static void finalizePartitions(List<HWDiskStore> result) {
        for (HWDiskStore hwds : result) {
            LinuxHWDiskStore store = (LinuxHWDiskStore) hwds;
            store.setPartitionList(Collections.unmodifiableList(store.getPartitions().stream()
                    .sorted(java.util.Comparator.comparing(HWPartition::getName)).collect(Collectors.toList())));
        }
    }

    /**
     * Field ordering in udev stat output.
     */
    protected enum UdevStat {
        /** Number of reads completed. */
        READS(0),
        /** Number of sectors read. */
        READ_BYTES(2),
        /** Number of writes completed. */
        WRITES(4),
        /** Number of sectors written. */
        WRITE_BYTES(6),
        /** Number of I/Os currently in progress. */
        QUEUE_LENGTH(8),
        /** Time spent doing I/Os in milliseconds. */
        ACTIVE_MS(9);

        private final int order;

        /**
         * Gets the field order index.
         *
         * @return the order
         */
        public int getOrder() {
            return this.order;
        }

        UdevStat(int order) {
            this.order = order;
        }
    }
}
