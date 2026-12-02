/*
 * Copyright 2017-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.linux;

import java.net.InetAddress;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.jna.ByRef.CloseablePointerByReference;
import oshi.jna.platform.linux.LinuxLibc;
import oshi.jna.platform.unix.CLibrary;
import oshi.jna.platform.unix.CLibrary.Addrinfo;
import oshi.software.common.os.linux.LinuxNetworkParams;

/**
 * JNA-based Linux network parameters. Resolves the canonical name for {@code getDomainName} via {@code getaddrinfo};
 * the host name is read from procfs by {@link LinuxNetworkParams}.
 */
@ThreadSafe
class LinuxNetworkParamsJNA extends LinuxNetworkParams {

    private static final Logger LOG = LoggerFactory.getLogger(LinuxNetworkParamsJNA.class);

    private static final LinuxLibc LIBC = LinuxLibc.INSTANCE;

    @Override
    protected @Nullable String queryCanonicalName(@Nullable InetAddress localHost) {
        if (localHost == null) {
            return null;
        }
        try (Addrinfo hint = new Addrinfo()) {
            hint.ai_flags = CLibrary.AI_CANONNAME;
            String hostname = localHost.getHostName();
            try (CloseablePointerByReference ptr = new CloseablePointerByReference()) {
                int res = LIBC.getaddrinfo(hostname, null, hint, ptr);
                if (res != 0) {
                    if (LOG.isErrorEnabled()) {
                        LOG.error("Failed getaddrinfo(): {}", LIBC.gai_strerror(res));
                    }
                    return "";
                }
                Addrinfo info = new Addrinfo(ptr.getValue());
                try {
                    return info.ai_canonname == null ? hostname : info.ai_canonname.trim();
                } finally {
                    LIBC.freeaddrinfo(ptr.getValue());
                }
            }
        }
    }

}
