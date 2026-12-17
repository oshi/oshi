/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.freebsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.hardware.CentralProcessor;
import oshi.hardware.CentralProcessor.LogicalProcessor;
import oshi.hardware.CentralProcessor.ProcessorCache;
import oshi.hardware.CentralProcessor.TickType;
import oshi.hardware.common.platform.unix.freebsd.FreeBsdCentralProcessor.DmesgProcessorId;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

class FreeBsdCentralProcessorTest {

    // Representative dmesg.boot header (indented Origin/Features lines, as FreeBSD writes them)
    private static final List<String> DMESG_ID = """
            CPU: Intel(R) Xeon(R) CPU E5-2683 v3 @ 2.00GHz (2000.05-MHz K8-class CPU)
              Origin="GenuineIntel"  Id=0x306f2  Family=0x6  Model=0x3f  Stepping=2
              Features=0xbfebfbff<FPU,VME,DE,PSE,TSC,MSR,PAE,MCE,CX8,APIC>
              Features2=0x7ffefbff<SSE3,PCLMULQDQ,DTES64>
            """.lines().toList();

    @Test
    void testParseProcessorIdFromDmesg() {
        DmesgProcessorId id = FreeBsdCentralProcessor.parseProcessorIdFromDmesg(DMESG_ID, "");
        assertThat(id.vendor(), is("GenuineIntel"));
        assertThat(id.name(), is("Intel(R) Xeon(R) CPU E5-2683 v3 @ 2.00GHz (2000.05-MHz K8-class CPU)"));
        assertThat(id.family(), is("6"));
        assertThat(id.model(), is("63"));
        assertThat(id.stepping(), is("2"));
        // low 32 bits from Id, high 32 bits from the first Features field
        assertThat(id.processorIdBits(), is(0xbfebfbff000306f2L));
    }

    @Test
    void testParseProcessorIdFromDmesgPrefersSysctlName() {
        // A non-empty initial name (from sysctl hw.model) is kept over the CPU: line
        DmesgProcessorId id = FreeBsdCentralProcessor.parseProcessorIdFromDmesg(DMESG_ID, "Preset Model");
        assertThat(id.name(), is("Preset Model"));
        assertThat(id.vendor(), is("GenuineIntel"));
    }

    @Test
    void testParseProcessorIdFromDmesgEmpty() {
        DmesgProcessorId id = FreeBsdCentralProcessor.parseProcessorIdFromDmesg(Collections.emptyList(), "");
        assertThat(id.vendor(), is(""));
        assertThat(id.name(), is(""));
        assertThat(id.processorIdBits(), is(0L));
    }

    @Test
    void testParseProcessorIdFromDmesgDragonFly() {
        // DragonFly BSD spaces out each = and omits Family and Model, which come from the Id
        List<String> dmesg = """
                CPU: Intel Xeon Processor (Cascadelake) (2693.67-MHz K8-class CPU)
                  Origin = "GenuineIntel"  Id = 0x50655  Stepping = 5
                  Features=0xf83fbff<FPU,VME,DE,PSE,TSC,MSR,PAE,MCE,CX8,APIC,SEP,MTRR,PGE,MCA,CMOV>
                  Features2=0xf7fa3223<SSE3,PCLMULQDQ,VMX,SSSE3,FMA,CX16>
                """.lines().toList();
        DmesgProcessorId id = FreeBsdCentralProcessor.parseProcessorIdFromDmesg(dmesg, "");
        assertThat(id.vendor(), is("GenuineIntel"));
        assertThat(id.name(), is("Intel Xeon Processor (Cascadelake) (2693.67-MHz K8-class CPU)"));
        assertThat(id.family(), is("6"));
        assertThat(id.model(), is("85"));
        assertThat(id.stepping(), is("5"));
        assertThat(id.processorIdBits(), is(0x0f83fbff00050655L));

        Pair<Map<Integer, String>, List<String>> r = FreeBsdCentralProcessor.parseProcModelsAndFlags(dmesg);
        assertThat(r.getB(),
                contains("Features=0xf83fbff<FPU,VME,DE,PSE,TSC,MSR,PAE,MCE,CX8,APIC,SEP,MTRR,PGE,MCA,CMOV>",
                        "Features2=0xf7fa3223<SSE3,PCLMULQDQ,VMX,SSSE3,FMA,CX16>"));
    }

    @Test
    void testBuildTopologyFromIdsOneCorePerChip() {
        // DragonFly BSD on an 8-vCPU OpenStack guest: eight one-core packages, and no core_id
        int[] none = { -1, -1, -1, -1, -1, -1, -1, -1 };
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.buildTopologyFromIds(new int[] { 0, 1, 2, 3, 4, 5, 6, 7 },
                none);
        assertThat(lps.size(), is(8));
        assertThat(lps.stream().map(LogicalProcessor::getPhysicalPackageNumber).distinct().count(), is(8L));
        assertThat(lps.stream().map(LogicalProcessor::getPhysicalProcessorNumber).distinct().count(), is(8L));
    }

    @Test
    void testBuildTopologyFromIdsSmt() {
        // Two packages of two cores with two threads each; core IDs repeat in each package
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.buildTopologyFromIds(new int[] { 0, 0, 0, 0, 1, 1, 1, 1 },
                new int[] { 0, 0, 1, 1, 0, 0, 1, 1 });
        assertThat(lps.size(), is(8));
        assertThat(lps.stream().map(LogicalProcessor::getPhysicalPackageNumber).distinct().count(), is(2L));
        assertThat(lps.stream().map(LogicalProcessor::getPhysicalProcessorNumber).distinct().count(), is(4L));
        assertThat(lps.get(1).getPhysicalProcessorNumber(), is(lps.get(0).getPhysicalProcessorNumber()));
        assertThat(lps.get(4).getPhysicalProcessorNumber(), is(2));
        assertThat(lps.get(7).getProcessorNumber(), is(7));
        assertThat(lps.get(7).getPhysicalPackageNumber(), is(1));
    }

    @Test
    void testBuildTopologyFromIdsEmpty() {
        assertThat(FreeBsdCentralProcessor.buildTopologyFromIds(new int[0], new int[0]).isEmpty(), is(true));
    }

    @Test
    void testParseProcModelsAndFlags() {
        List<String> dmesg = """
                cpu0: <ACPI CPU> on acpi0
                cpu1: <ACPI CPU> on acpi0
                  Origin="GenuineIntel"  Id=0x306f2
                  Features=0xbfebfbff<FPU,VME>
                  Features2=0x7ffefbff<SSE3>
                real memory  = 8589934592
                """.lines().toList();
        Pair<Map<Integer, String>, List<String>> r = FreeBsdCentralProcessor.parseProcModelsAndFlags(dmesg);
        assertThat(r.getA().get(0), is("<ACPI CPU>"));
        assertThat(r.getA().get(1), is("<ACPI CPU>"));
        assertThat(r.getB(), contains("Features=0xbfebfbff<FPU,VME>", "Features2=0x7ffefbff<SSE3>"));
    }

    @Test
    void testParseProcModelsAndFlagsArmHybrid() {
        List<String> dmesg = List.of("CPU 0: ARM Cortex-A53 r0p4 affinity: 0 0",
                "CPU 1: ARM Cortex-A72 r0p3 affinity: 0 1");
        Pair<Map<Integer, String>, List<String>> r = FreeBsdCentralProcessor.parseProcModelsAndFlags(dmesg);
        assertThat(r.getA().get(0), is("ARM Cortex-A53 r0p4"));
        assertThat(r.getA().get(1), is("ARM Cortex-A72 r0p3"));
        assertThat(r.getB(), is(empty()));
    }

    @Test
    void testParseCachesFromLscpu() {
        List<String> lscpu = """
                L1d cache:                       32K
                L1i cache:                       32K
                L2 cache:                        256K
                L3 cache:                        8M
                """.lines().toList();
        List<ProcessorCache> caches = FreeBsdCentralProcessor.parseCachesFromLscpu(lscpu);
        assertThat(caches, hasSize(4));
        assertThat(caches.stream().anyMatch(c -> c.getLevel() == 3), is(true));
        assertThat(caches.stream().anyMatch(c -> c.getLevel() == 1 && c.getType() == ProcessorCache.Type.DATA),
                is(true));
    }

    @Test
    void testParseCachesFromLscpuEmpty() {
        assertThat(FreeBsdCentralProcessor.parseCachesFromLscpu(Collections.emptyList()), is(empty()));
    }

    @Test
    void testParseProcessorTicksFreeBsdLayout() {
        // kern.cp_times: CPUSTATES values per CPU, sized for more CPUs than are present
        long[] cpTimes = { 1, 2, 3, 4, 5, 11, 12, 13, 14, 15, 0, 0, 0, 0, 0 };
        long[][] ticks = FreeBsdCentralProcessor.parseProcessorTicks(cpTimes, 2, 5);
        assertThat(ticks.length, is(2));
        assertThat(ticks[0][TickType.USER.getIndex()], is(1L));
        assertThat(ticks[0][TickType.NICE.getIndex()], is(2L));
        assertThat(ticks[0][TickType.SYSTEM.getIndex()], is(3L));
        assertThat(ticks[0][TickType.IRQ.getIndex()], is(4L));
        assertThat(ticks[0][TickType.IDLE.getIndex()], is(5L));
        assertThat(ticks[1][TickType.USER.getIndex()], is(11L));
        assertThat(ticks[1][TickType.IDLE.getIndex()], is(15L));
    }

    @Test
    void testParseProcessorTicksKinfoCputimeLayout() {
        // kern.cputime: one 13-value struct kinfo_cputime per CPU; only the first five are CPU states
        long[] cpTimes = new long[26];
        for (int i = 0; i < cpTimes.length; i++) {
            cpTimes[i] = 100L + i;
        }
        long[][] ticks = FreeBsdCentralProcessor.parseProcessorTicks(cpTimes, 2, cpTimes.length / 2);
        assertThat(ticks[0][TickType.USER.getIndex()], is(100L));
        assertThat(ticks[0][TickType.IDLE.getIndex()], is(104L));
        assertThat(ticks[1][TickType.USER.getIndex()], is(113L));
        assertThat(ticks[1][TickType.IDLE.getIndex()], is(117L));
    }

    @Test
    void testParseProcessorTicksShortOrMissing() {
        long[] zeros = new long[TickType.values().length];
        // Fewer records than CPUs: the missing CPUs stay zero
        long[][] ticks = FreeBsdCentralProcessor.parseProcessorTicks(new long[] { 1, 2, 3, 4, 5 }, 2, 5);
        assertThat(ticks[0][TickType.IDLE.getIndex()], is(5L));
        assertThat(ticks[1], is(zeros));
        // A record too short to hold the CPU states is ignored rather than read past
        assertThat(FreeBsdCentralProcessor.parseProcessorTicks(new long[] { 1, 2, 3, 4 }, 1, 4)[0], is(zeros));
        assertThat(FreeBsdCentralProcessor.parseProcessorTicks(null, 2, 5), is(new long[2][zeros.length]));
    }

    private static long cores(List<LogicalProcessor> lps) {
        return lps.stream().map(lp -> lp.getPhysicalPackageNumber() + ":" + lp.getPhysicalProcessorNumber()).distinct()
                .count();
    }

    private static long packages(List<LogicalProcessor> lps) {
        return lps.stream().map(LogicalProcessor::getPhysicalPackageNumber).distinct().count();
    }

    private static String cpuList(int from, int to) {
        return IntStream.range(from, to).mapToObj(Integer::toString).collect(Collectors.joining(", "));
    }

    @Test
    void testParseTopologySpecFlatVm() {
        // A FreeBSD 16 VM with 32 vCPUs: one group, no thread groups, so every CPU is a core
        String spec = """
                <groups>
                 <group level="1" cache-level="3">
                  <cpu count="32" mask="ffffffff,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0">CPUS</cpu>
                 </group>
                </groups>
                """.replace("CPUS", cpuList(0, 32));
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.parseTopologySpec(spec);
        assertThat(lps, hasSize(32));
        assertThat(cores(lps), is(32L));
        assertThat(packages(lps), is(1L));
        assertThat(lps.get(31).getProcessorNumber(), is(31));
    }

    @Test
    void testParseTopologySpecFlatHardware() {
        // An Arm Morello board with 4 cores and no SMT
        String spec = """
                <groups>
                 <group level="1" cache-level="3">
                  <cpu count="4" mask="f,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0">0, 1, 2, 3</cpu>
                 </group>
                </groups>
                """;
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.parseTopologySpec(spec);
        assertThat(lps, hasSize(4));
        assertThat(cores(lps), is(4L));
    }

    @Test
    void testParseTopologySpecTwoPackagesSmt() {
        StringBuilder pairs = new StringBuilder();
        for (int pkg = 0; pkg < 2; pkg++) {
            pairs.append("  <group level=\"2\" cache-level=\"2\">\n");
            pairs.append("   <cpu count=\"12\" mask=\"0\">").append(cpuList(pkg * 12, pkg * 12 + 12))
                    .append("</cpu>\n");
            pairs.append("   <children>\n");
            for (int cpu = pkg * 12; cpu < pkg * 12 + 12; cpu += 2) {
                pairs.append("    <group level=\"3\" cache-level=\"1\">\n");
                pairs.append("     <cpu count=\"2\" mask=\"0\">").append(cpu).append(", ").append(cpu + 1)
                        .append("</cpu>\n");
                pairs.append("     <flags><flag name=\"THREAD\">THREAD group</flag>")
                        .append("<flag name=\"SMT\">SMT group</flag></flags>\n");
                pairs.append("    </group>\n");
            }
            pairs.append("   </children>\n  </group>\n");
        }
        String spec = "<groups>\n <group level=\"1\" cache-level=\"0\">\n  <cpu count=\"24\" mask=\"ffffff\">"
                + cpuList(0, 24) + "</cpu>\n  <children>\n" + pairs + "  </children>\n </group>\n</groups>\n";
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.parseTopologySpec(spec);
        assertThat(lps, hasSize(24));
        assertThat(cores(lps), is(12L));
        assertThat(packages(lps), is(2L));
        assertThat(lps.get(1).getPhysicalProcessorNumber(), is(lps.get(0).getPhysicalProcessorNumber()));
        assertThat(lps.get(12).getPhysicalPackageNumber(), is(1));
    }

    @Test
    void testParseTopologySpecOnePackageSmt() {
        // Thread groups directly under the root are cores, not packages
        String spec = """
                <groups>
                 <group level="1" cache-level="3">
                  <cpu count="4" mask="f">0, 1, 2, 3</cpu>
                  <children>
                   <group level="2" cache-level="2">
                    <cpu count="2" mask="3">0, 1</cpu>
                    <flags><flag name="THREAD">THREAD group</flag><flag name="SMT">SMT group</flag></flags>
                   </group>
                   <group level="2" cache-level="2">
                    <cpu count="2" mask="c">2, 3</cpu>
                    <flags><flag name="THREAD">THREAD group</flag><flag name="SMT">SMT group</flag></flags>
                   </group>
                  </children>
                 </group>
                </groups>
                """;
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.parseTopologySpec(spec);
        assertThat(cores(lps), is(2L));
        assertThat(packages(lps), is(1L));
    }

    @Test
    void testParseTopologySpecSmtFlagAlone() {
        String spec = """
                <groups>
                 <group level="1" cache-level="2">
                  <cpu count="2" mask="3">0, 1</cpu>
                  <children>
                   <group level="2" cache-level="1">
                    <cpu count="2" mask="3">0, 1</cpu>
                    <flags><flag name="SMT">SMT group</flag></flags>
                   </group>
                  </children>
                 </group>
                </groups>
                """;
        assertThat(cores(FreeBsdCentralProcessor.parseTopologySpec(spec)), is(1L));
    }

    @Test
    void testParseTopologySpecOver64Cpus() {
        String listed = "<groups>\n <group level=\"1\" cache-level=\"3\">\n  <cpu count=\"128\" mask=\"0\">"
                + cpuList(0, 128) + "</cpu>\n </group>\n</groups>\n";
        assertThat(FreeBsdCentralProcessor.parseTopologySpec(listed), hasSize(128));
        // Without a CPU list, the mask words cover 64 CPUs each, lowest first
        String masked = "<groups>\n <group level=\"1\" cache-level=\"3\">\n"
                + "  <cpu count=\"66\" mask=\"ffffffffffffffff,3\"></cpu>\n </group>\n</groups>\n";
        List<LogicalProcessor> lps = FreeBsdCentralProcessor.parseTopologySpec(masked);
        assertThat(lps, hasSize(66));
        assertThat(lps.get(65).getProcessorNumber(), is(65));
    }

    @Test
    void testParseTopologySpecEmpty() {
        assertThat(FreeBsdCentralProcessor.parseTopologySpec("").isEmpty(), is(true));
    }

    @Test
    void testAssignNumaNodes() {
        List<LogicalProcessor> lps = List.of(new LogicalProcessor(0, 0, 0), new LogicalProcessor(1, 1, 0),
                new LogicalProcessor(2, 0, 1), new LogicalProcessor(3, 1, 1));
        // A single domain, as on cfarm430, keeps node 0 without reading any CPU's domain
        assertThat(FreeBsdCentralProcessor.assignNumaNodes(lps, 1, cpu -> {
            throw new AssertionError("read the domain of cpu " + cpu);
        }), is(lps));
        List<LogicalProcessor> numa = FreeBsdCentralProcessor.assignNumaNodes(lps, 2, cpu -> cpu / 2);
        assertThat(numa.stream().map(LogicalProcessor::getNumaNode).toList(), is(List.of(0, 0, 1, 1)));
        assertThat(numa.stream().map(LogicalProcessor::getPhysicalPackageNumber).toList(), is(List.of(0, 0, 1, 1)));
        assertThat(numa.stream().map(LogicalProcessor::getPhysicalProcessorNumber).toList(), is(List.of(0, 1, 0, 1)));
    }

    // DragonFly BSD 6.4 on cfarm152: no kern.sched.topology_spec, eight CPUs each on its own chip, and no core_id
    private static final Map<String, String> DRAGONFLY_8_CHIPS = IntStream.range(0, 8).boxed()
            .collect(Collectors.toMap(i -> "hw.cpu_topology.cpu" + i + ".physical_id", String::valueOf));

    @Test
    void testDragonFlyTopologyFromCpuTopologySysctls() {
        CentralProcessor cpu = stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8"), new double[0]);
        assertThat(cpu.getLogicalProcessorCount(), is(8));
        assertThat(cpu.getPhysicalProcessorCount(), is(8));
        assertThat(cpu.getPhysicalPackageCount(), is(8));
        assertThat(cpu.getLogicalProcessors().stream().map(LogicalProcessor::getPhysicalPackageNumber).toList(),
                is(List.of(0, 1, 2, 3, 4, 5, 6, 7)));

        // A core_id, where DragonFly publishes one, pairs SMT siblings onto one core
        CentralProcessor smt = stub(
                sysctls(Map.of(), "hw.ncpu", "4", "hw.cpu_topology.cpu0.core_id", "0", "hw.cpu_topology.cpu1.core_id",
                        "0", "hw.cpu_topology.cpu2.core_id", "1", "hw.cpu_topology.cpu3.core_id", "1"),
                new double[0]);
        assertThat(smt.getLogicalProcessorCount(), is(4));
        assertThat(smt.getPhysicalProcessorCount(), is(2));
        assertThat(smt.getPhysicalPackageCount(), is(1));
    }

    @Test
    void testMaxFreqFromFreqLevels() {
        // cpufreq(4) lists each level as MHz/milliwatts, highest first, with -1 for a power it does not know
        assertThat(stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8", "dev.cpu.0.freq_levels",
                "2501/32000 2187/27125 2000/24000", "machdep.tsc_freq", "2200002588"), new double[0]).getMaxFreq(),
                is(2_501_000_000L));
        assertThat(stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8", "dev.cpu.0.freq_levels", "1200/-1 2400/-1 1800/-1"),
                new double[0]).getMaxFreq(), is(2_400_000_000L));
    }

    @Test
    void testFreqFallsBackToTscFreq() {
        // cfarm430, a FreeBSD 16 VM, has no cpufreq driver: no dev.cpu.0.freq or freq_levels, and the TSC in Hz
        FreeBsdCentralProcessor vm = stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8", "machdep.tsc_freq", "2200002588"),
                new double[0]);
        assertThat(vm.getMaxFreq(), is(2_200_002_588L));
        assertThat(vm.queryCurrentFreq(), is(new long[] { 2_200_002_588L }));
        // Levels that do not parse count as none
        assertThat(stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8", "dev.cpu.0.freq_levels", "garbage",
                "machdep.tsc_freq", "2200002588"), new double[0]).getMaxFreq(), is(2_200_002_588L));
        // Neither source
        FreeBsdCentralProcessor none = stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8"), new double[0]);
        assertThat(none.getMaxFreq(), is(-1L));
        assertThat(none.queryCurrentFreq(), is(new long[] { -1L }));
    }

    @Test
    void testCurrentFreqFromDevCpuFreq() {
        // dev.cpu.0.freq is in MHz, and is preferred to the TSC
        assertThat(stub(
                sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8", "dev.cpu.0.freq", "1800", "machdep.tsc_freq", "2200002588"),
                new double[0]).queryCurrentFreq(), is(new long[] { 1_800_000_000L }));
        // A frequency of 0 is no reading
        assertThat(stub(
                sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8", "dev.cpu.0.freq", "0", "machdep.tsc_freq", "2200002588"),
                new double[0]).queryCurrentFreq(), is(new long[] { 2_200_002_588L }));
    }

    @Test
    void testSystemLoadAverage() {
        // vm.loadavg on cfarm430 read { 1.06 1.04 1.05 }
        CentralProcessor cpu = stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8"), new double[] { 1.06, 1.04, 1.05 });
        assertThat(cpu.getSystemLoadAverage(3), is(new double[] { 1.06, 1.04, 1.05 }));
        assertThat(cpu.getSystemLoadAverage(1), is(new double[] { 1.06 }));
        assertThrows(IllegalArgumentException.class, () -> cpu.getSystemLoadAverage(0));
        assertThrows(IllegalArgumentException.class, () -> cpu.getSystemLoadAverage(4));

        // Fewer samples than asked for, or a failed call, reports every one as unknown
        CentralProcessor partial = stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8"), new double[] { 1.06 });
        assertThat(partial.getSystemLoadAverage(3), is(new double[] { -1d, -1d, -1d }));
        assertThat(partial.getSystemLoadAverage(1), is(new double[] { 1.06 }));
        CentralProcessor failed = stub(sysctls(DRAGONFLY_8_CHIPS, "hw.ncpu", "8"), null);
        assertThat(failed.getSystemLoadAverage(2), is(new double[] { -1d, -1d }));
    }

    /** Copies the base sysctls and adds name/value pairs to them. */
    private static Map<String, String> sysctls(Map<String, String> base, String... pairs) {
        Map<String, String> sysctls = new HashMap<>(base);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            sysctls.put(pairs[i], pairs[i + 1]);
        }
        return sysctls;
    }

    /**
     * A processor whose sysctls are read from a map, a missing name giving the default, and whose getloadavg returns as
     * many of the given samples as fit, or fails if they are null. An anonymous class, because the constructor reads
     * the topology before a subclass's own fields are set, but a captured variable is already there.
     */
    private static FreeBsdCentralProcessor stub(Map<String, String> sysctls, double @Nullable [] loadavg) {
        return new FreeBsdCentralProcessor() {
            @Override
            protected String sysctlString(String name, String def) {
                return sysctls.getOrDefault(name, def);
            }

            @Override
            protected long sysctlLong(String name, long def) {
                String value = sysctls.get(name);
                return value == null ? def : ParseUtil.parseLongOrDefault(value, def);
            }

            @Override
            protected int sysctlInt(String name, int def) {
                String value = sysctls.get(name);
                return value == null ? def : ParseUtil.parseIntOrDefault(value, def);
            }

            @Override
            protected long @Nullable [] queryCpTimes(String name) {
                return null;
            }

            @Override
            protected int getloadavgNative(double[] average, int nelem) {
                if (loadavg == null) {
                    return -1;
                }
                int n = Math.min(nelem, loadavg.length);
                System.arraycopy(loadavg, 0, average, 0, n);
                return n;
            }
        };
    }
}
