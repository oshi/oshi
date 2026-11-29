/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class IFdataTest {

    // Counters as netstat -ib printed them for a Wi-Fi interface: well past 32 bits, where the routing socket's copy
    // of the same counters wraps
    private static final long IBYTES = 1_551_952_793_894L;
    private static final long OBYTES = 1_803_456_288_727L;
    // A 10 Gb link's baud rate does not fit in 32 bits either
    private static final long BAUDRATE = 10_000_000_000L;

    /**
     * Builds a {@code struct ifmibdata} as the {@code net.link.generic.ifdata.<row>.general} sysctl returns it.
     */
    private static byte[] ifMibData(String name) {
        ByteBuffer buf = ByteBuffer.allocate(IFdata.IFMIBDATA_SIZE).order(ByteOrder.nativeOrder());
        buf.put(name.getBytes(StandardCharsets.US_ASCII));
        // ifmd_pcount, then ifmd_flags as the kernel stores it: IFF_UP | IFF_BROADCAST | IFF_RUNNING | IFF_SIMPLEX |
        // IFF_MULTICAST, sign-extended from 16 bits
        buf.putInt(16, 0);
        buf.putInt(20, 0xffff8863);
        // struct if_data64 starts at 52: ifi_type, then seven more bytes, ifi_mtu and ifi_metric
        buf.put(52, (byte) 6);
        buf.putInt(60, 1500);
        buf.putLong(68, BAUDRATE);
        buf.putLong(76, 1_573_812_420L); // ifi_ipackets
        buf.putLong(84, 3L); // ifi_ierrors
        buf.putLong(92, 1_794_271_452L); // ifi_opackets
        buf.putLong(100, 4L); // ifi_oerrors
        buf.putLong(108, 5L); // ifi_collisions
        buf.putLong(116, IBYTES);
        buf.putLong(124, OBYTES);
        buf.putLong(132, 77L); // ifi_imcasts
        buf.putLong(140, 88L); // ifi_omcasts
        buf.putLong(148, 6L); // ifi_iqdrops
        return buf.array();
    }

    @Test
    void testParseIfMibData() {
        IFdata data = IFdata.parseIfMibData(ifMibData("en0"), 42L);
        assertNotNull(data);
        assertThat(data.getIfType(), is(6));
        assertThat("Flags should be the kernel's 16 bits without the sign extension", data.getFlags(), is(0x8863));
        assertThat(data.getIPackets(), is(1_573_812_420L));
        assertThat(data.getIErrors(), is(3L));
        assertThat(data.getOPackets(), is(1_794_271_452L));
        assertThat(data.getOErrors(), is(4L));
        assertThat(data.getCollisions(), is(5L));
        assertThat("Byte counters should not wrap at 4 GiB", data.getIBytes(), is(IBYTES));
        assertThat("Byte counters should not wrap at 4 GiB", data.getOBytes(), is(OBYTES));
        assertThat(data.getIDrops(), is(6L));
        assertThat(data.getSpeed(), is(BAUDRATE));
        assertThat(data.getTimeStamp(), is(42L));
    }

    @Test
    void testParseIfMibDataWithNoInterface() {
        assertThat("A row that could not be read has no data", IFdata.parseIfMibData(null, 0L), is(nullValue()));
        assertThat("A short read has no data", IFdata.parseIfMibData(new byte[IFdata.IFMIBDATA_SIZE - 1], 0L),
                is(nullValue()));
        assertThat("A detaching interface's row is zeroed and has no data",
                IFdata.parseIfMibData(new byte[IFdata.IFMIBDATA_SIZE], 0L), is(nullValue()));
    }

    @Test
    void testQueryOneIndexReadsOnlyThatRow() {
        List<Integer> rowsRead = new ArrayList<>();
        Map<Integer, IFdata> data = IFdata.queryIFdata(14, () -> fail("One index needs no row count"), row -> {
            rowsRead.add(row);
            return ifMibData("en0");
        });
        assertThat(rowsRead, contains(14));
        assertThat(data.keySet(), contains(14));
    }

    @Test
    void testQueryLargestIndexTerminates() {
        List<Integer> rowsRead = new ArrayList<>();
        Map<Integer, IFdata> data = IFdata.queryIFdata(Integer.MAX_VALUE, () -> fail("One index needs no row count"),
                row -> {
                    rowsRead.add(row);
                    return null;
                });
        assertThat(rowsRead, contains(Integer.MAX_VALUE));
        assertThat(data, is(anEmptyMap()));
    }

    @Test
    void testQueryAllIndicesSkipsMissingRows() {
        Map<Integer, IFdata> data = IFdata.queryIFdata(-1, () -> 3, row -> row == 2 ? null : ifMibData("en" + row));
        assertThat(data.keySet(), containsInAnyOrder(1, 3));
    }

    @Test
    void testQueryWithNoRows() {
        assertThat(IFdata.queryIFdata(-1, () -> 0, row -> fail("No rows to read")), is(anEmptyMap()));
        assertThat(IFdata.queryIFdata(7, () -> 0, row -> null), is(anEmptyMap()));
    }

    @Test
    void testMibs() {
        // CTL_NET, PF_LINK, NETLINK_GENERIC, then IFMIB_SYSTEM.IFMIB_IFCOUNT or IFMIB_IFDATA.<row>.IFDATA_GENERAL
        assertThat(IFdata.ifCountMib(), is(new int[] { 4, 18, 0, 1, 1 }));
        assertThat(IFdata.ifDataMib(14), is(new int[] { 4, 18, 0, 2, 14, 1 }));
    }
}
