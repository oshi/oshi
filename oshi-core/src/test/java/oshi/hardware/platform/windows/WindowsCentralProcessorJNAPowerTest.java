/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Reads {@code CallNtPowerInformation} without the vendor-frequency fallback, which would hide values that were never
 * read.
 */
@EnabledOnOs(OS.WINDOWS)
class WindowsCentralProcessorJNAPowerTest {

    @Test
    void testProcessorPowerInformationReportsTheMaximumFrequency() {
        WindowsCentralProcessorJNA cpu = new WindowsCentralProcessorJNA();
        long[] max = cpu.queryProcessorPowerInformation(1);
        assertThat(max.length, is(cpu.getLogicalProcessorCount()));
        // Every processor the probes reached reported its maximum; all zeros would mean the values were not read
        assertThat(LongStream.of(max).max().orElse(0L), is(greaterThan(0L)));
    }
}
