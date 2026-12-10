/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import com.sun.jna.Memory;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t.AnonymousStructTCP;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t.AnonymousStructUDP;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatProtocol;
import oshi.driver.unix.aix.perfstat.PerfstatBuffer.Filled;
import oshi.jna.platform.unix.AixPerfstat;

/**
 * Utility to query performance stats for network protocols. Only the TCP and UDP members of the union are read.
 */
@ThreadSafe
public final class PerfstatProtocolJNA {

    /** The {@code perfstat_protocol_t} layout JNA computes, and the offsets of the fields OSHI reads. */
    private static final class Layout extends perfstat_protocol_t {
        private static final Layout LAYOUT = new Layout();
        static final int STRUCT_SIZE = LAYOUT.size();
        static final int NAME_OFFSET = LAYOUT.fieldOffset("name");
        static final int NAME_LENGTH = LAYOUT.name.length;
        // Every member of the union starts at its offset
        static final int U_OFFSET = LAYOUT.fieldOffset("u");
    }

    /** The TCP member's layout. */
    private static final class Tcp extends AnonymousStructTCP {
        private static final Tcp LAYOUT = new Tcp();
        static final int IPACKETS_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("ipackets");
        static final int IERRORS_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("ierrors");
        static final int OPACKETS_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("opackets");
        static final int INITIATED_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("initiated");
        static final int ACCEPTED_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("accepted");
        static final int ESTABLISHED_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("established");
        static final int DROPPED_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("dropped");
    }

    /** The UDP member's layout. */
    private static final class Udp extends AnonymousStructUDP {
        private static final Udp LAYOUT = new Udp();
        static final int IPACKETS_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("ipackets");
        static final int OPACKETS_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("opackets");
        static final int NO_SOCKET_OFFSET = Layout.U_OFFSET + LAYOUT.fieldOffset("no_socket");
    }

    private PerfstatProtocolJNA() {
    }

    /**
     * Queries perfstat_protocol for per-protocol usage statistics
     *
     * @return an array of usage statistics
     */
    public static AixPerfstatProtocol[] queryProtocols() {
        Filled filled = PerfstatBuffer.queryAll(AixPerfstat.INSTANCE::perfstat_protocol, Layout.STRUCT_SIZE);
        if (filled == null) {
            return new AixPerfstatProtocol[0];
        }
        Memory buf = filled.buffer();
        AixPerfstatProtocol[] result = new AixPerfstatProtocol[filled.count()];
        for (int i = 0; i < filled.count(); i++) {
            long off = (long) i * Layout.STRUCT_SIZE;
            AixPerfstatProtocol p = new AixPerfstatProtocol();
            p.name = PerfstatBuffer.string(buf, off + Layout.NAME_OFFSET, Layout.NAME_LENGTH);
            if ("tcp".equals(p.name)) {
                p.tcpIpackets = buf.getLong(off + Tcp.IPACKETS_OFFSET);
                p.tcpIerrors = buf.getLong(off + Tcp.IERRORS_OFFSET);
                p.tcpOpackets = buf.getLong(off + Tcp.OPACKETS_OFFSET);
                p.tcpInitiated = buf.getLong(off + Tcp.INITIATED_OFFSET);
                p.tcpAccepted = buf.getLong(off + Tcp.ACCEPTED_OFFSET);
                p.tcpEstablished = buf.getLong(off + Tcp.ESTABLISHED_OFFSET);
                p.tcpDropped = buf.getLong(off + Tcp.DROPPED_OFFSET);
            } else if ("udp".equals(p.name)) {
                p.udpIpackets = buf.getLong(off + Udp.IPACKETS_OFFSET);
                p.udpOpackets = buf.getLong(off + Udp.OPACKETS_OFFSET);
                p.udpNoSocket = buf.getLong(off + Udp.NO_SOCKET_OFFSET);
            }
            result[i] = p;
        }
        return result;
    }
}
