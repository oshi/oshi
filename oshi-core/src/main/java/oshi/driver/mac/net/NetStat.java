/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.mac.net;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.platform.unix.LibCAPI.size_t;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.mac.IFdata;
import oshi.jna.ByRef.CloseableSizeTByReference;
import oshi.jna.platform.mac.SystemB;

/**
 * Utility to query NetStat.
 */
@ThreadSafe
public final class NetStat {

    private static final Logger LOG = LoggerFactory.getLogger(NetStat.class);

    // SIOCGIFMEDIA = _IOWR('i', 56, struct ifmediareq), which is packed to 44 bytes on macOS
    private static final long SIOCGIFMEDIA = 0xc02c6938L;
    private static final int IFMEDIAREQ_SIZE = 44;
    private static final int IFM_STATUS_OFFSET = 24;
    private static final int IFNAMSIZ = 16;
    private static final int AF_INET = 2;
    private static final int SOCK_DGRAM = 2;

    private NetStat() {
    }

    /**
     * Map data for network interfaces.
     *
     * @param index If positive, limit the map to only return data for this interface index. If negative, returns data
     *              for all indices.
     *
     * @return a map of {@link IFdata} object indexed by the interface index, encapsulating the stats
     */
    public static Map<Integer, IFdata> queryIFdata(int index) {
        return IFdata.queryIFdata(index, NetStat::queryIfCount, NetStat::queryIfMibData);
    }

    private static int queryIfCount() {
        int[] mib = IFdata.ifCountMib();
        try (Memory count = new Memory(Integer.BYTES);
                CloseableSizeTByReference len = new CloseableSizeTByReference(count.size())) {
            if (0 != SystemB.INSTANCE.sysctl(mib, mib.length, count, len, null, size_t.ZERO)) {
                LOG.error("Didn't get the interface count");
                return 0;
            }
            return count.getInt(0);
        }
    }

    private static byte @Nullable [] queryIfMibData(int row) {
        int[] mib = IFdata.ifDataMib(row);
        try (Memory buf = new Memory(IFdata.IFMIBDATA_SIZE);
                CloseableSizeTByReference len = new CloseableSizeTByReference(buf.size())) {
            // Fails for a row with no interface, such as one removed since its index was read
            if (0 != SystemB.INSTANCE.sysctl(mib, mib.length, buf, len, null, size_t.ZERO)
                    || len.longValue() < buf.size()) {
                return null;
            }
            return buf.getByteArray(0, IFdata.IFMIBDATA_SIZE);
        }
    }

    /**
     * Queries the media status of an interface, which reports whether its link is active.
     *
     * @param ifName the interface name
     * @return the {@code ifm_status} bits of {@code SIOCGIFMEDIA}, or -1 if the interface does not report media
     */
    public static int queryMediaStatus(String ifName) {
        int fd = SystemB.INSTANCE.socket(AF_INET, SOCK_DGRAM, 0);
        if (fd < 0) {
            return -1;
        }
        try (Memory req = new Memory(IFMEDIAREQ_SIZE)) {
            req.clear();
            byte[] name = ifName.getBytes(StandardCharsets.US_ASCII);
            req.write(0, name, 0, Math.min(name.length, IFNAMSIZ - 1));
            if (SystemB.INSTANCE.ioctl(fd, new NativeLong(SIOCGIFMEDIA), req) < 0) {
                return -1;
            }
            return req.getInt(IFM_STATUS_OFFSET);
        } finally {
            SystemB.INSTANCE.close(fd);
        }
    }
}
