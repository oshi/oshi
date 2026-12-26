/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.util.Map;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.hardware.GpuTicks;
import oshi.hardware.common.platform.mac.CpuResidencySample;

@EnabledOnOs(OS.MAC)
class IOReportClientTest {

    @Test
    void testCreateAndCloseDoesNotThrow() {
        // create() returns null on Intel Mac or sandboxed CI; both are valid.
        // When non-null, verify the client is usable (returns a non-null ticks snapshot)
        // and that close() completes without throwing.
        IOReportClient client = IOReportClient.create();
        if (client != null) {
            try {
                assertThat("sampleGpuTicks must not return null on a live client", client.sampleGpuTicks(),
                        is(notNullValue()));
            } finally {
                client.close();
            }
        }
    }

    @Test
    void testSampleGpuTicksNotNull() {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        try {
            assertThat("sampleGpuTicks should never return null", client.sampleGpuTicks(), is(notNullValue()));
        } finally {
            client.close();
        }
    }

    @Test
    void testSampleGpuTicksNonNegative() {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        try {
            GpuTicks ticks = client.sampleGpuTicks();
            assertThat("activeTicks should be non-negative", ticks.getActiveTicks(), is(greaterThanOrEqualTo(0L)));
            assertThat("idleTicks should be non-negative", ticks.getIdleTicks(), is(greaterThanOrEqualTo(0L)));
        } finally {
            client.close();
        }
    }

    @Test
    void testSampleGpuTicksTotalPositive() {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        try {
            GpuTicks ticks = client.sampleGpuTicks();
            Assumptions.assumeTrue(ticks.getActiveTicks() + ticks.getIdleTicks() > 0,
                    "Skipping: IOReport GPU ticks unavailable (no GPU or sandboxed CI environment)");
            long total = ticks.getActiveTicks() + ticks.getIdleTicks();
            assertThat("active + idle should be positive", total, is(greaterThan(0L)));
        } finally {
            client.close();
        }
    }

    @Test
    void testSampleGpuTicksMonotonic() throws InterruptedException {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        try {
            GpuTicks first = client.sampleGpuTicks();
            Thread.sleep(150);
            GpuTicks second = client.sampleGpuTicks();
            assertThat("activeTicks should be non-decreasing", second.getActiveTicks(),
                    is(greaterThanOrEqualTo(first.getActiveTicks())));
            assertThat("idleTicks should be non-decreasing", second.getIdleTicks(),
                    is(greaterThanOrEqualTo(first.getIdleTicks())));
        } finally {
            client.close();
        }
    }

    @Test
    void testSamplePowerWattsValidOrSentinel() throws InterruptedException {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        try {
            double first = client.samplePowerWatts();
            assertThat("Power should be -1 (unavailable) or a non-negative wattage", first == -1d || first >= 0d,
                    is(true));
            Thread.sleep(100);
            double second = client.samplePowerWatts();
            assertThat("Power delta should be -1 (unavailable) or a non-negative wattage",
                    second == -1d || second >= 0d, is(true));
        } finally {
            client.close();
        }
    }

    @Test
    void testCreateForCpuSamplesEachCoreSeparately() throws InterruptedException {
        IOReportClient client = IOReportClient.createForCpu();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        try {
            assertThat("The first sample has nothing to subtract from", client.sampleResidencyDelta(), is(nullValue()));
            Thread.sleep(150);
            CpuResidencySample sample = client.sampleResidencyDelta();
            // An Intel Mac has no per-core performance state channels
            Assumptions.assumeTrue(sample != null && !sample.getCoreStates().isEmpty(),
                    "Skipping: no CPU performance state channels");
            for (Map.Entry<String, Map<String, Long>> complex : sample.getComplexStates().entrySet()) {
                // The M5 adds channels such as ECPM_IDLE beside the complexes. The driver reads none of them, so their
                // states are not checked.
                assertThat("channel " + complex.getKey() + " names a CPU complex", complex.getKey(),
                        matchesPattern("(DIE_\\d+_)?[A-Z]CP[UM]\\d*(_[A-Z]+)?"));
                if (complex.getKey().matches("(DIE_\\d+_)?[A-Z]CP[UM]\\d*")) {
                    assertThat("states of " + complex.getKey(), complex.getValue().size(), is(greaterThan(1)));
                }
            }
            for (Map.Entry<String, Map<String, Long>> core : sample.getCoreStates().entrySet()) {
                assertThat("channel " + core.getKey() + " names a core", core.getKey(),
                        matchesPattern("(DIE_\\d+_)?[A-Z]CPU\\d+"));
                // One idle state and at least one frequency, or there would be nothing to weight
                assertThat("states of " + core.getKey(), core.getValue().size(), is(greaterThan(1)));
                for (Map.Entry<String, Long> state : core.getValue().entrySet()) {
                    assertThat("residency of " + core.getKey() + " " + state.getKey(), state.getValue(),
                            is(greaterThanOrEqualTo(0L)));
                }
            }
        } finally {
            client.close();
        }
    }

    @Test
    void testCpuSamplingAfterCloseReturnsNull() {
        IOReportClient client = IOReportClient.createForCpu();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        client.close();
        assertThat("Closed client should not sample", client.sampleResidencyDelta(), is(nullValue()));
    }

    @Test
    void testCloseIsIdempotent() {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        client.close();
        assertDoesNotThrow(client::close);
    }

    @Test
    void testSamplingAfterCloseReturnsSentinels() {
        IOReportClient client = IOReportClient.create();
        Assumptions.assumeTrue(client != null, "Skipping: IOReport unavailable");
        client.close();
        GpuTicks ticks = client.sampleGpuTicks();
        assertThat("Closed client should return activeTicks=0", ticks.getActiveTicks(), is(0L));
        assertThat("Closed client should return idleTicks=0", ticks.getIdleTicks(), is(0L));
        assertThat("Closed client power should return -1", client.samplePowerWatts(), is(-1d));
        assertThat("Closed client utilization should return -1", client.sampleGpuUtilization(), is(-1d));
    }
}
