/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import java.io.File;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.GpuStats;
import oshi.hardware.GpuTicks;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;

/**
 * Linux {@link GpuStats} session. Dynamic metrics are sourced in priority order: NVML (NVIDIA GPUs), then sysfs DRM
 * driver files under {@code /sys/class/drm/cardN/device/}. The hwmon path and driver-specific sysfs paths are resolved
 * once at construction time.
 *
 * <p>
 * GPU ticks are not available on Linux and always return {@code (0L, 0L)}. Shared memory is read from the amdgpu GTT
 * counter and returns -1 on every other driver.
 *
 * <p>
 * Subclasses provide the NVML integration via JNA or FFM by implementing the {@code nvml*} methods.
 */
@ThreadSafe
public abstract class LinuxGpuStats implements GpuStats {

    private final String drmDevicePath;
    private final String driverName;
    private final String pciBusId;
    private final String cardName;

    private final String hwmonPath;
    private final String gt0Path;

    private boolean closed;

    /**
     * Constructor.
     *
     * @param drmDevicePath sysfs device path
     * @param driverName    driver name
     * @param pciBusId      PCI bus ID for NVML correlation
     * @param cardName      card name for NVML fallback lookup
     */
    protected LinuxGpuStats(String drmDevicePath, String driverName, String pciBusId, String cardName) {
        this.drmDevicePath = drmDevicePath;
        this.driverName = driverName;
        this.pciBusId = pciBusId;
        this.cardName = cardName;
        this.hwmonPath = resolveHwmonPath(drmDevicePath);
        this.gt0Path = drmDevicePath.isEmpty() ? "" : drmDevicePath + "/../gt/gt0";
    }

    /**
     * Returns the PCI bus ID.
     *
     * @return PCI bus ID string
     */
    protected String getPciBusId() {
        return pciBusId;
    }

    /**
     * Returns the card name.
     *
     * @return card name string
     */
    protected String getCardName() {
        return cardName;
    }

    // -------------------------------------------------------------------------
    // Abstract NVML methods — implemented by JNA/FFM subclasses
    // -------------------------------------------------------------------------

    /**
     * Returns whether NVML is available.
     *
     * @return true if NVML can be used
     */
    protected abstract boolean nvmlIsAvailable();

    /**
     * Takes one NVML reference, held for the rest of the session so that each query's own init and shutdown only adjust
     * NVML's reference count.
     *
     * @return true if a reference was taken, in which case {@link #nvmlRelease()} is called exactly once
     */
    protected abstract boolean nvmlRetain();

    /**
     * Releases the reference taken by a successful {@link #nvmlRetain()}.
     */
    protected abstract void nvmlRelease();

    /**
     * Finds the NVML device by PCI bus ID.
     *
     * @param busId PCI bus ID
     * @return device identifier string, or {@code null}
     */
    protected abstract @Nullable String nvmlFindDevice(String busId);

    /**
     * Finds the NVML device by GPU name.
     *
     * @param name GPU name
     * @return device identifier string, or {@code null}
     */
    protected abstract @Nullable String nvmlFindDeviceByName(String name);

    /**
     * Returns GPU core utilization via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return utilization percentage (0-100) or -1
     */
    protected abstract double nvmlGetGpuUtilization(String deviceId);

    /**
     * Returns VRAM used in bytes via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return bytes used or -1
     */
    protected abstract long nvmlGetVramUsed(String deviceId);

    /**
     * Returns GPU temperature via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return temperature in °C or -1
     */
    protected abstract double nvmlGetTemperature(String deviceId);

    /**
     * Returns GPU power draw via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return power in watts or -1
     */
    protected abstract double nvmlGetPowerDraw(String deviceId);

    /**
     * Returns GPU core clock via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return core clock in MHz or -1
     */
    protected abstract long nvmlGetCoreClockMhz(String deviceId);

    /**
     * Returns GPU memory clock via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return memory clock in MHz or -1
     */
    protected abstract long nvmlGetMemoryClockMhz(String deviceId);

    /**
     * Returns GPU fan speed via NVML, or -1.
     *
     * @param deviceId NVML device identifier
     * @return fan speed percentage or -1
     */
    protected abstract double nvmlGetFanSpeedPercent(String deviceId);

    // -------------------------------------------------------------------------
    // NVML device resolution — cached
    // -------------------------------------------------------------------------

    // Cached NVML device id; null means not yet resolved, empty string means unavailable
    private @Nullable String nvmlDeviceId;

    // Whether this session holds an NVML reference, released on close or when no device matches
    private boolean nvmlRetained;

    /**
     * Resolves the NVML device identifier, caching the result.
     *
     * @return device identifier, or {@code null} if unavailable
     */
    protected @Nullable String findNvmlDevice() {
        if (nvmlDeviceId != null) {
            return nvmlDeviceId.isEmpty() ? null : nvmlDeviceId;
        }
        if (!nvmlIsAvailable()) {
            nvmlDeviceId = "";
            return null;
        }
        // Hold one NVML reference for the session: without it, every query initializes and tears down the library.
        nvmlRetained = nvmlRetain();
        String id = null;
        try {
            if (!pciBusId.isEmpty()) {
                id = nvmlFindDevice(pciBusId);
            }
            if (id == null) {
                id = nvmlFindDeviceByName(cardName);
            }
        } finally {
            // Also on an exception, which leaves the lookup to be retried and would retain again
            if (id == null) {
                releaseNvml();
            }
        }
        nvmlDeviceId = id != null ? id : "";
        return id;
    }

    private void releaseNvml() {
        if (nvmlRetained) {
            nvmlRetained = false;
            nvmlRelease();
        }
    }

    // -------------------------------------------------------------------------
    // GpuStats implementation
    // -------------------------------------------------------------------------

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            releaseNvml();
        }
    }

    @Override
    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized GpuTicks getGpuTicks() {
        checkOpen();
        return new GpuTicks(0L, 0L);
    }

    @Override
    public synchronized double getGpuUtilization() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = nvmlGetGpuUtilization(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (drmDevicePath.isEmpty()) {
            return -1d;
        }
        String driver = driverName.toLowerCase(Locale.ROOT);
        if ("amdgpu".equals(driver)) {
            return FileUtil.getIntFromFile(drmDevicePath + "/gpu_busy_percent", -1);
        }
        if ("i915".equals(driver) || "xe".equals(driver)) {
            long actual = FileUtil.getLongFromFile(gt0Path + "/rps_act_freq_mhz", -1L);
            long max = FileUtil.getLongFromFile(gt0Path + "/rps_max_freq_mhz");
            if (actual >= 0 && max > 0) {
                return actual == 0 ? 0.0 : Math.min(100.0, actual * 100.0 / max);
            }
        }
        return -1d;
    }

    @Override
    public synchronized long getVramUsed() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            long val = nvmlGetVramUsed(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (drmDevicePath.isEmpty()) {
            return -1L;
        }
        if ("amdgpu".equals(driverName.toLowerCase(Locale.ROOT))) {
            return FileUtil.getLongFromFile(drmDevicePath + "/mem_info_vram_used", -1L);
        }
        return -1L;
    }

    @Override
    public synchronized long getSharedMemoryUsed() {
        checkOpen();
        if (drmDevicePath.isEmpty()) {
            return -1L;
        }
        if ("amdgpu".equals(driverName.toLowerCase(Locale.ROOT))) {
            // GTT is the system memory the GPU has mapped, the counterpart of the Windows Shared Usage counter
            return FileUtil.getLongFromFile(drmDevicePath + "/mem_info_gtt_used", -1L);
        }
        return -1L;
    }

    @Override
    public synchronized double getTemperature() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = nvmlGetTemperature(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (!hwmonPath.isEmpty()) {
            long milliC = FileUtil.getLongFromFile(hwmonPath + "/temp1_input", -1L);
            if (milliC >= 0) {
                return milliC / 1000.0;
            }
        }
        return -1d;
    }

    @Override
    public synchronized double getPowerDraw() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = nvmlGetPowerDraw(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (!hwmonPath.isEmpty()) {
            long microW = FileUtil.getLongFromFile(hwmonPath + "/power1_average", -1L);
            if (microW >= 0) {
                return microW / 1_000_000.0;
            }
        }
        return -1d;
    }

    @Override
    public synchronized long getCoreClockMhz() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            long val = nvmlGetCoreClockMhz(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (drmDevicePath.isEmpty()) {
            return -1L;
        }
        String driver = driverName.toLowerCase(Locale.ROOT);
        if ("amdgpu".equals(driver)) {
            if (!hwmonPath.isEmpty()) {
                long hz = FileUtil.getLongFromFile(hwmonPath + "/freq1_input");
                if (hz > 0) {
                    return hz / 1_000_000L;
                }
            }
            return parseDpmActiveMhz(drmDevicePath + "/pp_dpm_sclk");
        }
        if ("i915".equals(driver) || "xe".equals(driver)) {
            long mhz = FileUtil.getLongFromFile(gt0Path + "/rps_cur_freq_mhz");
            return mhz > 0 ? mhz : -1L;
        }
        return -1L;
    }

    @Override
    public synchronized long getMemoryClockMhz() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            long val = nvmlGetMemoryClockMhz(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (drmDevicePath.isEmpty()) {
            return -1L;
        }
        if ("amdgpu".equals(driverName.toLowerCase(Locale.ROOT))) {
            if (!hwmonPath.isEmpty()) {
                long hz = FileUtil.getLongFromFile(hwmonPath + "/freq2_input");
                if (hz > 0) {
                    return hz / 1_000_000L;
                }
            }
            return parseDpmActiveMhz(drmDevicePath + "/pp_dpm_mclk");
        }
        return -1L;
    }

    @Override
    public synchronized double getFanSpeedPercent() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = nvmlGetFanSpeedPercent(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        if (!hwmonPath.isEmpty()) {
            long fanRpm = FileUtil.getLongFromFile(hwmonPath + "/fan1_input", -1L);
            long fanMax = FileUtil.getLongFromFile(hwmonPath + "/fan1_max");
            if (fanRpm >= 0 && fanMax > 0) {
                return Math.min(100.0, fanRpm * 100.0 / fanMax);
            }
            long pwm = FileUtil.getLongFromFile(hwmonPath + "/pwm1", -1L);
            if (pwm >= 0) {
                return pwm / 255.0 * 100.0;
            }
        }
        return -1d;
    }

    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException(
                    "GpuStats session has been closed. Obtain a new session via GraphicsCard.createStatsSession().");
        }
    }

    private static String resolveHwmonPath(String drmDevicePath) {
        if (drmDevicePath.isEmpty()) {
            return "";
        }
        File hwmonDir = new File(drmDevicePath + "/hwmon");
        File[] entries = hwmonDir.listFiles(f -> f.getName().startsWith("hwmon"));
        if (entries != null && entries.length > 0) {
            return entries[0].getAbsolutePath();
        }
        return "";
    }

    private static long parseDpmActiveMhz(String path) {
        for (String line : FileUtil.readFile(path, false)) {
            if (line.endsWith("*")) {
                int mhzIdx = line.toLowerCase(Locale.ROOT).indexOf("mhz");
                if (mhzIdx > 0) {
                    int start = line.lastIndexOf(' ', mhzIdx - 1);
                    if (start >= 0) {
                        return ParseUtil.parseLongOrDefault(line.substring(start + 1, mhzIdx), -1L);
                    }
                }
            }
        }
        return -1L;
    }
}
