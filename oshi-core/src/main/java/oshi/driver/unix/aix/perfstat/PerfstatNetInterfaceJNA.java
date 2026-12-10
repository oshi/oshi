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
        static final int STRUCT_SIZE = LAYOUT.size();
        static final int NAME_OFFSET = LAYOUT.fieldOffset("name");
        static final int NAME_LENGTH = LAYOUT.name.length;
        static final int TYPE_OFFSET = LAYOUT.fieldOffset("type");
        static final int IPACKETS_OFFSET = LAYOUT.fieldOffset("ipackets");
        static final int IBYTES_OFFSET = LAYOUT.fieldOffset("ibytes");
        static final int IERRORS_OFFSET = LAYOUT.fieldOffset("ierrors");
        static final int OPACKETS_OFFSET = LAYOUT.fieldOffset("opackets");
        static final int OBYTES_OFFSET = LAYOUT.fieldOffset("obytes");
        static final int OERRORS_OFFSET = LAYOUT.fieldOffset("oerrors");
        static final int COLLISIONS_OFFSET = LAYOUT.fieldOffset("collisions");
        static final int BITRATE_OFFSET = LAYOUT.fieldOffset("bitrate");
        static final int IF_IQDROPS_OFFSET = LAYOUT.fieldOffset("if_iqdrops");
    }

    private PerfstatNetInterfaceJNA() {
    }

    /**
     * Queries perfstat_netinterface for per-netinterface usage statistics
     *
     * @return an array of usage statistics
     */
    public static AixPerfstatNetInterface[] queryNetInterfaces() {
        Filled filled = PerfstatBuffer.queryAll(AixPerfstat.INSTANCE::perfstat_netinterface, Layout.STRUCT_SIZE);
        if (filled == null) {
            return new AixPerfstatNetInterface[0];
        }
        Memory buf = filled.buffer();
        AixPerfstatNetInterface[] result = new AixPerfstatNetInterface[filled.count()];
        for (int i = 0; i < filled.count(); i++) {
            long off = (long) i * Layout.STRUCT_SIZE;
            AixPerfstatNetInterface n = new AixPerfstatNetInterface();
            n.name = PerfstatBuffer.string(buf, off + Layout.NAME_OFFSET, Layout.NAME_LENGTH);
            n.type = buf.getByte(off + Layout.TYPE_OFFSET);
            n.ipackets = buf.getLong(off + Layout.IPACKETS_OFFSET);
            n.ibytes = buf.getLong(off + Layout.IBYTES_OFFSET);
            n.ierrors = buf.getLong(off + Layout.IERRORS_OFFSET);
            n.opackets = buf.getLong(off + Layout.OPACKETS_OFFSET);
            n.obytes = buf.getLong(off + Layout.OBYTES_OFFSET);
            n.oerrors = buf.getLong(off + Layout.OERRORS_OFFSET);
            n.collisions = buf.getLong(off + Layout.COLLISIONS_OFFSET);
            n.bitrate = buf.getLong(off + Layout.BITRATE_OFFSET);
            n.if_iqdrops = buf.getLong(off + Layout.IF_IQDROPS_OFFSET);
            result[i] = n;
        }
        return result;
    }
}
