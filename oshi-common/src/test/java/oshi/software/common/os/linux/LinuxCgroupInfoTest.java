/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static oshi.software.os.CgroupInfo.DEFAULT_CPU_PERIOD;
import static oshi.software.os.CgroupInfo.UNLIMITED;
import static oshi.software.os.CgroupInfo.UNLIMITED_CPUS;
import static oshi.software.os.CgroupInfo.UNLIMITED_MEMORY;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.CgroupInfo;

class LinuxCgroupInfoTest {

    private final LinuxCgroupInfo cgroup = new LinuxCgroupInfo();

    private static final String CONTAINER_ID = "3f4b6e1c9a2d8f7e5b0c1a2d3e4f5a6b7c8d9e0f1a2b3c4d5e6f7a8b9c0d1e2f";

    private static final List<String> FILESYSTEMS_V2 = Arrays.asList("nodev\tsysfs", "nodev\tcgroup2",
            "nodev\tcgroup");
    private static final List<String> FILESYSTEMS_V1 = Arrays.asList("nodev\tsysfs", "nodev\tcgroup");

    @Test
    void containerCgroupsAreRecognized() {
        assertTrue(LinuxCgroupInfo.hasContainerMarker("0::/system.slice/docker-" + CONTAINER_ID + ".scope"));
        assertTrue(LinuxCgroupInfo.hasContainerMarker("12:cpu,cpuacct:/docker/" + CONTAINER_ID));
        assertTrue(LinuxCgroupInfo.hasContainerMarker(
                "0::/kubepods.slice/kubepods-burstable.slice/cri-containerd-" + CONTAINER_ID + ".scope"));
        assertTrue(LinuxCgroupInfo.hasContainerMarker("/machine.slice/libpod-" + CONTAINER_ID + ".scope"));
    }

    @Test
    void detectVersionUnifiedV2() {
        assertEquals(2, LinuxCgroupInfo.detectVersion(FILESYSTEMS_V2,
                Collections.singletonList("0::/user.slice/user-1000.slice/session-2.scope")));
        assertEquals(2, LinuxCgroupInfo.detectVersion(FILESYSTEMS_V2, Collections.singletonList("0::/")));
    }

    @Test
    void detectVersionV1AndHybrid() {
        // v1: one entry per controller hierarchy
        assertEquals(1, LinuxCgroupInfo.detectVersion(FILESYSTEMS_V1,
                Arrays.asList("12:cpu,cpuacct:/docker/abc", "11:memory:/docker/abc", "10:pids:/docker/abc")));
        // Hybrid: a unified v2 entry alongside v1 controller entries falls back to v1
        assertEquals(1, LinuxCgroupInfo.detectVersion(FILESYSTEMS_V2,
                Arrays.asList("0::/user.slice", "12:cpu,cpuacct:/user.slice", "11:memory:/user.slice")));
        // A single v2-shaped entry without cgroup2 in /proc/filesystems is not treated as v2
        assertEquals(1, LinuxCgroupInfo.detectVersion(FILESYSTEMS_V1, Collections.singletonList("0::/")));
    }

    @Test
    void detectVersionNoCgroup() {
        assertEquals(0, LinuxCgroupInfo.detectVersion(FILESYSTEMS_V2, Collections.emptyList()));
        assertEquals(0, LinuxCgroupInfo.detectVersion(Collections.emptyList(), Collections.emptyList()));
    }

    @Test
    void parseCgroupPathV2() {
        assertEquals("/user.slice/user-1000.slice",
                LinuxCgroupInfo.parseCgroupPath(2, Collections.singletonList("0::/user.slice/user-1000.slice")));
        assertEquals("/", LinuxCgroupInfo.parseCgroupPath(2, Collections.singletonList("0::/")));
        assertEquals("/", LinuxCgroupInfo.parseCgroupPath(2, Collections.singletonList("0::")));
    }

    @Test
    void parseCgroupPathV1AndMissing() {
        // v1 uses controller-specific paths, so no single path is reported
        assertEquals("", LinuxCgroupInfo.parseCgroupPath(1,
                Arrays.asList("12:cpu,cpuacct:/docker/abc", "11:memory:/docker/abc")));
        assertEquals("", LinuxCgroupInfo.parseCgroupPath(0, Collections.emptyList()));
        assertEquals("", LinuxCgroupInfo.parseCgroupPath(2, Collections.emptyList()));
        // A v2 version with a malformed entry yields no path rather than guessing
        assertEquals("", LinuxCgroupInfo.parseCgroupPath(2, Collections.singletonList("12:cpu:/docker/abc")));
    }

    @Test
    void hostDockerUnitsAreNotContainers() {
        assertFalse(LinuxCgroupInfo.hasContainerMarker("0::/system.slice/docker-registry.service"));
        assertFalse(LinuxCgroupInfo.hasContainerMarker("0::/system.slice/docker.service"));
        assertFalse(LinuxCgroupInfo.hasContainerMarker("0::/system.slice/docker-abc123.scope"));
        assertFalse(LinuxCgroupInfo.hasContainerMarker("0::/user.slice/user-1000.slice/session-2.scope"));
        assertFalse(LinuxCgroupInfo.hasContainerMarker(""));
    }

    @Test
    void readCpuQuotaV2WithLimit(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.max"), "200000 100000\n");
        assertEquals(200000L, cgroup.readCpuQuotaV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuQuotaV2Unlimited(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.max"), "max 100000\n");
        assertEquals(UNLIMITED, cgroup.readCpuQuotaV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuQuotaV2MissingFile(@TempDir Path tempDir) {
        assertEquals(UNLIMITED, cgroup.readCpuQuotaV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuPeriodV2(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.max"), "200000 50000\n");
        assertEquals(50000L, cgroup.readCpuPeriodV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuPeriodV2Default(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.max"), "max\n");
        assertEquals(DEFAULT_CPU_PERIOD, cgroup.readCpuPeriodV2(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryLimitV2WithLimit(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.max"), "1073741824\n");
        assertEquals(1073741824L, cgroup.readMemoryLimitV2(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryLimitV2Unlimited(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.max"), "max\n");
        assertEquals(UNLIMITED_MEMORY, cgroup.readMemoryLimitV2(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryUsageV2(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.current"), "536870912\n");
        assertEquals(536870912L, cgroup.readMemoryUsageV2(tempDir.toString() + "/"));
    }

    @Test
    void readPidLimitV2WithLimit(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.max"), "1024\n");
        assertEquals(1024L, cgroup.readPidLimitV2(tempDir.toString() + "/"));
    }

    @Test
    void readPidLimitV2Unlimited(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.max"), "max\n");
        assertEquals(UNLIMITED, cgroup.readPidLimitV2(tempDir.toString() + "/"));
    }

    @Test
    void readPidCurrentV2(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.current"), "42\n");
        assertEquals(42L, cgroup.readPidCurrentV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuUsageV2(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.stat"), """
                usage_usec 5000000
                nr_periods 100
                """);
        // 5000000 usec * 1000 ns/usec = 5000000000 ns
        assertEquals(5_000_000_000L, cgroup.readCpuUsageV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuPeriodV2MissingFile(@TempDir Path tempDir) {
        assertEquals(DEFAULT_CPU_PERIOD, cgroup.readCpuPeriodV2(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryLimitV2MissingFile(@TempDir Path tempDir) {
        assertEquals(UNLIMITED_MEMORY, cgroup.readMemoryLimitV2(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryUsageV2MissingFile(@TempDir Path tempDir) {
        assertEquals(0L, cgroup.readMemoryUsageV2(tempDir.toString() + "/"));
    }

    @Test
    void readPidLimitV2MissingFile(@TempDir Path tempDir) {
        assertEquals(UNLIMITED, cgroup.readPidLimitV2(tempDir.toString() + "/"));
    }

    @Test
    void readPidCurrentV2MissingFile(@TempDir Path tempDir) {
        assertEquals(0L, cgroup.readPidCurrentV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuUsageV2MissingFile(@TempDir Path tempDir) {
        assertEquals(0L, cgroup.readCpuUsageV2(tempDir.toString() + "/"));
    }

    @Test
    void readCpuUsageV2LineOrder(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.stat"), """
                nr_periods 100
                usage_usec 3000
                nr_throttled 5
                """);
        assertEquals(3_000_000L, cgroup.readCpuUsageV2(tempDir.toString() + "/"));
    }

    @Test
    void effectiveCpusWithQuota() {
        assertEquals(1.5d, new CgroupInfo() {
            @Override
            public long getCpuQuota() {
                return 150000L;
            }

            @Override
            public long getCpuPeriod() {
                return 100000L;
            }
        }.getEffectiveCpus());
    }

    @Test
    void effectiveCpusUnlimited() {
        assertEquals(UNLIMITED_CPUS, new CgroupInfo() {
        }.getEffectiveCpus());
    }

    // --- Interface default tests ---

    @Test
    void interfaceDefaults() {
        CgroupInfo defaults = new CgroupInfo() {
        };
        assertFalse(defaults.isContainerized());
        assertEquals(0, defaults.getVersion());
        assertEquals(UNLIMITED, defaults.getCpuQuota());
        assertEquals(DEFAULT_CPU_PERIOD, defaults.getCpuPeriod());
        assertEquals(0L, defaults.getCpuUsage());
        assertEquals(UNLIMITED_CPUS, defaults.getEffectiveCpus());
        assertEquals(UNLIMITED_MEMORY, defaults.getMemoryLimit());
        assertEquals(0L, defaults.getMemoryUsage());
        assertEquals(UNLIMITED, defaults.getPidLimit());
        assertEquals(0L, defaults.getPidCurrent());
    }

    // --- LinuxCgroupInfo integration (runs on current host) ---

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoVersionIsValid() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        int version = info.getVersion();
        assertTrue(version >= 0 && version <= 2, "Version should be 0, 1, or 2, got " + version);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoCpuUsageNonNegative() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        assertTrue(info.getCpuUsage() >= 0, "CPU usage should be non-negative");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoMemoryUsageNonNegative() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        assertTrue(info.getMemoryUsage() >= 0, "Memory usage should be non-negative");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoPidCurrentNonNegative() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        assertTrue(info.getPidCurrent() >= 0, "PID current should be non-negative");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoCpuQuotaValid() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        long quota = info.getCpuQuota();
        assertTrue(quota == UNLIMITED || quota > 0, "CPU quota should be -1 (unlimited) or positive");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoCpuPeriodPositive() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        assertTrue(info.getCpuPeriod() > 0, "CPU period should be positive");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoMemoryLimitValid() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        long limit = info.getMemoryLimit();
        assertTrue(limit == UNLIMITED_MEMORY || limit > 0, "Memory limit should be unlimited or positive");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void linuxCgroupInfoPidLimitValid() {
        LinuxCgroupInfo info = new LinuxCgroupInfo();
        long limit = info.getPidLimit();
        assertTrue(limit == UNLIMITED || limit > 0, "PID limit should be -1 (unlimited) or positive");
    }

    // --- V1 tests ---

    @Test
    void readCpuQuotaV1WithLimit(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.cfs_quota_us"), "50000\n");
        assertEquals(50000L, cgroup.readCpuQuotaV1(tempDir.toString() + "/"));
    }

    @Test
    void readCpuQuotaV1Unlimited(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.cfs_quota_us"), "-1\n");
        assertEquals(-1L, cgroup.readCpuQuotaV1(tempDir.toString() + "/"));
    }

    @Test
    void readCpuQuotaV1MissingFile(@TempDir Path tempDir) {
        assertEquals(UNLIMITED, cgroup.readCpuQuotaV1(tempDir.toString() + "/"));
    }

    @Test
    void readCpuPeriodV1(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.cfs_period_us"), "50000\n");
        assertEquals(50000L, cgroup.readCpuPeriodV1(tempDir.toString() + "/"));
    }

    @Test
    void readCpuPeriodV1Default(@TempDir Path tempDir) {
        assertEquals(DEFAULT_CPU_PERIOD, cgroup.readCpuPeriodV1(tempDir.toString() + "/"));
    }

    @Test
    void readCpuUsageV1(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpuacct.usage"), "123456789\n");
        assertEquals(123456789L, cgroup.readCpuUsageV1(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryLimitV1WithLimit(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.limit_in_bytes"), "2147483648\n");
        assertEquals(2147483648L, cgroup.readMemoryLimitV1(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryLimitV1Unlimited(@TempDir Path tempDir) throws IOException {
        // Kernel reports near-max value for unlimited
        String nearMax = String.valueOf(Long.MAX_VALUE - 4095);
        Files.writeString(tempDir.resolve("memory.limit_in_bytes"), (nearMax + "\n"));
        assertEquals(UNLIMITED_MEMORY, cgroup.readMemoryLimitV1(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryLimitV1BelowThreshold(@TempDir Path tempDir) throws IOException {
        // A large but valid limit (8 TiB) should be returned as-is, not treated as unlimited
        long eightTiB = 8L * 1024 * 1024 * 1024 * 1024;
        Files.writeString(tempDir.resolve("memory.limit_in_bytes"), (eightTiB + "\n"));
        assertEquals(eightTiB, cgroup.readMemoryLimitV1(tempDir.toString() + "/"));
    }

    @Test
    void readMemoryUsageV1(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.usage_in_bytes"), "1048576\n");
        assertEquals(1048576L, cgroup.readMemoryUsageV1(tempDir.toString() + "/"));
    }

    @Test
    void readPidLimitV1WithLimit(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.max"), "512\n");
        assertEquals(512L, cgroup.readPidLimitV1(tempDir.toString() + "/"));
    }

    @Test
    void readPidLimitV1Unlimited(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.max"), "max\n");
        assertEquals(UNLIMITED, cgroup.readPidLimitV1(tempDir.toString() + "/"));
    }

    @Test
    void readPidCurrentV1(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.current"), "17\n");
        assertEquals(17L, cgroup.readPidCurrentV1(tempDir.toString() + "/"));
    }

    // --- Dispatch tests using subclass to force version ---

    @Test
    void dispatchV2CpuUsage(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpu.stat"), "usage_usec 1000\n");
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(2, tempDir.toString() + "/");
        assertEquals(1_000_000L, testable.getCpuUsage());
    }

    @Test
    void dispatchV2MemoryUsage(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.current"), "4096\n");
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(2, tempDir.toString() + "/");
        assertEquals(4096L, testable.getMemoryUsage());
    }

    @Test
    void dispatchV2PidCurrent(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.current"), "5\n");
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(2, tempDir.toString() + "/");
        assertEquals(5L, testable.getPidCurrent());
    }

    @Test
    void dispatchV1CpuUsage(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("cpuacct.usage"), "999\n");
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(1, tempDir.toString() + "/");
        assertEquals(999L, testable.getCpuUsage());
    }

    @Test
    void dispatchV1MemoryUsage(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("memory.usage_in_bytes"), "2048\n");
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(1, tempDir.toString() + "/");
        assertEquals(2048L, testable.getMemoryUsage());
    }

    @Test
    void dispatchV1PidCurrent(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pids.current"), "3\n");
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(1, tempDir.toString() + "/");
        assertEquals(3L, testable.getPidCurrent());
    }

    @Test
    void dispatchVersion0ReturnsDefaults() {
        TestableLinuxCgroupInfo testable = new TestableLinuxCgroupInfo(0, "/nonexistent/");
        assertEquals(0L, testable.getCpuUsage());
        assertEquals(0L, testable.getMemoryUsage());
        assertEquals(0L, testable.getPidCurrent());
    }

    /**
     * Test subclass that overrides version detection and path resolution to enable unit testing of dispatch logic.
     */
    static class TestableLinuxCgroupInfo extends LinuxCgroupInfo {

        private final int version;
        private final String basePath;

        TestableLinuxCgroupInfo(int version, String basePath) {
            this.version = version;
            this.basePath = basePath;
        }

        @Override
        public int getVersion() {
            return version;
        }

        @Override
        long readCpuUsageV2() {
            return super.readCpuUsageV2(basePath);
        }

        @Override
        long readCpuUsageV1() {
            return super.readCpuUsageV1(basePath);
        }

        @Override
        long readMemoryUsageV2() {
            return super.readMemoryUsageV2(basePath);
        }

        @Override
        long readMemoryUsageV1() {
            return super.readMemoryUsageV1(basePath);
        }

        @Override
        long readPidCurrentV2() {
            return super.readPidCurrentV2(basePath);
        }

        @Override
        long readPidCurrentV1() {
            return super.readPidCurrentV1(basePath);
        }
    }
}
