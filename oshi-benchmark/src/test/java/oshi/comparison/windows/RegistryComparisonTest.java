/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.comparison.windows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.foreign.MemorySegment;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import oshi.comparison.RetryingComparison;
import oshi.driver.common.windows.registry.ProcessPerfCounterBlock;
import oshi.driver.common.windows.registry.ProcessPerformanceData;
import oshi.driver.common.windows.registry.ThreadPerfCounterBlock;
import oshi.driver.common.windows.registry.ThreadPerformanceData;
import oshi.driver.windows.perfmon.PerfCounterQueryExecutorFFM;
import oshi.driver.windows.registry.HkeyPerformanceDataUtilFFM;
import oshi.ffm.platform.windows.WinRegFFM;
import oshi.ffm.util.platform.windows.Advapi32UtilFFM;
import oshi.util.GlobalConfig;
import oshi.util.ParseUtil;
import oshi.util.PlatformEnum;

/**
 * Compares Windows registry string arrays between JNA and FFM, and performance data between FFM PerfCounters (PDH) and
 * FFM Registry (HKEY_PERFORMANCE_DATA). The latter read the same kernel data at different times, so dynamic fields can
 * differ between calls.
 */
@DisabledIf("isNotWindows")
class RegistryComparisonTest {

    // Absolute tolerance for the zero-value branch in assertWithinRatio: a process may transiently show 0 bytes
    // for a memory gauge while the other read captures a small allocation.
    private static final long ZERO_TOLERANCE_BYTES = 1024L * 1024L;

    /**
     * Performance-data comparisons read both backends, and each can be turned off independently: the registry through
     * {@code oshi.os.windows.hkeyperfdata}, the counters through PerfProc detection. A disabled backend yields null or
     * an empty map, which says nothing about whether the two agree, so skip instead of failing.
     */
    private static void assumeBothBackendsEnabled() {
        assumeTrue(GlobalConfig.get(GlobalConfig.OSHI_OS_WINDOWS_HKEYPERFDATA, true),
                "HKEY_PERFORMANCE_DATA disabled by oshi.os.windows.hkeyperfdata");
        assumeFalse(PerfCounterQueryExecutorFFM.INSTANCE.isPerfProcDisabled(), "PerfProc counters disabled");
    }

    @Test
    void testEnglishCounterNames() {
        String[] jna = Advapi32Util.registryGetStringArray(WinReg.HKEY_PERFORMANCE_TEXT, "Counter");
        String[] ffm = Advapi32UtilFFM.registryGetStringArray(MemorySegment.ofAddress(WinRegFFM.HKEY_PERFORMANCE_TEXT),
                "Counter");
        assertThat(jna).as("English counter text from JNA").isNotEmpty();
        assertThat(ffm).as("English counter text from both native backends").containsExactly(jna);
        for (String name : new String[] { "Process", "Thread" }) {
            int expectedIndex = 0;
            for (int i = 1; i < jna.length; i += 2) {
                if (name.equals(jna[i])) {
                    int index = ParseUtil.parseIntOrDefault(jna[i - 1], 0);
                    if (index > 0) {
                        expectedIndex = index;
                        break;
                    }
                }
            }
            assertThat(expectedIndex).as("%s counter index in HKEY_PERFORMANCE_TEXT", name).isPositive();
            assertThat(HkeyPerformanceDataUtilFFM.getCounterIndex(name)).as(name).isEqualTo(expectedIndex);
        }
    }

    @Test
    void testBootExecuteStringArray() {
        String path = "SYSTEM\\CurrentControlSet\\Control\\Session Manager";
        String value = "BootExecute";
        assumeTrue(Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, path, value),
                "System REG_MULTI_SZ value unavailable");
        String[] expected = Advapi32Util.registryGetStringArray(WinReg.HKEY_LOCAL_MACHINE, path, value);
        assertThat(Advapi32UtilFFM.registryGetStringArray(MemorySegment.ofAddress(WinRegFFM.HKEY_LOCAL_MACHINE), path,
                value)).containsExactly(expected);
    }

    // Memory gauges are read twice, and a process starting up between the reads can grow many times over
    @RetryingComparison
    void testProcessData() {
        assumeBothBackendsEnabled();
        // Registry first, then PerfCounters
        Map<Integer, ProcessPerfCounterBlock> reg = ProcessPerformanceData
                .buildProcessMapFromRegistry(PerfCounterQueryExecutorFFM.INSTANCE, null);
        Map<Integer, ProcessPerfCounterBlock> pdh = ProcessPerformanceData
                .buildProcessMapFromPerfCounters(PerfCounterQueryExecutorFFM.INSTANCE, null);
        assertThat(reg).as("Registry process map").isNotNull().isNotEmpty();
        assertThat(pdh).as("PerfCounter process map").isNotNull().isNotEmpty();

        // PID sets should have high overlap — processes rarely start/stop in a few ms
        Set<Integer> commonPids = new HashSet<>(reg.keySet());
        commonPids.retainAll(pdh.keySet());
        int minSize = Math.min(reg.size(), pdh.size());
        assertThat(commonPids).as("common PID overlap (reg=%d, pdh=%d)", reg.size(), pdh.size())
                .hasSizeGreaterThanOrEqualTo((minSize * 90 + 99) / 100);

        for (int pid : commonPids) {
            ProcessPerfCounterBlock r = reg.get(pid);
            ProcessPerfCounterBlock p = pdh.get(pid);

            // Static fields — must be exact
            assertThat(p.getName()).as("process[%d].name", pid).isEqualTo(r.getName());
            assertThat(p.getParentProcessID()).as("process[%d].ppid", pid).isEqualTo(r.getParentProcessID());
            assertThat(p.getPriority()).as("process[%d].priority", pid).isEqualTo(r.getPriority());
            assertThat(p.getStartTime()).as("process[%d].startTime", pid).isEqualTo(r.getStartTime());

            // Cumulative counters — PDH called second, should be >=
            assertThat(p.getBytesRead()).as("process[%d].bytesRead", pid).isGreaterThanOrEqualTo(r.getBytesRead());
            assertThat(p.getBytesWritten()).as("process[%d].bytesWritten", pid)
                    .isGreaterThanOrEqualTo(r.getBytesWritten());
            assertThat(p.getPageFaults()).as("process[%d].pageFaults", pid).isGreaterThanOrEqualTo(r.getPageFaults());

            // Memory gauges — should be close, allow large fluctuation on CI
            assertWithinRatio(p.getWorkingSetSize(), r.getWorkingSetSize(), 0.90,
                    "process[" + pid + "].workingSetSize");
            assertWithinRatio(p.getPrivateWorkingSetSize(), r.getPrivateWorkingSetSize(), 0.90,
                    "process[" + pid + "].privateWorkingSetSize");

            // Uptime differs by the delta between the two reads; the floor absorbs the collection-time gap
            // between the perf-counter and registry passes, which can exceed 1s on a loaded CI runner. Raised
            // from 1200 after a Windows run measured 1267.
            assertThat(Math.abs(p.getUpTime() - r.getUpTime())).as("process[%d].upTime delta", pid)
                    .isLessThanOrEqualTo(Math.max(r.getUpTime() / 10, 1500L));
        }
    }

    @Test
    void testThreadData() {
        assumeBothBackendsEnabled();
        // Registry first, then PerfCounters
        Map<Integer, ThreadPerfCounterBlock> reg = ThreadPerformanceData
                .buildThreadMapFromRegistry(PerfCounterQueryExecutorFFM.INSTANCE, null);
        Map<Integer, ThreadPerfCounterBlock> pdh = ThreadPerformanceData
                .buildThreadMapFromPerfCounters(PerfCounterQueryExecutorFFM.INSTANCE, null);
        assertThat(reg).as("Registry thread map").isNotNull().isNotEmpty();
        assertThat(pdh).as("PerfCounter thread map").isNotNull().isNotEmpty();

        // TID sets should have high overlap
        Set<Integer> commonTids = new HashSet<>(reg.keySet());
        commonTids.retainAll(pdh.keySet());
        int minSize = Math.min(reg.size(), pdh.size());
        assertThat(commonTids).as("common TID overlap (reg=%d, pdh=%d)", reg.size(), pdh.size())
                .hasSizeGreaterThanOrEqualTo((minSize * 90 + 99) / 100);

        for (int tid : commonTids) {
            ThreadPerfCounterBlock r = reg.get(tid);
            ThreadPerfCounterBlock p = pdh.get(tid);

            // Static fields — must be exact
            assertThat(p.getOwningProcessID()).as("thread[%d].pid", tid).isEqualTo(r.getOwningProcessID());

            // Priority and thread state are dynamic — scheduler can change them between reads
            assertThat(p.getPriority()).as("thread[%d].priority", tid).isGreaterThanOrEqualTo(0);

            // Cumulative counters — PDH called second, should be >=
            assertThat(p.getUserTime()).as("thread[%d].userTime", tid).isGreaterThanOrEqualTo(r.getUserTime());
            assertThat(p.getKernelTime()).as("thread[%d].kernelTime", tid).isGreaterThanOrEqualTo(r.getKernelTime());
            assertThat(p.getContextSwitches()).as("thread[%d].contextSwitches", tid)
                    .isGreaterThanOrEqualTo(r.getContextSwitches());

            // Start time — allow tolerance for Windows clock tick resolution (1/64s ≈ 15.625ms)
            // and integer division rounding in the now - upTime computation
            assertThat(Math.abs(p.getStartTime() - r.getStartTime())).as("thread[%d].startTime", tid)
                    .isLessThanOrEqualTo(20L);
        }
    }

    // ---- Helpers ----

    private static void assertWithinRatio(double actual, double expected, double ratio, String description) {
        if (expected == 0 && actual == 0) {
            return;
        }
        if (expected == 0 || actual == 0) {
            double nonZero = Math.max(Math.abs(expected), Math.abs(actual));
            assertThat(nonZero).as("%s: one value is 0, other is %.0f", description, nonZero)
                    .isLessThanOrEqualTo(ZERO_TOLERANCE_BYTES);
            return;
        }
        double min = Math.min(Math.abs(actual), Math.abs(expected));
        double max = Math.max(Math.abs(actual), Math.abs(expected));
        assertThat(min / max).as("%s: expected=%f, actual=%f", description, expected, actual)
                .isGreaterThanOrEqualTo(1.0 - ratio);
    }

    static boolean isNotWindows() {
        return PlatformEnum.getCurrentPlatform() != PlatformEnum.WINDOWS;
    }
}
