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
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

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
