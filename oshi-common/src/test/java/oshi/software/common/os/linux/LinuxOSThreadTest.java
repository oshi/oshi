/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

class LinuxOSThreadTest {

    @Test
    void testParseStatName() {
        assertThat(LinuxOSThread.parseStatName("4321 (GC Thread#0) S 1 4300 4300 0 -1 4194368", "status"),
                is("GC Thread#0"));
        // A name may hold parentheses, spaces and a backslash, which status would print doubled
        assertThat(LinuxOSThread.parseStatName("4322 (a (b) \\c) R 1 4300", "status"), is("a (b) \\c"));
        assertThat(LinuxOSThread.parseStatName("4323 () S 1", "status"), is(""));
    }

    @Test
    void testParseStatNameFallsBack() {
        assertThat(LinuxOSThread.parseStatName("", "status"), is("status"));
        assertThat(LinuxOSThread.parseStatName("4321 no name here", "status"), is("status"));
        assertThat(LinuxOSThread.parseStatName(") reversed (", "status"), is("status"));
    }
}
