/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.solaris.disk;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.tuples.Quintet;

/**
 * Utility to query iostat
 */
@ThreadSafe
public final class Iostat {

    // Note uppercase E
    private static final String IOSTAT_ER_DETAIL = "iostat -Er";

    // Note lowercase e
    private static final String IOSTAT_ER = "iostat -er";
    // Sample output:
    // errors
    // device,s/w,h/w,trn,tot
    // cmdk0,0,0,0,0
    // sd0,0,0,0

    // Note lowercase e
    private static final String IOSTAT_ERN = "iostat -ern";
    // Sample output:
    // errors
    // s/w,h/w,trn,tot,device
    // 0,0,0,0,c1d0
    // 0,0,0,0,c1t1d0

    private static final String DEVICE_HEADER = "device";

    private Iostat() {
    }

    /**
     * Runs {@code iostat -er}, which lists the disks by name.
     *
     * @return the lines of output
     */
    public static List<String> queryDiskList() {
        return ExecutingCommand.runNative(IOSTAT_ER);
    }

    /**
     * Parses the disk names from the output of {@code iostat -er}.
     *
     * @param mountNames the lines of output from {@code iostat -er} (device name in first column)
     * @return the disk names
     */
    public static Set<String> parseDiskNames(List<String> mountNames) {
        Set<String> names = new HashSet<>();
        for (String disk : mountNames) {
            String[] diskSplit = disk.split(",", -1);
            if (diskSplit.length >= 5 && !DEVICE_HEADER.equals(diskSplit[0])) {
                names.add(diskSplit[0]);
            }
        }
        return names;
    }

    /**
     * Query iostat to map partitions to mount points
     *
     * @return A map with partitions as the key and mount points as the value
     */
    public static Map<String, String> queryPartitionToMountMap() {
        return queryPartitionToMountMap(queryDiskList());
    }

    /**
     * Query iostat to map partitions to mount points, given the disks {@code iostat -er} already listed
     *
     * @param mountNames the lines of output from {@code iostat -er}
     * @return A map with partitions as the key and mount points as the value
     */
    public static Map<String, String> queryPartitionToMountMap(List<String> mountNames) {
        // Run iostat -ern to get the same list by mount point.
        List<String> mountPoints = ExecutingCommand.runNative(IOSTAT_ERN);
        return parsePartitionToMountMap(mountNames, mountPoints);
    }

    /**
     * Parses the output of {@code iostat -er} and {@code iostat -ern} into a partition-to-mount-point map.
     *
     * @param mountNames  the lines of output from {@code iostat -er} (device name in first column)
     * @param mountPoints the lines of output from {@code iostat -ern} (device name in last column)
     * @return A map with partitions as the key and mount points as the value
     */
    static Map<String, String> parsePartitionToMountMap(List<String> mountNames, List<String> mountPoints) {
        // Create map to correlate disk name with block device mount point for
        // later use in partition info
        Map<String, String> deviceMap = new HashMap<>();

        String disk;
        for (int i = 0; i < mountNames.size() && i < mountPoints.size(); i++) {
            // Map disk
            disk = mountNames.get(i);
            String[] diskSplit = disk.split(",", -1);
            if (diskSplit.length >= 5 && !DEVICE_HEADER.equals(diskSplit[0])) {
                String mount = mountPoints.get(i);
                String[] mountSplit = mount.split(",", -1);
                if (mountSplit.length >= 5 && !DEVICE_HEADER.equals(mountSplit[4])) {
                    deviceMap.put(diskSplit[0], mountSplit[4]);
                }
            }
        }
        return deviceMap;
    }

    /**
     * Query iostat to map detailed drive information
     *
     * @param diskSet A set of valid disk names; others will be ignored
     * @return A map with disk name as the key and a quintet of model, vendor, product, serial, size as the value
     */
    public static Map<String, Quintet<String, String, String, String, Long>> queryDeviceStrings(Set<String> diskSet) {
        return parseDeviceStrings(ExecutingCommand.runNative(IOSTAT_ER_DETAIL), diskSet);
    }

    /**
     * Parses the output of {@code iostat -Er} into a map of detailed drive information.
     *
     * @param iostat  the lines of output from {@code iostat -Er}
     * @param diskSet A set of valid disk names; others will be ignored
     * @return A map with disk name as the key and a quintet of model, vendor, product, serial, size as the value
     */
    static Map<String, Quintet<String, String, String, String, Long>> parseDeviceStrings(List<String> iostat,
            Set<String> diskSet) {
        Map<String, Quintet<String, String, String, String, Long>> deviceParamMap = new HashMap<>();
        // We'll use Model if available, otherwise Vendor+Product
        String diskName = null;
        String model = "";
        String vendor = "";
        String product = "";
        String serial = "";
        long size = 0;
        for (String line : iostat) {
            // The -r switch enables comma delimited for easy parsing!
            // No guarantees on which line the results appear so we'll nest
            // a loop iterating on the comma splits
            String[] split = line.split(",", -1);
            for (String keyValue : split) {
                keyValue = keyValue.trim();
                // If entry is tne name of a disk, this is beginning of new
                // output for that disk.
                if (diskSet.contains(keyValue)) {
                    // First, if we have existing output from previous,
                    // update
                    if (diskName != null) {
                        deviceParamMap.put(diskName, new Quintet<>(model, vendor, product, serial, size));
                    }
                    // Reset values for next iteration
                    diskName = keyValue;
                    model = "";
                    vendor = "";
                    product = "";
                    serial = "";
                    size = 0L;
                    continue;
                }
                // Otherwise update variables
                if (keyValue.startsWith("Model:")) {
                    model = keyValue.replace("Model:", "").trim();
                } else if (keyValue.startsWith("Serial No:")) {
                    serial = keyValue.replace("Serial No:", "").trim();
                } else if (keyValue.startsWith("Vendor:")) {
                    vendor = keyValue.replace("Vendor:", "").trim();
                } else if (keyValue.startsWith("Product:")) {
                    product = keyValue.replace("Product:", "").trim();
                } else if (keyValue.startsWith("Size:")) {
                    // Size: 1.23GB <1227563008 bytes>
                    String[] bytes = keyValue.split("<", -1);
                    if (bytes.length > 1) {
                        bytes = ParseUtil.whitespaces.split(bytes[1], -1);
                        size = ParseUtil.parseLongOrDefault(bytes[0], 0L);
                    }
                }
            }
            // At end of output update last entry
            if (diskName != null) {
                deviceParamMap.put(diskName, new Quintet<>(model, vendor, product, serial, size));
            }
        }
        return deviceParamMap;
    }
}
