/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.openbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.software.common.os.unix.bsd.BsdPsKeyword;

class OpenBsdOperatingSystemTest {

    @Test
    void testCountThreadsByPid() {
        // ps -axHo pid prints one row per thread, right-aligned under its header
        List<String> psThreads = List.of("  PID", "    1", " 4242", " 4242", " 4242", "77001", "");
        Map<String, Integer> counts = OpenBsdOperatingSystem.countThreadsByPid(psThreads);
        assertThat(counts.get("1"), is(1));
        assertThat(counts.get("4242"), is(3));
        assertThat(counts.get("77001"), is(1));
        assertThat(counts.size(), is(3));
    }

    @Test
    void testPutThreadCount() {
        Map<String, Integer> counts = Map.of("4242", 3);
        Map<BsdPsKeyword, String> listed = new EnumMap<>(BsdPsKeyword.class);
        listed.put(BsdPsKeyword.PID, "4242");
        OpenBsdOperatingSystem.putThreadCount(listed, counts);
        assertThat(listed.get(BsdPsKeyword.NLWP), is("3"));
        // Missing from the thread listing, as a zombie or the listing's own ps is: one thread, and no ps to count them
        Map<BsdPsKeyword, String> exited = new EnumMap<>(BsdPsKeyword.class);
        exited.put(BsdPsKeyword.PID, "5150");
        OpenBsdOperatingSystem.putThreadCount(exited, counts);
        assertThat(exited.get(BsdPsKeyword.NLWP), is("1"));
        // The thread listing failed: no count, so the process runs its own query
        Map<BsdPsKeyword, String> unlisted = new EnumMap<>(BsdPsKeyword.class);
        unlisted.put(BsdPsKeyword.PID, "4242");
        OpenBsdOperatingSystem.putThreadCount(unlisted, Collections.emptyMap());
        assertThat(unlisted.containsKey(BsdPsKeyword.NLWP), is(false));
    }

    @Test
    void testCountThreadsByPidEmpty() {
        assertThat(OpenBsdOperatingSystem.countThreadsByPid(Collections.emptyList()), is(anEmptyMap()));
        assertThat(OpenBsdOperatingSystem.countThreadsByPid(List.of("  PID")), is(anEmptyMap()));
    }
}
