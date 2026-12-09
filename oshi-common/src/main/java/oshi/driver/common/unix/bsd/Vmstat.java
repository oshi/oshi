/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.bsd;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.List;
import java.util.function.Supplier;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.util.ExecutingCommand;

/**
 * Utility to read the OpenBSD and NetBSD {@code vmstat -s} summary of virtual memory counters.
 */
@ThreadSafe
public final class Vmstat {

    // One run serves the memory, swap and processor readers polled together
    private static final Supplier<List<String>> SUMMARY = memoize(Vmstat::queryFreshSummary, defaultExpiration());

    private Vmstat() {
    }

    /**
     * Gets the lines of {@code vmstat -s}, each a count followed by its label. The output is memoized for the default
     * expiration, so the memory, swap and processor readers polled together share one run.
     *
     * @return the lines emitted by {@code vmstat -s}
     */
    public static List<String> querySummary() {
        return SUMMARY.get();
    }

    /**
     * Runs {@code vmstat -s} now, bypassing the memoized output, for a caller that needs the counters as of this call
     * or must combine them with another reading taken at the same moment.
     *
     * @return the lines emitted by {@code vmstat -s}
     */
    public static List<String> queryFreshSummary() {
        return ExecutingCommand.runNative("vmstat -s");
    }
}
