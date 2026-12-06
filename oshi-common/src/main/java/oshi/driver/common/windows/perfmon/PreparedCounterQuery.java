/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows.perfmon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.NotThreadSafe;
import oshi.util.tuples.Pair;

/**
 * The counters of a property enum, added once to a {@link PdhQuerySession} and read on each call. The one-shot queries
 * of {@link PerfCounterQueryExecutor} open, fill, collect and close a query every time; these keep it open. They have
 * no WMI fallback: a caller falls back to the one-shot query when one cannot be opened or read.
 */
public final class PreparedCounterQuery {

    private PreparedCounterQuery() {
    }

    /**
     * Opens a query of a performance object's counters for each of its instances.
     *
     * @param <T>          the property type
     * @param session      a newly opened query, from {@link PerfCounterQueryExecutor#openSession()}, which this closes
     *                     if a counter cannot be added; {@code null} if none could be opened
     * @param propertyEnum the properties, whose first element is the instance filter and the rest counters
     * @param perfObject   the performance object
     * @return the open query, or {@code null} if there was no session or a counter could not be added
     */
    public static <T extends Enum<T> & PdhCounterWildcardProperty> @Nullable Wildcard<T> openWildcard(
            @Nullable PdhQuerySession session, Class<T> propertyEnum, String perfObject) {
        if (session == null) {
            return null;
        }
        T[] props = propertyEnum.getEnumConstants();
        String filter = PdhWildcardCounters.instanceFilter(props, null);
        int[] counters = new int[props.length - 1];
        for (int p = 1; p < props.length; p++) {
            counters[p - 1] = session.addCounter(PdhWildcardCounters.wildcardPath(perfObject, props[p].getCounter()));
            if (counters[p - 1] < 0) {
                session.close();
                return null;
            }
        }
        return new Wildcard<>(propertyEnum, filter, session, counters);
    }

    /**
     * Opens a query of a performance object's single-instance counters.
     *
     * @param <T>          the property type
     * @param session      a newly opened query, from {@link PerfCounterQueryExecutor#openSession()}, which this closes
     *                     if a counter cannot be added; {@code null} if none could be opened
     * @param propertyEnum the properties, each naming its instance and counter
     * @param perfObject   the performance object
     * @return the open query, or {@code null} if there was no session or a counter could not be added
     */
    public static <T extends Enum<T> & PdhCounterProperty> @Nullable Single<T> openSingle(
            @Nullable PdhQuerySession session, Class<T> propertyEnum, String perfObject) {
        T[] props = propertyEnum.getEnumConstants();
        if (session == null) {
            return null;
        }
        int[] counters = new int[props.length];
        for (int p = 0; p < props.length; p++) {
            counters[p] = session.addCounter(
                    new PerfCounter(perfObject, props[p].getInstance(), props[p].getCounter()).getCounterPath());
            if (counters[p] < 0) {
                session.close();
                return null;
            }
        }
        return new Single<>(propertyEnum, session, counters);
    }

    /**
     * An open query of every instance of a performance object's counters.
     *
     * @param <T> the property type
     */
    @NotThreadSafe
    public static final class Wildcard<T extends Enum<T> & PdhCounterWildcardProperty> implements AutoCloseable {
        private final Class<T> propertyEnum;
        private final String instanceFilter;
        private final PdhQuerySession session;
        private final int[] counters;

        private Wildcard(Class<T> propertyEnum, String instanceFilter, PdhQuerySession session, int[] counters) {
            this.propertyEnum = propertyEnum;
            this.instanceFilter = instanceFilter;
            this.session = session;
            this.counters = counters;
        }

        /**
         * Collects and reads the counters.
         *
         * @return the instances and their values, as
         *         {@link PerfCounterQueryExecutor#queryInstancesAndValues(Class, String, String)} returns them, or an
         *         empty list and map if the collection or a read failed
         */
        public Pair<List<String>, Map<T, List<Long>>> read() {
            if (!session.collect()) {
                return new Pair<>(Collections.emptyList(), Collections.emptyMap());
            }
            List<List<PdhRawCounterItem>> arrays = new ArrayList<>(counters.length);
            for (int counter : counters) {
                List<PdhRawCounterItem> array = session.readArray(counter);
                if (array == null) {
                    return new Pair<>(Collections.emptyList(), Collections.emptyMap());
                }
                arrays.add(array);
            }
            return PdhWildcardCounters.toInstancesAndValues(propertyEnum, instanceFilter, arrays);
        }

        @Override
        public void close() {
            session.close();
        }
    }

    /**
     * An open query of a performance object's single-instance counters.
     *
     * @param <T> the property type
     */
    @NotThreadSafe
    public static final class Single<T extends Enum<T> & PdhCounterProperty> implements AutoCloseable {
        private final Class<T> propertyEnum;
        private final PdhQuerySession session;
        private final int[] counters;

        private Single(Class<T> propertyEnum, PdhQuerySession session, int[] counters) {
            this.propertyEnum = propertyEnum;
            this.session = session;
            this.counters = counters;
        }

        /**
         * Collects and reads the counters.
         *
         * @return the value of each counter that could be read, the second value for a {@code _Base} counter; empty if
         *         the collection failed
         */
        public Map<T, Long> read() {
            Map<T, Long> values = new EnumMap<>(propertyEnum);
            if (!session.collect()) {
                return values;
            }
            T[] props = propertyEnum.getEnumConstants();
            for (int p = 0; p < props.length; p++) {
                PdhRawCounterItem item = session.readValue(counters[p]);
                if (item != null && item.isValid()) {
                    values.put(props[p],
                            PerfCounter.isBase(props[p].getCounter()) ? item.getSecondValue() : item.getFirstValue());
                }
            }
            return values;
        }

        @Override
        public void close() {
            session.close();
        }
    }
}
