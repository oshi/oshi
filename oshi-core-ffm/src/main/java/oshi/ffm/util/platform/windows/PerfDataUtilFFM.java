/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.util.platform.windows;

import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.ffm.platform.windows.PdhFFM.PDH_CSTATUS_NEW_DATA;
import static oshi.ffm.platform.windows.PdhFFM.PDH_CSTATUS_VALID_DATA;
import static oshi.ffm.platform.windows.PdhFFM.PDH_MORE_DATA;
import static oshi.ffm.platform.windows.PdhFFM.PDH_NO_DATA;
import static oshi.ffm.platform.windows.PdhFFM.PDH_RAW_COUNTER_ITEM_LAYOUT;
import static oshi.ffm.platform.windows.PdhFFM.PDH_RAW_COUNTER_LAYOUT;
import static oshi.ffm.platform.windows.PdhFFM.PdhAddEnglishCounter;
import static oshi.ffm.platform.windows.PdhFFM.PdhCloseQuery;
import static oshi.ffm.platform.windows.PdhFFM.PdhCollectQueryData;
import static oshi.ffm.platform.windows.PdhFFM.PdhGetRawCounterArray;
import static oshi.ffm.platform.windows.PdhFFM.PdhGetRawCounterValue;
import static oshi.ffm.platform.windows.PdhFFM.PdhOpenQuery;
import static oshi.ffm.platform.windows.WinErrorFFM.ERROR_SUCCESS;
import static oshi.ffm.platform.windows.WindowsForeignFunctions.checkSuccess;
import static oshi.ffm.platform.windows.WindowsForeignFunctions.readWideStringFromPointer;
import static oshi.ffm.platform.windows.WindowsForeignFunctions.toWideString;
import static oshi.util.ExceptionUtil.runOrLog;
import static oshi.util.LogLevel.DEBUG;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.NotThreadSafe;
import oshi.driver.common.windows.perfmon.PdhCounterProperty;
import oshi.driver.common.windows.perfmon.PdhCounterWildcardProperty;
import oshi.driver.common.windows.perfmon.PdhQuerySession;
import oshi.driver.common.windows.perfmon.PdhRawCounterItem;
import oshi.driver.common.windows.perfmon.PdhWildcardCounters;
import oshi.driver.common.windows.perfmon.PerfCounter;
import oshi.util.Util;
import oshi.util.tuples.Pair;

/**
 * Helper class to centralize the boilerplate portions of PDH counter setup using the FFM API.
 * <p>
 * This utility collects counter data with a single call to {@code PdhCollectQueryData}, which yields valid results for
 * raw counters. OSHI queries raw counter values and computes rates in Java rather than using PDH formatted rate
 * counters, which would require two samples separated by an interval.
 */
public final class PerfDataUtilFFM {

    private PerfDataUtilFFM() {
    }

    private static final Logger LOG = LoggerFactory.getLogger(PerfDataUtilFFM.class);

    /**
     * Query multiple PDH counter values in a single query, one per enum constant.
     *
     * @param <T>          An enum implementing {@link PdhCounterProperty}
     * @param propertyEnum The enum class whose constants define the counters to query
     * @param perfObject   The PDH object name (e.g., "Process")
     * @return An {@link EnumMap} of values indexed by enum constant. May contain a subset of constants if individual
     *         counters fail to add or read. Returns an empty map if the query itself fails to open or collect.
     */
    public static <T extends Enum<T> & PdhCounterProperty> Map<T, Long> queryCounters(Class<T> propertyEnum,
            String perfObject) {
        T[] props = propertyEnum.getEnumConstants();
        EnumMap<T, Long> valueMap = new EnumMap<>(propertyEnum);

        return callInArenaOrDefault(arena -> {
            MemorySegment queryPtr = arena.allocate(ADDRESS);
            checkSuccess(PdhOpenQuery(MemorySegment.NULL, 0L, queryPtr));
            // Read once into an effectively-final local so the per-counter lambdas below can capture it.
            MemorySegment query = queryPtr.get(ADDRESS, 0);

            try {
                // Add all counters to the single query, skipping any that fail
                EnumMap<T, MemorySegment> counterHandles = new EnumMap<>(propertyEnum);
                EnumMap<T, Boolean> baseFlags = new EnumMap<>(propertyEnum);
                for (T prop : props) {
                    String counterName = prop.getCounter();
                    boolean isBase = PerfCounter.isBase(counterName);
                    if (isBase) {
                        counterName = PerfCounter.stripBaseSuffix(counterName);
                    }
                    String path = counterPath(perfObject, prop.getInstance(), counterName);
                    runOrLog(() -> {
                        counterHandles.put(prop, addEnglishCounter(arena, query, path));
                        baseFlags.put(prop, isBase);
                    }, LOG, "Failed to add counter {}", path);
                }
                if (counterHandles.isEmpty()) {
                    return valueMap;
                }

                // Collect, retrying the initial-sample PDH_NO_DATA race
                collectQueryDataWithRetry(query);

                // Read all values, skipping any that fail
                for (var entry : counterHandles.entrySet()) {
                    runOrLog(
                            () -> valueMap.put(entry.getKey(),
                                    readRawCounterValue(arena, entry.getValue(),
                                            baseFlags.getOrDefault(entry.getKey(), false))),
                            LOG, "Failed to read counter for {}", entry.getKey());
                }

            } finally {
                PdhCloseQuery(query);
            }
            return valueMap;
        }, new EnumMap<>(propertyEnum), LOG, DEBUG, "PDH queryCounters failed for {}", perfObject);
    }

    private static String counterPath(String object, @Nullable String instance, String counter) {
        StringBuilder path = new StringBuilder();
        path.append('\\').append(object);
        if (instance != null) {
            path.append('(').append(instance).append(')');
        }
        path.append('\\').append(counter);
        return path.toString();
    }

    private static void collectQueryDataWithRetry(MemorySegment query) throws Throwable {
        int ret = PdhCollectQueryData(query);
        // Due to a race condition, the initial collection may fail with PDH_NO_DATA; retry with exponential backoff
        // (matches the JNA PerfDataUtil backend).
        int retries = 0;
        while (ret == PDH_NO_DATA && retries++ < 3) {
            Util.sleep(1L << retries);
            ret = PdhCollectQueryData(query);
        }
        checkSuccess(ret);
    }

    private static MemorySegment addEnglishCounter(Arena arena, MemorySegment query, String path) throws Throwable {
        MemorySegment counterPtr = arena.allocate(ADDRESS);
        checkSuccess(PdhAddEnglishCounter(query, toWideString(arena, path), 0L, counterPtr));
        return counterPtr.get(ADDRESS, 0);
    }

    private static final long RAW_CSTATUS_OFFSET = PDH_RAW_COUNTER_LAYOUT.byteOffset(groupElement("CStatus"));
    private static final long RAW_FIRST_VALUE_OFFSET = PDH_RAW_COUNTER_LAYOUT.byteOffset(groupElement("FirstValue"));
    private static final long RAW_SECOND_VALUE_OFFSET = PDH_RAW_COUNTER_LAYOUT.byteOffset(groupElement("SecondValue"));

    private static long readRawCounterValue(Arena arena, MemorySegment counterHandle, boolean secondValue)
            throws Throwable {
        MemorySegment value = arena.allocate(PDH_RAW_COUNTER_LAYOUT);
        checkSuccess(PdhGetRawCounterValue(counterHandle, MemorySegment.NULL, value));
        int cStatus = value.get(JAVA_INT, RAW_CSTATUS_OFFSET);
        if (cStatus != PDH_CSTATUS_VALID_DATA && cStatus != PDH_CSTATUS_NEW_DATA) {
            throw new IllegalStateException(
                    String.format(Locale.ROOT, "PDH raw counter CStatus invalid: 0x%08X", cStatus));
        }
        return value.get(JAVA_LONG, secondValue ? RAW_SECOND_VALUE_OFFSET : RAW_FIRST_VALUE_OFFSET);
    }

    /**
     * Query wildcard PDH counter values for all instances matching the filter defined by the first enum constant.
     *
     * @param <T>          An enum implementing {@link PdhCounterWildcardProperty}
     * @param propertyEnum The enum class whose constants define the counters to query. The first constant defines the
     *                     instance filter; remaining constants define counter names.
     * @param perfObject   The PDH object name (e.g., "Process")
     * @return A pair of (instances, valueMap) where valueMap is indexed by enum constant (excluding the first). Returns
     *         empty list and empty map on failure.
     */
    public static <T extends Enum<T> & PdhCounterWildcardProperty> Pair<List<String>, Map<T, List<Long>>> queryWildcardCounters(
            Class<T> propertyEnum, String perfObject) {
        return queryWildcardCounters(propertyEnum, perfObject, null);
    }

    /**
     * Query wildcard PDH counter values for all instances matching the given filter or the default from the first enum
     * constant.
     *
     * @param <T>          An enum implementing {@link PdhCounterWildcardProperty}
     * @param propertyEnum The enum class whose constants define the counters to query. The first constant defines the
     *                     default instance filter; remaining constants define counter names.
     * @param perfObject   The PDH object name (e.g., "Process")
     * @param customFilter A custom instance filter to use. If null, uses the first element of the property enum.
     * @return A pair of (instances, valueMap) where valueMap is indexed by enum constant (excluding the first). Returns
     *         empty list and empty map on failure.
     */
    public static <T extends Enum<T> & PdhCounterWildcardProperty> Pair<List<String>, Map<T, List<Long>>> queryWildcardCounters(
            Class<T> propertyEnum, String perfObject, @Nullable String customFilter) {
        T[] props = propertyEnum.getEnumConstants();
        String instanceFilter = PdhWildcardCounters.instanceFilter(props, customFilter);

        return callInArenaOrDefault(arena -> {
            MemorySegment queryPtr = arena.allocate(ADDRESS);
            checkSuccess(PdhOpenQuery(MemorySegment.NULL, 0L, queryPtr));
            MemorySegment query = queryPtr.get(ADDRESS, 0);

            try {
                // One counter per property, matching every instance; the first property is the instance filter
                List<MemorySegment> counterHandles = new ArrayList<>(props.length - 1);
                for (int p = 1; p < props.length; p++) {
                    String path = PdhWildcardCounters.wildcardPath(perfObject, props[p].getCounter());
                    try {
                        counterHandles.add(addEnglishCounter(arena, query, path));
                    } catch (Throwable t) {
                        LOG.warn("Failed to add wildcard counter {}", path, t);
                        return new Pair<>(Collections.<String>emptyList(), new EnumMap<T, List<Long>>(propertyEnum));
                    }
                }

                // Collect, retrying the initial-sample PDH_NO_DATA race
                collectQueryDataWithRetry(query);

                List<List<PdhRawCounterItem>> arrays = new ArrayList<>(counterHandles.size());
                for (MemorySegment handle : counterHandles) {
                    arrays.add(readRawCounterArray(arena, handle));
                }
                return PdhWildcardCounters.toInstancesAndValues(propertyEnum, instanceFilter, arrays);
            } finally {
                PdhCloseQuery(query);
            }
        }, new Pair<>(Collections.emptyList(), new EnumMap<>(propertyEnum)), LOG, DEBUG,
                "PDH queryWildcardCounters failed for {}", perfObject);
    }

    private static final long ITEM_NAME_OFFSET = PDH_RAW_COUNTER_ITEM_LAYOUT.byteOffset(groupElement("szName"));
    private static final long ITEM_RAW_OFFSET = PDH_RAW_COUNTER_ITEM_LAYOUT.byteOffset(groupElement("RawValue"));

    /**
     * Reads the raw value of every instance of a wildcard counter.
     *
     * @param arena   the arena holding the buffer
     * @param counter the counter, whose path names the instance {@code *}
     * @return the raw value of each instance, in the order PDH lists them
     * @throws Throwable if the read fails
     */
    private static List<PdhRawCounterItem> readRawCounterArray(Arena arena, MemorySegment counter) throws Throwable {
        MemorySegment size = arena.allocate(JAVA_INT);
        MemorySegment count = arena.allocate(JAVA_INT);
        int ret = PdhGetRawCounterArray(counter, size, count, MemorySegment.NULL);
        // The array was read at the last collection, so it cannot grow between the two calls; the loop is a guard
        for (int attempt = 0; ret == PDH_MORE_DATA && attempt < 3; attempt++) {
            MemorySegment buffer = arena.allocate(Integer.toUnsignedLong(size.get(JAVA_INT, 0)),
                    PDH_RAW_COUNTER_ITEM_LAYOUT.byteAlignment());
            ret = PdhGetRawCounterArray(counter, size, count, buffer);
            if (ret == ERROR_SUCCESS) {
                return readItems(buffer, count.get(JAVA_INT, 0));
            }
        }
        // With no instances the first call succeeds and needs no buffer
        checkSuccess(ret);
        return new ArrayList<>();
    }

    private static List<PdhRawCounterItem> readItems(MemorySegment buffer, int count) {
        List<PdhRawCounterItem> items = new ArrayList<>(count);
        long itemSize = PDH_RAW_COUNTER_ITEM_LAYOUT.byteSize();
        for (int i = 0; i < count; i++) {
            long item = i * itemSize;
            MemorySegment namePtr = buffer.get(ADDRESS, item + ITEM_NAME_OFFSET);
            String name = namePtr.equals(MemorySegment.NULL) ? "" : readWideStringFromPointer(namePtr);
            long raw = item + ITEM_RAW_OFFSET;
            int status = buffer.get(JAVA_INT, raw + RAW_CSTATUS_OFFSET);
            items.add(new PdhRawCounterItem(name, status == PDH_CSTATUS_VALID_DATA || status == PDH_CSTATUS_NEW_DATA,
                    buffer.get(JAVA_LONG, raw + RAW_FIRST_VALUE_OFFSET),
                    buffer.get(JAVA_LONG, raw + RAW_SECOND_VALUE_OFFSET)));
        }
        return items;
    }

    /**
     * Opens a PDH query to hold open across reads.
     *
     * @return the open query, or {@code null} if it could not be opened
     */
    public static @Nullable PdhQuerySession openSession() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment queryPtr = arena.allocate(ADDRESS);
            checkSuccess(PdhOpenQuery(MemorySegment.NULL, 0L, queryPtr));
            // The handle is a value, usable after the arena that received it closes
            return new FfmPdhQuerySession(queryPtr.get(ADDRESS, 0));
        } catch (Throwable t) {
            LOG.debug("Failed to open PDH query", t);
            return null;
        }
    }

    /**
     * A PDH query held open across reads. Its handles are plain values; each call allocates what it needs in an arena
     * of its own.
     */
    @NotThreadSafe
    private static final class FfmPdhQuerySession implements PdhQuerySession {
        private final MemorySegment query;
        private final List<MemorySegment> counters = new ArrayList<>();
        private boolean closed;

        private FfmPdhQuerySession(MemorySegment query) {
            this.query = query;
        }

        @Override
        public int addCounter(String path) {
            if (closed) {
                return -1;
            }
            try (Arena arena = Arena.ofConfined()) {
                counters.add(addEnglishCounter(arena, query, path));
                return counters.size() - 1;
            } catch (Throwable t) {
                LOG.warn("Failed to add counter {}", path, t);
                return -1;
            }
        }

        @Override
        public boolean collect() {
            if (closed) {
                return false;
            }
            try {
                collectQueryDataWithRetry(query);
                return true;
            } catch (Throwable t) {
                LOG.debug("Failed to collect PDH query data", t);
                return false;
            }
        }

        @Override
        public @Nullable List<PdhRawCounterItem> readArray(int counter) {
            if (closed) {
                return null;
            }
            try (Arena arena = Arena.ofConfined()) {
                return readRawCounterArray(arena, counters.get(counter));
            } catch (Throwable t) {
                LOG.debug("Failed to read PDH counter array", t);
                return null;
            }
        }

        @Override
        public @Nullable PdhRawCounterItem readValue(int counter) {
            if (closed) {
                return null;
            }
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment value = arena.allocate(PDH_RAW_COUNTER_LAYOUT);
                checkSuccess(PdhGetRawCounterValue(counters.get(counter), MemorySegment.NULL, value));
                int status = value.get(JAVA_INT, RAW_CSTATUS_OFFSET);
                return new PdhRawCounterItem("", status == PDH_CSTATUS_VALID_DATA || status == PDH_CSTATUS_NEW_DATA,
                        value.get(JAVA_LONG, RAW_FIRST_VALUE_OFFSET), value.get(JAVA_LONG, RAW_SECOND_VALUE_OFFSET));
            } catch (Throwable t) {
                LOG.debug("Failed to read PDH counter", t);
                return null;
            }
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                // Closing the query also closes its counters
                runOrLog(() -> PdhCloseQuery(query), LOG, "Failed to close PDH query");
            }
        }
    }
}
