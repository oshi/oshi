/*
 * Copyright 2019-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;

/**
 * A memoized function stores the output corresponding to some set of specific inputs. Subsequent calls with remembered
 * inputs return the remembered result rather than recalculating it.
 */
@ThreadSafe
public final class Memoizer {

    private static final Supplier<Long> DEFAULT_EXPIRATION_NANOS = memoize(Memoizer::queryExpirationConfig,
            TimeUnit.MINUTES.toNanos(1));

    private Memoizer() {
    }

    private static long queryExpirationConfig() {
        return TimeUnit.MILLISECONDS.toNanos(GlobalConfig.get(GlobalConfig.OSHI_UTIL_MEMOIZER_EXPIRATION, 300));
    }

    /**
     * Expiration for slowly-changing hardware state (e.g., connected displays) in nanoseconds. Default is 3 seconds.
     *
     * @return The number of nanoseconds to keep memoized values before refreshing
     */
    public static long slowExpiration() {
        return TimeUnit.SECONDS.toNanos(3);
    }

    /**
     * Gets the expiration for installed apps cache.
     *
     * @return the expiration in nanoseconds
     */
    public static long installedAppsExpiration() {
        return TimeUnit.MINUTES.toNanos(1);
    }

    /**
     * Default expiration of memoized values in nanoseconds, which will refresh after this time elapses. Update by
     * setting {@link GlobalConfig} property <code>oshi.util.memoizer.expiration</code> to a value in milliseconds.
     *
     * @return The number of nanoseconds to keep memoized values before refreshing
     */
    public static long defaultExpiration() {
        return DEFAULT_EXPIRATION_NANOS.get();
    }

    /**
     * Store a supplier in a delegate function to be computed once, and only again after time to live (ttl) has expired.
     *
     * @param <T>      The type of object supplied
     * @param original The {@link Supplier} to memoize
     * @param ttlNanos Time in nanoseconds to retain calculation. If negative, retain indefinitely.
     * @return A memoized version of the supplier
     */
    public static <T extends @Nullable Object> Supplier<T> memoize(Supplier<T> original, long ttlNanos) {
        // Adapted from Guava's ExpiringMemoizingSupplier
        return new Supplier<T>() {
            private final Supplier<T> delegate = original;
            // NullAway.Init: populated lazily on first get(); a non-zero expirationNanos implies it has been set
            @SuppressWarnings({ "java:S3077", "NullAway.Init" }) // holder is swapped wholesale, never mutated in place
            private volatile T value;
            private volatile long expirationNanos;

            @Override
            public T get() {
                long nanos = expirationNanos;
                long now = System.nanoTime();
                if (nanos == 0 || (ttlNanos >= 0 && now - nanos >= 0)) {
                    synchronized (this) {
                        if (nanos == expirationNanos) { // recheck for lost race
                            T t = delegate.get();
                            value = t;
                            nanos = now + ttlNanos;
                            expirationNanos = (nanos == 0) ? 1 : nanos;
                            return t;
                        }
                    }
                }
                return value;
            }
        };
    }

    /**
     * Store a supplier in a delegate function to be computed only once.
     *
     * @param <T>      The type of object supplied
     * @param original The {@link Supplier} to memoize
     * @return A memoized version of the supplier
     */
    public static <T extends @Nullable Object> Supplier<T> memoize(Supplier<T> original) {
        return memoize(original, -1L);
    }

    /**
     * Store a supplier in a delegate function to be computed until it supplies a valid value, which is then retained
     * indefinitely. Until then each value is retained for the retry time, so a source that is failing is asked again
     * only that often. Use this for a value that does not change once it has been read, where a failed read is worth
     * repeating.
     *
     * @param <T>        The type of object supplied
     * @param original   The {@link Supplier} to memoize
     * @param valid      Tests whether a supplied value is one to retain indefinitely
     * @param retryNanos Time in nanoseconds to retain a value that is not valid before computing it again
     * @return A memoized version of the supplier
     */
    public static <T extends Object> Supplier<T> memoizeOnceValid(Supplier<T> original, Predicate<T> valid,
            long retryNanos) {
        Supplier<T> retrying = memoize(original, retryNanos);
        return new Supplier<T>() {
            @SuppressWarnings("java:S3077") // holder is swapped wholesale, never mutated in place
            private volatile @Nullable T kept;

            @Override
            public T get() {
                T t = kept;
                if (t == null) {
                    t = retrying.get();
                    if (valid.test(t)) {
                        kept = t;
                    }
                }
                return t;
            }
        };
    }
}
