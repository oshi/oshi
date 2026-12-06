/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows.perfmon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.util.Util;
import oshi.util.tuples.Pair;

/**
 * Builds the result of a wildcard performance counter query from the raw counter arrays both backends read.
 * <p>
 * A wildcard query adds one counter per property, with the instance {@code *}, and reads every instance's value in one
 * call to {@code PdhGetRawCounterArray}, rather than listing the instances and adding a counter for each. PDH fills the
 * array of every counter on one object from the same collected data, in that data's instance order, so the arrays are
 * matched by position. Their names are compared here, which catches a difference in the instances listed but not two
 * same-named instances in a different order: instance names are not unique, as every {@code svchost} process is named
 * {@code svchost}.
 */
@ThreadSafe
public final class PdhWildcardCounters {

    private PdhWildcardCounters() {
    }

    /**
     * Gets the counter path matching every instance of a counter.
     *
     * @param perfObject the performance object
     * @param counter    the counter, which may carry a {@code _Base} suffix to read its second value
     * @return the counter path, with the instance {@code *} and without the suffix
     */
    public static String wildcardPath(String perfObject, String counter) {
        return new PerfCounter(perfObject, "*", counter).getCounterPath();
    }

    /**
     * Gets the instance filter of a wildcard query, lowercased, since instance names are matched case-insensitively.
     *
     * @param <T>          the property type
     * @param props        the properties, whose first element holds the default filter
     * @param customFilter a filter replacing the default, or {@code null} or empty for the default
     * @return the filter
     */
    public static <T extends Enum<T> & PdhCounterWildcardProperty> String instanceFilter(T[] props,
            @Nullable String customFilter) {
        if (props.length < 2) {
            throw new IllegalArgumentException("Enum " + props.getClass().getComponentType().getName()
                    + " must have at least two elements, an instance filter and a counter.");
        }
        String filter = customFilter == null || customFilter.isEmpty() ? props[0].getCounter() : customFilter;
        return filter.toLowerCase(Locale.ROOT);
    }

    /**
     * Builds the instances and values of a wildcard query from the raw counter arrays.
     *
     * @param <T>            the property type
     * @param propertyEnum   the properties, whose first element is the instance filter and the rest counters
     * @param instanceFilter the lowercased instance filter
     * @param arrays         the raw counter array of each counter property, in the order of the properties after the
     *                       first
     * @return the instances matching the filter and the value of each property for each, the second value for a
     *         {@code _Base} counter and 0 where the status is not valid; or an empty list and map if the arrays do not
     *         list the same instances
     */
    public static <T extends Enum<T> & PdhCounterWildcardProperty> Pair<List<String>, Map<T, List<Long>>> toInstancesAndValues(
            Class<T> propertyEnum, String instanceFilter, List<List<PdhRawCounterItem>> arrays) {
        T[] props = propertyEnum.getEnumConstants();
        if (arrays.size() != props.length - 1 || arrays.isEmpty()) {
            return new Pair<>(Collections.emptyList(), Collections.emptyMap());
        }
        List<PdhRawCounterItem> first = arrays.get(0);
        for (List<PdhRawCounterItem> array : arrays) {
            if (array.size() != first.size()) {
                return new Pair<>(Collections.emptyList(), Collections.emptyMap());
            }
            for (int i = 0; i < first.size(); i++) {
                if (!array.get(i).getName().equals(first.get(i).getName())) {
                    return new Pair<>(Collections.emptyList(), Collections.emptyMap());
                }
            }
        }
        List<Integer> kept = new ArrayList<>();
        List<String> instances = new ArrayList<>();
        for (int i = 0; i < first.size(); i++) {
            String name = first.get(i).getName();
            if (Util.wildcardMatch(name.toLowerCase(Locale.ROOT), instanceFilter)) {
                kept.add(i);
                instances.add(name);
            }
        }
        Map<T, List<Long>> valuesMap = new EnumMap<>(propertyEnum);
        for (int p = 1; p < props.length; p++) {
            boolean base = PerfCounter.isBase(props[p].getCounter());
            List<PdhRawCounterItem> array = arrays.get(p - 1);
            List<Long> values = new ArrayList<>(kept.size());
            for (int i : kept) {
                PdhRawCounterItem item = array.get(i);
                values.add(item.isValid() ? (base ? item.getSecondValue() : item.getFirstValue()) : 0L);
            }
            valuesMap.put(props[p], values);
        }
        return new Pair<>(instances, valuesMap);
    }
}
