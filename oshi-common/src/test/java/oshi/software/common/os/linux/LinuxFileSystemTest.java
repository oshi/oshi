/*
 * Copyright 2026-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.OSFileStore;

class LinuxFileSystemTest {

    /** Concrete subclass that falls back to File methods for space queries. */
    private static final class StubLinuxFileSystem extends LinuxFileSystem {
        @Override
        protected long @Nullable [] queryStatvfs(String path) {
            return null;
        }
    }

    /** Fixture subclass that records statvfs queries and isolates tests from host /dev and GlobalConfig. */
    private static final class FixtureLinuxFileSystem extends LinuxFileSystem {
        private static final List<String> TEST_NETWORK_FS = List.of("nfs", "nfs4", "cifs");
        private static final List<String> TEST_PSEUDO_FS = List.of("proc", "sysfs");
        private static final String EXCLUDED_MOUNT = "/run/excluded";

        private final List<String> statvfsPaths = new ArrayList<>();
        private final long @Nullable [] statvfsResult;
        private final boolean checkNfs;

        FixtureLinuxFileSystem(long @Nullable [] statvfsResult) {
            this(statvfsResult, true);
        }

        FixtureLinuxFileSystem(long @Nullable [] statvfsResult, boolean checkNfs) {
            this.statvfsResult = statvfsResult;
            this.checkNfs = checkNfs;
        }

        @Override
        protected long @Nullable [] queryStatvfs(String path) {
            statvfsPaths.add(path);
            return statvfsResult;
        }

        @Override
        boolean isCheckNfs() {
            return checkNfs;
        }

        @Override
        List<String> networkFsTypes() {
            return TEST_NETWORK_FS;
        }

        @Override
        List<String> pseudoFsTypes() {
            return TEST_PSEUDO_FS;
        }

        // An exact path rather than a prefix: java.io.tmpdir can be under /run (such as /run/user/1000), and a prefix
        // would exclude the temporary directory testParseFileStoresFallsBackToFileWhenStatvfsReturnsNull mounts
        @Override
        boolean isExcluded(String path, String volume) {
            return path.equals(EXCLUDED_MOUNT);
        }

        @Override
        String resolveLogicalVolume(String volume) {
            return "";
        }

        List<String> getStatvfsPaths() {
            return statvfsPaths;
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void testGetFileStoresReturnsRootMount() {
        StubLinuxFileSystem fs = new StubLinuxFileSystem();
        List<OSFileStore> stores = fs.getFileStoreMatching(null, Collections.emptyMap(), false);
        // Every Linux system has at least a root filesystem
        assertThat(stores, hasSize(greaterThan(0)));

        // Find root mount
        OSFileStore root = null;
        for (OSFileStore store : stores) {
            if ("/".equals(store.getMount())) {
                root = store;
                break;
            }
        }
        assertNotNull(root, "Root mount should be present");
        assertThat(root.getMount(), is("/"));
        assertThat(root.getType(), is(not(emptyString())));
        assertThat(root.getTotalSpace(), is(greaterThan(0L)));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void testGetFileStoresLocalOnly() {
        StubLinuxFileSystem fs = new StubLinuxFileSystem();
        List<OSFileStore> all = fs.getFileStoreMatching(null, Collections.emptyMap(), false);
        List<OSFileStore> local = fs.getFileStoreMatching(null, Collections.emptyMap(), true);
        // Local should be a subset of all
        assertThat(local.size(), is(not(greaterThan(all.size()))));
    }

    @Test
    void testParseNfsAddrIPv4() {
        assertThat(LinuxFileSystem.parseNfsAddr("rw,addr=192.168.1.10"), is("192.168.1.10"));
    }

    @Test
    void testParseNfsAddrAtStart() {
        assertThat(LinuxFileSystem.parseNfsAddr("addr=10.0.0.1,rw"), is("10.0.0.1"));
    }

    @Test
    void testParseNfsAddrMountAddr() {
        assertThat(LinuxFileSystem.parseNfsAddr("rw,mountaddr=10.0.0.1,vers=3"), is("10.0.0.1"));
    }

    @Test
    void testParseNfsAddrIPv6() {
        assertThat(LinuxFileSystem.parseNfsAddr("rw,addr=2001:db8::1,vers=4"), is("2001:db8::1"));
    }

    @Test
    void testParseNfsAddrAbsent() {
        assertThat(LinuxFileSystem.parseNfsAddr("rw,hard,intr"), is(nullValue()));
    }

    @Test
    void testParseNfsAddrIgnoresOtherAddrOptions() {
        assertThat(LinuxFileSystem.parseNfsAddr("rw,clientaddr=10.0.0.5,vers=4.2"), is(nullValue()));
        assertThat(LinuxFileSystem.parseNfsAddr("rw,clientaddr=10.0.0.5,addr=10.0.0.1"), is("10.0.0.1"));
    }

    @Test
    void testIsNfsType() {
        assertThat(LinuxFileSystem.isNfsType("nfs"), is(true));
        assertThat(LinuxFileSystem.isNfsType("nfs4"), is(true));
        assertThat(LinuxFileSystem.isNfsType("cifs"), is(false));
        assertThat(LinuxFileSystem.isNfsType("ext4"), is(false));
        assertThat(LinuxFileSystem.isNfsType("tmpfs"), is(false));
    }

    @Test
    void testProbeNfsHostsFiltersAndDeduplicates() {
        List<String> mounts = """
                /dev/sda1 / ext4 rw,relatime 0 0
                10.0.0.1:/export/a /mnt/nfs-a nfs rw,vers=3,addr=10.0.0.1 0 0
                10.0.0.1:/export/b /mnt/nfs-b nfs rw,vers=3,addr=10.0.0.1 0 0
                [2001:db8::1]:/export/v6 /mnt/nfs-v6 nfs4 rw,vers=4.2,mountaddr=2001:db8::1 0 0
                nfs-no-addr:/export /mnt/nfs-noaddr nfs4 rw,vers=4.2 0 0
                //fileserver/share /mnt/smb cifs rw,addr=10.0.0.2,username=guest 0 0
                10.0.0.3:/short /mnt/short nfs rw,addr=10.0.0.3 0
                """.lines().toList();

        Map<String, AtomicInteger> probeCounts = new ConcurrentHashMap<>();
        Map<String, Boolean> result = LinuxFileSystem.probeNfsHosts(mounts, host -> {
            probeCounts.computeIfAbsent(host, k -> new AtomicInteger()).incrementAndGet();
            return "10.0.0.1".equals(host);
        });

        assertThat(result.keySet(), containsInAnyOrder("10.0.0.1", "2001:db8::1"));
        assertThat(result.get("10.0.0.1"), is(true));
        assertThat(result.get("2001:db8::1"), is(false));
        // Duplicate NFS mounts to 10.0.0.1 are probed once; cifs and short lines are never probed
        AtomicInteger countV4 = probeCounts.get("10.0.0.1");
        assertNotNull(countV4);
        assertThat(countV4.get(), is(1));
        AtomicInteger countV6 = probeCounts.get("2001:db8::1");
        assertNotNull(countV6);
        assertThat(countV6.get(), is(1));
        assertThat(probeCounts.containsKey("10.0.0.2"), is(false));
        assertThat(probeCounts.containsKey("10.0.0.3"), is(false));
    }

    @Test
    void testProbeNfsHostsEmptyWhenNoEligibleMounts() {
        List<String> mounts = List.of("/dev/sda1 / ext4 rw 0 0",
                "//fileserver/share /mnt/smb cifs rw,addr=10.0.0.2 0 0", "malformed line");

        AtomicInteger calls = new AtomicInteger();
        Map<String, Boolean> result = LinuxFileSystem.probeNfsHosts(mounts, host -> {
            calls.incrementAndGet();
            return true;
        });

        assertThat(result.entrySet(), is(empty()));
        assertThat(calls.get(), is(0));
    }

    @Test
    void testParseFileStoresSkipsShortPseudoAndExcludedLines() {
        List<String> mounts = List.of("", "incomplete /mnt ext4 rw 0", "proc /proc proc rw,nosuid 0 0",
                "sysfs /sys sysfs rw 0 0", "tmpfs /run/excluded tmpfs rw 0 0", "/dev/sda1 / ext4 rw,relatime 0 0",
                "/dev/sdb1 /mnt/my\\040drive xfs rw 0 0");

        FixtureLinuxFileSystem fs = new FixtureLinuxFileSystem(new long[] { 1000L, 800L, 4096L, 2048L, 3072L });
        List<OSFileStore> stores = fs.parseFileStores(mounts, null, Map.of("/dev/sda1", "uuid-root"),
                Map.of("/", "ROOT_LABEL"), Collections.emptyMap(), false);

        assertThat(stores, hasSize(2));

        OSFileStore root = stores.get(0);
        assertThat(root.getName(), is("/"));
        assertThat(root.getVolume(), is("/dev/sda1"));
        assertThat(root.getLabel(), is("ROOT_LABEL"));
        assertThat(root.getMount(), is("/"));
        assertThat(root.getUUID(), is("uuid-root"));
        assertThat(root.getDescription(), is("Local Disk"));
        assertThat(root.getTotalInodes(), is(1000L));
        assertThat(root.getFreeInodes(), is(800L));
        assertThat(root.getTotalSpace(), is(4096L));
        assertThat(root.getUsableSpace(), is(2048L));
        assertThat(root.getFreeSpace(), is(3072L));

        OSFileStore spaced = stores.get(1);
        assertThat(spaced.getName(), is("/dev/sdb1"));
        assertThat(spaced.getMount(), is("/mnt/my drive"));
        assertThat(spaced.getLabel(), is("/dev/sdb1"));
        assertThat(spaced.getUUID(), is(""));
        assertThat(spaced.getDescription(), is("Local Disk"));
    }

    @Test
    void testParseFileStoresLabelsEveryMountOfAFileSystem() {
        FixtureLinuxFileSystem fs = new FixtureLinuxFileSystem(new long[] { 1L, 1L, 1L, 1L, 1L }, false);
        Map<String, String> labels = LinuxFileSystem.parseLabelMap("""
                NAME="/dev/sda1" MOUNTPOINT="/boot" LABEL=""
                NAME="/dev/sda2" MOUNTPOINT="/home" LABEL="my disk"
                NAME="/dev/sda3" MOUNTPOINT="/mnt/a b" LABEL="data"
                """.lines().toList());
        List<String> mounts = """
                /dev/sda1 /boot ext4 rw 0 0
                /dev/sda2 /home btrfs rw,subvol=/home 0 0
                /dev/sda2 /srv btrfs rw,subvol=/srv 0 0
                /dev/sda3 /mnt/a\\040b ext4 rw 0 0
                """.lines().toList();

        List<OSFileStore> stores = fs.parseFileStores(mounts, null, Collections.emptyMap(), labels,
                Collections.emptyMap(), false);

        assertThat(stores.stream().map(OSFileStore::getLabel).toList(),
                contains("/dev/sda1", "my disk", "my disk", "data"));
    }

    @Test
    void testParseLabelMapDecodesHexEscapes() {
        Map<String, String> labels = LinuxFileSystem.parseLabelMap("""
                NAME="/dev/sda1" MOUNTPOINT="/mnt/\\x24a" LABEL="my\\x22disk"
                NAME="/dev/sda2" MOUNTPOINT="" LABEL="Donn\\xc3\\xa9es"
                NAME="/dev/mapper/a\\x60b" MOUNTPOINT="" LABEL="data"
                """.lines().toList());

        assertThat(labels, is(Map.of("/dev/sda1", "my\"disk", "/mnt/$a", "my\"disk", "/dev/sda2", "Données",
                "/dev/mapper/a`b", "data")));
    }

    @Test
    void testParseMountLabelMap() {
        Map<String, String> labels = LinuxFileSystem.parseMountLabelMap("""
                MOUNTPOINT LABEL
                /home      my disk
                """.lines().toList());

        assertThat(labels, is(Map.of("MOUNTPOINT", "LABEL", "/home", "my disk")));
    }

    @Test
    void testParseFileStoresUnreachableNfsSkipsStatvfs() {
        List<String> mounts = """
                10.0.0.10:/export/stale /mnt/nfs-down nfs rw,vers=3,addr=10.0.0.10 0 0
                10.0.0.11:/export/live /mnt/nfs-up nfs4 rw,vers=4.2,mountaddr=10.0.0.11 0 0
                nfs-host:/export/plain /mnt/nfs-noaddr nfs rw,vers=3 0 0
                //fileserver/share /mnt/smb cifs rw,addr=10.0.0.10 0 0
                """.lines().toList();

        FixtureLinuxFileSystem fs = new FixtureLinuxFileSystem(new long[] { 500L, 400L, 8192L, 4096L, 6144L });
        Map<String, Boolean> reachability = Map.of("10.0.0.10", false, "10.0.0.11", true);

        List<OSFileStore> stores = fs.parseFileStores(mounts, null, Collections.emptyMap(), Collections.emptyMap(),
                reachability, false);

        assertThat(stores, hasSize(4));

        // Unreachable NFS mount gets sentinel description, zeroed stats, and never calls queryStatvfs
        OSFileStore staleNfs = stores.get(0);
        assertThat(staleNfs.getMount(), is("/mnt/nfs-down"));
        assertThat(staleNfs.getDescription(), is("Network Disk [unreachable]"));
        assertThat(staleNfs.getTotalSpace(), is(0L));
        assertThat(staleNfs.getUsableSpace(), is(0L));
        assertThat(staleNfs.getFreeSpace(), is(0L));
        assertThat(staleNfs.getTotalInodes(), is(0L));
        assertThat(staleNfs.getFreeInodes(), is(0L));

        // Reachable NFS4 mount, NFS mount without addr=, and CIFS mount sharing the same IP all call statvfs
        OSFileStore liveNfs = stores.get(1);
        assertThat(liveNfs.getMount(), is("/mnt/nfs-up"));
        assertThat(liveNfs.getDescription(), is("Network Disk"));
        assertThat(liveNfs.getTotalSpace(), is(8192L));

        OSFileStore noAddrNfs = stores.get(2);
        assertThat(noAddrNfs.getMount(), is("/mnt/nfs-noaddr"));
        assertThat(noAddrNfs.getDescription(), is("Network Disk"));
        assertThat(noAddrNfs.getTotalSpace(), is(8192L));

        OSFileStore cifs = stores.get(3);
        assertThat(cifs.getMount(), is("/mnt/smb"));
        assertThat(cifs.getDescription(), is("Network Disk"));
        assertThat(cifs.getTotalSpace(), is(8192L));

        assertThat(fs.getStatvfsPaths(), containsInAnyOrder("/mnt/nfs-up", "/mnt/nfs-noaddr", "/mnt/smb"));
    }

    @Test
    void testParseFileStoresCheckNfsDisabledQueriesStatvfs() {
        List<String> mounts = List.of("10.0.0.10:/export/stale /mnt/nfs-down nfs rw,vers=3,addr=10.0.0.10 0 0");

        FixtureLinuxFileSystem fs = new FixtureLinuxFileSystem(new long[] { 100L, 50L, 2048L, 1024L, 1024L }, false);
        List<OSFileStore> stores = fs.parseFileStores(mounts, null, Collections.emptyMap(), Collections.emptyMap(),
                Map.of("10.0.0.10", false), false);

        assertThat(stores, hasSize(1));
        assertThat(stores.get(0).getDescription(), is("Network Disk"));
        assertThat(stores.get(0).getTotalSpace(), is(2048L));
        assertThat(fs.getStatvfsPaths(), containsInAnyOrder("/mnt/nfs-down"));
    }

    @Test
    void testParseFileStoresLocalOnlyDescriptionsAndNameMatch() {
        List<String> mounts = """
                /dev/sda1 / ext4 rw 0 0
                tmpfs /tmp tmpfs rw,nosuid 0 0
                zpool/data /mnt/zfs zfs rw 0 0
                10.0.0.10:/export/stale /mnt/nfs nfs rw,addr=10.0.0.10 0 0
                """.lines().toList();

        FixtureLinuxFileSystem fs = new FixtureLinuxFileSystem(new long[] { 10L, 5L, 1024L, 512L, 512L });

        List<OSFileStore> localStores = fs.parseFileStores(mounts, null, null, Collections.emptyMap(),
                Map.of("10.0.0.10", false), true);
        assertThat(localStores, hasSize(3));
        assertThat(localStores.get(0).getDescription(), is("Local Disk"));
        assertThat(localStores.get(1).getDescription(), is("Ram Disk"));
        assertThat(localStores.get(2).getDescription(), is("Mount Point"));

        List<OSFileStore> matched = fs.parseFileStores(mounts, "zpool/data", Collections.emptyMap(),
                Collections.emptyMap(), Collections.emptyMap(), false);
        assertThat(matched, hasSize(1));
        assertThat(matched.get(0).getMount(), is("/mnt/zfs"));
    }

    @Test
    void testParseFileStoresFallsBackToFileWhenStatvfsReturnsNull(@TempDir Path tempDir) {
        String escapedMount = tempDir.toString().replace('\\', '/').replace(" ", "\\040");
        List<String> mounts = List.of("/dev/sda1 " + escapedMount + " ext4 rw 0 0");

        FixtureLinuxFileSystem fs = new FixtureLinuxFileSystem(null);
        List<OSFileStore> stores = fs.parseFileStores(mounts, null, Collections.emptyMap(), Collections.emptyMap(),
                Collections.emptyMap(), false);

        assertThat(stores, hasSize(1));
        assertThat(stores.get(0).getTotalSpace(), is(greaterThan(0L)));
        assertThat(stores.get(0).getTotalInodes(), is(0L));
        assertThat(stores.get(0).getFreeInodes(), is(0L));
    }
}
