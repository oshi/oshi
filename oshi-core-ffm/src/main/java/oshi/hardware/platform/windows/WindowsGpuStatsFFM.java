/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.windows;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.perfmon.GpuInformation.GpuAdapterMemoryProperty;
import oshi.driver.common.windows.perfmon.GpuInformation.GpuEngineProperty;
import oshi.driver.common.windows.wmi.LhmSensor.LhmSensorProperty;
import oshi.driver.common.windows.wmi.WmiResult;
import oshi.driver.windows.perfmon.GpuInformationFFM;
import oshi.driver.windows.wmi.LhmSensorFFM;
import oshi.ffm.util.gpu.AdlUtilFFM;
import oshi.ffm.util.gpu.NvmlUtilFFM;
import oshi.hardware.common.platform.windows.WindowsGpuStats;
import oshi.util.tuples.Pair;

/**
 * Windows {@link oshi.hardware.GpuStats} session using FFM.
 */
@ThreadSafe
final class WindowsGpuStatsFFM extends WindowsGpuStats {

    // The session's ADL context; only touched from the synchronized base class methods
    private @Nullable MemorySegment adlContext;

    WindowsGpuStatsFFM(String luidPrefix, String lhmParent, int pciBusNumber, String pciBusId, String cardName) {
        super(luidPrefix, lhmParent, pciBusNumber, pciBusId, cardName);
    }

    @Override
    protected Pair<List<String>, Map<GpuEngineProperty, List<Long>>> queryGpuEngineCounters() {
        return GpuInformationFFM.queryGpuEngineCounters();
    }

    @Override
    protected Pair<List<String>, Map<GpuAdapterMemoryProperty, List<Long>>> queryGpuAdapterMemoryCounters() {
        return GpuInformationFFM.queryGpuAdapterMemoryCounters();
    }

    @Override
    protected WmiResult<LhmSensorProperty> queryLhmSensors(String parent, String sensorType) {
        return LhmSensorFFM.querySensors(parent, sensorType);
    }

    @Override
    protected boolean isNvmlAvailable() {
        return NvmlUtilFFM.isAvailable();
    }

    @Override
    protected boolean nvmlRetain() {
        return NvmlUtilFFM.retain();
    }

    @Override
    protected void nvmlRelease() {
        NvmlUtilFFM.release();
    }

    @Override
    protected @Nullable String nvmlFindDevice(String pciBusId) {
        return NvmlUtilFFM.findDevice(pciBusId);
    }

    @Override
    protected @Nullable String nvmlFindDeviceByName(String gpuName) {
        return NvmlUtilFFM.findDeviceByName(gpuName);
    }

    @Override
    protected double nvmlGetGpuUtilization(String device) {
        return NvmlUtilFFM.getGpuUtilization(device);
    }

    @Override
    protected double nvmlGetTemperature(String device) {
        return NvmlUtilFFM.getTemperature(device);
    }

    @Override
    protected double nvmlGetPowerDraw(String device) {
        return NvmlUtilFFM.getPowerDraw(device);
    }

    @Override
    protected long nvmlGetCoreClockMhz(String device) {
        return NvmlUtilFFM.getCoreClockMhz(device);
    }

    @Override
    protected long nvmlGetMemoryClockMhz(String device) {
        return NvmlUtilFFM.getMemoryClockMhz(device);
    }

    @Override
    protected double nvmlGetFanSpeedPercent(String device) {
        return NvmlUtilFFM.getFanSpeedPercent(device);
    }

    @Override
    protected boolean isAdlAvailable() {
        return AdlUtilFFM.isAvailable();
    }

    @Override
    protected boolean adlRetain() {
        adlContext = AdlUtilFFM.createContext();
        return adlContext != null;
    }

    @Override
    protected void adlRelease() {
        MemorySegment ctx = adlContext;
        adlContext = null;
        if (ctx != null) {
            AdlUtilFFM.destroyContext(ctx);
        }
    }

    @Override
    protected int adlFindAdapterIndex(int pciBusNumber) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1 : AdlUtilFFM.findAdapterIndex(ctx, pciBusNumber);
    }

    @Override
    protected double adlGetGpuUtilization(int adapterIndex) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1d : AdlUtilFFM.getGpuUtilization(ctx, adapterIndex);
    }

    @Override
    protected double adlGetTemperature(int adapterIndex) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1d : AdlUtilFFM.getTemperature(ctx, adapterIndex);
    }

    @Override
    protected double adlGetPowerDraw(int adapterIndex) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1d : AdlUtilFFM.getPowerDraw(ctx, adapterIndex);
    }

    @Override
    protected long adlGetCoreClockMhz(int adapterIndex) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1L : AdlUtilFFM.getCoreClockMhz(ctx, adapterIndex);
    }

    @Override
    protected long adlGetMemoryClockMhz(int adapterIndex) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1L : AdlUtilFFM.getMemoryClockMhz(ctx, adapterIndex);
    }

    @Override
    protected double adlGetFanSpeedPercent(int adapterIndex) {
        MemorySegment ctx = adlContext;
        return ctx == null ? -1d : AdlUtilFFM.getFanSpeedPercent(ctx, adapterIndex);
    }
}
