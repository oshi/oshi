/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static oshi.software.os.OperatingSystem.ProcessFiltering.ALL_PROCESSES;
import static oshi.software.os.OperatingSystem.ProcessSorting.NO_SORTING;
import static oshi.util.Memoizer.installedAppsExpiration;
import static oshi.util.Memoizer.memoize;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Queue;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.GuardedBy;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.OSDesktopWindow;
import oshi.software.os.OSProcess;
import oshi.software.os.OSSession;
import oshi.software.os.OperatingSystem;
import oshi.util.GlobalConfig;
import oshi.util.UserGroupInfo;
import oshi.util.Util;
import oshi.util.driver.unix.Who;
import oshi.util.driver.unix.Xwininfo;
import oshi.util.tuples.Pair;

/**
 * Common methods for OperatingSystem implementations
 */
public abstract class AbstractOperatingSystem implements OperatingSystem {

    /**
     * Default constructor.
     */
    protected AbstractOperatingSystem() {
    }

    /** Whether to use the 'who' command for session queries. */
    protected static final boolean USE_WHO_COMMAND = GlobalConfig.get(GlobalConfig.OSHI_OS_UNIX_WHOCOMMAND, false);

    private final Supplier<String> manufacturer = memoize(this::queryManufacturer);
    private final Supplier<Pair<String, OSVersionInfo>> familyVersionInfo = memoize(this::queryFamilyVersionInfo);
    private final Supplier<Integer> bitness = memoize(this::queryPlatformBitness);
    private final Supplier<List<ApplicationInfo>> installedApps = memoize(
            () -> Collections.unmodifiableList(queryInstalledApps()), installedAppsExpiration());
    private final Supplier<AvailableUpdates> availableUpdates = memoize(this::queryAvailableUpdates,
            installedAppsExpiration());
    private final Supplier<Long> bootTime = memoize(this::querySystemBootTime);
    private final UptimeFloor uptimeFloor = new UptimeFloor();

    @Override
    public String getManufacturer() {
        return manufacturer.get();
    }

    /**
     * Queries the OS manufacturer.
     *
     * @return the manufacturer string
     */
    protected abstract String queryManufacturer();

    @Override
    public String getFamily() {
        return familyVersionInfo.get().getA();
    }

    @Override
    public OSVersionInfo getVersionInfo() {
        return familyVersionInfo.get().getB();
    }

    /**
     * Queries the OS family and version info.
     *
     * @return a pair of family string and OS version info
     */
    protected abstract Pair<String, OSVersionInfo> queryFamilyVersionInfo();

    @Override
    public int getBitness() {
        return bitness.get();
    }

    private int queryPlatformBitness() {
        if (Util.is64Bit()) {
            return 64;
        }
        // Initialize based on JVM Bitness. Individual OS implementations will test
        // if 32-bit JVM running on 64-bit OS
        int jvmBitness = System.getProperty("os.arch").contains("64") ? 64 : 32;
        return queryBitness(jvmBitness);
    }

    /**
     * Backup OS-specific query to determine bitness if previous checks fail
     *
     * @param jvmBitness The bitness of the JVM
     * @return The operating system bitness
     */
    protected abstract int queryBitness(int jvmBitness);

    /**
     * {@inheritDoc}
     * <p>
     * The boot time is resolved once, on the first call, by {@link #resolveBootTime}, and every later call returns the
     * same value.
     */
    @Override
    public long getSystemBootTime() {
        return bootTime.get();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The uptime comes from {@link #queryUptime()} where the platform has a source of its own, and otherwise from the
     * current time less {@link #getSystemBootTime()}; once that source has answered, a failed read is not replaced by
     * the second form. It never decreases from one call to the next: when the source reads lower than the last value
     * returned, as the second form does when the clock is set back, the uptime continues from that value by the time
     * elapsed since.
     */
    @Override
    public long getSystemUptime() {
        long independentUptime = queryUptime();
        // Computed outside the floor's lock, since resolving the boot time takes the memoizer's lock and then the
        // floor's, and only if the floor would use it, so that a failed read does not fix the boot time needlessly
        long fromBootTime = independentUptime > 0L || !uptimeFloor.needsBootTime() ? 0L : uptimeFromBootTime();
        return uptimeFloor.next(independentUptime, fromBootTime);
    }

    private long uptimeFromBootTime() {
        long boot = getSystemBootTime();
        return boot > 0L ? System.currentTimeMillis() / 1000L - boot : 0L;
    }

    /**
     * Queries the boot time as the operating system reports it.
     * <p>
     * Implementations report what they read, or 0 if they cannot read it, and leave substitutes to
     * {@link #resolveBootTime}: they should not fall back to the current time.
     *
     * @return the boot time in seconds since the epoch, or 0 if it is unavailable
     */
    protected abstract long queryBootTime();

    /**
     * Queries the time since boot from a source that setting the wall clock does not disturb, such as a kernel counter.
     * <p>
     * The default reports none, so that the uptime is computed from the boot time, and a forward clock step that is
     * later corrected leaves it high by the step until the process ends, since it never decreases. A platform that has
     * such a source overrides this, and its value is also the preferred substitute when the boot time cannot be read.
     *
     * @return the time since boot in seconds, or 0 if the platform has no such source or it cannot be read
     */
    protected long queryUptime() {
        return 0L;
    }

    /**
     * Queries the start time of the oldest running process, the last substitute for a boot time that cannot be read.
     * <p>
     * The default reads every process. A start time within the last second is skipped: it is what an implementation
     * reports when it cannot read one, and no running system booted that recently. A platform whose process start times
     * are themselves derived from the boot time overrides this to return 0.
     *
     * @return the start time in seconds since the epoch, or 0 if none is known
     */
    protected long queryOldestProcessStartTime() {
        long cutoff = System.currentTimeMillis() - 1000L;
        long oldest = Long.MAX_VALUE;
        for (OSProcess p : queryAllProcesses()) {
            long start = p.getStartTime();
            if (start > 0L && start < cutoff && start < oldest) {
                oldest = start;
            }
        }
        return oldest == Long.MAX_VALUE ? 0L : oldest / 1000L;
    }

    /**
     * Computes the uptime from a boot time that the kernel moves whenever the clock is set, as macOS and the BSDs do
     * with {@code kern.boottime}, so that the difference is the kernel's own uptime.
     *
     * @param kernelBootTime the boot time just read from the kernel, in seconds since the epoch, or 0
     * @return the time since boot in seconds, or 0 if the boot time is not after the epoch or is in the future
     */
    protected static long uptimeFromKernelBootTime(long kernelBootTime) {
        long now = System.currentTimeMillis() / 1000L;
        return kernelBootTime > 0L && kernelBootTime <= now ? now - kernelBootTime : 0L;
    }

    private long querySystemBootTime() {
        long uptime = queryUptime();
        // Sampled with the uptime, before a boot time lookup that may be slow, so that now less uptime is not late
        long now = System.currentTimeMillis() / 1000L;
        if (uptime > 0L) {
            // Anchor the floor with this reading, so that a failed read that follows continues from it
            uptimeFloor.next(uptime, 0L);
        }
        return resolveBootTime(queryBootTime(), uptime, this::queryOldestProcessStartTime, now);
    }

    /**
     * Chooses a boot time from the sources available, in decreasing order of quality.
     * <p>
     * A reported boot time is used if it is after the epoch and not in the future. Failing that, the current time less
     * an independent uptime, then the start of the oldest process, and finally 0, meaning unknown. The current time
     * alone is never used, since it is certainly wrong.
     *
     * @param reportedBootTime the boot time the operating system reports, in seconds since the epoch, or 0
     * @param uptime           the time since boot from an independent source, in seconds, or 0
     * @param oldestProcess    supplies the start time of the oldest process in seconds since the epoch, or 0; only
     *                         called if neither of the others is usable
     * @param now              the current time in seconds since the epoch
     * @return the boot time in seconds since the epoch, or 0 if it cannot be determined
     */
    protected static long resolveBootTime(long reportedBootTime, long uptime, LongSupplier oldestProcess, long now) {
        if (reportedBootTime > 0L && reportedBootTime <= now) {
            return reportedBootTime;
        }
        if (uptime > 0L && uptime < now) {
            return now - uptime;
        }
        long oldest = oldestProcess.getAsLong();
        return oldest > 0L && oldest <= now ? oldest : 0L;
    }

    /**
     * Keeps an uptime from decreasing. It holds the last value it returned, anchored to {@link System#nanoTime()}, and
     * never returns less than that value plus the time elapsed since. As the elapsed time never runs ahead of real
     * time, this floor never exceeds the true uptime.
     */
    @ThreadSafe
    static final class UptimeFloor {

        private static final long NANOS_PER_SECOND = 1_000_000_000L;

        // The uptime at the anchor, in nanoseconds, or 0 before any value is known: an anchored uptime is always at
        // least one second. The field keeps its default value until the first anchor, so that the class needs no
        // initializer for another thread to see
        @GuardedBy("this")
        private long anchorUptimeNanos;
        @GuardedBy("this")
        private long anchorTicks;
        // Whether the independent source has ever answered
        @GuardedBy("this")
        private boolean independent;

        /**
         * Whether the next failed read would use the boot-time form, because the independent source has not yet
         * answered. A caller may skip computing that form otherwise; the choice itself is still made by
         * {@link #next(long, long)}.
         *
         * @return {@code true} until the independent source has answered once
         */
        synchronized boolean needsBootTime() {
            return !independent;
        }

        /**
         * Returns the uptime to report. The choice of source, the tick and the update all happen inside the lock, so
         * that concurrent callers are served in order, and nothing outside this class is called while it is held.
         *
         * @param independentUptime the uptime the platform's independent source gives now, in seconds, or 0 or less if
         *                          it has none or the read failed
         * @param fromBootTime      the uptime computed from the boot time, in seconds, or 0; used only until the
         *                          independent source has answered once, after which a failed read continues the floor,
         *                          so that a clock set forward since cannot raise it
         * @return the uptime in seconds, or 0 if none is known
         */
        synchronized long next(long independentUptime, long fromBootTime) {
            return nextAt(independentUptime, fromBootTime, System.nanoTime());
        }

        /**
         * Returns the uptime to report at a given tick.
         *
         * @param independentUptime as for {@link #next(long, long)}
         * @param fromBootTime      as for {@link #next(long, long)}
         * @param ticks             the current {@link System#nanoTime()}
         * @return the uptime in seconds, or 0 if none is known
         */
        synchronized long nextAt(long independentUptime, long fromBootTime, long ticks) {
            long uptime = independentUptime;
            if (uptime > 0L) {
                independent = true;
            } else if (!independent) {
                uptime = fromBootTime;
            }
            long floorNanos = anchorUptimeNanos == 0L ? -1L : anchorUptimeNanos + Math.max(0L, ticks - anchorTicks);
            if (uptime > 0L && uptime * NANOS_PER_SECOND >= floorNanos) {
                anchorUptimeNanos = uptime * NANOS_PER_SECOND;
                anchorTicks = ticks;
                return uptime;
            }
            return floorNanos < 0L ? 0L : floorNanos / NANOS_PER_SECOND;
        }
    }

    @Override
    public List<OSProcess> getProcesses(@Nullable Predicate<OSProcess> filter, @Nullable Comparator<OSProcess> sort,
            int limit) {
        return queryAllProcesses().stream().filter(filter == null ? ALL_PROCESSES : filter)
                .sorted(sort == null ? NO_SORTING : sort).limit(limit > 0 ? limit : Long.MAX_VALUE)
                .collect(Collectors.toList());
    }

    /**
     * Queries all processes on the system.
     *
     * @return a list of all OS processes
     */
    protected abstract List<OSProcess> queryAllProcesses();

    @Override
    public List<OSProcess> getChildProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
            @Nullable Comparator<OSProcess> sort, int limit) {
        return startedAfterParent(queryChildProcesses(parentPid), parentPid, filter, sort, limit);
    }

    /**
     * Queries the children of a process. The default enumerates every process with {@link #queryAllProcesses()} and
     * keeps the parent and its children; a platform with a cheaper source of parent process IDs overrides it.
     *
     * @param parentPid the parent process ID
     * @return a list of child processes (including the parent itself)
     */
    protected List<OSProcess> queryChildProcesses(int parentPid) {
        return queryProcessTree(parentPid, false);
    }

    @Override
    public List<OSProcess> getDescendantProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
            @Nullable Comparator<OSProcess> sort, int limit) {
        return startedAfterParent(queryDescendantProcesses(parentPid), parentPid, filter, sort, limit);
    }

    /**
     * Selects the processes in a list returned by {@link #queryChildProcesses(int)} or
     * {@link #queryDescendantProcesses(int)} that started after the parent, which that list also holds. A process
     * started before the parent names a parent ID that was later reused, as Windows does not reparent an orphan, so it
     * is not that process's child.
     *
     * @param procs     the processes and their parent
     * @param parentPid the parent process ID
     * @param filter    an optional filter, as for {@link #getChildProcesses(int, Predicate, Comparator, int)}
     * @param sort      an optional sort
     * @param limit     the maximum number to return, or 0 for all
     * @return the selected processes, without the parent
     */
    private static List<OSProcess> startedAfterParent(List<OSProcess> procs, int parentPid,
            @Nullable Predicate<OSProcess> filter, @Nullable Comparator<OSProcess> sort, int limit) {
        long parentStartTime = procs.stream().filter(p -> p.getProcessID() == parentPid).findAny()
                .map(OSProcess::getStartTime).orElse(0L);
        return procs.stream().filter(filter == null ? ALL_PROCESSES : filter)
                .filter(p -> p.getProcessID() != parentPid && p.getStartTime() >= parentStartTime)
                .sorted(sort == null ? NO_SORTING : sort).limit(limit > 0 ? limit : Long.MAX_VALUE)
                .collect(Collectors.toList());
    }

    /**
     * Queries the descendants of a process. The default enumerates every process with {@link #queryAllProcesses()} and
     * keeps the parent and its descendants; a platform with a cheaper source of parent process IDs overrides it.
     *
     * @param parentPid the parent process ID
     * @return a list of descendant processes (including the parent itself)
     */
    protected List<OSProcess> queryDescendantProcesses(int parentPid) {
        return queryProcessTree(parentPid, true);
    }

    private List<OSProcess> queryProcessTree(int parentPid, boolean allDescendants) {
        List<OSProcess> allProcs = queryAllProcesses();
        Set<Integer> treePids = getChildrenOrDescendants(allProcs, parentPid, allDescendants);
        return allProcs.stream().filter(p -> treePids.contains(p.getProcessID())).collect(Collectors.toList());
    }

    /**
     * Utility method for subclasses to take a full process list as input and return the children or descendants of a
     * particular process. The process itself is also returned to more efficiently extract its start time for filtering
     *
     * @param allProcs       A collection of all processes
     * @param parentPid      The process ID whose children or descendants to return
     * @param allDescendants If false, only gets immediate children of this process. If true, gets all descendants.
     * @return Set of children or descendants of parentPid
     */
    protected static Set<Integer> getChildrenOrDescendants(Collection<OSProcess> allProcs, int parentPid,
            boolean allDescendants) {
        Map<Integer, Integer> parentPidMap = allProcs.stream()
                .collect(Collectors.toMap(OSProcess::getProcessID, OSProcess::getParentProcessID));
        return getChildrenOrDescendants(parentPidMap, parentPid, allDescendants);
    }

    /**
     * Utility method for subclasses to take a map of pid to parent as input and return the children or descendants of a
     * particular process.
     *
     * @param parentPidMap   a map of all processes with processID as key and parentProcessID as value
     * @param parentPid      The process ID whose children or descendants to return
     * @param allDescendants If false, only gets immediate children of this process. If true, gets all descendants.
     * @return Set of children or descendants of parentPid, including the parent
     */
    protected static Set<Integer> getChildrenOrDescendants(Map<Integer, Integer> parentPidMap, int parentPid,
            boolean allDescendants) {
        // Index each parent's children once, rather than scanning every process for each member of the tree
        Map<Integer, List<Integer>> childrenMap = new HashMap<>();
        for (Entry<Integer, Integer> entry : parentPidMap.entrySet()) {
            // A process that names itself as its parent, as the idle process does on some platforms, is no child
            if (!entry.getKey().equals(entry.getValue())) {
                childrenMap.computeIfAbsent(entry.getValue(), k -> new ArrayList<>()).add(entry.getKey());
            }
        }
        // Set to hold results
        Set<Integer> descendantPids = new HashSet<>();
        descendantPids.add(parentPid);
        // Queue for BFS algorithm
        Queue<Integer> queue = new ArrayDeque<>();
        queue.add(parentPid);
        // Add children, repeating if recursive
        do {
            for (int pid : childrenMap.getOrDefault(queue.poll(), Collections.emptyList())) {
                if (descendantPids.add(pid)) {
                    queue.add(pid);
                }
            }
        } while (allDescendants && !queue.isEmpty());
        return descendantPids;
    }

    @Override
    public boolean isElevated() {
        return UserGroupInfo.isElevated();
    }

    @Override
    public List<OSSession> getSessions() {
        return Who.queryWho();
    }

    @Override
    public List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
        // Default X11 implementation for Unix-like operating systems.
        // Overridden on Windows and macOS
        return Xwininfo.queryXWindows(visibleOnly);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(getManufacturer()).append(' ').append(getFamily()).append(' ').append(getVersionInfo());
        return sb.toString();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The list is read through {@link #queryInstalledApps()} and cached briefly, since listing packages is slow. Every
     * caller shares the cached list, so it is unmodifiable.
     */
    @Override
    public final List<ApplicationInfo> getInstalledApplications() {
        return installedApps.get();
    }

    /**
     * Queries the installed applications from this operating system's package manager or application registry.
     * {@link #getInstalledApplications()} caches the result.
     *
     * @return the installed applications, or an empty list if this operating system does not support listing them
     */
    protected List<ApplicationInfo> queryInstalledApps() {
        return Collections.emptyList();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The result is cached for the same period as {@link #getInstalledApplications()}, one minute.
     */
    @Override
    public final AvailableUpdates getAvailableUpdates() {
        return availableUpdates.get();
    }

    /**
     * Queries the updates available from this operating system's package manager, reading only what the system has
     * already fetched. {@link #getAvailableUpdates()} caches the result.
     *
     * @return the available updates, or {@link AvailableUpdates#NONE} if this operating system does not support listing
     *         them
     */
    protected AvailableUpdates queryAvailableUpdates() {
        return AvailableUpdates.NONE;
    }
}
