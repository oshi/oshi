/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common;

import oshi.annotation.concurrent.GuardedBy;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.CpuStats;

/**
 * A {@link CpuStats} session's lifecycle. Every read and {@link #close()} hold the session's lock, so a read never runs
 * against resources that another thread has released.
 */
@ThreadSafe
public abstract class AbstractCpuStats implements CpuStats {

    @GuardedBy("this")
    private boolean closed;

    @Override
    public final synchronized void close() {
        if (!closed) {
            closed = true;
            release();
        }
    }

    @Override
    public final synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public final synchronized long[] getSystemCpuLoadTicks() {
        checkOpen();
        return querySystemCpuLoadTicks();
    }

    @Override
    public final synchronized long[][] getProcessorCpuLoadTicks() {
        checkOpen();
        return queryProcessorCpuLoadTicks();
    }

    @Override
    public final synchronized long[] getCurrentFreq() {
        checkOpen();
        return queryCurrentFreq();
    }

    @Override
    public final synchronized long getContextSwitches() {
        checkOpen();
        return queryContextSwitches();
    }

    @Override
    public final synchronized long getInterrupts() {
        checkOpen();
        return queryInterrupts();
    }

    @GuardedBy("this")
    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException("CpuStats session is closed; open a new one with createStatsSession()");
        }
    }

    /**
     * Reads the system-wide CPU load ticks.
     *
     * @return the ticks
     */
    protected abstract long[] querySystemCpuLoadTicks();

    /**
     * Reads each logical processor's CPU load ticks.
     *
     * @return the ticks
     */
    protected abstract long[][] queryProcessorCpuLoadTicks();

    /**
     * Reads each logical processor's current frequency.
     *
     * @return the frequencies
     */
    protected abstract long[] queryCurrentFreq();

    /**
     * Reads the number of context switches.
     *
     * @return the count
     */
    protected abstract long queryContextSwitches();

    /**
     * Reads the number of interrupts.
     *
     * @return the count
     */
    protected abstract long queryInterrupts();

    /**
     * Releases the session's resources. Called once, by the first {@link #close()}; does nothing unless overridden.
     */
    protected void release() {
        // Nothing to release
    }
}
