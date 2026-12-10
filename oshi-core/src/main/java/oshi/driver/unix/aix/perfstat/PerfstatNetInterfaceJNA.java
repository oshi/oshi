/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import com.sun.jna.Memory;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_netinterface_t;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatNetInterface;
import oshi.driver.unix.aix.perfstat.PerfstatBuffer.Filled;
import oshi.jna.platform.unix.AixPerfstat;

/**
 * Utility to query performance stats for network interfaces
 */
@ThreadSafe
public final class PerfstatNetInterfaceJNA {

    /** The {@code perfstat_netinterface_t} layout JNA computes, and the offsets of the fields OSHI reads. */
    private static final class Layout extends perfstat_netinterface_t {
        private static final Layout LAYOUT = new Layout();
        static final int SIZE = LAYOUT.size();
        static final int NAME = LAYOUT.fieldOffset("name");
        static final int NAME_LENGTH = LAYOUT.name.length;
        static final int TYPE = LAYOUT.fieldOffset("type");
        static final int IPACKETS = LAYOUT.fieldOffset("ipackets");
        static final int IBYTES = LAYOUT.fieldOffset("ibytes");
        static final int IERRORS = LAYOUT.fieldOffset("ierrors");
        static final int OPACKETS = LAYOUT.fieldOffset("opackets");
        static final int OBYTES = LAYOUT.fieldOffset("obytes");
        static final int OERRORS = LAYOUT.fieldOffset("oerrors");
        static final int COLLISIONS = LAYOUT.fieldOffset("collisions");
        static final int BITRATE = LAYOUT.fieldOffset("bitrate");
        static final int IF_IQDROPS = LAYOUT.fieldOffset("if_iqdrops");
    }

    private PerfstatNetInterfaceJNA() {
    }

    /**
     * Queries perfstat_netinterface for per-netinterface usage statistics
     *
     * @return an array of usage statistics
     */
    public static AixPerfstatNetInterface[] queryNetInterfaces() {
        Filled filled = PerfstatBuffer.queryAll(AixPerfstat.INSTANCE::perfstat_netinterface, Layout.SIZE);
        if (filled == null) {
            return new AixPerfstatNetInterface[0];
        }
        Memory buf = filled.buffer();
        AixPerfstatNetInterface[] result = new AixPerfstatNetInterface[filled.count()];
        for (int i = 0; i < filled.count(); i++) {
            long off = (long) i * Layout.SIZE;
            AixPerfstatNetInterface n = new AixPerfstatNetInterface();
            n.name = PerfstatBuffer.string(buf, off + Layout.NAME, Layout.NAME_LENGTH);
            n.type = buf.getByte(off + Layout.TYPE);
            n.ipackets = buf.getLong(off + Layout.IPACKETS);
            n.ibytes = buf.getLong(off + Layout.IBYTES);
            n.ierrors = buf.getLong(off + Layout.IERRORS);
            n.opackets = buf.getLong(off + Layout.OPACKETS);
            n.obytes = buf.getLong(off + Layout.OBYTES);
            n.oerrors = buf.getLong(off + Layout.OERRORS);
            n.collisions = buf.getLong(off + Layout.COLLISIONS);
            n.bitrate = buf.getLong(off + Layout.BITRATE);
            n.if_iqdrops = buf.getLong(off + Layout.IF_IQDROPS);
            result[i] = n;
        }
        return result;
    }
}
