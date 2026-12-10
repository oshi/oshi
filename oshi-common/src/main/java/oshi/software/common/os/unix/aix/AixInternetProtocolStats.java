/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatProtocol;
import oshi.software.common.AbstractInternetProtocolStats;

/**
 * AIX InternetProtocolStats. The JNA and FFM backends supply the {@code perfstat_protocol} rows; reading the TCP and
 * UDP members from them is shared.
 */
@ThreadSafe
public final class AixInternetProtocolStats extends AbstractInternetProtocolStats {

    private final Supplier<AixPerfstatProtocol[]> ipstats;

    /**
     * Creates the statistics over a backend's {@code perfstat_protocol} reader.
     *
     * @param query reads the {@code perfstat_protocol} rows; memoized here
     */
    public AixInternetProtocolStats(Supplier<AixPerfstatProtocol[]> query) {
        this.ipstats = memoize(query, defaultExpiration());
    }

    @Override
    public TcpStats getTCPv4Stats() {
        AixPerfstatProtocol stat = queryProtocol("tcp");
        return stat == null ? new TcpStats(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L)
                : tcpStats(stat.tcpEstablished, stat.tcpInitiated, stat.tcpAccepted, stat.tcpDropped, stat.tcpOpackets,
                        stat.tcpIpackets, stat.tcpIerrors);
    }

    @Override
    public UdpStats getUDPv4Stats() {
        AixPerfstatProtocol stat = queryProtocol("udp");
        return stat == null ? new UdpStats(0L, 0L, 0L, 0L)
                : udpStats(stat.udpOpackets, stat.udpIpackets, stat.udpNoSocket);
    }

    private @Nullable AixPerfstatProtocol queryProtocol(String name) {
        for (AixPerfstatProtocol stat : ipstats.get()) {
            if (name.equals(stat.name)) {
                return stat;
            }
        }
        return null;
    }

    /**
     * Maps the TCP counters of {@code perfstat_protocol_t} onto {@link TcpStats}.
     * <p>
     * {@code perfstat} has no count of connections that failed before being established, nor of retransmitted segments,
     * so both are 0. Its {@code dropped}, the established connections dropped, is the reset count, which
     * {@code netstat -s} prints as the drops among connections closed. Its packets sent exclude retransmissions.
     *
     * @param established connections established
     * @param initiated   connections initiated, the active opens
     * @param accepted    connections accepted, the passive opens
     * @param dropped     established connections dropped
     * @param opackets    packets sent
     * @param ipackets    packets received
     * @param ierrors     input errors
     * @return the TCP statistics
     */
    static TcpStats tcpStats(long established, long initiated, long accepted, long dropped, long opackets,
            long ipackets, long ierrors) {
        return new TcpStats(established, initiated, accepted, 0L, dropped, opackets, ipackets, 0L, ierrors, 0L);
    }

    /**
     * Maps the UDP counters of {@code perfstat_protocol_t} onto {@link UdpStats}.
     * <p>
     * {@code perfstat}'s {@code ierrors} counts every datagram dropped on input, including those with no socket on
     * their port, and it keeps no count of the broadcast and multicast ones among them that would let the rest be
     * separated out. So the receive errors, which exclude datagrams with no application at their port, are 0. Its
     * {@code no_socket} counts only unicast datagrams with no socket.
     *
     * @param opackets packets sent
     * @param ipackets packets received
     * @param noSocket unicast datagrams with no socket on their port
     * @return the UDP statistics
     */
    static UdpStats udpStats(long opackets, long ipackets, long noSocket) {
        return new UdpStats(opackets, ipackets, noSocket, 0L);
    }
}
