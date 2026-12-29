/*
 * Copyright 2016-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.AbstractFileSystem;
import oshi.software.os.OSFileStore;
import oshi.util.ExecutingCommand;
import oshi.util.FileSystemUtil;
import oshi.util.FileUtil;
import oshi.util.GlobalConfig;
import oshi.util.ParseUtil;
import oshi.util.linux.DevPath;
import oshi.util.linux.ProcPath;

/**
 * The Linux File System contains {@link oshi.software.os.OSFileStore}s which are a storage pool, device, partition,
 * volume, concrete file system or other implementation specific means of file storage. In Linux, these are found in the
 * /proc/mount filesystem, excluding temporary and kernel mounts.
 */
@ThreadSafe
public abstract class LinuxFileSystem extends AbstractFileSystem {

    /**
     * Default constructor.
     */
    protected LinuxFileSystem() {
    }

    private static final Logger LOG = LoggerFactory.getLogger(LinuxFileSystem.class);

    /** Configuration key for path excludes. */
    public static final String OSHI_LINUX_FS_PATH_EXCLUDES = "oshi.os.linux.filesystem.path.excludes";
    /** Configuration key for path includes. */
    public static final String OSHI_LINUX_FS_PATH_INCLUDES = "oshi.os.linux.filesystem.path.includes";
    /** Configuration key for volume excludes. */
    public static final String OSHI_LINUX_FS_VOLUME_EXCLUDES = "oshi.os.linux.filesystem.volume.excludes";
    /** Configuration key for volume includes. */
    public static final String OSHI_LINUX_FS_VOLUME_INCLUDES = "oshi.os.linux.filesystem.volume.includes";

    private static final List<PathMatcher> FS_PATH_EXCLUDES = FileSystemUtil
            .loadAndParseFileSystemConfig(OSHI_LINUX_FS_PATH_EXCLUDES);
    private static final List<PathMatcher> FS_PATH_INCLUDES = FileSystemUtil
            .loadAndParseFileSystemConfig(OSHI_LINUX_FS_PATH_INCLUDES);
    private static final List<PathMatcher> FS_VOLUME_EXCLUDES = FileSystemUtil
            .loadAndParseFileSystemConfig(OSHI_LINUX_FS_VOLUME_EXCLUDES);
    private static final List<PathMatcher> FS_VOLUME_INCLUDES = FileSystemUtil
            .loadAndParseFileSystemConfig(OSHI_LINUX_FS_VOLUME_INCLUDES);

    private static final boolean CHECK_NFS = GlobalConfig.get(GlobalConfig.OSHI_OS_LINUX_FILESYSTEM_CHECKNFS, true);

    // Matches the devices that have a label in the output of lsblk -P, which escapes the quotes inside a value.
    private static final Pattern LSBLK_LABEL_PATTERN = Pattern
            .compile("NAME=\"([^\"]*+)\" MOUNTPOINT=\"([^\"]*+)\" LABEL=\"([^\"]++)\"");

    // Matches addr= or mountaddr= in NFS mount options; captures up to the next comma
    // so IPv6 addresses (e.g. addr=2001:db8::1) are not truncated at the first colon.
    private static final Pattern NFS_ADDR_PATTERN = Pattern.compile("(?:^|,)(?:mount)?addr=([^,]+)");

    // Maximum number of concurrent NFS reachability-probe threads. Hardcoded: probes are
    // short-lived blocking I/O waits, not CPU work, so this only bounds the pathological
    // many-stale-mounts case rather than acting as a throughput throttle.
    private static final int NFS_PROBE_MAX_THREADS = 64;

    /**
     * Queries filesystem statistics for the given mount path.
     * <p>
     * Returns an array of [totalInodes, freeInodes, totalSpace, usableSpace, freeSpace], or {@code null} on failure
     * (the caller will fall back to {@link java.io.File} methods for space values).
     *
     * @param path the mount path to query
     * @return array of [totalInodes, freeInodes, totalSpace, usableSpace, freeSpace], or {@code null} on failure
     */
    protected abstract long @Nullable [] queryStatvfs(String path);

    @Override
    public List<OSFileStore> getFileStores(boolean localOnly) {
        return getFileStoreMatching(null, buildUuidMap(), localOnly);
    }

    /**
     * Builds a map of filesystem UUIDs to device paths.
     *
     * @return the UUID map
     */
    protected static Map<String, String> buildUuidMap() {
        // Map of volume with device path as key
        Map<String, String> volumeDeviceMap = new HashMap<>();
        // Read below the configured device root, but key by device names, which is how /proc/mounts names volumes
        File devMapper = new File(DevPath.toFilePath(DevPath.MAPPER));
        File[] volumes = devMapper.listFiles();
        if (volumes != null) {
            for (File volume : volumes) {
                try {
                    volumeDeviceMap.put(DevPath.toNodeName(volume.getCanonicalPath()),
                            DevPath.toNodeName(volume.getAbsolutePath()));
                } catch (IOException e) {
                    LOG.debug("Couldn't get canonical path for {}", volume.getName(), e);
                }
            }
        }
        // Map uuids with device path as key
        Map<String, String> uuidMap = new HashMap<>();
        File uuidDir = new File(DevPath.DISK_BY_UUID);
        File[] uuids = uuidDir.listFiles();
        if (uuids != null) {
            for (File uuid : uuids) {
                try {
                    // Store UUID as value with path (e.g., /dev/sda1) and volumes as key
                    String canonicalPath = DevPath.toNodeName(uuid.getCanonicalPath());
                    uuidMap.put(canonicalPath, uuid.getName().toLowerCase(Locale.ROOT));
                    if (volumeDeviceMap.containsKey(canonicalPath)) {
                        uuidMap.put(volumeDeviceMap.get(canonicalPath), uuid.getName().toLowerCase(Locale.ROOT));
                    }
                } catch (IOException e) {
                    LOG.debug("Couldn't get canonical path for {}", uuid.getName(), e);
                }
            }
        }
        return uuidMap;
    }

    List<OSFileStore> getFileStoreMatching(@Nullable String nameToMatch, Map<String, String> uuidMap,
            boolean localOnly) {
        Map<String, String> labelMap = queryLabelMap();

        // Parse /proc/mounts to get fs types
        List<String> mounts = FileUtil.readFile(ProcPath.MOUNTS);

        // Pre-probe all unique NFS hosts in parallel before the loop. Skipped for localOnly
        // scans, which filter out network filesystems anyway, so a local-only query never
        // waits on a stale NFS mount.
        Map<String, Boolean> nfsHostReachable = isCheckNfs() && !localOnly ? probeNfsHosts(mounts)
                : Collections.emptyMap();

        return parseFileStores(mounts, nameToMatch, uuidMap, labelMap, nfsHostReachable, localOnly);
    }

    List<OSFileStore> parseFileStores(List<String> mounts, @Nullable String nameToMatch,
            @Nullable Map<String, String> uuidMap, Map<String, String> labelMap, Map<String, Boolean> nfsHostReachable,
            boolean localOnly) {
        List<OSFileStore> fsList = new ArrayList<>();
        List<String> networkFsTypes = networkFsTypes();
        List<String> pseudoFsTypes = pseudoFsTypes();

        for (String mount : mounts) {
            String[] split = mount.split(" ", -1);
            // As reported in fstab(5) manpage, struct is:
            // 1st field is volume name
            // 2nd field is path with spaces escaped as \040
            // 3rd field is fs type
            // 4th field is mount options
            // 5th field is used by dump(8) (ignored)
            // 6th field is fsck order (ignored)
            if (split.length < 6) {
                continue;
            }

            // Exclude pseudo file systems
            String volume = ParseUtil.unescapeOctal(split[0]);
            String name = volume;
            String path = ParseUtil.unescapeOctal(split[1]);
            if (path.equals("/")) {
                name = "/";
            }
            String type = split[2];

            // Skip non-local drives if requested, and exclude pseudo file systems
            boolean isLocal = !networkFsTypes.contains(type);
            if ((localOnly && !isLocal)
                    || (!path.equals("/") && (pseudoFsTypes.contains(type) || isExcluded(path, volume)))) {
                continue;
            }

            String options = split[3];

            // If only updating for one name, skip others
            if (nameToMatch != null && !nameToMatch.equals(name)) {
                continue;
            }

            String uuid = uuidMap != null ? uuidMap.getOrDefault(volume, "") : "";

            String description;
            if (volume.startsWith(DevPath.NODE_ROOT)) {
                description = "Local Disk";
            } else if (volume.equals("tmpfs")) {
                description = "Ram Disk";
            } else if (networkFsTypes.contains(type)) {
                description = "Network Disk";
            } else {
                description = "Mount Point";
            }

            // Add in logical volume found at /dev/mapper, useful when linking
            // file system with drive.
            String logicalVolume = resolveLogicalVolume(volume);

            long totalInodes = 0L;
            long freeInodes = 0L;
            long totalSpace = 0L;
            long usableSpace = 0L;
            long freeSpace = 0L;

            // For NFS mounts, skip statvfs if the server was found unreachable during
            // the parallel pre-probe above. Scoped to nfs/nfs4 only so non-NFS network
            // filesystems (cifs, fuse, ...) are not probed on port 2049.
            if (isCheckNfs() && isNfsType(type)) {
                String host = parseNfsAddr(options);
                if (host != null && Boolean.FALSE.equals(nfsHostReachable.get(host))) {
                    description = "Network Disk [unreachable]";
                    fsList.add(new LinuxOSFileStore(name, volume, labelOf(labelMap, path, volume, name), path, options,
                            uuid, isLocal, logicalVolume, description, type, 0L, 0L, 0L, 0L, 0L, this, true));
                    continue;
                }
            }

            long[] vfs = queryStatvfs(path);
            if (vfs != null) {
                totalInodes = vfs[0];
                freeInodes = vfs[1];
                totalSpace = vfs[2];
                usableSpace = vfs[3];
                freeSpace = vfs[4];
            }
            // If native methods failed use JVM methods
            if (totalSpace == 0L) {
                File tmpFile = new File(path);
                totalSpace = tmpFile.getTotalSpace();
                usableSpace = tmpFile.getUsableSpace();
                freeSpace = tmpFile.getFreeSpace();
            }

            fsList.add(new LinuxOSFileStore(name, volume, labelOf(labelMap, path, volume, name), path, options, uuid,
                    isLocal, logicalVolume, description, type, freeSpace, usableSpace, totalSpace, freeInodes,
                    totalInodes, this));
        }
        return fsList;
    }

    boolean isCheckNfs() {
        return CHECK_NFS;
    }

    List<String> networkFsTypes() {
        return NETWORK_FS_TYPES;
    }

    List<String> pseudoFsTypes() {
        return PSEUDO_FS_TYPES;
    }

    boolean isExcluded(String path, String volume) {
        return FileSystemUtil.isFileStoreExcluded(path, volume, FS_PATH_INCLUDES, FS_PATH_EXCLUDES, FS_VOLUME_INCLUDES,
                FS_VOLUME_EXCLUDES);
    }

    String resolveLogicalVolume(String volume) {
        Path link = Paths.get(DevPath.toFilePath(volume));
        if (link.toFile().exists() && Files.isSymbolicLink(link)) {
            try {
                Path slink = Files.readSymbolicLink(link);
                Path full = Paths.get(DevPath.toFilePath(DevPath.MAPPER) + slink.toString()).normalize();
                if (full.toFile().exists()) {
                    return DevPath.toNodeName(full.toString());
                }
            } catch (IOException e) {
                LOG.debug("Couldn't access symbolic path {}", link, e);
            }
        }
        return "";
    }

    /**
     * Returns true for mount types that use the NFS protocol and port 2049.
     *
     * @param type the filesystem type from {@code /proc/mounts}
     * @return {@code true} if the type is {@code nfs} or {@code nfs4}, otherwise {@code false}
     */
    static boolean isNfsType(String type) {
        return "nfs".equals(type) || "nfs4".equals(type);
    }

    /**
     * Extracts the NFS server address from mount options.
     *
     * @param options the mount options field from {@code /proc/mounts}
     * @return the server address from the {@code addr=} or {@code mountaddr=} field, or {@code null} if neither is
     *         present
     */
    static @Nullable String parseNfsAddr(String options) {
        Matcher m = NFS_ADDR_PATTERN.matcher(options);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Attempts a TCP connection to {@code host:port} within {@code timeoutMs}.
     * <p>
     * Only a completed connection counts as reachable. Any {@link IOException} — connection timeout, connection
     * refused, host unreachable, or any other network error — is treated as unreachable and returns {@code false}.
     *
     * @param host      the server address to probe
     * @param port      the TCP port to connect to
     * @param timeoutMs the connection timeout in milliseconds
     * @return {@code true} only if the connection succeeds; {@code false} on any {@link IOException}
     */
    private static boolean tcpReachable(String host, int port, int timeoutMs) {
        // TCP connect to the standard NFS port (2049).
        // More reliable than InetAddress.isReachable() which uses ICMP (may need root)
        // or port 7 (echo, commonly firewalled).
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (IOException e) {
            LOG.debug("NFS host {} not reachable on port {}", host, port, e);
            return false;
        }
    }

    /**
     * Probes the unique NFS server hosts found in {@code mounts} for reachability, in parallel. Only {@code nfs}/
     * {@code nfs4} mounts that expose an {@code addr=} or {@code mountaddr=} server address are probed; mounts without
     * a parseable address are omitted and left for the normal {@code statvfs} path.
     * <p>
     * Probes run on a fixed pool capped at {@code NFS_PROBE_MAX_THREADS} (64) threads, each with a 2-second connect
     * timeout. The worst-case wait is therefore roughly {@code 2s * ceil(unreachableHosts / 64)} rather than a strict 2
     * seconds: up to 64 hosts resolve within one timeout window, and any excess queues into additional windows.
     *
     * @param mounts the lines read from {@code /proc/mounts}
     * @return a map of NFS server address to reachability ({@code true} if reachable, {@code false} otherwise)
     */
    private static Map<String, Boolean> probeNfsHosts(List<String> mounts) {
        return probeNfsHosts(mounts, h -> tcpReachable(h, 2049, 2_000));
    }

    static Map<String, Boolean> probeNfsHosts(List<String> mounts, Predicate<String> reachabilityCheck) {
        Set<String> hosts = new HashSet<>();
        for (String mount : mounts) {
            String[] split = mount.split(" ", -1);
            if (split.length >= 6 && isNfsType(split[2])) {
                String host = parseNfsAddr(split[3]);
                if (host != null) {
                    hosts.add(host);
                }
            }
        }
        Map<String, Boolean> reachable = new ConcurrentHashMap<>();
        if (hosts.isEmpty()) {
            return reachable;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(hosts.size(), NFS_PROBE_MAX_THREADS));
        try {
            CompletableFuture<?>[] futures = hosts.stream()
                    .map(h -> CompletableFuture.runAsync(() -> reachable.put(h, reachabilityCheck.test(h)), pool))
                    .toArray(CompletableFuture[]::new);
            CompletableFuture.allOf(futures).join();
        } finally {
            pool.shutdownNow();
        }
        return reachable;
    }

    private static Map<String, String> queryLabelMap() {
        List<String> lsblk = ExecutingCommand.runNative("lsblk -P -p -o name,mountpoint,label");
        if (lsblk.isEmpty()) {
            // The -p option needs util-linux 2.23
            return parseMountLabelMap(ExecutingCommand.runNative("lsblk -o mountpoint,label"));
        }
        return parseLabelMap(lsblk);
    }

    /**
     * Maps labels by mount point only, for a version of {@code lsblk} that can't print device paths.
     *
     * @param lsblk The output of {@code lsblk -o mountpoint,label}
     * @return A map of labels, with mount points as keys
     */
    static Map<String, String> parseMountLabelMap(List<String> lsblk) {
        Map<String, String> labelMap = new HashMap<>();
        for (String line : lsblk) {
            String[] split = ParseUtil.whitespaces.split(line, 2);
            if (split.length == 2) {
                labelMap.put(split[0], split[1]);
            }
        }
        return labelMap;
    }

    /**
     * Maps labels by mount point and by device path. {@code lsblk} gives one mount point per device, but a file system
     * can be mounted several times, such as the subvolumes of btrfs.
     *
     * @param lsblk The output of {@code lsblk -P -p -o name,mountpoint,label}
     * @return A map of labels, with both mount points and device paths as keys
     */
    static Map<String, String> parseLabelMap(List<String> lsblk) {
        Map<String, String> labelMap = new HashMap<>();
        for (String line : lsblk) {
            Matcher m = LSBLK_LABEL_PATTERN.matcher(line);
            if (m.matches()) {
                String label = ParseUtil.unescapeHex(m.group(3));
                labelMap.put(ParseUtil.unescapeHex(m.group(1)), label);
                String mountPoint = ParseUtil.unescapeHex(m.group(2));
                if (!mountPoint.isEmpty()) {
                    labelMap.put(mountPoint, label);
                }
            }
        }
        return labelMap;
    }

    private static String labelOf(Map<String, String> labelMap, String path, String volume, String name) {
        return labelMap.getOrDefault(path, labelMap.getOrDefault(volume, name));
    }

    @Override
    public long getOpenFileDescriptors() {
        return getFileDescriptors(0);
    }

    @Override
    public long getMaxFileDescriptors() {
        return getFileDescriptors(2);
    }

    @Override
    public long getMaxFileDescriptorsPerProcess() {
        return getFileDescriptorsPerProcess();
    }

    /**
     * Returns a value from the Linux system file /proc/sys/fs/file-nr.
     *
     * @param index The index of the value to retrieve. 0 returns the total allocated file descriptors. 1 returns the
     *              number of used file descriptors for kernel 2.4, or the number of unused file descriptors for kernel
     *              2.6. 2 returns the maximum number of file descriptors that can be allocated.
     * @return Corresponding file descriptor value from the Linux system file.
     */
    private static long getFileDescriptors(int index) {
        String filename = ProcPath.SYS_FS_FILE_NR;
        if (index < 0 || index > 2) {
            throw new IllegalArgumentException("Index must be between 0 and 2.");
        }
        List<String> osDescriptors = FileUtil.readFile(filename);
        if (!osDescriptors.isEmpty()) {
            String[] splittedLine = ParseUtil.notDigits.split(osDescriptors.get(0), -1);
            return ParseUtil.parseLongOrDefault(splittedLine[index], 0L);
        }
        return 0L;
    }

    private static long getFileDescriptorsPerProcess() {
        return FileUtil.getLongFromFile(ProcPath.SYS_FS_FILE_MAX);
    }
}
