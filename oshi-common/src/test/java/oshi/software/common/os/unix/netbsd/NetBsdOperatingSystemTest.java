/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

class NetBsdOperatingSystemTest {

    @Test
    void testParseProcessIdLink() {
        // procfs's curproc link names the reading process's directory, relative or absolute
        assertThat(NetBsdOperatingSystem.parseProcessIdLink("4321"), is(4321));
        assertThat(NetBsdOperatingSystem.parseProcessIdLink("/proc/4321"), is(4321));
        assertThat(NetBsdOperatingSystem.parseProcessIdLink(null), is(0));
        assertThat(NetBsdOperatingSystem.parseProcessIdLink("curproc"), is(0));
    }
}
