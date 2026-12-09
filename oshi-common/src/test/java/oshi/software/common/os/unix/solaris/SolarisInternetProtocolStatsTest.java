/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.software.os.InternetProtocolStats.TcpStats;
import oshi.software.os.InternetProtocolStats.UdpStats;

class SolarisInternetProtocolStatsTest {

    @Test
    void testParseTcpStats() {
        // netstat -s -P tcp output: two stats per line separated by spaces
        List<String> netstat = """
                tcpCurrEstab =    42   tcpActiveOpens =  1000
                tcpPassiveOpens = 500   tcpAttemptFails =   10
                tcpEstabResets =    5   tcpOutSegs    = 50000
                tcpInSegs     = 60000   tcpRetransSegs =   200
                tcpInErrs     =     3   tcpOutRsts    =    15
                """.lines().toList();
        TcpStats stats = SolarisInternetProtocolStats.parseTcpStats(netstat);
        assertThat(stats.getConnectionsEstablished(), is(42L));
        assertThat(stats.getConnectionsActive(), is(1000L));
        assertThat(stats.getConnectionsPassive(), is(500L));
        assertThat(stats.getConnectionFailures(), is(10L));
        assertThat(stats.getConnectionsReset(), is(5L));
        assertThat(stats.getSegmentsSent(), is(50000L));
        assertThat(stats.getSegmentsReceived(), is(60000L));
        assertThat(stats.getSegmentsRetransmitted(), is(200L));
        assertThat(stats.getInErrors(), is(3L));
        assertThat(stats.getOutResets(), is(15L));
    }

    @Test
    void testParseTcpStatsMixedPrefix() {
        // Real netstat output: tcpInErrs is paired with a non-tcp stat (from IP section),
        // so splitOnPrefix finds only one "tcp" occurrence and the remainder contains "="
        List<String> netstat = List.of(//
                "tcpCurrEstab =    10   tcpActiveOpens =   100", //
                "tcpInErrs    =     7   udpNoPorts    =    99");
        TcpStats stats = SolarisInternetProtocolStats.parseTcpStats(netstat);
        assertThat(stats.getConnectionsEstablished(), is(10L));
        assertThat(stats.getConnectionsActive(), is(100L));
        // tcpInErrs uses getFirstIntValue so it extracts 7 even with trailing "udpNoPorts = 99"
        assertThat(stats.getInErrors(), is(7L));
    }

    @Test
    void testParseTcpStatsEmpty() {
        TcpStats stats = SolarisInternetProtocolStats.parseTcpStats(Collections.emptyList());
        assertThat(stats.getConnectionsEstablished(), is(0L));
        assertThat(stats.getSegmentsSent(), is(0L));
    }

    @Test
    void testParseUdpStats() {
        List<String> netstat = List.of(//
                "udpOutDatagrams = 10000   udpInDatagrams = 20000", //
                "udpNoPorts      =   100   udpInErrors    =    50");
        UdpStats stats = SolarisInternetProtocolStats.parseUdpStats(netstat);
        assertThat(stats.getDatagramsSent(), is(10000L));
        assertThat(stats.getDatagramsReceived(), is(20000L));
        assertThat(stats.getDatagramsNoPort(), is(100L));
        assertThat(stats.getDatagramsReceivedErrors(), is(50L));
    }

    @Test
    void testParseFullNetstat() {
        // netstat -s on Solaris 11.4 SPARC, trimmed to the sections up to IPv4. The TCP and UDP counters are spread
        // over their own sections and the IP one, and each name appears once
        List<String> netstat = """
                RAWIP\trawipInDatagrams    =     0\trawipInErrors       =     0
                \trawipInCksumErrs    =     0\trawipOutDatagrams   =    11
                \trawipOutErrors      =     0

                UDP\tudpInDatagrams      =842723\tudpInErrors         =     4
                \tudpOutDatagrams     =852857\tudpOutErrors        =    19

                TCP\ttcpRtoAlgorithm     =     4\ttcpRtoMin           =   200
                \ttcpRtoMax           = 60000\ttcpMaxConn          =    -1
                \ttcpActiveOpens      =  8933\ttcpPassiveOpens     =201105
                \ttcpAttemptFails     =  1112\ttcpEstabResets      =  5278
                \ttcpCurrEstab        =     2\ttcpOutSegs          =32431389
                \ttcpOutDataSegs      =23285577\ttcpOutDataBytes     =2603046121
                \ttcpRetransSegs      = 49251\ttcpRetransBytes     =25286596
                \ttcpOutRsts          = 31823\ttcpOutFastRetrans   =    33
                \ttcpInSegs           =44689745
                \ttcpHalfOpenDrop     =     0\ttcpOutSackRetrans   =  9918

                IPv4\tipForwarding        =     2\tipDefaultTTL        =   255
                \tipInReceives        =20277620\tipInHdrErrors       =     0
                \ttcpInErrs           =    12\tudpNoPorts          =  8869
                \tudpInCksumErrs      =     0\tudpInOverflows      =     0
                """.lines().toList();
        TcpStats tcp = SolarisInternetProtocolStats.parseTcpStats(netstat);
        assertThat(tcp.getConnectionsEstablished(), is(2L));
        assertThat(tcp.getConnectionsActive(), is(8933L));
        assertThat(tcp.getConnectionsPassive(), is(201105L));
        assertThat(tcp.getConnectionFailures(), is(1112L));
        assertThat(tcp.getConnectionsReset(), is(5278L));
        assertThat(tcp.getSegmentsSent(), is(32431389L));
        assertThat(tcp.getSegmentsReceived(), is(44689745L));
        assertThat(tcp.getSegmentsRetransmitted(), is(49251L));
        assertThat(tcp.getInErrors(), is(12L));
        assertThat(tcp.getOutResets(), is(31823L));
        UdpStats udp = SolarisInternetProtocolStats.parseUdpStats(netstat);
        assertThat(udp.getDatagramsSent(), is(852857L));
        assertThat(udp.getDatagramsReceived(), is(842723L));
        assertThat(udp.getDatagramsNoPort(), is(8869L));
        assertThat(udp.getDatagramsReceivedErrors(), is(4L));
    }

    @Test
    void testParseUdpStatsEmpty() {
        UdpStats stats = SolarisInternetProtocolStats.parseUdpStats(Collections.emptyList());
        assertThat(stats.getDatagramsSent(), is(0L));
        assertThat(stats.getDatagramsReceived(), is(0L));
    }

    @Test
    void testFirstLong() {
        assertThat(SolarisInternetProtocolStats.firstLong(" 4294967296\tudpNoPorts          =  8869"), is(4294967296L));
        assertThat(SolarisInternetProtocolStats.firstLong("=  8869"), is(0L));
        assertThat(SolarisInternetProtocolStats.firstLong("   "), is(0L));
    }

    @Test
    void testSplitOnPrefix() {
        String[] result = SolarisInternetProtocolStats.splitOnPrefix("tcpFoo = 1   tcpBar = 2", "tcp");
        assertThat(result[0], is("tcpFoo = 1"));
        assertThat(result[1], is("tcpBar = 2"));
    }

    @Test
    void testSplitOnPrefixSingleStat() {
        String[] result = SolarisInternetProtocolStats.splitOnPrefix("tcpFoo = 1", "tcp");
        assertThat(result[0], is("tcpFoo = 1"));
        assertThat(result[1], is(nullValue()));
    }

    @Test
    void testSplitOnPrefixNoMatch() {
        String[] result = SolarisInternetProtocolStats.splitOnPrefix("some random line", "tcp");
        assertThat(result[0], is(nullValue()));
        assertThat(result[1], is(nullValue()));
    }
}
