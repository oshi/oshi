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
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.driver.common.windows.perfmon.ProcessorInformation.ProcessorPerformanceProperty;
import oshi.util.tuples.Pair;

class PreparedCounterQueryTest {

    /**
     * Records the counters added and returns canned values, keyed by counter path.
     */
    private static final class FakeSession implements PdhQuerySession {
        private final List<String> paths = new ArrayList<>();
        private final Map<String, List<PdhRawCounterItem>> arrays = new HashMap<>();
        private final Map<String, PdhRawCounterItem> values = new HashMap<>();
        private @Nullable String rejectedPath;
        private boolean collectSucceeds = true;
        private int collections;
        private boolean closed;

        @Override
        public int addCounter(String path) {
            if (path.equals(rejectedPath)) {
                return -1;
            }
            paths.add(path);
            return paths.size() - 1;
        }

        @Override
        public boolean collect() {
            collections++;
            return collectSucceeds;
        }

        @Override
        public @Nullable List<PdhRawCounterItem> readArray(int counter) {
            return arrays.get(paths.get(counter));
        }

        @Override
        public @Nullable PdhRawCounterItem readValue(int counter) {
            return values.get(paths.get(counter));
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private enum SingleProperty implements PdhCounterProperty {
        RATE(PerfmonConstants.TOTAL_INSTANCE, "Rate/sec"), //
        RATIO(null, "Ratio_Base"), //
        BROKEN(null, "Broken");

        private final @Nullable String instance;
        private final String counter;

        SingleProperty(@Nullable String instance, String counter) {
            this.instance = instance;
            this.counter = counter;
        }

        @Override
        public @Nullable String getInstance() {
            return instance;
        }

        @Override
        public String getCounter() {
            return counter;
        }
    }

    private static final String PERF_PATH = "\\Processor Information(*)\\% Processor Performance";

    @Test
    void testWildcardAddsOneCounterPerPropertyAndReadsArrays() {
        FakeSession session = new FakeSession();
        // The counter and its base share a path; PDH returns both values with each read
        List<PdhRawCounterItem> items = Arrays.asList(new PdhRawCounterItem("0,0", true, 900L, 10L),
                new PdhRawCounterItem("0,_Total", true, 1800L, 20L), new PdhRawCounterItem("0,1", false, 5L, 5L));
        session.arrays.put(PERF_PATH, items);

        PreparedCounterQuery.Wildcard<ProcessorPerformanceProperty> query = PreparedCounterQuery.openWildcard(session,
                ProcessorPerformanceProperty.class, PerfmonConstants.PROCESSOR_INFORMATION);
        assertNotNull(query);
        assertThat(session.paths, contains(PERF_PATH, PERF_PATH));

        Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> first = query.read();
        Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> second = query.read();
        assertThat(session.collections, is(2));
        assertThat(second.getA(), is(first.getA()));
        assertThat(first.getA(), contains("0,0", "0,1"));
        assertThat(first.getB().get(ProcessorPerformanceProperty.PERCENTPROCESSORPERFORMANCE), contains(900L, 0L));
        assertThat(first.getB().get(ProcessorPerformanceProperty.PERCENTPROCESSORPERFORMANCE_BASE), contains(10L, 0L));

        query.close();
        assertThat(session.closed, is(true));
    }

    @Test
    void testWildcardReadFailures() {
        FakeSession session = new FakeSession();
        PreparedCounterQuery.Wildcard<ProcessorPerformanceProperty> query = PreparedCounterQuery.openWildcard(session,
                ProcessorPerformanceProperty.class, PerfmonConstants.PROCESSOR_INFORMATION);
        assertNotNull(query);
        // No array for the path: the read fails
        Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> missing = query.read();
        assertThat(missing.getA(), is(empty()));
        assertThat(missing.getB(), is(anEmptyMap()));

        session.arrays.put(PERF_PATH, Arrays.asList(new PdhRawCounterItem("0,0", true, 1L, 1L)));
        session.collectSucceeds = false;
        assertThat(query.read().getA(), is(empty()));
    }

    @Test
    void testOpenFailures() {
        assertThat(PreparedCounterQuery.openWildcard(null, ProcessorPerformanceProperty.class,
                PerfmonConstants.PROCESSOR_INFORMATION), is(nullValue()));
        assertThat(PreparedCounterQuery.openSingle(null, SingleProperty.class, "Object"), is(nullValue()));

        FakeSession wildcardSession = new FakeSession();
        wildcardSession.rejectedPath = PERF_PATH;
        assertThat(PreparedCounterQuery.openWildcard(wildcardSession, ProcessorPerformanceProperty.class,
                PerfmonConstants.PROCESSOR_INFORMATION), is(nullValue()));
        assertThat("A query that cannot be filled should be closed", wildcardSession.closed, is(true));

        FakeSession singleSession = new FakeSession();
        singleSession.rejectedPath = "\\Object\\Broken";
        assertThat(PreparedCounterQuery.openSingle(singleSession, SingleProperty.class, "Object"), is(nullValue()));
        assertThat("A query that cannot be filled should be closed", singleSession.closed, is(true));
    }

    @Test
    void testSingleReadsEachCounter() {
        FakeSession session = new FakeSession();
        session.values.put("\\Object(_Total)\\Rate/sec", new PdhRawCounterItem("", true, 42L, 7L));
        session.values.put("\\Object\\Ratio", new PdhRawCounterItem("", true, 3L, 9L));
        session.values.put("\\Object\\Broken", new PdhRawCounterItem("", false, 1L, 1L));

        PreparedCounterQuery.Single<SingleProperty> query = PreparedCounterQuery.openSingle(session,
                SingleProperty.class, "Object");
        assertNotNull(query);
        assertThat(session.paths, contains("\\Object(_Total)\\Rate/sec", "\\Object\\Ratio", "\\Object\\Broken"));

        Map<SingleProperty, Long> values = query.read();
        assertThat(values.get(SingleProperty.RATE), is(42L));
        // A base counter reads the second value
        assertThat(values.get(SingleProperty.RATIO), is(9L));
        // An invalid reading is left out
        assertThat(values.containsKey(SingleProperty.BROKEN), is(false));

        session.collectSucceeds = false;
        assertThat(query.read(), is(anEmptyMap()));
        query.close();
        assertThat(session.closed, is(true));
    }
}
