/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import com.sun.jna.Memory;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_disk_t;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatDisk;
import oshi.driver.unix.aix.perfstat.PerfstatBuffer.Filled;
import oshi.jna.platform.unix.AixPerfstat;

/**
 * Utility to query performance stats for disk_stats
 */
@ThreadSafe
public final class PerfstatDiskJNA {

    /** The {@code perfstat_disk_t} layout JNA computes, and the offsets of the fields OSHI reads. */
    private static final class Layout extends perfstat_disk_t {
        private static final Layout LAYOUT = new Layout();
        static final int STRUCT_SIZE = LAYOUT.size();
        static final int NAME_OFFSET = LAYOUT.fieldOffset("name");
        static final int NAME_LENGTH = LAYOUT.name.length;
        static final int DESCRIPTION_OFFSET = LAYOUT.fieldOffset("description");
        static final int DESCRIPTION_LENGTH = LAYOUT.description.length;
        static final int SIZE_MB = LAYOUT.fieldOffset("size");
        static final int BSIZE_OFFSET = LAYOUT.fieldOffset("bsize");
        static final int XFERS_OFFSET = LAYOUT.fieldOffset("xfers");
        static final int WBLKS_OFFSET = LAYOUT.fieldOffset("wblks");
        static final int RBLKS_OFFSET = LAYOUT.fieldOffset("rblks");
        static final int QDEPTH_OFFSET = LAYOUT.fieldOffset("qdepth");
        static final int TIME_OFFSET = LAYOUT.fieldOffset("time");
    }

    private PerfstatDiskJNA() {
    }

    /**
     * Queries perfstat_disk for per-disk usage statistics
     *
     * @return an array of usage statistics
     */
    public static AixPerfstatDisk[] queryDiskStats() {
        Filled filled = PerfstatBuffer.queryAll(AixPerfstat.INSTANCE::perfstat_disk, Layout.STRUCT_SIZE);
        if (filled == null) {
            return new AixPerfstatDisk[0];
        }
        Memory buf = filled.buffer();
        AixPerfstatDisk[] result = new AixPerfstatDisk[filled.count()];
        for (int i = 0; i < filled.count(); i++) {
            long off = (long) i * Layout.STRUCT_SIZE;
            AixPerfstatDisk d = new AixPerfstatDisk();
            d.name = PerfstatBuffer.string(buf, off + Layout.NAME_OFFSET, Layout.NAME_LENGTH);
            d.description = PerfstatBuffer.string(buf, off + Layout.DESCRIPTION_OFFSET, Layout.DESCRIPTION_LENGTH);
            d.size = buf.getLong(off + Layout.SIZE_MB);
            d.bsize = buf.getLong(off + Layout.BSIZE_OFFSET);
            d.xfers = buf.getLong(off + Layout.XFERS_OFFSET);
            d.wblks = buf.getLong(off + Layout.WBLKS_OFFSET);
            d.rblks = buf.getLong(off + Layout.RBLKS_OFFSET);
            d.qdepth = buf.getLong(off + Layout.QDEPTH_OFFSET);
            d.time = buf.getLong(off + Layout.TIME_OFFSET);
            result[i] = d;
        }
        return result;
    }
}
