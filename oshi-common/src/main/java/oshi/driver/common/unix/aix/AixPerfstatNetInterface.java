/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.aix;

import oshi.annotation.concurrent.NotThreadSafe;

/**
 * Backend-neutral carrier for the {@code perfstat_netinterface_t} fields OSHI consumes. Populated by the JNA and FFM
 * {@code PerfstatNetInterface} drivers so the AIX {@code NetworkIF} logic can be shared.
 */
@NotThreadSafe
public final class AixPerfstatNetInterface {
    /** Interface name. */
    public String name = "";
    /** Interface type, an IANA ifType from {@code <net/if_types.h>}, as an unsigned char. */
    public byte type;
    /** Packets received. */
    public long ipackets;
    /** Bytes received. */
    public long ibytes;
    /** Input errors. */
    public long ierrors;
    /** Packets sent. */
    public long opackets;
    /** Bytes sent. */
    public long obytes;
    /** Output errors. */
    public long oerrors;
    /** Collisions. */
    public long collisions;
    /** Speed, in bits per second. */
    public long bitrate;
    /** Packets dropped on input. */
    public long if_iqdrops;
}
