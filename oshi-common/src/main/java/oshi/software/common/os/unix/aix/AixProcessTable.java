/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import java.util.function.IntFunction;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.GuardedBy;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatProcess;

/**
 * The {@code perfstat_process} table, with lookups of one process that query only that process unless many are being
 * looked up.
 * <p>
 * Reading the whole table costs about twenty single-process queries (17 ms against 0.8 ms for 312 processes, measured
 * on AIX 7.3), so a lookup uses a table read within the time to live if there is one, and otherwise queries the one
 * process. Past a few single queries within one time-to-live window, the caller is evidently walking many processes, so
 * the next lookup reads the whole table and the rest of the window is served from it.
 */
@ThreadSafe
final class AixProcessTable {

    /** Single queries within one window before a lookup reads the whole table instead. */
    static final int MAX_SINGLE_QUERIES = 16;

    private final Supplier<AixPerfstatProcess[]> queryAll;
    private final IntFunction<@Nullable AixPerfstatProcess> queryOne;
    private final long ttlNanos;
    private final LongSupplier clock;

    @GuardedBy("this")
    private AixPerfstatProcess @Nullable [] table;
    @GuardedBy("this")
    private long tableNanos;
    @GuardedBy("this")
    private long windowNanos;
    @GuardedBy("this")
    private int singleQueries;
    @GuardedBy("this")
    private boolean windowStarted;

    /**
     * Creates the table.
     *
     * @param queryAll reads every process
     * @param queryOne reads one process by ID, or returns {@code null} if there is none
     * @param ttlNanos how long a table read serves; negative to keep it indefinitely
     * @param clock    the nanosecond clock
     */
    AixProcessTable(Supplier<AixPerfstatProcess[]> queryAll, IntFunction<@Nullable AixPerfstatProcess> queryOne,
            long ttlNanos, LongSupplier clock) {
        this.queryAll = queryAll;
        this.queryOne = queryOne;
        this.ttlNanos = ttlNanos;
        this.clock = clock;
    }

    /**
     * Gets every process, reading the table unless a read within the time to live serves.
     *
     * @return the processes
     */
    synchronized AixPerfstatProcess[] getAll() {
        long now = this.clock.getAsLong();
        AixPerfstatProcess[] current = this.table;
        if (current != null && isFresh(now)) {
            return current;
        }
        return readAll(now);
    }

    /**
     * Gets one process.
     *
     * @param pid the process ID
     * @return the process, or {@code null} if there is none
     */
    // The single query runs under the lock too, so a table read on another thread cannot be published between it and
    // its return: a caller would otherwise see that newer sample, then the older table's.
    synchronized @Nullable AixPerfstatProcess get(int pid) {
        long now = this.clock.getAsLong();
        AixPerfstatProcess[] current = this.table;
        if (current != null && isFresh(now)) {
            return find(current, pid);
        }
        if (!this.windowStarted || (this.ttlNanos >= 0 && now - this.windowNanos >= this.ttlNanos)) {
            this.windowStarted = true;
            this.windowNanos = now;
            this.singleQueries = 0;
        }
        if (this.singleQueries >= MAX_SINGLE_QUERIES) {
            return find(readAll(now), pid);
        }
        this.singleQueries++;
        return this.queryOne.apply(pid);
    }

    @GuardedBy("this")
    private boolean isFresh(long now) {
        return this.ttlNanos < 0 || now - this.tableNanos < this.ttlNanos;
    }

    @GuardedBy("this")
    private AixPerfstatProcess[] readAll(long now) {
        AixPerfstatProcess[] all = this.queryAll.get();
        this.table = all;
        this.tableNanos = now;
        return all;
    }

    private static @Nullable AixPerfstatProcess find(AixPerfstatProcess[] all, int pid) {
        for (AixPerfstatProcess stat : all) {
            if ((int) stat.pid == pid) {
                return stat;
            }
        }
        return null;
    }
}
