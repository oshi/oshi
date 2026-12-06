/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware;

import oshi.annotation.PublicApi;
import oshi.annotation.concurrent.ThreadSafe;

/**
 * A session for sampling a processor's changing values repeatedly. Obtain one from
 * {@link CentralProcessor#createStatsSession()}.
 *
 * <p>
 * The {@link CentralProcessor} methods of the same names set up and release whatever they read from on every call. A
 * session sets it up once and reuses it until it is closed, which makes it the better choice for polling. On Windows it
 * keeps its performance counter queries open; on other platforms there is nothing to keep open, and a session reads the
 * same values the {@link CentralProcessor} methods do.
 *
 * <p>
 * Unlike those methods, a session's methods are not cached: each call reads the current value, so the caller chooses
 * how often to sample.
 *
 * <h2>Session lifecycle</h2>
 * <p>
 * A session may hold native resources until {@link #close()} is called. Once it is closed, every read method throws
 * {@link IllegalStateException} rather than returning a value, because there is nothing left to read from; check
 * {@link #isClosed()}, or open a new session with {@link CentralProcessor#createStatsSession()}. Reads and
 * {@link #close()} may be called from different threads. Close the session when done, preferably with
 * try-with-resources:
 *
 * <pre>{@code
 * try (CpuStats stats = processor.createStatsSession()) {
 *     long[] prevTicks = stats.getSystemCpuLoadTicks();
 *     while (running) {
 *         Thread.sleep(1000);
 *         long[] ticks = stats.getSystemCpuLoadTicks();
 *         double load = processor.getSystemCpuLoadBetweenTicks(prevTicks, ticks);
 *         prevTicks = ticks;
 *     }
 * }
 * }</pre>
 */
@PublicApi
@ThreadSafe
public interface CpuStats extends AutoCloseable {

    /**
     * Releases any native resources held by this session. Safe to call more than once; calls after the first do
     * nothing. Does not throw checked exceptions.
     */
    @Override
    void close();

    /**
     * Returns {@code true} if {@link #close()} has been called on this session.
     *
     * @return whether this session is closed
     */
    boolean isClosed();

    /**
     * Reads the system-wide CPU load ticks, as {@link CentralProcessor#getSystemCpuLoadTicks()} describes them.
     *
     * @return an array of tick counts, indexed by {@link CentralProcessor.TickType#getIndex()}
     * @throws IllegalStateException if the session has been closed
     */
    long[] getSystemCpuLoadTicks();

    /**
     * Reads each logical processor's CPU load ticks, as {@link CentralProcessor#getProcessorCpuLoadTicks()} describes
     * them.
     *
     * @return a two-dimensional array of tick counts, the first index the logical processor and the second indexed by
     *         {@link CentralProcessor.TickType#getIndex()}
     * @throws IllegalStateException if the session has been closed
     */
    long[][] getProcessorCpuLoadTicks();

    /**
     * Reads each logical processor's current frequency, as {@link CentralProcessor#getCurrentFreq()} describes it.
     *
     * <p>
     * On Windows 8 and later, where {@link CentralProcessor#getCurrentFreq()} averages over the interval since its
     * previous call, a session averages over the interval since this session's previous call, or since it was opened.
     * The interval has no upper limit, so the caller's polling rate sets it.
     *
     * @return an array of processor frequencies in Hertz, one per logical processor; an element is {@code -1} or
     *         {@code 0} where that frequency could not be read
     * @throws IllegalStateException if the session has been closed
     */
    long[] getCurrentFreq();

    /**
     * Reads the number of system-wide context switches that have occurred, as
     * {@link CentralProcessor#getContextSwitches()} describes it.
     *
     * @return the number of context switches, if this information is available; 0 otherwise
     * @throws IllegalStateException if the session has been closed
     */
    long getContextSwitches();

    /**
     * Reads the number of system-wide interrupts that have occurred, as {@link CentralProcessor#getInterrupts()}
     * describes it.
     *
     * @return the number of interrupts, if this information is available; 0 otherwise
     * @throws IllegalStateException if the session has been closed
     */
    long getInterrupts();
}
