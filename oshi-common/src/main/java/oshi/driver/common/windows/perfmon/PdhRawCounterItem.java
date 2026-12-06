/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows.perfmon;

import oshi.annotation.concurrent.Immutable;

/**
 * One instance's raw value from a wildcard counter, as {@code PdhGetRawCounterArray} returns it.
 */
@Immutable
public final class PdhRawCounterItem {

    private final String name;
    private final boolean valid;
    private final long firstValue;
    private final long secondValue;

    /**
     * Creates an item.
     *
     * @param name        the instance name
     * @param valid       whether the counter's status reports valid data
     * @param firstValue  the raw counter value
     * @param secondValue the raw second value, which holds the base of a ratio counter
     */
    public PdhRawCounterItem(String name, boolean valid, long firstValue, long secondValue) {
        this.name = name;
        this.valid = valid;
        this.firstValue = firstValue;
        this.secondValue = secondValue;
    }

    /**
     * Gets the instance name.
     *
     * @return the instance name
     */
    public String getName() {
        return name;
    }

    /**
     * Gets whether the counter's status reports valid data.
     *
     * @return whether the values are valid
     */
    public boolean isValid() {
        return valid;
    }

    /**
     * Gets the raw counter value.
     *
     * @return the first value
     */
    public long getFirstValue() {
        return firstValue;
    }

    /**
     * Gets the raw second value, which holds the base of a ratio counter.
     *
     * @return the second value
     */
    public long getSecondValue() {
        return secondValue;
    }
}
