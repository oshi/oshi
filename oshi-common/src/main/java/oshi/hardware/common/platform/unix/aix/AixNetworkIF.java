/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.aix;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.List;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.aix.AixPerfstatNetInterface;
import oshi.hardware.NetworkIF;
import oshi.hardware.common.AbstractNetworkIF;

/**
 * AIX NetworkIF. The JNA and FFM backends supply the {@code perfstat_netinterface} rows; reading an interface's
 * counters from them is shared.
 */
@ThreadSafe
public final class AixNetworkIF extends AbstractNetworkIF {

    private final Supplier<AixPerfstatNetInterface[]> netstats;

    private volatile int ifType;
    private volatile IfOperStatus ifOperStatus = IfOperStatus.UNKNOWN;

    private AixNetworkIF(NetworkInterface netint, Supplier<AixPerfstatNetInterface[]> netstats)
            throws InstantiationException {
        super(netint);
        this.netstats = netstats;
        updateAttributes();
    }

    /**
     * Gets all network interfaces on this machine.
     *
     * @param includeLocalInterfaces include local interfaces in the result
     * @param query                  reads the {@code perfstat_netinterface} rows; memoized here and shared by every
     *                               interface in the list
     * @return a list of {@link NetworkIF} objects
     */
    public static List<NetworkIF> getNetworks(boolean includeLocalInterfaces,
            Supplier<AixPerfstatNetInterface[]> query) {
        Supplier<AixPerfstatNetInterface[]> netstats = memoize(query, defaultExpiration());
        return getNetworks(includeLocalInterfaces, ni -> new AixNetworkIF(ni, netstats));
    }

    @Override
    public int getIfType() {
        return this.ifType;
    }

    @Override
    public IfOperStatus getIfOperStatus() {
        return this.ifOperStatus;
    }

    @Override
    public synchronized boolean updateAttributes() {
        AixPerfstatNetInterface stats = queryStats();
        if (stats == null) {
            return false;
        }
        this.bytesSent = stats.obytes;
        this.bytesRecv = stats.ibytes;
        this.packetsSent = stats.opackets;
        this.packetsRecv = stats.ipackets;
        this.outErrors = stats.oerrors;
        this.inErrors = stats.ierrors;
        this.collisions = stats.collisions;
        this.inDrops = stats.if_iqdrops;
        this.speed = stats.bitrate;
        // An IANA ifType from <net/if_types.h>, an unsigned char
        this.ifType = Byte.toUnsignedInt(stats.type);
        this.ifOperStatus = queryOperStatus(queryNetworkInterface());
        this.timeStamp = System.currentTimeMillis();
        return true;
    }

    private @Nullable AixPerfstatNetInterface queryStats() {
        for (AixPerfstatNetInterface stat : netstats.get()) {
            if (stat.name.equals(this.getName())) {
                return stat;
            }
        }
        return null;
    }

    /**
     * Gets an interface's operational status from its flags. perfstat carries none, and AIX's {@code ifconfig} prints
     * no {@code status:} line, so the interface is up when its flags include both {@code UP} and {@code RUNNING}: the
     * test {@link NetworkInterface#isUp()} makes with a single {@code SIOCGIFFLAGS} ioctl, at about a thousandth of the
     * cost of launching {@code ifconfig}.
     *
     * @param netint the interface
     * @return {@link IfOperStatus#UP} or {@link IfOperStatus#DOWN}, or {@link IfOperStatus#UNKNOWN} if the flags could
     *         not be read, as when the interface has gone away
     */
    static IfOperStatus queryOperStatus(NetworkInterface netint) {
        return queryOperStatus(netint::isUp);
    }

    /**
     * Maps a read of an interface's flags to its operational status.
     *
     * @param isUp reads whether the flags include both {@code UP} and {@code RUNNING}
     * @return {@link IfOperStatus#UP} or {@link IfOperStatus#DOWN}, or {@link IfOperStatus#UNKNOWN} if the read fails
     */
    static IfOperStatus queryOperStatus(FlagsRead isUp) {
        try {
            return isUp.get() ? IfOperStatus.UP : IfOperStatus.DOWN;
        } catch (SocketException e) {
            return IfOperStatus.UNKNOWN;
        }
    }

    /** A read of an interface's flags, as {@link NetworkInterface#isUp()} makes. */
    @FunctionalInterface
    interface FlagsRead {
        /**
         * Reads the flags.
         *
         * @return whether the flags include both {@code UP} and {@code RUNNING}
         * @throws SocketException if the flags could not be read
         */
        boolean get() throws SocketException;
    }

}
