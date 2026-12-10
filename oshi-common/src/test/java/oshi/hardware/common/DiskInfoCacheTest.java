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
    void testIncompleteReadIsNotKept() {
        // Details marked failed, or a listed disk with none, are read again on the next listing
        DiskInfoCache<String> cache = new DiskInfoCache<>(details -> !details.isEmpty());
        AtomicInteger reads = new AtomicInteger();
        Map<String, String> failed = new HashMap<>();
        failed.put("hdisk0", "");
        cache.get(Set.of("hdisk0"), names -> {
            reads.incrementAndGet();
            return failed;
        });
        cache.get(Set.of("hdisk0", "hdisk1"), names -> {
            reads.incrementAndGet();
            return Map.of("hdisk0", "model");
        });
        Function<Set<String>, Map<String, String>> good = names -> {
            reads.incrementAndGet();
            return Map.of("hdisk0", "model", "hdisk1", "model");
        };
        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), good).size(), is(2));
        assertThat(cache.get(Set.of("hdisk0", "hdisk1"), good).size(), is(2));
        assertThat(reads.get(), is(3));
    }
}
