/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.openbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class OpenBsdOperatingSystemTest {

    @Test
    void testCountThreadsByPid() {
        // ps -axHo pid prints one row per thread, right-aligned under its header
        List<String> psThreads = List.of("  PID", "    1", " 4242", " 4242", " 4242", "77001", "");
        Map<String, String> counts = OpenBsdOperatingSystem.countThreadsByPid(psThreads);
        assertThat(counts.get("1"), is("1"));
        assertThat(counts.get("4242"), is("3"));
        assertThat(counts.get("77001"), is("1"));
        assertThat(counts.size(), is(3));
    }

    @Test
    void testCountThreadsByPidEmpty() {
        assertThat(OpenBsdOperatingSystem.countThreadsByPid(Collections.emptyList()), is(anEmptyMap()));
        assertThat(OpenBsdOperatingSystem.countThreadsByPid(List.of("  PID")), is(anEmptyMap()));
    }
}
