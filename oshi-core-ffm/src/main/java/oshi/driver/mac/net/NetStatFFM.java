/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.mac.net;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.CAPTURED_STATE_LAYOUT;
import static oshi.ffm.ForeignFunctions.callInArenaIntOrDefault;
import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.util.LogLevel.DEBUG;
import static oshi.util.LogLevel.ERROR;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.mac.IFdata;
import oshi.ffm.platform.mac.MacSystemFunctions;

/**
 * Utility to query NetStat using FFM.
 */
@ThreadSafe
public final class NetStatFFM {

    private static final Logger LOG = LoggerFactory.getLogger(NetStatFFM.class);

    // SIOCGIFMEDIA = _IOWR('i', 56, struct ifmediareq), which is packed to 44 bytes on macOS
    private static final long SIOCGIFMEDIA = 0xc02c6938L;
    private static final int IFMEDIAREQ_SIZE = 44;
    private static final int IFM_STATUS_OFFSET = 24;
    private static final int IFNAMSIZ = 16;
    private static final int AF_INET = 2;
    private static final int SOCK_DGRAM = 2;

    private NetStatFFM() {
    }

    /**
     * Map data for network interfaces.
     *
     * @param index If positive, limit the map to only return data for this interface index. If negative, returns data
     *              for all indices.
     * @return a map of {@link IFdata} object indexed by the interface index
     */
    public static Map<Integer, IFdata> queryIFdata(int index) {
        return IFdata.queryIFdata(index, NetStatFFM::queryIfCount, NetStatFFM::queryIfMibData);
    }

    private static int queryIfCount() {
        return callInArenaIntOrDefault(arena -> {
            MemorySegment count = arena.allocate(JAVA_INT);
            if (!sysctl(arena, IFdata.ifCountMib(), count)) {
                LOG.error("Didn't get the interface count");
                return 0;
            }
            return count.get(JAVA_INT, 0);
        }, LOG, ERROR, "Error querying the interface count", 0);
    }

    private static byte @Nullable [] queryIfMibData(int row) {
        return callInArenaOrDefault(arena -> {
            MemorySegment buf = arena.allocate(IFdata.IFMIBDATA_SIZE);
            // Fails for a row with no interface, such as one removed since its index was read
            return sysctl(arena, IFdata.ifDataMib(row), buf) ? buf.toArray(JAVA_BYTE) : null;
        }, LOG, ERROR, "Error querying network interface data", null);
    }

    /**
     * Reads a fixed-size sysctl value.
     *
     * @param arena  the arena to allocate the call's arguments in
     * @param mib    the sysctl MIB
     * @param buffer the buffer to fill
     * @return {@code true} if the call succeeded and filled the whole buffer
     */
    private static boolean sysctl(Arena arena, int[] mib, MemorySegment buffer) throws Throwable {
        MemorySegment mibSeg = arena.allocateFrom(JAVA_INT, mib);
        MemorySegment lenSeg = arena.allocateFrom(JAVA_LONG, buffer.byteSize());
        MemorySegment callState = arena.allocate(CAPTURED_STATE_LAYOUT);
        return 0 == MacSystemFunctions.sysctl(callState, mibSeg, mib.length, buffer, lenSeg, MemorySegment.NULL, 0)
                && lenSeg.get(JAVA_LONG, 0) >= buffer.byteSize();
    }

    /**
     * Queries the media status of an interface, which reports whether its link is active.
     *
     * @param ifName the interface name
     * @return the {@code ifm_status} bits of {@code SIOCGIFMEDIA}, or -1 if the interface does not report media
     */
    public static int queryMediaStatus(String ifName) {
        return callInArenaOrDefault(arena -> {
            int fd = MacSystemFunctions.socket(AF_INET, SOCK_DGRAM, 0);
            if (fd < 0) {
                return -1;
            }
            try {
                MemorySegment req = arena.allocate(IFMEDIAREQ_SIZE);
                byte[] name = ifName.getBytes(StandardCharsets.US_ASCII);
                MemorySegment.copy(name, 0, req, JAVA_BYTE, 0, Math.min(name.length, IFNAMSIZ - 1));
                if (MacSystemFunctions.ioctl(fd, SIOCGIFMEDIA, req) < 0) {
                    return -1;
                }
                return req.get(ValueLayout.JAVA_INT, IFM_STATUS_OFFSET);
            } finally {
                MacSystemFunctions.close(fd);
            }
        }, -1, LOG, DEBUG, "Error querying media status for {}", ifName);
    }
}
