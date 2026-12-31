/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.mac;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.InternetProtocolStats.IPConnection;
import oshi.software.os.InternetProtocolStats.TcpState;

/**
 * Parses the macOS connection tables, the {@code net.inet.tcp.pcblist64} and {@code net.inet.udp.pcblist64} sysctls,
 * which list every TCP and UDP socket in the kernel without naming the process that holds it.
 * <p>
 * Each table is a {@code struct xinpgen} header, one record per socket, and a trailing {@code xinpgen}. A TCP record is
 * a {@code struct xtcpcb64} wrapping a {@code struct xinpcb64}; a UDP record is the {@code xinpcb64} alone. The layouts
 * come from the public SDK headers {@code netinet/in_pcb.h}, {@code netinet/tcp_var.h} and {@code sys/socketvar.h},
 * which pack them to 4 bytes, so the offsets are the same on x86_64 and arm64. Each record begins with its own length,
 * which is used to step to the next one.
 */
@ThreadSafe
public final class PcbList {

    /** The TCP connection table. */
    public static final String TCP_PCBLIST = "net.inet.tcp.pcblist64";
    /** The UDP connection table. */
    public static final String UDP_PCBLIST = "net.inet.udp.pcblist64";

    /** {@code sizeof(struct xinpgen)}: a record no longer than this is the trailer. */
    static final int XINPGEN_SIZE = 24;
    /** The offset of {@code xig_count}, the number of sockets in the table. */
    static final int XIG_COUNT = 4;

    // struct xinpcb64
    static final int INP_FPORT = 16;
    static final int INP_LPORT = 18;
    static final int INP_VFLAG = 92;
    static final int INP_FADDR = 96;
    static final int INP_LADDR = 112;
    static final int XI_SOCKET = 144;
    // struct xsocket64, from xi_socket: the receive and send buffers, each a struct xsockbuf whose first field, sb_cc,
    // is the bytes it holds
    static final int SO_RCV = 56;
    static final int SO_SND = 80;
    // struct in_addr_4in6: the IPv4 address follows 12 bytes of padding
    static final int IA46_ADDR4 = 12;
    // struct xtcpcb64
    static final int XT_INPCB = 4;
    static final int T_STATE = 292;

    /** The bytes of an {@code xinpcb64} that are read. */
    static final int XINPCB64_READ = XI_SOCKET + SO_SND + 4;
    /** The bytes of an {@code xtcpcb64} that are read. */
    static final int XTCPCB64_READ = T_STATE + 4;

    // inp_vflag bits
    private static final int INP_IPV4 = 0x1;
    private static final int INP_IPV6 = 0x2;

    private PcbList() {
    }

    /**
     * Parses one connection table.
     *
     * @param table the contents of {@link #TCP_PCBLIST} or {@link #UDP_PCBLIST}, empty if it could not be read
     * @param tcp   whether the table is the TCP one
     * @return the connections in the table, each with an owning process ID of -1
     */
    public static List<IPConnection> parse(byte[] table, boolean tcp) {
        List<IPConnection> conns = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(table).order(ByteOrder.nativeOrder());
        if (table.length < XINPGEN_SIZE) {
            return conns;
        }
        int minLength = tcp ? XTCPCB64_READ : XINPCB64_READ;
        int offset = buf.getInt(0);
        while (offset >= XINPGEN_SIZE && offset + XINPGEN_SIZE <= table.length) {
            // A TCP record begins with xtcpcb64's 32-bit xt_len, a UDP one with xinpcb64's 64-bit xi_len. Read as 64
            // bits, the UDP table's trailer joins its xig_len and xig_count into a length past the end, which ends the
            // walk as the trailer should.
            int length = tcp || offset + Long.BYTES > table.length ? buf.getInt(offset)
                    : (int) Math.min(buf.getLong(offset), Integer.MAX_VALUE);
            if (length <= XINPGEN_SIZE || length > table.length - offset) {
                // The trailer, or a record cut short
                break;
            }
            if (length >= minLength) {
                int inp = tcp ? offset + XT_INPCB : offset;
                IPConnection conn = parseRecord(table, buf, inp,
                        tcp ? TcpState.fromBsdState(buf.getInt(offset + T_STATE)) : TcpState.NONE, tcp);
                if (conn != null) {
                    conns.add(conn);
                }
            }
            offset += length;
        }
        return conns;
    }

    /**
     * Tests whether a table could not be read, or the kernel left most of the connections out of it. Starting with
     * macOS 27, it gives some callers only the records of their own sockets, or none, without an error. The header
     * still counts all of them.
     *
     * @param table  the contents of {@link #TCP_PCBLIST} or {@link #UDP_PCBLIST}, empty if it could not be read
     * @param parsed the number of connections {@link #parse} found in it
     * @return whether there is no table, or fewer than half of the connections its header counts are in it. A complete
     *         table can be a few short of that count.
     */
    public static boolean isWithheld(byte[] table, int parsed) {
        if (table.length < XINPGEN_SIZE) {
            // Even an empty table has a header, so this one could not be read
            return true;
        }
        return 2L * parsed < ByteBuffer.wrap(table).order(ByteOrder.nativeOrder()).getInt(XIG_COUNT);
    }

    private static @Nullable IPConnection parseRecord(byte[] table, ByteBuffer buf, int inp, TcpState state,
            boolean tcp) {
        int vflag = buf.get(inp + INP_VFLAG) & (INP_IPV4 | INP_IPV6);
        String type = tcp ? "tcp" : "udp";
        byte[] laddr;
        byte[] faddr;
        if ((vflag & INP_IPV4) != 0) {
            // A dual-stack socket reports its IPv4 address, as the descriptor walk does
            laddr = Arrays.copyOfRange(table, inp + INP_LADDR + IA46_ADDR4, inp + INP_LADDR + IA46_ADDR4 + 4);
            faddr = Arrays.copyOfRange(table, inp + INP_FADDR + IA46_ADDR4, inp + INP_FADDR + IA46_ADDR4 + 4);
            type += vflag == INP_IPV4 ? "4" : "46";
        } else if (vflag == INP_IPV6) {
            laddr = Arrays.copyOfRange(table, inp + INP_LADDR, inp + INP_LADDR + 16);
            faddr = Arrays.copyOfRange(table, inp + INP_FADDR, inp + INP_FADDR + 16);
            type += "6";
        } else {
            return null;
        }
        // Ports are in network order
        int lport = ((table[inp + INP_LPORT] & 0xff) << 8) | (table[inp + INP_LPORT + 1] & 0xff);
        int fport = ((table[inp + INP_FPORT] & 0xff) << 8) | (table[inp + INP_FPORT + 1] & 0xff);
        // The bytes in the send and receive buffers, netstat's Send-Q and Recv-Q
        int sendQueue = buf.getInt(inp + XI_SOCKET + SO_SND);
        int receiveQueue = buf.getInt(inp + XI_SOCKET + SO_RCV);
        return new IPConnection(type, laddr, lport, faddr, fport, state, sendQueue, receiveQueue, -1);
    }
}
