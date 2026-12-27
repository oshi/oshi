/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

class WindowsPowerSourceTest {

    @Test
    void testBatteryName() {
        assertThat(WindowsPowerSource.batteryName(0), is("System Battery"));
        assertThat(WindowsPowerSource.batteryName(1), is("System Battery 2"));
    }

    @Test
    void testKnownRate() {
        // BATTERY_STATUS.Rate is signed, negative while discharging; 0x80000000 means unknown
        assertThat(WindowsPowerSource.knownRate(-12_000), is(-12_000));
        assertThat(WindowsPowerSource.knownRate(8_000), is(8_000));
        assertThat(WindowsPowerSource.knownRate(0x80000000), is(0));
    }
}
