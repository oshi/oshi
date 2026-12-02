/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.unix.freebsd;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.ffm.platform.unix.freebsd.FreeBsdLibcFunctions.ADDRINFO_LAYOUT;
import static oshi.ffm.platform.unix.freebsd.FreeBsdLibcFunctions.AI_CANONNAME;
import static oshi.ffm.platform.unix.freebsd.FreeBsdLibcFunctions.HOST_NAME_MAX;

import java.lang.foreign.MemorySegment;
import java.net.InetAddress;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.unix.bsd.BsdRouteDumpFFM;
import oshi.ffm.platform.unix.PosixLibcFunctions;
import oshi.ffm.platform.unix.freebsd.FreeBsdLibcFunctions;
import oshi.software.common.os.unix.freebsd.FreeBsdNetworkParams;
import oshi.util.LogLevel;

/**
 * FFM-backed FreeBSD network params. Command-line gateway lookup and the {@code getHostName} fallback live on
 * {@link FreeBsdNetworkParams}; only the libc bindings ({@code getaddrinfo}, {@code gethostname}) are FFM-specific.
 */
@ThreadSafe
public class FreeBsdNetworkParamsFFM extends FreeBsdNetworkParams {

    private static final Logger LOG = LoggerFactory.getLogger(FreeBsdNetworkParamsFFM.class);

    @Override
    protected @Nullable String queryCanonicalName(InetAddress localHost) {
        String hostname = localHost.getHostName();
        if (hostname.isEmpty()) {
            return "";
        }
        return callInArenaOrDefault(arena -> {
            MemorySegment hint = arena.allocate(ADDRINFO_LAYOUT);
            hint.set(JAVA_INT, 0, AI_CANONNAME);
            MemorySegment node = arena.allocateFrom(hostname);
            MemorySegment resPtr = arena.allocate(ADDRESS);
            int rc = FreeBsdLibcFunctions.getaddrinfo(node, MemorySegment.NULL, hint, resPtr);
            if (rc != 0) {
                if (LOG.isWarnEnabled()) {
                    LOG.warn("Failed getaddrinfo(): {}", FreeBsdLibcFunctions.gaiStrerror(rc, arena));
                }
                return "";
            }
            MemorySegment res = resPtr.get(ADDRESS, 0);
            try {
                String canonname = FreeBsdLibcFunctions.addrinfoCanonname(res, arena);
                return canonname == null ? "" : canonname.trim();
            } finally {
                FreeBsdLibcFunctions.freeaddrinfo(res);
            }
        }, LOG, LogLevel.WARN, "Failed to query domain name", "");
    }

    @Override
    protected @Nullable String queryHostName() {
        return callInArenaOrDefault(arena -> {
            MemorySegment buf = arena.allocate(HOST_NAME_MAX + 1L);
            if (0 != PosixLibcFunctions.gethostname(buf, HOST_NAME_MAX + 1L)) {
                return null;
            }
            return buf.getString(0);
        }, LOG, LogLevel.WARN, "Failed to get hostname", null);
    }

    @Override
    protected byte[] queryRouteDump() {
        return BsdRouteDumpFFM.queryRouteDump((state, name, namelen, oldp, oldlenp) -> FreeBsdLibcFunctions
                .sysctl(state, name, namelen, oldp, oldlenp, MemorySegment.NULL, 0), routeLayout());
    }
}
