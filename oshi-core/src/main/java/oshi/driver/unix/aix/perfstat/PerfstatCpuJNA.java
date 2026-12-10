/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import com.sun.jna.platform.unix.aix.Perfstat;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_cpu_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_cpu_total_t;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.unix.aix.perfstat.PerfstatBuffer.Filled;
import oshi.hardware.common.platform.unix.aix.AixCentralProcessor.CpuTickRow;
import oshi.jna.platform.unix.AixPerfstat;

/**
 * Utility to query performance stats for cpu
 */
@ThreadSafe
public final class PerfstatCpuJNA {

    private static final Perfstat PERF = Perfstat.INSTANCE;

    /** The {@code perfstat_cpu_t} layout JNA computes, and the offsets of the fields OSHI reads. */
    private static final class Layout extends perfstat_cpu_t {
        private static final Layout LAYOUT = new Layout();
        static final int STRUCT_SIZE = LAYOUT.size();
        static final int USER_OFFSET = LAYOUT.fieldOffset("user");
        static final int SYS_OFFSET = LAYOUT.fieldOffset("sys");
        static final int IDLE_OFFSET = LAYOUT.fieldOffset("idle");
        static final int WAIT_OFFSET = LAYOUT.fieldOffset("wait");
        static final int IDLE_STOLEN_PURR_OFFSET = LAYOUT.fieldOffset("idle_stolen_purr");
        static final int BUSY_STOLEN_PURR_OFFSET = LAYOUT.fieldOffset("busy_stolen_purr");
    }

    private PerfstatCpuJNA() {
    }

    /**
     * Queries perfstat_cpu_total for total CPU usage statistics
     *
     * @return usage statistics
     */
    public static perfstat_cpu_total_t queryCpuTotal() {
        perfstat_cpu_total_t cpu = new perfstat_cpu_total_t();
        int ret = PERF.perfstat_cpu_total(null, cpu, cpu.size(), 1);
        if (ret > 0) {
            return cpu;
        }
        return new perfstat_cpu_total_t();
    }

    /**
     * Queries perfstat_cpu for per-CPU tick counts
     *
     * @return one row per logical processor
     */
    public static CpuTickRow[] queryCpu() {
        Filled filled = PerfstatBuffer.queryAll(AixPerfstat.INSTANCE::perfstat_cpu, Layout.STRUCT_SIZE);
        if (filled == null) {
            return new CpuTickRow[0];
        }
        CpuTickRow[] rows = new CpuTickRow[filled.count()];
        for (int i = 0; i < filled.count(); i++) {
            long off = (long) i * Layout.STRUCT_SIZE;
            CpuTickRow row = new CpuTickRow();
            row.user = filled.buffer().getLong(off + Layout.USER_OFFSET);
            row.sys = filled.buffer().getLong(off + Layout.SYS_OFFSET);
            row.idle = filled.buffer().getLong(off + Layout.IDLE_OFFSET);
            row.wait = filled.buffer().getLong(off + Layout.WAIT_OFFSET);
            row.idle_stolen_purr = filled.buffer().getLong(off + Layout.IDLE_STOLEN_PURR_OFFSET);
            row.busy_stolen_purr = filled.buffer().getLong(off + Layout.BUSY_STOLEN_PURR_OFFSET);
            rows[i] = row;
        }
        return rows;
    }

    /**
     * Returns affinity mask from the number of CPU in the OS.
     *
     * @return affinity mask
     */
    public static long queryCpuAffinityMask() {
        int cpus = queryCpuTotal().ncpus;
        if (cpus < 63) {
            return (1L << cpus) - 1;
        }
        return cpus == 63 ? Long.MAX_VALUE : -1L;
    }
}
