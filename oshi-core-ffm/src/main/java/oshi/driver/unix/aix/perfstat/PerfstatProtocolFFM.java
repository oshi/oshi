/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import static oshi.ffm.platform.unix.aix.PerfstatFunctions.PERFSTAT_ID_T_SIZE;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.PERFSTAT_PROTOCOL_T_SIZE;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.perfstat_protocol;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoName;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpAccepted;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpDropped;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpEstablished;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpIerrors;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpInitiated;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpIpackets;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoTcpOpackets;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoUdpIpackets;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoUdpNoSocket;
import static oshi.ffm.platform.unix.aix.PerfstatFunctions.protoUdpOpackets;

import java.lang.foreign.MemorySegment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatProtocol;
import oshi.ffm.ForeignFunctions;
import oshi.util.LogLevel;

/**
 * FFM-backed driver for {@code perfstat_protocol}, mirroring {@code oshi.driver.unix.aix.perfstat.PerfstatProtocolJNA}.
 * Only the TCP and UDP variants of the union are read — OSHI doesn't consume the other protocols.
 */
@ThreadSafe
public final class PerfstatProtocolFFM {

    private static final Logger LOG = LoggerFactory.getLogger(PerfstatProtocolFFM.class);

    private PerfstatProtocolFFM() {
    }

    /**
     * Queries {@code perfstat_protocol} for all protocols.
     *
     * @return one {@link AixPerfstatProtocol} per entry, or an empty array on error
     */
    public static AixPerfstatProtocol[] queryProtocols() {
        return ForeignFunctions.callInArenaOrDefault(arena -> {
            int count = perfstat_protocol(MemorySegment.NULL, MemorySegment.NULL, PERFSTAT_PROTOCOL_T_SIZE, 0);
            if (count <= 0) {
                return new AixPerfstatProtocol[0];
            }
            MemorySegment buf = arena.allocate((long) PERFSTAT_PROTOCOL_T_SIZE * count);
            MemorySegment firstName = arena.allocate(PERFSTAT_ID_T_SIZE);
            int ret = perfstat_protocol(firstName, buf, PERFSTAT_PROTOCOL_T_SIZE, count);
            if (ret <= 0) {
                return new AixPerfstatProtocol[0];
            }
            AixPerfstatProtocol[] result = new AixPerfstatProtocol[ret];
            for (int i = 0; i < ret; i++) {
                long off = (long) i * PERFSTAT_PROTOCOL_T_SIZE;
                AixPerfstatProtocol p = new AixPerfstatProtocol();
                p.name = protoName(buf, off);
                if ("tcp".equals(p.name)) {
                    p.tcpIpackets = protoTcpIpackets(buf, off);
                    p.tcpIerrors = protoTcpIerrors(buf, off);
                    p.tcpOpackets = protoTcpOpackets(buf, off);
                    p.tcpInitiated = protoTcpInitiated(buf, off);
                    p.tcpAccepted = protoTcpAccepted(buf, off);
                    p.tcpEstablished = protoTcpEstablished(buf, off);
                    p.tcpDropped = protoTcpDropped(buf, off);
                } else if ("udp".equals(p.name)) {
                    p.udpIpackets = protoUdpIpackets(buf, off);
                    p.udpOpackets = protoUdpOpackets(buf, off);
                    p.udpNoSocket = protoUdpNoSocket(buf, off);
                }
                result[i] = p;
            }
            return result;
        }, LOG, LogLevel.TRACE, "Failed to query protocol statistics", new AixPerfstatProtocol[0]);
    }
}
