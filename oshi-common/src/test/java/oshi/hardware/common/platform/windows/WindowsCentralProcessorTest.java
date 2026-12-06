/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import org.junit.jupiter.api.Test;

import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorPerformanceProperty;
import oshi.util.tuples.Pair;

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
}
