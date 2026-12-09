/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import oshi.driver.common.unix.aix.AixPerfstatProcess;

class AixProcessTableTest {

    private static final long TTL = 300L;

    private final AtomicLong clock = new AtomicLong(-1_000_000L);
    private final AtomicInteger fullReads = new AtomicInteger();
    private final AtomicInteger singleReads = new AtomicInteger();
    private final AixPerfstatProcess[] processes = IntStream.rangeClosed(1, 100).mapToObj(AixProcessTableTest::stat)
            .toArray(AixPerfstatProcess[]::new);

    private static AixPerfstatProcess stat(int pid) {
        AixPerfstatProcess p = new AixPerfstatProcess();
        p.pid = pid;
        return p;
    }

    private AixProcessTable table(long ttl) {
        return new AixProcessTable(() -> {
            fullReads.incrementAndGet();
            return processes;
        }, pid -> {
            singleReads.incrementAndGet();
            return pid >= 1 && pid <= 100 ? stat(pid) : null;
        }, ttl, clock::get);
    }

    @Test
    void testIsolatedLookupsQueryOneProcess() {
        AixProcessTable table = table(TTL);
        for (int i = 0; i < 50; i++) {
            AixPerfstatProcess p = table.get(7);
            assertNotNull(p);
            assertThat((int) p.pid, is(7));
            assertThat(table.get(101), is(nullValue()));
            // One poll per window
            clock.addAndGet(TTL);
        }
        assertThat(fullReads.get(), is(0));
        assertThat(singleReads.get(), is(100));
    }

    @Test
    void testManyLookupsReadTheTable() {
        AixProcessTable table = table(TTL);
        for (int pid = 1; pid <= 100; pid++) {
            AixPerfstatProcess p = table.get(pid);
            assertNotNull(p);
            assertThat((int) p.pid, is(pid));
        }
        assertThat(singleReads.get(), is(AixProcessTable.MAX_SINGLE_QUERIES));
        assertThat(fullReads.get(), is(1));
        assertThat(table.get(101), is(nullValue()));
        assertThat(fullReads.get(), is(1));
    }

    @Test
    void testLookupsUseAFreshTable() {
        AixProcessTable table = table(TTL);
        assertThat(table.getAll().length, is(100));
        assertThat(table.getAll().length, is(100));
        assertNotNull(table.get(42));
        assertThat(fullReads.get(), is(1));
        assertThat(singleReads.get(), is(0));
        // Once the table expires, lookups go back to single queries
        clock.addAndGet(TTL);
        assertNotNull(table.get(42));
        assertThat(singleReads.get(), is(1));
        assertThat(table.getAll().length, is(100));
        assertThat(fullReads.get(), is(2));
    }

    @Test
    void testNegativeTtlKeepsTheTable() {
        AixProcessTable table = table(-1L);
        table.getAll();
        clock.addAndGet(1_000_000_000L);
        assertNotNull(table.get(42));
        table.getAll();
        assertThat(fullReads.get(), is(1));
        assertThat(singleReads.get(), is(0));
    }
}
