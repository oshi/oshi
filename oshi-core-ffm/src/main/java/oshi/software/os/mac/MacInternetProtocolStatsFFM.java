/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.mac;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.ffm.platform.mac.MacSystem.AF_INET;
import static oshi.ffm.platform.mac.MacSystem.AF_INET6;
import static oshi.ffm.platform.mac.MacSystem.INSI_FADDR;
import static oshi.ffm.platform.mac.MacSystem.INSI_FPORT;
import static oshi.ffm.platform.mac.MacSystem.INSI_LADDR;
import static oshi.ffm.platform.mac.MacSystem.INSI_LPORT;
import static oshi.ffm.platform.mac.MacSystem.INSI_VFLAG;
import static oshi.ffm.platform.mac.MacSystem.IN_SOCK_INFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_ALL_PIDS;
import static oshi.ffm.platform.mac.MacSystem.PROC_FD;
import static oshi.ffm.platform.mac.MacSystem.PROC_FDTYPE;
import static oshi.ffm.platform.mac.MacSystem.PROC_FD_INFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_PIDFDSOCKETINFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_PIDLISTFDS;
import static oshi.ffm.platform.mac.MacSystem.PROX_FDTYPE_SOCKET;
import static oshi.ffm.platform.mac.MacSystem.PSI;
import static oshi.ffm.platform.mac.MacSystem.SOCKET_FD_INFO;
import static oshi.ffm.platform.mac.MacSystem.SOCKET_INFO;
import static oshi.ffm.platform.mac.MacSystem.SOCKINFO_IN;
import static oshi.ffm.platform.mac.MacSystem.SOCKINFO_TCP;
import static oshi.ffm.platform.mac.MacSystem.SOI_FAMILY;
import static oshi.ffm.platform.mac.MacSystem.SOI_KIND;
import static oshi.ffm.platform.mac.MacSystem.SOI_PROTO;
import static oshi.ffm.platform.mac.MacSystem.SOI_RCV;
import static oshi.ffm.platform.mac.MacSystem.SOI_SND;
import static oshi.ffm.platform.mac.MacSystem.TCPSI_INI;
import static oshi.ffm.platform.mac.MacSystem.TCPSI_STATE;
import static oshi.ffm.platform.mac.MacSystem.TCP_SOCK_INFO;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_listpids;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_pidfdinfo;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_pidinfo;
import static oshi.software.os.InternetProtocolStats.TcpState.NONE;
import static oshi.util.ExceptionUtil.getOrDefault;
import static oshi.util.LogLevel.TRACE;
import static oshi.util.ParseUtil.parseIntToIP;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.ffm.util.platform.mac.SysctlUtilFFM;
import oshi.software.common.os.mac.MacInternetProtocolStats;
import oshi.util.ParseUtil;

/**
 * Internet Protocol Stats implementation
 */
@ThreadSafe
public class MacInternetProtocolStatsFFM extends MacInternetProtocolStats {

    private static final Logger LOG = LoggerFactory.getLogger(MacInternetProtocolStatsFFM.class);

    public MacInternetProtocolStatsFFM(boolean elevated) {
        super(elevated);
    }

    @Override
    public List<IPConnection> getConnections() {
        List<IPConnection> conns = new ArrayList<>();
        return callInArenaOrDefault(arena -> {
            // Size the buffer from the kernel rather than a fixed cap. proc_listpids bounds its return by the
            // buffer it was given, so an undersized buffer silently drops the connections of every process past
            // the end. Pad, as MacOperatingSystem does, in case a process starts between the two calls.
            int bufferSize = (proc_listpids(PROC_ALL_PIDS, 0, MemorySegment.NULL, 0) / Integer.BYTES + 10)
                    * Integer.BYTES;
            MemorySegment pidBuffer = arena.allocate(bufferSize);
            int bytes = proc_listpids(PROC_ALL_PIDS, 0, pidBuffer, bufferSize);
            int numProcs = Math.min(bytes / Integer.BYTES, bufferSize / Integer.BYTES);

            for (int i = 0; i < numProcs; i++) {
                // Handle off-by-one bug in proc_listpids where the size returned
                // is: SystemB.INT_SIZE * (pids + 1)
                int pid = pidBuffer.get(JAVA_INT, (long) i * Integer.BYTES);
                if (pid > 0) {
                    try (Arena pidArena = Arena.ofConfined()) {
                        List<Integer> fds = queryFdList(pid, pidArena);
                        for (Integer fd : fds) {
                            IPConnection ipc = queryIPConnection(pid, fd, pidArena);
                            if (ipc != null) {
                                conns.add(ipc);
                            }
                        }
                    }
                }
            }
            return conns;
        }, LOG, TRACE, "Failed to enumerate IP connections", conns);
    }

    // i is bounded by numStructs (a process's fd count), can't overflow int when multiplied by structSize
    @SuppressWarnings("NarrowCalculation")
    private static List<Integer> queryFdList(int pid, Arena arena) {
        List<Integer> fdList = new ArrayList<>();
        return getOrDefault(() -> {
            int bufferSize = proc_pidinfo(pid, PROC_PIDLISTFDS, 0, MemorySegment.NULL, 0);
            if (bufferSize > 0) {
                MemorySegment buffer = arena.allocate(bufferSize);
                int actualSize = proc_pidinfo(pid, PROC_PIDLISTFDS, 0, buffer, bufferSize);
                int structSize = (int) PROC_FD_INFO.byteSize();
                int numStructs = actualSize / structSize;
                for (int i = 0; i < numStructs; i++) {
                    MemorySegment fdInfo = buffer.asSlice(i * structSize, structSize);
                    int fdType = fdInfo.get(JAVA_INT, PROC_FD_INFO.byteOffset(PROC_FDTYPE));
                    if (fdType == PROX_FDTYPE_SOCKET) {
                        int fd = fdInfo.get(JAVA_INT, PROC_FD_INFO.byteOffset(PROC_FD));
                        fdList.add(fd);
                    }
                }
            }
            return fdList;
        }, fdList, LOG, TRACE, "Failed to query file descriptor list");
    }

    private static @Nullable IPConnection queryIPConnection(int pid, int fd, Arena arena) {
        return getOrDefault(() -> {
            MemorySegment socketInfo = arena.allocate(SOCKET_FD_INFO);
            int ret = proc_pidfdinfo(pid, fd, PROC_PIDFDSOCKETINFO, socketInfo, (int) SOCKET_FD_INFO.byteSize());
            if (ret < SOCKET_FD_INFO.byteSize()) {
                return null;
            }

            MemorySegment psi = socketInfo.asSlice(SOCKET_FD_INFO.byteOffset(PSI));
            int family = psi.get(JAVA_INT, SOCKET_INFO.byteOffset(SOI_FAMILY));
            if (family != AF_INET && family != AF_INET6) {
                return null;
            }

            String type;
            TcpState state;
            MemorySegment ini;

            long protoOffset = SOCKET_INFO.byteOffset(SOI_PROTO);
            int kind = psi.get(JAVA_INT, SOCKET_INFO.byteOffset(SOI_KIND));
            switch (kind) {
                case SOCKINFO_TCP -> {
                    type = "tcp";
                    MemorySegment tcpsi = psi.asSlice(protoOffset);
                    ini = tcpsi.asSlice(TCP_SOCK_INFO.byteOffset(TCPSI_INI));
                    int tcpState = tcpsi.get(JAVA_INT, TCP_SOCK_INFO.byteOffset(TCPSI_STATE));
                    state = TcpState.fromBsdState(tcpState);
                }
                case SOCKINFO_IN -> {
                    type = "udp";
                    ini = psi.asSlice(protoOffset);
                    state = NONE;
                }
                default -> {
                    return null;
                }
            }

            byte[] laddr;
            byte[] faddr;

            byte vflag = ini.get(JAVA_BYTE, IN_SOCK_INFO.byteOffset(INSI_VFLAG));
            switch (vflag) {
                case 1 -> { // IPv4
                    laddr = parseIntToIP(ini.getAtIndex(JAVA_INT, IN_SOCK_INFO.byteOffset(INSI_LADDR) / 4 + 3));
                    faddr = parseIntToIP(ini.getAtIndex(JAVA_INT, IN_SOCK_INFO.byteOffset(INSI_FADDR) / 4 + 3));
                    type += "4";
                }
                case 2 -> { // IPv6
                    laddr = parseIntArrayToIP(ini, IN_SOCK_INFO.byteOffset(INSI_LADDR));
                    faddr = parseIntArrayToIP(ini, IN_SOCK_INFO.byteOffset(INSI_FADDR));
                    type += "6";
                }
                case 3 -> { // IPv4/IPv6
                    laddr = parseIntToIP(ini.getAtIndex(JAVA_INT, IN_SOCK_INFO.byteOffset(INSI_LADDR) / 4 + 3));
                    faddr = parseIntToIP(ini.getAtIndex(JAVA_INT, IN_SOCK_INFO.byteOffset(INSI_FADDR) / 4 + 3));
                    type += "46";
                }
                default -> {
                    return null;
                }
            }

            int lport = ParseUtil.bigEndian16ToLittleEndian(ini.get(JAVA_INT, IN_SOCK_INFO.byteOffset(INSI_LPORT)));
            int fport = ParseUtil.bigEndian16ToLittleEndian(ini.get(JAVA_INT, IN_SOCK_INFO.byteOffset(INSI_FPORT)));

            // sbi_cc, the first field of each sockbuf_info, is the bytes in the buffer
            int sendQueue = psi.get(JAVA_INT, SOCKET_INFO.byteOffset(SOI_SND));
            int receiveQueue = psi.get(JAVA_INT, SOCKET_INFO.byteOffset(SOI_RCV));

            return new IPConnection(type, laddr, lport, faddr, fport, state, sendQueue, receiveQueue, pid);
        }, null, LOG, TRACE, "Failed to query IP connection details");
    }

    // i is 0-3 (fixed 4-element array), can't overflow int
    @SuppressWarnings("NarrowCalculation")
    private static byte[] parseIntArrayToIP(MemorySegment segment, long offset) {
        int[] array = new int[4];
        for (int i = 0; i < 4; i++) {
            array[i] = segment.get(JAVA_INT, offset + i * 4);
        }
        return ParseUtil.parseIntArrayToIP(array);
    }

    @Override
    protected byte[] queryPcbList(String name) {
        MemorySegment m = SysctlUtilFFM.sysctl(name);
        return m == null ? new byte[0] : m.toArray(JAVA_BYTE);
    }

    @Override
    protected BsdTcpstat queryTcpstat() {
        MemorySegment m = SysctlUtilFFM.sysctl("net.inet.tcp.stats");
        if (m != null && m.byteSize() >= 128) {
            return new BsdTcpstat(m.get(JAVA_INT, 0), m.get(JAVA_INT, 4), m.get(JAVA_INT, 12), m.get(JAVA_INT, 16),
                    m.get(JAVA_INT, 64), m.get(JAVA_INT, 72), m.get(JAVA_INT, 104), m.get(JAVA_INT, 112),
                    m.get(JAVA_INT, 116), m.get(JAVA_INT, 120), m.get(JAVA_INT, 124));
        }
        return new BsdTcpstat(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    protected BsdUdpstat queryUdpstat() {
        MemorySegment m = SysctlUtilFFM.sysctl("net.inet.udp.stats");
        if (m != null && m.byteSize() >= 84) {
            return new BsdUdpstat(m.get(JAVA_INT, 0), m.get(JAVA_INT, 4), m.get(JAVA_INT, 8), m.get(JAVA_INT, 12),
                    m.get(JAVA_INT, 16), m.get(JAVA_INT, 20), m.get(JAVA_INT, 36), m.get(JAVA_INT, 64),
                    m.get(JAVA_INT, 80));
        }
        return new BsdUdpstat(0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    protected BsdIpstat queryIpstat() {
        MemorySegment m = SysctlUtilFFM.sysctl("net.inet.ip.stats");
        if (m != null && m.byteSize() >= 64) {
            return new BsdIpstat(m.get(JAVA_INT, 0), m.get(JAVA_INT, 4), m.get(JAVA_INT, 8), m.get(JAVA_INT, 12),
                    m.get(JAVA_INT, 16), m.get(JAVA_INT, 20), m.get(JAVA_INT, 60));
        }
        return new BsdIpstat(0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    protected BsdIp6stat queryIp6stat() {
        MemorySegment m = SysctlUtilFFM.sysctl("net.inet6.ip6.stats");
        if (m != null && m.byteSize() >= 96) {
            return new BsdIp6stat(m.get(JAVA_LONG, 0), m.get(JAVA_LONG, 88));
        }
        return new BsdIp6stat(0, 0);
    }
}
