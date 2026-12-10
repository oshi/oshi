/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

class DiskInfoCacheTest {

    @Test
    void testReadsAgainOnlyWhenDisksChange() {
        DiskInfoCache<String> cache = new DiskInfoCache<>(details -> true);
        AtomicInteger reads = new AtomicInteger();
        Function<Set<String>, Map<String, String>> loader = names -> {
            reads.incrementAndGet();
            Map<String, String> details = new HashMap<>();
            for (String name : names) {
                details.put(name, name + " model " + reads.get());
            }
            return details;
        };

        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), loader).get("hdisk0"), is("hdisk0 model 1"));
        // The same disks, in any order, reuse the first read
        assertThat(cache.get(Set.of("hdisk1", "hdisk0"), loader).get("hdisk1"), is("hdisk1 model 1"));
        assertThat(reads.get(), is(1));

        // A disk added or removed reads them all again
        assertThat(cache.get(Set.of("hdisk0", "hdisk1", "hdisk2"), loader).get("hdisk2"), is("hdisk2 model 2"));
        assertThat(cache.get(Set.of("hdisk0"), loader).get("hdisk0"), is("hdisk0 model 3"));
        assertThat(reads.get(), is(3));
    }

    @Test
    void testFailedDetailsAreReadAgain() {
        // Details from a failed command are not kept, so the same disks are read again
        DiskInfoCache<String> cache = new DiskInfoCache<>(details -> !details.isEmpty());
        AtomicInteger reads = new AtomicInteger();
        Function<Set<String>, Map<String, String>> loader = names -> Map.of("hdisk0",
                reads.incrementAndGet() == 1 ? "" : "model");
        assertThat(cache.get(Set.of("hdisk0"), loader).get("hdisk0"), is(""));
        assertThat(cache.get(Set.of("hdisk0"), loader).get("hdisk0"), is("model"));
        assertThat(cache.get(Set.of("hdisk0"), loader).get("hdisk0"), is("model"));
        assertThat(reads.get(), is(2));
    }

    @Test
    void testMissingDiskIsReadAgain() {
        // A read with no details for a listed disk is not kept
        DiskInfoCache<String> cache = new DiskInfoCache<>(details -> true);
        AtomicInteger reads = new AtomicInteger();
        Function<Set<String>, Map<String, String>> loader = names -> reads.incrementAndGet() == 1
                ? Map.of("hdisk0", "model")
                : Map.of("hdisk0", "model", "hdisk1", "model");
        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), loader).size(), is(1));
        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), loader).size(), is(2));
        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), loader).size(), is(2));
        assertThat(reads.get(), is(2));
    }

    @Test
    void testIncompleteReadDropsOldDetails() {
        // hdisk0 is removed, the read for the remaining disk fails, and a replacement hdisk0 appears: it is read
        // rather than given the removed disk's details
        DiskInfoCache<String> cache = new DiskInfoCache<>(details -> !details.isEmpty());
        AtomicInteger reads = new AtomicInteger();
        cache.get(Set.of("hdisk0", "hdisk1"), names -> {
            reads.incrementAndGet();
            return Map.of("hdisk0", "old", "hdisk1", "model");
        });
        cache.get(Set.of("hdisk1"), names -> {
            reads.incrementAndGet();
            return Map.of("hdisk1", "");
        });
        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), names -> {
            reads.incrementAndGet();
            return Map.of("hdisk0", "new", "hdisk1", "model");
        }).get("hdisk0"), is("new"));
        assertThat(reads.get(), is(3));
    }
}
