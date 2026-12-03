/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.util.tuples.Pair;

class SolarisVirtualMemoryTest {

    @Test
    void testSumKstatLong() {
        List<String> kstat = List.of(//
                "cpu_stat:0:cpu_stat0:pgswapin\t42", //
                "cpu_stat:1:cpu_stat1:pgswapin\t18");
        assertThat(SolarisVirtualMemory.sumKstatLong(kstat), is(60L));
    }

    @Test
    void testSumKstatLongEmpty() {
        assertThat(SolarisVirtualMemory.sumKstatLong(Collections.emptyList()), is(0L));
    }

    @Test
    void testParseSwapInfo() {
        // swap -lk columns: swapfile dev swaplo blocks free
        List<String> swap = List.of(//
                "swapfile                 dev    swaplo   blocks     free", //
                "/dev/zvol/dsk/rpool/swap 256,1       8K 1048576K  532480K");
        Pair<Long, Long> result = SolarisVirtualMemory.parseSwapInfo(swap);
        // total = 1048576 * 1024
        assertThat(result.getB(), is(1048576L * 1024L));
        // used = (1048576 - 532480) * 1024
        assertThat(result.getA(), is((1048576L - 532480L) * 1024L));
    }

    @Test
    void testParseSwapInfoMultipleAreas() {
        // Every area counts, not just the first: a host may swap to several devices or files
        List<String> swap = List.of(//
                "swapfile                 dev    swaplo   blocks     free", //
                "/dev/zvol/dsk/rpool/swap 256,1       8K 1048576K  532480K", //
                "/dev/dsk/c0t0d0s1        32,1        8K  524288K  524288K", //
                "/export/swapfile           -         8K  131072K   65536K");
        Pair<Long, Long> result = SolarisVirtualMemory.parseSwapInfo(swap);
        assertThat(result.getB(), is((1048576L + 524288L + 131072L) * 1024L));
        assertThat(result.getA(), is((1048576L + 524288L + 131072L - 532480L - 524288L - 65536L) * 1024L));
    }

    @Test
    void testParseSwapInfoNoSwap() {
        // No swap configured prints the header alone, or a message, or nothing at all
        assertZeroSwap(Collections.emptyList());
        assertZeroSwap(List.of("No swap devices configured"));
        assertZeroSwap(List.of("swapfile                 dev    swaplo   blocks     free"));
    }

    private static void assertZeroSwap(List<String> swapLines) {
        Pair<Long, Long> result = SolarisVirtualMemory.parseSwapInfo(swapLines);
        assertThat(result.getA(), is(0L));
        assertThat(result.getB(), is(0L));
    }
}
