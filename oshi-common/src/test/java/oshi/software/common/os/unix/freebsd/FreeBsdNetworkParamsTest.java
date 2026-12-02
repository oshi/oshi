/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.freebsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Tests that {@link FreeBsdNetworkParams} honors the non-null contract {@code NetworkParams.getDomainName()} declares,
 * whatever the backend resolver reports.
 */
class FreeBsdNetworkParamsTest {

    /** A params instance whose resolver results are supplied by the test. */
    private static final class StubParams extends FreeBsdNetworkParams {
        private final @Nullable String domainName;
        private final @Nullable String nativeHostName;
        private final boolean localHostResolves;
        private final List<String> resolved = Collections.synchronizedList(new ArrayList<>());

        StubParams(@Nullable String domainName) {
            this(domainName, "stub-host", true);
        }

        StubParams(@Nullable String domainName, @Nullable String nativeHostName, boolean localHostResolves) {
            this.domainName = domainName;
            this.nativeHostName = nativeHostName;
            this.localHostResolves = localHostResolves;
        }

        @Override
        protected @Nullable InetAddress queryLocalHost() {
            // The loopback address needs no lookup, so the test never reaches the real resolver
            return this.localHostResolves ? InetAddress.getLoopbackAddress() : null;
        }

        @Override
        protected @Nullable String queryCanonicalName(String hostName) {
            this.resolved.add(hostName);
            return this.domainName;
        }

        @Override
        protected @Nullable String queryHostName() {
            return this.nativeHostName;
        }
    }

    @Test
    void testDomainNameIsEmptyWhenTheResolverReportsNothing() {
        assertThat(new StubParams(null).getDomainName(), is(""));
    }

    @Test
    void testDomainNameIsEmptyWhenTheResolverReportsAnEmptyString() {
        assertThat(new StubParams("").getDomainName(), is(""));
    }

    @Test
    void testDomainNameIsPassedThroughWhenResolved() {
        assertThat(new StubParams("example.com").getDomainName(), is("example.com"));
    }

    @Test
    void testDomainNameResolvesTheNativeHostNameWhenTheLocalHostDoesNot() {
        StubParams params = new StubParams("stub-host.example.com", "stub-host", false);
        assertThat(params.getDomainName(), is("stub-host.example.com"));
        assertThat(params.resolved, is(Collections.singletonList("stub-host")));
    }

    @Test
    void testDomainNameFallsBackToTheLocalHostNameWithoutANativeOne() {
        StubParams params = new StubParams("localhost", null, true);
        assertThat(params.getDomainName(), is("localhost"));
        assertThat(params.resolved, is(Collections.singletonList(InetAddress.getLoopbackAddress().getHostName())));
    }

    @Test
    void testDomainNameIsEmptyWithNoHostNameToResolve() {
        StubParams params = new StubParams("unused", null, false);
        assertThat(params.getDomainName(), is(""));
        assertThat(params.resolved, is(Collections.emptyList()));
    }

    @Test
    void testHostNameComesFromTheResolverWhenPresent() {
        assertThat(new StubParams(null).getHostName(), is("stub-host"));
    }
}
