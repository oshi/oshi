/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static oshi.util.TestFileUtil.writeFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.hardware.CentralProcessor.LogicalProcessor;
import oshi.hardware.CentralProcessor.ProcessorCache;
import oshi.hardware.CentralProcessor.ProcessorIdentifier;
import oshi.util.linux.SysPath;
import oshi.util.tuples.Quartet;
import oshi.util.tuples.Triplet;

class LinuxCentralProcessorTest {

    private static final double EPS = 1e-6;

    // -------------------------------------------------------------------------
    // parseCpuidOutput
    // -------------------------------------------------------------------------

    @Test
    void testParseCpuidOutputValid() {
        // Real cpuid -1r output for leaf 0x00000001
        List<String> lines = """
                CPU 0:
                   0x00000000 0x00: eax=0x00000016 ebx=0x756e6547 ecx=0x6c65746e edx=0x49656e69
                   0x00000001 0x00: eax=0x000906ea ebx=0x00100800 ecx=0x7ffafbbf edx=0xbfebfbff
                """.lines().toList();
        String result = LinuxCentralProcessor.parseCpuidOutput(lines);
        assertThat(result, is("bfebfbff000906ea"));
    }

    @Test
    void testParseCpuidOutputNoMatch() {
        List<String> lines = List.of("CPU 0:",
                "   0x00000000 0x00: eax=0x00000016 ebx=0x756e6547 ecx=0x6c65746e edx=0x49656e69");
        assertThat(LinuxCentralProcessor.parseCpuidOutput(lines), is(nullValue()));
    }

    @Test
    void testParseCpuidOutputMalformed() {
        // Leaf 0x00000001 present but edx missing — should return null to allow fallback
        List<String> lines = List.of("   0x00000001 0x00: eax=0x000906ea ebx=0x00100800 ecx=0x7ffafbbf");
        assertThat(LinuxCentralProcessor.parseCpuidOutput(lines), is(nullValue()));
    }

    @Test
    void testParseCpuidOutputEmpty() {
        assertThat(LinuxCentralProcessor.parseCpuidOutput(Collections.emptyList()), is(nullValue()));
    }

    // -------------------------------------------------------------------------
    // createMIDR
    // -------------------------------------------------------------------------

    @Test
    void testCreateMIDRBasic() {
        // vendor=0x41 (ARM), stepping=r1p3, model=0xd07, family=8
        String midr = LinuxCentralProcessor.createMIDR("0x41", "r1p3", "0xd07", "8");
        // Implementer 0x41 << 24 = 0x41000000
        // Variant 1 << 20 = 0x00100000
        // Architecture 8 << 16 = 0x00080000
        // PartNum 0xd07 << 4 = 0x0000D070
        // Revision 3 = 0x00000003
        // Total = 0x41180073... let me compute:
        // 0x41 << 24 = 0x41000000
        // 1 << 20 = 0x00100000
        // 8 << 16 = 0x00080000
        // 0xd07 << 4 = 0x0000D070
        // 3 = 0x00000003
        // Sum = 0x4118D073
        assertThat(midr, is("4118D073"));
    }

    @Test
    void testCreateMIDRNoStepping() {
        // No rnpn stepping format
        String midr = LinuxCentralProcessor.createMIDR("0x41", "", "0xd03", "8");
        // 0x41 << 24 + 8 << 16 + 0xd03 << 4 = 0x4108D030
        assertThat(midr, is("4108D030"));
    }

    @Test
    void testCreateMIDRZeroValues() {
        String midr = LinuxCentralProcessor.createMIDR("0x0", "r0p0", "0x0", "0");
        assertThat(midr, is("00000000"));
    }

    // -------------------------------------------------------------------------
    // getSystemLoadAverage
    // -------------------------------------------------------------------------

    @Test
    void testGetSystemLoadAverageThreeElements() {
        double[] avg = LinuxCentralProcessor.getSystemLoadAverage(3, "1.25 0.75 0.50 1/234 5678");
        assertThat(avg.length, is(3));
        assertThat(avg[0], closeTo(1.25, EPS));
        assertThat(avg[1], closeTo(0.75, EPS));
        assertThat(avg[2], closeTo(0.50, EPS));
    }

    @Test
    void testGetSystemLoadAverageOneElement() {
        double[] avg = LinuxCentralProcessor.getSystemLoadAverage(1, "2.00 1.00 0.50 1/100 999");
        assertThat(avg.length, is(1));
        assertThat(avg[0], closeTo(2.0, EPS));
    }

    @Test
    void testGetSystemLoadAverageEmptyContent() {
        double[] avg = LinuxCentralProcessor.getSystemLoadAverage(3, "");
        assertThat(avg.length, is(3));
        assertThat(avg[0], closeTo(-1d, EPS));
        assertThat(avg[1], closeTo(-1d, EPS));
        assertThat(avg[2], closeTo(-1d, EPS));
    }

    @Test
    void testGetSystemLoadAverageInvalidNelem() {
        assertThrows(IllegalArgumentException.class, () -> LinuxCentralProcessor.getSystemLoadAverage(0, "1 2 3"));
        assertThrows(IllegalArgumentException.class, () -> LinuxCentralProcessor.getSystemLoadAverage(4, "1 2 3"));
    }

    @Test
    @EnabledOnOs(OS.LINUX) // constructing a LinuxCentralProcessor initializes Linux-only SysPath
    void testGetSystemLoadAverageNativeFullResult() {
        StubLinuxCentralProcessor cpu = new StubLinuxCentralProcessor(new double[] { 1.0, 5.0, 15.0 }, 3);
        double[] avg = cpu.getSystemLoadAverage(3);
        assertThat(avg[0], closeTo(1.0, EPS));
        assertThat(avg[1], closeTo(5.0, EPS));
        assertThat(avg[2], closeTo(15.0, EPS));
    }

    @Test
    @EnabledOnOs(OS.LINUX) // constructing a LinuxCentralProcessor initializes Linux-only SysPath
    void testGetSystemLoadAverageNativePartialResultFillsNegative() {
        // Native call returns fewer samples than requested: all-or-nothing, whole array becomes -1
        StubLinuxCentralProcessor cpu = new StubLinuxCentralProcessor(new double[] { 1.0, 5.0, 15.0 }, 2);
        double[] avg = cpu.getSystemLoadAverage(3);
        assertThat(avg[0], closeTo(-1d, EPS));
        assertThat(avg[1], closeTo(-1d, EPS));
        assertThat(avg[2], closeTo(-1d, EPS));
    }

    @Test
    @EnabledOnOs(OS.LINUX) // constructing a LinuxCentralProcessor initializes Linux-only SysPath
    void testGetSystemLoadAverageNativeInvalidNelem() {
        StubLinuxCentralProcessor cpu = new StubLinuxCentralProcessor(new double[0], 0);
        assertThrows(IllegalArgumentException.class, () -> cpu.getSystemLoadAverage(0));
        assertThrows(IllegalArgumentException.class, () -> cpu.getSystemLoadAverage(4));
    }

    // -------------------------------------------------------------------------
    // frequency queries
    // -------------------------------------------------------------------------

    @Test
    @EnabledOnOs(OS.LINUX) // constructing a LinuxCentralProcessor initializes Linux-only SysPath
    void testFrequencyQueriesEnumerateCpusOnce() {
        // A fixed path, so the count does not depend on what this host's sysfs holds: an enumeration that finds
        // no CPUs is rightly tried again
        AtomicInteger enumerations = new AtomicInteger();
        LinuxCentralProcessor cpu = new StubLinuxCentralProcessor(new double[0], 0) {
            @Override
            protected @Nullable List<String> enumerateCpuSyspathsViaUdev() {
                enumerations.incrementAndGet();
                return Collections.singletonList(SysPath.CPU + "cpu0");
            }
        };
        // Reading the topology in the constructor enumerated them once already
        enumerations.set(0);
        cpu.queryCurrentFreq();
        cpu.queryMaxFreqFromUdev();
        cpu.queryCurrentFreq();
        assertThat("The CPUs' sysfs paths should be enumerated once for all frequency queries", enumerations.get(),
                is(1));
    }

    @Test
    @EnabledOnOs(OS.LINUX) // constructing a LinuxCentralProcessor initializes Linux-only SysPath
    void testCurrentFreqIgnoresDigitsAboveCpu(@TempDir Path tempDir) throws IOException {
        List<String> syspaths = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Path cpu = tempDir.resolve("host7/cpu" + i);
            Files.createDirectories(cpu.resolve("cpufreq"));
            writeFile(cpu.resolve("cpufreq/scaling_cur_freq"), String.valueOf(1000 + i));
            syspaths.add(cpu.toString());
        }
        LinuxCentralProcessor cpu = new StubLinuxCentralProcessor(new double[0], 0) {
            @Override
            protected @Nullable List<String> enumerateCpuSyspathsViaUdev() {
                return syspaths;
            }
        };
        long[] freqs = new long[3];
        assertThat(cpu.queryCurrentFreqFromUdev(freqs), is(true));
        assertThat(freqs, is(new long[] { 1_000_000L, 1_001_000L, 1_002_000L }));
    }

    // -------------------------------------------------------------------------
    // parseCurrentFreqFromCpuinfo
    // -------------------------------------------------------------------------

    @Test
    void testParseCurrentFreqFromCpuinfoX86() {
        long[] freqs = new long[3];
        LinuxCentralProcessor.parseCurrentFreqFromCpuinfo(
                List.of("processor\t: 0", "cpu MHz\t\t: 2400.125", "processor\t: 1", "cpu MHz\t\t: 800.000"), freqs);
        assertThat("No line for the last processor", freqs, is(new long[] { 2_400_125_000L, 800_000_000L, -1L }));
    }

    @Test
    void testParseCurrentFreqFromCpuinfoS390() {
        long[] freqs = new long[2];
        LinuxCentralProcessor.parseCurrentFreqFromCpuinfo(List.of("cpu number      : 0", "cpu MHz dynamic : 5504",
                "cpu MHz static  : 5508", "cpu number      : 1", "cpu MHz dynamic : 4100", "cpu MHz static  : 5508"),
                freqs);
        assertThat(freqs, is(new long[] { 5_504_000_000L, 4_100_000_000L }));
    }

    // -------------------------------------------------------------------------
    // cpuSyspathsFromSysfs
    // -------------------------------------------------------------------------

    @Test
    void testCpuSyspathsFromSysfs(@TempDir Path tempDir) throws IOException {
        Files.createDirectories(tempDir.resolve("cpu0"));
        Files.createDirectories(tempDir.resolve("cpu1"));
        Files.createDirectories(tempDir.resolve("cpufreq")); // not a cpuN entry
        List<String> syspaths = LinuxCentralProcessor.cpuSyspathsFromSysfs(tempDir.toString());
        assertThat(syspaths, hasSize(2));
        assertThat(syspaths.stream().anyMatch(p -> p.endsWith("cpu0")), is(true));
        assertThat(syspaths.stream().anyMatch(p -> p.endsWith("cpu1")), is(true));
    }

    @Test
    void testCpuSyspathsFromSysfsNonexistentPath(@TempDir Path tempDir) {
        assertThat(LinuxCentralProcessor.cpuSyspathsFromSysfs(tempDir.resolve("missing").toString()), is(empty()));
    }

    // -------------------------------------------------------------------------
    // queryMaxFreqFromCpuFreqPath
    // -------------------------------------------------------------------------

    @Test
    void testQueryMaxFreqFromCpuFreqPathWithPolicies(@TempDir Path tempDir) throws IOException {
        Path cpuFreq = tempDir.resolve("cpufreq");
        Path policy0 = cpuFreq.resolve("policy0");
        Path policy1 = cpuFreq.resolve("policy1");
        Files.createDirectories(policy0);
        Files.createDirectories(policy1);
        writeFile(policy0.resolve("scaling_max_freq"), "3600000");
        writeFile(policy1.resolve("scaling_max_freq"), "4200000");

        long maxFreq = LinuxCentralProcessor.queryMaxFreqFromCpuFreqPath(cpuFreq.toString());
        // 4200000 kHz * 1000 = 4200000000 Hz
        assertThat(maxFreq, is(4200000000L));
    }

    @Test
    void testQueryMaxFreqFallbackToCpuinfoMaxFreq(@TempDir Path tempDir) throws IOException {
        Path cpuFreq = tempDir.resolve("cpufreq");
        Path policy0 = cpuFreq.resolve("policy0");
        Files.createDirectories(policy0);
        // scaling_max_freq is 0, fall back to cpuinfo_max_freq
        writeFile(policy0.resolve("scaling_max_freq"), "0");
        writeFile(policy0.resolve("cpuinfo_max_freq"), "2500000");

        long maxFreq = LinuxCentralProcessor.queryMaxFreqFromCpuFreqPath(cpuFreq.toString());
        assertThat(maxFreq, is(2500000000L));
    }

    @Test
    void testQueryMaxFreqNonexistentPath(@TempDir Path tempDir) {
        long maxFreq = LinuxCentralProcessor.queryMaxFreqFromCpuFreqPath(tempDir.resolve("missing").toString());
        assertThat(maxFreq, is(-1L));
    }

    @Test
    void testQueryMaxFreqNoPolicies(@TempDir Path tempDir) throws IOException {
        Path cpuFreq = tempDir.resolve("cpufreq");
        Files.createDirectories(cpuFreq);
        // Directory exists but no policy subdirectories

        long maxFreq = LinuxCentralProcessor.queryMaxFreqFromCpuFreqPath(cpuFreq.toString());
        assertThat(maxFreq, is(-1L));
    }

    // -------------------------------------------------------------------------
    // readTopologyFromSysfs
    // -------------------------------------------------------------------------

    @Test
    void testReadTopologyFromSysfsNonexistentPath(@TempDir Path tempDir) {
        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.resolve("missing").toString());
        assertThat(result.getA(), is(empty()));
        assertThat(result.getB(), is(empty()));
        assertThat(result.getC().isEmpty(), is(true));
        assertThat(result.getD().isEmpty(), is(true));
    }

    @Test
    void testReadTopologyFromSysfsSingleCpu(@TempDir Path tempDir) throws IOException {
        Path cpu0 = tempDir.resolve("cpu0");
        Files.createDirectories(cpu0.resolve("topology"));
        writeFile(cpu0.resolve("topology/core_id"), "0");
        writeFile(cpu0.resolve("topology/physical_package_id"), "0");
        writeFile(cpu0.resolve("cpu_capacity"), "1024");

        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.toString());
        assertThat(result.getA(), hasSize(1));
        LogicalProcessor lp = result.getA().get(0);
        assertThat(lp.getPhysicalProcessorNumber(), is(0));
        assertThat(lp.getPhysicalPackageNumber(), is(0));
        // cpu_capacity value stored in coreEfficiencyMap keyed by (pkg<<16)+core = 0
        assertThat(result.getC().containsKey(0), is(true));
        assertThat(result.getC().get(0), is(1024));
    }

    @Test
    void testReadTopologyFromSysfsMultiCpu(@TempDir Path tempDir) throws IOException {
        for (int i = 0; i < 4; i++) {
            Path cpu = tempDir.resolve("cpu" + i);
            Files.createDirectories(cpu.resolve("topology"));
            writeFile(cpu.resolve("topology/core_id"), String.valueOf(i % 2));
            writeFile(cpu.resolve("topology/physical_package_id"), "0");
        }

        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.toString());
        assertThat(result.getA(), hasSize(4));
    }

    @Test
    void testProcessorNumberIgnoresDigitsAboveCpu(@TempDir Path tempDir) throws IOException {
        Path cpuPath = tempDir.resolve("host7/sys/devices/system/cpu");
        for (int i = 0; i < 3; i++) {
            Files.createDirectories(cpuPath.resolve("cpu" + i));
        }
        assertThat(LinuxCentralProcessor.readTopologyFromSysfs(cpuPath.toString()).getA().stream()
                .map(LogicalProcessor::getProcessorNumber).toList(), containsInAnyOrder(0, 1, 2));
    }

    @Test
    void testReadTopologyFromSysfsWithCache(@TempDir Path tempDir) throws IOException {
        Path cpu0 = tempDir.resolve("cpu0");
        Files.createDirectories(cpu0.resolve("topology"));
        writeFile(cpu0.resolve("topology/core_id"), "0");
        writeFile(cpu0.resolve("topology/physical_package_id"), "0");

        Path index0 = cpu0.resolve("cache/index0");
        Files.createDirectories(index0);
        writeFile(index0.resolve("level"), "1");
        writeFile(index0.resolve("type"), "Data");
        writeFile(index0.resolve("ways_of_associativity"), "8");
        writeFile(index0.resolve("coherency_line_size"), "64");
        writeFile(index0.resolve("size"), "32K");

        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.toString());
        assertThat(result.getB(), hasSize(1));
        ProcessorCache cache = result.getB().get(0);
        assertThat(cache.getLevel(), is((byte) 1));
        assertThat(cache.getType(), is(ProcessorCache.Type.DATA));
        assertThat(cache.getAssociativity(), is((byte) 8));
        assertThat(cache.getLineSize(), is((short) 64));
        assertThat(cache.getCacheSize(), is(32768));
    }

    @Test
    void testReadTopologyFromSysfsWithModAlias(@TempDir Path tempDir) throws IOException {
        Path cpu0 = tempDir.resolve("cpu0");
        Files.createDirectories(cpu0.resolve("topology"));
        writeFile(cpu0.resolve("topology/core_id"), "0");
        writeFile(cpu0.resolve("topology/physical_package_id"), "0");
        writeFile(cpu0.resolve("uevent"), "MODALIAS=cpu:type:aarch64:feature:0001");

        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.toString());
        assertThat(result.getD().get(0), is("cpu:type:aarch64:feature:0001"));
    }

    // -------------------------------------------------------------------------
    // readTopologyFromCpuinfo
    // -------------------------------------------------------------------------

    @Test
    void testReadTopologyFromCpuinfoSingleProcessor() {
        List<String> lines = List.of("processor\t: 0", "core id\t\t: 0", "physical id\t: 0");
        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromCpuinfo(lines);
        assertThat(result.getA(), hasSize(1));
        LogicalProcessor lp = result.getA().get(0);
        assertThat(lp.getProcessorNumber(), is(0));
        assertThat(lp.getPhysicalProcessorNumber(), is(0));
        assertThat(lp.getPhysicalPackageNumber(), is(0));
    }

    @Test
    void testReadTopologyFromCpuinfoMultiProcessor() {
        List<String> lines = """
                processor\t: 0
                core id\t\t: 0
                physical id\t: 0

                processor\t: 1
                core id\t\t: 1
                physical id\t: 0

                processor\t: 2
                core id\t\t: 0
                physical id\t: 1
                """.lines().toList();
        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromCpuinfo(lines);
        assertThat(result.getA(), hasSize(3));
        // Verify second processor
        LogicalProcessor lp1 = result.getA().get(1);
        assertThat(lp1.getProcessorNumber(), is(1));
        assertThat(lp1.getPhysicalProcessorNumber(), is(1));
        // Verify third processor on different package
        LogicalProcessor lp2 = result.getA().get(2);
        assertThat(lp2.getPhysicalPackageNumber(), is(1));
    }

    @Test
    void testReadTopologyFromCpuinfoCpuNumber() {
        // Some architectures use "cpu number" instead of "core id"
        List<String> lines = List.of("processor\t: 0", "cpu number\t: 5", "physical id\t: 0");
        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromCpuinfo(lines);
        assertThat(result.getA().get(0).getPhysicalProcessorNumber(), is(5));
    }

    @Test
    void testReadTopologyFromCpuinfoEmptyInput() {
        // Even with empty input, the method adds one default processor
        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromCpuinfo(Collections.emptyList());
        assertThat(result.getA(), hasSize(1));
        assertThat(result.getA().get(0).getProcessorNumber(), is(0));
    }

    // -------------------------------------------------------------------------
    // readTopologyFromSysfs — additional coverage
    // -------------------------------------------------------------------------

    @Test
    void testReadTopologyFromSysfsWithNumaNode(@TempDir Path tempDir) throws IOException {
        Path cpu0 = tempDir.resolve("cpu0");
        Files.createDirectories(cpu0.resolve("topology"));
        writeFile(cpu0.resolve("topology/core_id"), "0");
        writeFile(cpu0.resolve("topology/physical_package_id"), "0");
        // Use non-zero NUMA node to verify parsing (default is 0)
        Path numaNode = cpu0.resolve("node3");
        Files.createDirectories(numaNode);

        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.toString());
        assertThat(result.getA(), hasSize(1));
        assertThat(result.getA().get(0).getNumaNode(), is(3));
    }

    @Test
    void testReadTopologyFromSysfsWithCacheTypes(@TempDir Path tempDir) throws IOException {
        Path cpu0 = tempDir.resolve("cpu0");
        Files.createDirectories(cpu0.resolve("topology"));
        writeFile(cpu0.resolve("topology/core_id"), "0");
        writeFile(cpu0.resolve("topology/physical_package_id"), "0");

        // Add Instruction cache
        Path index0 = cpu0.resolve("cache/index0");
        Files.createDirectories(index0);
        writeFile(index0.resolve("level"), "1");
        writeFile(index0.resolve("type"), "Instruction");
        writeFile(index0.resolve("ways_of_associativity"), "4");
        writeFile(index0.resolve("coherency_line_size"), "64");
        writeFile(index0.resolve("size"), "64K");

        // Add Unified L2 cache
        Path index1 = cpu0.resolve("cache/index1");
        Files.createDirectories(index1);
        writeFile(index1.resolve("level"), "2");
        writeFile(index1.resolve("type"), "Unified");
        writeFile(index1.resolve("ways_of_associativity"), "16");
        writeFile(index1.resolve("coherency_line_size"), "64");
        writeFile(index1.resolve("size"), "512K");

        Quartet<List<LogicalProcessor>, List<ProcessorCache>, Map<Integer, Integer>, Map<Integer, String>> result = LinuxCentralProcessor
                .readTopologyFromSysfs(tempDir.toString());
        assertThat(result.getB(), hasSize(2));
    }

    // -------------------------------------------------------------------------
    // mapNumaNodesFromLscpu
    // -------------------------------------------------------------------------

    // Fixture: lscpu -p=cpu,node output
    private static final List<String> LSCPU_NUMA = """
            # The following is the parsable format, which can be fed to other
            # programs. Each different item in every column has an unique ID
            # starting from zero.
            # CPU,Node
            0,0
            1,0
            2,1
            3,1
            """.lines().toList();

    @Test
    void testMapNumaNodesFromLscpu() {
        Map<Integer, Integer> result = LinuxCentralProcessor.mapNumaNodesFromLscpu(LSCPU_NUMA);
        assertThat(result.size(), is(4));
        assertThat(result.get(0), is(0));
        assertThat(result.get(1), is(0));
        assertThat(result.get(2), is(1));
        assertThat(result.get(3), is(1));
    }

    @Test
    void testMapNumaNodesFromLscpuEmpty() {
        Map<Integer, Integer> result = LinuxCentralProcessor.mapNumaNodesFromLscpu(Collections.emptyList());
        assertThat(result.isEmpty(), is(true));
    }

    @Test
    void testMapNumaNodesFromLscpuCommentsOnly() {
        List<String> comments = List.of("# comment1", "# comment2");
        Map<Integer, Integer> result = LinuxCentralProcessor.mapNumaNodesFromLscpu(comments);
        assertThat(result.isEmpty(), is(true));
    }

    // -------------------------------------------------------------------------
    // mapCachesFromLscpu
    // -------------------------------------------------------------------------

    // Fixture: lscpu -B -C --json output
    private static final List<String> LSCPU_CACHE_JSON = """
            {
               "caches": [
                  {
                     "name": "L1d",
                     "one-size": "32768",
                     "all-size": null,
                     "ways": 8,
                     "type": "Data",
                     "level": 1,
                     "sets": null,
                     "coherency-size": 64
                  },
                  {
                     "name": "L1i",
                     "one-size": "32768",
                     "all-size": null,
                     "ways": 8,
                     "type": "Instruction",
                     "level": 1,
                     "sets": null,
                     "coherency-size": 64
                  },
                  {
                     "name": "L2",
                     "one-size": "262144",
                     "all-size": null,
                     "ways": 4,
                     "type": "Unified",
                     "level": 2,
                     "sets": null,
                     "coherency-size": 64
                  },
                  {
                     "name": "L3",
                     "one-size": "16777216",
                     "all-size": null,
                     "ways": null,
                     "type": "Unified",
                     "level": 3,
                     "sets": null,
                     "coherency-size": 64
                  }
               ]
            }
            """.lines().toList();

    @Test
    void testMapCachesFromLscpu() {
        Set<ProcessorCache> result = LinuxCentralProcessor.mapCachesFromLscpu(LSCPU_CACHE_JSON);
        assertThat(result, hasSize(4));

        ProcessorCache l1d = new ProcessorCache(1, 8, 64, 32768L, ProcessorCache.Type.DATA);
        assertThat(result.contains(l1d), is(true));

        ProcessorCache l1i = new ProcessorCache(1, 8, 64, 32768L, ProcessorCache.Type.INSTRUCTION);
        assertThat(result.contains(l1i), is(true));

        ProcessorCache l2 = new ProcessorCache(2, 4, 64, 262144L, ProcessorCache.Type.UNIFIED);
        assertThat(result.contains(l2), is(true));

        // L3 ways is null, so associativity should be 0
        ProcessorCache l3 = new ProcessorCache(3, 0, 64, 16777216L, ProcessorCache.Type.UNIFIED);
        assertThat(result.contains(l3), is(true));
    }

    @Test
    void testMapCachesFromLscpuEmpty() {
        Set<ProcessorCache> result = LinuxCentralProcessor.mapCachesFromLscpu(Collections.emptyList());
        assertThat(result, is(empty()));
    }

    // -------------------------------------------------------------------------
    // parseProcessorIdFromCpuinfo
    // -------------------------------------------------------------------------

    @Test
    void testParseProcessorIdFromCpuinfoX86() {
        List<String> cpuinfo = """
                processor\t: 0
                vendor_id\t: GenuineIntel
                cpu family\t: 6
                model\t\t: 158
                model name\t: Intel(R) Core(TM) i7-8700K CPU @ 3.70GHz
                stepping\t: 10
                flags\t\t: fpu vme de pse tsc msr pae mce cx8 apic sep lm constant_tsc
                """.lines().toList();
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cpuinfo);
        assertThat(id.vendor(), is("GenuineIntel"));
        assertThat(id.name(), is("Intel(R) Core(TM) i7-8700K CPU @ 3.70GHz"));
        assertThat(id.family(), is("6"));
        assertThat(id.model(), is("158"));
        assertThat(id.stepping(), is("10"));
        assertThat(id.cpu64bit(), is(true));
    }

    @Test
    void testParseProcessorIdFromCpuinfoArm() {
        // Raspberry Pi style aarch64 /proc/cpuinfo: vendor from implementer, family from architecture, model from part,
        // stepping synthesized from variant (r0) + revision (p3)
        List<String> cpuinfo = """
                processor\t: 0
                BogoMIPS\t: 108.00
                Features\t: fp asimd evtstrm crc32 cpuid
                CPU implementer\t: 0x41
                CPU architecture: 8
                CPU variant\t: 0x0
                CPU part\t: 0xd08
                CPU revision\t: 3
                """.lines().toList();
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cpuinfo);
        assertThat(id.vendor(), is("0x41"));
        assertThat(id.family(), is("8"));
        assertThat(id.model(), is("0xd08"));
        assertThat(id.stepping(), is("r0p3"));
        assertThat(id.name(), is(""));
        assertThat("ARMv8 is 64-bit", id.cpu64bit(), is(true));
    }

    @Test
    void testParseProcessorIdFromCpuinfoRaspberryPiBoardLines() {
        // A Compute Module 4 on a Yocto image (Serial removed): the Raspberry Pi kernel appends the board after the
        // cores, and its "Model" line must not replace the part, or the microarchitecture lookup fails
        List<String> cpuinfo = """
                processor\t: 0
                BogoMIPS\t: 108.00
                Features\t: fp asimd evtstrm crc32 cpuid
                CPU implementer\t: 0x41
                CPU architecture: 8
                CPU variant\t: 0x0
                CPU part\t: 0xd08
                CPU revision\t: 3

                processor\t: 1
                BogoMIPS\t: 108.00
                Features\t: fp asimd evtstrm crc32 cpuid
                CPU implementer\t: 0x41
                CPU architecture: 8
                CPU variant\t: 0x0
                CPU part\t: 0xd08
                CPU revision\t: 3

                processor\t: 2
                BogoMIPS\t: 108.00
                Features\t: fp asimd evtstrm crc32 cpuid
                CPU implementer\t: 0x41
                CPU architecture: 8
                CPU variant\t: 0x0
                CPU part\t: 0xd08
                CPU revision\t: 3

                processor\t: 3
                BogoMIPS\t: 108.00
                Features\t: fp asimd evtstrm crc32 cpuid
                CPU implementer\t: 0x41
                CPU architecture: 8
                CPU variant\t: 0x0
                CPU part\t: 0xd08
                CPU revision\t: 3

                Revision\t: a03140
                Model\t\t: Raspberry Pi Compute Module 4 Rev 1.0
                """.lines().toList();
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cpuinfo);
        assertThat(id.vendor(), is("0x41"));
        assertThat(id.model(), is("0xd08"));
        assertThat(id.stepping(), is("r0p3"));
        ProcessorIdentifier identifier = new ProcessorIdentifier(id.vendor(), "", id.family(), id.model(),
                id.stepping(), "", true);
        assertThat(identifier.getMicroarchitecture(), is("Cortex-A72"));
        // Without dmidecode or cpuid the processor ID is the MIDR built from these fields; the board name made the
        // part 0
        assertThat(LinuxCentralProcessor.createMIDR(id.vendor(), id.stepping(), id.model(), id.family()),
                is("4108D083"));
    }

    @Test
    void testArmCoreName() {
        assertThat(LinuxCentralProcessor.armCoreName("0x41", "0xd08"), is("Cortex-A72"));
        assertThat("a part not in the table", LinuxCentralProcessor.armCoreName("0x41", "0xfff"), is(nullValue()));
        assertThat("not ARM's own design", LinuxCentralProcessor.armCoreName("0x51", "0xd08"), is(nullValue()));
        assertThat("x86", LinuxCentralProcessor.armCoreName("GenuineIntel", "158"), is(nullValue()));
    }

    @Test
    void testQueryCpuinfoMaxFreq(@TempDir Path tempDir) throws IOException {
        // big.LITTLE like an RK3588: the A55 cluster is policy0, the A76 clusters policy4 and policy6. The highest
        // hardware maximum wins, and a lowered scaling_max_freq is ignored.
        Path cpuFreq = tempDir.resolve("cpufreq");
        writeFile(cpuFreq.resolve("policy0/cpuinfo_max_freq"), "1800000\n");
        writeFile(cpuFreq.resolve("policy4/cpuinfo_max_freq"), "2400000\n");
        writeFile(cpuFreq.resolve("policy4/scaling_max_freq"), "1200000\n");
        writeFile(cpuFreq.resolve("policy6/cpuinfo_max_freq"), "2304000\n");
        assertThat(LinuxCentralProcessor.queryCpuinfoMaxFreq(cpuFreq.toString()), is(2_400_000_000L));
        Path zero = tempDir.resolve("zero");
        writeFile(zero.resolve("policy0/cpuinfo_max_freq"), "0\n");
        assertThat(LinuxCentralProcessor.queryCpuinfoMaxFreq(zero.toString()), is(-1L));
        assertThat(LinuxCentralProcessor.queryCpuinfoMaxFreq(tempDir.resolve("missing").toString()), is(-1L));
        assertThat(LinuxCentralProcessor.isArmImplementer("0x41"), is(true));
        assertThat(LinuxCentralProcessor.isArmImplementer("GenuineIntel"), is(false));
    }

    @Test
    void testArmVendorFreq(@TempDir Path tempDir) throws IOException {
        Path cpuFreq = tempDir.resolve("cpufreq");
        writeFile(cpuFreq.resolve("policy0/cpuinfo_max_freq"), "1800000\n");
        String file = cpuFreq.toString();
        assertThat(LinuxCentralProcessor.armVendorFreq(-1L, "Cortex-A72", "0x41", file), is(1_800_000_000L));
        assertThat("cpuinfo or lshw gave one",
                LinuxCentralProcessor.armVendorFreq(2_000_000_000L, "Cortex-A72", "0x41", file), is(2_000_000_000L));
        assertThat("the name carries one", LinuxCentralProcessor.armVendorFreq(-1L, "Some SoC @ 1.50GHz", "0x41", file),
                is(-1L));
        assertThat("x86 includes turbo", LinuxCentralProcessor.armVendorFreq(0L, "Some CPU", "GenuineIntel", file),
                is(0L));
    }

    @Test
    void testParseProcessorIdFromCpuinfoArm32() {
        // A Raspberry Pi 2 (Cortex-A7, ARMv7) and a Cortex-A32, the one 32-bit-only ARMv8 core
        List<String> armv7 = List.of("processor\t: 0", "model name\t: ARMv7 Processor rev 5 (v7l)",
                "CPU implementer\t: 0x41", "CPU architecture: 7", "CPU part\t: 0xc07");
        assertThat(LinuxCentralProcessor.parseProcessorIdFromCpuinfo(armv7).cpu64bit(), is(false));
        List<String> cortexA32 = List.of("CPU implementer\t: 0x41", "CPU architecture: 8", "CPU part\t: 0xd01");
        assertThat(LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cortexA32).cpu64bit(), is(false));
        // Kernels before 3.11 named the architecture instead of numbering it
        assertThat(LinuxCentralProcessor.parseProcessorIdFromCpuinfo(List.of("CPU architecture: AArch64")).cpu64bit(),
                is(true));
    }

    @Test
    void testParseProcessorIdFromCpuinfoRiscv() {
        // StarFive VisionFive 2 (JH7110); a 32-bit core names rv32 instead
        List<String> cpuinfo = List.of("processor\t: 0", "hart\t\t: 1", "isa\t\t: rv64imafdc_zicntr_zicsr_zifencei",
                "mmu\t\t: sv39", "uarch\t\t: sifive,u74-mc");
        assertThat(LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cpuinfo).cpu64bit(), is(true));
        assertThat(LinuxCentralProcessor.parseProcessorIdFromCpuinfo(List.of("isa\t\t: rv32imac")).cpu64bit(),
                is(false));
    }

    @Test
    void testApplyHybridCoreTypes() {
        // Core i7-12700: 8 two-thread P-cores (core_id 0-28 step 4, CPUs 0-15) and 4 E-cores (core_id 32-35)
        List<LogicalProcessor> logProcs = new ArrayList<>();
        Map<Integer, Integer> efficiency = new HashMap<>();
        for (int cpu = 0; cpu < 20; cpu++) {
            int core = cpu < 16 ? (cpu / 2) * 4 : 32 + cpu - 16;
            logProcs.add(new LogicalProcessor(cpu, core, 0));
            efficiency.put(core, 0);
        }
        LinuxCentralProcessor.applyHybridCoreTypes(efficiency, logProcs, "0-15");
        assertThat(efficiency.get(0), is(1));
        assertThat(efficiency.get(28), is(1));
        assertThat(efficiency.get(32), is(0));
        assertThat(efficiency.values().stream().filter(e -> e == 1).count(), is(8L));

        // No hybrid PMU, or capacities the kernel already published, leave the values alone
        Map<Integer, Integer> plain = new HashMap<>(Map.of(0, 0, 4, 0));
        LinuxCentralProcessor.applyHybridCoreTypes(plain, logProcs, "");
        assertThat(plain, is(Map.of(0, 0, 4, 0)));
        Map<Integer, Integer> arm = new HashMap<>(Map.of(0, 446, 4, 1024));
        LinuxCentralProcessor.applyHybridCoreTypes(arm, logProcs, "0-3");
        assertThat(arm, is(Map.of(0, 446, 4, 1024)));
    }

    @Test
    void testParseProcessorIdFromCpuinfoEmpty() {
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor
                .parseProcessorIdFromCpuinfo(Collections.emptyList());
        assertThat(id.vendor(), is(""));
        assertThat(id.name(), is(""));
        assertThat(id.family(), is(""));
        assertThat(id.model(), is(""));
        assertThat(id.stepping(), is(""));
        assertThat(id.cpu64bit(), is(false));
        assertThat(id.flags().length, is(0));
    }

    @Test
    void testParseProcessorIdFromCpuinfoIgnoresNumericProcessorName() {
        // The "processor : N" line on ARM must not become the CPU name
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor
                .parseProcessorIdFromCpuinfo(List.of("processor\t: 3"));
        assertThat(id.name(), is(""));
    }

    // Fixture: /proc/cpuinfo from a z16 KVM guest (cfarm191), trimmed to two of its eight CPUs
    private static final List<String> S390_CPUINFO = """
            vendor_id       : IBM/S390
            # processors    : 8
            bogomips per cpu: 28901.00
            max thread id   : 0
            features\t: esan3 zarch stfle msa ldisp eimm dfp edat etf3eh highgprs te vx vxd vxe gs vxe2 vxp sort dflt vxp2 nnpa sie\s
            facilities      : 0 1 2 3 4 6 7 8 9 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 30 31 32 33 34 35
            cache0          : level=1 type=Data scope=Private size=128K line_size=256 associativity=8
            cache1          : level=1 type=Instruction scope=Private size=128K line_size=256 associativity=8
            cache2          : level=2 type=Unified scope=Private size=36864K line_size=256 associativity=18
            cache3          : level=3 type=Unified scope=Shared size=368640K line_size=256 associativity=180
            processor 0: version = FF,  identification = 12DFD8,  machine = 3932
            processor 1: version = FF,  identification = 12DFD8,  machine = 3932

            cpu number      : 0
            physical id     : 0
            core id         : 0
            book id         : 0
            drawer id       : 0
            dedicated       : 0
            address         : 0
            siblings        : 1
            cpu cores       : 1
            version         : FF
            identification  : 12DFD8
            machine         : 3932
            cpu MHz dynamic : 5508
            cpu MHz static  : 5508

            cpu number      : 1
            physical id     : 1
            core id         : 1
            book id         : 1
            drawer id       : 1
            dedicated       : 0
            address         : 1
            siblings        : 1
            cpu cores       : 1
            version         : FF
            identification  : 12DFD8
            machine         : 3932
            cpu MHz dynamic : 5508
            cpu MHz static  : 5508
            """
            .lines().toList();

    @Test
    void testParseProcessorIdFromCpuinfoS390() {
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor.parseProcessorIdFromCpuinfo(S390_CPUINFO);
        assertThat(id.vendor(), is("IBM/S390"));
        assertThat(id.name(), is("IBM z16"));
        assertThat(id.family(), is(""));
        assertThat(id.model(), is("3932"));
        assertThat(id.stepping(), is(""));
        assertThat(id.processorId(), is("FF12DFD83932"));
        assertThat("zarch marks the 64-bit z/Architecture", id.cpu64bit(), is(true));
        assertThat("cpu MHz static is the rated frequency", id.freq(), is(5_508_000_000L));
    }

    @Test
    void testParseProcessorIdFromCpuinfoS390UnknownMachine() {
        List<String> cpuinfo = List.of("vendor_id       : IBM/S390", "version         : 00", "identification  : 0ABCDE",
                "machine         : 1234");
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cpuinfo);
        assertThat(id.name(), is("IBM/S390 1234"));
        assertThat(id.model(), is("1234"));
        assertThat(id.processorId(), is("000ABCDE1234"));
        assertThat("No features line, no zarch", id.cpu64bit(), is(false));
    }

    @Test
    void testParseProcessorIdFromCpuinfoPowerMachineIgnored() {
        // ppc64 also prints a "machine" line, naming the platform rather than a machine type
        List<String> cpuinfo = """
                processor\t: 0
                cpu\t\t: POWER9 (architected), altivec supported
                revision\t: 2.2 (pvr 004e 1202)
                machine\t\t: CHRP IBM,9009-42A
                """.lines().toList();
        LinuxCentralProcessor.CpuInfoIdentity id = LinuxCentralProcessor.parseProcessorIdFromCpuinfo(cpuinfo);
        assertThat(id.model(), is(""));
        assertThat(id.processorId(), is(""));
    }

    @Test
    void testParseCachesFromCpuinfoS390() {
        Set<ProcessorCache> caches = LinuxCentralProcessor.parseCachesFromCpuinfo(S390_CPUINFO);
        assertThat(caches, hasSize(4));
        assertThat(caches.contains(new ProcessorCache(1, 8, 256, 131_072L, ProcessorCache.Type.DATA)), is(true));
        assertThat(caches.contains(new ProcessorCache(1, 8, 256, 131_072L, ProcessorCache.Type.INSTRUCTION)), is(true));
        assertThat(caches.contains(new ProcessorCache(2, 18, 256, 37_748_736L, ProcessorCache.Type.UNIFIED)), is(true));
        assertThat(caches.contains(new ProcessorCache(3, 180, 256, 377_487_360L, ProcessorCache.Type.UNIFIED)),
                is(true));
    }

    @Test
    void testParseCachesFromCpuinfoX86HasNone() {
        assertThat(LinuxCentralProcessor.parseCachesFromCpuinfo(
                List.of("cache size\t: 12288 KB", "cache_alignment\t: 64", "flags\t\t: fpu lm")), is(empty()));
    }

    @Test
    void testAddMissingCachesFillsSharedL3() {
        // sysfs on the z16 guest exposes only index0-2
        ProcessorCache l1d = new ProcessorCache(1, 8, 256, 131_072L, ProcessorCache.Type.DATA);
        ProcessorCache l1i = new ProcessorCache(1, 8, 256, 131_072L, ProcessorCache.Type.INSTRUCTION);
        ProcessorCache l2 = new ProcessorCache(2, 18, 256, 37_748_736L, ProcessorCache.Type.UNIFIED);
        List<ProcessorCache> sysfs = List.of(l2, l1d, l1i);
        List<ProcessorCache> merged = LinuxCentralProcessor.addMissingCaches(sysfs,
                LinuxCentralProcessor.parseCachesFromCpuinfo(S390_CPUINFO));
        assertThat(merged, hasSize(4));
        assertThat(merged.get(0), is(new ProcessorCache(3, 180, 256, 377_487_360L, ProcessorCache.Type.UNIFIED)));
        // A level and type sysfs already describes is kept from sysfs, not duplicated
        ProcessorCache otherL2 = new ProcessorCache(2, 4, 64, 1_048_576L, ProcessorCache.Type.UNIFIED);
        assertThat(LinuxCentralProcessor.addMissingCaches(sysfs, Set.of(otherL2)), is(sysfs));
    }

    // -------------------------------------------------------------------------
    // parseLscpuIdentity
    // -------------------------------------------------------------------------

    @Test
    void testParseLscpuIdentityFillsFromLscpu() {
        List<String> lscpu = """
                Architecture:                    aarch64
                Vendor ID:                       ARM
                Model name:                      Cortex-A72
                """.lines().toList();
        Triplet<String, String, String> id = LinuxCentralProcessor.parseLscpuIdentity(lscpu, "0x41", "", "");
        assertThat(id.getA(), is("ARM"));
        assertThat(id.getB(), is("Cortex-A72"));
        assertThat(id.getC(), is("Cortex-A72"));
    }

    @Test
    void testParseLscpuIdentityIgnoresPlaceholderModelName() {
        // lscpu on an ARM or s390 host with no name for its model, as on Docker Desktop and cfarm191
        List<String> lscpu = """
                Architecture:                    s390x
                Vendor ID:                       IBM/S390
                Model name:                      -
                """.lines().toList();
        Triplet<String, String, String> id = LinuxCentralProcessor.parseLscpuIdentity(lscpu, "IBM/S390", "", "");
        assertThat(id.getB(), is(""));
        assertThat(id.getC(), is(""));
    }

    @Test
    void testParseLscpuIdentityArchitectureOnlyOverridesHexVendor() {
        List<String> lscpu = List.of("Architecture:                    x86_64");
        // Non-hex vendor is left alone by the Architecture line
        assertThat(LinuxCentralProcessor.parseLscpuIdentity(lscpu, "GenuineIntel", "158", "Xeon").getA(),
                is("GenuineIntel"));
        // Hex vendor is replaced by the architecture
        assertThat(LinuxCentralProcessor.parseLscpuIdentity(lscpu, "0x41", "", "").getA(), is("x86_64"));
    }

    @Test
    void testParseLscpuIdentityKeepsExistingModelAndName() {
        List<String> lscpu = List.of("Model name:                      Ignored");
        Triplet<String, String, String> id = LinuxCentralProcessor.parseLscpuIdentity(lscpu, "GenuineIntel", "158",
                "i7");
        assertThat(id.getB(), is("158"));
        assertThat(id.getC(), is("i7"));
    }

    /**
     * Minimal stub supplying native load-average samples without native calls and no udev enumeration.
     */
    static class StubLinuxCentralProcessor extends LinuxCentralProcessor {

        private final double[] loadavgValues;
        private final int loadavgRetval;

        StubLinuxCentralProcessor(double[] loadavgValues, int loadavgRetval) {
            super(100L);
            this.loadavgValues = loadavgValues;
            this.loadavgRetval = loadavgRetval;
        }

        @Override
        protected @Nullable List<String> enumerateCpuSyspathsViaUdev() {
            return null;
        }

        @Override
        protected int getloadavgNative(double[] loadavg, int nelem) {
            for (int i = 0; i < nelem && i < loadavgValues.length; i++) {
                loadavg[i] = loadavgValues[i];
            }
            return loadavgRetval;
        }
    }
}
