/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.aix;

import oshi.annotation.concurrent.NotThreadSafe;

/**
 * Backend-neutral carrier for the {@code perfstat_disk_t} fields OSHI consumes. Populated by the JNA and FFM
 * {@code PerfstatDisk} drivers so the AIX {@code HWDiskStore} logic can be shared.
 */
@NotThreadSafe
public final class AixPerfstatDisk {
    /** Disk name. */
    public String name = "";
    /** Disk description. */
    public String description = "";
    /** Size, in megabytes. */
    public long size;
    /** Block size, in bytes. */
    public long bsize;
    /** Number of transfers. */
    public long xfers;
    /** Blocks written. */
    public long wblks;
    /** Blocks read. */
    public long rblks;
    /** Queue depth. */
    public long qdepth;
    /** Time the disk was active. */
    public long time;
}
