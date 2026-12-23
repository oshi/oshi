/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.netbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.util.tuples.Quartet;

class NetBsdVirtualMemoryTest {

    @Test
    void testParseVmstatLargeCounters() {
        Quartet<Long, Long, Long, Long> swap = NetBsdVirtualMemory.parseVmstat(List.of("4294967296 swap pages",
                "3000000000 swap pages in use", "2147483648 pagein requests", "4294967297 pageout requests"));
        assertThat(swap.getA(), is(3_000_000_000L));
        assertThat(swap.getB(), is(4_294_967_296L));
        assertThat(swap.getC(), is(2_147_483_648L));
        assertThat(swap.getD(), is(4_294_967_297L));
    }

    @Test
    void testParseVmstatMissingCounters() {
        Quartet<Long, Long, Long, Long> swap = NetBsdVirtualMemory.parseVmstat(List.of("     4096 bytes per page",
                "    12345 swap pages", "       17 swap pages in use", "       23 pageout requests"));
        assertThat(swap.getA(), is(17L));
        assertThat(swap.getB(), is(12_345L));
        assertThat(swap.getC(), is(0L));
        assertThat(swap.getD(), is(23L));
    }
}
