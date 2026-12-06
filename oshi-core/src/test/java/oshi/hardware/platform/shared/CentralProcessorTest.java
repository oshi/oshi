/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.shared;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.either;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.CentralProcessor.ProcessorIdentifier;
import oshi.hardware.CentralProcessor.TickType;
import oshi.hardware.CpuStats;
import oshi.util.PlatformEnum;
import oshi.util.Util;

/**
 * Test CPU
 */
@TestInstance(Lifecycle.PER_CLASS)
class CentralProcessorTest {

    private CentralProcessor p;

    @BeforeAll
    void setUp() {
        SystemInfo si = new SystemInfo();
        this.p = si.getHardware().getProcessor();
    }

    @Test
    void testProcessorIdentifier() {
        ProcessorIdentifier pi = p.getProcessorIdentifier();
        assertThat("Processor Identifier's vendor shouldn't be Null", pi.getVendor(), is(notNullValue()));
        assertThat("Processor Identifier's vendor frequency should either be -1, or a greater than 0",
                pi.getVendorFreq(), is(either(equalTo(-1L)).or(greaterThan(0L))));
        assertThat("Processor Identifier's name shouldn't be Null", pi.getName(), is(notNullValue()));
        assertThat("Processor Identifier's identifier shouldn't be Null", pi.getIdentifier(), is(notNullValue()));
        assertThat("Processor Identifier's ID shouldn't be Null", pi.getProcessorID(), is(notNullValue()));
        assertThat("Processor Identifier's stepping shouldn't be Null", pi.getStepping(), is(notNullValue()));
        assertThat("Processor Identifier's model shouldn't be null", pi.getModel(), is(notNullValue()));
        assertThat("Processor Identifier's family shouldn't be null", pi.getFamily(), is(notNullValue()));
        assertThat("Processor Identifier's toString shouldn't be null", pi.toString(), is(notNullValue()));
        assertThat("Processor Identifier's micro-architecture shouldn't be blank", pi.getMicroarchitecture(),
                is(not(emptyOrNullString())));
    }

    @Test
    void testFrequencies() {
        long max = p.getMaxFreq();
        long[] curr = p.getCurrentFreq();
        assertThat("Logical processor frequency array length should be the same as its logical processor count",
                p.getLogicalProcessorCount(), is(curr.length));
        if (max >= 0) {
            for (long freq : curr) {
                assertThat("Logical processor frequency should be within 3x its max frequency", freq,
                        is(lessThanOrEqualTo(max * 3)));
            }
        }
    }

    @Test
    void testVendorFreqSanity() {
        // The vendor-advertised frequency and the max frequency describe the same CPU, so when both are known they
        // must be the same order of magnitude. This guards against native-read bugs that silently corrupt the value:
        // e.g. reading the 4-byte FreeBSD hw.clockrate sysctl through an 8-byte buffer produced a vendor frequency of
        // ~6.2 EHz against a ~2.6 GHz max (oshi/oshi#3517).
        long vendorFreq = p.getProcessorIdentifier().getVendorFreq();
        long maxFreq = p.getMaxFreq();
        if (vendorFreq > 0 && maxFreq > 0) {
            double ratio = (double) Math.max(vendorFreq, maxFreq) / Math.min(vendorFreq, maxFreq);
            assertThat("Vendor frequency (" + vendorFreq + ") and max frequency (" + maxFreq
                    + ") should be within an order of magnitude", ratio, is(lessThan(10.0)));
        }
    }

    @Test
    void testTicks() {
        long[] ticks = p.getSystemCpuLoadTicks();
        long[][] procTicks = p.getProcessorCpuLoadTicks();
        assertThat("System should have the same amount of cpu-load-tick counters as there are TickType values",
                TickType.values().length, is(ticks.length));

        Util.sleep(500);

        assertThat("System's cpu load between ticks should be inclusively between 0 and 1",
                p.getSystemCpuLoadBetweenTicks(ticks), is(both(greaterThanOrEqualTo(0d)).and(lessThanOrEqualTo(1d))));
        assertThat("System's load averages length for 3 elements should equal 3", p.getSystemLoadAverage(3).length,
                is(3));

        assertThat("Cpu load between ticks size should equal the tick array size", procTicks.length,
                is(p.getProcessorCpuLoadBetweenTicks(procTicks).length));
        for (int cpu = 0; cpu < p.getLogicalProcessorCount(); cpu++) {
            assertThat("Cpu number " + cpu + "'s load between ticks should be inclusively between 0 and 1",
                    p.getProcessorCpuLoadBetweenTicks(procTicks)[cpu],
                    is(both(greaterThanOrEqualTo(0d)).and(lessThanOrEqualTo(1d))));
            assertThat(
                    "Cpu number " + cpu
                            + " should have the same amount of cpu-load-tick counters as there are TickType values",
                    TickType.values().length, is(p.getProcessorCpuLoadTicks()[cpu].length));
        }
    }

    @Test
    void testStatsSession() {
        CpuStats session;
        try (CpuStats stats = p.createStatsSession()) {
            session = stats;
            assertThat("A new session should be open", stats.isClosed(), is(false));
            long[] ticks = stats.getSystemCpuLoadTicks();
            long[][] procTicks = stats.getProcessorCpuLoadTicks();
            assertThat("Session system ticks should have one counter per TickType", ticks.length,
                    is(TickType.values().length));
            assertThat("Session processor ticks should have one row per logical processor", procTicks.length,
                    is(p.getLogicalProcessorCount()));
            for (long[] cpuTicks : procTicks) {
                assertThat("Session processor ticks should have one counter per TickType", cpuTicks.length,
                        is(TickType.values().length));
            }
            assertThat("Session frequencies should have one value per logical processor", stats.getCurrentFreq().length,
                    is(p.getLogicalProcessorCount()));
            assertThat("Session context switches should not be negative", stats.getContextSwitches(),
                    is(greaterThanOrEqualTo(0L)));
            assertThat("Session interrupts should not be negative", stats.getInterrupts(),
                    is(greaterThanOrEqualTo(0L)));

            Util.sleep(500);

            assertThat("Session cpu load between ticks should be inclusively between 0 and 1",
                    p.getSystemCpuLoadBetweenTicks(ticks, stats.getSystemCpuLoadTicks()),
                    is(both(greaterThanOrEqualTo(0d)).and(lessThanOrEqualTo(1d))));
            double[] procLoad = p.getProcessorCpuLoadBetweenTicks(procTicks, stats.getProcessorCpuLoadTicks());
            for (double load : procLoad) {
                assertThat("Session processor load between ticks should be inclusively between 0 and 1", load,
                        is(both(greaterThanOrEqualTo(0d)).and(lessThanOrEqualTo(1d))));
            }
            long max = p.getMaxFreq();
            if (max > 0) {
                for (long freq : stats.getCurrentFreq()) {
                    assertThat("Session frequency should be within 3x the max frequency", freq,
                            is(lessThanOrEqualTo(max * 3)));
                }
            }
        }
        assertThat("A closed session should report closed", session.isClosed(), is(true));
        session.close();
        assertThrows(IllegalStateException.class, session::getSystemCpuLoadTicks);
        assertThrows(IllegalStateException.class, session::getCurrentFreq);
    }

    @Test
    void testDelayTicks() {
        long[][] procTicks = p.getProcessorCpuLoadTicks();
        assertThat("System's cpu load should be inclusively between 0 and 1", p.getSystemCpuLoad(500),
                is(both(greaterThanOrEqualTo(0d)).and(lessThanOrEqualTo(1d))));

        double[] procCpuLoad = p.getProcessorCpuLoad(500);
        assertThat("Cpu load array size should equal the tick array size", procTicks.length, is(procCpuLoad.length));
        for (int cpu = 0; cpu < p.getLogicalProcessorCount(); cpu++) {
            assertThat("Cpu number " + cpu + "'s load should be inclusively between 0 and 1", procCpuLoad[cpu],
                    is(both(greaterThanOrEqualTo(0d)).and(lessThanOrEqualTo(1d))));
        }
    }

    @Test
    void testCounts() {
        assertThat("Logical processor count should be at least as high as its physical processor count",
                p.getLogicalProcessorCount(), is(greaterThanOrEqualTo(p.getPhysicalProcessorCount())));
        assertThat("Physical processor count should by higher than 0", p.getPhysicalProcessorCount(),
                is(greaterThan(0)));
        assertThat("Physical processor count should be higher than its physical package count",
                p.getPhysicalProcessorCount(), is(greaterThanOrEqualTo(p.getPhysicalPackageCount())));
        assertThat("Physical package count should be higher than 0", p.getPhysicalPackageCount(), is(greaterThan(0)));

        assertThat("Logical processor list size should match count", p.getLogicalProcessors().size(),
                is(p.getLogicalProcessorCount()));
        assertThat("Physical processor list size should match count", p.getPhysicalProcessors().size(),
                is(p.getPhysicalProcessorCount()));

        assertThat("Context switch count should be 0 or higher", p.getContextSwitches(), is(greaterThanOrEqualTo(0L)));
        assertThat("Interrupt count should be 0 or higher", p.getInterrupts(), is(greaterThanOrEqualTo(0L)));
        for (int lp = 0; lp < p.getLogicalProcessorCount(); lp++) {
            assertThat("Logical processor number is negative", p.getLogicalProcessors().get(lp).getProcessorNumber(),
                    is(greaterThanOrEqualTo(0)));
            switch (PlatformEnum.getCurrentPlatform()) {
                case WINDOWS -> {
                    if (p.getLogicalProcessorCount() < 64) {
                        assertThat(
                                "Processor group should be 0 for Windows systems with less than 64 logical processors",
                                p.getLogicalProcessors().get(lp).getProcessorGroup(), is(0));
                    }
                    assertThat("NUMA node number is negative", p.getLogicalProcessors().get(lp).getNumaNode(),
                            is(greaterThanOrEqualTo(0)));
                }
                case LINUX -> {
                    assertThat("Processor group should be 0 for Linux systems",
                            p.getLogicalProcessors().get(lp).getProcessorGroup(), is(0));
                    assertThat("NUMA node number is negative", p.getLogicalProcessors().get(lp).getNumaNode(),
                            is(greaterThanOrEqualTo(0)));
                }
                case MACOS -> {
                    assertThat("Processor group should be 0 for macOS systems",
                            p.getLogicalProcessors().get(lp).getProcessorGroup(), is(0));
                    assertThat("NUMA Node should be 0 for macOS systems",
                            p.getLogicalProcessors().get(lp).getNumaNode(), is(0));
                }
                case SOLARIS -> {
                    assertThat("Processor group should be 0 for Solaris systems",
                            p.getLogicalProcessors().get(lp).getProcessorGroup(), is(0));
                    assertThat("NUMA node number is negative", p.getLogicalProcessors().get(lp).getNumaNode(),
                            is(greaterThanOrEqualTo(0)));
                }
                case FREEBSD, DRAGONFLYBSD, NETBSD, AIX -> {
                    assertThat("Processor group should be 0 for FreeBSD or AIX systems",
                            p.getLogicalProcessors().get(lp).getProcessorGroup(), is(0));
                    assertThat("NUMA Node should be 0 for FreeBSD or AIX systems",
                            p.getLogicalProcessors().get(lp).getNumaNode(), is(0));
                }
                default -> {
                    // Remaining platforms make no processor group or NUMA node guarantee
                }
            }
        }
    }
}
