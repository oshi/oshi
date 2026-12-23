/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.freebsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import oshi.util.Memoizer;
import oshi.util.tuples.Pair;

class FreeBsdHWDiskStoreTest {

    // Captured from FreeBSD 16-CURRENT
    private static final String IOSTAT = """
                                    extended device statistics
            device           r/i         w/i         kr/i         kw/i qlen   tsvc_t/i      sb/i
            da0         463060.0     49535.0    7461196.5    1164728.0    2      261.5     213.4
            da1        4146681.0  20923237.0  267354957.5 1948268180.0    0 42312435.0   10393.1
            pass0            0.0         0.0          0.0          0.0    0        0.0       0.0
            """;

    private static final class Disk extends FreeBsdHWDiskStore {
        Disk(String name) {
            super(name, "model", "serial", 0L, "SSD");
        }
    }

    @Test
    void testTransferTimeConvertsDecimalsExactly() {
        Disk da0 = new Disk("da0");
        da0.setIostat(() -> new Pair<>(1000L, List.of("da0 1.0 1.0 1.01 1.01 0 2.01 0.0")));
        assertThat(da0.updateAttributes(), is(true));
        assertThat(da0.getTransferTime(), is(2010L));
        // 1.01 KB is 1034.24 bytes
        assertThat(da0.getReadBytes(), is(1034L));
        assertThat(da0.getWriteBytes(), is(1034L));
    }

    @Test
    void testDisksShareOneIostatRun() {
        AtomicInteger runs = new AtomicInteger();
        // Read at time 1000, then updated later within the memoizer's lifetime
        Supplier<Pair<Long, List<String>>> iostat = Memoizer.memoize(() -> {
            runs.incrementAndGet();
            return new Pair<>(1000L, IOSTAT.lines().toList());
        }, -1L);
        Disk da0 = new Disk("da0");
        Disk da1 = new Disk("da1");
        Disk da2 = new Disk("da2");
        da0.setIostat(iostat);
        da1.setIostat(iostat);
        da2.setIostat(iostat);
        assertThat(da0.updateAttributes(), is(true));
        assertThat(da1.updateAttributes(), is(true));
        // A disk the output does not list is not updated
        assertThat(da2.updateAttributes(), is(false));
        assertThat(runs.get(), is(1));
        assertThat(da0.getReads(), is(463_060L));
        assertThat(da0.getWrites(), is(49_535L));
        assertThat(da0.getReadBytes(), is((long) (7_461_196.5 * 1024)));
        assertThat(da0.getCurrentQueueLength(), is(2L));
        assertThat(da0.getTransferTime(), is(261_500L));
        assertThat(da1.getWriteBytes(), is(1_948_268_180L * 1024));
        // Both carry the time of the shared reading, not of their own updates
        assertThat(da0.getTimeStamp(), is(1000L));
        assertThat(da1.getTimeStamp(), is(1000L));
    }
}
