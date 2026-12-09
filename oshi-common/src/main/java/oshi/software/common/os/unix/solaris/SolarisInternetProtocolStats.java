/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.solaris;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.List;
import java.util.function.Supplier;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.AbstractInternetProtocolStats;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.driver.unix.NetStat;

/**
 * Internet Protocol Stats implementation
 */
@ThreadSafe
public class SolarisInternetProtocolStats extends AbstractInternetProtocolStats {

    // netstat -s prints every protocol. Solaris puts some TCP and UDP counters in the IP section, which is why each
    // protocol's statistics also need it; one run carries all of them, with each name once. getInternetProtocolStats()
    // returns a new instance each call, so this is static
    private static final Supplier<List<String>> NETSTAT_S = memoize(() -> ExecutingCommand.runNative("netstat -s"),
            defaultExpiration());

    @Override
    public TcpStats getTCPv4Stats() {
        return getTcpStats();
    }

    @Override
    public UdpStats getUDPv4Stats() {
        return getUdpStats();
    }

    @Override
    public List<IPConnection> getConnections() {
        return NetStat.querySolarisNetstat();
    }

    private static TcpStats getTcpStats() {
        return parseTcpStats(NETSTAT_S.get());
    }

    private static UdpStats getUdpStats() {
        return parseUdpStats(NETSTAT_S.get());
    }

    /**
     * Parses {@code netstat -s} output into TCP statistics. Most are in the TCP section; {@code tcpInErrs} is in the IP
     * section.
     *
     * @param netstat the lines of {@code netstat -s}
     * @return a {@link TcpStats} object with the parsed values
     */
    static TcpStats parseTcpStats(List<String> netstat) {
        long connectionsEstablished = 0;
        long connectionsActive = 0;
        long connectionsPassive = 0;
        long connectionFailures = 0;
        long connectionsReset = 0;
        long segmentsSent = 0;
        long segmentsReceived = 0;
        long segmentsRetransmitted = 0;
        long inErrors = 0;
        long outResets = 0;
        for (String s : netstat) {
            // Two stats per line. Split the strings by index of "tcp"
            String[] stats = splitOnPrefix(s, "tcp");
            // Now of form tcpXX = 123
            for (String stat : stats) {
                if (stat != null) {
                    String[] split = stat.split("=", 2);
                    if (split.length == 2) {
                        switch (split[0].trim()) {
                            case "tcpCurrEstab":
                                connectionsEstablished = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpActiveOpens":
                                connectionsActive = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpPassiveOpens":
                                connectionsPassive = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpAttemptFails":
                                connectionFailures = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpEstabResets":
                                connectionsReset = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpOutSegs":
                                segmentsSent = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpInSegs":
                                segmentsReceived = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpRetransSegs":
                                segmentsRetransmitted = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "tcpInErrs":
                                // In the IP section, paired with udpNoPorts, which has no tcp prefix to split on
                                inErrors = ParseUtil.getFirstIntValue(split[1].trim());
                                break;
                            case "tcpOutRsts":
                                outResets = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            default:
                                break;
                        }
                    }
                }
            }
        }
        return new TcpStats(connectionsEstablished, connectionsActive, connectionsPassive, connectionFailures,
                connectionsReset, segmentsSent, segmentsReceived, segmentsRetransmitted, inErrors, outResets);
    }

    /**
     * Parses {@code netstat -s} output into UDP statistics. Most are in the UDP section; {@code udpNoPorts} is in the
     * IP section.
     *
     * @param netstat the lines of {@code netstat -s}
     * @return a {@link UdpStats} object with the parsed values
     */
    static UdpStats parseUdpStats(List<String> netstat) {
        long datagramsSent = 0;
        long datagramsReceived = 0;
        long datagramsNoPort = 0;
        long datagramsReceivedErrors = 0;
        for (String s : netstat) {
            // Two stats per line. Split the strings by index of "udp"
            String[] stats = splitOnPrefix(s, "udp");
            // Now of form udpXX = 123
            for (String stat : stats) {
                if (stat != null) {
                    String[] split = stat.split("=", 2);
                    if (split.length == 2) {
                        switch (split[0].trim()) {
                            case "udpOutDatagrams":
                                datagramsSent = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "udpInDatagrams":
                                datagramsReceived = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "udpNoPorts":
                                datagramsNoPort = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            case "udpInErrors":
                                datagramsReceivedErrors = ParseUtil.parseLongOrDefault(split[1].trim(), 0L);
                                break;
                            default:
                                break;
                        }
                    }
                }
            }
        }
        return new UdpStats(datagramsSent, datagramsReceived, datagramsNoPort, datagramsReceivedErrors);
    }

    /**
     * Splits a line on a given prefix, yielding up to two stat fragments. Each line may contain two stat entries
     * separated by the prefix (e.g., {@code "tcpFoo = 1   tcpBar = 2"}).
     *
     * @param s      the line to split
     * @param prefix the stat name prefix (e.g., {@code "tcp"} or {@code "udp"})
     * @return a two-element array where each element is a stat fragment or {@code null}
     */
    static String[] splitOnPrefix(String s, String prefix) {
        String[] stats = new String[2];
        int first = s.indexOf(prefix);
        if (first >= 0) {
            int second = s.indexOf(prefix, first + 1);
            if (second >= 0) {
                stats[0] = s.substring(first, second).trim();
                stats[1] = s.substring(second).trim();
            } else {
                stats[0] = s.substring(first).trim();
            }
        }
        return stats;
    }
}
