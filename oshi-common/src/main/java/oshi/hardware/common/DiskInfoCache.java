/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.util.tuples.Pair;

/**
 * Holds per-disk details that are slow to read and do not change while the same disks are attached, such as the model,
 * serial number and partition table, so a disk listing can skip the commands that read them. The details are read again
 * whenever the set of disk names differs from the one they were read for.
 * <p>
 * A read is kept only if it is complete: it has details for every disk, and none of them came from a command that
 * failed. Otherwise it is returned for this listing and the next listing reads again.
 *
 * @param <T> the per-disk details
 */
@ThreadSafe
public final class DiskInfoCache<T> {

    private final Predicate<T> complete;
    private volatile @Nullable Pair<Set<String>, Map<String, T>> cached; // NOSONAR java:S3077 - immutable snapshot

    /**
     * Creates a cache.
     *
     * @param complete whether one disk's details were read without a failure
     */
    public DiskInfoCache(Predicate<T> complete) {
        this.complete = complete;
    }

    /**
     * Returns the details for the given disks, reading them only if the set of names has changed since the last
     * complete read.
     *
     * @param names  the names of the disks attached now
     * @param loader reads the details for a set of disk names
     * @return the details, by disk name
     */
    public Map<String, T> get(Set<String> names, Function<Set<String>, Map<String, T>> loader) {
        Pair<Set<String>, Map<String, T>> current = cached;
        if (current != null && current.getA().equals(names)) {
            return current.getB();
        }
        Set<String> key = Collections.unmodifiableSet(new HashSet<>(names));
        Map<String, T> details = Collections.unmodifiableMap(loader.apply(key));
        // An incomplete read replaces the old snapshot too, so a disk that reappears under an old name is read again
        cached = details.keySet().containsAll(key) && details.values().stream().allMatch(complete)
                ? new Pair<>(key, details)
                : null;
        return details;
    }
}
