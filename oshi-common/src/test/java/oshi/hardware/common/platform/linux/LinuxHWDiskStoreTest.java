/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.hardware.HWPartition;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;
import oshi.util.linux.DevPath;
import oshi.util.linux.ProcPath;

@EnabledOnOs(OS.LINUX)
class LinuxHWDiskStoreTest {

    @TempDir
    private Path tempDir;

    @Test
    void testParseMountsMap() {
        Map<String, String> mounts = LinuxHWDiskStore.parseMountsMap(List.of(
                "/dev/sda1 /mnt/my\\040disk ext4 rw,relatime 0 0", "/dev/vda1 /var/lib/data ext4 rw,relatime 0 0",
                // A bind mount of the same device does not replace its first mount
                "/dev/vda1 /etc/hosts ext4 rw,relatime 0 0", "tmpfs /tmp tmpfs rw 0 0", "malformed"));
        assertThat(mounts.size(), is(2));
        assertThat(mounts.get("/dev/sda1"), is("/mnt/my disk"));
        assertThat(mounts.get("/dev/vda1"), is("/var/lib/data"));
    }

    @Test
    void testGetModelForDmDevice() {
        assertThat(LinuxHWDiskStore.getModelForDmDevice("LVM-test"), is(LinuxHWDiskStore.LOGICAL_VOLUME_GROUP));
        assertThat(LinuxHWDiskStore.getModelForDmDevice("CRYPT-LUKS2-test"), is(LinuxHWDiskStore.ENCRYPTED_VOLUME));
        assertThat(LinuxHWDiskStore.getModelForDmDevice("DMRAID-test"), is(LinuxHWDiskStore.DEVICE_MAPPER));
        assertThat(LinuxHWDiskStore.getModelForDmDevice(null), is(LinuxHWDiskStore.DEVICE_MAPPER));
    }

    @Test
    void testDeviceMapperUuidTypeChecks() {
        assertThat(LinuxHWDiskStore.isLogicalVolume("LVM-test"), is(true));
        assertThat(LinuxHWDiskStore.isLogicalVolume("CRYPT-LUKS2-test"), is(false));
        assertThat(LinuxHWDiskStore.isLogicalVolume(null), is(false));

        assertThat(LinuxHWDiskStore.isEncryptedVolume("CRYPT-LUKS2-test"), is(true));
        assertThat(LinuxHWDiskStore.isEncryptedVolume("LVM-test"), is(false));
        assertThat(LinuxHWDiskStore.isEncryptedVolume(null), is(false));
    }

    @Test
    void testSplitLvmDmName() {
        assertThat(LinuxHWDiskStore.splitLvmDmName("vg0-root"), is(new String[] { "vg0", "root" }));
        assertThat(LinuxHWDiskStore.splitLvmDmName("my--vg-lv--home"), is(new String[] { "my-vg", "lv-home" }));
        assertThat(LinuxHWDiskStore.splitLvmDmName("vg0-snap-cow"), is(new String[] { "vg0", "snap" }));
        assertThat(LinuxHWDiskStore.splitLvmDmName("vg0-pool_tmeta"), is(new String[] { "vg0", "pool_tmeta" }));
        assertThat(LinuxHWDiskStore.splitLvmDmName("vg0"), is(new String[] { "vg0", "" }));
        assertThat(LinuxHWDiskStore.splitLvmDmName(""), is(new String[] { "", "" }));
    }

    @Test
    void testGetDmDevicePath() {
        assertThat(LinuxHWDiskStore.getDmDevicePath("cryptroot", "/dev/dm-0"), is("/dev/mapper/cryptroot"));
        assertThat(LinuxHWDiskStore.getDmDevicePath(null, "/dev/dm-0"), is("/dev/dm-0"));
        assertThat(LinuxHWDiskStore.getDmDevicePath("", "/dev/dm-0"), is("/dev/dm-0"));
    }

    @Test
    void testGetMountPointForDmDevice() {
        Map<String, String> mountsMap = new HashMap<>();
        mountsMap.put("/dev/mapper/cryptroot", "/");
        mountsMap.put("/dev/dm-0", "/mnt/fallback");

        assertThat(LinuxHWDiskStore.getMountPointForDmDevice(mountsMap, "cryptroot", "/dev/dm-0", "/sys/block/dm-0"),
                is("/"));
        assertThat(LinuxHWDiskStore.getMountPointForDmDevice(mountsMap, "missing", "/dev/dm-0", "/sys/block/dm-0"),
                is("/mnt/fallback"));
    }

    @Test
    void testGetMountPointForDmDeviceFallsBackToHoldersDirectory() throws IOException {
        Map<String, String> mountsMap = new HashMap<>();
        Path sysPath = tempDir.resolve("sys/block/dm-0");
        Files.createDirectories(sysPath.resolve("holders"));
        Files.createFile(sysPath.resolve("holders/dm-1"));

        assertThat(LinuxHWDiskStore.getMountPointForDmDevice(mountsMap, "missing", "/dev/dm-0", sysPath.toString()),
                is("dm-1"));
    }

    @Test
    void testAddDeviceMapperPartitionForLogicalVolume() {
        TestLinuxHWDiskStore store = new TestLinuxHWDiskStore();

        LinuxHWDiskStore.addDeviceMapperPartition(store, new HashMap<>(), "LVM-test", "vg", "lv", null, "/dev/dm-0",
                "dm-0", "/sys/block/dm-0", "ext4", "uuid", "label", 1024L, 253, 0);

        HWPartition partition = store.getPartitions().get(0);
        assertThat(store.getPartitions().size(), is(1));
        assertThat(partition.getIdentification(), is("/dev/vg/lv"));
        assertThat(partition.getName(), is("dm-0"));
        assertThat(partition.getType(), is("ext4"));
        assertThat(partition.getUuid(), is("uuid"));
        assertThat(partition.getLabel(), is("label"));
        assertThat(partition.getSize(), is(1024L));
        assertThat(partition.getMajor(), is(253));
        assertThat(partition.getMinor(), is(0));
        assertThat(partition.getMountPoint(), is("/dev/mapper/vg-lv"));
    }

    @Test
    void testAddDeviceMapperPartitionSkipsLogicalVolumeWithoutNames() {
        TestLinuxHWDiskStore store = new TestLinuxHWDiskStore();

        LinuxHWDiskStore.addDeviceMapperPartition(store, new HashMap<>(), "LVM-test", null, "lv", null, "/dev/dm-0",
                "dm-0", "/sys/block/dm-0", null, null, null, 1024L, 253, 0);

        assertThat(store.getPartitions().isEmpty(), is(true));
    }

    @Test
    void testAddDeviceMapperPartitionForEncryptedVolumeWithMapperName() {
        TestLinuxHWDiskStore store = new TestLinuxHWDiskStore();
        Map<String, String> mountsMap = new HashMap<>();
        mountsMap.put("/dev/mapper/cryptroot", "/");

        LinuxHWDiskStore.addDeviceMapperPartition(store, mountsMap, "CRYPT-LUKS2-test", null, null, "cryptroot",
                "/dev/dm-0", "dm-0", "/sys/block/dm-0", null, null, null, 2048L, 253, 1);

        HWPartition partition = store.getPartitions().get(0);
        assertThat(store.getPartitions().size(), is(1));
        assertThat(partition.getIdentification(), is("/dev/mapper/cryptroot"));
        assertThat(partition.getType(), is("partition"));
        assertThat(partition.getUuid(), is(""));
        assertThat(partition.getLabel(), is(""));
        assertThat(partition.getMountPoint(), is("/"));
    }

    @Test
    void testAddDeviceMapperPartitionForEncryptedVolumeFallsBackToDevnode() {
        TestLinuxHWDiskStore store = new TestLinuxHWDiskStore();
        Map<String, String> mountsMap = new HashMap<>();
        mountsMap.put("/dev/dm-0", "/mnt/crypt");

        LinuxHWDiskStore.addDeviceMapperPartition(store, mountsMap, "CRYPT-LUKS2-test", null, null, null, "/dev/dm-0",
                "dm-0", "/sys/block/dm-0", "xfs", "uuid", "label", 2048L, 253, 1);

        HWPartition partition = store.getPartitions().get(0);
        assertThat(store.getPartitions().size(), is(1));
        assertThat(partition.getIdentification(), is("/dev/dm-0"));
        assertThat(partition.getType(), is("xfs"));
        assertThat(partition.getMountPoint(), is("/mnt/crypt"));
    }

    @Test
    void testAddDeviceMapperPartitionSkipsGenericDeviceMapper() {
        TestLinuxHWDiskStore store = new TestLinuxHWDiskStore();

        LinuxHWDiskStore.addDeviceMapperPartition(store, new HashMap<>(), "DMRAID-test", null, null, "dmraid",
                "/dev/dm-0", "dm-0", "/sys/block/dm-0", null, null, null, 1024L, 253, 0);

        assertThat(store.getPartitions().isEmpty(), is(true));
    }

    /**
     * Writes a {@code stat} file with the given leading fields, padded with zeros to the field count of this kernel's
     * {@code /proc/diskstats}, which is the count the parser expects, or to the 11 fields it assumes without one.
     */
    private void writeStat(String sysfsName, long... fields) throws IOException {
        String diskstats = FileUtil.getStringFromFile(ProcPath.DISKSTATS);
        int length = diskstats.isEmpty() ? 11 : ParseUtil.countStringToLongArray(diskstats, ' ');
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.max(length, fields.length); i++) {
            sb.append(' ').append(i < fields.length ? fields[i] : 0L);
        }
        Path dir = Files.createDirectories(tempDir.resolve(sysfsName));
        Files.writeString(dir.resolve("stat"), sb.append('\n').toString());
    }

    @Test
    void testUpdateAttributesReadsStat() throws IOException {
        // reads, merged, sectors read, ms reading, writes, merged, sectors written, ms writing, in flight, ms active
        writeStat("sda", 100, 1, 2000, 30, 50, 2, 4000, 60, 3, 700);
        LinuxHWDiskStore disk = new TestLinuxHWDiskStore(DevPath.NODE_ROOT + "sda");
        assertThat(disk.updateAttributes(tempDir.toString() + "/"), is(true));
        assertThat(disk.getReads(), is(100L));
        assertThat(disk.getReadBytes(), is(2000L * 512));
        assertThat(disk.getWrites(), is(50L));
        assertThat(disk.getWriteBytes(), is(4000L * 512));
        assertThat(disk.getCurrentQueueLength(), is(3L));
        assertThat(disk.getTransferTime(), is(700L));
        assertThat(disk.getTimeStamp(), is(greaterThan(0L)));
    }

    @Test
    void testUpdateAttributesEncodesSlashInName() throws IOException {
        writeStat("cciss!c0d0", 7);
        LinuxHWDiskStore disk = new TestLinuxHWDiskStore(DevPath.NODE_ROOT + "cciss/c0d0");
        assertThat(disk.updateAttributes(tempDir.toString() + "/"), is(true));
        assertThat(disk.getReads(), is(7L));
    }

    @Test
    void testUpdateAttributesUsesSysPath() {
        // A disk with no sysfs entry exercises the public method on any host, including one with no disks
        LinuxHWDiskStore missing = new TestLinuxHWDiskStore(DevPath.NODE_ROOT + "oshi-no-such-disk");
        assertThat(missing.updateAttributes(), is(false));
    }

    @Test
    void testUpdateAttributesMissingDisk() {
        LinuxHWDiskStore disk = new TestLinuxHWDiskStore(DevPath.NODE_ROOT + "nvme0n1");
        assertThat(disk.updateAttributes(tempDir.toString() + "/"), is(false));
        assertThat(disk.getTimeStamp(), is(0L));
    }

    private static final class TestLinuxHWDiskStore extends LinuxHWDiskStore {
        private TestLinuxHWDiskStore() {
            this("/dev/dm-0");
        }

        private TestLinuxHWDiskStore(String name) {
            super(name, "model", "serial", 4096L, "Virtual");
        }
    }
}
