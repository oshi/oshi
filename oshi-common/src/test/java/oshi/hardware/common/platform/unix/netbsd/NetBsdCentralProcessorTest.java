/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.netbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.arrayContaining;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;

import oshi.hardware.CentralProcessor.ProcessorIdentifier;
import oshi.hardware.CentralProcessor.TickType;
import oshi.util.tuples.Pair;

class NetBsdCentralProcessorTest {

    @Test
    void testParseVmStats() {
        List<String> vmstat = """
                       42983 CPU context switches
                        8301 device interrupts
                           0 software interrupts
                       12345 some other stat
                """.lines().toList();
        Pair<Long, Long> result = NetBsdCentralProcessor.parseVmStats(vmstat);
        assertThat(result.getA(), is(42983L));
        assertThat(result.getB(), is(8301L));
    }

    @Test
    void testParseVmStatsEmpty() {
        Pair<Long, Long> result = NetBsdCentralProcessor.parseVmStats(Collections.emptyList());
        assertThat(result.getA(), is(0L));
        assertThat(result.getB(), is(0L));
    }

    @Test
    void testParseFamilyModelStepping() {
        // NetBSD 10.1 amd64 on the GitHub Actions VM; cpuctl identify reads it as family 0x19 model 0x1 stepping 0x1
        List<String> dmesg = """
                cpu0 at mainbus0 apid 0
                cpu0: AMD EPYC 7763 64-Core Processor                , id 0xa00f11
                cpu0: node 0, package 0, core 0, smt 0
                """.lines().toList();
        assertThat(NetBsdCentralProcessor.parseFamilyModelStepping(dmesg), is(arrayContaining("25", "1", "1")));
    }

    @Test
    void testParseFamilyModelSteppingEmpty() {
        String[] fms = NetBsdCentralProcessor.parseFamilyModelStepping(Collections.emptyList());
        assertThat(fms, is(arrayContaining("", "", "")));
    }

    @Test
    void testParseFamilyModelSteppingArm() {
        // The ARM model line carries the affinity register, not a signature
        List<String> dmesg = List.of("cpu0 at acpi0: Arm Neoverse N1 r3p1 (v8.2-A+), id 0x0");
        String[] fms = NetBsdCentralProcessor.parseFamilyModelStepping(dmesg);
        assertThat(fms, is(arrayContaining("", "", "")));
    }

    @Test
    void testParseMidr() {
        // sysctl -nx machdep.cpu0.cpu_id on NetBSD 10.1 aarch64 (cfarm428): MIDR, then REVIDR 0x1c7
        String cpuId = "c1d03f4100000000c701000000000000...(120 more bytes)";
        assertThat(NetBsdCentralProcessor.parseMidr(cpuId, false), is(0x413fd0c1L));
        assertThat(NetBsdCentralProcessor.parseMidr("00000000413fd0c1", true), is(0x413fd0c1L));
        assertThat(NetBsdCentralProcessor.parseMidr("", false), is(-1L));
        assertThat(NetBsdCentralProcessor.parseMidr("sysctl: second level name 'cpu0' is invalid", false), is(-1L));
    }

    @Test
    void testCreateArmIdentifier() {
        ProcessorIdentifier id = NetBsdCentralProcessor.createArmIdentifier(0x413fd0c1L,
                "Arm Neoverse N1 r3p1 (v8.2-A+)", 2_000_000_000L);
        assertThat(id.getVendor(), is("ARM"));
        assertThat(id.getName(), is("Arm Neoverse N1 r3p1 (v8.2-A+)"));
        assertThat(id.getFamily(), is("8"));
        assertThat(id.getModel(), is("0xd0c"));
        assertThat(id.getStepping(), is("r3p1"));
        assertThat(id.getProcessorID(), is("413FD0C100000000"));
        assertThat(id.getMicroarchitecture(), is("Neoverse-N1"));
        assertThat(id.isCpu64bit(), is(true));
        assertThat(id.getVendorFreq(), is(2_000_000_000L));
    }

    @Test
    void testParseFreq() {
        assertThat(NetBsdCentralProcessor.parseFreq("Intel(R) Celeron(R) N4000 CPU @ 1.10GHz", "2000 MHz"),
                is(1_100_000_000L));
        assertThat(NetBsdCentralProcessor.parseFreq("netbsd,generic-acpi", "2000 MHz"), is(2_000_000_000L));
        assertThat(NetBsdCentralProcessor.parseFreq("netbsd,generic-acpi", ""), is(-1L));
    }

    @Test
    void testParseCpTime() {
        long[] ticks = NetBsdCentralProcessor
                .parseCpTime("kern.cp_time: user = 2930, nice = 42, sys = 1334, intr = 1877, idle = 46354");
        assertThat(ticks[0], is(2930L));
        assertThat(ticks[1], is(42L));
        assertThat(ticks[2], is(1334L));
        assertThat(ticks[3], is(1877L));
        assertThat(ticks[4], is(46354L));
    }

    @Test
    void testParseCpTimeEmpty() {
        long[] ticks = NetBsdCentralProcessor.parseCpTime("");
        assertThat(ticks.length, is(5));
        for (long tick : ticks) {
            assertThat(tick, is(0L));
        }
    }

    @Test
    void testParseCpTimeNull() {
        long[] ticks = NetBsdCentralProcessor.parseCpTime(null);
        assertThat(ticks.length, is(5));
        for (long tick : ticks) {
            assertThat(tick, is(0L));
        }
    }

    @Test
    void testParseCpTimePerCpu() {
        long[] ticks = NetBsdCentralProcessor
                .parseCpTime("kern.cp_time.0: user = 100, nice = 0, sys = 50, intr = 10, idle = 840");
        assertThat(ticks[0], is(100L));
        assertThat(ticks[1], is(0L));
        assertThat(ticks[2], is(50L));
        assertThat(ticks[3], is(10L));
        assertThat(ticks[4], is(840L));
    }

    @Test
    void testCpTimeToTicks() {
        long[] ticks = NetBsdCentralProcessor.cpTimeToTicks(new long[] { 2930, 42, 1334, 1877, 46354 });
        assertThat(ticks[TickType.USER.getIndex()], is(2930L));
        assertThat(ticks[TickType.NICE.getIndex()], is(42L));
        assertThat(ticks[TickType.SYSTEM.getIndex()], is(1334L));
        assertThat(ticks[TickType.IRQ.getIndex()], is(1877L));
        assertThat(ticks[TickType.IDLE.getIndex()], is(46354L));
        assertThat(ticks[TickType.IOWAIT.getIndex()], is(0L));
        assertThat(ticks[TickType.SOFTIRQ.getIndex()], is(0L));
        assertThat(ticks[TickType.STEAL.getIndex()], is(0L));
    }

    @Test
    void testCpTimeToTicksShort() {
        long[] ticks = NetBsdCentralProcessor.cpTimeToTicks(new long[] { 1, 2, 3 });
        assertThat(ticks.length, is(TickType.values().length));
        for (long tick : ticks) {
            assertThat(tick, is(0L));
        }
    }

    @Test
    void testParseCpTimes() {
        // Captured from one sysctl naming three of sixteen processors on NetBSD 10.1, and one that does not exist,
        // which sysctl reports on stderr while printing the rest
        List<String> lines = List.of(
                "kern.cp_time.0: user = 3937962, nice = 8609381, sys = 13147615, intr = 676756, idle = 659399268",
                "kern.cp_time.1: user = 3664945, nice = 9109196, sys = 11684066, intr = 50216, idle = 661146908",
                "kern.cp_time.3: user = 767615, nice = 5774318, sys = 868855, intr = 63138, idle = 678162384",
                "kern.cp_time: user = 29477046, nice = 107844296, sys = 52411936, intr = 1632555, idle = 10779040156");
        long[][] cpTimes = NetBsdCentralProcessor.parseCpTimes(lines, 3);
        assertThat(cpTimes.length, is(3));
        assertThat(cpTimes[0][0], is(3_937_962L));
        assertThat(cpTimes[1][4], is(661_146_908L));
        // Processor 2 has no line; processor 3 is beyond the count asked for; the system total is not a processor
        assertThat(cpTimes[2].length, is(5));
        assertThat(cpTimes[2][0], is(0L));
        assertThat(NetBsdCentralProcessor.parseCpTimes(List.of(), 2)[1][4], is(0L));
    }

    @Test
    void testParseLoadAverage() {
        // sysctl -n vm.loadavg on NetBSD 10.1
        assertThat(NetBsdCentralProcessor.parseLoadAverage("0.07 0.11 0.08", 3), is(new double[] { 0.07, 0.11, 0.08 }));
        assertThat(NetBsdCentralProcessor.parseLoadAverage("0.07 0.11 0.08", 1), is(new double[] { 0.07 }));
        // A missing or unparseable value is unknown, each on its own
        assertThat(NetBsdCentralProcessor.parseLoadAverage("0.07", 3), is(new double[] { 0.07, -1d, -1d }));
        assertThat(NetBsdCentralProcessor.parseLoadAverage("0.07 x 0.08", 3), is(new double[] { 0.07, -1d, 0.08 }));
        assertThat(NetBsdCentralProcessor.parseLoadAverage("", 2), is(new double[] { -1d, -1d }));
    }

    @Test
    void testSystemLoadAverageRange() {
        NetBsdCentralProcessor cpu = nativeCpTime(2, Collections.newSetFromMap(new ConcurrentHashMap<>()));
        assertThrows(IllegalArgumentException.class, () -> cpu.getSystemLoadAverage(0));
        assertThrows(IllegalArgumentException.class, () -> cpu.getSystemLoadAverage(4));
    }

    @Test
    void testNativeCpTimeReadsEachProcessor() {
        Set<Integer> asked = Collections.newSetFromMap(new ConcurrentHashMap<>());
        NetBsdCentralProcessor cpu = nativeCpTime(2, asked);
        // The count also follows the host's dmesg, which the test cannot replace, so take it from the processor
        int count = cpu.getLogicalProcessorCount();
        long[][] ticks = cpu.queryProcessorCpuLoadTicks();
        assertThat(ticks.length, is(count));
        for (int i = 0; i < count; i++) {
            assertThat("user ticks of cpu " + i, ticks[i][TickType.USER.getIndex()], is(cpTime(i)[0]));
            assertThat("idle ticks of cpu " + i, ticks[i][TickType.IDLE.getIndex()], is(cpTime(i)[4]));
            assertThat(asked, hasItem(i));
        }
        // Each processor through the native read, not the system total
        assertThat(asked, not(hasItem(-1)));
        assertThat(asked, everyItem(is(lessThan(count))));

        // The system total is the native read of no particular processor
        assertThat(cpu.querySystemCpuLoadTicks()[TickType.USER.getIndex()], is(cpTime(-1)[0]));
    }

    @Test
    void testNativeCpTimeFailedReadGivesZeroTicks() {
        // A native read that fails returns an empty array; that processor reports no ticks rather than failing
        NetBsdCentralProcessor cpu = new NetBsdCentralProcessor() {
            @Override
            protected int sysctl(String name, int def) {
                return "hw.ncpuonline".equals(name) ? 1 : def;
            }

            @Override
            protected boolean hasNativeCpTime() {
                return true;
            }

            @Override
            protected long[] queryCpTime(int cpu) {
                return new long[0];
            }
        };
        for (long[] row : cpu.queryProcessorCpuLoadTicks()) {
            assertThat(row.length, is(TickType.values().length));
            for (long tick : row) {
                assertThat(tick, is(0L));
            }
        }
    }

    /** Distinct counters for each processor, {@code [user, nice, sys, intr, idle]}, -1 being the system total. */
    private static long[] cpTime(int cpu) {
        long base = (cpu + 2) * 1000L;
        return new long[] { base + 1, base + 2, base + 3, base + 4, base + 5 };
    }

    /**
     * A processor reading {@code kern.cp_time} natively, recording which processors it was asked for. An anonymous
     * class, because the constructor reads the processor count before a subclass's own fields are set, but a captured
     * variable is already there.
     */
    private static NetBsdCentralProcessor nativeCpTime(int ncpu, Set<Integer> asked) {
        return new NetBsdCentralProcessor() {
            @Override
            protected int sysctl(String name, int def) {
                return "hw.ncpuonline".equals(name) ? ncpu : def;
            }

            @Override
            protected boolean hasNativeCpTime() {
                return true;
            }

            @Override
            protected long[] queryCpTime(int cpu) {
                asked.add(cpu);
                return cpTime(cpu);
            }
        };
    }
}
