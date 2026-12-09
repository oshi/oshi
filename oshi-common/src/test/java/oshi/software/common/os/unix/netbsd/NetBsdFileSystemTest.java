/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.util.tuples.Pair;

class NetBsdFileSystemTest {

    @Test
    void testParsePstatTotalFiles() {
        // Captured from pstat -T on NetBSD 10.1, run as an unprivileged user
        List<String> lines = Arrays.asList("1100/10000 files", " 747531 vnodes", "no swap devices configured");
        assertCounts(NetBsdFileSystem.parsePstatFiles(lines), 1100L, 10_000L);
        // Each count is printed with %3d, so a small one is padded
        assertCounts(NetBsdFileSystem.parsePstatFiles(Arrays.asList(" 42/100 files")), 42L, 100L);
        // The vnode line has no slash, and the open-files header from pstat -f is a different count
        assertCounts(NetBsdFileSystem.parsePstatFiles(Arrays.asList(" 747531 vnodes", "179/10000 open files")), 0L, 0L);
        assertCounts(NetBsdFileSystem.parsePstatFiles(Collections.emptyList()), 0L, 0L);
    }

    private static void assertCounts(Pair<Long, Long> counts, long open, long max) {
        assertThat(counts.getA(), is(open));
        assertThat(counts.getB(), is(max));
    }
}
