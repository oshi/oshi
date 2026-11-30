/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.windows;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_CHAR;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.callInArenaLongOrDefault;
import static oshi.ffm.platform.windows.WindowsForeignFunctions.readWideString;
import static oshi.ffm.platform.windows.WindowsForeignFunctions.toWideString;
import static oshi.util.LogLevel.ERROR;

import java.lang.foreign.Arena;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.wmi.Win32LogicalDisk.LogicalDiskProperty;
import oshi.driver.common.windows.wmi.WmiUtil;
import oshi.driver.windows.wmi.Win32LogicalDiskFFM;
import oshi.ffm.NativeHandle;
import oshi.ffm.platform.windows.Kernel32FFM;
import oshi.ffm.platform.windows.PsapiFFM;
import oshi.ffm.platform.windows.WinErrorFFM;
import oshi.software.common.os.windows.WindowsFileSystem;
import oshi.software.os.OSFileStore;
import oshi.util.ParseUtil;

@ThreadSafe
public class WindowsFileSystemFFM extends WindowsFileSystem {

    private static final Logger LOG = LoggerFactory.getLogger(WindowsFileSystemFFM.class);

    private static final int BUFSIZE = 255;

    private static final int SEM_FAILCRITICALERRORS = 0x0001;

    private static final int DRIVE_REMOVABLE = 2;
    private static final int DRIVE_FIXED = 3;
    private static final int DRIVE_REMOTE = 4;
    private static final int DRIVE_CDROM = 5;
    private static final int DRIVE_RAMDISK = 6;

    /**
     * Creates a new instance. Calls {@code SetErrorMode(SEM_FAILCRITICALERRORS)} to suppress system error dialogs for
     * missing drives; this is a process-wide setting and is intentionally not restored, matching the behavior of the
     * JNA {@code WindowsFileSystem} implementation.
     */
    public WindowsFileSystemFFM() {
        Kernel32FFM.SetErrorMode(SEM_FAILCRITICALERRORS);
    }

    @Override
    public List<OSFileStore> getFileStores(boolean localOnly) {
        // Create list to hold results
        List<OSFileStore> result;

        // Begin with all the local volumes
        result = getLocalVolumes(null);

        // Build a map of existing mount point to OSFileStore
        Map<String, OSFileStore> volumeMap = new HashMap<>();
        for (OSFileStore volume : result) {
            volumeMap.put(volume.getMount(), volume);
        }

        // Iterate through volumes in WMI and update missing fields (if it exists)
        // or add new if it doesn't (expected for network drives)
        for (OSFileStore wmiVolume : getWmiVolumes(null, localOnly)) {
            if (volumeMap.containsKey(wmiVolume.getMount())) {
                // If the volume is already in our list, update the name field
                // using WMI's more verbose name and update label if needed
                OSFileStore volume = volumeMap.get(wmiVolume.getMount());
                int idx = result.indexOf(volume);
                WindowsOSFileStoreFFM updated = new WindowsOSFileStoreFFM(wmiVolume.getName(), volume.getVolume(),
                        volume.getLabel().isEmpty() ? wmiVolume.getLabel() : volume.getLabel(), volume.getMount(),
                        volume.getOptions(), volume.getUUID(), volume.isLocal(), "",
                        volume.getDescription().isEmpty() ? wmiVolume.getDescription() : volume.getDescription(),
                        volume.getType(), volume.getFreeSpace(), volume.getUsableSpace(), volume.getTotalSpace(), 0, 0);
                if (idx >= 0) {
                    result.set(idx, updated);
                } else {
                    result.add(updated);
                }
            } else if (!localOnly) {
                // Otherwise add the new volume in its entirety
                result.add(wmiVolume);
            }
        }
        return result;
    }

    /**
     * method for getting all mounted local drives.
     *
     * @param volumeToMatch an optional string to filter match, null otherwise
     * @return A list of {@link OSFileStore} objects representing all local mounted volumes
     */
    static List<OSFileStore> getLocalVolumes(@Nullable String volumeToMatch) {
        List<OSFileStore> fs = new ArrayList<>();

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment volumeNameBuf = arena.allocate(BUFSIZE * JAVA_CHAR.byteSize());
            Optional<MemorySegment> hVolOpt = Kernel32FFM.FindFirstVolume(volumeNameBuf, BUFSIZE);
            if (hVolOpt.isEmpty()) {
                return fs;
            }
            MemorySegment hVol = hVolOpt.get();
            // wrapped only to release the native handle on close
            try (var _ = NativeHandle.of(hVol, Kernel32FFM::FindVolumeClose)) {
                do {
                    String volume = readWideString(volumeNameBuf);
                    if (volumeToMatch != null && !volume.equals(volumeToMatch)) {
                        continue;
                    }
                    MemorySegment fstypeBuf = arena.allocate(16 * JAVA_CHAR.byteSize());
                    MemorySegment nameBuf = arena.allocate(BUFSIZE * JAVA_CHAR.byteSize());
                    MemorySegment mountBuf = arena.allocate(BUFSIZE * JAVA_CHAR.byteSize());
                    MemorySegment flagsBuf = arena.allocate(JAVA_INT);
                    MemorySegment userFreeBytesBuf = arena.allocate(JAVA_LONG);
                    MemorySegment totalBytesBuf = arena.allocate(JAVA_LONG);
                    MemorySegment systemFreeBytesBuf = arena.allocate(JAVA_LONG);
                    MemorySegment returnLengthBuf = arena.allocate(JAVA_INT);

                    // Get volume information - skip if call fails
                    var volInfoResult = Kernel32FFM.GetVolumeInformation(toWideString(arena, volume), nameBuf, BUFSIZE,
                            NULL, NULL, flagsBuf, fstypeBuf, 16);
                    if (volInfoResult.isEmpty() || volInfoResult.getAsInt() == 0) {
                        continue;
                    }
                    int flags = flagsBuf.get(JAVA_INT, 0);

                    // Get volume path names; retry with larger buffer if ERROR_MORE_DATA
                    int mountBufSize = BUFSIZE;
                    var pathNamesResult = Kernel32FFM.GetVolumePathNamesForVolumeName(toWideString(arena, volume),
                            mountBuf, mountBufSize, returnLengthBuf);
                    // GetVolumePathNamesForVolumeName reports a too-small buffer with ERROR_MORE_DATA, not
                    // ERROR_INSUFFICIENT_BUFFER; on that code retry with the length it wrote to returnLengthBuf.
                    if ((pathNamesResult.isEmpty() || pathNamesResult.getAsInt() == 0)
                            && Kernel32FFM.GetLastError().orElse(0) == WinErrorFFM.ERROR_MORE_DATA) {
                        mountBufSize = returnLengthBuf.get(JAVA_INT, 0);
                        mountBuf = arena.allocate(mountBufSize * JAVA_CHAR.byteSize());
                        pathNamesResult = Kernel32FFM.GetVolumePathNamesForVolumeName(toWideString(arena, volume),
                                mountBuf, mountBufSize, returnLengthBuf);
                    }
                    if (pathNamesResult.isEmpty() || pathNamesResult.getAsInt() == 0) {
                        continue;
                    }
                    String mount = readWideString(mountBuf);

                    if (!mount.isEmpty()) {
                        String name = readWideString(nameBuf);
                        String fsType = readWideString(fstypeBuf);
                        String options = volumeOptions(flags);

                        // Get disk free space - skip if call fails
                        var diskSpaceResult = Kernel32FFM.GetDiskFreeSpaceEx(toWideString(arena, volume),
                                userFreeBytesBuf, totalBytesBuf, systemFreeBytesBuf);
                        if (diskSpaceResult.isEmpty() || diskSpaceResult.getAsInt() == 0) {
                            continue;
                        }
                        long systemFreeBytes = systemFreeBytesBuf.get(JAVA_LONG, 0);
                        long totalBytes = totalBytesBuf.get(JAVA_LONG, 0);
                        long userFreeBytes = userFreeBytesBuf.get(JAVA_LONG, 0);

                        String uuid = ParseUtil.parseUuidOrDefault(volume, "");

                        fs.add(new WindowsOSFileStoreFFM(String.format(Locale.ROOT, "%s (%s)", name, mount), volume,
                                name, mount, options, uuid, true, "", getDriveType(mountBuf), fsType, systemFreeBytes,
                                userFreeBytes, totalBytes, 0, 0));
                    }
                } while (Kernel32FFM.FindNextVolume(hVol, volumeNameBuf, BUFSIZE).orElse(0) != 0);
                return fs;
            }
        }
    }

    /**
     * Private method for getting mounted drive type.
     *
     * @param mountBuf memory segment containing the mounted drive path
     * @return A drive type description
     */
    private static String getDriveType(MemorySegment mountBuf) {
        int type = Kernel32FFM.GetDriveType(mountBuf).orElse(-1);
        return getDriveTypeString(type);
    }

    /**
     * Converts a drive type integer to a description string.
     *
     * @param type the drive type from GetDriveType
     * @return A drive type description
     */
    private static String getDriveTypeString(int type) {
        return switch (type) {
            case DRIVE_REMOVABLE -> "Removable drive";
            case DRIVE_FIXED -> "Fixed drive";
            case DRIVE_REMOTE -> "Network drive";
            case DRIVE_CDROM -> "CD-ROM";
            case DRIVE_RAMDISK -> "RAM drive";
            default -> "Unknown drive type";
        };
    }

    /**
     * Gets logical drives listed in WMI.
     *
     * @param nameToMatch an optional string to filter match, null otherwise
     * @param localOnly   whether to only search local drives
     * @return A list of {@link OSFileStore} objects representing all WMI volumes
     */
    static List<OSFileStore> getWmiVolumes(@Nullable String nameToMatch, boolean localOnly) {
        List<OSFileStore> fs = new ArrayList<>();
        var drives = Win32LogicalDiskFFM.queryLogicalDisk(nameToMatch, localOnly);

        try (Arena arena = Arena.ofConfined()) {
            for (int i = 0; i < drives.getResultCount(); i++) {
                long free = WmiUtil.getUint64(drives, LogicalDiskProperty.FREESPACE, i);
                long total = WmiUtil.getUint64(drives, LogicalDiskProperty.SIZE, i);
                String description = WmiUtil.getString(drives, LogicalDiskProperty.DESCRIPTION, i);
                String name = WmiUtil.getString(drives, LogicalDiskProperty.NAME, i);
                String label = WmiUtil.getString(drives, LogicalDiskProperty.VOLUMENAME, i);
                String options = WmiUtil.getUint16(drives, LogicalDiskProperty.ACCESS, i) == 1 ? "ro" : "rw";
                int type = WmiUtil.getUint32(drives, LogicalDiskProperty.DRIVETYPE, i);
                // A drive is "local" only if removable (2), fixed (3), or RAM (6). CD-ROM (5) is intentionally not
                // treated as local (matches the JNA backend, per a customer latency request). Network drives (4) are
                // handled by the branch below.
                boolean local = type == 2 || type == 3 || type == 6;
                String volume;

                if (type != 4) {
                    // Local drive - get volume GUID path
                    MemorySegment mountPoint = toWideString(arena, name + "\\");
                    MemorySegment volumeBuf = arena.allocate(BUFSIZE * JAVA_CHAR.byteSize());
                    var volResult = Kernel32FFM.GetVolumeNameForVolumeMountPoint(mountPoint, volumeBuf, BUFSIZE);
                    volume = (volResult.isPresent() && volResult.getAsInt() != 0) ? readWideString(volumeBuf) : "";
                } else {
                    // Network drive
                    volume = WmiUtil.getString(drives, LogicalDiskProperty.PROVIDERNAME, i);
                    // Last non-empty component, in case PROVIDERNAME ends with a trailing backslash
                    String[] split = volume.split("\\\\", -1);
                    for (int idx = split.length - 1; idx >= 0; idx--) {
                        if (!split[idx].isEmpty()) {
                            description = split[idx];
                            break;
                        }
                    }
                }

                fs.add(new WindowsOSFileStoreFFM(String.format(Locale.ROOT, "%s (%s)", description, name), volume,
                        label, name + "\\", options, "", local, "", getDriveTypeString(type),
                        WmiUtil.getString(drives, LogicalDiskProperty.FILESYSTEM, i), free, free, total, 0, 0));
            }
        }
        return fs;
    }

    @Override
    protected long queryHandleCount() {
        return callInArenaLongOrDefault(arena -> {
            MemorySegment perfInfo = arena.allocate(PsapiFFM.PERFORMANCE_INFORMATION_LAYOUT);
            int size = (int) PsapiFFM.PERFORMANCE_INFORMATION_LAYOUT.byteSize();
            if (!PsapiFFM.GetPerformanceInfo(perfInfo, size)) {
                LOG.error("Failed to get Performance Info. Error code: {}", Kernel32FFM.GetLastError().orElse(-1));
                return 0L;
            }
            return Integer.toUnsignedLong(perfInfo.get(JAVA_INT, PsapiFFM.PERFORMANCE_INFORMATION_LAYOUT
                    .byteOffset(MemoryLayout.PathElement.groupElement("HandleCount"))));
        }, LOG, ERROR, "Failed to get Performance Info", 0L);
    }
}
