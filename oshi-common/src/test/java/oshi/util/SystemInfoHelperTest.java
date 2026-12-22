/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.hardware.CentralProcessor;
import oshi.hardware.CentralProcessor.LogicalProcessor;
import oshi.hardware.CentralProcessor.PhysicalProcessor;
import oshi.hardware.CentralProcessor.ProcessorCache;
import oshi.hardware.CentralProcessor.ProcessorIdentifier;
import oshi.hardware.CentralProcessor.TickType;
import oshi.hardware.ComputerSystem;
import oshi.hardware.Display;
import oshi.hardware.GlobalMemory;
import oshi.hardware.GraphicsCard;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;
import oshi.hardware.PowerSource;
import oshi.hardware.Sensors;
import oshi.hardware.SoundCard;
import oshi.hardware.UsbDevice;
import oshi.hardware.common.AbstractCentralProcessor;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.CgroupInfo;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.software.os.OSSession;
import oshi.software.os.OSThread;
import oshi.software.os.OperatingSystem;
import oshi.software.os.SoftwareUpdate;
import oshi.util.tuples.Quartet;

/**
 * Tests the report-formatting logic in {@link SystemInfoHelper} against hand-written fakes, rather than against
 * whatever hardware the test happens to run on.
 */
class SystemInfoHelperTest {

    private static final short LINE = 64;

    // Intel Alder Lake / Raptor Lake (e.g. i9-12900K). The efficiency core's L1 instruction and L2 caches are
    // *larger* than the performance core's, the opposite of Apple Silicon and ARM big.LITTLE.
    private static final ProcessorCache ADL_L1I_PCORE = new ProcessorCache(1, 8, LINE, 32 * 1024,
            ProcessorCache.Type.INSTRUCTION);
    private static final ProcessorCache ADL_L1I_ECORE = new ProcessorCache(1, 8, LINE, 64 * 1024,
            ProcessorCache.Type.INSTRUCTION);
    private static final ProcessorCache ADL_L1D_PCORE = new ProcessorCache(1, 12, LINE, 48 * 1024,
            ProcessorCache.Type.DATA);
    private static final ProcessorCache ADL_L1D_ECORE = new ProcessorCache(1, 8, LINE, 32 * 1024,
            ProcessorCache.Type.DATA);
    private static final ProcessorCache ADL_L2_PCORE = new ProcessorCache(2, 10, LINE, 1280 * 1024,
            ProcessorCache.Type.UNIFIED);
    private static final ProcessorCache ADL_L2_ECORE = new ProcessorCache(2, 16, LINE, 2048 * 1024,
            ProcessorCache.Type.UNIFIED);
    private static final ProcessorCache ADL_L3 = new ProcessorCache(3, 12, LINE, 30720 * 1024,
            ProcessorCache.Type.UNIFIED);

    @Test
    void testPrintProcessorCachesAreNotLabeledPerCoreType() {
        // Ordered the way the platform implementations order them, largest first within a level and type
        Set<ProcessorCache> caches = new LinkedHashSet<>(List.of(ADL_L1I_PCORE, ADL_L1I_ECORE, ADL_L1D_PCORE,
                ADL_L1D_ECORE, ADL_L2_PCORE, ADL_L2_ECORE, ADL_L3));
        List<String> cacheLines = cacheLines(AbstractCentralProcessor.orderedProcCaches(caches));

        assertThat(cacheLines, hasSize(7));
        // A per-core-type label cannot be derived from cache size: the larger entry is the performance core's on
        // Apple Silicon but the efficiency core's for L1 instruction and L2 here, so none is printed.
        assertThat(cacheLines, everyItem(not(containsString("P-core"))));
        assertThat(cacheLines, everyItem(not(containsString("E-core"))));
    }

    @Test
    void testPrintProcessorLabelsPerCoreCachesOnly() {
        List<String> cacheLines = cacheLines(List.of(ADL_L3, ADL_L2_ECORE, ADL_L2_PCORE, ADL_L1I_ECORE, ADL_L1I_PCORE,
                ADL_L1D_PCORE, ADL_L1D_ECORE));

        // L1 and L2 are per-core; L3 is shared by the package and carries no suffix
        assertThat(cacheLines.subList(1, 7), everyItem(containsString(" (per core)")));
        assertThat(cacheLines.get(0), is("  " + ADL_L3));
    }

    @Test
    void testPrintProcessorSingleCacheOfALevelStillLabeled() {
        // A non-hybrid CPU has one cache per level and type; the per-core label must not depend on a pair
        List<String> cacheLines = cacheLines(
                List.of(new ProcessorCache(3, 16, LINE, 8 * 1024 * 1024, ProcessorCache.Type.UNIFIED),
                        new ProcessorCache(2, 4, LINE, 512 * 1024, ProcessorCache.Type.UNIFIED),
                        new ProcessorCache(1, 8, LINE, 32 * 1024, ProcessorCache.Type.INSTRUCTION),
                        new ProcessorCache(1, 8, LINE, 32 * 1024, ProcessorCache.Type.DATA)));

        assertThat(cacheLines.get(0), not(containsString("(per")));
        assertThat(cacheLines.subList(1, 4), everyItem(containsString(" (per core)")));
    }

    @Test
    void testPrintProcessorNoCachesOmitsHeader() {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printProcessor(lines, hybridProcessor(Collections.emptyList()));

        assertThat(lines, everyItem(not(is(" Caches:"))));
        assertThat(lines, hasItem(" Topology:"));
    }

    @Test
    void testPrintProcessorTopology() {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printProcessor(lines, hybridProcessor(Collections.emptyList()));

        List<String> topology = lines.subList(lines.indexOf(" Topology:") + 2, lines.size());
        // Two SMT performance cores (efficiency 1, the maximum, so "P") and two efficiency cores sharing NUMA
        // node 0, then package 0's processor group 0
        assertThat(topology, contains("      0,1    P    0    0    0    0", "      2,3    P    1    0    0    0",
                "        4    E    2    0    0    0", "        5    E    3    0    0    0"));
    }

    @Test
    void testPrintOperatingSystemUnknownBootTime() {
        FakeOperatingSystem os = new FakeOperatingSystem();
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printOperatingSystem(lines, os);
        assertThat(lines, hasItem("Booted: unknown"));
    }

    @Test
    void testPrintOperatingSystem() {
        FakeOperatingSystem os = new FakeOperatingSystem();
        os.bootTime = 1_700_000_000L;
        os.uptime = 90061L;
        os.sessions = List.of(new OSSession("user", "tty1", 1_700_000_001_000L, "localhost"));

        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printOperatingSystem(lines, os);

        assertThat(lines.get(0), is("FakeOS"));
        assertThat(lines, hasItem("Booted: 2023-11-14T22:13:20Z"));
        assertThat(lines, hasItem("Uptime: 1 days, 01:01:01"));
        assertThat(lines, hasItem("Running without elevated permissions."));
        assertThat(lines, hasItem("Sessions:"));
        assertThat(lines.get(lines.size() - 1), containsString("user"));
        // Not containerized, so no cgroup section
        assertThat(lines, everyItem(not(containsString("Container:"))));
    }

    @Test
    void testPrintOperatingSystemElevated() {
        FakeOperatingSystem os = new FakeOperatingSystem();
        os.elevated = true;

        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printOperatingSystem(lines, os);

        assertThat(lines, hasItem("Running with elevated permissions."));
    }

    @Test
    void testPrintOperatingSystemContainerized() {
        FakeOperatingSystem os = new FakeOperatingSystem();
        os.cgroup = new CgroupInfo() {
            @Override
            public boolean isContainerized() {
                return true;
            }

            @Override
            public int getVersion() {
                return 2;
            }

            @Override
            public long getCpuQuota() {
                return 150_000L;
            }

            @Override
            public long getMemoryLimit() {
                return 512 * 1024 * 1024L;
            }

            @Override
            public long getMemoryUsage() {
                return 256 * 1024 * 1024L;
            }

            @Override
            public long getPidLimit() {
                return 4096L;
            }

            @Override
            public long getPidCurrent() {
                return 17L;
            }
        };

        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printOperatingSystem(lines, os);

        assertThat(lines, hasItem("Container: cgroup v2"));
        assertThat(lines, hasItem(" CPU quota: 150000 us"));
        assertThat(lines, hasItem(" Effective CPUs: 1.50"));
        assertThat(lines, hasItem(" Memory limit: 512 MiB"));
        assertThat(lines, hasItem(" Memory usage: 256 MiB"));
        assertThat(lines, hasItem(" PID limit: 4096"));
        assertThat(lines, hasItem(" PID current: 17"));
    }

    @Test
    void testPrintOperatingSystemContainerizedUnlimited() {
        FakeOperatingSystem os = new FakeOperatingSystem();
        os.cgroup = new CgroupInfo() {
            @Override
            public boolean isContainerized() {
                return true;
            }

            @Override
            public int getVersion() {
                return 1;
            }
        };

        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printOperatingSystem(lines, os);

        assertThat(lines, hasItem("Container: cgroup v1"));
        assertThat(lines, hasItem(" CPU quota: unlimited"));
        assertThat(lines, hasItem(" Effective CPUs: unlimited"));
        assertThat(lines, hasItem(" Memory limit: unlimited"));
        assertThat(lines, hasItem(" PID limit: unlimited"));
    }

    @Test
    void testPrintInstalledAppsLimitedToFive() {
        List<ApplicationInfo> apps = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            apps.add(new ApplicationInfo("app" + i, "1.0", "vendor", 0L, null));
        }

        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printInstalledApps(lines, apps);

        assertThat(lines, hasSize(6));
        assertThat(lines.get(0), is("Apps: "));
        assertThat(lines.get(5), containsString("app4"));
    }

    @Test
    void testPrintInstalledAppsEmpty() {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printInstalledApps(lines, Collections.emptyList());

        assertThat(lines, contains("Apps: "));
    }

    @Test
    void testPrintAvailableUpdates() {
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            updates.add(new SoftwareUpdate("pkg" + i, "1.0", "1.1", SoftwareUpdate.Classification.OTHER, null));
        }

        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printAvailableUpdates(lines, new AvailableUpdates(1_700_000_000_000L, updates));

        assertThat(lines, hasSize(6));
        assertThat(lines.get(0), is("Available updates: 7 (last checked: 2023-11-14T22:13:20Z)"));
        assertThat(lines.get(5), containsString("pkg4"));
    }

    @Test
    void testPrintAvailableUpdatesNeverChecked() {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printAvailableUpdates(lines, new AvailableUpdates(0L, Collections.emptyList()));

        assertThat(lines, contains("Available updates: 0 (last checked: unknown)"));
    }

    @Test
    void testPrintVirtualization() {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printVirtualization(lines, new FakeHal(Optional.of("KVM")));
        assertThat(lines, contains("Virtualization: KVM"));

        lines.clear();
        SystemInfoHelper.printVirtualization(lines, new FakeHal(Optional.empty()));
        assertThat(lines, is(empty()));
    }

    @Test
    void testPrintEmptyHardwareLists() {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printPowerSources(lines, Collections.emptyList());
        SystemInfoHelper.printNetworkInterfaces(lines, Collections.emptyList());
        SystemInfoHelper.printBluetoothDevices(lines, Collections.emptyList());
        SystemInfoHelper.printGraphicsCards(lines, Collections.emptyList());
        SystemInfoHelper.printPrinters(lines, Collections.emptyList());

        assertThat(lines, contains("Power Sources: Unknown", "Network Interfaces: Unknown", "Bluetooth Devices:",
                " None detected.", "Graphics Cards:", " None detected.", "Printers:", " None detected."));
    }

    /**
     * Prints the processor and returns only the lines describing caches, with the {@code Caches:} header removed.
     */
    private static List<String> cacheLines(List<ProcessorCache> caches) {
        List<String> lines = new ArrayList<>();
        SystemInfoHelper.printProcessor(lines, hybridProcessor(caches));
        int header = lines.indexOf(" Caches:");
        assertThat(lines.subList(header + 1, lines.size()), everyItem(containsString("ProcessorCache")));
        return lines.subList(header + 1, lines.size());
    }

    /**
     * A processor with two SMT performance cores, two efficiency cores, and the given caches.
     */
    private static CentralProcessor hybridProcessor(List<ProcessorCache> caches) {
        List<LogicalProcessor> logProcs = List.of(new LogicalProcessor(0, 0, 0), new LogicalProcessor(1, 0, 0),
                new LogicalProcessor(2, 1, 0), new LogicalProcessor(3, 1, 0), new LogicalProcessor(4, 2, 0),
                new LogicalProcessor(5, 3, 0));
        List<PhysicalProcessor> physProcs = List.of(new PhysicalProcessor(0, 0, 1, "P-core"),
                new PhysicalProcessor(0, 1, 1, "P-core"), new PhysicalProcessor(0, 2, 0, "E-core"),
                new PhysicalProcessor(0, 3, 0, "E-core"));
        return new AbstractCentralProcessor() {
            @Override
            protected Quartet<List<LogicalProcessor>, @Nullable List<PhysicalProcessor>, @Nullable List<ProcessorCache>, List<String>> initProcessorCounts() {
                return new Quartet<>(logProcs, physProcs, caches, Collections.emptyList());
            }

            @Override
            protected ProcessorIdentifier queryProcessorId() {
                return new ProcessorIdentifier("GenuineIntel", "TestCPU", "6", "151", "2", "0000000000000000", true);
            }

            @Override
            protected long[] queryCurrentFreq() {
                return new long[] { 3_200_000_000L };
            }

            @Override
            protected long queryContextSwitches() {
                return 0L;
            }

            @Override
            protected long queryInterrupts() {
                return 0L;
            }

            @Override
            protected long[] querySystemCpuLoadTicks() {
                return new long[TickType.values().length];
            }

            @Override
            protected long[][] queryProcessorCpuLoadTicks() {
                return new long[logProcs.size()][TickType.values().length];
            }

            @Override
            public double[] getSystemLoadAverage(int nelem) {
                double[] avg = new double[nelem];
                Arrays.fill(avg, -1d);
                return avg;
            }
        };
    }

    /**
     * A {@link HardwareAbstractionLayer} that answers only {@code getVirtualization()}; every other getter is not
     * reached by the method under test and throws rather than inventing a value.
     */
    private static final class FakeHal implements HardwareAbstractionLayer {
        private final Optional<String> virtualization;

        private FakeHal(Optional<String> virtualization) {
            this.virtualization = virtualization;
        }

        @Override
        public Optional<String> getVirtualization() {
            return virtualization;
        }

        @Override
        public ComputerSystem getComputerSystem() {
            throw new UnsupportedOperationException();
        }

        @Override
        public CentralProcessor getProcessor() {
            throw new UnsupportedOperationException();
        }

        @Override
        public GlobalMemory getMemory() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<PowerSource> getPowerSources() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<HWDiskStore> getDiskStores() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<NetworkIF> getNetworkIFs() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<NetworkIF> getNetworkIFs(boolean includeLocalInterfaces) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Display> getDisplays() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Sensors getSensors() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<UsbDevice> getUsbDevices(boolean tree) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SoundCard> getSoundCards() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<GraphicsCard> getGraphicsCards() {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * An {@link OperatingSystem} that answers only what {@link SystemInfoHelper#printOperatingSystem} reads; every
     * other getter throws rather than inventing a value.
     */
    private static final class FakeOperatingSystem implements OperatingSystem {
        private long bootTime;
        private long uptime;
        private boolean elevated;
        private List<OSSession> sessions = Collections.emptyList();
        private CgroupInfo cgroup = new CgroupInfo() {
        };

        @Override
        public String toString() {
            return "FakeOS";
        }

        @Override
        public long getSystemBootTime() {
            return bootTime;
        }

        @Override
        public long getSystemUptime() {
            return uptime;
        }

        @Override
        public boolean isElevated() {
            return elevated;
        }

        @Override
        public List<OSSession> getSessions() {
            return sessions;
        }

        @Override
        public CgroupInfo getCgroupInfo() {
            return cgroup;
        }

        @Override
        public String getFamily() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getManufacturer() {
            throw new UnsupportedOperationException();
        }

        @Override
        public OSVersionInfo getVersionInfo() {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileSystem getFileSystem() {
            throw new UnsupportedOperationException();
        }

        @Override
        public InternetProtocolStats getInternetProtocolStats() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<OSProcess> getProcesses(@Nullable Predicate<OSProcess> filter, @Nullable Comparator<OSProcess> sort,
                int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public @Nullable OSProcess getProcess(int pid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<OSProcess> getChildProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
                @Nullable Comparator<OSProcess> sort, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<OSProcess> getDescendantProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
                @Nullable Comparator<OSProcess> sort, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getProcessId() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getProcessCount() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getThreadId() {
            throw new UnsupportedOperationException();
        }

        @Override
        public OSThread getCurrentThread() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getThreadCount() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getBitness() {
            throw new UnsupportedOperationException();
        }

        @Override
        public NetworkParams getNetworkParams() {
            throw new UnsupportedOperationException();
        }
    }
}
