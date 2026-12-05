/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static oshi.util.TestFileUtil.writeFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link LinuxGpuStats} sysfs parsing logic using temp directory fixtures. A concrete subclass stubs all NVML
 * methods to unavailable, isolating the sysfs code paths.
 */
class LinuxGpuStatsTest {

    private static final double EPS = 1e-6;

    /** Concrete subclass with NVML always unavailable. Tracks findDevice call count. */
    private static final class StubLinuxGpuStats extends LinuxGpuStats {
        private int findDeviceCallCount;

        StubLinuxGpuStats(String drmDevicePath, String driverName, String pciBusId, String cardName) {
            super(drmDevicePath, driverName, pciBusId, cardName);
        }

        /**
         * Returns the number of times nvmlFindDevice was called.
         *
         * @return call count
         */
        int getFindDeviceCallCount() {
            return findDeviceCallCount;
        }

        @Override
        protected boolean nvmlIsAvailable() {
            return false;
        }

        @Override
        protected boolean nvmlRetain() {
            return false;
        }

        @Override
        protected void nvmlRelease() {
            // nvmlRetain() never succeeds, so there is nothing to release
        }

        @Override
        protected @Nullable String nvmlFindDevice(String busId) {
            findDeviceCallCount++;
            return null;
        }

        @Override
        protected @Nullable String nvmlFindDeviceByName(String name) {
            return null;
        }

        @Override
        protected double nvmlGetGpuUtilization(String deviceId) {
            return -1d;
        }

        @Override
        protected long nvmlGetVramUsed(String deviceId) {
            return -1L;
        }

        @Override
        protected double nvmlGetTemperature(String deviceId) {
            return -1d;
        }

        @Override
        protected double nvmlGetPowerDraw(String deviceId) {
            return -1d;
        }

        @Override
        protected long nvmlGetCoreClockMhz(String deviceId) {
            return -1L;
        }

        @Override
        protected long nvmlGetMemoryClockMhz(String deviceId) {
            return -1L;
        }

        @Override
        protected double nvmlGetFanSpeedPercent(String deviceId) {
            return -1d;
        }
    }

    /**
     * Concrete subclass simulating a working NVML device found by bus ID, reporting the given utilization. Tracks
     * findDevice call count.
     */
    private static final class NvmlLinuxGpuStats extends LinuxGpuStats {
        private final double utilization;

        private int findDeviceCallCount;
        private @Nullable String device = "nvml-device-0";
        private boolean retainSucceeds = true;
        private boolean lookupThrows;
        private int retainCount;
        private int releaseCount;

        NvmlLinuxGpuStats(String drmDevicePath, String driverName, String pciBusId, String cardName) {
            this(drmDevicePath, driverName, pciBusId, cardName, 73.0);
        }

        NvmlLinuxGpuStats(String drmDevicePath, String driverName, String pciBusId, String cardName,
                double utilization) {
            super(drmDevicePath, driverName, pciBusId, cardName);
            this.utilization = utilization;
        }

        /**
         * Returns the number of times nvmlFindDevice was called.
         *
         * @return call count
         */
        int getFindDeviceCallCount() {
            return findDeviceCallCount;
        }

        @Override
        protected boolean nvmlIsAvailable() {
            return true;
        }

        @Override
        protected boolean nvmlRetain() {
            retainCount++;
            return retainSucceeds;
        }

        @Override
        protected void nvmlRelease() {
            releaseCount++;
        }

        @Override
        protected @Nullable String nvmlFindDevice(String busId) {
            findDeviceCallCount++;
            if (lookupThrows) {
                throw new IllegalStateException("lookup failed");
            }
            return device;
        }

        @Override
        protected @Nullable String nvmlFindDeviceByName(String name) {
            return device;
        }

        @Override
        protected double nvmlGetGpuUtilization(String deviceId) {
            return utilization;
        }

        @Override
        protected long nvmlGetVramUsed(String deviceId) {
            return 2147483648L;
        }

        @Override
        protected double nvmlGetTemperature(String deviceId) {
            return 65.0;
        }

        @Override
        protected double nvmlGetPowerDraw(String deviceId) {
            return 120.0;
        }

        @Override
        protected long nvmlGetCoreClockMhz(String deviceId) {
            return 1800L;
        }

        @Override
        protected long nvmlGetMemoryClockMhz(String deviceId) {
            return 7000L;
        }

        @Override
        protected double nvmlGetFanSpeedPercent(String deviceId) {
            return 45.0;
        }
    }

    // -------------------------------------------------------------------------
    // Empty / missing path — all metrics return sentinel
    // -------------------------------------------------------------------------

    /** The card's gt/gt0 directory, given its device directory. Path.getParent() is nullable; here it is not. */
    private static Path gt0Of(Path device) {
        Path card = device.getParent();
        assertNotNull(card);
        return card.resolve("gt/gt0");
    }

    @Test
    void testEmptyPathReturnsSentinels() {
        try (LinuxGpuStats stats = new StubLinuxGpuStats("", "", "", "TestGPU")) {
            assertThat(stats.getGpuUtilization(), is(-1d));
            assertThat(stats.getVramUsed(), is(-1L));
            assertThat(stats.getTemperature(), is(-1d));
            assertThat(stats.getPowerDraw(), is(-1d));
            assertThat(stats.getCoreClockMhz(), is(-1L));
            assertThat(stats.getMemoryClockMhz(), is(-1L));
            assertThat(stats.getFanSpeedPercent(), is(-1d));
            assertThat(stats.getSharedMemoryUsed(), is(-1L));
            assertThat(stats.getGpuTicks().getActiveTicks(), is(0L));
            assertThat(stats.getGpuTicks().getIdleTicks(), is(0L));
        }
    }

    // -------------------------------------------------------------------------
    // Session lifecycle
    // -------------------------------------------------------------------------

    @Test
    void testCloseAndThrow() {
        LinuxGpuStats stats = new StubLinuxGpuStats("", "", "", "TestGPU");
        assertThat(stats.isClosed(), is(false));
        stats.close();
        assertThat(stats.isClosed(), is(true));
        assertThrows(IllegalStateException.class, stats::getGpuUtilization);
        assertThrows(IllegalStateException.class, stats::getVramUsed);
        assertThrows(IllegalStateException.class, stats::getTemperature);
        assertThrows(IllegalStateException.class, stats::getPowerDraw);
        assertThrows(IllegalStateException.class, stats::getCoreClockMhz);
        assertThrows(IllegalStateException.class, stats::getMemoryClockMhz);
        assertThrows(IllegalStateException.class, stats::getFanSpeedPercent);
        assertThrows(IllegalStateException.class, stats::getSharedMemoryUsed);
        assertThrows(IllegalStateException.class, stats::getGpuTicks);
    }

    // -------------------------------------------------------------------------
    // amdgpu driver
    // -------------------------------------------------------------------------

    @Test
    void testAmdgpuUtilization(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("gpu_busy_percent"), "42\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(42.0, EPS));
        }
    }

    @Test
    void testAmdgpuVramUsed(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("mem_info_vram_used"), "1073741824\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getVramUsed(), is(1073741824L));
        }
    }

    @Test
    void testAmdgpuTemperatureFromHwmon(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(hwmon.resolve("temp1_input"), "72000\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getTemperature(), closeTo(72.0, EPS));
        }
    }

    @Test
    void testAmdgpuPowerFromHwmon(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(hwmon.resolve("power1_average"), "150000000\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getPowerDraw(), closeTo(150.0, EPS));
        }
    }

    @Test
    void testAmdgpuCoreClockFromHwmonFreq(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(hwmon.resolve("freq1_input"), "1800000000\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getCoreClockMhz(), is(1800L));
        }
    }

    @Test
    void testAmdgpuCoreClockFallbackToDpm(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        // No hwmon freq1_input, fall back to pp_dpm_sclk
        writeFile(device.resolve("pp_dpm_sclk"), """
                0: 500Mhz
                1: 1200Mhz *
                2: 1800Mhz
                """);

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getCoreClockMhz(), is(1200L));
        }
    }

    @Test
    void testAmdgpuMemoryClockFromHwmonFreq(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(hwmon.resolve("freq2_input"), "1000000000\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getMemoryClockMhz(), is(1000L));
        }
    }

    @Test
    void testAmdgpuMemoryClockFallbackToDpm(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("pp_dpm_mclk"), """
                0: 400Mhz
                1: 800Mhz
                2: 1000Mhz *
                """);

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getMemoryClockMhz(), is(1000L));
        }
    }

    @Test
    void testAmdgpuFanSpeedFromRpm(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(hwmon.resolve("fan1_input"), "1500\n");
        writeFile(hwmon.resolve("fan1_max"), "3000\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getFanSpeedPercent(), closeTo(50.0, EPS));
        }
    }

    @Test
    void testAmdgpuFanSpeedFallbackToPwm(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        // No fan1_input/fan1_max, fall back to pwm1
        // pwm1 range is 0-255; 128 ≈ 50.2%
        writeFile(hwmon.resolve("pwm1"), "128\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getFanSpeedPercent(), closeTo(128.0 / 255.0 * 100.0, EPS));
        }
    }

    // -------------------------------------------------------------------------
    // i915 driver
    // -------------------------------------------------------------------------

    /**
     * Creates a temp directory layout matching real sysfs: {@code card0/device} and {@code card0/gt/gt0}. The
     * constructor computes gt0Path as {@code drmDevicePath + "/../gt/gt0"}, so the "device" dir must be a real
     * subdirectory so that ".." resolves to the card directory.
     *
     * @param tmp the JUnit {@code @TempDir} root
     * @return the {@code device} subdirectory path to pass as {@code drmDevicePath}
     * @throws IOException if directory creation fails
     */
    private static Path createCardWithGt(Path tmp) throws IOException {
        Path card = tmp.resolve("card0");
        Path device = card.resolve("device");
        Path gt0 = card.resolve("gt/gt0");
        Files.createDirectories(device);
        Files.createDirectories(gt0);
        return device;
    }

    @Test
    void testI915Utilization(@TempDir Path tmp) throws IOException {
        Path device = createCardWithGt(tmp);
        Path gt0 = gt0Of(device);
        writeFile(gt0.resolve("rps_act_freq_mhz"), "1200\n");
        writeFile(gt0.resolve("rps_max_freq_mhz"), "1500\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            // 1200/1500 * 100 = 80%
            assertThat(stats.getGpuUtilization(), closeTo(80.0, EPS));
        }
    }

    @Test
    void testI915UtilizationZeroActual(@TempDir Path tmp) throws IOException {
        Path device = createCardWithGt(tmp);
        Path gt0 = gt0Of(device);
        writeFile(gt0.resolve("rps_act_freq_mhz"), "0\n");
        writeFile(gt0.resolve("rps_max_freq_mhz"), "1500\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(0.0, EPS));
        }
    }

    @Test
    void testI915CoreClock(@TempDir Path tmp) throws IOException {
        Path device = createCardWithGt(tmp);
        Path gt0 = gt0Of(device);
        writeFile(gt0.resolve("rps_cur_freq_mhz"), "1350\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            assertThat(stats.getCoreClockMhz(), is(1350L));
        }
    }

    // -------------------------------------------------------------------------
    // xe driver (same paths as i915)
    // -------------------------------------------------------------------------

    @Test
    void testXeUtilization(@TempDir Path tmp) throws IOException {
        Path device = createCardWithGt(tmp);
        Path gt0 = gt0Of(device);
        writeFile(gt0.resolve("rps_act_freq_mhz"), "900\n");
        writeFile(gt0.resolve("rps_max_freq_mhz"), "1800\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "xe", "", "Intel GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(50.0, EPS));
        }
    }

    // -------------------------------------------------------------------------
    // Unknown driver — utilization/clock/memclock return sentinel
    // -------------------------------------------------------------------------

    @Test
    void testUnknownDriverReturnsSentinels(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "nouveau", "", "GPU")) {
            assertThat(stats.getGpuUtilization(), is(-1d));
            assertThat(stats.getCoreClockMhz(), is(-1L));
            assertThat(stats.getMemoryClockMhz(), is(-1L));
        }
    }

    // -------------------------------------------------------------------------
    // Shared memory — amdgpu GTT
    // -------------------------------------------------------------------------

    @Test
    void testAmdgpuSharedMemoryUsed(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("mem_info_gtt_used"), "268435456\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getSharedMemoryUsed(), is(268435456L));
        }
    }

    @Test
    void testNonAmdgpuSharedMemoryReturnsSentinel(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("mem_info_gtt_used"), "268435456\n");

        // Only amdgpu publishes this file; a different driver must not be read out of the same path
        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            assertThat(stats.getSharedMemoryUsed(), is(-1L));
        }
    }

    // -------------------------------------------------------------------------
    // An absent sysfs file is unavailable, not a reading of zero
    // -------------------------------------------------------------------------

    @Test
    void testAmdgpuMissingSysfsFilesReturnSentinelNotZero(@TempDir Path tmp) throws IOException {
        // The directories exist but hold none of the files, which is the common shape: an amdgpu hwmon directory
        // routinely omits power1_average, and reporting 0.0 W there is a plausible-looking wrong answer.
        Path device = tmp.resolve("device");
        Files.createDirectories(device.resolve("hwmon/hwmon0"));

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getGpuUtilization(), is(-1d));
            assertThat(stats.getVramUsed(), is(-1L));
            assertThat(stats.getSharedMemoryUsed(), is(-1L));
            assertThat(stats.getTemperature(), is(-1d));
            assertThat(stats.getPowerDraw(), is(-1d));
            assertThat(stats.getFanSpeedPercent(), is(-1d));
        }
    }

    @Test
    void testAmdgpuZeroIsDistinguishedFromMissing(@TempDir Path tmp) throws IOException {
        // The mirror of the test above: a file that really holds zero must report zero, not the sentinel
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(device.resolve("gpu_busy_percent"), "0\n");
        writeFile(device.resolve("mem_info_vram_used"), "0\n");
        writeFile(device.resolve("mem_info_gtt_used"), "0\n");
        writeFile(hwmon.resolve("power1_average"), "0\n");
        writeFile(hwmon.resolve("pwm1"), "0\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(0.0, EPS));
            assertThat(stats.getVramUsed(), is(0L));
            assertThat(stats.getSharedMemoryUsed(), is(0L));
            assertThat(stats.getPowerDraw(), closeTo(0.0, EPS));
            assertThat(stats.getFanSpeedPercent(), closeTo(0.0, EPS));
        }
    }

    // -------------------------------------------------------------------------
    // NVML device resolution caching
    // -------------------------------------------------------------------------

    @Test
    void testNvmlUnavailableCachesResult() {
        StubLinuxGpuStats stats = new StubLinuxGpuStats("", "", "0000:01:00.0", "GPU");
        // First call resolves and caches
        assertThat(stats.findNvmlDevice() == null, is(true));
        assertThat(stats.getFindDeviceCallCount(), is(0)); // nvmlIsAvailable() is false, never calls findDevice
        // Second call uses cache — still no findDevice calls
        assertThat(stats.findNvmlDevice() == null, is(true));
        assertThat(stats.getFindDeviceCallCount(), is(0));
        stats.close();
    }

    // -------------------------------------------------------------------------
    // Hwmon not present — temperature/power/fan return sentinel
    // -------------------------------------------------------------------------

    @Test
    void testNoHwmonReturnsSentinels(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        // No hwmon subdirectory

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getTemperature(), is(-1d));
            assertThat(stats.getPowerDraw(), is(-1d));
            assertThat(stats.getFanSpeedPercent(), is(-1d));
        }
    }

    // -------------------------------------------------------------------------
    // pp_dpm_sclk with no active entry (no asterisk)
    // -------------------------------------------------------------------------

    @Test
    void testDpmNoActiveEntry(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("pp_dpm_sclk"), """
                0: 500Mhz
                1: 1200Mhz
                """);

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getCoreClockMhz(), is(-1L));
        }
    }

    // -------------------------------------------------------------------------
    // Non-amdgpu driver — VRAM returns sentinel
    // -------------------------------------------------------------------------

    @Test
    void testNonAmdgpuVramReturnsSentinel(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            assertThat(stats.getVramUsed(), is(-1L));
        }
    }

    // -------------------------------------------------------------------------
    // Non-amdgpu driver — memory clock returns sentinel
    // -------------------------------------------------------------------------

    @Test
    void testNonAmdgpuMemoryClockReturnsSentinel(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            assertThat(stats.getMemoryClockMhz(), is(-1L));
        }
    }

    // -------------------------------------------------------------------------
    // i915 utilization with capped value (actual > max)
    // -------------------------------------------------------------------------

    @Test
    void testI915UtilizationCappedAt100(@TempDir Path tmp) throws IOException {
        Path device = createCardWithGt(tmp);
        Path gt0 = gt0Of(device);
        writeFile(gt0.resolve("rps_act_freq_mhz"), "2000\n");
        writeFile(gt0.resolve("rps_max_freq_mhz"), "1500\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "i915", "", "Intel GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(100.0, EPS));
        }
    }

    // -------------------------------------------------------------------------
    // NVML available — all metrics sourced from NVML
    // -------------------------------------------------------------------------

    @Test
    void testNvmlMetrics() {
        try (NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(73.0, EPS));
            assertThat(stats.getVramUsed(), is(2147483648L));
            assertThat(stats.getTemperature(), closeTo(65.0, EPS));
            assertThat(stats.getPowerDraw(), closeTo(120.0, EPS));
            assertThat(stats.getCoreClockMhz(), is(1800L));
            assertThat(stats.getMemoryClockMhz(), is(7000L));
            assertThat(stats.getFanSpeedPercent(), closeTo(45.0, EPS));
        }
    }

    @Test
    void testNvmlOutranksSysfs(@TempDir Path tmp) throws IOException {
        // Every metric is answerable from both sources, with different values, so dropping the NVML branch from any
        // getter fails here rather than silently falling through to sysfs.
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(device.resolve("gpu_busy_percent"), "42\n");
        writeFile(device.resolve("mem_info_vram_used"), "1073741824\n");
        writeFile(hwmon.resolve("temp1_input"), "55000\n");
        writeFile(hwmon.resolve("power1_average"), "90000000\n");
        writeFile(hwmon.resolve("freq1_input"), "1000000000\n");
        writeFile(hwmon.resolve("freq2_input"), "5000000000\n");
        writeFile(hwmon.resolve("fan1_input"), "1000\n");
        writeFile(hwmon.resolve("fan1_max"), "2000\n");

        try (LinuxGpuStats stats = new NvmlLinuxGpuStats(device.toString(), "amdgpu", "0000:01:00.0", "NVIDIA GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(73.0, EPS));
            assertThat(stats.getVramUsed(), is(2147483648L));
            assertThat(stats.getTemperature(), closeTo(65.0, EPS));
            assertThat(stats.getPowerDraw(), closeTo(120.0, EPS));
            assertThat(stats.getCoreClockMhz(), is(1800L));
            assertThat(stats.getMemoryClockMhz(), is(7000L));
            assertThat(stats.getFanSpeedPercent(), closeTo(45.0, EPS));
        }
    }

    @Test
    void testSysfsAnswersWhenNvmlDeclinesEveryMetric(@TempDir Path tmp) throws IOException {
        // The mirror of the test above: the same fixture read through a stub whose NVML answers nothing, confirming
        // each value it pins really is reachable from sysfs and the NVML assertions above are not vacuous.
        Path device = tmp.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        writeFile(device.resolve("gpu_busy_percent"), "42\n");
        writeFile(device.resolve("mem_info_vram_used"), "1073741824\n");
        writeFile(hwmon.resolve("temp1_input"), "55000\n");
        writeFile(hwmon.resolve("power1_average"), "90000000\n");
        writeFile(hwmon.resolve("freq1_input"), "1000000000\n");
        writeFile(hwmon.resolve("freq2_input"), "5000000000\n");
        writeFile(hwmon.resolve("fan1_input"), "1000\n");
        writeFile(hwmon.resolve("fan1_max"), "2000\n");

        try (LinuxGpuStats stats = new StubLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU")) {
            assertThat(stats.getGpuUtilization(), closeTo(42.0, EPS));
            assertThat(stats.getVramUsed(), is(1073741824L));
            assertThat(stats.getTemperature(), closeTo(55.0, EPS));
            assertThat(stats.getPowerDraw(), closeTo(90.0, EPS));
            assertThat(stats.getCoreClockMhz(), is(1000L));
            assertThat(stats.getMemoryClockMhz(), is(5000L));
            assertThat(stats.getFanSpeedPercent(), closeTo(50.0, EPS));
        }
    }

    @Test
    void testNvmlUtilizationUnsupportedReturnsSentinel() {
        // NVML resolves the device but does not support the utilization query, and the nvidia driver exposes no
        // sysfs equivalent to fall back to
        try (LinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU", -1d)) {
            assertThat(stats.getGpuUtilization(), is(-1d));
        }
    }

    @Test
    void testNvmlUtilizationUnavailableFallsBackToSysfs(@TempDir Path tmp) throws IOException {
        Path device = tmp.resolve("device");
        Files.createDirectories(device);
        writeFile(device.resolve("gpu_busy_percent"), "42\n");

        // With no bus ID to match on, the device is correlated by name, which is a substring match in either
        // direction and can therefore answer for a card it does not belong to. NVML declining to report utilization
        // must leave the driver's own reading in place rather than shadowing it with the sentinel.
        try (LinuxGpuStats stats = new NvmlLinuxGpuStats(device.toString(), "amdgpu", "", "AMD GPU", -1d)) {
            assertThat(stats.getGpuUtilization(), closeTo(42.0, EPS));
        }
    }

    @Test
    void testNvmlDeviceResolutionCaching() {
        NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU");
        // First call resolves via bus ID
        assertThat(stats.findNvmlDevice(), is("nvml-device-0"));
        assertThat(stats.getFindDeviceCallCount(), is(1));
        // Second call uses cache — findDevice not called again
        assertThat(stats.findNvmlDevice(), is("nvml-device-0"));
        assertThat(stats.getFindDeviceCallCount(), is(1));
        stats.close();
    }

    @Test
    void testNvmlFallbackToNameLookup() {
        // Bus ID is non-empty so findDevice(busId) is called first, returns null;
        // then falls back to findDeviceByName
        LinuxGpuStats stats = new LinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU") {
            @Override
            protected boolean nvmlIsAvailable() {
                return true;
            }

            @Override
            protected boolean nvmlRetain() {
                return true;
            }

            @Override
            protected void nvmlRelease() {
                // this test does not count releases
            }

            @Override
            protected @Nullable String nvmlFindDevice(String busId) {
                return null;
            }

            @Override
            protected @Nullable String nvmlFindDeviceByName(String name) {
                return "nvml-by-name";
            }

            @Override
            protected double nvmlGetGpuUtilization(String deviceId) {
                return -1d;
            }

            @Override
            protected long nvmlGetVramUsed(String deviceId) {
                return 1024L;
            }

            @Override
            protected double nvmlGetTemperature(String deviceId) {
                return -1d;
            }

            @Override
            protected double nvmlGetPowerDraw(String deviceId) {
                return -1d;
            }

            @Override
            protected long nvmlGetCoreClockMhz(String deviceId) {
                return -1L;
            }

            @Override
            protected long nvmlGetMemoryClockMhz(String deviceId) {
                return -1L;
            }

            @Override
            protected double nvmlGetFanSpeedPercent(String deviceId) {
                return -1d;
            }
        };
        assertThat(stats.findNvmlDevice(), is("nvml-by-name"));
        assertThat(stats.getVramUsed(), is(1024L));
        stats.close();
    }

    // -------------------------------------------------------------------------
    // NVML reference held for the session
    // -------------------------------------------------------------------------

    @Test
    void testNvmlReferenceHeldForSession() {
        NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU");
        assertThat(stats.retainCount, is(0));
        stats.getGpuUtilization();
        stats.getTemperature();
        stats.getVramUsed();
        assertThat(stats.retainCount, is(1));
        assertThat(stats.releaseCount, is(0));
        stats.close();
        stats.close();
        assertThat(stats.releaseCount, is(1));
    }

    @Test
    void testNvmlReferenceReleasedWhenNoDeviceMatches() {
        NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU");
        stats.device = null;
        stats.getTemperature();
        assertThat(stats.retainCount, is(1));
        assertThat(stats.releaseCount, is(1));
        stats.getTemperature();
        stats.close();
        assertThat(stats.retainCount, is(1));
        assertThat(stats.releaseCount, is(1));
    }

    @Test
    void testNvmlReferenceReleasedWhenLookupThrows() {
        NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU");
        stats.lookupThrows = true;
        assertThrows(IllegalStateException.class, stats::getTemperature);
        assertThat(stats.retainCount, is(1));
        assertThat(stats.releaseCount, is(1));
        // The lookup is retried, and the new reference is the only one held
        stats.lookupThrows = false;
        assertThat(stats.getTemperature(), closeTo(65.0, EPS));
        assertThat(stats.retainCount, is(2));
        stats.close();
        assertThat(stats.releaseCount, is(2));
    }

    @Test
    void testNvmlReadsWorkWhenRetainFails() {
        // A failed retain leaves each query to its own init/shutdown pair, so metrics still read and nothing is
        // released
        NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU");
        stats.retainSucceeds = false;
        assertThat(stats.getTemperature(), closeTo(65.0, EPS));
        assertThat(stats.getPowerDraw(), closeTo(120.0, EPS));
        assertThat(stats.retainCount, is(1));
        stats.close();
        assertThat(stats.releaseCount, is(0));
    }

    @Test
    void testNvmlReferenceNotTakenWithoutRead() {
        NvmlLinuxGpuStats stats = new NvmlLinuxGpuStats("", "nvidia", "0000:01:00.0", "NVIDIA GPU");
        stats.close();
        assertThat(stats.retainCount, is(0));
        assertThat(stats.releaseCount, is(0));
    }

    // -------------------------------------------------------------------------
    // Protected getters
    // -------------------------------------------------------------------------

    @Test
    void testProtectedGetters() {
        StubLinuxGpuStats stats = new StubLinuxGpuStats("/dev/path", "amdgpu", "0000:03:00.0", "RX 7900");
        assertThat(stats.getPciBusId(), is("0000:03:00.0"));
        assertThat(stats.getCardName(), is("RX 7900"));
        stats.close();
    }
}
