/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows.perfmon;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.util.tuples.Pair;

class PdhWildcardCountersTest {

    private enum TickProperty implements PdhCounterWildcardProperty {
        NAME(PerfmonConstants.NOT_TOTAL_INSTANCES), USER("% User Time"), UTILITY("% Processor Utility"),
        UTILITY_BASE("% Processor Utility_Base");

        private final String counter;

        TickProperty(String counter) {
            this.counter = counter;
        }

        @Override
        public String getCounter() {
            return counter;
        }
    }

    private enum FilterOnly implements PdhCounterWildcardProperty {
        NAME;

        @Override
        public String getCounter() {
            return "*";
        }
    }

    // Instance order as PdhGetRawCounterArray listed it on a 4-processor GitHub windows-2022 runner
    private static final List<String> NAMES = List.of("_Total", "0,_Total", "0,3", "0,2", "0,1", "0,0");

    private static List<PdhRawCounterItem> items(List<String> names, long first, long second) {
        return names.stream().map(n -> new PdhRawCounterItem(n, true, first, second)).toList();
    }

    @Test
    void testWildcardPath() {
        assertThat(PdhWildcardCounters.wildcardPath("Processor Information", "% User Time"),
                is("\\Processor Information(*)\\% User Time"));
        assertThat(PdhWildcardCounters.wildcardPath("Processor Information", "% Processor Utility_Base"),
                is("\\Processor Information(*)\\% Processor Utility"));
    }

    @Test
    void testInstanceFilter() {
        assertThat(PdhWildcardCounters.instanceFilter(TickProperty.values(), null), is("^*_total"));
        assertThat(PdhWildcardCounters.instanceFilter(TickProperty.values(), ""), is("^*_total"));
        assertThat(PdhWildcardCounters.instanceFilter(TickProperty.values(), "Svchost/*"), is("svchost/*"));
        assertThrows(IllegalArgumentException.class,
                () -> PdhWildcardCounters.instanceFilter(FilterOnly.values(), null));
    }

    @Test
    void testFiltersAndReadsBaseAsSecondValue() {
        List<PdhRawCounterItem> utility = List.of(new PdhRawCounterItem("_Total", true, 1, 2),
                new PdhRawCounterItem("0,_Total", true, 3, 4), new PdhRawCounterItem("0,3", true, 5, 6),
                new PdhRawCounterItem("0,2", true, 7, 8), new PdhRawCounterItem("0,1", false, 9, 10),
                new PdhRawCounterItem("0,0", true, 11, 12));
        Pair<List<String>, Map<TickProperty, List<Long>>> result = PdhWildcardCounters
                .toInstancesAndValues(TickProperty.class, "^*_total", List.of(items(NAMES, 100, 0), utility, utility));

        assertThat(result.getA(), contains("0,3", "0,2", "0,1", "0,0"));
        assertThat(result.getB().get(TickProperty.UTILITY), contains(5L, 7L, 0L, 11L));
        assertThat(result.getB().get(TickProperty.UTILITY_BASE), contains(6L, 8L, 0L, 12L));
        assertThat(result.getB().get(TickProperty.USER), contains(100L, 100L, 100L, 100L));
    }

    @Test
    void testDuplicateNamesKeptByPosition() {
        // Every svchost process is listed under the same name, without a #n suffix
        List<String> names = List.of("Idle", "svchost", "svchost", "svchost");
        List<PdhRawCounterItem> pids = List.of(new PdhRawCounterItem("Idle", true, 0, 0),
                new PdhRawCounterItem("svchost", true, 812, 0), new PdhRawCounterItem("svchost", true, 904, 0),
                new PdhRawCounterItem("svchost", true, 1120, 0));
        Pair<List<String>, Map<TickProperty, List<Long>>> result = PdhWildcardCounters
                .toInstancesAndValues(TickProperty.class, "*", List.of(pids, items(names, 1, 2), items(names, 1, 2)));

        assertThat(result.getA(), contains("Idle", "svchost", "svchost", "svchost"));
        assertThat(result.getB().get(TickProperty.USER), contains(0L, 812L, 904L, 1120L));
    }

    @Test
    void testMismatchedArraysAreRejected() {
        List<PdhRawCounterItem> all = items(NAMES, 1, 2);
        List<PdhRawCounterItem> shorter = items(NAMES.subList(0, 5), 1, 2);
        List<PdhRawCounterItem> reordered = items(List.of("_Total", "0,_Total", "0,2", "0,3", "0,1", "0,0"), 1, 2);

        assertEmpty(PdhWildcardCounters.toInstancesAndValues(TickProperty.class, "*", List.of(all, all, shorter)));
        assertEmpty(PdhWildcardCounters.toInstancesAndValues(TickProperty.class, "*", List.of(all, reordered, all)));
        assertEmpty(PdhWildcardCounters.toInstancesAndValues(TickProperty.class, "*", List.of(all, all)));
    }

    @Test
    void testNoInstances() {
        Pair<List<String>, Map<TickProperty, List<Long>>> result = PdhWildcardCounters
                .toInstancesAndValues(TickProperty.class, "*", List.of(List.of(), List.of(), List.of()));
        assertThat(result.getA(), is(empty()));
        assertThat(result.getB().get(TickProperty.USER), is(empty()));
    }

    private static void assertEmpty(Pair<List<String>, Map<TickProperty, List<Long>>> result) {
        assertThat(result.getA(), is(empty()));
        assertThat(result.getB(), is(anEmptyMap()));
    }
}
