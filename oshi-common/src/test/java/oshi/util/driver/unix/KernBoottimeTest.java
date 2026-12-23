/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.driver.unix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

class KernBoottimeTest {

    @Test
    void testTimeval() {
        assertThat(KernBoottime.parseBootTime("{ sec = 1765432100, usec = 123456 } Thu Dec 11 05:48:20 2025"),
                is(1765432100L));
        assertThat(KernBoottime.parseBootTime("{ sec = 1765432100, usec = 0 }"), is(1765432100L));
    }

    @Test
    void testSecondsAlone() {
        assertThat(KernBoottime.parseBootTime("1765432100"), is(1765432100L));
        assertThat(KernBoottime.parseBootTime(" 1765432100 "), is(1765432100L));
    }

    @Test
    void testUnreadable() {
        assertThat(KernBoottime.parseBootTime(""), is(0L));
        // A date alone has digits, but no number in it is the boot time
        assertThat(KernBoottime.parseBootTime("Thu Dec 11 05:48:20 2025"), is(0L));
        assertThat(KernBoottime.parseBootTime("{ usec = 123456 }"), is(0L));
        assertThat(KernBoottime.parseBootTime("sysctl: unknown oid 'kern.boottime'"), is(0L));
    }
}
