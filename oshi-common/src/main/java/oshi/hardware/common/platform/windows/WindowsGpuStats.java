/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.windows;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.perfmon.GpuInformation.GpuAdapterMemoryProperty;
import oshi.driver.common.windows.perfmon.GpuInformation.GpuEngineProperty;
import oshi.driver.common.windows.wmi.LhmSensor.LhmSensorProperty;
import oshi.driver.common.windows.wmi.WmiResult;
import oshi.driver.common.windows.wmi.WmiUtil;
import oshi.hardware.GpuStats;
import oshi.hardware.GpuTicks;
import oshi.util.tuples.Pair;

/**
 * Common Windows {@link GpuStats} implementation. Dynamic metrics are sourced in priority order: NVML (NVIDIA GPUs),
 * then ADL (AMD GPUs), then LibreHardwareMonitor's WMI provider when that application is running. Utilization has a
 * fourth source below those, a delta of the PDH GPU engine running-time counters, which is vendor-neutral but needs two
 * samples. Memory usage reads the PDH adapter memory counters ahead of LibreHardwareMonitor.
 *
 * <p>
 * Subclasses provide platform-specific native dispatch.
 */
@ThreadSafe
public abstract class WindowsGpuStats implements GpuStats {

    private static final Logger LOG = LoggerFactory.getLogger(WindowsGpuStats.class);

    private static final long MB_TO_BYTES = 1_048_576L;

    private final String luidPrefix;
    private final String lhmParent;
    private final int pciBusNumber;
    private final String pciBusId;
    private final String cardName;

    private boolean closed;

    private volatile @Nullable String cachedNvmlDevice;
    // Whether this session holds an NVML reference, released on close or when no device matches
    private boolean nvmlRetained;
    private volatile int cachedAdlIndex = Integer.MIN_VALUE;
    // Whether this session holds an ADL context, released on close or when no adapter matches
    private boolean adlRetained;
    private volatile @Nullable GpuTicks prevUtilTicks; // NOSONAR java:S3077 - published value is immutable

    /**
     * Constructor.
     *
     * @param luidPrefix   the LUID prefix for PDH counter matching
     * @param lhmParent    the LHM parent identifier
     * @param pciBusNumber the PCI bus number
     * @param pciBusId     the PCI bus ID string
     * @param cardName     the card name
     */
    protected WindowsGpuStats(String luidPrefix, String lhmParent, int pciBusNumber, String pciBusId, String cardName) {
        this.luidPrefix = luidPrefix;
        this.lhmParent = lhmParent;
        this.pciBusNumber = pciBusNumber;
        this.pciBusId = pciBusId;
        this.cardName = cardName;
    }

    // -- Abstract native dispatch methods --

    /**
     * Queries GPU engine performance counters.
     *
     * @return engine counter data
     */
    protected abstract Pair<List<String>, Map<GpuEngineProperty, List<Long>>> queryGpuEngineCounters();

    /**
     * Queries GPU adapter memory performance counters.
     *
     * @return adapter memory counter data
     */
    protected abstract Pair<List<String>, Map<GpuAdapterMemoryProperty, List<Long>>> queryGpuAdapterMemoryCounters();

    /**
     * Queries LHM sensors.
     *
     * @param parent     the parent identifier
     * @param sensorType the sensor type
     * @return the WMI result
     */
    protected abstract WmiResult<LhmSensorProperty> queryLhmSensors(String parent, String sensorType);

    /**
     * Checks whether the NVML library is available.
     *
     * @return whether NVML is available
     */
    protected abstract boolean isNvmlAvailable();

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
     * Finds an NVML device by PCI bus ID.
     *
     * @param pciBusId the PCI bus ID
     * @return the device handle string, or null
     */
    protected abstract @Nullable String nvmlFindDevice(String pciBusId);

    /**
     * Finds an NVML device by name.
     *
     * @param gpuName the GPU name
     * @return the device handle string, or null
     */
    protected abstract @Nullable String nvmlFindDeviceByName(String gpuName);

    /**
     * Gets the GPU core utilization via NVML.
     *
     * @param device the NVML device handle
     * @return utilization percentage (0-100), or negative if unavailable
     */
    protected abstract double nvmlGetGpuUtilization(String device);

    /**
     * Gets the GPU temperature via NVML.
     *
     * @param device the NVML device handle
     * @return temperature in degrees C, or negative if unavailable
     */
    protected abstract double nvmlGetTemperature(String device);

    /**
     * Gets the GPU power draw via NVML.
     *
     * @param device the NVML device handle
     * @return power draw in watts, or negative if unavailable
     */
    protected abstract double nvmlGetPowerDraw(String device);

    /**
     * Gets the GPU core clock via NVML.
     *
     * @param device the NVML device handle
     * @return core clock in MHz, or negative if unavailable
     */
    protected abstract long nvmlGetCoreClockMhz(String device);

    /**
     * Gets the GPU memory clock via NVML.
     *
     * @param device the NVML device handle
     * @return memory clock in MHz, or negative if unavailable
     */
    protected abstract long nvmlGetMemoryClockMhz(String device);

    /**
     * Gets the GPU fan speed via NVML.
     *
     * @param device the NVML device handle
     * @return fan speed percent, or negative if unavailable
     */
    protected abstract double nvmlGetFanSpeedPercent(String device);

    /**
     * Checks whether the ADL library is available.
     *
     * @return whether ADL is available
     */
    protected abstract boolean isAdlAvailable();

    /**
     * Opens an ADL context, held for the rest of the session and used by every ADL query it makes, so that the queries
     * do not each create and destroy one.
     *
     * @return true if a context was opened, in which case {@link #adlRelease()} is called exactly once. If false, the
     *         session makes no ADL queries.
     */
    protected abstract boolean adlRetain();

    /**
     * Destroys the context opened by a successful {@link #adlRetain()}.
     */
    protected abstract void adlRelease();

    /**
     * Finds an ADL adapter index by PCI bus number, using the context opened by {@link #adlRetain()}.
     *
     * @param pciBusNumber the PCI bus number
     * @return the adapter index, or -1 if not found
     */
    protected abstract int adlFindAdapterIndex(int pciBusNumber);

    /**
     * Gets the GPU core utilization via ADL, using the context opened by {@link #adlRetain()}.
     *
     * @param adapterIndex the ADL adapter index
     * @return utilization percentage (0-100), or negative if unavailable
     */
    protected abstract double adlGetGpuUtilization(int adapterIndex);

    /**
     * Gets the GPU temperature via ADL, using the context opened by {@link #adlRetain()}.
     *
     * @param adapterIndex the ADL adapter index
     * @return temperature in degrees C, or negative if unavailable
     */
    protected abstract double adlGetTemperature(int adapterIndex);

    /**
     * Gets the GPU power draw via ADL, using the context opened by {@link #adlRetain()}.
     *
     * @param adapterIndex the ADL adapter index
     * @return power draw in watts, or negative if unavailable
     */
    protected abstract double adlGetPowerDraw(int adapterIndex);

    /**
     * Gets the GPU core clock via ADL, using the context opened by {@link #adlRetain()}.
     *
     * @param adapterIndex the ADL adapter index
     * @return core clock in MHz, or negative if unavailable
     */
    protected abstract long adlGetCoreClockMhz(int adapterIndex);

    /**
     * Gets the GPU memory clock via ADL, using the context opened by {@link #adlRetain()}.
     *
     * @param adapterIndex the ADL adapter index
     * @return memory clock in MHz, or negative if unavailable
     */
    protected abstract long adlGetMemoryClockMhz(int adapterIndex);

    /**
     * Gets the GPU fan speed via ADL, using the context opened by {@link #adlRetain()}.
     *
     * @param adapterIndex the ADL adapter index
     * @return fan speed percent, or negative if unavailable
     */
    protected abstract double adlGetFanSpeedPercent(int adapterIndex);

    // -- GpuStats implementation --

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            releaseNvml();
            releaseAdl();
        }
    }

    @Override
    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized GpuTicks getGpuTicks() {
        checkOpen();
        if (luidPrefix.isEmpty()) {
            return new GpuTicks(0L, 0L);
        }
        Pair<List<String>, Map<GpuEngineProperty, List<Long>>> engineData = queryGpuEngineCounters();
        List<String> instances = engineData.getA();
        Map<GpuEngineProperty, List<Long>> values = engineData.getB();
        List<Long> runningTimes = values.get(GpuEngineProperty.RUNNING_TIME);
        List<Long> runningTimeBases = values.get(GpuEngineProperty.RUNNING_TIME_BASE);
        if (instances.isEmpty() || runningTimes == null || runningTimeBases == null) {
            return new GpuTicks(0L, 0L);
        }
        Map<String, Long> activeByType = new HashMap<>();
        Map<String, Long> baseByType = new HashMap<>();
        String luidLower = luidPrefix.toLowerCase(Locale.ROOT);
        int limit = Math.min(instances.size(), Math.min(runningTimes.size(), runningTimeBases.size()));
        for (int i = 0; i < limit; i++) {
            String inst = instances.get(i).toLowerCase(Locale.ROOT);
            if (!inst.contains(luidLower)) {
                continue;
            }
            int engTypeIdx = inst.lastIndexOf("_engtype_");
            String engType = engTypeIdx >= 0 ? inst.substring(engTypeIdx) : inst;
            activeByType.merge(engType, runningTimes.get(i), Long::sum);
            baseByType.merge(engType, runningTimeBases.get(i), Long::sum);
        }
        if (activeByType.isEmpty()) {
            return new GpuTicks(0L, 0L);
        }
        long totalActive = 0L;
        long totalBase = 0L;
        for (Map.Entry<String, Long> entry : activeByType.entrySet()) {
            totalActive += entry.getValue();
            totalBase += baseByType.getOrDefault(entry.getKey(), 0L);
        }
        long idle = totalBase >= totalActive ? totalBase - totalActive : 0L;
        return new GpuTicks(totalActive, idle);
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
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlGetGpuUtilization(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Load", "GPU Core");
        if (lhm >= 0) {
            return lhm;
        }
        // Vendor-neutral last resort: the PDH engine running-time delta. Unlike the sources above it needs two
        // samples, so the first call after the session opens seeds the baseline and returns the sentinel.
        GpuTicks curr = getGpuTicks();
        GpuTicks prev = this.prevUtilTicks;
        if (prev != null) {
            long dActive = curr.getActiveTicks() - prev.getActiveTicks();
            long dIdle = curr.getIdleTicks() - prev.getIdleTicks();
            if (dActive < 0 || dIdle < 0) {
                prevUtilTicks = curr;
                return -1d;
            }
            long dTotal = dActive + dIdle;
            prevUtilTicks = curr;
            return dTotal > 0 ? dActive * 100.0 / dTotal : -1d;
        }
        prevUtilTicks = curr;
        return -1d;
    }

    @Override
    public synchronized long getVramUsed() {
        checkOpen();
        long pdhResult = queryAdapterMemory(GpuAdapterMemoryProperty.DEDICATED_USAGE);
        if (pdhResult >= 0) {
            return pdhResult;
        }
        if (!lhmParent.isEmpty()) {
            try {
                WmiResult<LhmSensorProperty> sensors = queryLhmSensors(lhmParent, "SmallData");
                for (int i = 0; i < sensors.getResultCount(); i++) {
                    if ("GPU Memory Used".equals(WmiUtil.getString(sensors, LhmSensorProperty.NAME, i))) {
                        float mb = WmiUtil.getFloat(sensors, LhmSensorProperty.VALUE, i);
                        return (long) (mb * MB_TO_BYTES);
                    }
                }
            } catch (Exception e) {
                LOG.debug("LHM GPU memory used query failed", e);
            }
        }
        return -1L;
    }

    @Override
    public synchronized long getSharedMemoryUsed() {
        checkOpen();
        if (luidPrefix.isEmpty()) {
            return -1L;
        }
        return queryAdapterMemory(GpuAdapterMemoryProperty.SHARED_USAGE);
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
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlGetTemperature(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        return lhmFloatSensor("Temperature", "GPU Core");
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
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlGetPowerDraw(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Power", "GPU Package");
        if (lhm >= 0) {
            return lhm;
        }
        return lhmFloatSensor("Power", "GPU Power");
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
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            long val = adlGetCoreClockMhz(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Clock", "GPU Core");
        return lhm >= 0 ? (long) lhm : -1L;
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
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            long val = adlGetMemoryClockMhz(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Clock", "GPU Memory");
        return lhm >= 0 ? (long) lhm : -1L;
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
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlGetFanSpeedPercent(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Control", "GPU Fan");
        if (lhm >= 0) {
            return lhm;
        }
        return lhmFloatSensor("Control", "GPU Fan 1");
    }

    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException(
                    "GpuStats session has been closed. Obtain a new session via GraphicsCard.createStatsSession().");
        }
    }

    private long queryAdapterMemory(GpuAdapterMemoryProperty property) {
        if (luidPrefix.isEmpty()) {
            return -1L;
        }
        Pair<List<String>, Map<GpuAdapterMemoryProperty, List<Long>>> adapterData = queryGpuAdapterMemoryCounters();
        List<String> instances = adapterData.getA();
        List<Long> values = adapterData.getB().get(property);
        if (values != null) {
            String luidLower = luidPrefix.toLowerCase(Locale.ROOT);
            int limit = Math.min(instances.size(), values.size());
            for (int i = 0; i < limit; i++) {
                if (instances.get(i).toLowerCase(Locale.ROOT).contains(luidLower)) {
                    return values.get(i);
                }
            }
        }
        return -1L;
    }

    private @Nullable String findNvmlDevice() {
        if (cachedNvmlDevice != null) {
            return cachedNvmlDevice.isEmpty() ? null : cachedNvmlDevice;
        }
        if (!isNvmlAvailable()) {
            cachedNvmlDevice = "";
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
        cachedNvmlDevice = id != null ? id : "";
        return id;
    }

    private void releaseNvml() {
        if (nvmlRetained) {
            nvmlRetained = false;
            nvmlRelease();
        }
    }

    private int findAdlIndex() {
        if (cachedAdlIndex != Integer.MIN_VALUE) {
            return cachedAdlIndex;
        }
        if (!isAdlAvailable() || pciBusNumber < 0) {
            cachedAdlIndex = -1;
            return -1;
        }
        // Hold one ADL context for the session: without it, every query creates and destroys its own.
        adlRetained = adlRetain();
        int index = -1;
        try {
            if (adlRetained) {
                index = adlFindAdapterIndex(pciBusNumber);
            }
        } finally {
            // Also on an exception, which leaves the lookup to be retried and would open another context
            if (index < 0) {
                releaseAdl();
            }
        }
        cachedAdlIndex = index;
        return index;
    }

    private void releaseAdl() {
        if (adlRetained) {
            adlRetained = false;
            adlRelease();
        }
    }

    private double lhmFloatSensor(String sensorType, String sensorName) {
        if (lhmParent.isEmpty()) {
            return -1d;
        }
        try {
            WmiResult<LhmSensorProperty> sensors = queryLhmSensors(lhmParent, sensorType);
            for (int i = 0; i < sensors.getResultCount(); i++) {
                if (sensorName.equals(WmiUtil.getString(sensors, LhmSensorProperty.NAME, i))) {
                    return WmiUtil.getFloat(sensors, LhmSensorProperty.VALUE, i);
                }
            }
        } catch (Exception e) {
            LOG.debug("LHM {} {} query failed", sensorType, sensorName, e);
        }
        return -1d;
    }
}
