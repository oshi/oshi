/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.openbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.util.tuples.Pair;

class OpenBsdHWDiskStoreTest {

    private static final class Disk extends OpenBsdHWDiskStore {
        Disk(String name, List<String> iostat) {
            super(name, "model", "serial", 0L, () -> new Pair<>(1L, iostat));
        }
    }

    @Test
    void testTransferTimeConvertsDecimalsExactly() {
        Disk sd0 = new Disk("sd0", List.of("sd0 1K 2K 3 4 2.01"));
        assertThat(sd0.updateAttributes(), is(true));
        assertThat(sd0.getTransferTime(), is(2010L));
    }
}
