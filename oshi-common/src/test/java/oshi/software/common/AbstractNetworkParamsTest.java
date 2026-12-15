/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.notNullValue;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class AbstractNetworkParamsTest {

    private static AbstractNetworkParams createParams() {
        return new AbstractNetworkParams() {
            @Override
            public String getIpv4DefaultGateway() {
                return "10.0.0.1";
            }

            @Override
            public String getIpv6DefaultGateway() {
                return "::1";
            }
        };
    }

    /**
     * Stands in for a host whose own name does not resolve, which is not reproducible from a test otherwise.
     *
     * @param lookups counts the local host lookups the instance performs
     */
    private static AbstractNetworkParams createUnresolvableParams(AtomicInteger lookups) {
        return new AbstractNetworkParams() {
            @Override
            protected @Nullable InetAddress queryLocalHost() {
                lookups.incrementAndGet();
                return null;
            }

            @Override
            public String getIpv4DefaultGateway() {
                return "";
            }

            @Override
            public String getIpv6DefaultGateway() {
                return "";
            }
        };
    }

    /**
     * Stands in for a host whose resolver does not answer until released.
     *
     * @param release    opens the resolver
     * @param lookups    counts the local host lookups started
     * @param address    what the lookup returns once released
     * @param cacheNanos how long the instance keeps a lookup's result
     */
    private static AbstractNetworkParams createStalledParams(CountDownLatch release, AtomicInteger lookups,
            @Nullable InetAddress address, long cacheNanos) {
        return createStalledParams(release, lookups, address, cacheNanos, 200L);
    }

    private static AbstractNetworkParams createStalledParams(CountDownLatch release, AtomicInteger lookups,
            @Nullable InetAddress address, long cacheNanos, long timeoutMillis) {
        return new AbstractNetworkParams() {
            @Override
            protected @Nullable InetAddress queryLocalHost() {
                lookups.incrementAndGet();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return address;
            }

            @Override
            protected long lookupTimeoutMillis() {
                return timeoutMillis;
            }

            @Override
            protected long lookupCacheNanos() {
                return cacheNanos;
            }

            @Override
            public String getIpv4DefaultGateway() {
                return "";
            }

            @Override
            public String getIpv6DefaultGateway() {
                return "";
            }
        };
    }

    @Test
    void testLookupThatDoesNotAnswerIsBoundedAndNotWaitedOnAgainAtOnce() {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger lookups = new AtomicInteger();
        // A long cache period, so the timed-out answer is certainly still kept when the second call reads it
        AbstractNetworkParams params = createStalledParams(release, lookups, null, TimeUnit.MINUTES.toNanos(1));
        try {
            long start = System.nanoTime();
            assertThat(params.getHostName(), is(""));
            long firstMillis = (System.nanoTime() - start) / 1_000_000L;
            assertThat("The first call should wait about the timeout", firstMillis, is(lessThan(2_000L)));
            start = System.nanoTime();
            assertThat(params.getDomainName(), is(""));
            long secondMillis = (System.nanoTime() - start) / 1_000_000L;
            assertThat("The timed-out result should be kept rather than waited for again", secondMillis,
                    is(lessThan(150L)));
            assertThat("A lookup still running should not be repeated", lookups.get(), is(1));
        } finally {
            release.countDown();
        }
    }

    @Test
    void testLookupThatFinishesLateSuppliesTheNextCaller() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger lookups = new AtomicInteger();
        InetAddress address = InetAddress.getByAddress("fixture-host.example", new byte[] { 127, 0, 0, 1 });
        AbstractNetworkParams params = createStalledParams(release, lookups, address,
                TimeUnit.MILLISECONDS.toNanos(100));
        assertThat(params.getHostName(), is(""));
        release.countDown();
        // Releasing the resolver lets the lookup finish without saying when, so poll, within a bound, for the next
        // caller to take the result it leaves once the memoizer period has passed
        String hostName = "";
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!"fixture-host".equals(hostName) && System.nanoTime() - deadline < 0) {
            Thread.sleep(150L);
            hostName = params.getHostName();
        }
        assertThat(hostName, is("fixture-host"));
        assertThat("The finished lookup should be read, not repeated", lookups.get(), is(1));
    }

    @Test
    void testConcurrentCallersEachWaitAtMostTheTimeout() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger lookups = new AtomicInteger();
        // No cache period, so every caller reaches the unfinished lookup rather than a kept answer. A longer timeout
        // than the other tests use leaves room for a slow VM to pause a thread without passing the limit below.
        AbstractNetworkParams params = createStalledParams(release, lookups, null, 0L, 500L);
        int callers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Long>> waits = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                waits.add(pool.submit(() -> {
                    long start = System.nanoTime();
                    params.getHostName();
                    return (System.nanoTime() - start) / 1_000_000L;
                }));
            }
            for (Future<Long> wait : waits) {
                // Queued behind each other they would take 500, 1000, 1500 and 2000 ms
                assertThat("Each caller should wait about one timeout, not queue behind the others", wait.get(),
                        is(lessThan(1_500L)));
            }
            assertThat("The callers should share one lookup", lookups.get(), is(1));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void testCanonicalNameLookupThatDoesNotAnswerIsBounded() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        InetAddress address = InetAddress.getByAddress("fixture-host.example", new byte[] { 127, 0, 0, 1 });
        List<String> askedFor = Collections.synchronizedList(new ArrayList<>());
        AbstractNetworkParams params = new AbstractNetworkParams() {
            @Override
            protected @Nullable InetAddress queryLocalHost() {
                return address;
            }

            @Override
            protected @Nullable String queryCanonicalName(@Nullable InetAddress localHost) {
                askedFor.add(localHost == null ? "null" : localHost.getHostName());
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "fixture-host.example";
            }

            @Override
            protected long lookupTimeoutMillis() {
                return 200L;
            }

            @Override
            public String getIpv4DefaultGateway() {
                return "";
            }

            @Override
            public String getIpv6DefaultGateway() {
                return "";
            }
        };
        try {
            long start = System.nanoTime();
            assertThat(params.getDomainName(), is(""));
            long millis = (System.nanoTime() - start) / 1_000_000L;
            assertThat("A canonical name lookup that stalls should be waited on about the timeout", millis,
                    is(lessThan(2_000L)));
            assertThat("The host name should not wait on the canonical name", params.getHostName(), is("fixture-host"));
            assertThat("The hook should be given the resolved local host", askedFor,
                    is(Collections.singletonList("fixture-host.example")));
        } finally {
            release.countDown();
        }
    }

    @Test
    void testDomainNameRecoversAfterALocalHostLookupRanOutOfTimeWhenResultsAreKeptForGood() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        InetAddress address = InetAddress.getByAddress("fixture-host.example", new byte[] { 127, 0, 0, 1 });
        AbstractNetworkParams params = new AbstractNetworkParams() {
            @Override
            protected @Nullable InetAddress queryLocalHost() {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return address;
            }

            @Override
            protected @Nullable String queryCanonicalName(@Nullable InetAddress localHost) {
                return localHost == null ? null : "fixture-host.example";
            }

            @Override
            protected long lookupTimeoutMillis() {
                return 200L;
            }

            @Override
            protected long lookupCacheNanos() {
                // A negative memoizer period, which keeps a finished result for good
                return -1L;
            }

            @Override
            public String getIpv4DefaultGateway() {
                return "";
            }

            @Override
            public String getIpv6DefaultGateway() {
                return "";
            }
        };
        assertThat(params.getDomainName(), is(""));
        release.countDown();
        // The local host lookup finishes without saying when, so poll, within a bound, for the domain name
        String domainName = "";
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!"fixture-host.example".equals(domainName) && System.nanoTime() - deadline < 0) {
            Thread.sleep(100L);
            domainName = params.getDomainName();
        }
        assertThat(domainName, is("fixture-host.example"));
    }

    @Test
    void testDomainNameLookupWithTheLocalHostDoesNotJoinOneStartedWithout() throws Exception {
        CountDownLatch hostRelease = new CountDownLatch(1);
        CountDownLatch withoutHostRelease = new CountDownLatch(1);
        InetAddress address = InetAddress.getByAddress("fixture-host.example", new byte[] { 127, 0, 0, 1 });
        AbstractNetworkParams params = new AbstractNetworkParams() {
            @Override
            protected @Nullable InetAddress queryLocalHost() {
                try {
                    hostRelease.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return address;
            }

            @Override
            protected @Nullable String queryCanonicalName(@Nullable InetAddress localHost) {
                if (localHost != null) {
                    return "fixture-host.example";
                }
                // A platform lookup without the local host that runs past its caller's timeout
                try {
                    withoutHostRelease.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }

            @Override
            protected long lookupTimeoutMillis() {
                return 200L;
            }

            @Override
            protected long lookupCacheNanos() {
                // A negative memoizer period, which keeps a finished result for good
                return -1L;
            }

            @Override
            public String getIpv4DefaultGateway() {
                return "";
            }

            @Override
            public String getIpv6DefaultGateway() {
                return "";
            }
        };
        try {
            assertThat(params.getDomainName(), is(""));
            hostRelease.countDown();
            // The lookup without the local host is still running; once the local host resolves, the name should come
            // from a lookup with it rather than from that one
            String domainName = "";
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (!"fixture-host.example".equals(domainName) && System.nanoTime() - deadline < 0) {
                Thread.sleep(100L);
                domainName = params.getDomainName();
            }
            assertThat(domainName, is("fixture-host.example"));
        } finally {
            withoutHostRelease.countDown();
        }
    }

    @Test
    void testHostAndDomainNotNull() {
        AbstractNetworkParams params = createParams();
        assertThat(params.getHostName(), is(notNullValue()));
        assertThat(params.getDomainName(), is(notNullValue()));
    }

    @Test
    void testUnresolvableLocalHostReportsTheSentinelRatherThanLocalhost() {
        AbstractNetworkParams params = createUnresolvableParams(new AtomicInteger());
        assertThat(params.getHostName(), is(emptyString()));
        assertThat(params.getDomainName(), is(emptyString()));
    }

    @Test
    void testBothNamesShareOneLocalHostLookup() {
        AtomicInteger lookups = new AtomicInteger();
        AbstractNetworkParams params = createUnresolvableParams(lookups);
        params.getHostName();
        params.getDomainName();
        // The JDK does not cache a failed lookup, so without memoization this would be 2.
        assertThat(lookups.get(), is(1));
    }

    @Test
    void testParseDnsServersReadsTheFirstThreeNameServers() {
        List<String> resolv = List.of("# Generated", "search example.com", "nameserver 192.168.1.1",
                "nameserver\t2001:db8::1", "nameserver   10.0.0.1 # office", "nameserver 10.0.0.2");
        assertThat(AbstractNetworkParams.parseDnsServers(resolv),
                is(new String[] { "192.168.1.1", "2001:db8::1", "10.0.0.1" }));
        assertThat(AbstractNetworkParams.parseDnsServers(resolv, Integer.MAX_VALUE).length, is(4));
    }

    @Test
    void testParseDnsServersStopsAtCommentsAndSkipsLinesWithoutAnAddress() {
        List<String> resolv = List.of("nameserver 1.1.1.1;primary", "nameserver 8.8.8.8#backup", "nameserver",
                "nameserver   ", "nameserver # none", "nameserver ;none", "#nameserver 9.9.9.9", " nameserver 9.9.9.9");
        assertThat(AbstractNetworkParams.parseDnsServers(resolv), is(new String[] { "1.1.1.1", "8.8.8.8" }));
    }

    @Test
    void testParseDnsServersNeedsWhitespaceAfterTheKeyword() {
        List<String> resolv = List.of("nameserverfoo 1.2.3.4", "nameservers 5.6.7.8", "nameserver 9.9.9.9");
        assertThat(AbstractNetworkParams.parseDnsServers(resolv), is(new String[] { "9.9.9.9" }));
    }

    @Test
    void testSearchGatewayFound() {
        List<String> lines = List.of("  route to: default", "  gateway: 192.168.1.1%en0", "  interface: en0");
        assertThat(AbstractNetworkParams.searchGateway(lines), is("192.168.1.1"));
    }

    @Test
    void testSearchGatewayNotFound() {
        assertThat(AbstractNetworkParams.searchGateway(Collections.emptyList()), is(""));
    }

    @Test
    void testToString() {
        String s = createParams().toString();
        assertThat(s, containsString("Host name:"));
        assertThat(s, containsString("10.0.0.1"));
        assertThat(s, containsString("::1"));
    }
}
