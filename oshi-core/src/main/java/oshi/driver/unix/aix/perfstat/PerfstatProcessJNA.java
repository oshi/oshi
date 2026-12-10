/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import org.jspecify.annotations.Nullable;

import com.sun.jna.Pointer;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_process_t;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatProcess;
import oshi.driver.unix.aix.perfstat.PerfstatBuffer.Filled;
import oshi.jna.platform.unix.AixPerfstat;

/**
 * Utility to query performance stats for processes
 */
@ThreadSafe
public final class PerfstatProcessJNA {

    private static final AixPerfstat PERF = AixPerfstat.INSTANCE;

    /** The {@code perfstat_process_t} layout JNA computes, and the offsets of the fields OSHI reads. */
    private static final class Layout extends perfstat_process_t {
        private static final Layout LAYOUT = new Layout();
        static final int STRUCT_SIZE = LAYOUT.size();
        static final int PID_OFFSET = LAYOUT.fieldOffset("pid");
        static final int NUM_THREADS_OFFSET = LAYOUT.fieldOffset("num_threads");
        static final int PROC_REAL_MEM_DATA_OFFSET = LAYOUT.fieldOffset("proc_real_mem_data");
        static final int PROC_REAL_MEM_TEXT_OFFSET = LAYOUT.fieldOffset("proc_real_mem_text");
        static final int REAL_INUSE_OFFSET = LAYOUT.fieldOffset("real_inuse");
        static final int UCPU_TIME_OFFSET = LAYOUT.fieldOffset("ucpu_time");
        static final int SCPU_TIME_OFFSET = LAYOUT.fieldOffset("scpu_time");
    }

    private PerfstatProcessJNA() {
    }

    /** Minimum slack added to the perfstat_process count to absorb new processes between count and fill calls. */
    private static final int MIN_PROC_COUNT_PAD = 64;

    /** Slack is at least one count in this many, so the headroom does not thin out on large systems. */
    private static final int PROC_COUNT_PAD_DIVISOR = 10;

    /** Bound on re-counting when the padded buffer still filled exactly. */
    private static final int MAX_BUFFER_RETRIES = 3;

    /**
     * Returns the array size to allocate for a reported process count.
     * <p>
     * The slack absorbs processes spawned between the count and fill calls, which tracks the system's spawn rate rather
     * than its process count — and the two pull in opposite directions. A small, busy host churns faster than a
     * proportional pad would cover, so a fixed floor carries that case; a large host makes that same floor thin, so a
     * proportional term carries that one. Take whichever is larger.
     *
     * @param count the process count perfstat reported
     * @return the number of entries to allocate
     */
    private static int paddedSize(int count) {
        return count + Math.max(MIN_PROC_COUNT_PAD, count / PROC_COUNT_PAD_DIVISOR);
    }

    /**
     * Queries perfstat_process for per-process usage statistics.
     * <p>
     * The two-call pattern (count then fill) leaves a window in which a process can spawn between the calls. perfstat
     * returns its array sorted by pid; if we allocate exactly {@code count} entries and a new process appears, the
     * highest-pid process (often us, the JVM) gets cut off the tail — observed on a busy shared build host as
     * {@code getProcess(getProcessId())} returning null.
     * <p>
     * The allocation is padded by {@link #paddedSize(int)} to absorb ordinary churn, but padding alone is a guess: a
     * return equal to the allocation means the buffer filled exactly and the tail may have been dropped, so re-count
     * and retry up to {@value #MAX_BUFFER_RETRIES} times. After that the result is returned as-is, which is still
     * better than discarding it.
     *
     * @return an array of usage statistics
     */
    public static AixPerfstatProcess[] queryProcesses() {
        // With null, null, ..., 0, returns total # of elements
        int procCount = PERF.perfstat_process(null, null, Layout.STRUCT_SIZE, 0);
        // Bounded by the retry check below, not here: the only path back to the top is its continue, which
        // requires attempt < MAX_BUFFER_RETRIES. Do not hoist that bound into this guard -- arriving here with
        // attempt == MAX_BUFFER_RETRIES must fall through to the mapping below, not exit and discard a buffer
        // that was read successfully.
        for (int attempt = 0; procCount > 0; attempt++) {
            int padded = paddedSize(procCount);
            Filled filled = PerfstatBuffer.fill(PERF::perfstat_process, Layout.STRUCT_SIZE, PerfstatBuffer.firstName(),
                    padded);
            if (filled == null) {
                break;
            }
            if (filled.count() == padded && attempt < MAX_BUFFER_RETRIES) {
                // The buffer was filled exactly, so processes beyond it may have been dropped. Re-count and retry
                // rather than return a list that is silently missing its tail. If the re-count itself fails there is
                // nothing better to try, so keep the full buffer already read rather than discarding it for an empty
                // result.
                int recount = PERF.perfstat_process(null, null, Layout.STRUCT_SIZE, 0);
                if (recount > 0) {
                    procCount = recount;
                    continue;
                }
            }
            AixPerfstatProcess[] result = new AixPerfstatProcess[filled.count()];
            for (int i = 0; i < filled.count(); i++) {
                result[i] = toCarrier(filled.buffer(), (long) i * Layout.STRUCT_SIZE);
            }
            return result;
        }
        return new AixPerfstatProcess[0];
    }

    /**
     * Queries perfstat_process for one process, named by its ID.
     *
     * @param pid the process ID
     * @return its usage statistics, or {@code null} if there is no such process
     */
    public static @Nullable AixPerfstatProcess queryProcess(int pid) {
        // Starting at the named process, perfstat returns it, or nothing if there is no such process
        Filled filled = PerfstatBuffer.fill(PERF::perfstat_process, Layout.STRUCT_SIZE,
                PerfstatBuffer.name(Integer.toString(pid)), 1);
        if (filled != null && (int) filled.buffer().getLong(Layout.PID_OFFSET) == pid) {
            return toCarrier(filled.buffer(), 0L);
        }
        return null;
    }

    /**
     * Queries the number of processes perfstat_process reports, without reading their statistics.
     *
     * @return the number of processes, or 0 on error
     */
    public static int queryProcessCount() {
        return Math.max(0, PERF.perfstat_process(null, null, Layout.STRUCT_SIZE, 0));
    }

    private static AixPerfstatProcess toCarrier(Pointer buffer, long offset) {
        AixPerfstatProcess p = new AixPerfstatProcess();
        p.pid = buffer.getLong(offset + Layout.PID_OFFSET);
        p.num_threads = buffer.getLong(offset + Layout.NUM_THREADS_OFFSET);
        p.proc_real_mem_data = buffer.getLong(offset + Layout.PROC_REAL_MEM_DATA_OFFSET);
        p.proc_real_mem_text = buffer.getLong(offset + Layout.PROC_REAL_MEM_TEXT_OFFSET);
        p.real_inuse = buffer.getLong(offset + Layout.REAL_INUSE_OFFSET);
        p.ucpu_time = buffer.getDouble(offset + Layout.UCPU_TIME_OFFSET);
        p.scpu_time = buffer.getDouble(offset + Layout.SCPU_TIME_OFFSET);
        return p;
    }
}
