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

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.util.tuples.Pair;

/**
 * Holds per-disk details that are slow to read and do not change while the same disks are attached, such as the model,
 * serial number and partition table, so a disk listing can skip the commands that read them. The details are read again
 * whenever the set of disk names differs from the one they were read for.
 *
 * @param <T> the per-disk details
 */
@ThreadSafe
public final class DiskInfoCache<T> {

    private volatile @Nullable Pair<Set<String>, Map<String, T>> cached;

    /**
     * Returns the details for the given disks, reading them only if the set of names has changed since the last read.
     *
     * @param names  the names of the disks attached now
     * @param loader reads the details for a set of disk names
     * @return the details, by disk name
     */
    public Map<String, T> get(Set<String> names, Function<Set<String>, Map<String, T>> loader) {
        Pair<Set<String>, Map<String, T>> current = cached;
        if (current == null || !current.getA().equals(names)) {
            Set<String> key = Collections.unmodifiableSet(new HashSet<>(names));
            current = new Pair<>(key, Collections.unmodifiableMap(loader.apply(key)));
            cached = current;
        }
        return current.getB();
    }
}
