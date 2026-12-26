/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.comparison;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static oshi.comparison.ComparisonAssertions.assertWithinRatio;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.ffm.util.platform.mac.SmcUtilFFM;
import oshi.hardware.CentralProcessor;
import oshi.hardware.ComputerSystem;
import oshi.hardware.Display;
import oshi.hardware.GlobalMemory;
import oshi.hardware.GraphicsCard;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.LogicalVolumeGroup;
import oshi.hardware.NetworkIF;
import oshi.hardware.PhysicalMemory;
import oshi.hardware.PowerSource;
import oshi.hardware.Printer;
import oshi.hardware.Sensors;
import oshi.hardware.SoundCard;
import oshi.hardware.UsbDevice;
import oshi.hardware.VirtualMemory;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSFileStore;
import oshi.software.os.OSProcess;
import oshi.software.os.OSSession;
import oshi.software.os.OSThread;
import oshi.software.os.OperatingSystem;
import oshi.util.ExecutingCommand;
import oshi.util.GlobalConfig;
import oshi.util.Memoizer;
import oshi.util.ParseUtil;
import oshi.util.PlatformEnum;
import oshi.util.Util;
import oshi.util.platform.mac.SmcUtil;

/**
 * Compares JNA and FFM implementations of the OSHI API to detect regressions, missing implementations, or incorrect
 * values in the FFM port. JNA runs first (stable baseline), FFM runs second.
 *
 * <p>
 * Activate with: {@code mvn test -pl oshi-benchmark -Pnative-comparison}
 */
@EnabledIf("isComparedPlatform")
class NativeComparisonTest {

    // Snapshot all values once; JNA first (baseline), then FFM
    private static HardwareAbstractionLayer jnaHal;
    private static HardwareAbstractionLayer ffmHal;
    private static OperatingSystem jnaOs;
    private static OperatingSystem ffmOs;

    /**
     * Initializes JNA (baseline) and FFM hardware and OS instances with memoization disabled and Windows-specific
     * configuration options enabled for maximum coverage.
     */
    @BeforeAll
    static void setup() {
        // Disable memoization so each call gets fresh data for accurate comparison
        GlobalConfig.set(GlobalConfig.OSHI_UTIL_MEMOIZER_EXPIRATION, 0);
        // Enable CPU utility counters (Windows 8+) to exercise that branch;
        // normal CI tests use the default (false) so both paths get coverage
        GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_CPU_UTILITY, true);
        // Enable suspended process state detection to exercise thread-based state logic
        GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_PROCSTATE_SUSPENDED, true);
        // Enable batch command line queries to exercise Win32ProcessCached
        GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_COMMANDLINE_BATCH, true);

        oshi.SystemInfo jnaSi = new oshi.SystemInfo();
        jnaHal = jnaSi.getHardware();
        jnaOs = jnaSi.getOperatingSystem();

        oshi.ffm.SystemInfo ffmSi = new oshi.ffm.SystemInfo();
        ffmHal = ffmSi.getHardware();
        ffmOs = ffmSi.getOperatingSystem();
    }

    // ---- Hardware: ComputerSystem, Firmware, Baseboard ----

    /** Compares {@link ComputerSystem}, firmware, and baseboard fields. */
    @Test
    void computerSystem() {
        ComputerSystem jna = jnaHal.getComputerSystem();
        ComputerSystem ffm = ffmHal.getComputerSystem();
        assertThat(ffm).usingRecursiveComparison().ignoringFieldsMatchingRegexes(".*\\.expirationNanos").isEqualTo(jna);
    }

    // ---- Hardware: CentralProcessor ----

    /** Compares processor identifier fields (vendor, name, stepping, etc.). */
    @Test
    void processorIdentifier() {
        assertThat(ffmHal.getProcessor().getProcessorIdentifier()).usingRecursiveComparison()
                .isEqualTo(jnaHal.getProcessor().getProcessorIdentifier());
    }

    /** Compares processor topology: logical/physical counts, caches, and feature flags. */
    @Test
    void processorTopology() {
        CentralProcessor jna = jnaHal.getProcessor();
        CentralProcessor ffm = ffmHal.getProcessor();
        assertThat(ffm.getLogicalProcessorCount()).isEqualTo(jna.getLogicalProcessorCount());
        assertThat(ffm.getPhysicalProcessorCount()).isEqualTo(jna.getPhysicalProcessorCount());
        assertThat(ffm.getPhysicalPackageCount()).isEqualTo(jna.getPhysicalPackageCount());
        assertThat(ffm.getLogicalProcessors()).usingRecursiveComparison().isEqualTo(jna.getLogicalProcessors());
        assertThat(ffm.getPhysicalProcessors()).usingRecursiveComparison().isEqualTo(jna.getPhysicalProcessors());
        assertThat(ffm.getProcessorCaches()).usingRecursiveComparison().isEqualTo(jna.getProcessorCaches());
        assertThat(ffm.getFeatureFlags()).isEqualTo(jna.getFeatureFlags());
    }

    /** Compares max and per-core current CPU frequencies. */
    @RetryingComparison
    void processorFrequencies() {
        CentralProcessor jna = jnaHal.getProcessor();
        CentralProcessor ffm = ffmHal.getProcessor();
        assertWithinRatio(ffm.getMaxFreq(), jna.getMaxFreq(), 0.05, "maxFreq");
        long[] jnaFreqs = jna.getCurrentFreq();
        long[] ffmFreqs = ffm.getCurrentFreq();
        assertThat(ffmFreqs).hasSameSizeAs(jnaFreqs);
        for (int i = 0; i < jnaFreqs.length; i++) {
            assertWithinRatio(ffmFreqs[i], jnaFreqs[i], 0.25, "currentFreq[" + i + "]");
        }
    }

    /** Compares system and per-processor CPU load tick arrays. */
    @Test
    void processorCpuLoadTicks() {
        CentralProcessor jna = jnaHal.getProcessor();
        CentralProcessor ffm = ffmHal.getProcessor();
        long[] jnaTicks = jna.getSystemCpuLoadTicks();
        long[] ffmTicks = ffm.getSystemCpuLoadTicks();
        assertThat(ffmTicks).hasSameSizeAs(jnaTicks);
        // With USE_CPU_UTILITY enabled, ticks are derived from utility counters
        // and may not be strictly monotonic between JNA and FFM calls
        for (int i = 0; i < jnaTicks.length; i++) {
            assertWithinRatio(ffmTicks[i], jnaTicks[i], 0.05, "systemCpuLoadTick[" + i + "]");
        }
        long[][] jnaProc = jna.getProcessorCpuLoadTicks();
        long[][] ffmProc = ffm.getProcessorCpuLoadTicks();
        assertThat(ffmProc).as("processorCpuLoadTicks dimensions").hasSameDimensionsAs(jnaProc);
    }

    /** Compares 1-, 5-, and 15-minute system load averages. */
    @RetryingComparison
    void processorLoadAverage() {
        double[] jna = jnaHal.getProcessor().getSystemLoadAverage(3);
        double[] ffm = ffmHal.getProcessor().getSystemLoadAverage(3);
        assertThat(ffm).hasSameSizeAs(jna);
        for (int i = 0; i < jna.length; i++) {
            assertWithinRatio(ffm[i], jna[i], 0.10, "loadAverage[" + i + "]");
        }
    }

    /** Compares context switch and interrupt counters. */
    @Test
    void processorContextSwitchesAndInterrupts() {
        CentralProcessor jna = jnaHal.getProcessor();
        CentralProcessor ffm = ffmHal.getProcessor();
        // Counters are generally nondecreasing but on Windows perf counter snapshots
        // can vary slightly between reads
        assertWithinRatio(ffm.getContextSwitches(), jna.getContextSwitches(), 0.01, "contextSwitches");
        assertWithinRatio(ffm.getInterrupts(), jna.getInterrupts(), 0.01, "interrupts");
    }

    // ---- Hardware: Memory ----

    /** Compares total, page size, and available memory. */
    @RetryingComparison
    void globalMemory() {
        GlobalMemory jna = jnaHal.getMemory();
        GlobalMemory ffm = ffmHal.getMemory();
        assertThat(ffm.getTotal()).isEqualTo(jna.getTotal());
        assertThat(ffm.getPageSize()).isEqualTo(jna.getPageSize());
        assertWithinRatio(ffm.getAvailable(), jna.getAvailable(), 0.05, "availableMemory");
    }

    /** Compares swap and virtual memory statistics. */
    @RetryingComparison
    void virtualMemory() {
        VirtualMemory jna = jnaHal.getMemory().getVirtualMemory();
        VirtualMemory ffm = ffmHal.getMemory().getVirtualMemory();
        assertThat(ffm.getSwapTotal()).isEqualTo(jna.getSwapTotal());
        assertWithinRatio(ffm.getSwapUsed(), jna.getSwapUsed(), 0.05, "swapUsed");
        assertWithinRatio(ffm.getVirtualMax(), jna.getVirtualMax(), 0.05, "virtualMax");
        assertWithinRatio(ffm.getVirtualInUse(), jna.getVirtualInUse(), 0.05, "virtualInUse");
    }

    /** Compares physical memory DIMM details. */
    @Test
    void physicalMemory() {
        List<PhysicalMemory> jna = jnaHal.getMemory().getPhysicalMemory();
        List<PhysicalMemory> ffm = ffmHal.getMemory().getPhysicalMemory();
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
    }

    // ---- Hardware: Sensors ----

    @Test
    void sensors() {
        Sensors jna = jnaHal.getSensors();
        Sensors ffm = ffmHal.getSensors();
        assertWithinRatio(ffm.getCpuTemperature(), jna.getCpuTemperature(), 0.25, "cpuTemperature");
        int[] jnaFans = jna.getFanSpeeds();
        int[] ffmFans = ffm.getFanSpeeds();
        assertThat(ffmFans).hasSameSizeAs(jnaFans);
        for (int i = 0; i < jnaFans.length; i++) {
            assertThat(ffmFans[i]).as("fanSpeed[%d] non-negative", i).isGreaterThanOrEqualTo(0);
            // Only compare the ratio when both reads are nonzero: rpm legitimately differs between the sequential JNA
            // and FFM reads, and assertWithinRatio's one-value-zero branch would fail hard if a fan spun up between
            // them (asserting the nonzero rpm is <= the ratio).
            if (jnaFans[i] != 0 && ffmFans[i] != 0) {
                assertWithinRatio(ffmFans[i], jnaFans[i], 0.25, "fanSpeed[" + i + "]");
            }
        }
        assertWithinRatio(ffm.getCpuVoltage(), jna.getCpuVoltage(), 0.25, "cpuVoltage");
    }

    /**
     * Fan speed keys are discovered from the SMC at runtime by each backend independently, so comparing the discovered
     * lists is the sharpest available check that the two binary searches agree — sharper than the fluctuating rpm
     * readings themselves.
     */
    @Test
    @EnabledOnOs(OS.MAC)
    void fanSpeedKeys() {
        assertThat(SmcUtilFFM.getFanSpeedKeys()).isEqualTo(SmcUtil.getFanSpeedKeys());
    }

    // ---- Hardware: Power Sources ----

    @Test
    void powerSources() {
        List<PowerSource> jna = jnaHal.getPowerSources();
        List<PowerSource> ffm = ffmHal.getPowerSources();
        assertThat(ffm).hasSameSizeAs(jna);
        for (int i = 0; i < jna.size(); i++) {
            PowerSource j = jna.get(i);
            PowerSource f = ffm.get(i);
            assertThat(f.getName()).isEqualTo(j.getName());
            assertThat(f.getDeviceName()).isEqualTo(j.getDeviceName());
            assertThat(f.getChemistry()).isEqualTo(j.getChemistry());
            assertThat(f.getManufacturer()).isEqualTo(j.getManufacturer());
            assertThat(f.getSerialNumber()).isEqualTo(j.getSerialNumber());
            assertThat(f.isCharging()).isEqualTo(j.isCharging());
            assertThat(f.isDischarging()).isEqualTo(j.isDischarging());
            assertThat(f.isPowerOnLine()).isEqualTo(j.isPowerOnLine());
            assertThat(f.getMaxCapacity()).isEqualTo(j.getMaxCapacity());
            assertThat(f.getDesignCapacity()).isEqualTo(j.getDesignCapacity());
            assertWithinRatio(f.getRemainingCapacityPercent(), j.getRemainingCapacityPercent(), 0.1,
                    "remainingCapacityPercent");
        }
    }

    // ---- Hardware: Disks ----

    @Test
    void diskStores() {
        List<HWDiskStore> jna = jnaHal.getDiskStores();
        List<HWDiskStore> ffm = ffmHal.getDiskStores();
        assertThat(ffm).hasSameSizeAs(jna);
        Map<String, HWDiskStore> ffmByName = ffm.stream()
                .collect(Collectors.toMap(HWDiskStore::getName, Function.identity()));
        for (HWDiskStore j : jna) {
            HWDiskStore f = ffmByName.get(j.getName());
            assertThat(f).as("disk %s", j.getName()).isNotNull();
            assertThat(f.getModel()).isEqualTo(j.getModel());
            assertThat(f.getSerial()).isEqualTo(j.getSerial());
            assertThat(f.getSize()).isEqualTo(j.getSize());
            assertThat(f.getDiskType()).as("diskType(%s)", j.getName()).isEqualTo(j.getDiskType());
            // Byte counters are read straight from the platform and are nondecreasing; FFM is called second
            assertThat(f.getReadBytes()).as("readBytes(%s)", j.getName()).isGreaterThanOrEqualTo(j.getReadBytes());
            assertThat(f.getWriteBytes()).as("writeBytes(%s)", j.getName()).isGreaterThanOrEqualTo(j.getWriteBytes());
            // Reads and writes are summed rather than compared one by one. AIX reports a single combined transfer
            // count, which AixHWDiskStore apportions between the two by block ratio, so a shift in the read/write
            // mix moves each part on its own while only their total is guaranteed to rise.
            assertThat(f.getReads() + f.getWrites()).as("reads+writes(%s)", j.getName())
                    .isGreaterThanOrEqualTo(j.getReads() + j.getWrites());
            assertThat(f.getPartitions()).usingRecursiveComparison().isEqualTo(j.getPartitions());
            assertThat(f.getBackingStores()).as("backing stores(%s)", j.getName()).isEqualTo(j.getBackingStores());
        }
    }

    // ---- Hardware: Logical Volume Groups ----

    @Test
    void logicalVolumeGroups() {
        List<LogicalVolumeGroup> jna = jnaHal.getLogicalVolumeGroups();
        List<LogicalVolumeGroup> ffm = ffmHal.getLogicalVolumeGroups();
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
    }

    // ---- Hardware: Network Interfaces ----

    @Test
    void networkInterfaces() {
        List<NetworkIF> jna = jnaHal.getNetworkIFs();
        List<NetworkIF> ffm = ffmHal.getNetworkIFs();
        assertThat(ffm).hasSameSizeAs(jna);
        Map<String, NetworkIF> ffmByName = ffm.stream()
                .collect(Collectors.toMap(NetworkIF::getName, Function.identity()));
        for (NetworkIF j : jna) {
            NetworkIF f = ffmByName.get(j.getName());
            assertThat(f).as("networkIF %s", j.getName()).isNotNull();
            assertThat(f.getDisplayName()).isEqualTo(j.getDisplayName());
            assertThat(f.getMacaddr()).isEqualTo(j.getMacaddr());
            assertThat(f.getIPv4addr()).isEqualTo(j.getIPv4addr());
            assertThat(f.getIPv6addr()).isEqualTo(j.getIPv6addr());
            assertThat(f.getMTU()).isEqualTo(j.getMTU());
            assertThat(f.getSpeed()).isEqualTo(j.getSpeed());
            assertThat(f.getIfAlias()).isEqualTo(j.getIfAlias());
            assertThat(f.getIfOperStatus()).isEqualTo(j.getIfOperStatus());
            // Traffic counters are nondecreasing
            assertThat(f.getBytesSent()).as("bytesSent(%s)", j.getName()).isGreaterThanOrEqualTo(j.getBytesSent());
            assertThat(f.getBytesRecv()).as("bytesRecv(%s)", j.getName()).isGreaterThanOrEqualTo(j.getBytesRecv());
            assertThat(f.getPacketsSent()).as("packetsSent(%s)", j.getName())
                    .isGreaterThanOrEqualTo(j.getPacketsSent());
            assertThat(f.getPacketsRecv()).as("packetsRecv(%s)", j.getName())
                    .isGreaterThanOrEqualTo(j.getPacketsRecv());
        }
    }

    // ---- Hardware: Displays ----

    @Test
    void displays() {
        List<Display> jna = jnaHal.getDisplays();
        List<Display> ffm = ffmHal.getDisplays();
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
        // The windowing-system state is read lazily, so compare it through the getters rather than the fields
        assertThat(ffm.stream().map(Display::getCurrentMode).toList()).usingRecursiveComparison()
                .isEqualTo(jna.stream().map(Display::getCurrentMode).toList());
        assertThat(ffm.stream().map(Display::isBuiltIn).toList())
                .isEqualTo(jna.stream().map(Display::isBuiltIn).toList());
        assertThat(ffm.stream().map(Display::isPrimary).toList())
                .isEqualTo(jna.stream().map(Display::isPrimary).toList());
    }

    // ---- Hardware: USB Devices ----

    @Test
    void usbDevices() {
        List<UsbDevice> jna = jnaHal.getUsbDevices(true);
        List<UsbDevice> ffm = ffmHal.getUsbDevices(true);
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
    }

    // ---- Hardware: Sound Cards ----

    @Test
    void soundCards() {
        List<SoundCard> jna = jnaHal.getSoundCards();
        List<SoundCard> ffm = ffmHal.getSoundCards();
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
    }

    // ---- Hardware: Graphics Cards ----

    /**
     * GPU temperature keys are discovered from the SMC at runtime by each backend independently, so comparing the
     * discovered lists is the sharpest available check that the two binary searches agree.
     */
    @Test
    @EnabledOnOs(OS.MAC)
    void gpuTemperatureKeys() {
        assertThat(SmcUtilFFM.getGpuTemperatureKeys()).isEqualTo(SmcUtil.getGpuTemperatureKeys());
    }

    @Test
    void graphicsCards() {
        List<GraphicsCard> jna = jnaHal.getGraphicsCards();
        List<GraphicsCard> ffm = ffmHal.getGraphicsCards();
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
    }

    // ---- OS: OperatingSystem ----

    @Test
    void operatingSystemInfo() {
        assertThat(ffmOs.getFamily()).isEqualTo(jnaOs.getFamily());
        assertThat(ffmOs.getManufacturer()).isEqualTo(jnaOs.getManufacturer());
        assertThat(ffmOs.getBitness()).isEqualTo(jnaOs.getBitness());
        assertThat(ffmOs.getVersionInfo()).usingRecursiveComparison().isEqualTo(jnaOs.getVersionInfo());
        assertThat(ffmOs.getSystemBootTime()).isEqualTo(jnaOs.getSystemBootTime());
        // FFM called second, uptime should be >= JNA (allow 2s tolerance for clock resolution)
        assertThat(ffmOs.getSystemUptime()).isGreaterThanOrEqualTo(jnaOs.getSystemUptime() - 2L);
        assertThat(ffmOs.isElevated()).isEqualTo(jnaOs.isElevated());
        assertThat(ffmOs.getProcessCount()).isGreaterThan(0);
        assertThat(ffmOs.getThreadCount()).isGreaterThan(0);
    }

    // ---- OS: Current Process ----

    /**
     * One JNA and one FFM snapshot of the current process, taken back to back, and how long the pair took.
     */
    private record ProcessPair(OSProcess jna, OSProcess ffm, long pairMillis) {
    }

    /**
     * Takes the pair of snapshots every current-process comparison starts from. Each of those comparisons is its own
     * test so that it retries on its own: a value that moved between the reads no longer costs another check an
     * attempt.
     */
    private static ProcessPair currentProcessPair() {
        int pid = jnaOs.getProcessId();
        assertThat(ffmOs.getProcessId()).isEqualTo(pid);
        long pairStart = System.nanoTime();
        OSProcess jna = jnaOs.getProcess(pid);
        OSProcess ffm = ffmOs.getProcess(pid);
        long pairMillis = (System.nanoTime() - pairStart) / 1_000_000L;
        for (int attempt = 0; attempt < 10 && isDegradedOnNetBsd(jna, ffm); attempt++) {
            Util.sleep(50);
            pairStart = System.nanoTime();
            jna = jnaOs.getProcess(pid);
            ffm = ffmOs.getProcess(pid);
            pairMillis = (System.nanoTime() - pairStart) / 1_000_000L;
        }
        assertThat(jna).isNotNull();
        assertThat(ffm).isNotNull();
        return new ProcessPair(jna, ffm, pairMillis);
    }

    @RetryingComparison
    void currentProcess() {
        ProcessPair pair = currentProcessPair();
        OSProcess jna = pair.jna();
        OSProcess ffm = pair.ffm();
        assertThat(ffm.getProcessID()).isEqualTo(jna.getProcessID());
        assertThat(ffm.getName()).isEqualTo(jna.getName());
        assertThat(ffm.getPath()).isEqualTo(jna.getPath());
        assertThat(ffm.getUser()).isEqualTo(jna.getUser());
        assertThat(ffm.getUserID()).isEqualTo(jna.getUserID());
        assertThat(ffm.getGroup()).isEqualTo(jna.getGroup());
        assertThat(ffm.getGroupID()).isEqualTo(jna.getGroupID());
        assertThat(ffm.getParentProcessID()).isEqualTo(jna.getParentProcessID());
        assertStartTimeMatches(ffm.getStartTime(), jna.getStartTime(), "process.startTime");
        assertThat(ffm.getCommandLine()).isEqualTo(jna.getCommandLine());
        assertThat(ffm.getSoftOpenFileLimit()).as("process.softOpenFileLimit").isEqualTo(jna.getSoftOpenFileLimit());
        assertThat(ffm.getHardOpenFileLimit()).as("process.hardOpenFileLimit").isEqualTo(jna.getHardOpenFileLimit());
    }

    @Test
    void parentProcessOpenFileLimits() {
        // The parent is another process, so this reads the limits the way OSHI reads any process but its own
        OSProcess self = jnaOs.getProcess(jnaOs.getProcessId());
        assertNotNull(self);
        int ppid = self.getParentProcessID();
        OSProcess jna = jnaOs.getProcess(ppid);
        OSProcess ffm = ffmOs.getProcess(ppid);
        assumeTrue(jna != null && ffm != null, "parent process not visible");
        assertThat(ffm.getSoftOpenFileLimit()).as("parent.softOpenFileLimit").isEqualTo(jna.getSoftOpenFileLimit());
        assertThat(ffm.getHardOpenFileLimit()).as("parent.hardOpenFileLimit").isEqualTo(jna.getHardOpenFileLimit());
    }

    @Test
    @EnabledOnOs(OS.FREEBSD)
    void parentProcessOpenFileLimitsMatchProcstat() {
        // The parent is another process, so OSHI reads its limits through kern.proc.rlimit; procstat -l reads the same
        // sysctl. The parent's limits need not equal this process's: FreeBSD clamps both to kern.maxfilesperproc
        // whenever a process calls setrlimit, as the JVM does at startup to raise its soft limit
        OSProcess self = jnaOs.getProcess(jnaOs.getProcessId());
        assertNotNull(self);
        int ppid = self.getParentProcessID();
        OSProcess parent = jnaOs.getProcess(ppid);
        assumeTrue(parent != null, "parent process not visible");
        // The JSON form carries each limit as a raw number; the display columns are scaled to fit, and follow a command
        // name that is not escaped
        Matcher m = Pattern.compile(
                "\"openfiles\"\\s*:\\s*\\{\\s*\"soft_limit\"\\s*:\\s*(\\d+)\\s*,\\s*\"hard_limit\"\\s*:\\s*(\\d+)")
                .matcher(String.join("", ExecutingCommand.runNative("procstat --libxo json -l " + ppid)));
        assumeTrue(m.find(), "procstat shows no finite open file limit");
        assertThat(parent.getSoftOpenFileLimit()).as("parent.softOpenFileLimit")
                .isEqualTo(ParseUtil.parseLongOrDefault(m.group(1), -2L));
        assertThat(parent.getHardOpenFileLimit()).as("parent.hardOpenFileLimit")
                .isEqualTo(ParseUtil.parseLongOrDefault(m.group(2), -2L));
    }

    @RetryingComparison
    void currentProcessMemory() {
        ProcessPair pair = currentProcessPair();
        OSProcess jna = pair.jna();
        OSProcess ffm = pair.ffm();
        assertWithinRatio(ffm.getVirtualSize(), jna.getVirtualSize(), 0.10, "process.virtualSize");
        // On Windows the young JVM releases about 100 MB of private memory once, early on, and a read either side of
        // that drop differs by about 40%. The working set then stays at the new level, so the retry's next attempt
        // agrees: the best of three back-to-back pairs never differed by more than 4.4% across 180 runs.
        assertWithinRatio(ffm.getResidentMemory(), jna.getResidentMemory(), 0.10, "process.residentMemory");
    }

    @RetryingComparison
    void currentProcessCpuTime() {
        ProcessPair pair = currentProcessPair();
        OSProcess jna = pair.jna();
        OSProcess ffm = pair.ffm();
        long pairMillis = pair.pairMillis();
        // Time counters: snapshots taken close together, allow small difference
        assertThat(ffm.getKernelTime()).as("process.kernelTime").isGreaterThanOrEqualTo(jna.getKernelTime());
        assertThat(ffm.getUserTime()).as("process.userTime").isGreaterThanOrEqualTo(jna.getUserTime());
        // FFM reads second, so it can be ahead, but by no more than the CPU time every logical processor could have
        // used while the two snapshots were taken, plus a tick-resolution allowance (BSD ps reports centiseconds). A
        // fixed bound does not work: a JVM running parallel tests under a coverage agent accrues several seconds of
        // CPU per wall-clock second, and an OpenBSD run measured 5040ms. A wrong-unit read would still exceed this.
        long cpuBudget = (pairMillis + 100L) * jnaHal.getProcessor().getLogicalProcessorCount();
        assertThat(ffm.getKernelTime() + ffm.getUserTime() - jna.getKernelTime() - jna.getUserTime())
                .as("process.kernel+userTime gap (pair took %dms)", pairMillis).isLessThanOrEqualTo(cpuBudget);
    }

    @RetryingComparison
    void currentProcessUpTimeAndPriority() {
        ProcessPair pair = currentProcessPair();
        OSProcess jna = pair.jna();
        OSProcess ffm = pair.ffm();
        // The two snapshots are taken in sequence, so this difference is the wall-clock gap between them: the
        // cost of building two process maps through a cold native stack. Memoization is not a factor - setUp sets
        // the memoizer expiration to 0. The gap is unrelated to how long the process has been up, so the
        // percentage term is far too tight on a freshly started JVM, which is when this test runs, and the floor
        // is what actually governs. 300ms did not cover it on Windows; 226ms was the most measured there across 180
        // runs. BSD reads seconds-resolution ps output, so its gap is a whole second or more.
        long upTimeTolerance = isBsd() ? Math.max(jna.getUpTime() / 10, 2000L) : Math.max(jna.getUpTime() / 10, 500L);
        assertThat(Math.abs(ffm.getUpTime() - jna.getUpTime())).as("process.upTime")
                .isLessThanOrEqualTo(upTimeTolerance);
        // Priority can drift between JNA and FFM snapshots (e.g. Solaris TS scheduler re-prioritizes by CPU usage);
        // tolerate ±20 — wide enough for scheduler drift, tight enough to catch a wrong-field bug.
        // OpenIndiana's TS scheduler re-prioritizes aggressively enough between back-to-back snapshots that even
        // ±20 isn't sufficient — values swing across the full TS range. Skip the assertion there entirely; the
        // other parity checks above still catch wrong-field bugs.
        // NetBSD's pri column is the dynamic priority from lwp_eprio, which swings for a JVM under load in the same
        // way, so it is skipped there too.
        if (!isSolaris() && !isNetBsd()) {
            assertThat(Math.abs(ffm.getPriority() - jna.getPriority())).as("process.priority").isLessThanOrEqualTo(20);
        }
    }

    @RetryingComparison
    void currentProcessContextSwitches() {
        ProcessPair pair = currentProcessPair();
        OSProcess jna = pair.jna();
        OSProcess ffm = pair.ffm();
        // Context switches are cumulative and the FFM snapshot is taken second, so it cannot be the lower of the
        // two - the same shape as the kernel and user time assertions in
        // currentProcessCpuTime(). A ratio bound is unusable here: a JVM
        // accumulates thousands of switches per second, and this test runs on one only seconds old, so 20% amounts
        // to requiring the two snapshots be under half a second apart. An OpenIndiana run measured 2708 against
        // 3496. Ordering still catches the wrong-field or wrong-process binding this is here to detect.
        // Read JNA's counts before FFM's, in separate statements. On Windows the getters sum the process's threads,
        // whose counters are read when first asked for rather than with the process, so the order of the reads, not
        // of the snapshots, decides which is later. assertThat(ffm...).isGreaterThanOrEqualTo(jna...) reads FFM's
        // first, and so failed on every attempt. Each backend also caches its thread read briefly, so on Windows wait
        // for both caches to expire, or a read an earlier test left behind could be the older of the two.
        if (OS.WINDOWS.isCurrentOs()) {
            Util.sleep(TimeUnit.NANOSECONDS.toMillis(Memoizer.defaultExpiration()) + 50L);
        }
        long jnaSwitches = jna.getContextSwitches();
        long jnaVoluntary = jna.getVoluntaryContextSwitches();
        long jnaInvoluntary = jna.getInvoluntaryContextSwitches();
        assertThat(ffm.getContextSwitches()).as("process.contextSwitches").isGreaterThanOrEqualTo(jnaSwitches);
        assertThat(ffm.getVoluntaryContextSwitches()).as("process.voluntaryContextSwitches")
                .isGreaterThanOrEqualTo(jnaVoluntary);
        assertThat(ffm.getInvoluntaryContextSwitches()).as("process.involuntaryContextSwitches")
                .isGreaterThanOrEqualTo(jnaInvoluntary);
    }

    @Test
    void currentProcessUpdateAttributes() {
        int pid = jnaOs.getProcessId();
        OSProcess jna = jnaOs.getProcess(pid);
        OSProcess ffm = ffmOs.getProcess(pid);
        for (int attempt = 0; attempt < 10 && isDegradedOnNetBsd(jna, ffm); attempt++) {
            Util.sleep(50);
            jna = jnaOs.getProcess(pid);
            ffm = ffmOs.getProcess(pid);
        }
        assertThat(jna).isNotNull();
        assertThat(ffm).isNotNull();
        // Snapshot initial times
        long jnaKernelBefore = jna.getKernelTime();
        long jnaUserBefore = jna.getUserTime();
        long ffmKernelBefore = ffm.getKernelTime();
        long ffmUserBefore = ffm.getUserTime();
        // Delay to accumulate CPU time
        Util.sleep(100);
        // Call updateAttributes to refresh and verify it succeeds
        assertThat(jna.updateAttributes()).as("JNA process updateAttributes").isTrue();
        assertThat(ffm.updateAttributes()).as("FFM process updateAttributes").isTrue();
        // The refresh re-reads ps, so it can land mid-spawn even though the snapshots above did not
        for (int attempt = 0; attempt < 10 && isDegradedOnNetBsd(jna, ffm); attempt++) {
            Util.sleep(50);
            assertThat(jna.updateAttributes()).as("JNA process updateAttributes").isTrue();
            assertThat(ffm.updateAttributes()).as("FFM process updateAttributes").isTrue();
        }
        // After refresh, basic fields should still match
        assertThat(ffm.getName()).isEqualTo(jna.getName());
        assertThat(ffm.getProcessID()).isEqualTo(jna.getProcessID());
        // Command line exercises Win32ProcessCached when batch mode is enabled
        assertThat(ffm.getCommandLine()).isEqualTo(jna.getCommandLine());
        // Kernel time comes straight from one ps column, so it is monotonically nondecreasing on its own.
        assertThat(jna.getKernelTime()).as("JNA kernelTime").isGreaterThanOrEqualTo(jnaKernelBefore);
        assertThat(ffm.getKernelTime()).as("FFM kernelTime").isGreaterThanOrEqualTo(ffmKernelBefore);
        // Summed for the same reason as the thread times below: BsdOSProcess also derives user time as
        // (TIME - SYSTIME), a difference of two centisecond-rounded ps columns, which can fall by one quantum.
        assertThat(jna.getKernelTime() + jna.getUserTime()).as("JNA kernel+user time")
                .isGreaterThanOrEqualTo(jnaKernelBefore + jnaUserBefore);
        assertThat(ffm.getKernelTime() + ffm.getUserTime()).as("FFM kernel+user time")
                .isGreaterThanOrEqualTo(ffmKernelBefore + ffmUserBefore);
    }

    @Test
    void currentThreadUpdateAttributes() {
        OSThread jnaThread = jnaOs.getCurrentThread();
        OSThread ffmThread = ffmOs.getCurrentThread();
        assertThat(jnaThread).isNotNull();
        assertThat(ffmThread).isNotNull();
        // Snapshot initial times
        long jnaKernelBefore = jnaThread.getKernelTime();
        long jnaUserBefore = jnaThread.getUserTime();
        long ffmKernelBefore = ffmThread.getKernelTime();
        long ffmUserBefore = ffmThread.getUserTime();
        // Delay to accumulate CPU time
        Util.sleep(100);
        // Call updateAttributes; may return false (not implemented on macOS, or a transient read miss on the
        // current thread whose time-sensitive state can change between the two sequential native reads).
        // Either side is entitled to fail individually, so skip the monotonic checks rather than asserting the
        // two agree (matches the disk/network updateAttributes handling below).
        boolean jnaUpdated = jnaThread.updateAttributes();
        boolean ffmUpdated = ffmThread.updateAttributes();
        if (!jnaUpdated || !ffmUpdated) {
            return;
        }
        // Kernel time comes straight from one ps column, so it is monotonically nondecreasing on its own.
        assertThat(jnaThread.getKernelTime()).as("JNA thread kernelTime").isGreaterThanOrEqualTo(jnaKernelBefore);
        assertThat(ffmThread.getKernelTime()).as("FFM thread kernelTime").isGreaterThanOrEqualTo(ffmKernelBefore);
        // User time is not asserted on its own. FreeBSD derives it as (TIME - SYSTIME), and ps rounds each of those
        // columns to a centisecond, so the difference can fall by one 10 ms quantum when they cross their rounding
        // boundaries at different instants, even though both underlying values only rise. Their sum is exactly the
        // TIME column, which is monotonic, so assert that instead of widening the bound by a fudge factor that would
        // also hide a real decrease.
        assertThat(jnaThread.getKernelTime() + jnaThread.getUserTime()).as("JNA thread kernel+user time")
                .isGreaterThanOrEqualTo(jnaKernelBefore + jnaUserBefore);
        assertThat(ffmThread.getKernelTime() + ffmThread.getUserTime()).as("FFM thread kernel+user time")
                .isGreaterThanOrEqualTo(ffmKernelBefore + ffmUserBefore);
    }

    @Test
    void diskStoreUpdateAttributes() {
        List<HWDiskStore> jna = jnaHal.getDiskStores();
        List<HWDiskStore> ffm = ffmHal.getDiskStores();
        assertThat(ffm).isNotEmpty();
        Map<String, HWDiskStore> ffmByName = ffm.stream()
                .collect(Collectors.toMap(HWDiskStore::getName, Function.identity()));
        int matched = 0;
        for (HWDiskStore j : jna) {
            HWDiskStore f = ffmByName.get(j.getName());
            if (f == null) {
                continue;
            }
            matched++;
            // Snapshot before values
            long jnaReadsBefore = j.getReads();
            long jnaWritesBefore = j.getWrites();
            long ffmReadsBefore = f.getReads();
            long ffmWritesBefore = f.getWrites();
            // Delay to allow I/O activity
            Util.sleep(100);
            // Refresh. Some kstat-backed disks (e.g. removable / installer / iSCSI volumes whose stats
            // come from a flaky module) intermittently return false on Solaris; both implementations are
            // entitled to fail individually, but a false from either side means we can't validate this
            // disk this pass — skip it rather than treating it as a parity bug.
            boolean jnaUpdated = j.updateAttributes();
            boolean ffmUpdated = f.updateAttributes();
            if (!jnaUpdated || !ffmUpdated) {
                continue;
            }
            // Reads and writes are monotonically nondecreasing
            assertThat(j.getReads()).as("JNA reads(%s)", j.getName()).isGreaterThanOrEqualTo(jnaReadsBefore);
            assertThat(j.getWrites()).as("JNA writes(%s)", j.getName()).isGreaterThanOrEqualTo(jnaWritesBefore);
            assertThat(f.getReads()).as("FFM reads(%s)", f.getName()).isGreaterThanOrEqualTo(ffmReadsBefore);
            assertThat(f.getWrites()).as("FFM writes(%s)", f.getName()).isGreaterThanOrEqualTo(ffmWritesBefore);
        }
        assertThat(matched).as("matched disk stores").isGreaterThan(0);
    }

    @Test
    void networkIfUpdateAttributes() {
        List<NetworkIF> jna = jnaHal.getNetworkIFs();
        List<NetworkIF> ffm = ffmHal.getNetworkIFs();
        assertThat(ffm).isNotEmpty();
        Map<String, NetworkIF> ffmByName = ffm.stream()
                .collect(Collectors.toMap(NetworkIF::getName, Function.identity()));
        int matched = 0;
        for (NetworkIF j : jna) {
            NetworkIF f = ffmByName.get(j.getName());
            if (f == null) {
                continue;
            }
            matched++;
            // Snapshot before values
            long jnaBytesSentBefore = j.getBytesSent();
            long jnaBytesRecvBefore = j.getBytesRecv();
            long ffmBytesSentBefore = f.getBytesSent();
            long ffmBytesRecvBefore = f.getBytesRecv();
            // Delay to allow network activity
            Util.sleep(100);
            // Refresh — on BSD, netstat output may not have enough columns for some interfaces
            boolean jnaUpdated = j.updateAttributes();
            boolean ffmUpdated = f.updateAttributes();
            if (!jnaUpdated || !ffmUpdated) {
                continue;
            }
            // Traffic counters are monotonically nondecreasing
            assertThat(j.getBytesSent()).as("JNA bytesSent(%s)", j.getName())
                    .isGreaterThanOrEqualTo(jnaBytesSentBefore);
            assertThat(j.getBytesRecv()).as("JNA bytesRecv(%s)", j.getName())
                    .isGreaterThanOrEqualTo(jnaBytesRecvBefore);
            assertThat(f.getBytesSent()).as("FFM bytesSent(%s)", f.getName())
                    .isGreaterThanOrEqualTo(ffmBytesSentBefore);
            assertThat(f.getBytesRecv()).as("FFM bytesRecv(%s)", f.getName())
                    .isGreaterThanOrEqualTo(ffmBytesRecvBefore);
        }
        assertThat(matched).as("matched network interfaces").isGreaterThan(0);
    }

    @Test
    void fileStoreUpdateAttributes() {
        List<OSFileStore> jnaStores = jnaOs.getFileSystem().getFileStores();
        List<OSFileStore> ffmStores = ffmOs.getFileSystem().getFileStores();
        assertThat(ffmStores).isNotEmpty();
        Map<String, OSFileStore> ffmByMount = ffmStores.stream()
                .collect(Collectors.toMap(OSFileStore::getMount, Function.identity(), (a, b) -> a));
        int matched = 0;
        for (OSFileStore j : jnaStores) {
            OSFileStore f = ffmByMount.get(j.getMount());
            if (f == null) {
                continue;
            }
            matched++;
            // Delay before refresh
            Util.sleep(100);
            // Refresh
            assertThat(j.updateAttributes()).as("JNA fileStore %s updateAttributes", j.getMount()).isTrue();
            assertThat(f.updateAttributes()).as("FFM fileStore %s updateAttributes", f.getMount()).isTrue();
            // Space values should remain valid (non-negative, total unchanged)
            assertThat(j.getTotalSpace()).as("JNA totalSpace(%s)", j.getMount()).isGreaterThanOrEqualTo(0L);
            // Total space can drift between back-to-back snapshots on live filesystems (block-allocation churn,
            // and tmpfs grows/shrinks with memory pressure on Solaris). Allow a 1% tolerance.
            assertWithinRatio(f.getTotalSpace(), j.getTotalSpace(), 0.01, "totalSpace(" + j.getMount() + ")");
            assertThat(j.getUsableSpace()).as("JNA usableSpace(%s)", j.getMount()).isGreaterThanOrEqualTo(0L);
            assertThat(f.getUsableSpace()).as("FFM usableSpace(%s)", f.getMount()).isGreaterThanOrEqualTo(0L);
        }
        assertThat(matched).as("matched file stores").isGreaterThan(0);
    }

    @Test
    void powerSourceUpdateAttributes() {
        List<PowerSource> jna = jnaHal.getPowerSources();
        List<PowerSource> ffm = ffmHal.getPowerSources();
        if (jna.isEmpty()) {
            assertThat(ffm).as("both JNA and FFM should be empty").isEmpty();
            return;
        }
        assertThat(ffm).hasSameSizeAs(jna);
        Map<String, PowerSource> ffmByName = ffm.stream()
                .collect(Collectors.toMap(PowerSource::getName, Function.identity()));
        // Delay before refresh
        Util.sleep(100);
        for (PowerSource j : jna) {
            PowerSource f = ffmByName.get(j.getName());
            assertThat(f).as("powerSource %s", j.getName()).isNotNull();
            assertThat(j.updateAttributes()).as("JNA powerSource %s updateAttributes", j.getName()).isTrue();
            assertThat(f.updateAttributes()).as("FFM powerSource %s updateAttributes", f.getName()).isTrue();
            assertThat(f.getMaxCapacity()).as("FFM maxCapacity(%s)", f.getName()).isEqualTo(j.getMaxCapacity());
        }
    }

    // ---- OS: FileSystem ----

    @RetryingComparison
    void fileSystem() {
        FileSystem jnaFs = jnaOs.getFileSystem();
        FileSystem ffmFs = ffmOs.getFileSystem();
        assertThat(ffmFs.getMaxFileDescriptors()).isEqualTo(jnaFs.getMaxFileDescriptors());
        assertWithinRatio(ffmFs.getOpenFileDescriptors(), jnaFs.getOpenFileDescriptors(), 0.10, "openFileDescriptors");

        List<OSFileStore> jnaStores = jnaFs.getFileStores();
        List<OSFileStore> ffmStores = ffmFs.getFileStores();
        assertThat(ffmStores).hasSameSizeAs(jnaStores);
        Map<String, OSFileStore> ffmByMount = ffmStores.stream()
                .collect(Collectors.toMap(OSFileStore::getMount, Function.identity(), (a, b) -> a));
        for (OSFileStore j : jnaStores) {
            OSFileStore f = ffmByMount.get(j.getMount());
            assertThat(f).as("fileStore at %s", j.getMount()).isNotNull();
            assertThat(f.getName()).isEqualTo(j.getName());
            assertThat(f.getType()).isEqualTo(j.getType());
            assertThat(f.getVolume()).isEqualTo(j.getVolume());
            // Total space can drift on tmpfs and live filesystems between back-to-back snapshots
            // (e.g. Solaris /var/run grows/shrinks with memory pressure); allow a small ratio.
            assertWithinRatio(f.getTotalSpace(), j.getTotalSpace(), 0.01, "totalSpace(" + j.getMount() + ")");
            assertWithinRatio(f.getUsableSpace(), j.getUsableSpace(), 0.05, "usableSpace(" + j.getMount() + ")");
        }
    }

    // ---- OS: Network Params ----

    @Test
    void networkParams() {
        NetworkParams jna = jnaOs.getNetworkParams();
        NetworkParams ffm = ffmOs.getNetworkParams();
        assertThat(ffm.getHostName()).isEqualTo(jna.getHostName());
        assertThat(ffm.getDomainName()).isEqualTo(jna.getDomainName());
        assertThat(ffm.getDnsServers()).isEqualTo(jna.getDnsServers());
        assertThat(ffm.getIpv4DefaultGateway()).isEqualTo(jna.getIpv4DefaultGateway());
        assertThat(ffm.getIpv6DefaultGateway()).isEqualTo(jna.getIpv6DefaultGateway());
        // Routing tables change far less often than connection tables, so an exact comparison is reasonable here.
        // On Windows this is the only check that the JNA and FFM readings of MIB_IPFORWARD_ROW2 agree.
        assertThat(routeKeys(ffm.getRoutes())).isEqualTo(routeKeys(jna.getRoutes()));
    }

    private static List<String> routeKeys(List<NetworkParams.IPRoute> routes) {
        return routes.stream()
                .map(r -> Arrays.toString(r.getDestination()) + "/" + r.getPrefixLength() + " via "
                        + Arrays.toString(r.getGateway()) + " dev " + r.getInterfaceName())
                .sorted().collect(Collectors.toList());
    }

    // ---- OS: Internet Protocol Stats ----

    @Test
    void internetProtocolStats() {
        InternetProtocolStats jna = jnaOs.getInternetProtocolStats();
        InternetProtocolStats ffm = ffmOs.getInternetProtocolStats();

        // TCP stats — counters may not be strictly monotonic between calls on all platforms
        InternetProtocolStats.TcpStats jnaTcp4 = jna.getTCPv4Stats();
        InternetProtocolStats.TcpStats ffmTcp4 = ffm.getTCPv4Stats();
        assertThat(ffmTcp4).as("FFM TCPv4 stats").isNotNull();
        assertThat(ffmTcp4.getConnectionsEstablished()).as("TCPv4 established").isGreaterThanOrEqualTo(0);
        assertWithinRatio(ffmTcp4.getSegmentsSent(), jnaTcp4.getSegmentsSent(), 0.05, "TCPv4 segmentsSent");
        assertWithinRatio(ffmTcp4.getSegmentsReceived(), jnaTcp4.getSegmentsReceived(), 0.05, "TCPv4 segmentsReceived");

        InternetProtocolStats.TcpStats jnaTcp6 = jna.getTCPv6Stats();
        InternetProtocolStats.TcpStats ffmTcp6 = ffm.getTCPv6Stats();
        assertThat(ffmTcp6).as("FFM TCPv6 stats").isNotNull();
        assertWithinRatio(ffmTcp6.getSegmentsSent(), jnaTcp6.getSegmentsSent(), 0.05, "TCPv6 segmentsSent");
        assertWithinRatio(ffmTcp6.getSegmentsReceived(), jnaTcp6.getSegmentsReceived(), 0.05, "TCPv6 segmentsReceived");

        // UDP stats — counters may not be strictly monotonic between calls on all platforms
        InternetProtocolStats.UdpStats jnaUdp4 = jna.getUDPv4Stats();
        InternetProtocolStats.UdpStats ffmUdp4 = ffm.getUDPv4Stats();
        assertThat(ffmUdp4).as("FFM UDPv4 stats").isNotNull();
        assertWithinRatio(ffmUdp4.getDatagramsSent(), jnaUdp4.getDatagramsSent(), 0.05, "UDPv4 datagramsSent");
        assertWithinRatio(ffmUdp4.getDatagramsReceived(), jnaUdp4.getDatagramsReceived(), 0.05,
                "UDPv4 datagramsReceived");

        InternetProtocolStats.UdpStats jnaUdp6 = jna.getUDPv6Stats();
        InternetProtocolStats.UdpStats ffmUdp6 = ffm.getUDPv6Stats();
        assertThat(ffmUdp6).as("FFM UDPv6 stats").isNotNull();
        assertWithinRatio(ffmUdp6.getDatagramsSent(), jnaUdp6.getDatagramsSent(), 0.05, "UDPv6 datagramsSent");
        assertWithinRatio(ffmUdp6.getDatagramsReceived(), jnaUdp6.getDatagramsReceived(), 0.05,
                "UDPv6 datagramsReceived");
    }

    @RetryingComparison
    void internetProtocolConnections() {
        compareConnections(true);
    }

    @RetryingComparison
    void internetProtocolConnectionsWithoutOwner() {
        compareConnections(false);
    }

    private void compareConnections(boolean includeOwningProcess) {
        InternetProtocolStats jna = jnaOs.getInternetProtocolStats();
        InternetProtocolStats ffm = ffmOs.getInternetProtocolStats();

        List<InternetProtocolStats.IPConnection> jnaConns = jna.getConnections(includeOwningProcess);
        List<InternetProtocolStats.IPConnection> ffmConns = ffm.getConnections(includeOwningProcess);
        assertThat(ffmConns).as("FFM connections").isNotNull();
        assertThat(jnaConns).as("JNA connections").isNotNull();

        // Both sides should return connections or both should be empty
        assertThat(ffmConns.isEmpty()).as("FFM and JNA should agree on emptiness").isEqualTo(jnaConns.isEmpty());
        if (jnaConns.isEmpty()) {
            return;
        }

        // Connection counts move between the two reads more than most values here
        assertWithinRatio(ffmConns.size(), jnaConns.size(), 0.25, "connections.size");

        // Build unique tuple sets for overlap check
        Set<String> jnaKeys = new HashSet<>();
        for (InternetProtocolStats.IPConnection c : jnaConns) {
            jnaKeys.add(c.getType() + ":" + c.getLocalPort() + ":" + c.getForeignPort());
        }
        Set<String> ffmKeys = new HashSet<>();
        for (InternetProtocolStats.IPConnection c : ffmConns) {
            ffmKeys.add(c.getType() + ":" + c.getLocalPort() + ":" + c.getForeignPort());
        }
        // Count unique tuples present in both
        Set<String> intersection = new HashSet<>(ffmKeys);
        intersection.retainAll(jnaKeys);
        assertThat(intersection).as("unique connection tuple overlap").hasSizeGreaterThanOrEqualTo(ffmKeys.size() / 4);

        // Verify structural correctness of FFM connections
        for (InternetProtocolStats.IPConnection c : ffmConns) {
            assertThat(c.getType()).as("connection type").isNotEmpty();
            assertThat(c.getLocalPort()).as("localPort").isBetween(0, 0xffff);
            assertThat(c.getForeignPort()).as("foreignPort").isBetween(0, 0xffff);
            assertThat(c.getState()).as("state").isNotNull();
        }

        // State is deliberately absent from the tuple key above, since a connection may legitimately change state
        // between the two reads. Compare it separately on the connections both sides saw, requiring only majority
        // agreement: ordinary churn moves a few, while a misread struct field moves every one at once.
        Map<String, InternetProtocolStats.TcpState> jnaStates = new HashMap<>();
        for (InternetProtocolStats.IPConnection c : jnaConns) {
            if (c.getType().startsWith("tcp")) {
                jnaStates.put(stateKey(c), c.getState());
            }
        }
        int matched = 0;
        int agreed = 0;
        for (InternetProtocolStats.IPConnection c : ffmConns) {
            if (c.getType().startsWith("tcp")) {
                InternetProtocolStats.TcpState jnaState = jnaStates.get(stateKey(c));
                if (jnaState != null) {
                    matched++;
                    if (jnaState == c.getState()) {
                        agreed++;
                    }
                }
            }
        }
        // Skip on a near-idle host, where too few TCP connections exist for the fraction to mean anything
        if (matched >= 4) {
            assertThat(agreed).as("TCP state agreement on %d shared connections", matched)
                    .isGreaterThanOrEqualTo((matched + 1) / 2);
        }
    }

    /**
     * Full identity of a connection, for matching one implementation's rows against the other's. Ports alone are not
     * unique: two sockets listening on the same port for different local addresses share type, local port and foreign
     * port, so a key omitting the addresses would collide and compare a connection against a different one's state.
     */
    private static String stateKey(InternetProtocolStats.IPConnection c) {
        return c.getType() + ":" + Arrays.toString(c.getLocalAddress()) + ":" + c.getLocalPort() + ":"
                + Arrays.toString(c.getForeignAddress()) + ":" + c.getForeignPort();
    }

    // ---- OS: Sessions ----

    @Test
    void sessions() {
        List<OSSession> jnaSessions = jnaOs.getSessions();
        List<OSSession> ffmSessions = ffmOs.getSessions();
        // Sessions should be the same set of users
        assertThat(ffmSessions).hasSameSizeAs(jnaSessions);
        // On Linux, compare session details (user, device, host)
        if (isLinux() && !jnaSessions.isEmpty()) {
            Map<String, OSSession> ffmByKey = ffmSessions.stream()
                    .collect(Collectors.toMap(s -> s.getUserName() + "|" + s.getTerminalDevice(), s -> s, (a, b) -> a));
            for (OSSession j : jnaSessions) {
                String key = j.getUserName() + "|" + j.getTerminalDevice();
                OSSession f = ffmByKey.get(key);
                assertThat(f).as("session %s; jna=%s ffm=%s", key, jnaSessions, ffmSessions).isNotNull();
                assertThat(f.getHost()).as("session[%s].host", key).isEqualTo(j.getHost());
                // Login times should be within 1 second of each other
                assertThat(Math.abs(f.getLoginTime() - j.getLoginTime())).as("session[%s].loginTime", key)
                        .isLessThanOrEqualTo(1000L);
            }
        }
    }

    // ---- OS: Services ----

    @Test
    void services() {
        // Services can start/stop between calls; just verify they're in the same ballpark
        int jnaSize = jnaOs.getServices().size();
        int ffmSize = ffmOs.getServices().size();
        assertWithinRatio(ffmSize, jnaSize, 0.05, "services.size");
    }

    // ---- Hardware: Printers ----

    @Test
    void printers() {
        List<Printer> jna = jnaHal.getPrinters();
        List<Printer> ffm = ffmHal.getPrinters();
        assertThat(ffm).usingRecursiveComparison().isEqualTo(jna);
    }

    // ---- OS: Current Thread ----

    // NetBSD reads the thread name from the same ps args column as the process, which comes back blank while any
    // thread of the JVM is inside posix_spawn (see isDegradedOnNetBsd), so a single snapshot can lose the race.
    @RetryingComparison
    void currentThread() {
        int jnaTid = jnaOs.getThreadId();
        int ffmTid = ffmOs.getThreadId();
        assertThat(ffmTid).isEqualTo(jnaTid);
        OSThread jnaThread = jnaOs.getCurrentThread();
        OSThread ffmThread = ffmOs.getCurrentThread();
        assertThat(ffmThread).isNotNull();
        assertThat(ffmThread.getThreadId()).isEqualTo(jnaThread.getThreadId());
        assertThat(ffmThread.getOwningProcessId()).isEqualTo(jnaThread.getOwningProcessId());
        // A Windows thread's name ends with its index among its process's threads at the moment of the read, which
        // shifts when a thread starts or exits between the two reads
        assertThat(ffmThread.getName().replaceFirst("/\\d+$", ""))
                .isEqualTo(jnaThread.getName().replaceFirst("/\\d+$", ""));
    }

    // ---- OS: Desktop Windows ----

    @Test
    void desktopWindows() {
        // Desktop windows can change rapidly; just verify both return non-null lists
        assertThat(ffmOs.getDesktopWindows(true)).isNotNull();
        assertThat(jnaOs.getDesktopWindows(true)).isNotNull();
    }

    // ---- OS: Installed Applications ----

    @Test
    void installedApplications() {
        Set<String> jna = jnaOs.getInstalledApplications().stream().map(ApplicationInfo::getName)
                .collect(Collectors.toSet());
        Set<String> ffm = ffmOs.getInstalledApplications().stream().map(ApplicationInfo::getName)
                .collect(Collectors.toSet());
        // Apps can be installed/uninstalled between calls; compare name sets with tolerance
        assertWithinRatio(ffm.size(), jna.size(), 0.05, "installedApplications.size");
    }

    // ---- OS: Processes (structural) ----

    @RetryingComparison
    void processListStructure() {
        // Both should return a non-empty process list
        List<OSProcess> jna = jnaOs.getProcesses(null, null, 0);
        List<OSProcess> ffm = ffmOs.getProcesses(null, null, 0);
        assertThat(ffm).isNotEmpty();
        // A VM runs few enough processes that one starting or exiting between the reads moves the ratio by several %
        assertWithinRatio(ffm.size(), jna.size(), 0.15, "processCount");

        // The longest-lived processes should be present in both lists
        List<OSProcess> jnaSorted = jna.stream().sorted(Comparator.comparingLong(OSProcess::getStartTime)).limit(10)
                .toList();
        Map<Integer, OSProcess> ffmByPid = ffm.stream()
                .collect(Collectors.toMap(OSProcess::getProcessID, Function.identity(), (a, b) -> a));
        for (OSProcess j : jnaSorted) {
            OSProcess f = ffmByPid.get(j.getProcessID());
            if (f != null) {
                // Kernel worker threads (kworker) are renamed dynamically based on current work; skip name check
                if (!j.getName().startsWith("kworker/")) {
                    assertThat(f.getName()).as("process[%d].name", j.getProcessID()).isEqualTo(j.getName());
                }
                assertStartTimeMatches(f.getStartTime(), j.getStartTime(),
                        "process[" + j.getProcessID() + "].startTime");
            }
        }
    }

    // ---- OS: Threads of current process ----

    @RetryingComparison
    void currentProcessThreads() {
        int pid = jnaOs.getProcessId();
        OSProcess jna = jnaOs.getProcess(pid);
        OSProcess ffm = ffmOs.getProcess(pid);
        List<OSThread> jnaThreads = jna.getThreadDetails();
        List<OSThread> ffmThreads = ffm.getThreadDetails();
        // A ps taken while the JVM is inside posix_spawn sees every LWP as the kernel's zombie view (see
        // isDegradedOnNetBsd), and the invalid-thread filter then leaves none; a live JVM always has threads
        for (int attempt = 0; attempt < 10 && isNetBsd() && (jnaThreads.isEmpty() || ffmThreads.isEmpty()); attempt++) {
            Util.sleep(50);
            jnaThreads = jna.getThreadDetails();
            ffmThreads = ffm.getThreadDetails();
        }
        // Two empty lists would compare equal without comparing anything
        assertThat(jnaThreads).as("JNA threadDetails").isNotEmpty();
        assertThat(ffmThreads).as("FFM threadDetails").isNotEmpty();
        // Thread count can change between the reads, by a large fraction of a small count
        assertWithinRatio(ffmThreads.size(), jnaThreads.size(), 0.20, "threadDetails.size");
    }

    // ---- Conditions ----

    /**
     * The platforms with both a JNA and an FFM implementation to compare. A condition rather than {@code @EnabledOnOs},
     * whose OS enum has no NetBSD or DragonFly BSD constant.
     */
    static boolean isComparedPlatform() {
        return switch (PlatformEnum.getCurrentPlatform()) {
            case LINUX, MACOS, WINDOWS, FREEBSD, OPENBSD, NETBSD, DRAGONFLYBSD, SOLARIS, AIX -> true;
            default -> false;
        };
    }

    static boolean isLinux() {
        return PlatformEnum.getCurrentPlatform() == PlatformEnum.LINUX;
    }

    static boolean isBsd() {
        PlatformEnum p = PlatformEnum.getCurrentPlatform();
        return p == PlatformEnum.FREEBSD || p == PlatformEnum.OPENBSD || p == PlatformEnum.NETBSD
                || p == PlatformEnum.DRAGONFLYBSD;
    }

    /**
     * Whether either snapshot was taken while the JVM was inside {@code posix_spawn}, which the other tests here do
     * constantly. NetBSD's kernel then reports the process as if it were a zombie, leaving the memory, priority and LWP
     * fields zero ({@code fill_kproc2}), and refuses to hand out its arguments, so {@code ps} substitutes
     * {@code (comm)} for both the command and the command-line columns ({@code sysctl_kern_proc_args} returning EBUSY).
     * A live JVM has neither a zero address space nor a parenthesized name, so both mark a snapshot worth taking again.
     */
    private static boolean isDegradedOnNetBsd(@Nullable OSProcess jna, @Nullable OSProcess ffm) {
        if (!isNetBsd()) {
            return false;
        }
        if (jna == null || ffm == null) {
            return true;
        }
        // A live process has an address space, a path and arguments; any missing means the read was refused
        return jna.getVirtualSize() == 0 || ffm.getVirtualSize() == 0 || jna.getPath().isEmpty()
                || ffm.getPath().isEmpty() || jna.getCommandLine().isEmpty() || ffm.getCommandLine().isEmpty();
    }

    static boolean isNetBsd() {
        return PlatformEnum.getCurrentPlatform() == PlatformEnum.NETBSD;
    }

    static boolean isSolaris() {
        return PlatformEnum.getCurrentPlatform() == PlatformEnum.SOLARIS;
    }

    /**
     * On FreeBSD/OpenBSD/NetBSD/DragonFly, OSProcess#getStartTime() is derived as {@code now - elapsedTime} where
     * elapsedTime is the seconds-resolution {@code ps -o etimes/etime} value. JNA and FFM each capture {@code now} at
     * slightly different timestamps, so the derived startTimes can differ by tens of milliseconds. Linux/Mac/Windows
     * expose the kernel's exact start time, so they keep strict equality.
     */
    private static void assertStartTimeMatches(long actual, long expected, String description) {
        if (isBsd()) {
            assertThat(Math.abs(actual - expected)).as(description + " (BSD tolerance)").isLessThanOrEqualTo(2000L);
        } else {
            assertThat(actual).as(description).isEqualTo(expected);
        }
    }

    // ---- Helpers ----

}
