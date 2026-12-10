/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.mac;

import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.ffm.platform.mac.MacSystem.F_MNTONNAME;
import static oshi.ffm.platform.mac.MacSystem.STATFS;
import static oshi.util.ExceptionUtil.getOrDefault;
import static oshi.util.ExceptionUtil.runOrLog;
import static oshi.util.LogLevel.DEBUG;
import static oshi.util.LogLevel.ERROR;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.mac.disk.FsstatFFM;
import oshi.ffm.platform.mac.CoreFoundation.CFAllocatorRef;
import oshi.ffm.platform.mac.CoreFoundation.CFDictionaryRef;
import oshi.ffm.platform.mac.CoreFoundation.CFMutableDictionaryRef;
import oshi.ffm.platform.mac.CoreFoundation.CFNumberRef;
import oshi.ffm.platform.mac.CoreFoundation.CFStringRef;
import oshi.ffm.platform.mac.CoreFoundation.CFTypeRef;
import oshi.ffm.platform.mac.CoreFoundationFunctions;
import oshi.ffm.platform.mac.DiskArbitration.DADiskRef;
import oshi.ffm.platform.mac.DiskArbitration.DASessionRef;
import oshi.ffm.platform.mac.IOKit.IOIterator;
import oshi.ffm.platform.mac.IOKit.IORegistryEntry;
import oshi.ffm.platform.mac.MacSystemFunctions;
import oshi.ffm.util.platform.mac.CFUtilFFM;
import oshi.ffm.util.platform.mac.IOKitUtilFFM;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HWPartition;
import oshi.hardware.common.platform.mac.MacHWDiskStore;
import oshi.util.ParseUtil;

/**
 * Mac hard disk FFM implementation.
 */
@ThreadSafe
public final class MacHWDiskStoreFFM extends MacHWDiskStore {

    private static final Logger LOG = LoggerFactory.getLogger(MacHWDiskStoreFFM.class);

    private MacHWDiskStoreFFM(String name, String model, String serial, long size, String diskType,
            Optional<List<String>> backingStores, DASessionRef session, Map<String, String> mountPointMap,
            Map<CFKey, CFStringRef> cfKeyMap) {
        super(name, model, serial, size, diskType, backingStores);
        updateDiskStats(session, mountPointMap, cfKeyMap);
    }

    @Override
    public synchronized boolean updateAttributes() {
        // No DiskArbitration session and no mount map: this reads the disk's counters, and the partition list they
        // were discovered alongside is not part of a statistics refresh. See updateDiskStats.
        try {
            Map<CFKey, CFStringRef> cfKeyMap = null;
            try {
                cfKeyMap = mapCFKeys();
                return updateDiskStats(null, Collections.emptyMap(), cfKeyMap);
            } finally {
                if (cfKeyMap != null) {
                    for (CFStringRef value : cfKeyMap.values()) {
                        value.release();
                    }
                }
            }
        } catch (Throwable _) {
            return false;
        }
    }

    /**
     * Reads this disk's transfer counters, and optionally rebuilds its partition list.
     *
     * @param session       a DiskArbitration session to name the partitions from, or {@code null} to read only the
     *                      counters and leave the partition list as it is
     * @param mountPointMap partition BSD name to mount point, unused when {@code session} is {@code null}
     * @param cfKeyMap      the CFString keys to look properties up by
     * @return true if the disk was found
     */
    private boolean updateDiskStats(@Nullable DASessionRef session, Map<String, String> mountPointMap,
            Map<CFKey, CFStringRef> cfKeyMap) {
        String bsdName = getName();
        MemorySegment matchingDict = IOKitUtilFFM.getBSDNameMatchingDict(bsdName);
        if (matchingDict == null || matchingDict.equals(MemorySegment.NULL)) {
            return false;
        }
        IOIterator driveListIter = IOKitUtilFFM.getMatchingServices(matchingDict);
        if (driveListIter == null) {
            return false;
        }
        try (driveListIter) {
            IORegistryEntry drive = driveListIter.next();
            if (drive == null) {
                return false;
            }
            try (drive) {
                if (!drive.conformsTo(IO_MEDIA)) {
                    LOG.error("Unable to find IOMedia device or parent for {}", bsdName);
                    return false;
                }
                IORegistryEntry parent = drive.getParentEntry("IOService");
                try {
                    if (parent != null && (parent.conformsTo("IOBlockStorageDriver")
                            || parent.conformsTo("AppleAPFSContainerScheme"))) {
                        MemorySegment propertiesSeg = parent.createCFProperties();
                        if (!propertiesSeg.equals(MemorySegment.NULL)) {
                            try (CFDictionaryRef properties = new CFDictionaryRef(propertiesSeg)) {
                                MemorySegment result = properties.getValue(cfKeyMap.get(CFKey.STATISTICS));
                                if (!result.equals(MemorySegment.NULL)) {
                                    MemorySegment statsSeg = result;
                                    this.timeStamp = System.currentTimeMillis();

                                    result = CFDictionaryRef.getValue(statsSeg, cfKeyMap.get(CFKey.READ_OPS));
                                    if (!result.equals(MemorySegment.NULL)) {
                                        this.reads = CFNumberRef.longValue(result);
                                    }
                                    result = CFDictionaryRef.getValue(statsSeg, cfKeyMap.get(CFKey.READ_BYTES));
                                    if (!result.equals(MemorySegment.NULL)) {
                                        this.readBytes = CFNumberRef.longValue(result);
                                    }
                                    result = CFDictionaryRef.getValue(statsSeg, cfKeyMap.get(CFKey.WRITE_OPS));
                                    if (!result.equals(MemorySegment.NULL)) {
                                        this.writes = CFNumberRef.longValue(result);
                                    }
                                    result = CFDictionaryRef.getValue(statsSeg, cfKeyMap.get(CFKey.WRITE_BYTES));
                                    if (!result.equals(MemorySegment.NULL)) {
                                        this.writeBytes = CFNumberRef.longValue(result);
                                    }

                                    MemorySegment readTimeResult = CFDictionaryRef.getValue(statsSeg,
                                            cfKeyMap.get(CFKey.READ_TIME));
                                    MemorySegment writeTimeResult = CFDictionaryRef.getValue(statsSeg,
                                            cfKeyMap.get(CFKey.WRITE_TIME));
                                    if (!readTimeResult.equals(MemorySegment.NULL)
                                            && !writeTimeResult.equals(MemorySegment.NULL)) {
                                        long xferTime = CFNumberRef.longValue(readTimeResult);
                                        xferTime += CFNumberRef.longValue(writeTimeResult);
                                        this.transferTime = xferTime / 1_000_000L;
                                    }
                                }
                            }
                        }
                    } else {
                        LOG.debug("Unable to find block storage driver properties for {}", bsdName);
                    }

                    if (session != null) {
                        updateDiskPartitions(drive, session, mountPointMap, cfKeyMap);
                    }
                } finally {
                    if (parent != null) {
                        parent.release();
                    }
                }
            }
        }
        return true;
    }

    /**
     * Rebuilds this disk's partition list from the IOMedia objects sharing its BSD unit.
     *
     * @param drive         this disk's IOMedia object
     * @param session       a DiskArbitration session to read each partition's media and volume names from
     * @param mountPointMap partition BSD name to mount point
     * @param cfKeyMap      the CFString keys to look properties up by
     */
    private void updateDiskPartitions(IORegistryEntry drive, DASessionRef session, Map<String, String> mountPointMap,
            Map<CFKey, CFStringRef> cfKeyMap) {
        String bsdName = getName();
        List<HWPartition> partitions = new ArrayList<>();
        MemorySegment drivePropsSeg = drive.createCFProperties();
        if (!drivePropsSeg.equals(MemorySegment.NULL)) {
            try (CFDictionaryRef driveProps = new CFDictionaryRef(drivePropsSeg)) {
                MemorySegment bsdUnitSeg = driveProps.getValue(cfKeyMap.get(CFKey.BSD_UNIT));
                MemorySegment cfFalseSeg = driveProps.getValue(cfKeyMap.get(CFKey.LEAF));

                runOrLog(() -> {
                    @SuppressWarnings("resource") // CFAllocatorGetDefault returns a borrowed singleton
                    CFAllocatorRef alloc = new CFAllocatorRef(CoreFoundationFunctions.CFAllocatorGetDefault());
                    IOIterator serviceIterator;
                    // Null value callbacks, so partMatchingDict does not retain propertyDict: this one reference is
                    // ours to release, and must outlive the match. Releasing on the way out of the block keeps that
                    // order and does not leak it if creating the match dictionary throws. Do not move it earlier.
                    try (CFMutableDictionaryRef propertyDict = new CFMutableDictionaryRef(CoreFoundationFunctions
                            .CFDictionaryCreateMutable(alloc.segment(), 0, MemorySegment.NULL, MemorySegment.NULL))) {
                        if (!bsdUnitSeg.equals(MemorySegment.NULL)) {
                            propertyDict.setValue(cfKeyMap.get(CFKey.BSD_UNIT), new CFNumberRef(bsdUnitSeg));
                        }
                        if (!cfFalseSeg.equals(MemorySegment.NULL)) {
                            propertyDict.setValue(cfKeyMap.get(CFKey.WHOLE), new CFTypeRef(cfFalseSeg));
                        }

                        @SuppressWarnings("resource") // partMatchingDict is consumed by getMatchingServices
                        CFMutableDictionaryRef partMatchingDict = new CFMutableDictionaryRef(CoreFoundationFunctions
                                .CFDictionaryCreateMutable(alloc.segment(), 0, MemorySegment.NULL, MemorySegment.NULL));
                        partMatchingDict.setValue(cfKeyMap.get(CFKey.IO_PROPERTY_MATCH), propertyDict);

                        serviceIterator = IOKitUtilFFM.getMatchingServices(partMatchingDict.segment());
                    }

                    if (serviceIterator != null) {
                        try (serviceIterator) {
                            IORegistryEntry sdService = serviceIterator.next();
                            while (sdService != null) {
                                try (IORegistryEntry current = sdService) {
                                    String partBsdName = current.getStringProperty("BSD Name");
                                    String name = partBsdName;
                                    String type = "";
                                    String label = "";

                                    try (DADiskRef disk = DADiskRef.createFromBSDName(alloc, session, partBsdName)) {
                                        if (!disk.isNull()) {
                                            try (CFDictionaryRef diskInfo = disk.copyDescription()) {
                                                if (!diskInfo.isNull()) {
                                                    MemorySegment r = diskInfo
                                                            .getValue(cfKeyMap.get(CFKey.DA_MEDIA_NAME));
                                                    type = CFUtilFFM.cfPointerToString(r);
                                                    r = diskInfo.getValue(cfKeyMap.get(CFKey.DA_VOLUME_NAME));
                                                    if (r.equals(MemorySegment.NULL)) {
                                                        name = type;
                                                    } else {
                                                        String volumeName = CFUtilFFM.cfPointerToString(r);
                                                        name = volumeName;
                                                        label = volumeName;
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    String mountPoint = mountPointMap.getOrDefault(partBsdName, "");
                                    Long size = current.getLongProperty("Size");
                                    Integer bsdMajor = current.getIntegerProperty("BSD Major");
                                    Integer bsdMinor = current.getIntegerProperty("BSD Minor");
                                    String uuid = current.getStringProperty("UUID");
                                    partitions.add(new HWPartition(partBsdName, name, type,
                                            ParseUtil.getStringValueOrUnknown(uuid), label, size == null ? 0L : size,
                                            bsdMajor == null ? 0 : bsdMajor, bsdMinor == null ? 0 : bsdMinor,
                                            mountPoint));
                                }
                                sdService = serviceIterator.next();
                            }
                        }
                    }
                }, LOG, "Error building partition list for {}", bsdName);
            }
        }
        setPartitionList(Collections
                .unmodifiableList(partitions.stream().sorted(Comparator.comparing(HWPartition::getName)).toList()));
    }

    public static List<HWDiskStore> getDisks() {
        Map<String, String> mountPointMap = FsstatFFM.queryPartitionToMountMap();
        Map<CFKey, CFStringRef> cfKeyMap = mapCFKeys();
        List<HWDiskStore> diskList = new ArrayList<>();

        try {
            return getOrDefault(() -> {
                @SuppressWarnings("resource") // CFAllocatorGetDefault returns a borrowed singleton
                CFAllocatorRef alloc = new CFAllocatorRef(CoreFoundationFunctions.CFAllocatorGetDefault());
                try (DASessionRef session = DASessionRef.create(alloc)) {
                    if (session.isNull()) {
                        LOG.error("Unable to open session to DiskArbitration framework.");
                        return Collections.emptyList();
                    }
                    List<String> bsdNames = new ArrayList<>();
                    IOIterator iter = IOKitUtilFFM.getMatchingServices(IO_MEDIA);
                    if (iter != null) {
                        try (iter) {
                            IORegistryEntry media = iter.next();
                            while (media != null) {
                                try (IORegistryEntry current = media) {
                                    Boolean whole = current.getBooleanProperty(WHOLE);
                                    if (Boolean.TRUE.equals(whole)) {
                                        try (DADiskRef disk = DADiskRef.createFromIOMedia(alloc, session, current)) {
                                            if (!disk.isNull()) {
                                                String bsdName = disk.getBSDName();
                                                if (bsdName != null) {
                                                    bsdNames.add(bsdName);
                                                }
                                            }
                                        }
                                    }
                                }
                                media = iter.next();
                            }
                        }
                    }

                    for (String bsdName : bsdNames) {
                        String model = "";
                        String serial = "";
                        long size = 0L;

                        String path = "/dev/" + bsdName;
                        try (DADiskRef disk = DADiskRef.createFromBSDName(alloc, session, path)) {
                            if (disk.isNull()) {
                                continue;
                            }
                            try (CFDictionaryRef diskInfo = disk.copyDescription()) {
                                if (!diskInfo.isNull()) {
                                    MemorySegment result = diskInfo.getValue(cfKeyMap.get(CFKey.DA_DEVICE_MODEL));
                                    model = CFUtilFFM.cfPointerToString(result);
                                    result = diskInfo.getValue(cfKeyMap.get(CFKey.DA_MEDIA_SIZE));
                                    if (!result.equals(MemorySegment.NULL)) {
                                        size = CFNumberRef.longValue(result);
                                    }

                                    // Read the serial from this disk's own block storage device; fall back
                                    // to matching on the model for devices that do not publish it there
                                    serial = queryDeviceSerial(bsdName);
                                    if (serial.isEmpty() && !"Disk Image".equals(model)) {
                                        try (CFStringRef modelNameRef = CFStringRef.createCFString(model)) {
                                            IOIterator serviceIterator;
                                            // Null value callbacks, so matchingDict does not retain propertyDict:
                                            // this one reference is ours to release, and must outlive the match.
                                            // Releasing on the way out of the block keeps that order and does not
                                            // leak it if creating the match dictionary throws. Do not move it
                                            // earlier.
                                            try (CFMutableDictionaryRef propertyDict = new CFMutableDictionaryRef(
                                                    CoreFoundationFunctions.CFDictionaryCreateMutable(alloc.segment(),
                                                            0, MemorySegment.NULL, MemorySegment.NULL))) {
                                                propertyDict.setValue(cfKeyMap.get(CFKey.MODEL), modelNameRef);
                                                @SuppressWarnings("resource") // consumed by getMatchingServices
                                                CFMutableDictionaryRef matchingDict = new CFMutableDictionaryRef(
                                                        CoreFoundationFunctions.CFDictionaryCreateMutable(
                                                                alloc.segment(), 0, MemorySegment.NULL,
                                                                MemorySegment.NULL));
                                                matchingDict.setValue(cfKeyMap.get(CFKey.IO_PROPERTY_MATCH),
                                                        propertyDict);

                                                serviceIterator = IOKitUtilFFM
                                                        .getMatchingServices(matchingDict.segment());
                                            }

                                            if (serviceIterator != null) {
                                                try (serviceIterator) {
                                                    IORegistryEntry sdService = serviceIterator.next();
                                                    while (sdService != null) {
                                                        try (IORegistryEntry current = sdService) {
                                                            serial = current.getStringProperty("Serial Number");
                                                        }
                                                        if (serial != null) {
                                                            break;
                                                        }
                                                        sdService = serviceIterator.next();
                                                    }
                                                }
                                            }
                                        }
                                        if (serial == null) {
                                            serial = "";
                                        }
                                    }
                                }
                            }
                        }

                        if (size <= 0) {
                            continue;
                        }
                        diskList.add(new MacHWDiskStoreFFM(bsdName, model.trim(), serial.trim(), size,
                                detectDiskType(bsdName), queryBackingStores(bsdName), session, mountPointMap,
                                cfKeyMap));
                    }
                }
                return diskList;
            }, diskList, LOG, ERROR, "Error enumerating disks");
        } finally {
            for (CFStringRef value : cfKeyMap.values()) {
                value.release();
            }
        }
    }

    /**
     * Creates a map of {@link CFKey} to {@link CFStringRef} for use in IOKit/CoreFoundation lookups. Callers
     * ({@link #getDisks()} and {@link #updateAttributes()}) are responsible for calling {@link CFStringRef#release()}
     * on all values to avoid native memory leaks.
     *
     * @return a new map of all {@link CFKey} values to their corresponding {@link CFStringRef}
     */
    private static Map<CFKey, CFStringRef> mapCFKeys() {
        Map<CFKey, CFStringRef> keyMap = new EnumMap<>(CFKey.class);
        for (CFKey cfKey : CFKey.values()) {
            keyMap.put(cfKey, CFStringRef.createCFString(cfKey.getKey()));
        }
        return keyMap;
    }

    /**
     * Finds what a disk is built on by walking up the IOService plane from its IOMedia object to the first ancestor
     * that is either another media object or a disk image device. Reaching the platform expert without finding one
     * means the disk is not layered.
     *
     * @param bsdName the disk's BSD name
     * @return the backing stores, an empty list for a disk that is not layered, or empty if they could not be read
     */
    private static Optional<List<String>> queryBackingStores(String bsdName) {
        MemorySegment matchingDict = IOKitUtilFFM.getBSDNameMatchingDict(bsdName);
        if (matchingDict == null || matchingDict.equals(MemorySegment.NULL)) {
            return Optional.empty();
        }
        IOIterator iter = IOKitUtilFFM.getMatchingServices(matchingDict);
        if (iter == null) {
            return Optional.empty();
        }
        try (iter) {
            IORegistryEntry media = iter.next();
            if (media == null) {
                return Optional.empty();
            }
            IORegistryEntry entry;
            try (media) {
                entry = media.getParentEntry("IOService");
            }
            while (entry != null) {
                try (IORegistryEntry current = entry) {
                    if (current.conformsTo(IO_MEDIA)) {
                        return mediaBackingStore(current.getStringProperty(BSD_NAME),
                                current.getBooleanProperty(WHOLE));
                    }
                    if (current.conformsTo(DISK_IMAGE_DEVICE)) {
                        String imageUrl = current.getStringProperty(DISK_IMAGE_URL);
                        return imageUrl == null ? Optional.empty()
                                : imageBackingStore(imageUrl, MacHWDiskStoreFFM::queryMountPoint);
                    }
                    if (current.conformsTo(LEGACY_DISK_IMAGE_DEVICE)) {
                        return Optional.empty();
                    }
                    if (current.conformsTo(PLATFORM_EXPERT)) {
                        return Optional.of(Collections.emptyList());
                    }
                    // A failed lookup returns null like a missing parent, and both end the walk below
                    entry = current.getParentEntry("IOService");
                }
            }
            // The walk ended below the platform expert, so a parent could not be read
            return Optional.empty();
        }
    }

    private static String queryMountPoint(String path) {
        return callInArenaOrDefault(arena -> {
            MemorySegment buf = arena.allocate(STATFS);
            if (MacSystemFunctions.statfs64(arena.allocateFrom(path), buf) == 0) {
                return buf.getString(STATFS.byteOffset(F_MNTONNAME));
            }
            return "";
        }, LOG, DEBUG, "statfs64 failed for " + path, "");
    }

    private static String detectDiskType(String bsdName) {
        MemorySegment matchingDict = IOKitUtilFFM.getBSDNameMatchingDict(bsdName);
        if (matchingDict == null || matchingDict.equals(MemorySegment.NULL)) {
            return "Unknown";
        }
        IOIterator iter = IOKitUtilFFM.getMatchingServices(matchingDict);
        if (iter == null) {
            return "Unknown";
        }
        try (iter) {
            IORegistryEntry media = iter.next();
            if (media == null) {
                return "Unknown";
            }
            try (media) {
                // Check removable at the IOMedia level
                Boolean removable = media.getBooleanProperty("Removable");
                if (removable != null && removable) {
                    return "Removable";
                }
                return parseMediumType(queryDeviceCharacteristic(media, "Medium Type"));
            }
        }
    }

    /**
     * Reads the {@code Serial Number} device characteristic of the block storage device backing a whole disk.
     *
     * @param bsdName the BSD name of the whole disk, such as {@code disk0}
     * @return the serial number, or an empty string if the device does not publish one
     */
    private static String queryDeviceSerial(String bsdName) {
        MemorySegment matchingDict = IOKitUtilFFM.getBSDNameMatchingDict(bsdName);
        if (matchingDict == null || matchingDict.equals(MemorySegment.NULL)) {
            return "";
        }
        IOIterator iter = IOKitUtilFFM.getMatchingServices(matchingDict);
        if (iter == null) {
            return "";
        }
        try (iter) {
            IORegistryEntry media = iter.next();
            if (media == null) {
                return "";
            }
            try (media) {
                return ParseUtil.getStringValueOrEmpty(queryDeviceCharacteristic(media, "Serial Number"));
            }
        }
    }

    /**
     * Reads a device characteristic, such as {@code Medium Type} or {@code Serial Number}, by traversing up from the
     * IOMedia node to the block storage device, which is where the characteristics are published.
     *
     * @param media the IOMedia registry entry
     * @param key   the key in the device's {@code Device Characteristics} dictionary
     * @return the characteristic's string value, or {@code null} if any step of the traversal finds nothing
     */
    private static @Nullable String queryDeviceCharacteristic(IORegistryEntry media, String key) {
        // Traverse up: IOMedia -> IOBlockStorageDriver -> IOBlockStorageDevice
        IORegistryEntry driver = media.getParentEntry("IOService");
        if (driver == null) {
            return null;
        }
        try (driver) {
            IORegistryEntry device = driver.getParentEntry("IOService");
            if (device == null) {
                return null;
            }
            try (device) {
                MemorySegment propsSeg = device.createCFProperties();
                if (propsSeg.equals(MemorySegment.NULL)) {
                    return null;
                }
                try (CFDictionaryRef props = new CFDictionaryRef(propsSeg)) {
                    CFDictionaryRef characteristics = CFUtilFFM.getDictionary(props, "Device Characteristics");
                    return characteristics == null ? null : CFUtilFFM.getString(characteristics, key);
                }
            }
        }
    }

}
