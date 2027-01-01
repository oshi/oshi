/*
 * Copyright 2026-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

class BootEventSelectorTest {

    // Event 6005 as the event log records it, with the customer and severity bits set
    private static final int EVENT_LOG_STARTED = 0x80001775;
    private static final int SYSTEM_BOOT = 12;
    private static final int OTHER = 0x40001776;

    private static final String KERNEL_GENERAL = "Microsoft-Windows-Kernel-General";
    private static final String EVENT_LOG = "EventLog";

    @Test
    void testNoRecords() {
        assertThat(new BootEventSelector().getBootTime(), is(0L));
    }

    @Test
    void testBootEventWins() {
        BootEventSelector selector = new BootEventSelector();
        assertThat(selector.offer(EVENT_LOG, OTHER, 400L), is(false));
        assertThat(selector.offer(EVENT_LOG, EVENT_LOG_STARTED, 300L), is(false));
        assertThat(selector.offer(KERNEL_GENERAL, SYSTEM_BOOT, 290L), is(true));
        assertThat(selector.getBootTime(), is(290L));
        // Once decided, older records change nothing
        assertThat(selector.offer(KERNEL_GENERAL, SYSTEM_BOOT, 100L), is(true));
        assertThat(selector.getBootTime(), is(290L));
    }

    @Test
    void testSecondEventLogStartBeforeAnyBoot() {
        BootEventSelector selector = new BootEventSelector();
        assertThat(selector.offer(EVENT_LOG, EVENT_LOG_STARTED, 300L), is(false));
        assertThat(selector.offer(EVENT_LOG, EVENT_LOG_STARTED, 200L), is(true));
        assertThat(selector.getBootTime(), is(300L));
    }

    @Test
    void testSingleEventLogStart() {
        BootEventSelector selector = new BootEventSelector();
        selector.offer(EVENT_LOG, OTHER, 400L);
        selector.offer(EVENT_LOG, EVENT_LOG_STARTED, 300L);
        selector.offer(EVENT_LOG, OTHER, 200L);
        assertThat(selector.getBootTime(), is(300L));
    }

    @Test
    void testUpperBitsAreIgnored() {
        BootEventSelector selector = new BootEventSelector();
        assertThat(selector.offer(KERNEL_GENERAL, 0xC000000C, 500L), is(true));
        assertThat(selector.getBootTime(), is(500L));
        assertThat(new BootEventSelector().offer(EVENT_LOG, 6005, 1L), is(false));
    }

    @Test
    void testSameIdFromAnotherSourceIsIgnored() {
        BootEventSelector selector = new BootEventSelector();
        // Logged when a process resets the power scheme, at any time after the boot
        assertThat(selector.offer("Microsoft-Windows-UserModePowerService", SYSTEM_BOOT, 900L), is(false));
        assertThat(selector.offer("Microsoft-Windows-Wininit", SYSTEM_BOOT, 305L), is(false));
        assertThat(selector.offer("Other", EVENT_LOG_STARTED, 302L), is(false));
        assertThat(selector.getBootTime(), is(0L));
        assertThat(selector.offer(EVENT_LOG, EVENT_LOG_STARTED, 300L), is(false));
        assertThat(selector.offer(KERNEL_GENERAL, SYSTEM_BOOT, 290L), is(true));
        assertThat(selector.getBootTime(), is(290L));
    }
}
