/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import oshi.hardware.BluetoothDevice;
import oshi.hardware.CentralProcessor;
import oshi.hardware.CentralProcessor.PhysicalProcessor;
import oshi.hardware.CentralProcessor.ProcessorCache;
import oshi.hardware.CentralProcessor.TickType;
import oshi.hardware.ComputerSystem;
import oshi.hardware.Display;
import oshi.hardware.GlobalMemory;
import oshi.hardware.GraphicsCard;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HWPartition;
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
import oshi.software.os.AvailableUpdates;
import oshi.software.os.CgroupInfo;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSFileStore;
import oshi.software.os.OSProcess;
import oshi.software.os.OSService;
import oshi.software.os.OSSession;
import oshi.software.os.OperatingSystem;
import oshi.software.os.OperatingSystem.ProcessFiltering;
import oshi.software.os.OperatingSystem.ProcessSorting;

/**
 * Static helper methods for printing OSHI system information, shared across test modules.
 */
public final class SystemInfoHelper {

    private SystemInfoHelper() {
    }

    /**
     * Builds the full human-readable report of the system: every section the {@code print} methods of this class
     * produce, in a fixed order.
     * <p>
     * Some sections take seconds to gather, or minutes on an emulated machine, so {@code progress} is told the name of
     * each section as it starts.
     *
     * @param hal      the hardware abstraction layer
     * @param os       the operating system
     * @param progress receives a short message as each section starts
     * @return the report, one entry per line
     */
    public static String buildReport(HardwareAbstractionLayer hal, OperatingSystem os, Consumer<String> progress) {
        List<String> lines = new ArrayList<>();

        printOperatingSystem(lines, os);

        progress.accept("Checking Installed Apps...");
        printInstalledApps(lines, os.getInstalledApplications());

        progress.accept("Checking Available Updates...");
        printAvailableUpdates(lines, os.getAvailableUpdates());

        progress.accept("Checking computer system...");
        printComputerSystem(lines, hal.getComputerSystem());

        progress.accept("Checking virtualization...");
        printVirtualization(lines, hal);

        progress.accept("Checking Processor...");
        printProcessor(lines, hal.getProcessor());

        progress.accept("Checking Memory...");
        printMemory(lines, hal.getMemory());

        progress.accept("Checking CPU...");
        printCpu(lines, hal.getProcessor());

        progress.accept("Checking Processes...");
        printProcesses(lines, os, hal.getMemory());

        progress.accept("Checking Services...");
        printServices(lines, os);

        progress.accept("Checking Sensors...");
        printSensors(lines, hal.getSensors());

        progress.accept("Checking Power sources...");
        printPowerSources(lines, hal.getPowerSources());

        progress.accept("Checking Disks...");
        printDisks(lines, hal.getDiskStores());

        progress.accept("Checking Logical Volume Groups ...");
        printLVgroups(lines, hal.getLogicalVolumeGroups());

        progress.accept("Checking File System...");
        printFileSystem(lines, os.getFileSystem());

        progress.accept("Checking Network interfaces...");
        printNetworkInterfaces(lines, hal.getNetworkIFs());

        progress.accept("Checking Network parameters...");
        printNetworkParameters(lines, os.getNetworkParams());

        progress.accept("Checking IP statistics...");
        printInternetProtocolStats(lines, os.getInternetProtocolStats());

        progress.accept("Checking Displays...");
        printDisplays(lines, hal.getDisplays());

        progress.accept("Checking USB Devices...");
        printUsbDevices(lines, hal.getUsbDevices(true));

        progress.accept("Checking Bluetooth Devices...");
        printBluetoothDevices(lines, hal.getBluetoothDevices());

        progress.accept("Checking Sound Cards...");
        printSoundCards(lines, hal.getSoundCards());

        progress.accept("Checking Graphics Cards...");
        printGraphicsCards(lines, hal.getGraphicsCards());

        progress.accept("Checking Printers...");
        printPrinters(lines, hal.getPrinters());

        StringBuilder output = new StringBuilder();
        for (String line : lines) {
            output.append(line);
            if (!line.endsWith("\n")) {
                output.append('\n');
            }
        }
        return output.toString();
    }

    /**
     * Prints Operating System information to the output lines.
     *
     * @param lines the output list
     * @param os    the os
     */
    public static void printOperatingSystem(List<String> lines, final OperatingSystem os) {
        lines.add(String.valueOf(os));
        lines.add("Booted: " + Instant.ofEpochSecond(os.getSystemBootTime()));
        lines.add("Uptime: " + FormatUtil.formatElapsedSecs(os.getSystemUptime()));
        lines.add("Running with" + (os.isElevated() ? "" : "out") + " elevated permissions.");
        lines.add("Sessions:");
        for (OSSession s : os.getSessions()) {
            lines.add(" " + s.toString());
        }
        CgroupInfo cgroup = os.getCgroupInfo();
        if (cgroup.isContainerized()) {
            lines.add("Container: cgroup v" + cgroup.getVersion());
            lines.add(" CPU quota: "
                    + (cgroup.getCpuQuota() == CgroupInfo.UNLIMITED ? "unlimited" : cgroup.getCpuQuota() + " us"));
            lines.add(" Effective CPUs: " + (cgroup.getEffectiveCpus() == CgroupInfo.UNLIMITED_CPUS ? "unlimited"
                    : String.format(Locale.ROOT, "%.2f", cgroup.getEffectiveCpus())));
            lines.add(" Memory limit: " + (cgroup.getMemoryLimit() == CgroupInfo.UNLIMITED_MEMORY ? "unlimited"
                    : FormatUtil.formatBytes(cgroup.getMemoryLimit())));
            lines.add(" Memory usage: " + FormatUtil.formatBytes(cgroup.getMemoryUsage()));
            lines.add(" PID limit: "
                    + (cgroup.getPidLimit() == CgroupInfo.UNLIMITED ? "unlimited" : cgroup.getPidLimit()));
            lines.add(" PID current: " + cgroup.getPidCurrent());
        }
    }

    /**
     * Prints Installed Apps information to the output lines.
     *
     * @param lines                 the output list
     * @param installedApplications the installedApplications
     */
    public static void printInstalledApps(List<String> lines, List<ApplicationInfo> installedApplications) {
        lines.add("Apps: ");
        for (int i = 0; i < 5 && i < installedApplications.size(); i++) {
            lines.add(" " + installedApplications.get(i).toString());
        }
    }

    /**
     * Prints the available updates to the output lines: when the system last checked, how many updates there are, and
     * the first few.
     *
     * @param lines            the output list
     * @param availableUpdates the available updates
     */
    public static void printAvailableUpdates(List<String> lines, AvailableUpdates availableUpdates) {
        long lastChecked = availableUpdates.getLastChecked();
        lines.add("Available updates: " + availableUpdates.getUpdates().size() + " (last checked: "
                + (lastChecked > 0 ? Instant.ofEpochMilli(lastChecked) : "unknown") + ")");
        for (int i = 0; i < 5 && i < availableUpdates.getUpdates().size(); i++) {
            lines.add(" " + availableUpdates.getUpdates().get(i).toString());
        }
    }

    /**
     * Prints the detected virtualization platform to the output lines, if one was detected.
     *
     * @param lines the output list
     * @param hal   the hardware abstraction layer
     */
    public static void printVirtualization(List<String> lines, HardwareAbstractionLayer hal) {
        Optional<String> virtualization = hal.getVirtualization();
        if (virtualization.isPresent()) {
            lines.add("Virtualization: " + virtualization.get());
        }
    }

    /**
     * Prints Computer System information to the output lines.
     *
     * @param lines          the output list
     * @param computerSystem the computerSystem
     */
    public static void printComputerSystem(List<String> lines, final ComputerSystem computerSystem) {
        lines.add("System: " + computerSystem.toString());
        lines.add(" Firmware: " + computerSystem.getFirmware().toString());
        lines.add(" Baseboard: " + computerSystem.getBaseboard().toString());
    }

    /**
     * Prints Processor information to the output lines.
     *
     * @param lines     the output list
     * @param processor the processor
     */
    public static void printProcessor(List<String> lines, CentralProcessor processor) {
        lines.add(processor.toString());

        int maxEfficiency = 0;
        for (PhysicalProcessor cpu : processor.getPhysicalProcessors()) {
            maxEfficiency = Math.max(maxEfficiency, cpu.getEfficiency());
        }
        lines.add(" Topology:");
        lines.add(String.format(Locale.ROOT, "  %7s %4s %4s %4s %4s %4s", "LogProc", "P/E", "Proc", "Pkg", "NUMA",
                "PGrp"));
        for (PhysicalProcessor cpu : processor.getPhysicalProcessors()) {
            lines.add(String.format(Locale.ROOT, "  %7s %4s %4d %4s %4d %4d",
                    processor.getLogicalProcessors().stream()
                            .filter(p -> p.getPhysicalProcessorNumber() == cpu.getPhysicalProcessorNumber())
                            .filter(p -> p.getPhysicalPackageNumber() == cpu.getPhysicalPackageNumber())
                            .map(p -> Integer.toString(p.getProcessorNumber())).collect(Collectors.joining(",")),
                    cpu.getEfficiency() == maxEfficiency ? "P" : "E", cpu.getPhysicalProcessorNumber(),
                    cpu.getPhysicalPackageNumber(),
                    processor.getLogicalProcessors().stream()
                            .filter(p -> p.getPhysicalProcessorNumber() == cpu.getPhysicalProcessorNumber())
                            .filter(p -> p.getPhysicalPackageNumber() == cpu.getPhysicalPackageNumber())
                            .mapToInt(p -> p.getNumaNode()).findFirst().orElse(0),
                    processor.getLogicalProcessors().stream()
                            .filter(p -> p.getPhysicalProcessorNumber() == cpu.getPhysicalProcessorNumber())
                            .filter(p -> p.getPhysicalPackageNumber() == cpu.getPhysicalPackageNumber())
                            .mapToInt(p -> p.getProcessorGroup()).findFirst().orElse(0)));
        }
        List<ProcessorCache> caches = processor.getProcessorCaches();
        if (!caches.isEmpty()) {
            lines.add(" Caches:");
        }
        for (int i = 0; i < caches.size(); i++) {
            ProcessorCache cache = caches.get(i);
            boolean perCore = cache.getLevel() < 3;
            boolean pCore = perCore && i < caches.size() - 1 && cache.getLevel() == caches.get(i + 1).getLevel()
                    && cache.getType() == caches.get(i + 1).getType();
            boolean eCore = perCore && i > 0 && cache.getLevel() == caches.get(i - 1).getLevel()
                    && cache.getType() == caches.get(i - 1).getType();
            StringBuilder sb = new StringBuilder("  ").append(cache);
            if (perCore) {
                sb.append(" (per ");
                if (pCore) {
                    sb.append("P-");
                } else if (eCore) {
                    sb.append("E-");
                }
                sb.append("core)");
            }
            lines.add(sb.toString());
        }
    }

    /**
     * Prints Memory information to the output lines.
     *
     * @param lines  the output list
     * @param memory the memory
     */
    public static void printMemory(List<String> lines, GlobalMemory memory) {
        lines.add("Physical Memory: \n " + memory.toString());
        VirtualMemory vm = memory.getVirtualMemory();
        lines.add("Virtual Memory: \n " + vm.toString());
        List<PhysicalMemory> pmList = memory.getPhysicalMemory();
        if (!pmList.isEmpty()) {
            lines.add("Physical Memory: ");
            for (PhysicalMemory pm : pmList) {
                lines.add(" " + pm.toString());
            }
        }
    }

    /**
     * Prints Cpu information to the output lines.
     *
     * @param lines     the output list
     * @param processor the processor
     */
    public static void printCpu(List<String> lines, CentralProcessor processor) {
        lines.add("Context Switches/Interrupts: " + processor.getContextSwitches() + " / " + processor.getInterrupts());

        long[] prevTicks = processor.getSystemCpuLoadTicks();
        long[][] prevProcTicks = processor.getProcessorCpuLoadTicks();
        lines.add("CPU, IOWait, and IRQ ticks @ 0 sec:" + Arrays.toString(prevTicks));
        Util.sleep(1000);
        long[] ticks = processor.getSystemCpuLoadTicks();
        lines.add("CPU, IOWait, and IRQ ticks @ 1 sec:" + Arrays.toString(ticks));
        long user = ticks[TickType.USER.getIndex()] - prevTicks[TickType.USER.getIndex()];
        long nice = ticks[TickType.NICE.getIndex()] - prevTicks[TickType.NICE.getIndex()];
        long sys = ticks[TickType.SYSTEM.getIndex()] - prevTicks[TickType.SYSTEM.getIndex()];
        long idle = ticks[TickType.IDLE.getIndex()] - prevTicks[TickType.IDLE.getIndex()];
        long iowait = ticks[TickType.IOWAIT.getIndex()] - prevTicks[TickType.IOWAIT.getIndex()];
        long irq = ticks[TickType.IRQ.getIndex()] - prevTicks[TickType.IRQ.getIndex()];
        long softirq = ticks[TickType.SOFTIRQ.getIndex()] - prevTicks[TickType.SOFTIRQ.getIndex()];
        long steal = ticks[TickType.STEAL.getIndex()] - prevTicks[TickType.STEAL.getIndex()];
        long totalCpu = user + nice + sys + idle + iowait + irq + softirq + steal;

        lines.add(String.format(Locale.ROOT,
                "User: %.1f%% Nice: %.1f%% System: %.1f%% Idle: %.1f%% IOwait: %.1f%% IRQ: %.1f%% SoftIRQ: %.1f%% Steal: %.1f%%",
                100d * user / totalCpu, 100d * nice / totalCpu, 100d * sys / totalCpu, 100d * idle / totalCpu,
                100d * iowait / totalCpu, 100d * irq / totalCpu, 100d * softirq / totalCpu, 100d * steal / totalCpu));
        lines.add(String.format(Locale.ROOT, "CPU load: %.1f%%",
                processor.getSystemCpuLoadBetweenTicks(prevTicks) * 100));
        double[] loadAverage = processor.getSystemLoadAverage(3);
        lines.add("CPU load averages:"
                + (loadAverage[0] < 0 ? " N/A" : String.format(Locale.ROOT, " %.2f", loadAverage[0]))
                + (loadAverage[1] < 0 ? " N/A" : String.format(Locale.ROOT, " %.2f", loadAverage[1]))
                + (loadAverage[2] < 0 ? " N/A" : String.format(Locale.ROOT, " %.2f", loadAverage[2])));
        StringBuilder procCpu = new StringBuilder("CPU load per processor:");
        double[] load = processor.getProcessorCpuLoadBetweenTicks(prevProcTicks);
        for (double avg : load) {
            procCpu.append(String.format(Locale.ROOT, " %.1f%%", avg * 100));
        }
        lines.add(procCpu.toString());
        long freq = processor.getProcessorIdentifier().getVendorFreq();
        if (freq > 0) {
            lines.add("Vendor Frequency: " + FormatUtil.formatHertz(freq));
        }
        freq = processor.getMaxFreq();
        if (freq > 0) {
            lines.add("Max Frequency: " + FormatUtil.formatHertz(freq));
        }
        long[] freqs = processor.getCurrentFreq();
        if (freqs[0] > 0) {
            StringBuilder sb = new StringBuilder("Current Frequencies: ");
            for (int i = 0; i < freqs.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(FormatUtil.formatHertz(freqs[i]));
            }
            lines.add(sb.toString());
        }
        if (!processor.getFeatureFlags().isEmpty()) {
            lines.add("CPU Features:");
            for (String features : processor.getFeatureFlags()) {
                lines.add("  " + features);
            }
        }
    }

    /**
     * Prints Processes information to the output lines.
     *
     * @param lines  the output list
     * @param os     the os
     * @param memory the memory
     */
    public static void printProcesses(List<String> lines, OperatingSystem os, GlobalMemory memory) {
        OSProcess myProc = os.getProcess(os.getProcessId());
        if (myProc == null) {
            return;
        }
        lines.add(
                "My PID: " + myProc.getProcessID() + " with affinity " + Long.toBinaryString(myProc.getAffinityMask()));
        lines.add("My TID: " + os.getThreadId() + " with details " + os.getCurrentThread());
        lines.add("Processes: " + os.getProcessCount() + ", Threads: " + os.getThreadCount());
        List<OSProcess> procs = os.getProcesses(ProcessFiltering.ALL_PROCESSES, ProcessSorting.CPU_DESC, 5);
        lines.add("   PID  %CPU %MEM       VSZ       RSS   Private Name");
        for (int i = 0; i < procs.size(); i++) {
            OSProcess p = procs.get(i);
            lines.add(String.format(Locale.ROOT, " %5d %5.1f %4.1f %9s %9s %9s %s", p.getProcessID(),
                    100d * (p.getKernelTime() + p.getUserTime()) / p.getUpTime(),
                    100d * p.getResidentMemory() / memory.getTotal(), FormatUtil.formatBytes(p.getVirtualSize()),
                    FormatUtil.formatBytes(p.getResidentMemory()), FormatUtil.formatBytes(p.getPrivateResidentMemory()),
                    p.getName()));
        }
        OSProcess p = os.getProcess(os.getProcessId());
        if (p == null) {
            return;
        }
        lines.add("Current process arguments: ");
        for (String s : p.getArguments()) {
            lines.add("  " + s);
        }
        lines.add("Current process environment: ");
        for (Entry<String, String> e : p.getEnvironmentVariables().entrySet()) {
            lines.add("  " + e.getKey() + "=" + e.getValue());
        }
    }

    /**
     * Prints Services information to the output lines.
     *
     * @param lines the output list
     * @param os    the os
     */
    public static void printServices(List<String> lines, OperatingSystem os) {
        lines.add("Services: ");
        lines.add("   PID   State   Name");
        int i = 0;
        for (OSService s : os.getServices()) {
            if (s.getState().equals(OSService.State.RUNNING) && i++ < 5) {
                lines.add(String.format(Locale.ROOT, " %5d  %7s  %s", s.getProcessID(), s.getState(), s.getName()));
            }
        }
        i = 0;
        for (OSService s : os.getServices()) {
            if (s.getState().equals(OSService.State.STOPPED) && i++ < 5) {
                lines.add(String.format(Locale.ROOT, " %5d  %7s  %s", s.getProcessID(), s.getState(), s.getName()));
            }
        }
    }

    /**
     * Prints Sensors information to the output lines.
     *
     * @param lines   the output list
     * @param sensors the sensors
     */
    public static void printSensors(List<String> lines, Sensors sensors) {
        lines.add("Sensors: " + sensors.toString());
    }

    /**
     * Prints Power Sources information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printPowerSources(List<String> lines, List<PowerSource> list) {
        StringBuilder sb = new StringBuilder("Power Sources: ");
        if (list.isEmpty()) {
            sb.append("Unknown");
        }
        for (PowerSource powerSource : list) {
            sb.append("\n ").append(powerSource.toString());
        }
        lines.add(sb.toString());
    }

    /**
     * Prints Disks information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printDisks(List<String> lines, List<HWDiskStore> list) {
        lines.add("Disks:");
        for (HWDiskStore disk : list) {
            lines.add(" " + disk.toString());
            for (HWPartition part : disk.getPartitions()) {
                lines.add(" |-- " + part.toString());
            }
        }
    }

    /**
     * Prints L Vgroups information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printLVgroups(List<String> lines, List<LogicalVolumeGroup> list) {
        if (!list.isEmpty()) {
            lines.add("Logical Volume Groups:");
            for (LogicalVolumeGroup lvg : list) {
                lines.add(" " + lvg.toString());
            }
        }
    }

    /**
     * Prints File System information to the output lines.
     *
     * @param lines      the output list
     * @param fileSystem the fileSystem
     */
    public static void printFileSystem(List<String> lines, FileSystem fileSystem) {
        lines.add("File System:");
        lines.add(String.format(Locale.ROOT, " File Descriptors: %d/%d", fileSystem.getOpenFileDescriptors(),
                fileSystem.getMaxFileDescriptors()));
        for (OSFileStore fs : fileSystem.getFileStores(true)) {
            long usable = fs.getUsableSpace();
            long total = fs.getTotalSpace();
            String fmt = " %s (%s) [%s] %s of %s free (%.1f%%), %s of %s files free (%.1f%%) is %s "
                    + (fs.getLogicalVolume().isEmpty() ? "%s" : "[%s]") + " and is mounted at %s";
            lines.add(String.format(Locale.ROOT, fmt, fs.getName(),
                    fs.getDescription().isEmpty() ? "file system" : fs.getDescription(), fs.getType(),
                    FormatUtil.formatBytes(usable), FormatUtil.formatBytes(fs.getTotalSpace()), 100d * usable / total,
                    FormatUtil.formatValue(fs.getFreeInodes(), ""), FormatUtil.formatValue(fs.getTotalInodes(), ""),
                    100d * fs.getFreeInodes() / fs.getTotalInodes(), fs.getVolume(), fs.getLogicalVolume(),
                    fs.getMount()));
        }
    }

    /**
     * Prints Network Interfaces information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printNetworkInterfaces(List<String> lines, List<NetworkIF> list) {
        StringBuilder sb = new StringBuilder("Network Interfaces:");
        if (list.isEmpty()) {
            sb.append(" Unknown");
        } else {
            for (NetworkIF net : list) {
                sb.append("\n ").append(net.toString());
            }
        }
        lines.add(sb.toString());
    }

    /**
     * Prints Network Parameters information to the output lines.
     *
     * @param lines         the output list
     * @param networkParams the networkParams
     */
    public static void printNetworkParameters(List<String> lines, NetworkParams networkParams) {
        lines.add("Network parameters:\n " + networkParams.toString());
        List<NetworkParams.IPRoute> routes = networkParams.getRoutes();
        lines.add(" Routing table: " + routes.size() + " routes");
        for (NetworkParams.IPRoute route : routes) {
            lines.add("  " + route.toString());
        }
    }

    /**
     * Prints Internet Protocol Stats information to the output lines.
     *
     * @param lines the output list
     * @param ip    the ip
     */
    public static void printInternetProtocolStats(List<String> lines, InternetProtocolStats ip) {
        lines.add("Internet Protocol statistics:");
        lines.add(" TCPv4: " + ip.getTCPv4Stats());
        lines.add(" TCPv6: " + ip.getTCPv6Stats());
        lines.add(" UDPv4: " + ip.getUDPv4Stats());
        lines.add(" UDPv6: " + ip.getUDPv6Stats());
    }

    /**
     * Prints Displays information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printDisplays(List<String> lines, List<Display> list) {
        lines.add("Displays:");
        int i = 0;
        for (Display display : list) {
            lines.add(" Display " + i + ":");
            lines.add("  Device Port: " + display.getDevicePort());
            lines.add("  Built In: " + display.isBuiltIn().map(String::valueOf).orElse(Constants.UNKNOWN));
            lines.add("  Primary: " + display.isPrimary().map(String::valueOf).orElse(Constants.UNKNOWN));
            lines.add("  Current Mode: " + display.getCurrentMode().map(String::valueOf).orElse(Constants.UNKNOWN));
            lines.add(String.valueOf(display));
            i++;
        }
    }

    /**
     * Prints Usb Devices information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printUsbDevices(List<String> lines, List<UsbDevice> list) {
        lines.add("USB Devices:");
        for (UsbDevice usbDevice : list) {
            lines.add(String.valueOf(usbDevice));
        }
    }

    /**
     * Prints Bluetooth Devices information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printBluetoothDevices(List<String> lines, List<BluetoothDevice> list) {
        lines.add("Bluetooth Devices:");
        if (list.isEmpty()) {
            lines.add(" None detected.");
        } else {
            for (BluetoothDevice device : list) {
                lines.add(" " + device);
            }
        }
    }

    /**
     * Prints Sound Cards information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printSoundCards(List<String> lines, List<SoundCard> list) {
        lines.add("Sound Cards:");
        for (SoundCard card : list) {
            lines.add(" " + card);
        }
    }

    /**
     * Prints Graphics Cards information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printGraphicsCards(List<String> lines, List<GraphicsCard> list) {
        lines.add("Graphics Cards:");
        if (list.isEmpty()) {
            lines.add(" None detected.");
        } else {
            for (GraphicsCard card : list) {
                lines.add(" " + card);
            }
        }
    }

    /**
     * Prints Printers information to the output lines.
     *
     * @param lines the output list
     * @param list  the list
     */
    public static void printPrinters(List<String> lines, List<Printer> list) {
        lines.add("Printers:");
        if (list.isEmpty()) {
            lines.add(" None detected.");
        } else {
            for (Printer printer : list) {
                lines.add(" " + printer);
            }
        }
    }
}
