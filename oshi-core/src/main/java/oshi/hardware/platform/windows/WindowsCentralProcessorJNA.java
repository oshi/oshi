/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.windows;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.PowrProf.POWER_INFORMATION_LEVEL;
import com.sun.jna.platform.win32.VersionHelpers;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinReg;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.perfmon.PerfCounterQueryExecutor;
import oshi.driver.common.windows.perfmon.ProcessorInformation.InterruptsProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorFrequencyProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorPerformanceProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorTickCountProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorUtilityTickCountProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.SystemTickCountProperty;
import oshi.driver.common.windows.perfmon.SystemInformation.ContextSwitchProperty;
import oshi.driver.common.windows.wmi.Win32Processor.ProcessorIdProperty;
import oshi.driver.common.windows.wmi.WmiResult;
import oshi.driver.common.windows.wmi.WmiUtil;
import oshi.driver.windows.LogicalProcessorInformation;
import oshi.driver.windows.perfmon.LoadAverageJNA;
import oshi.driver.windows.perfmon.PerfCounterQueryExecutorJNA;
import oshi.driver.windows.perfmon.ProcessorInformationJNA;
import oshi.driver.windows.perfmon.SystemInformationJNA;
import oshi.driver.windows.wmi.Win32ProcessorJNA;
import oshi.hardware.common.platform.windows.WindowsCentralProcessor;
import oshi.jna.Struct.CloseableSystemInfo;
import oshi.jna.platform.windows.PowrProf;
import oshi.jna.platform.windows.PowrProf.ProcessorPowerInformation;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Quartet;
import oshi.util.tuples.Triplet;

/**
 * A CPU, representing all of a system's processors. It may contain multiple individual Physical and Logical processors.
 */
// Not final so tests can subclass it to force the useLegacySystemCounters() gate and exercise the legacy GetSystemTimes
// path against the real system.
@ThreadSafe
class WindowsCentralProcessorJNA extends WindowsCentralProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(WindowsCentralProcessorJNA.class);

    static {
        if (USE_LOAD_AVERAGE) {
            LoadAverageJNA.getInstance().startDaemon();
        }
    }

    /**
     * Initializes Class variables
     */
    @Override
    protected ProcessorIdentifier queryProcessorId() {
        String cpuVendor = "";
        String cpuName = "";
        String cpuIdentifier = "";
        String cpuFamily = "";
        String cpuModel = "";
        String cpuStepping = "";
        long cpuVendorFreq = 0L;
        long midr = 0L;
        String processorID;
        boolean cpu64bit = false;

        final String cpuRegistryRoot = "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\";
        String[] processorIds = registryGetKeys(cpuRegistryRoot);
        if (processorIds.length > 0) {
            String cpuRegistryPath = cpuRegistryRoot + processorIds[0];
            cpuVendor = registryGetString(cpuRegistryPath, "VendorIdentifier");
            cpuName = registryGetString(cpuRegistryPath, "ProcessorNameString");
            cpuIdentifier = registryGetString(cpuRegistryPath, "Identifier");
            cpuVendorFreq = registryGetDword(cpuRegistryPath, "~MHz") * 1_000_000L;
            midr = registryGetQword(cpuRegistryPath, ARM64_MIDR_VALUE);
        }
        if (!cpuIdentifier.isEmpty()) {
            cpuFamily = parseIdentifier(cpuIdentifier, "Family");
            cpuModel = parseIdentifier(cpuIdentifier, "Model");
            cpuStepping = parseStepping(cpuIdentifier, midr);
        }
        try (CloseableSystemInfo sysinfo = new CloseableSystemInfo()) {
            Kernel32.INSTANCE.GetNativeSystemInfo(sysinfo);
            int processorArchitecture = sysinfo.processorArchitecture.pi.wProcessorArchitecture.intValue();
            if (processorArchitecture == 9 // PROCESSOR_ARCHITECTURE_AMD64
                    || processorArchitecture == 12 // PROCESSOR_ARCHITECTURE_ARM64
                    || processorArchitecture == 6) { // PROCESSOR_ARCHITECTURE_IA64
                cpu64bit = true;
            }
        }
        WmiResult<ProcessorIdProperty> processorId = Win32ProcessorJNA.queryProcessorId();
        String wmiProcessorId = processorId.getResultCount() > 0
                ? WmiUtil.getString(processorId, ProcessorIdProperty.PROCESSORID, 0)
                : "";
        String stepping = cpuStepping;
        String model = cpuModel;
        String family = cpuFamily;
        boolean is64 = cpu64bit;
        processorID = chooseProcessorId(wmiProcessorId, midr,
                () -> createProcessorID(stepping, model, family, is64 ? new String[] { "ia64" } : new String[0]));
        return new ProcessorIdentifier(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping, processorID, cpu64bit,
                cpuVendorFreq, armMicroarchitecture(midr));
    }

    @Override
    protected Quartet<List<LogicalProcessor>, @Nullable List<PhysicalProcessor>, @Nullable List<ProcessorCache>, List<String>> initProcessorCounts() {
        Triplet<List<LogicalProcessor>, @Nullable List<PhysicalProcessor>, @Nullable List<ProcessorCache>> lpi;
        if (VersionHelpers.IsWindows7OrGreater()) {
            lpi = LogicalProcessorInformation.getLogicalProcessorInformationEx();
            buildNumaNodeProcMap(lpi.getA());
        } else {
            lpi = LogicalProcessorInformation.getLogicalProcessorInformation();
        }
        List<String> featureFlags = queryFeatureFlags(Kernel32.INSTANCE::IsProcessorFeaturePresent);
        return new Quartet<>(lpi.getA(), lpi.getB(), lpi.getC(), featureFlags);
    }

    @Override
    public long[] querySystemCpuLoadTicks() {
        long[] ticks = new long[TickType.values().length];
        if (useLegacySystemCounters()) {
            WinBase.FILETIME lpIdleTime = new WinBase.FILETIME();
            WinBase.FILETIME lpKernelTime = new WinBase.FILETIME();
            WinBase.FILETIME lpUserTime = new WinBase.FILETIME();
            if (!Kernel32.INSTANCE.GetSystemTimes(lpIdleTime, lpKernelTime, lpUserTime)) {
                LOG.error("Failed to update system idle/kernel/user times. Error code: {}", Native.getLastError());
                return ticks;
            }
            // IOwait:
            // Windows does not measure IOWait.

            // IRQ and ticks:
            // Percent time raw value is cumulative 100NS-ticks
            // Divide by 10_000 to get milliseconds
            Map<SystemTickCountProperty, Long> valueMap = ProcessorInformationJNA.querySystemCounters();
            ticks[TickType.IRQ.getIndex()] = valueMap.getOrDefault(SystemTickCountProperty.PERCENTINTERRUPTTIME, 0L)
                    / 10_000L;
            ticks[TickType.SOFTIRQ.getIndex()] = valueMap.getOrDefault(SystemTickCountProperty.PERCENTDPCTIME, 0L)
                    / 10_000L;

            ticks[TickType.IDLE.getIndex()] = lpIdleTime.toDWordLong().longValue() / 10_000L;
            ticks[TickType.SYSTEM.getIndex()] = lpKernelTime.toDWordLong().longValue() / 10_000L
                    - ticks[TickType.IDLE.getIndex()];
            ticks[TickType.USER.getIndex()] = lpUserTime.toDWordLong().longValue() / 10_000L;
            // Additional decrement to avoid double counting in the total array
            ticks[TickType.SYSTEM.getIndex()] -= ticks[TickType.IRQ.getIndex()] + ticks[TickType.SOFTIRQ.getIndex()];
            return ticks;
        }
        // To get load in processor group scenario, we need perfmon counters, but the
        // _Total instance is an average rather than total (scaled) number of ticks
        // which matches GetSystemTimes() results. We can just query the per-processor
        // ticks and add them up. Calling the get() method gains the benefit of
        // synchronizing this output with the memoized result of per-processor ticks as
        // well.
        // Sum processor ticks
        long[][] procTicks = getProcessorCpuLoadTicks();
        for (int i = 0; i < ticks.length; i++) {
            for (long[] procTick : procTicks) {
                ticks[i] += procTick[i];
            }
        }
        return ticks;
    }

    @Override
    protected Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> queryProcessorPerformanceCounters() {
        return ProcessorInformationJNA.queryProcessorPerformanceCounters();
    }

    @Override
    protected Pair<List<String>, Map<ProcessorFrequencyProperty, List<Long>>> queryFrequencyCounters() {
        return ProcessorInformationJNA.queryFrequencyCounters();
    }

    @Override
    protected long[] queryProcessorPowerInformation(int fieldIndex) {
        ProcessorPowerInformation ppi = new ProcessorPowerInformation();
        ProcessorPowerInformation[] ppiArray = (ProcessorPowerInformation[]) ppi.toArray(getLogicalProcessorCount());
        long[] freqs = new long[getLogicalProcessorCount()];
        if (0 != PowrProf.INSTANCE.CallNtPowerInformation(POWER_INFORMATION_LEVEL.ProcessorInformation, null, 0,
                ppiArray[0].getPointer(), ppi.size() * ppiArray.length)) {
            LOG.error("Unable to get Processor Information");
            Arrays.fill(freqs, -1L);
            return freqs;
        }
        for (int i = 0; i < freqs.length; i++) {
            // The call wrote through a raw pointer, which JNA does not copy back into the structures by itself
            ppiArray[i].read();
            if (fieldIndex == 1) { // Max
                freqs[i] = ppiArray[i].maxMhz * 1_000_000L;
            } else if (fieldIndex == 2) { // Current
                freqs[i] = ppiArray[i].currentMhz * 1_000_000L;
            } else {
                freqs[i] = -1L;
            }
        }
        return freqs;
    }

    @Override
    public double[] getSystemLoadAverage(int nelem) {
        if (nelem < 1 || nelem > 3) {
            throw new IllegalArgumentException("Must include from one to three elements.");
        }
        return LoadAverageJNA.getInstance().queryLoadAverage(nelem);
    }

    @Override
    protected Pair<List<String>, Map<ProcessorUtilityTickCountProperty, List<Long>>> queryProcessorCapacityCounters() {
        return ProcessorInformationJNA.queryProcessorCapacityCounters();
    }

    @Override
    protected Pair<List<String>, Map<ProcessorTickCountProperty, List<Long>>> queryProcessorCounters() {
        return ProcessorInformationJNA.queryProcessorCounters();
    }

    @Override
    protected PerfCounterQueryExecutor perfCounterQueryExecutor() {
        return PerfCounterQueryExecutorJNA.INSTANCE;
    }

    @Override
    public long queryContextSwitches() {
        return SystemInformationJNA.queryContextSwitchCounters()
                .getOrDefault(ContextSwitchProperty.CONTEXTSWITCHESPERSEC, 0L);
    }

    @Override
    public long queryInterrupts() {
        return ProcessorInformationJNA.queryInterruptCounters().getOrDefault(InterruptsProperty.INTERRUPTSPERSEC, 0L);
    }

    /**
     * Enumerates a registry key's subkeys, yielding none rather than throwing if it cannot be read. Mirrors the FFM
     * backend, which reports a default for each value it fails to read instead of abandoning the rest.
     *
     * @param path The key to enumerate
     * @return The subkey names, or an empty array
     */
    private static String[] registryGetKeys(String path) {
        try {
            return Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, path);
        } catch (Win32Exception e) {
            LOG.debug("Failed to enumerate registry key {}", path, e);
            return new String[0];
        }
    }

    /**
     * Reads a registry string, yielding an empty string rather than throwing if it is absent.
     *
     * @param path      The key holding the value
     * @param valueName The value to read
     * @return The value, or an empty string
     */
    private static String registryGetString(String path, String valueName) {
        try {
            return Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, path, valueName);
        } catch (Win32Exception e) {
            LOG.debug("Failed to read registry string {} in {}", valueName, path, e);
            return "";
        }
    }

    /**
     * Reads a registry QWORD, yielding zero rather than throwing if it is absent.
     *
     * @param path      the key under {@code HKEY_LOCAL_MACHINE}
     * @param valueName the value to read
     * @return the value, or 0 if it cannot be read
     */
    private static long registryGetQword(String path, String valueName) {
        try {
            return Advapi32Util.registryGetLongValue(WinReg.HKEY_LOCAL_MACHINE, path, valueName);
        } catch (Win32Exception e) {
            LOG.debug("Failed to read registry QWORD {} in {}", valueName, path, e);
            return 0L;
        }
    }

    /**
     * Reads a registry DWORD, yielding zero rather than throwing if it is absent.
     *
     * @param path      The key holding the value
     * @param valueName The value to read
     * @return The value, or zero
     */
    private static long registryGetDword(String path, String valueName) {
        try {
            return Advapi32Util.registryGetIntValue(WinReg.HKEY_LOCAL_MACHINE, path, valueName);
        } catch (Win32Exception e) {
            LOG.debug("Failed to read registry DWORD {} in {}", valueName, path, e);
            return 0L;
        }
    }
}
