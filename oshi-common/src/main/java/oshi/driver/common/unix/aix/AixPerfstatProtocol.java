/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.aix;

import oshi.annotation.concurrent.NotThreadSafe;

/**
 * Backend-neutral carrier for the {@code perfstat_protocol_t} fields OSHI consumes. Populated by the JNA and FFM
 * {@code PerfstatProtocol} drivers so the AIX {@code InternetProtocolStats} logic can be shared. Only the TCP and UDP
 * members of the union are read.
 */
@NotThreadSafe
public final class AixPerfstatProtocol {
    /** Protocol name. */
    public String name = "";
    /** TCP packets received; set only for {@code tcp}. */
    public long tcpIpackets;
    /** TCP input errors; set only for {@code tcp}. */
    public long tcpIerrors;
    /** TCP packets sent; set only for {@code tcp}. */
    public long tcpOpackets;
    /** TCP connections initiated; set only for {@code tcp}. */
    public long tcpInitiated;
    /** TCP connections accepted; set only for {@code tcp}. */
    public long tcpAccepted;
    /** TCP connections established; set only for {@code tcp}. */
    public long tcpEstablished;
    /** TCP established connections dropped; set only for {@code tcp}. */
    public long tcpDropped;
    /** UDP packets received; set only for {@code udp}. */
    public long udpIpackets;
    /** UDP packets sent; set only for {@code udp}. */
    public long udpOpackets;
    /** UDP unicast datagrams with no socket on their port; set only for {@code udp}. */
    public long udpNoSocket;
}
