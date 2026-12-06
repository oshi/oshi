/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows.perfmon;

import java.util.List;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.NotThreadSafe;

/**
 * A PDH query held open across reads: its counters are added once, then collected and read as often as needed, until it
 * is closed. Each backend implements it over its own native calls.
 */
@NotThreadSafe
public interface PdhQuerySession extends AutoCloseable {

    /**
     * Adds a counter to the query.
     *
     * @param path the English counter path, which may name the instance {@code *}
     * @return the counter's index for the read methods, or -1 if it could not be added
     */
    int addCounter(String path);

    /**
     * Collects the current raw values of every counter in the query.
     *
     * @return whether the collection succeeded
     */
    boolean collect();

    /**
     * Reads every instance's raw value of a wildcard counter from the last collection.
     *
     * @param counter the counter's index
     * @return the raw value of each instance, in the order PDH lists them, or {@code null} if the read failed
     */
    @Nullable
    List<PdhRawCounterItem> readArray(int counter);

    /**
     * Reads a single-instance counter's raw value from the last collection.
     *
     * @param counter the counter's index
     * @return the raw value, with an empty name, or {@code null} if the read failed
     */
    @Nullable
    PdhRawCounterItem readValue(int counter);

    /**
     * Closes the query and its counters. Safe to call more than once.
     */
    @Override
    void close();
}
