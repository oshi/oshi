/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static oshi.driver.common.mac.PcbList.IA46_ADDR4;
import static oshi.driver.common.mac.PcbList.INP_FADDR;
import static oshi.driver.common.mac.PcbList.INP_FPORT;
import static oshi.driver.common.mac.PcbList.INP_LADDR;
import static oshi.driver.common.mac.PcbList.INP_LPORT;
import static oshi.driver.common.mac.PcbList.INP_VFLAG;
import static oshi.driver.common.mac.PcbList.SO_RCV;
import static oshi.driver.common.mac.PcbList.SO_SND;
import static oshi.driver.common.mac.PcbList.T_STATE;
import static oshi.driver.common.mac.PcbList.XIG_COUNT;
import static oshi.driver.common.mac.PcbList.XINPGEN_SIZE;
import static oshi.driver.common.mac.PcbList.XI_SOCKET;
import static oshi.driver.common.mac.PcbList.XT_INPCB;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.software.os.InternetProtocolStats.IPConnection;
import oshi.software.os.InternetProtocolStats.TcpState;

class PcbListTest {

    // The sizes of struct xtcpcb64 and struct xinpcb64 in the macOS SDK
    private static final int XTCPCB64_SIZE = 472;
    private static final int XINPCB64_SIZE = 260;

    private static final byte[] V4_LOCAL = { 10, 0, 0, 1 };
    private static final byte[] V4_FOREIGN = { (byte) 192, (byte) 168, 1, 2 };
    private static final byte[] V6_LOCAL = { 0x20, 0x01, 0x0d, (byte) 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1 };
    private static final byte[] V6_FOREIGN = { 0x20, 0x01, 0x0d, (byte) 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2 };

    private static byte[] xinpgen() {
        ByteBuffer b = ByteBuffer.allocate(XINPGEN_SIZE).order(ByteOrder.nativeOrder());
        b.putInt(0, XINPGEN_SIZE);
        return b.array();
    }

    private static void fillInpcb(ByteBuffer b, int inp, int vflag, byte[] laddr, byte[] faddr, int lport, int fport,
            int sendQueue, int receiveQueue) {
        b.put(inp + INP_VFLAG, (byte) vflag);
        int addrOffset = laddr.length == 4 ? IA46_ADDR4 : 0;
        for (int i = 0; i < laddr.length; i++) {
            b.put(inp + INP_LADDR + addrOffset + i, laddr[i]);
            b.put(inp + INP_FADDR + addrOffset + i, faddr[i]);
        }
        // Ports are in network order whatever the host order
        b.put(inp + INP_LPORT, (byte) (lport >> 8)).put(inp + INP_LPORT + 1, (byte) lport);
        b.put(inp + INP_FPORT, (byte) (fport >> 8)).put(inp + INP_FPORT + 1, (byte) fport);
        b.putInt(inp + XI_SOCKET + SO_SND, sendQueue);
        b.putInt(inp + XI_SOCKET + SO_RCV, receiveQueue);
    }

    private static byte[] tcpRecord(int vflag, byte[] laddr, byte[] faddr, int lport, int fport, int state) {
        ByteBuffer b = ByteBuffer.allocate(XTCPCB64_SIZE).order(ByteOrder.nativeOrder());
        b.putInt(0, XTCPCB64_SIZE);
        fillInpcb(b, XT_INPCB, vflag, laddr, faddr, lport, fport, 1460, 2920);
        b.putInt(T_STATE, state);
        return b.array();
    }

    private static byte[] udpRecord(int vflag, byte[] laddr, byte[] faddr, int lport) {
        ByteBuffer b = ByteBuffer.allocate(XINPCB64_SIZE).order(ByteOrder.nativeOrder());
        // xi_len is a 64-bit field
        b.putLong(0, XINPCB64_SIZE);
        fillInpcb(b, 0, vflag, laddr, faddr, lport, 0, 0, 0);
        return b.array();
    }

    private static byte[] table(byte[]... records) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(xinpgen());
        for (byte[] r : records) {
            out.writeBytes(r);
        }
        out.writeBytes(xinpgen());
        return out.toByteArray();
    }

    @Test
    void testTcpTable() {
        // States 4 and 1 are ESTABLISHED and LISTEN in tcp_fsm.h
        byte[] table = table(tcpRecord(0x1, V4_LOCAL, V4_FOREIGN, 52396, 443, 4),
                tcpRecord(0x2, V6_LOCAL, V6_FOREIGN, 52395, 60007, 4),
                tcpRecord(0x3, new byte[4], new byte[4], 22, 0, 1));
        List<IPConnection> conns = PcbList.parse(table, true);
        assertThat(conns.size(), is(3));

        IPConnection v4 = conns.get(0);
        assertThat(v4.getType(), is("tcp4"));
        assertThat(Arrays.equals(v4.getLocalAddress(), V4_LOCAL), is(true));
        assertThat(Arrays.equals(v4.getForeignAddress(), V4_FOREIGN), is(true));
        assertThat(v4.getLocalPort(), is(52396));
        assertThat(v4.getForeignPort(), is(443));
        assertThat(v4.getState(), is(TcpState.ESTABLISHED));
        assertThat(v4.getTransmitQueue(), is(1460));
        assertThat(v4.getReceiveQueue(), is(2920));
        assertThat(v4.getowningProcessId(), is(-1));

        IPConnection v6 = conns.get(1);
        assertThat(v6.getType(), is("tcp6"));
        assertThat(Arrays.equals(v6.getLocalAddress(), V6_LOCAL), is(true));
        assertThat(Arrays.equals(v6.getForeignAddress(), V6_FOREIGN), is(true));
        assertThat(v6.getForeignPort(), is(60007));

        IPConnection dual = conns.get(2);
        assertThat(dual.getType(), is("tcp46"));
        assertThat(dual.getLocalAddress().length, is(4));
        assertThat(dual.getLocalPort(), is(22));
        assertThat(dual.getState(), is(TcpState.LISTEN));
    }

    @Test
    void testUdpTable() {
        byte[] table = table(udpRecord(0x1, V4_LOCAL, new byte[4], 5353), udpRecord(0x2, V6_LOCAL, new byte[16], 3722));
        List<IPConnection> conns = PcbList.parse(table, false);
        assertThat(conns.size(), is(2));
        assertThat(conns.get(0).getType(), is("udp4"));
        assertThat(conns.get(0).getLocalPort(), is(5353));
        assertThat(conns.get(0).getState(), is(TcpState.NONE));
        assertThat(conns.get(1).getType(), is("udp6"));
        assertThat(conns.get(1).getLocalPort(), is(3722));
    }

    @Test
    void testRecordWithoutAddressFamilyIsSkipped() {
        byte[] table = table(udpRecord(0x0, V4_LOCAL, new byte[4], 1), udpRecord(0x1, V4_LOCAL, new byte[4], 2));
        List<IPConnection> conns = PcbList.parse(table, false);
        assertThat(conns.size(), is(1));
        assertThat(conns.get(0).getLocalPort(), is(2));
    }

    @Test
    void testBytesAfterTheTrailerAreIgnored() {
        // The sysctl helpers return the buffer sized from the kernel's estimate, which can run past the trailer
        byte[] table = table(udpRecord(0x1, V4_LOCAL, new byte[4], 53));
        byte[] padded = Arrays.copyOf(table, table.length + XINPCB64_SIZE);
        System.arraycopy(udpRecord(0x1, V4_LOCAL, new byte[4], 54), 0, padded, table.length, XINPCB64_SIZE);
        assertThat(PcbList.parse(padded, false).size(), is(1));
    }

    @Test
    void testTruncatedAndEmptyTables() {
        assertThat(PcbList.parse(new byte[0], true), is(empty()));
        assertThat(PcbList.parse(xinpgen(), true), is(empty()));
        byte[] table = table(tcpRecord(0x1, V4_LOCAL, V4_FOREIGN, 1, 2, 4),
                tcpRecord(0x1, V4_LOCAL, V4_FOREIGN, 3, 4, 4));
        // Cut the second record short: the first is still read
        byte[] cut = Arrays.copyOf(table, XINPGEN_SIZE + XTCPCB64_SIZE + 100);
        List<IPConnection> conns = PcbList.parse(cut, true);
        assertThat(conns.size(), is(1));
        assertThat(conns.stream().map(IPConnection::getLocalPort).toList(), contains(1));
    }

    @Test
    void testWithheldTable() {
        byte[] ownSocket = tcpRecord(0x1, V4_LOCAL, V4_FOREIGN, 52396, 443, 4);
        // As read on macOS 27: complete, with none of the records, and with those of the caller's own sockets
        assertThat(PcbList.isWithheld(table(), 0), is(false));
        assertThat(PcbList.isWithheld(withCount(501, table()), 492), is(false));
        assertThat(PcbList.isWithheld(withCount(570, table()), 0), is(true));
        byte[] ownOnly = withCount(579, table(ownSocket, ownSocket, ownSocket));
        assertThat(PcbList.isWithheld(ownOnly, PcbList.parse(ownOnly, true).size()), is(true));

        assertThat(PcbList.isWithheld(withCount(1, table()), 0), is(true));
        assertThat(PcbList.isWithheld(withCount(2, table()), 1), is(false));
        assertThat(PcbList.isWithheld(new byte[0], 0), is(true));
    }

    private static byte[] withCount(int count, byte[] table) {
        ByteBuffer.wrap(table).order(ByteOrder.nativeOrder()).putInt(XIG_COUNT, count);
        return table;
    }
}
