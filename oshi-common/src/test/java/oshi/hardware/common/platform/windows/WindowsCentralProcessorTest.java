/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.driver.common.windows.perfmon.PerfCounterQueryExecutor;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorFrequencyProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorPerformanceProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorTickCountProperty;
import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorUtilityTickCountProperty;
import oshi.hardware.CentralProcessor.TickType;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Quartet;

class WindowsCentralProcessorTest {

    @Test
    void testParseIdentifier() {
        String id = "Intel64 Family 6 Model 142 Stepping 12";
        assertThat(WindowsCentralProcessor.parseIdentifier(id, "Family"), is("6"));
        assertThat(WindowsCentralProcessor.parseIdentifier(id, "Model"), is("142"));
        assertThat(WindowsCentralProcessor.parseIdentifier(id, "Stepping"), is("12"));
    }

    @Test
    void testParseIdentifierNotFound() {
        assertThat(WindowsCentralProcessor.parseIdentifier("Intel64 Family 6", "Model"), is(""));
    }

    @Test
    void testParseIdentifierKeyAtEnd() {
        // Key is the last token — no value follows
        assertThat(WindowsCentralProcessor.parseIdentifier("Family 6 Model", "Model"), is(""));
    }

    @Test
    void testNoFeaturesPresent() {
        assertTrue(WindowsCentralProcessor.queryFeatureFlags(f -> false).isEmpty());
    }

    @Test
    void testAllFeaturesPresent() {
        List<String> all = WindowsCentralProcessor.queryFeatureFlags(f -> true);
        assertEquals(90, all.size());
        assertEquals(new HashSet<>(all).size(), all.size(), "feature names should be unique");
        for (String name : all) {
            assertTrue(name.startsWith("PF_"), name);
        }
    }

    @Test
    void testOnlyRequestedFeaturesReported() {
        // 3 = PF_MMX_INSTRUCTIONS_AVAILABLE, 39 = PF_AVX_INSTRUCTIONS_AVAILABLE
        Set<Integer> present = new HashSet<>(List.of(3, 39));
        IntPredicate predicate = present::contains;
        assertEquals(List.of("PF_MMX_INSTRUCTIONS_AVAILABLE", "PF_AVX_INSTRUCTIONS_AVAILABLE"),
                WindowsCentralProcessor.queryFeatureFlags(predicate));
    }

    @Test
    void testFeatureValuesAreContiguous() {
        // The enum mirrors winnt.h, whose PF_ defines run 0 through 89 with no gaps
        Set<Integer> queried = new HashSet<>();
        WindowsCentralProcessor.queryFeatureFlags(f -> {
            queried.add(f);
            return false;
        });
        Set<Integer> expected = new HashSet<>();
        for (int i = 0; i <= 89; i++) {
            expected.add(i);
        }
        assertEquals(expected, queried);
    }

    @Test
    void testParseSteppingArm64() {
        // Captured on a GitHub windows-11-arm runner (Azure Cobalt 100, Neoverse N2): Identifier and CP 4000
        String arm = "ARMv8 (64-bit) Family 8 Model D49 Revision   0";
        long midr = 0x410fd490L;
        assertThat(WindowsCentralProcessor.parseIdentifier(arm, "Model"), is("D49"));
        assertThat(WindowsCentralProcessor.parseStepping(arm, midr), is("r0p0"));
        assertThat(WindowsCentralProcessor.parseStepping(arm, 0x412fd491L), is("r2p1"));
        // Without the MIDR, the identifier's revision
        assertThat(WindowsCentralProcessor.parseStepping(arm, 0L), is("0"));
        // x86 names its stepping, whatever the MIDR
        assertThat(WindowsCentralProcessor.parseStepping("Intel64 Family 6 Model 142 Stepping 12", 0L), is("12"));
    }

    @Test
    void testChooseProcessorId() {
        // WMI's ProcessorId on the same runner is all zeros; the MIDR is formatted as Linux formats it on ARM
        assertThat(WindowsCentralProcessor.chooseProcessorId("0000000000000000", 0x410fd490L, () -> "fallback"),
                is("410FD49000000000"));
        assertThat(WindowsCentralProcessor.chooseProcessorId("", 0x410fd490L, () -> "fallback"),
                is("410FD49000000000"));
        // x86: the CPUID signature from WMI, or the encoded fallback when WMI has none
        assertThat(WindowsCentralProcessor.chooseProcessorId("BFEBFBFF000806EC", 0L, () -> "fallback"),
                is("BFEBFBFF000806EC"));
        assertThat(WindowsCentralProcessor.chooseProcessorId("", 0L, () -> "fallback"), is("fallback"));
        assertThat(WindowsCentralProcessor.chooseProcessorId("0000000000000000", 0L, () -> "fallback"),
                is("0000000000000000"));
    }

    @Test
    void testArmMicroarchitectureFromMidr() {
        // Azure Cobalt 100: implementer 0x41 (ARM), part 0xd49
        assertThat(WindowsCentralProcessor.armMicroarchitecture(0x410FD490L), is("Neoverse-N2"));
        // Not read (x86), and an implementer whose parts the table does not key (Qualcomm)
        assertThat(WindowsCentralProcessor.armMicroarchitecture(0L), is(nullValue()));
        assertThat(WindowsCentralProcessor.armMicroarchitecture(0x511F0010L), is(nullValue()));
    }

    @Test
    void testPerformancePercents() {
        // Raw "% Processor Performance" values and bases one second apart on a GitHub windows-2022 runner, where
        // typeperf and the WMI formatted table reported 157 to 164
        List<String> names = List.of("0,3", "0,2");
        Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> earlier = performance(names,
                List.of(1_995_953_108L, 3_012_760_415L), List.of(11_317_035L, 17_422_153L));
        Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> later = performance(names,
                List.of(1_997_340_374L, 3_014_655_585L), List.of(11_325_494L, 17_433_709L));

        assertThat(WindowsCentralProcessor.performancePercents(earlier, later), contains(164L, 164L));
        // Nothing elapsed, a counter that went backwards, or a different instance list: no reading
        assertThat(WindowsCentralProcessor.performancePercents(later, later), is(nullValue()));
        assertThat(WindowsCentralProcessor.performancePercents(later, earlier), is(nullValue()));
        assertThat(WindowsCentralProcessor.performancePercents(earlier, performance(List.of("0,2", "0,3"),
                List.of(1_997_340_374L, 3_014_655_585L), List.of(11_325_494L, 17_433_709L))), is(nullValue()));
        assertThat(WindowsCentralProcessor.performancePercents(earlier, new Pair<>(names, Map.of())), is(nullValue()));
        // An invalid reading reads 0 for both values; measuring from it would average over the counter's whole life
        Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> invalid = performance(names,
                List.of(0L, 3_013_700_000L), List.of(0L, 17_428_000L));
        assertThat(WindowsCentralProcessor.performancePercents(invalid, later), is(nullValue()));
        assertThat(WindowsCentralProcessor.performancePercents(earlier, invalid), is(nullValue()));
    }

    private static Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> performance(List<String> names,
            List<Long> perf, List<Long> base) {
        return new Pair<>(names, Map.of(ProcessorPerformanceProperty.PERCENTPROCESSORPERFORMANCE, perf,
                ProcessorPerformanceProperty.PERCENTPROCESSORPERFORMANCE_BASE, base));
    }

    @Test
    void testInterruptsAreSubtractedBeforeConvertingTicksToMillis() {
        long[][] ticks = rawTicks(List.of("1"), List.of(105_000L), List.of(34_999L), List.of(16_000L), List.of(27_000L),
                List.of(58_888L));

        assertArrayEquals(new long[TickType.values().length], ticks[0]);
        // 105,000 - 16,000 - 27,000 = 62,000 ticks (6 ms). Truncating each counter first would give 7 ms.
        assertEquals(6L, ticks[1][TickType.SYSTEM.getIndex()]);
        assertEquals(3L, ticks[1][TickType.USER.getIndex()]);
        assertEquals(1L, ticks[1][TickType.IRQ.getIndex()]);
        assertEquals(2L, ticks[1][TickType.SOFTIRQ.getIndex()]);
        assertEquals(5L, ticks[1][TickType.IDLE.getIndex()]);
    }

    @Test
    void testNumaInstancesMapToLogicalProcessorsAndIgnoreTotals() {
        List<String> instances = List.of("1,0", "0,1", "0,0", "_Total", "0,_Total", "2,0", "3");
        List<Long> user = List.of(30_000L, 20_000L, 10_000L, 40_000L, 50_000L, 60_000L, 70_000L);
        List<Long> zero = Collections.nCopies(instances.size(), 0L);
        long[][] ticks = rawTicks(instances, zero, user, zero, zero, zero);

        assertEquals(3, ticks.length);
        assertEquals(1L, ticks[0][TickType.USER.getIndex()]);
        assertEquals(2L, ticks[1][TickType.USER.getIndex()]);
        assertEquals(3L, ticks[2][TickType.USER.getIndex()]);
    }

    @Test
    void testIncompleteCounterListDiscardsTheWholeSample() {
        List<Long> both = List.of(10_000L, 20_000L);
        long[][] ticks = rawTicks(List.of("0", "1"), both, both, both, both, List.of(10_000L));

        assertArrayEquals(new long[3][TickType.values().length], ticks);
    }

    @Test
    void testMultiplierIsOnlyKeptAfterFiveSeconds() {
        StubProcessor p = new StubProcessor();
        // 3 s of 100 ns ticks over 100,000 base ticks: the ratio is returned but not kept
        assertEquals(300L, p.lazilyCalculateMultiplier(100_000L, 30_000_000L));
        assertEquals(250L, p.lazilyCalculateMultiplier(200_000L, 50_000_000L));
        // At 5 s the ratio is kept, and later samples no longer change it
        assertEquals(250L, p.lazilyCalculateMultiplier(1L, 90_000_000L));
        assertEquals(250L, p.lazilyCalculateMultiplier(1_000_000L, 1L));
    }

    @Test
    void testMultiplierRoundsToNearest() {
        StubProcessor p = new StubProcessor();
        assertEquals(167L, p.lazilyCalculateMultiplier(300_000L, 50_000_000L));
    }

    @Test
    void testWrappedBaseCounterIsUnwrapped() {
        // The 32-bit base counter wrapped between samples, leaving a negative difference
        StubProcessor p = new StubProcessor();
        assertEquals(300L, p.lazilyCalculateMultiplier(200_000L - (1L << 32), 60_000_000L));
        assertEquals(300L, p.lazilyCalculateMultiplier(1L, 1L));
        // A zero difference is a full wrap
        StubProcessor q = new StubProcessor();
        assertEquals(1L, q.lazilyCalculateMultiplier(0L, 4_000_000_000L));
    }

    @Test
    void testTooLongSinceTheFirstSampleReinitializesTheCounters() {
        StubProcessor p = new StubProcessor();
        // The 100 ns counter difference no longer fits 32 bits (about 7 minutes): start over, compute nothing
        assertEquals(0L, p.lazilyCalculateMultiplier(100_000L, 1L << 32));
        assertEquals(StubProcessor.UTILITY_COUNTERS, p.getInitialUtilityCounters());
        // Nothing was kept, so the next sample calibrates
        assertEquals(500L, p.lazilyCalculateMultiplier(100_000L, 50_000_000L));
        assertEquals(500L, p.lazilyCalculateMultiplier(1L, 1L << 32));
    }

    private static long[][] rawTicks(List<String> instances, List<Long> system, List<Long> user, List<Long> irq,
            List<Long> softIrq, List<Long> idle) {
        return new StubProcessor().processTickData(instances, system, user, irq, softIrq, idle, null, null, null, null,
                null, null, null, null, null, null);
    }

    private static final class StubProcessor extends WindowsCentralProcessor {
        static final Map<ProcessorUtilityTickCountProperty, List<Long>> UTILITY_COUNTERS = Map
                .of(ProcessorUtilityTickCountProperty.PERCENTPRIVILEGEDTIME, List.of(42L));

        @Override
        protected Map<ProcessorUtilityTickCountProperty, List<Long>> queryProcessorUtilityCounters() {
            return UTILITY_COUNTERS;
        }

        @Override
        protected Quartet<List<LogicalProcessor>, @Nullable List<PhysicalProcessor>, @Nullable List<ProcessorCache>, List<String>> initProcessorCounts() {
            List<LogicalProcessor> processors = List.of(new LogicalProcessor(0, 0, 0, 0),
                    new LogicalProcessor(1, 1, 0, 0), new LogicalProcessor(2, 2, 0, 1));
            buildNumaNodeProcMap(processors);
            return new Quartet<>(processors, null, null, List.of());
        }

        @Override
        protected Pair<List<String>, Map<ProcessorUtilityTickCountProperty, List<Long>>> queryProcessorCapacityCounters() {
            // The constructor samples these when CPU utility is enabled.
            return new Pair<>(List.of(), Map.of());
        }

        @Override
        protected ProcessorIdentifier queryProcessorId() {
            throw new AssertionError();
        }

        @Override
        protected Pair<List<String>, Map<ProcessorTickCountProperty, List<Long>>> queryProcessorCounters() {
            throw new AssertionError();
        }

        @Override
        protected Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> queryProcessorPerformanceCounters() {
            throw new AssertionError();
        }

        @Override
        protected Pair<List<String>, Map<ProcessorFrequencyProperty, List<Long>>> queryFrequencyCounters() {
            throw new AssertionError();
        }

        @Override
        protected PerfCounterQueryExecutor perfCounterQueryExecutor() {
            throw new AssertionError();
        }

        @Override
        protected long[] queryProcessorPowerInformation(int fieldIndex) {
            throw new AssertionError();
        }

        @Override
        protected long[] querySystemCpuLoadTicks() {
            throw new AssertionError();
        }

        @Override
        public double[] getSystemLoadAverage(int nelem) {
            throw new AssertionError();
        }

        @Override
        protected long queryContextSwitches() {
            throw new AssertionError();
        }

        @Override
        protected long queryInterrupts() {
            throw new AssertionError();
        }
    }
}
