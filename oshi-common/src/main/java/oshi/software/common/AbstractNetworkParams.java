/*
 * Copyright 2017-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static oshi.util.Memoizer.defaultExpiration;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.GuardedBy;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.NetworkParams;
import oshi.util.ExceptionUtil;
import oshi.util.FileUtil;
import oshi.util.GlobalConfig;
import oshi.util.ParseUtil;

/**
 * Common NetworkParams implementation.
 */
@ThreadSafe
public abstract class AbstractNetworkParams implements NetworkParams {

    private static final Logger LOG = LoggerFactory.getLogger(AbstractNetworkParams.class);

    private static final Pattern SERVER_VALUE_DELIM = Pattern.compile("[ \t#;]");

    /**
     * Default constructor.
     */
    protected AbstractNetworkParams() {
    }

    private static final String NAMESERVER = "nameserver";

    // The local host's address carries its host name; the canonical name takes a second, reverse lookup. They are
    // bounded separately, so a reverse lookup that stalls does not withhold a host name already known.
    private final BoundedLookup<InetAddress> localHost = new BoundedLookup<>("oshi-hostname-lookup");
    private final BoundedLookup<String> canonicalName = new BoundedLookup<>("oshi-canonical-name-lookup");
    // Asked when the local host did not resolve. Kept apart, so a caller that has the local host never joins it
    private final BoundedLookup<String> canonicalNameWithoutHost = new BoundedLookup<>("oshi-canonical-name-lookup");

    @Override
    public String getDomainName() {
        InetAddress addr = this.localHost.get(this::queryLocalHost, lookupTimeoutMillis(), lookupCacheNanos());
        if (addr == null) {
            // Asked even so, as a platform may find the name without the local host. That answer is not kept for good,
            // so the name is asked again once the local host resolves after a lookup that ran out of time.
            return ParseUtil.getStringValueOrEmpty(this.canonicalNameWithoutHost.get(() -> queryCanonicalName(null),
                    lookupTimeoutMillis(), Math.max(lookupCacheNanos(), 0L)));
        }
        return ParseUtil.getStringValueOrEmpty(
                this.canonicalName.get(() -> queryCanonicalName(addr), lookupTimeoutMillis(), lookupCacheNanos()));
    }

    /**
     * Resolves the local host's canonical name, which {@link #getDomainName()} reports. {@link #getDomainName()} calls
     * this on a separate thread, bounds the wait for it and memoizes the result, as it does the local host lookup, so
     * an override may block on the resolver. This default looks the local host's address up in reverse; a platform with
     * a native resolver may instead look its name up forward.
     *
     * @param localHost the local host, as {@link #queryLocalHost()} resolved it, or {@code null} if it did not resolve
     *                  or did not resolve in time
     * @return the canonical name, or {@code null} or the empty string if it does not resolve
     */
    protected @Nullable String queryCanonicalName(@Nullable InetAddress localHost) {
        return localHost == null ? null : localHost.getCanonicalHostName();
    }

    @Override
    public String getHostName() {
        InetAddress addr = this.localHost.get(this::queryLocalHost, lookupTimeoutMillis(), lookupCacheNanos());
        if (addr == null) {
            return "";
        }
        // The address the local host lookup returns holds its name, so reading it needs no further lookup
        String hn = addr.getHostName();
        int dot = hn.indexOf('.');
        if (dot == -1) {
            return hn;
        }
        return hn.substring(0, dot);
    }

    /**
     * Gets the longest time to wait for the local host's names, from the {@code oshi.os.hostname.lookup.timeout}
     * configuration.
     *
     * @return the timeout in milliseconds
     */
    protected long lookupTimeoutMillis() {
        return GlobalConfig.get(GlobalConfig.OSHI_OS_HOSTNAME_LOOKUP_TIMEOUT, 500);
    }

    /**
     * Gets how long to keep a name lookup's result, including the empty answer of one that did not finish in time, from
     * when the call returns: the memoizer's period.
     *
     * @return the period in nanoseconds; negative to keep a finished result for good
     */
    protected long lookupCacheNanos() {
        return defaultExpiration();
    }

    /**
     * A name lookup whose callers wait no longer than a timeout. Its result, including the {@code null} of a lookup
     * that failed or did not finish in time, is kept for the memoizer's period from when the call returns, so a
     * resolver that does not answer costs a caller one timeout per period rather than one per call. A lookup that is
     * still running when the period ends is waited on again rather than repeated, so it holds one thread, and one that
     * finished after its caller stopped waiting supplies its result to the next.
     *
     * @param <T> the type of the result
     */
    @ThreadSafe
    private static final class BoundedLookup<T> {
        private final String threadName;
        @GuardedBy("this")
        private @Nullable FutureTask<@Nullable T> pending;
        @GuardedBy("this")
        private @Nullable T result;
        @GuardedBy("this")
        private long expiresAt;
        @GuardedBy("this")
        private boolean hasResult;
        // A negative memoizer period means a result is never refreshed, which holds only for a lookup that finished
        @GuardedBy("this")
        private boolean keepForever;

        private BoundedLookup(String threadName) {
            this.threadName = threadName;
        }

        /**
         * Gets the result of the lookup, starting it if none is running and no result is current. Callers wait for the
         * lookup outside this object's lock, so each waits at most the timeout from its own call, however many are
         * waiting.
         *
         * @param lookup        the lookup to run if one must be started
         * @param timeoutMillis the longest time to wait for it
         * @param ttlNanos      how long to keep the result from when the call returns; negative to keep a finished
         *                      result for good
         * @return the result, or {@code null} if the lookup failed or did not finish in time
         */
        // The stored task is compared by identity: is it still the one this caller waited on
        @SuppressWarnings("ReferenceEquality")
        private @Nullable T get(Callable<@Nullable T> lookup, long timeoutMillis, long ttlNanos) {
            FutureTask<@Nullable T> task;
            synchronized (this) {
                if (this.hasResult && (this.keepForever || System.nanoTime() - this.expiresAt < 0)) {
                    return this.result;
                }
                task = this.pending;
                if (task == null) {
                    task = new FutureTask<>(lookup);
                    // Its own thread, so another lookup that is stuck cannot delay this one, and a daemon, so a lookup
                    // the resolver never answers cannot keep the JVM alive
                    Thread thread = new Thread(task, this.threadName);
                    thread.setDaemon(true);
                    thread.start();
                    this.pending = task;
                }
            }
            T value = null;
            boolean finished = true;
            try {
                value = task.get(timeoutMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                finished = false;
                LOG.debug("Name lookup did not finish within {} ms", timeoutMillis);
            } catch (ExecutionException e) {
                LOG.debug("Name lookup failed", e);
            } catch (InterruptedException e) {
                finished = false;
                Thread.currentThread().interrupt();
            }
            synchronized (this) {
                if (!finished && task.isDone()) {
                    // It finished after this caller stopped waiting, perhaps already recorded by another caller; take
                    // its result rather than overwrite that one with an empty answer
                    value = doneValue(task);
                    finished = true;
                }
                if (finished && this.pending == task) {
                    this.pending = null;
                }
                this.result = value;
                this.hasResult = true;
                // An unfinished lookup's answer is kept only for a non-negative period, as keeping it forever would
                // leave the name unresolved for good
                this.keepForever = finished && ttlNanos < 0;
                this.expiresAt = System.nanoTime() + Math.max(ttlNanos, 0L);
                return value;
            }
        }

        private static <T> @Nullable T doneValue(FutureTask<@Nullable T> task) {
            try {
                return task.get();
            } catch (ExecutionException e) {
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
    }

    /**
     * Resolves the local host, the source for both the host name and the domain name when the platform has no better
     * one. {@link #getHostName()} and {@link #getDomainName()} call this on a separate thread, bound the wait for it,
     * and memoize the names, because the JDK does not cache a failed lookup and both names would otherwise pay a full
     * failing DNS round trip apiece.
     *
     * @return the local host, or {@code null} if it does not resolve, in which case both names report the empty-string
     *         sentinel
     */
    protected @Nullable InetAddress queryLocalHost() {
        try {
            return InetAddress.getLocalHost();
        } catch (UnknownHostException e) {
            // Deliberately not falling back to InetAddress.getLoopbackAddress(): its name and canonical name are
            // "localhost", which is a fabricated answer for a host whose own name does not resolve.
            LOG.debug("Unknown host exception when getting address of local host", e);
            return null;
        }
    }

    @Override
    public String[] getDnsServers() {
        return parseDnsServers(FileUtil.readFile("/etc/resolv.conf"));
    }

    /**
     * Parses the first three {@code nameserver} entries of a {@code resolv.conf} file, as the resolver uses.
     *
     * @param resolv the lines of the file
     * @return the name server addresses
     */
    protected static String[] parseDnsServers(List<String> resolv) {
        return parseDnsServers(resolv, 3);
    }

    /**
     * Parses up to a given number of {@code nameserver} entries of a {@code resolv.conf} file.
     *
     * @param resolv        the lines of the file
     * @param maxNameServer the most entries to return
     * @return the name server addresses
     */
    protected static String[] parseDnsServers(List<String> resolv, int maxNameServer) {
        String key = NAMESERVER;
        List<String> servers = new ArrayList<>();
        for (int i = 0; i < resolv.size() && servers.size() < maxNameServer; i++) {
            String line = resolv.get(i);
            // Like the resolver, require a space or tab after the keyword, so "nameserverfoo" is not a match.
            if (line.startsWith(key) && line.length() > key.length()
                    && (line.charAt(key.length()) == ' ' || line.charAt(key.length()) == '\t')) {
                String value = ParseUtil.trimLeadingWhitespace(line.substring(key.length()));
                if (!value.isEmpty() && value.charAt(0) != '#' && value.charAt(0) != ';') {
                    String val = SERVER_VALUE_DELIM.split(value, 2)[0];
                    servers.add(val);
                }
            }
        }
        return servers.toArray(new String[0]);
    }

    /**
     * Convenience method to parse the output of the `route` command. While the command arguments vary between OS's the
     * output is consistently parsable.
     *
     * @param lines output of OS-specific route command
     * @return default gateway
     */
    protected static String searchGateway(List<String> lines) {
        for (String line : lines) {
            String leftTrimmed = ParseUtil.trimLeadingWhitespace(line);
            if (leftTrimmed.startsWith("gateway:")) {
                String[] split = ParseUtil.whitespaces.split(leftTrimmed, -1);
                if (split.length < 2) {
                    return "";
                }
                return split[1].split("%", -1)[0];
            }
        }
        return "";
    }

    /**
     * Maps interface names to their indices, for the platforms whose routing table publishes only a name.
     * <p>
     * Enumerating the interfaces is not free, so callers should invoke this once per routing table read rather than
     * once per route.
     *
     * @return a map of interface name to index, empty if the interfaces could not be enumerated
     */
    protected static Map<String, Integer> queryInterfaceIndexByName() {
        Map<String, Integer> map = new HashMap<>();
        for (NetworkInterface netIf : queryNetworkInterfaces()) {
            map.put(netIf.getName(), netIf.getIndex());
        }
        return map;
    }

    /**
     * Maps interface indices to their names, for the platforms whose routing table publishes only an index.
     * <p>
     * Enumerating the interfaces is not free, so callers should invoke this once per routing table read rather than
     * once per route.
     *
     * @return a map of interface index to name, empty if the interfaces could not be enumerated
     */
    protected static Map<Integer, String> queryInterfaceNameByIndex() {
        Map<Integer, String> map = new HashMap<>();
        for (NetworkInterface netIf : queryNetworkInterfaces()) {
            map.put(netIf.getIndex(), netIf.getName());
        }
        return map;
    }

    private static List<NetworkInterface> queryNetworkInterfaces() {
        return ExceptionUtil.getOrDefault(() -> {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            return interfaces == null ? Collections.<NetworkInterface>emptyList() : Collections.list(interfaces);
        }, Collections.<NetworkInterface>emptyList(), LOG, "Socket exception when retrieving interfaces");
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT,
                "Host name: %s, Domain name: %s, DNS servers: %s, IPv4 Gateway: %s, IPv6 Gateway: %s",
                this.getHostName(), this.getDomainName(), Arrays.toString(this.getDnsServers()),
                this.getIpv4DefaultGateway(), this.getIpv6DefaultGateway());

    }
}
