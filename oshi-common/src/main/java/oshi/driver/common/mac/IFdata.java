/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.mac;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.Immutable;

/**
 * Encapsulates network interface statistics read from the macOS interface MIB, the {@code net.link.generic} sysctl
 * tree, shared between the JNA and FFM NetStat drivers.
 * <p>
 * Each row of the MIB's interface table is a {@code struct ifmibdata} carrying the interface's 64-bit counters. The
 * routing socket's {@code NET_RT_IFLIST2} and {@code getifaddrs} report the same counters truncated to 32 bits, so they
 * wrap at 4 GiB.
 */
@Immutable
public class IFdata {

    private static final int CTL_NET = 4;
    private static final int PF_LINK = 18;
    private static final int NETLINK_GENERIC = 0;
    private static final int IFMIB_SYSTEM = 1;
    private static final int IFMIB_IFDATA = 2;
    private static final int IFMIB_IFCOUNT = 1;
    private static final int IFDATA_GENERAL = 1;

    /**
     * The size in bytes of {@code struct ifmibdata}.
     */
    public static final int IFMIBDATA_SIZE = 180;

    // struct ifmibdata: char ifmd_name[16], unsigned int ifmd_pcount, ifmd_flags, ifmd_snd_len, ifmd_snd_maxlen,
    // ifmd_snd_drops, ifmd_filler[4], then struct if_data64, which is packed to 4 bytes and so follows directly
    private static final int OFF_IFMD_NAME = 0;
    private static final int OFF_IFMD_FLAGS = 20;
    private static final int OFF_IFMD_DATA = 52;
    // struct if_data64: eight bytes starting with ifi_type, int ifi_mtu, int ifi_metric, then 64-bit counters
    private static final int OFF_IFI_TYPE = OFF_IFMD_DATA;
    private static final int OFF_IFI_BAUDRATE = OFF_IFMD_DATA + 16;
    private static final int OFF_IFI_IPACKETS = OFF_IFMD_DATA + 24;
    private static final int OFF_IFI_IERRORS = OFF_IFMD_DATA + 32;
    private static final int OFF_IFI_OPACKETS = OFF_IFMD_DATA + 40;
    private static final int OFF_IFI_OERRORS = OFF_IFMD_DATA + 48;
    private static final int OFF_IFI_COLLISIONS = OFF_IFMD_DATA + 56;
    private static final int OFF_IFI_IBYTES = OFF_IFMD_DATA + 64;
    private static final int OFF_IFI_OBYTES = OFF_IFMD_DATA + 72;
    private static final int OFF_IFI_IQDROPS = OFF_IFMD_DATA + 96;

    // The kernel copies its 16-bit if_flags into the unsigned int ifmd_flags with sign extension
    private static final int IF_FLAGS_MASK = 0xffff;

    private final int ifType;
    private final int flags;
    private final long oPackets;
    private final long iPackets;
    private final long oBytes;
    private final long iBytes;
    private final long oErrors;
    private final long iErrors;
    private final long collisions;
    private final long iDrops;
    private final long speed;
    private final long timeStamp;

    /**
     * Creates an immutable interface-data record.
     *
     * @param ifType     the interface type
     * @param flags      the interface flags ({@code IFF_*})
     * @param oPackets   packets sent
     * @param iPackets   packets received
     * @param oBytes     bytes sent
     * @param iBytes     bytes received
     * @param oErrors    output errors
     * @param iErrors    input errors
     * @param collisions collisions
     * @param iDrops     input drops
     * @param speed      interface speed (baud rate)
     * @param timeStamp  the time the data was sampled, in milliseconds since the epoch
     */
    public IFdata(int ifType, int flags, // NOSONAR java:S107
            long oPackets, long iPackets, long oBytes, long iBytes, long oErrors, long iErrors, long collisions,
            long iDrops, long speed, long timeStamp) {
        this.ifType = ifType;
        this.flags = flags;
        this.oPackets = oPackets;
        this.iPackets = iPackets;
        this.oBytes = oBytes;
        this.iBytes = iBytes;
        this.oErrors = oErrors;
        this.iErrors = iErrors;
        this.collisions = collisions;
        this.iDrops = iDrops;
        this.speed = speed;
        this.timeStamp = timeStamp;
    }

    /**
     * @return the ifType
     */
    public int getIfType() {
        return ifType;
    }

    /**
     * @return the interface flags ({@code IFF_*})
     */
    public int getFlags() {
        return flags;
    }

    /**
     * @return the oPackets
     */
    public long getOPackets() {
        return oPackets;
    }

    /**
     * @return the iPackets
     */
    public long getIPackets() {
        return iPackets;
    }

    /**
     * @return the oBytes
     */
    public long getOBytes() {
        return oBytes;
    }

    /**
     * @return the iBytes
     */
    public long getIBytes() {
        return iBytes;
    }

    /**
     * @return the oErrors
     */
    public long getOErrors() {
        return oErrors;
    }

    /**
     * @return the iErrors
     */
    public long getIErrors() {
        return iErrors;
    }

    /**
     * @return the collisions
     */
    public long getCollisions() {
        return collisions;
    }

    /**
     * @return the iDrops
     */
    public long getIDrops() {
        return iDrops;
    }

    /**
     * @return the speed
     */
    public long getSpeed() {
        return speed;
    }

    /**
     * @return the timeStamp
     */
    public long getTimeStamp() {
        return timeStamp;
    }

    /**
     * The sysctl MIB naming the number of rows in the interface table, which the kernel returns as an {@code int}.
     *
     * @return the MIB
     */
    public static int[] ifCountMib() {
        return new int[] { CTL_NET, PF_LINK, NETLINK_GENERIC, IFMIB_SYSTEM, IFMIB_IFCOUNT };
    }

    /**
     * The sysctl MIB naming one row of the interface table, which the kernel returns as a {@code struct ifmibdata} of
     * {@link #IFMIBDATA_SIZE} bytes.
     *
     * @param row the row, which is the interface index
     * @return the MIB
     */
    public static int[] ifDataMib(int row) {
        return new int[] { CTL_NET, PF_LINK, NETLINK_GENERIC, IFMIB_IFDATA, row, IFDATA_GENERAL };
    }

    /**
     * Maps data for network interfaces, reading one row of the interface table for each.
     *
     * @param index     If positive, limit the map to only return data for this interface index. If negative, returns
     *                  data for all indices.
     * @param rowCount  supplies the number of rows in the interface table, the result of the {@link #ifCountMib()}
     *                  sysctl, or 0 if it failed
     * @param rowReader reads the {@code struct ifmibdata} of a row with the {@link #ifDataMib(int)} sysctl, returning
     *                  {@code null} if the row does not exist
     * @return a map of {@link IFdata} object indexed by the interface index, encapsulating the stats
     */
    public static Map<Integer, IFdata> queryIFdata(int index, IntSupplier rowCount,
            IntFunction<byte @Nullable []> rowReader) {
        Map<Integer, IFdata> data = new HashMap<>();
        long now = System.currentTimeMillis();
        // A closed range ends at its bound even when that is the largest int, where a counting loop would wrap
        IntStream rows = index < 0 ? IntStream.rangeClosed(1, rowCount.getAsInt()) : IntStream.of(index);
        rows.forEach(row -> {
            IFdata ifData = parseIfMibData(rowReader.apply(row), now);
            if (ifData != null) {
                data.put(row, ifData);
            }
        });
        return data;
    }

    /**
     * Parses a {@code struct ifmibdata}.
     *
     * @param ifMibData the bytes of the structure, in native byte order, or {@code null} if the row could not be read
     * @param timeStamp the time the data was sampled, in milliseconds since the epoch
     * @return the interface data, or {@code null} if there are too few bytes or the row holds no attached interface
     */
    static @Nullable IFdata parseIfMibData(byte @Nullable [] ifMibData, long timeStamp) {
        // The kernel leaves the whole structure zeroed, name included, for an interface that is detaching
        if (ifMibData == null || ifMibData.length < IFMIBDATA_SIZE || ifMibData[OFF_IFMD_NAME] == 0) {
            return null;
        }
        ByteBuffer buf = ByteBuffer.wrap(ifMibData).order(ByteOrder.nativeOrder());
        return new IFdata(0xff & buf.get(OFF_IFI_TYPE), IF_FLAGS_MASK & buf.getInt(OFF_IFMD_FLAGS),
                buf.getLong(OFF_IFI_OPACKETS), buf.getLong(OFF_IFI_IPACKETS), buf.getLong(OFF_IFI_OBYTES),
                buf.getLong(OFF_IFI_IBYTES), buf.getLong(OFF_IFI_OERRORS), buf.getLong(OFF_IFI_IERRORS),
                buf.getLong(OFF_IFI_COLLISIONS), buf.getLong(OFF_IFI_IQDROPS), buf.getLong(OFF_IFI_BAUDRATE),
                timeStamp);
    }
}
