/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.driver.common.mac.PcbList;
import oshi.software.os.InternetProtocolStats.IPConnection;
import oshi.software.os.InternetProtocolStats.TcpState;
import oshi.software.os.InternetProtocolStats.TcpStats;

class MacInternetProtocolStatsTest {

    /**
     * Counters read on macOS 26 by an unprivileged user, who sees zeros from {@code net.inet.tcp.stats} and so gets the
     * estimate from the IP and UDP totals. netstat printed them as 258570565 "packets sent from this host", 220788136
     * "total packets received" and 220792384 "packets for this host" (delivered), with 6116717 UDP datagrams output and
     * 23153420 received.
     */
    private static class Unprivileged extends MacInternetProtocolStats {
        Unprivileged() {
            super(false);
        }

        @Override
        protected byte[] queryPcbList(String name) {
            return new byte[0];
        }

        @Override
        public List<IPConnection> getConnections() {
            return Collections.emptyList();
        }

        @Override
        protected BsdTcpstat queryTcpstat() {
            return new BsdTcpstat(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        @Override
        protected BsdUdpstat queryUdpstat() {
            return new BsdUdpstat(23_153_420, 0, 0, 0, 0, 0, 6_116_717, 0, 0);
        }

        @Override
        protected BsdIpstat queryIpstat() {
            return new BsdIpstat(220_788_136, 0, 0, 0, 0, 0, 258_570_565);
        }

        @Override
        protected BsdIp6stat queryIp6stat() {
            return new BsdIp6stat(0L, 0L);
        }
    }

    @Test
    void testTcpv4EstimateCountsOutboundAsSent() {
        TcpStats tcp = new Unprivileged().getTCPv4Stats();
        // IP packets generated here, less the UDP datagrams among them. Not the packets delivered to this host, which
        // are inbound
        assertThat(tcp.getSegmentsSent(), is(258_570_565L - 6_116_717L));
        assertThat(tcp.getSegmentsReceived(), is(220_788_136L - 23_153_420L));
    }

    @Test
    void testTcpv4EstimateOfInputErrorsIsNotNegative() {
        // One UDP datagram with a bad checksum, and no IP packet with an error, once gave 4294967295 TCP errors
        assertThat(inputErrors(0, 1), is(0L));
        assertThat(inputErrors(3, 7232), is(0L));
        assertThat(inputErrors(5, 5), is(0L));
        assertThat(inputErrors(5, 2), is(3L));
        // The counters are unsigned
        assertThat(inputErrors(-1, 1), is(4_294_967_294L));
        assertThat(inputErrors(1, -1), is(0L));
        // Their sum can pass 2^32
        assertThat(inputErrors(-1, 1, 1), is(4_294_967_295L));
    }

    private static long inputErrors(int ipBadsum, int udpBadsum) {
        return inputErrors(ipBadsum, 0, udpBadsum);
    }

    private static long inputErrors(int ipBadsum, int ipTooshort, int udpBadsum) {
        return new Unprivileged() {
            @Override
            protected BsdUdpstat queryUdpstat() {
                return new BsdUdpstat(0, 0, udpBadsum, 0, 0, 0, 0, 0, 0);
            }

            @Override
            protected BsdIpstat queryIpstat() {
                return new BsdIpstat(0, ipBadsum, ipTooshort, 0, 0, 0, 0);
            }
        }.getTCPv4Stats().getInErrors();
    }

    @Test
    void testEstablishedConnectionsAreCountedFromTheKernelTable() {
        MacInternetProtocolStats stats = new Unprivileged() {
            @Override
            protected byte[] queryPcbList(String name) {
                assertThat(name, is(PcbList.TCP_PCBLIST));
                // Three IPv4 (one of them on a dual-stack socket) and one IPv6 established, among other states
                return tcpTable(0x1, 4, 0x1, 4, 0x3, 4, 0x2, 4, 0x1, 1, 0x2, 1, 0x1, 10, 0x2, 5);
            }
        };
        assertThat(stats.getTCPv4Stats().getConnectionsEstablished(), is(3L));
        assertThat(stats.getTCPv6Stats().getConnectionsEstablished(), is(1L));
    }

    @Test
    void testNoEstablishedConnectionsWithoutTheKernelTableOrDescriptors() {
        assertThat(new Unprivileged().getTCPv4Stats().getConnectionsEstablished(), is(0L));
        assertThat(new Unprivileged().getTCPv6Stats().getConnectionsEstablished(), is(0L));
    }

    @Test
    void testEstablishedConnectionsAreCountedFromTheDescriptorsWhenTheKernelWithholdsTheTable() {
        // macOS 27 can give only the header and the trailer, or those and the records of our own sockets
        byte[] headerOnly = tcpTable();
        byte[] ownOnly = tcpTable(0x1, 4, 0x1, 4);
        for (byte[] table : new byte[][] { headerOnly, ownOnly }) {
            ByteBuffer.wrap(table).order(ByteOrder.nativeOrder()).putInt(4, 401);
        }
        // An empty table is one that could not be read
        for (byte[] table : new byte[][] { headerOnly, ownOnly, new byte[0] }) {
            MacInternetProtocolStats stats = new Unprivileged() {
                @Override
                protected byte[] queryPcbList(String name) {
                    return table;
                }

                @Override
                public List<IPConnection> getConnections() {
                    // The second is the first again, inherited by a child process
                    return Arrays.asList(connection("tcp4", 1, TcpState.ESTABLISHED, 1),
                            connection("tcp4", 1, TcpState.ESTABLISHED, 2),
                            connection("tcp46", 2, TcpState.ESTABLISHED, 1),
                            connection("tcp4", 3, TcpState.ESTABLISHED, 1), connection("tcp4", 0, TcpState.LISTEN, 1),
                            connection("tcp6", 1, TcpState.ESTABLISHED, 1), connection("udp4", 1, TcpState.NONE, 1));
                }
            };
            assertThat(stats.getTCPv4Stats().getConnectionsEstablished(), is(3L));
            assertThat(stats.getTCPv6Stats().getConnectionsEstablished(), is(1L));
        }
    }

    private static IPConnection connection(String type, int foreignPort, TcpState state, int pid) {
        return new IPConnection(type, new byte[4], 0, new byte[4], foreignPort, state, 0, 0, pid);
    }

    /**
     * Builds a {@code net.inet.tcp.pcblist64} table: a 24-byte {@code xinpgen}, a {@code struct xtcpcb64} for each
     * connection, and another {@code xinpgen}.
     *
     * @param vflagsAndStates the {@code inp_vflag} and {@code t_state} of each connection in turn
     */
    private static byte[] tcpTable(int... vflagsAndStates) {
        int recordSize = 472;
        int records = vflagsAndStates.length / 2;
        ByteBuffer b = ByteBuffer.allocate(24 + records * recordSize + 24).order(ByteOrder.nativeOrder());
        b.putInt(0, 24);
        for (int i = 0; i < records; i++) {
            int offset = 24 + i * recordSize;
            b.putInt(offset, recordSize);
            // inp_vflag is at 92 in the xinpcb64, which follows the 4-byte length
            b.put(offset + 96, (byte) vflagsAndStates[2 * i]);
            b.putInt(offset + 292, vflagsAndStates[2 * i + 1]);
        }
        b.putInt(24 + records * recordSize, 24);
        return b.array();
    }
}
