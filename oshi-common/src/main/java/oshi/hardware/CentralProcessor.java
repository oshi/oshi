/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware;

import static oshi.util.Memoizer.memoize;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import oshi.annotation.PublicApi;
import oshi.annotation.concurrent.Immutable;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.OSProcess;
import oshi.software.os.OSThread;
import oshi.util.Constants;
import oshi.util.FileUtil;
import oshi.util.GlobalConfig;
import oshi.util.ParseUtil;
import oshi.util.Util;

/**
 * This class represents the entire Central Processing Unit (CPU) of a computer system, which may contain one or more
 * physical packages (sockets), one or more physical processors (cores), and one or more logical processors (what the
 * Operating System sees, which may include hyperthreaded cores.)
 * <p>
 * <b>Getting CPU usage as a percentage:</b> CPU usage is calculated by comparing tick counters at two points in time.
 * OSHI provides convenience methods that handle the timing internally, or you can manage the polling yourself for
 * non-blocking updates:
 *
 * <pre>{@code
 * CentralProcessor cpu = SystemInfoFactory.create().getHardware().getProcessor();
 *
 * // Option 1: Convenience method (blocks for the specified delay)
 * double cpuLoad = cpu.getSystemCpuLoad(1000L); // 1-second sample
 * System.out.printf("CPU Load: %.1f%%%n", cpuLoad * 100);
 *
 * // Option 2: Manual polling (non-blocking, suitable for periodic monitoring)
 * long[] prevTicks = cpu.getSystemCpuLoadTicks();
 * // ... wait or do other work ...
 * double load = cpu.getSystemCpuLoadBetweenTicks(prevTicks);
 * }</pre>
 *
 * <b>Platform notes:</b>
 * <ul>
 * <li>On Windows 8+, the Task Manager displays "Processor Utility" rather than "Processor Time". OSHI defaults to
 * Processor Time (matching Unix behavior). To match the Task Manager, set
 * {@link GlobalConfig#OSHI_OS_WINDOWS_CPU_UTILITY} to {@code true}. Note that Processor Utility can exceed 100% due to
 * turbo boost; OSHI does not cap the value.</li>
 * <li>CPU usage precision depends on the polling interval relative to the system clock tick granularity and the number
 * of logical processors. A polling interval of at least one second is recommended.</li>
 * </ul>
 */
@PublicApi
@ThreadSafe
public interface CentralProcessor {

    /**
     * The CPU's identifier strings ,including name, vendor, stepping, model, and family information (also called the
     * signature of a CPU).
     * <p>
     * The Processor Identifier is primarily associated with Intel-based chips. Attempts are made to provide comparable
     * values for other chip manufacturers.
     *
     * @return a {@link ProcessorIdentifier} object encapsulating CPU identifier information.
     */
    ProcessorIdentifier getProcessorIdentifier();

    /**
     * Maximum frequency (in Hz), of the logical processors on this CPU.
     * <p>
     * On Windows, this is the processor's rated frequency as reported by {@code CallNtPowerInformation}, not the
     * frequency it reaches under boost technologies such as Intel Turbo Boost or AMD Precision Boost. The current
     * frequencies from {@link #getCurrentFreq()} are a percentage of it, so they can exceed it.
     *
     * @return The max frequency or -1 if unknown.
     */
    long getMaxFreq();

    /**
     * Attempts to return the current frequency (in Hz), of the logical processors on this CPU.
     * <p>
     * May not be implemented on all Operating Systems.
     * <p>
     * On Windows, returns an estimate from the processor performance counters, as a percentage of the maximum
     * frequency. On Windows 8 and later that percentage is the average since the previous call, and exceeds 100% when
     * the processor runs above its rated frequency, as with Intel Turbo Boost or AMD Precision Boost. It needs an
     * interval, so the first call, and a call more than 10 seconds after the previous one, use the percentage of
     * maximum frequency at that moment, which does not exceed 100%. On Windows systems with more than 64 logical
     * processors, may only return frequencies for the current processor group in the first portion of the array.
     * <p>
     * On Apple Silicon, returns each core's cluster's nominal maximum, which does not change between calls. Setting
     * {@code oshi.os.mac.cpu.frequency.ioreport} to {@code true} instead returns the frequency each core's cluster
     * actually ran at, as the average of the cluster's frequencies weighted by how long it spent at each of them since
     * the previous call. A cluster is one frequency domain, so its cores share that value; a core that did not run at
     * all over the interval reports the lowest frequency its cluster runs at instead. That measure needs an interval,
     * so the first call establishes the baseline and returns the nominal frequencies, as does any call the operating
     * system cannot supply residency for.
     *
     * @return An array of processor frequencies for each logical processor on the system. Use the
     *         {@link #getLogicalProcessors()} to correlate these frequencies with physical packages and processors.
     */
    long[] getCurrentFreq();

    /**
     * Returns an {@code UnmodifiableList} of the CPU's logical processors. On Windows, the list is sorted by NUMA node,
     * then by processor group and the processor's number within its group. On other operating systems, it is sorted by
     * processor number. This order is (usually) consistent with other methods providing per-processor results.
     * <p>
     * On some operating systems with variable numbers of logical processors, the size of this array could change and
     * may not align with other per-processor methods.
     *
     * @return An {@code UnmodifiabeList} of logical processors.
     */
    List<LogicalProcessor> getLogicalProcessors();

    /**
     * Returns an {@code UnmodifiableList} of the CPU's physical processors. The list will be sorted in order of
     * increasing core ID.
     *
     * @return An {@code UnmodifiabeList} of physical processors.
     */
    List<PhysicalProcessor> getPhysicalProcessors();

    /**
     * Makes a best-effort attempt to identify the CPU's processor caches. For hybrid processors, both performance and
     * efficiency core caches are shown. Only one instance of per-core caches is shown.
     * <p>
     * Values are unreliable in virtual machines and rely in information made available by the VM or hypervisor. Callers
     * should conduct sanity checking of the returned objects. Not all values are available on all operating systems or
     * architectures.
     *
     * @return An {@code UnmodifiabeList} of processor caches.
     */
    List<ProcessorCache> getProcessorCaches();

    /**
     * Returns a list of platform-specific strings which identify CPU Feature Flags. This string requires user parsing
     * to obtain meaningful information.
     *
     * @return On Windows, returns a list of values for which the {@code IsProcessorFeaturePresent()} function evaluates
     *         to true.
     *         <p>
     *         On macOS x86, returns relevant {@code sysctl.machdep.feature} values. On Apple Silicon, returns relevant
     *         {@code sysctl hw.optional.arm.FEAT} values.
     *         <p>
     *         On Linux, returns the {@code flags} and/or {@code features} fields from {@code /proc/cpuinfo}.
     *         <p>
     *         On OpenBSD, FreeBSD, and Solaris, returns {@code dmesg} output containing the word {@code Feature}.
     *         <p>
     *         For unimplemented operating systems, returns an empty list.
     */
    List<String> getFeatureFlags();

    /**
     * Returns the "recent cpu usage" for the whole system by counting ticks from {@link #getSystemCpuLoadTicks()}
     * between the user-provided value from a previous call.
     * <p>
     * This method is equivalent to calling {@link #getSystemCpuLoadTicks()} and passing those ticks to
     * {@link #getSystemCpuLoadBetweenTicks(long[], long[])} along with a previous set of ticks.
     * <p>
     * This is the recommended approach for non-blocking periodic monitoring. Store the tick array from one call and
     * pass it on the next iteration:
     *
     * <pre>{@code
     * long[] prevTicks = new long[TickType.values().length];
     * while (monitoring) {
     *     // First iteration's load is cumulative since boot; subsequent iterations reflect the interval
     *     double load = cpu.getSystemCpuLoadBetweenTicks(prevTicks);
     *     prevTicks = cpu.getSystemCpuLoadTicks();
     *     System.out.printf("CPU: %.1f%%%n", load * 100);
     *     Thread.sleep(1000);
     * }
     * }</pre>
     *
     * On some operating systems with variable numbers of logical processors, the size of the array returned from a
     * previous call to {@link #getSystemCpuLoadTicks()} could change and will throw an
     * {@link IllegalArgumentException}. Calling code on these operating systems should handle this exception.
     *
     * @param oldTicks A tick array from a previous call to {@link #getSystemCpuLoadTicks()}
     * @return CPU load between 0 and 1 (100%)
     * @throws IllegalArgumentException if the array sizes differ.
     */
    double getSystemCpuLoadBetweenTicks(long[] oldTicks);

    /**
     * Returns the "recent cpu usage" for the whole system by counting ticks between two user-provided values, retrieved
     * from {@link #getSystemCpuLoadTicks()} at different points in time.
     *
     * @param oldTicks A tick array from a previous call to {@link #getSystemCpuLoadTicks()}
     * @param newTicks A tick array from a more recent call to {@link #getSystemCpuLoadTicks()}
     * @return CPU load between 0 and 1 (100%)
     * @throws IllegalArgumentException if the array sizes differ.
     */
    double getSystemCpuLoadBetweenTicks(long[] oldTicks, long[] newTicks);

    /**
     * Get System-wide CPU Load tick counters. Returns an array with eight elements representing milliseconds spent in
     * User (0), Nice (1), System (2), Idle (3), IOwait (4), Hardware interrupts (IRQ) (5), Software interrupts/DPC
     * (SoftIRQ) (6), or Steal (7) states. Use {@link oshi.hardware.CentralProcessor.TickType#getIndex()} to retrieve
     * the appropriate index. By measuring the difference between ticks across a time interval, CPU load over that
     * interval may be calculated.
     * <p>
     * On some operating systems with variable numbers of logical processors, the size of this array could change and
     * may not align with other per-processor methods.
     * <p>
     * Note that while tick counters are in units of milliseconds, they may advance in larger increments along with
     * (platform dependent) clock ticks. For example, by default Windows clock ticks are 1/64 of a second (about 15 or
     * 16 milliseconds) and Linux ticks are distribution and configuration dependent but usually 1/100 of a second (10
     * milliseconds).
     * <p>
     * Nice and IOWait information is not available on Windows, IOwait and IRQ information is not available on macOS,
     * and Nice, IRQ and SoftIRQ information is not available on AIX, so these ticks will always be zero.
     * <p>
     * To calculate overall Idle time using this method, include both Idle and IOWait ticks. Similarly, IRQ, SoftIRQ,
     * and Steal ticks should be added to the System value to get the total. System ticks also include time executing
     * other virtual hosts (steal).
     *
     * @return An array of 8 long values representing time spent in User, Nice, System, Idle, IOwait, IRQ, SoftIRQ, and
     *         Steal states.
     */
    long[] getSystemCpuLoadTicks();

    /**
     * Returns the system load average for the number of elements specified, up to 3, representing 1, 5, and 15 minutes.
     * The system load average is the sum of the number of runnable entities queued to the available processors and the
     * number of runnable entities running on the available processors averaged over a period of time.
     * <p>
     * This method is designed to provide a hint about the system load and may be queried frequently.
     * <p>
     * The way in which the load average is calculated is operating system specific but is typically a damped
     * time-dependent average. Linux includes processes waiting for system resources such as disks, while macOS and Unix
     * consider only processes waiting for CPU.
     * <p>
     * Windows does not provide a load average. Users may set the configuration property
     * {@code oshi.os.windows.loadaverage} to {@code true} to start a daemon thread which will provide a similar metric.
     * <p>
     * The load average may be unavailable on some platforms (e.g., Windows without the above configuration). If the
     * load average is not available, a negative value is returned.
     *
     * @param nelem Number of elements to return.
     * @return an array of the system load averages for 1, 5, and 15 minutes with the size of the array specified by
     *         nelem; or negative values if not available.
     */
    double[] getSystemLoadAverage(int nelem);

    /**
     * This is a convenience method which collects an initial set of ticks using {@link #getSystemCpuLoadTicks()} and
     * passes that result to {@link #getSystemCpuLoadBetweenTicks(long[])} after the specified delay. This is the
     * simplest way to get a CPU usage percentage:
     *
     * <pre>{@code
     * double cpuLoad = cpu.getSystemCpuLoad(1000L);
     * System.out.printf("CPU: %.1f%%%n", cpuLoad * 100);
     * }</pre>
     *
     * Note that this method blocks the calling thread for the specified delay. For non-blocking periodic monitoring,
     * use {@link #getSystemCpuLoadBetweenTicks(long[])} with your own tick storage instead.
     *
     * @param delay Milliseconds to wait.
     * @return value between 0 and 1 (100%) that represents the cpu usage in the provided time period.
     */
    default double getSystemCpuLoad(long delay) {
        long start = System.nanoTime();
        long[] oldTicks = getSystemCpuLoadTicks();
        long toWait = delay - (System.nanoTime() - start) / 1_000_000;
        // protect against IllegalArgumentException
        if (toWait > 0L) {
            Util.sleep(delay);
        }
        return getSystemCpuLoadBetweenTicks(oldTicks);
    }

    /**
     * This is a convenience method which collects an initial set of ticks using {@link #getProcessorCpuLoadTicks()} and
     * passes that result to {@link #getProcessorCpuLoadBetweenTicks(long[][])} after the specified delay. This is the
     * simplest way to get per-processor CPU usage:
     *
     * <pre>{@code
     * double[] perCpuLoad = cpu.getProcessorCpuLoad(1000L);
     * for (int i = 0; i < perCpuLoad.length; i++) {
     *     System.out.printf("CPU %d: %.1f%%%n", i, perCpuLoad[i] * 100);
     * }
     * }</pre>
     *
     * Note that this method blocks the calling thread for the specified delay. For non-blocking periodic monitoring,
     * use {@link #getProcessorCpuLoadBetweenTicks(long[][])} with your own tick storage instead.
     * <p>
     * On some operating systems with variable numbers of logical processors, the size of the array returned from the
     * two calls could change and will throw an {@link IllegalArgumentException}. Calling code on these operating
     * systems should handle this exception.
     *
     * @param delay Milliseconds to wait.
     * @return array of CPU load between 0 and 1 (100%) for each logical processor, for the provided time period.
     * @throws IllegalArgumentException if the array sizes differ between calls.
     */
    default double[] getProcessorCpuLoad(long delay) {
        long start = System.nanoTime();
        long[][] oldTicks = getProcessorCpuLoadTicks();
        long toWait = delay - (System.nanoTime() - start) / 1_000_000;
        // protect against IllegalArgumentException
        if (toWait > 0L) {
            Util.sleep(delay);
        }
        return getProcessorCpuLoadBetweenTicks(oldTicks);
    }

    /**
     * Returns the "recent cpu usage" for all logical processors by counting ticks from
     * {@link #getProcessorCpuLoadTicks()} between the user-provided value from a previous call.
     * <p>
     * This method is equivalent to calling {@link #getProcessorCpuLoadTicks()} and passing those ticks to
     * {@link #getProcessorCpuLoadBetweenTicks(long[][], long[][])} along with a previous set of ticks.
     * <p>
     * On some operating systems with variable numbers of logical processors, the size of the array returned from the
     * two calls could change and will throw an {@link IllegalArgumentException}. Calling code on these operating
     * systems should handle this exception.
     *
     * @param oldTicks A tick array from a previous call to {@link #getProcessorCpuLoadTicks()}
     * @return array of CPU load between 0 and 1 (100%) for each logical processor
     * @throws IllegalArgumentException if the array sizes differ between calls.
     */
    double[] getProcessorCpuLoadBetweenTicks(long[][] oldTicks);

    /**
     * Returns the "recent cpu usage" for all logical processors by counting ticks from
     * {@link #getProcessorCpuLoadTicks()} between the user-provided value from a previous call.
     * <p>
     * On some operating systems with variable numbers of logical processors, the size of the array returned from the
     * two calls could change and will throw an {@link IllegalArgumentException}. Calling code on these operating
     * systems should handle this exception.
     *
     * @param oldTicks A tick array from a previous call to {@link #getProcessorCpuLoadTicks()}
     * @param newTicks A tick array from a more recent call to {@link #getProcessorCpuLoadTicks()}
     * @return array of CPU load between 0 and 1 (100%) for each logical processor
     * @throws IllegalArgumentException if the array sizes differ between calls.
     */
    double[] getProcessorCpuLoadBetweenTicks(long[][] oldTicks, long[][] newTicks);

    /**
     * Get Processor CPU Load tick counters. Returns a two dimensional array, with {@link #getLogicalProcessorCount()}
     * arrays, each containing seven elements representing milliseconds spent in User (0), Nice (1), System (2), Idle
     * (3), IOwait (4), Hardware interrupts (IRQ) (5), Software interrupts/DPC (SoftIRQ) (6), or Steal (7) states. Use
     * {@link oshi.hardware.CentralProcessor.TickType#getIndex()} to retrieve the appropriate index. By measuring the
     * difference between ticks across a time interval, CPU load over that interval may be calculated.
     * <p>
     * Note that while tick counters are in units of milliseconds, they may advance in larger increments along with
     * (platform dependent) clock ticks. For example, by default Windows clock ticks are 1/64 of a second (about 15 or
     * 16 milliseconds) and Linux ticks are distribution and configuration dependent but usually 1/100 of a second (10
     * milliseconds).
     * <p>
     * Nice and IOwait per processor information is not available on Windows, IOwait and IRQ information is not
     * available on macOS, and Nice, IRQ and SoftIRQ information is not available on AIX, so these ticks will always be
     * zero.
     * <p>
     * To calculate overall Idle time using this method, include both Idle and IOWait ticks. Similarly, IRQ, SoftIRQ and
     * Steal ticks should be added to the System value to get the total. System ticks also include time executing other
     * virtual hosts (steal).
     *
     * @return A 2D array of logicalProcessorCount x 7 long values representing time spent in User, Nice, System, Idle,
     *         IOwait, IRQ, SoftIRQ, and Steal states.
     */
    long[][] getProcessorCpuLoadTicks();

    /**
     * Get the number of logical CPUs available for processing. This value may be higher than physical CPUs if
     * hyperthreading is enabled.
     * <p>
     * On some operating systems with variable numbers of logical processors, may return a max value.
     *
     * @return The number of logical CPUs available.
     */
    int getLogicalProcessorCount();

    /**
     * Get the number of physical CPUs/cores available for processing.
     * <p>
     * On some operating systems with variable numbers of physical processors available to the OS, may return a max
     * value.
     *
     * @return The number of physical CPUs available.
     */
    int getPhysicalProcessorCount();

    /**
     * Get the number of packages/sockets in the system. A single package may contain multiple cores.
     *
     * @return The number of physical packages available.
     */
    int getPhysicalPackageCount();

    /**
     * Get the number of system-wide context switches which have occurred.
     * <p>
     * Not available system-wide on macOS. Process- and Thread-level context switches are available from
     * {@link OSProcess#getContextSwitches()} and {@link OSThread#getContextSwitches()}.
     *
     * @return The number of context switches, if this information is available; 0 otherwise.
     */
    long getContextSwitches();

    /**
     * Get the number of system-wide interrupts which have occurred.
     * <p>
     * Not available system-wide on macOS.
     *
     * @return The number of interrupts, if this information is available; 0 otherwise.
     */
    long getInterrupts();

    /**
     * Opens a {@link CpuStats} session for reading this processor's load ticks, frequencies, context switches and
     * interrupts repeatedly. The session sets up what it reads from once rather than on every call, so prefer it to the
     * methods of this interface when polling. The caller must close the session when done, preferably with
     * try-with-resources.
     *
     * <p>
     * Never returns null and never throws. A session that cannot set up its preferred source reads the same values the
     * methods of this interface do. Its read methods throw {@link IllegalStateException} once it is closed.
     *
     * @return a new, open {@link CpuStats} session
     */
    CpuStats createStatsSession();

    /**
     * Index of CPU tick counters in the {@link #getSystemCpuLoadTicks()} and {@link #getProcessorCpuLoadTicks()}
     * arrays.
     */
    @PublicApi
    enum TickType {
        /**
         * CPU utilization that occurred while executing at the user level (application).
         */
        USER(0),
        /**
         * CPU utilization that occurred while executing at the user level with nice priority.
         */
        NICE(1),
        /**
         * CPU utilization that occurred while executing at the system level (kernel).
         */
        SYSTEM(2),
        /**
         * Time that the CPU or CPUs were idle and the system did not have an outstanding disk I/O request.
         */
        IDLE(3),
        /**
         * Time that the CPU or CPUs were idle during which the system had an outstanding disk I/O request.
         */
        IOWAIT(4),
        /**
         * Time that the CPU used to service hardware IRQs
         */
        IRQ(5),
        /**
         * Time that the CPU used to service soft IRQs
         */
        SOFTIRQ(6),
        /**
         * Time which the hypervisor dedicated for other guests in the system. Only supported on Linux and AIX
         */
        STEAL(7);

        private final int index;

        TickType(int value) {
            this.index = value;
        }

        /**
         * Gets the integer index of this tick type.
         *
         * @return The integer index of this ENUM in the processor tick arrays, which matches the output of Linux
         *         /proc/cpuinfo
         */
        public int getIndex() {
            return index;
        }
    }

    /**
     * A class representing a Logical Processor and its replationship to physical processors, physical packages, and
     * logical groupings such as NUMA Nodes and Processor groups, useful for identifying processor topology.
     */
    @PublicApi
    @Immutable
    class LogicalProcessor {
        private final int processorNumber;
        private final int physicalProcessorNumber;
        private final int physicalPackageNumber;
        private final int numaNode;
        private final int processorGroup;

        /**
         * Creates a LogicalProcessor with the given processor, core, and package numbers.
         *
         * @param processorNumber         the Processor number
         * @param physicalProcessorNumber the core number
         * @param physicalPackageNumber   the package/socket number
         */
        public LogicalProcessor(int processorNumber, int physicalProcessorNumber, int physicalPackageNumber) {
            this(processorNumber, physicalProcessorNumber, physicalPackageNumber, 0, 0);
        }

        /**
         * Creates a LogicalProcessor with the given processor, core, package, and NUMA node numbers.
         *
         * @param processorNumber         the Processor number
         * @param physicalProcessorNumber the core number
         * @param physicalPackageNumber   the package/socket number
         * @param numaNode                the NUMA node number
         */
        public LogicalProcessor(int processorNumber, int physicalProcessorNumber, int physicalPackageNumber,
                int numaNode) {
            this(processorNumber, physicalProcessorNumber, physicalPackageNumber, numaNode, 0);
        }

        /**
         * Creates a LogicalProcessor with the given processor, core, package, NUMA node, and processor group numbers.
         *
         * @param processorNumber         the Processor number
         * @param physicalProcessorNumber the core number
         * @param physicalPackageNumber   the package/socket number
         * @param numaNode                the NUMA node number
         * @param processorGroup          the Processor Group number
         */
        public LogicalProcessor(int processorNumber, int physicalProcessorNumber, int physicalPackageNumber,
                int numaNode, int processorGroup) {
            this.processorNumber = processorNumber;
            this.physicalProcessorNumber = physicalProcessorNumber;
            this.physicalPackageNumber = physicalPackageNumber;
            this.numaNode = numaNode;
            this.processorGroup = processorGroup;
        }

        /**
         * The Logical Processor number as seen by the Operating System. Used for assigning process affinity and
         * reporting CPU usage and other statistics.
         *
         * @return the processorNumber
         */
        public int getProcessorNumber() {
            return processorNumber;
        }

        /**
         * The physical processor (core) id number assigned to this logical processor. Hyperthreaded logical processors
         * which share the same physical processor will have the same number.
         *
         * @return the physicalProcessorNumber
         */
        public int getPhysicalProcessorNumber() {
            return physicalProcessorNumber;
        }

        /**
         * The physical package (socket) id number assigned to this logical processor. Multicore CPU packages may have
         * multiple physical processors which share the same number.
         *
         * @return the physicalPackageNumber
         */
        public int getPhysicalPackageNumber() {
            return physicalPackageNumber;
        }

        /**
         * The NUMA node. If the operating system supports Non-Uniform Memory Access this identifies the node number.
         * Set to 0 if the operating system does not support NUMA. Not supported on macOS, OpenBSD or DragonFly BSD, and
         * on NetBSD reported only on x86.
         *
         * @return the NUMA Node number
         */
        public int getNumaNode() {
            return numaNode;
        }

        /**
         * The Processor Group. Only applies to Windows systems with more than 64 logical processors. Set to 0 for other
         * operating systems or Windows systems with 64 or fewer logical processors.
         *
         * @return the processorGroup
         */
        public int getProcessorGroup() {
            return processorGroup;
        }

        @Override
        public String toString() {
            return "LogicalProcessor [processorNumber=" + processorNumber + ", coreNumber=" + physicalProcessorNumber
                    + ", packageNumber=" + physicalPackageNumber + ", numaNode=" + numaNode + ", processorGroup="
                    + processorGroup + "]";
        }
    }

    /**
     * A class representing a Physical Processor (a core) providing per-core statistics that may vary, particularly in
     * hybrid/modular processors.
     */
    @PublicApi
    @Immutable
    class PhysicalProcessor {
        private final int physicalPackageNumber;
        private final int physicalProcessorNumber;
        private final int efficiency;
        private final String idString;

        /**
         * Creates a PhysicalProcessor with the given package and processor numbers.
         *
         * @param physicalPackageNumber   the package/socket number
         * @param physicalProcessorNumber the core number
         */
        public PhysicalProcessor(int physicalPackageNumber, int physicalProcessorNumber) {
            this(physicalPackageNumber, physicalProcessorNumber, 0, "");
        }

        /**
         * Creates a PhysicalProcessor with the given package, processor, efficiency, and ID string.
         *
         * @param physicalPackageNumber   the package/socket number
         * @param physicalProcessorNumber the core number
         * @param efficiency              the efficiency class of this core
         * @param idString                an identifier string for this core
         */
        public PhysicalProcessor(int physicalPackageNumber, int physicalProcessorNumber, int efficiency,
                String idString) {
            this.physicalPackageNumber = physicalPackageNumber;
            this.physicalProcessorNumber = physicalProcessorNumber;
            this.efficiency = efficiency;
            this.idString = idString;
        }

        /**
         * Gets the package id. This is also the physical package number which corresponds to
         * {@link LogicalProcessor#getPhysicalPackageNumber()}.
         *
         * @return the physicalProcessorNumber
         */
        public int getPhysicalPackageNumber() {
            return physicalPackageNumber;
        }

        /**
         * Gets the core id. This is also the physical processor number which corresponds to
         * {@link LogicalProcessor#getPhysicalProcessorNumber()}.
         *
         * @return the physicalProcessorNumber
         */
        public int getPhysicalProcessorNumber() {
            return physicalProcessorNumber;
        }

        /**
         * Gets a platform specific measure of processor performance vs. efficiency, useful for identifying cores in
         * hybrid/System on Chip (SoC) processors such as ARM's big.LITTLE architecture, Apple's M1, and Intel's P-core
         * and E-core hybrid technology. A core with a higher value for the efficiency class has intrinsically greater
         * performance and less efficiency than a core with a lower value for the efficiency class.
         *
         * @return On Windows 10 and higher, returns the {@code EfficiencyClass} value from the
         *         {@code PROCESSOR_RELATIONSHIP} structure.
         *         <p>
         *         On macOS with Apple Silicon, emulates the same relative efficiency class values as Windows.
         *         <p>
         *         On Linux, returns the {@code cpu_capacity} value from sysfs. This is an optional cpu node property
         *         representing CPU capacity expressed in normalized DMIPS/MHz. On Intel hybrid processors, for which
         *         the kernel publishes no capacity, emulates the Windows values: 1 for performance cores and 0 for
         *         efficient cores.
         *         <p>
         *         On OpenBSD, FreeBSD, and Solaris with ARM big.LITTLE processors, emulates the same relative
         *         efficiency class values as Windows.
         *         <p>
         *         For unimplemented operating systems or architectures, returns 0.
         * @see <a href=
         *      "https://docs.microsoft.com/en-us/windows/win32/api/winnt/ns-winnt-processor_relationship">PROCESSOR_RELATIONSHIP</a>
         * @see <a href=
         *      "https://www.kernel.org/doc/Documentation/devicetree/bindings/arm/cpu-capacity.txt">cpu-capacity</a>
         */
        public int getEfficiency() {
            return efficiency;
        }

        /**
         * Gets a platform specific identification string representing this core. This string requires user parsing to
         * obtain meaningful information. As this is an experimental feature, users should not rely on the format.
         *
         * @return On Windows, returns the per-core Processor ID (CPUID).
         *         <p>
         *         On macOS, returns a compatibility string from the IO Registry identifying hybrid cores.
         *         <p>
         *         On Linux, returns the {@code MODALIAS} value for the core's driver.
         *         <p>
         *         On OpenBSD, FreeBSD, and Solaris, returns a per-core CPU identification string.
         *         <p>
         *         For unimplemented operating systems, returns an empty string.
         */
        public String getIdString() {
            return idString;
        }

        @Override
        public String toString() {
            return "PhysicalProcessor [package/core=" + physicalPackageNumber + "/" + physicalProcessorNumber
                    + ", efficiency=" + efficiency + ", idString=" + idString + "]";
        }
    }

    /**
     * A class representing CPU Cache Memory.
     */
    @PublicApi
    @Immutable
    class ProcessorCache {

        /**
         * The type of cache.
         */
        @PublicApi
        public enum Type {
            /** Unified cache (data and instructions). */
            UNIFIED,
            /** Instruction cache. */
            INSTRUCTION,
            /** Data cache. */
            DATA,
            /** Trace cache. */
            TRACE;

            @Override
            public String toString() {
                return name().substring(0, 1) + name().substring(1).toLowerCase(Locale.ROOT);
            }
        }

        private final byte level;
        private final byte associativity;
        private final short lineSize;
        private final int cacheSize;
        private final Type type;

        /**
         * Creates a ProcessorCache with the given parameters.
         *
         * @param level         the cache level (1, 2, 3, or 4)
         * @param associativity the cache associativity
         * @param lineSize      the cache line size in bytes
         * @param cacheSize     the cache size in bytes
         * @param type          the cache type
         */
        public ProcessorCache(byte level, byte associativity, short lineSize, int cacheSize, Type type) {
            this.level = level;
            this.associativity = associativity;
            this.lineSize = lineSize;
            this.cacheSize = cacheSize;
            this.type = type;
        }

        /**
         * Creates a ProcessorCache with the given parameters, casting to appropriate types. A cache size too large for
         * an {@code int} is stored as {@link Integer#MAX_VALUE}.
         *
         * @param level         the cache level (1, 2, 3, or 4)
         * @param associativity the cache associativity
         * @param lineSize      the cache line size in bytes
         * @param cacheSize     the cache size in bytes
         * @param type          the cache type
         */
        public ProcessorCache(int level, int associativity, int lineSize, long cacheSize, Type type) {
            this((byte) level, (byte) associativity, (short) lineSize, (int) Math.min(cacheSize, Integer.MAX_VALUE),
                    type);
        }

        /**
         * The cache level. This member can be 1 (L1), 2 (L2), 3 (L3), or 4 (L4).
         *
         * @return the level
         */
        public byte getLevel() {
            return level;
        }

        /**
         * The cache associativity, as an unsigned byte: read it with {@link Byte#toUnsignedInt(byte)}, as a cache may
         * have more than 127 ways. If this member is {@code 0xFF}, the cache is fully associative, and if it is
         * {@code 0}, the associativity is unknown.
         *
         * @return the associativity
         */
        public byte getAssociativity() {
            return associativity;
        }

        /**
         * The cache line size, in bytes.
         *
         * @return the line size
         */
        public short getLineSize() {
            return lineSize;
        }

        /**
         * The cache size, in bytes.
         *
         * @return the cache size
         */
        public int getCacheSize() {
            return cacheSize;
        }

        /**
         * The cache type.
         *
         * @return the type
         */
        public Type getType() {
            return type;
        }

        @Override
        public String toString() {
            return "ProcessorCache [L" + level + " " + type + ", cacheSize=" + cacheSize + ", "
                    + describeAssociativity() + " associativity, lineSize=" + lineSize + "]";
        }

        private String describeAssociativity() {
            int ways = Byte.toUnsignedInt(associativity);
            if (ways == 0) {
                return "unknown";
            }
            return ways == 0xFF ? "full" : ways + "-way";
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof ProcessorCache)) {
                return false;
            }
            ProcessorCache other = (ProcessorCache) obj;
            return associativity == other.associativity && cacheSize == other.cacheSize && level == other.level
                    && lineSize == other.lineSize && type == other.type;
        }

        @Override
        public int hashCode() {
            return Objects.hash(associativity, cacheSize, level, lineSize, type);
        }
    }

    /**
     * A class encapsulating ghe CPU's identifier strings ,including name, vendor, stepping, model, and family
     * information (also called the signature of a CPU)
     */
    @PublicApi
    @Immutable
    final class ProcessorIdentifier {
        private static final String OSHI_ARCHITECTURE_PROPERTIES = "oshi.architecture.properties";

        // Provided in constructor
        private final String cpuVendor;
        private final String cpuName;
        private final String cpuFamily;
        private final String cpuModel;
        private final String cpuStepping;
        private final String processorID;
        private final String cpuIdentifier;
        private final boolean cpu64bit;
        private final long cpuVendorFreq;
        private final String derivedMicroarchitecture;

        private final Supplier<String> microArchictecture = memoize(this::queryMicroarchitecture);

        /**
         * Creates a ProcessorIdentifier with the given parameters and unknown vendor frequency.
         *
         * @param cpuVendor   the CPU vendor
         * @param cpuName     the CPU name
         * @param cpuFamily   the CPU family
         * @param cpuModel    the CPU model
         * @param cpuStepping the CPU stepping
         * @param processorID the processor ID
         * @param cpu64bit    whether the CPU is 64-bit
         */
        public ProcessorIdentifier(String cpuVendor, String cpuName, String cpuFamily, String cpuModel,
                String cpuStepping, String processorID, boolean cpu64bit) {
            this(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping, processorID, cpu64bit, -1L);
        }

        /**
         * Creates a ProcessorIdentifier with the given parameters.
         *
         * @param cpuVendor   the CPU vendor
         * @param cpuName     the CPU name
         * @param cpuFamily   the CPU family
         * @param cpuModel    the CPU model
         * @param cpuStepping the CPU stepping
         * @param processorID the processor ID
         * @param cpu64bit    whether the CPU is 64-bit
         * @param vendorFreq  the vendor-advertised frequency in Hz, or -1 if unknown
         */
        public ProcessorIdentifier(String cpuVendor, String cpuName, String cpuFamily, String cpuModel,
                String cpuStepping, String processorID, boolean cpu64bit, long vendorFreq) {
            this(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping, processorID, cpu64bit, vendorFreq, null);
        }

        /**
         * Creates a ProcessorIdentifier with the given parameters and a platform-derived microarchitecture.
         *
         * @param cpuVendor         the CPU vendor
         * @param cpuName           the CPU name
         * @param cpuFamily         the CPU family
         * @param cpuModel          the CPU model
         * @param cpuStepping       the CPU stepping
         * @param processorID       the processor ID
         * @param cpu64bit          whether the CPU is 64-bit
         * @param vendorFreq        the vendor-advertised frequency in Hz, or -1 if unknown
         * @param microarchitecture a microarchitecture description derived from the platform, used only when the
         *                          architecture table has no entry for this processor's family, model, and stepping.
         *                          May be null.
         */
        public ProcessorIdentifier(String cpuVendor, String cpuName, String cpuFamily, String cpuModel,
                String cpuStepping, String processorID, boolean cpu64bit, long vendorFreq,
                @Nullable String microarchitecture) {
            this.derivedMicroarchitecture = ParseUtil.getStringValueOrEmpty(microarchitecture);
            this.cpuVendor = cpuVendor.startsWith("0x") ? queryVendorFromImplementer(cpuVendor) : cpuVendor;
            this.cpuName = cpuName;
            this.cpuFamily = cpuFamily;
            this.cpuModel = cpuModel;
            this.cpuStepping = cpuStepping;
            this.processorID = processorID;
            this.cpu64bit = cpu64bit;

            // Build Identifier
            StringBuilder sb = new StringBuilder();
            if (cpuVendor.contentEquals("GenuineIntel")) {
                sb.append(cpu64bit ? "Intel64" : "x86");
            } else {
                sb.append(this.cpuVendor);
            }
            sb.append(" Family ").append(cpuFamily);
            sb.append(" Model ").append(cpuModel);
            sb.append(" Stepping ").append(cpuStepping);
            this.cpuIdentifier = sb.toString();

            if (vendorFreq > 0) {
                this.cpuVendorFreq = vendorFreq;
            } else {
                // Parse Freq from name string
                Pattern pattern = Pattern.compile("@ (.*)$");
                Matcher matcher = pattern.matcher(cpuName);
                if (matcher.find()) {
                    String unit = matcher.group(1);
                    this.cpuVendorFreq = ParseUtil.parseHertz(unit);
                } else {
                    this.cpuVendorFreq = -1L;
                }
            }
        }

        /**
         * Processor vendor.
         *
         * @return vendor string.
         */
        public String getVendor() {
            return cpuVendor;
        }

        /**
         * Name, eg. Intel(R) Core(TM)2 Duo CPU T7300 @ 2.00GHz
         *
         * @return Processor name.
         */
        public String getName() {
            return cpuName;
        }

        /**
         * Gets the family. For non-Intel/AMD processors, returns the comparable value, such as the Architecture.
         *
         * @return the family
         */
        public String getFamily() {
            return cpuFamily;
        }

        /**
         * Gets the model. For non-Intel/AMD processors, returns the comparable value, such as the Partnum.
         *
         * @return the model
         */
        public String getModel() {
            return cpuModel;
        }

        /**
         * Gets the stepping. For non-Intel/AMD processors, returns the comparable value, such as the rnpn composite of
         * Variant and Revision.
         *
         * @return the stepping
         */
        public String getStepping() {
            return cpuStepping;
        }

        /**
         * Gets the Processor ID. This is a hexidecimal string representing an 8-byte value, normally obtained using the
         * CPUID opcode with the EAX register set to 1. The first four bytes are the resulting contents of the EAX
         * register, which is the Processor signature, represented in human-readable form by {@link #getIdentifier()} .
         * The remaining four bytes are the contents of the EDX register, containing feature flags.
         * <p>
         * For processors that do not support the CPUID opcode this field is populated with a comparable hex string. For
         * example, ARM Processors will fill the first 32 bytes with the MIDR. AIX PowerPC Processors will return the
         * machine ID.
         * <p>
         * NOTE: The order of returned bytes is platform and software dependent. Values may be in either Big Endian or
         * Little Endian order.
         * <p>
         * NOTE: If OSHI is unable to determine the ProcessorID from native sources, it will attempt to reconstruct one
         * from available information in the processor identifier.
         *
         * @return A string representing the Processor ID
         */
        public String getProcessorID() {
            return processorID;
        }

        /**
         * Identifier, eg. x86 Family 6 Model 15 Stepping 10. For non-Intel/AMD processors, this string is populated
         * with comparable values.
         *
         * @return Processor identifier.
         */
        public String getIdentifier() {
            return cpuIdentifier;
        }

        /**
         * Is CPU 64bit?
         *
         * @return True if cpu is 64bit.
         */
        public boolean isCpu64bit() {
            return cpu64bit;
        }

        /**
         * Vendor frequency (in Hz), eg. for processor named Intel(R) Core(TM)2 Duo CPU T7300 @ 2.00GHz the vendor
         * frequency is 2000000000.
         * <p>
         * On Linux ARM, where neither {@code /proc/cpuinfo} nor {@code lshw} states one, this is the hardware maximum
         * of the cpufreq policy ({@code cpuinfo_max_freq}). It follows the firmware setting, so an overclocked board
         * reports its overclock.
         *
         * @return Processor frequency or -1 if unknown.
         */
        public long getVendorFreq() {
            return cpuVendorFreq;
        }

        /**
         * Returns the processor's microarchitecture, if known.
         *
         * @return A string containing the microarchitecture if known. {@link Constants#UNKNOWN} otherwise.
         */
        public String getMicroarchitecture() {
            return microArchictecture.get();
        }

        private String queryMicroarchitecture() {
            String arch = null;
            Properties archProps = FileUtil.readPropertiesFromFilename(OSHI_ARCHITECTURE_PROPERTIES);
            // Intel is default, no prefix
            StringBuilder sb = new StringBuilder();
            // AMD and ARM properties have prefix
            String ucVendor = this.cpuVendor.toUpperCase(Locale.ROOT);
            if (ucVendor.contains("AMD")) {
                sb.append("amd.");
            } else if (ucVendor.contains("ARM")) {
                sb.append("arm.");
            } else if (ucVendor.contains("S390")) {
                sb.append("s390.");
            } else if (ucVendor.contains("IBM")) {
                // Directly parse the name to POWER#
                int powerIdx = this.cpuName.indexOf("_POWER");
                if (powerIdx > 0) {
                    arch = this.cpuName.substring(powerIdx + 1);
                }
            } else if (ucVendor.contains("APPLE")) {
                sb.append("apple.");
            }
            // ARM keys are the part number alone, arm.0xd0c, and s390 keys the machine type, s390.3931, with no family
            String prefix = sb.toString();
            boolean modelOnly = "arm.".equals(prefix) || "s390.".equals(prefix);
            if (Util.isBlank(arch) && !modelOnly) {
                // Append family
                sb.append(this.cpuFamily);
                arch = archProps.getProperty(sb.toString());
            }

            if (Util.isBlank(arch)) {
                // Append model
                if (!modelOnly) {
                    sb.append('.');
                }
                sb.append(this.cpuModel);
                arch = archProps.getProperty(sb.toString());
            }

            if (Util.isBlank(arch)) {
                // Append stepping
                sb.append('.').append(this.cpuStepping);
                arch = archProps.getProperty(sb.toString());
            }

            if (Util.isBlank(arch)) {
                // Only after every table lookup has missed: a value the platform derived at runtime, which covers
                // processors released since the table was last updated. A table entry always wins, because it may
                // carry a curated name that a derivation cannot reproduce.
                arch = this.derivedMicroarchitecture;
            }

            return ParseUtil.getStringValueOrUnknown(arch);
        }

        private String queryVendorFromImplementer(String cpuVendor) {
            Properties archProps = FileUtil.readPropertiesFromFilename(OSHI_ARCHITECTURE_PROPERTIES);
            return archProps.getProperty("hw_impl." + cpuVendor, cpuVendor);
        }

        @Override
        public String toString() {
            return getIdentifier();
        }
    }
}
