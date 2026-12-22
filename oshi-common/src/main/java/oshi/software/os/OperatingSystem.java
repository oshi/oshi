/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.PublicApi;
import oshi.annotation.concurrent.Immutable;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.OSProcess.State;
import oshi.util.Constants;
import oshi.util.Util;

/**
 * An operating system (OS) is the software on a computer that manages the way different programs use its hardware, and
 * regulates the ways that a user controls the computer.
 * <p>
 * <b>Docker/container note:</b> OSHI reports the <em>host</em> operating system information, not the container's. In
 * containerized environments, values such as the OS version and process list reflect the host system.
 * <p>
 * Considered thread safe, but see remarks for the {@link #getSessions()} method.
 */
@PublicApi
@ThreadSafe
public interface OperatingSystem {

    /**
     * Constants which may be used to filter Process lists in {@link #getProcesses(Predicate, Comparator, int)},
     * {@link #getChildProcesses(int, Predicate, Comparator, int)}, and
     * {@link #getDescendantProcesses(int, Predicate, Comparator, int)}.
     */
    @PublicApi
    final class ProcessFiltering {
        private ProcessFiltering() {
        }

        /**
         * No filtering.
         */
        public static final Predicate<OSProcess> ALL_PROCESSES = p -> true;
        /**
         * Exclude processes with {@link State#INVALID} process state.
         */
        public static final Predicate<OSProcess> VALID_PROCESS = p -> !p.getState().equals(State.INVALID);
        /**
         * Exclude child processes. Only include processes which are their own parent.
         */
        public static final Predicate<OSProcess> NO_PARENT = p -> p.getParentProcessID() == p.getProcessID();
        /**
         * Only incude 64-bit processes.
         */
        public static final Predicate<OSProcess> BITNESS_64 = p -> p.getBitness() == 64;
        /**
         * Only include 32-bit processes.
         */
        public static final Predicate<OSProcess> BITNESS_32 = p -> p.getBitness() == 32;
    }

    /**
     * Constants which may be used to sort Process lists in {@link #getProcesses(Predicate, Comparator, int)},
     * {@link #getChildProcesses(int, Predicate, Comparator, int)}, and
     * {@link #getDescendantProcesses(int, Predicate, Comparator, int)}.
     */
    @PublicApi
    final class ProcessSorting {
        private ProcessSorting() {
        }

        /**
         * No sorting
         */
        public static final Comparator<OSProcess> NO_SORTING = ProcessSorting::noSorting;

        // a no-op comparator is expected to ignore both arguments
        @SuppressWarnings("UnusedVariable")
        private static int noSorting(OSProcess p1, OSProcess p2) {
            return 0;
        }

        /**
         * Sort by decreasing cumulative CPU percentage
         */
        public static final Comparator<OSProcess> CPU_DESC = Comparator
                .comparingDouble(OSProcess::getProcessCpuLoadCumulative).reversed();
        /**
         * Sort by decreasing Resident Set Size (RSS)
         */
        public static final Comparator<OSProcess> RSS_DESC = Comparator.comparingLong(OSProcess::getResidentMemory)
                .reversed();

        /**
         * Sort by decreasing private resident memory size
         */
        public static final Comparator<OSProcess> PRIVATE_RSS_DESC = Comparator
                .comparingLong(OSProcess::getPrivateResidentMemory).reversed();
        /**
         * Sort by up time, newest processes first
         */
        public static final Comparator<OSProcess> UPTIME_ASC = Comparator.comparingLong(OSProcess::getUpTime);
        /**
         * Sort by up time, oldest processes first
         */
        public static final Comparator<OSProcess> UPTIME_DESC = UPTIME_ASC.reversed();
        /**
         * Sort by Process Id
         */
        public static final Comparator<OSProcess> PID_ASC = Comparator.comparingInt(OSProcess::getProcessID);
        /**
         * Sort by Parent Process Id
         */
        public static final Comparator<OSProcess> PARENTPID_ASC = Comparator
                .comparingInt(OSProcess::getParentProcessID);
        /**
         * Sort by Process Name (case insensitive)
         */
        public static final Comparator<OSProcess> NAME_ASC = Comparator.comparing(OSProcess::getName,
                String.CASE_INSENSITIVE_ORDER);
    }

    /**
     * Get the Operating System family.
     *
     * @return the family
     */
    String getFamily();

    /**
     * Get the Operating System manufacturer.
     *
     * @return the manufacturer
     */
    String getManufacturer();

    /**
     * Get Operating System version information.
     *
     * @return version information
     */
    OSVersionInfo getVersionInfo();

    /**
     * Instantiates a {@link oshi.software.os.FileSystem} object.
     *
     * @return A {@link oshi.software.os.FileSystem} object.
     */
    FileSystem getFileSystem();

    /**
     * Instantiates a {@link oshi.software.os.InternetProtocolStats} object.
     *
     * @return a {@link oshi.software.os.InternetProtocolStats} object.
     */
    InternetProtocolStats getInternetProtocolStats();

    /**
     * Gets currently running processes. No order is guaranteed.
     *
     * @return A list of {@link oshi.software.os.OSProcess} objects for the specified number (or all) of currently
     *         running processes. The list may contain processes with a state of {@link OSProcess.State#INVALID} if a
     *         process terminates during iteration.
     */
    default List<OSProcess> getProcesses() {
        return getProcesses(null, null, 0);
    }

    /**
     * Gets currently running processes, optionally filtering, sorting, and limited to the top "N".
     * <p>
     * Example: get the top 10 processes by CPU usage:
     *
     * <pre>{@code
     * List<OSProcess> topCpu = os.getProcesses(ProcessFiltering.VALID_PROCESS, ProcessSorting.CPU_DESC, 10);
     * }</pre>
     *
     * @param filter An optional {@link Predicate} limiting the results to the specified filter. Some common predicates
     *               are available in {@link ProcessFiltering}. May be {@code null} for no filtering.
     * @param sort   An optional {@link Comparator} specifying the sorting order. Some common comparators are available
     *               in {@link ProcessSorting}. May be {@code null} for no sorting.
     * @param limit  Max number of results to return, or 0 to return all results
     * @return A list of {@link OSProcess} objects, optionally filtered, sorted, and limited to the specified number.
     *         <p>
     *         The list may contain processes with a state of {@link OSProcess.State#INVALID} if a process terminates
     *         during iteration.
     */
    List<OSProcess> getProcesses(@Nullable Predicate<OSProcess> filter, @Nullable Comparator<OSProcess> sort,
            int limit);

    /**
     * Gets information on a {@link Collection} of currently running processes. This has potentially improved
     * performance vs. iterating individual processes.
     *
     * @param pids A collection of process IDs
     * @return A list of {@link oshi.software.os.OSProcess} objects for the specified process ids if it is running
     */
    default List<OSProcess> getProcesses(Collection<Integer> pids) {
        return pids.stream().map(this::getProcess).filter(Objects::nonNull).filter(ProcessFiltering.VALID_PROCESS)
                .collect(Collectors.toList());
    }

    /**
     * Gets information on a currently running process
     *
     * @param pid A process ID
     * @return An {@link oshi.software.os.OSProcess} object for the specified process id if it is running; null
     *         otherwise
     */
    @Nullable
    OSProcess getProcess(int pid);

    /**
     * Gets currently running child processes of provided parent PID, optionally filtering, sorting, and limited to the
     * top "N".
     *
     * @param parentPid The Process ID whose children to list.
     * @param filter    An optional {@link Predicate} limiting the results to the specified filter. Some common
     *                  predicates are available in {@link ProcessSorting}. May be {@code null} for no filtering.
     * @param sort      An optional {@link Comparator} specifying the sorting order. Some common comparators are
     *                  available in {@link ProcessSorting}. May be {@code null} for no sorting.
     * @param limit     Max number of results to return, or 0 to return all results
     * @return A list of {@link oshi.software.os.OSProcess} objects representing the currently running child processes
     *         of the provided PID, optionally filtered, sorted, and limited to the specified number.
     *         <p>
     *         The list may contain processes with a state of {@link OSProcess.State#INVALID} if a process terminates
     *         during iteration.
     */
    List<OSProcess> getChildProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
            @Nullable Comparator<OSProcess> sort, int limit);

    /**
     * Gets currently running processes of provided parent PID's descendants, including their children, the children's
     * children, etc., optionally filtering, sorting, and limited to the top "N".
     *
     * @param parentPid The Process ID whose children to list.
     * @param filter    An optional {@link Predicate} limiting the results to the specified filter. Some common
     *                  predicates are available in {@link ProcessSorting}. May be {@code null} for no filtering.
     * @param sort      An optional {@link Comparator} specifying the sorting order. Some common comparators are
     *                  available in {@link ProcessSorting}. May be {@code null} for no sorting.
     * @param limit     Max number of results to return, or 0 to return all results
     * @return A list of {@link oshi.software.os.OSProcess} objects representing the currently running descendant
     *         processes of the provided PID, optionally filtered, sorted, and limited to the specified number.
     *         <p>
     *         The list may contain processes with a state of {@link OSProcess.State#INVALID} if a process terminates
     *         during iteration.
     */
    List<OSProcess> getDescendantProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
            @Nullable Comparator<OSProcess> sort, int limit);

    /**
     * Gets the current process ID (PID).
     *
     * @return the Process ID of the current process if known, 0 otherwise.
     */
    int getProcessId();

    /**
     * Gets the current process.
     * <p>
     * Unlike {@link #getProcess(int)}, this never returns null: the current process exists by definition, so a failed
     * lookup is a failed read — a truncated native process list, a denied {@code /proc} entry, a race with the query —
     * rather than a missing process. When the platform query cannot produce it, a stand-in is returned reporting the
     * current process ID and a {@link OSProcess.State#RUNNING} state, with the unknown/zero/empty defaults elsewhere.
     * The same stand-in is returned without a query when {@link #getProcessId()} cannot determine the process ID.
     *
     * @return the current process, never null
     */
    default OSProcess getCurrentProcess() {
        int pid = getProcessId();
        // An unknown PID is 0, which on most platforms names a real kernel or idle process that is not this one
        OSProcess proc = pid > 0 ? getProcess(pid) : null;
        return proc == null ? new CurrentProcessStub(pid) : proc;
    }

    /**
     * Get the number of processes currently running
     *
     * @return The number of processes running
     */
    int getProcessCount();

    /**
     * Makes a best effort to get the current thread ID (TID). May not be useful in a multithreaded environment. The
     * thread ID returned may have been short lived and no longer exist.
     * <p>
     * Thread IDs on macOS are not correlated with any other Operating System output.
     *
     * @return the Thread ID of the current thread if known, 0 otherwise.
     */
    int getThreadId();

    /**
     * Makes a best effort to get the current thread. May not be useful in a multithreaded environment. The thread
     * returned may have been short lived and no longer exist.
     * <p>
     * On macOS, returns the oldest thread in the calling process.
     *
     * @return the current thread if known; an invalid thread otherwise.
     */
    OSThread getCurrentThread();

    /**
     * Get the number of threads currently running
     *
     * @return The number of threads running
     */
    int getThreadCount();

    /**
     * Gets the bitness (32 or 64) of the operating system.
     *
     * @return The number of bits supported by the operating system.
     */
    int getBitness();

    /**
     * Get the System up time (time since boot).
     * <p>
     * Time the system spent asleep or hibernating is counted, except where the platform's own uptime source leaves it
     * out. The value never decreases from one call to the next, even if the system clock is set back.
     *
     * @return Number of seconds since boot, or 0 if the boot time cannot be determined.
     */
    long getSystemUptime();

    /**
     * Get Unix time of boot.
     * <p>
     * The boot time is determined on the first call, and later calls return the same value. Where the operating system
     * does not report it, it is derived from the uptime, or from the start of the oldest running process.
     *
     * @return The approximate time at which the system booted, in seconds since the Unix epoch, or 0 if it cannot be
     *         determined.
     */
    long getSystemBootTime();

    /**
     * Determine whether the current process has elevated permissions such as sudo / Administrator
     *
     * @return True if this process has elevated permissions
     */
    default boolean isElevated() {
        return false;
    }

    /**
     * Instantiates a {@link oshi.software.os.NetworkParams} object.
     *
     * @return A {@link oshi.software.os.NetworkParams} object.
     */
    NetworkParams getNetworkParams();

    /**
     * Gets the all services on the system. The definition of what is a service is platform-dependent.
     *
     * @return An array of {@link OSService} objects
     */
    default List<OSService> getServices() {
        return new ArrayList<>();
    }

    /**
     * Gets currently logged in users.
     * <p>
     * On macOS, Linux, and Unix systems, the default implementation uses native code (see {@code man getutxent}) that
     * is not thread safe. OSHI's use of this code is synchronized and may be used in a multi-threaded environment
     * without introducing any additional conflicts. Users should note, however, that other operating system code may
     * access the same native code.
     * <p>
     * The {@code Who#queryWho()} method produces similar output parsing the output of the Posix-standard {@code who}
     * command, and may internally employ reentrant code on some platforms. Users may opt to use this command-line
     * variant by default using the {@code oshi.os.unix.whocommand} configuration property.
     *
     * @return A list of {@link oshi.software.os.OSSession} objects representing logged-in users
     */
    default List<OSSession> getSessions() {
        return Collections.emptyList();
    }

    /**
     * Gets windows on the operating system's GUI desktop.
     * <p>
     * On Unix-like systems, reports X11 windows only, which may be limited to the current display and will not report
     * windows used by other window managers.
     * <p>
     * While not a guarantee, a best effort is made to return windows in foreground-to-background order. This ordering
     * may be used along with {@link OSDesktopWindow#getOrder()} to (probably) determine the frontmost window.
     *
     * @param visibleOnly Whether to restrict the list to only windows visible to the user.
     *                    <p>
     *                    This is a best effort attempt at a reasonable definition of visibility. Visible windows may be
     *                    completely transparent.
     * @return A list of {@link oshi.software.os.OSDesktopWindow} objects representing the desktop windows.
     */
    default List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
        return Collections.emptyList();
    }

    /**
     * Retrieves a list of installed applications on the system.
     * <p>
     * This method is implemented per OS. If the OS does not support this feature, it returns an empty list.
     *
     * @return A list of installed applications or an empty list if unsupported.
     */
    default List<ApplicationInfo> getInstalledApplications() {
        return Collections.emptyList();
    }

    /**
     * Retrieves the updates to installed applications that the operating system's package manager knows are available.
     * This is a companion to {@link #getInstalledApplications()}: each update comes from the same package manager, and
     * its {@link SoftwareUpdate#getName()} matches {@link ApplicationInfo#getName()}. Applications that package manager
     * did not install, such as Flatpak or Snap packages or software installed by hand, are not covered.
     * <p>
     * This is a best-effort report of what the system already knows, not a fresh check. OSHI never contacts a
     * repository or refreshes a package index. It reports what the system learned the last time its package index was
     * refreshed, as {@link AvailableUpdates#getLastChecked()} reports, so the list can be out of date, and how out of
     * date depends on the system. Keeping the index current is left to the system, through its own scheduled refresh or
     * a command such as {@code apt-get update} or {@code dnf makecache}.
     * <p>
     * An empty list does not prove the system is up to date. It is also what is returned when the index has never been
     * refreshed, when the package manager cannot be run or its output is not recognized, and where this method is not
     * supported. Where the package manager reports that its query failed, the last-checked time is {@code 0} as well,
     * so check {@link AvailableUpdates#getLastChecked()} before relying on an empty list.
     * <p>
     * Supported on Linux, with apt (Debian, Ubuntu), dnf (Fedora, RHEL and derivatives), zypper (openSUSE, SLES), apk
     * (Alpine) and pacman (Arch); on FreeBSD and DragonFly BSD, with {@code pkg}; on NetBSD, with pkgin, when it is
     * installed, and otherwise none; and on Solaris and illumos, with the Image Packaging System. Security updates are
     * identified with apt, from the {@code -security} suite of the update; with dnf, from the repository's advisories;
     * and with {@code pkg} and pkgin, as an update from a version the system's vulnerability list marks vulnerable to
     * one it does not. The classification is only as good as that metadata, and it is
     * {@link SoftwareUpdate.Classification#UNKNOWN} with the other package managers, without a vulnerability list, or
     * if dnf's security query fails. As a non-root user, dnf 4 keeps a small cache of its own under {@code /var/tmp}.
     * <p>
     * On Windows, the installed applications come from the registry, which no package manager covers, and the closest,
     * {@code winget}, cannot be queried without the network, so no updates are reported. Run
     * {@code winget upgrade --source winget} to list them. macOS, OpenBSD and AIX report no updates.
     * <p>
     * OSHI's implementations cache the result for one minute, as they do {@link #getInstalledApplications()}, so a
     * refresh or an upgrade made within that time may not show until the cached result expires.
     *
     * @return the available updates, with no updates and a last-checked time of {@code 0} if unsupported or if no
     *         supported package manager is found
     */
    default AvailableUpdates getAvailableUpdates() {
        return AvailableUpdates.NONE;
    }

    /**
     * Retrieves cgroup information for the current process.
     * <p>
     * On Linux, this returns detailed cgroup resource limits and usage metrics. On non-Linux platforms, this returns a
     * no-op instance where {@link CgroupInfo#isContainerized()} returns {@code false}.
     *
     * @return A {@link CgroupInfo} object representing cgroup information.
     */
    default CgroupInfo getCgroupInfo() {
        return new CgroupInfo() {
        };
    }

    /**
     * A class representing the Operating System version details.
     */
    @PublicApi
    @Immutable
    class OSVersionInfo {
        private final @Nullable String version;
        private final @Nullable String codeName;
        private final @Nullable String buildNumber;
        private final String versionStr;

        /**
         * Creates an OSVersionInfo.
         *
         * @param version     the version string, or {@code null} if not available
         * @param codeName    the code name, or {@code null} if the platform has none
         * @param buildNumber the build number, or {@code null} if not available
         */
        public OSVersionInfo(@Nullable String version, @Nullable String codeName, @Nullable String buildNumber) {
            this.version = version;
            this.codeName = codeName;
            this.buildNumber = buildNumber;

            // Read the fields rather than the getters: this class is not final, and an override that consulted
            // subclass state would see it uninitialized here.
            StringBuilder sb = new StringBuilder(version != null ? version : Constants.UNKNOWN);
            if (!Util.isBlank(codeName)) {
                sb.append(" (").append(codeName).append(')');
            }
            if (!Util.isBlank(buildNumber)) {
                sb.append(" build ").append(buildNumber);
            }
            this.versionStr = sb.toString();
        }

        /**
         * Gets the operating system version.
         *
         * @return The version, if any. May be {@code null}.
         */
        public @Nullable String getVersion() {
            return version;
        }

        /**
         * Gets the operating system codename.
         *
         * @return The code name, if any. May be {@code null}.
         */
        public @Nullable String getCodeName() {
            return codeName;
        }

        /**
         * Gets the operating system build number.
         *
         * @return The build number, if any. May be {@code null}.
         */
        public @Nullable String getBuildNumber() {
            return buildNumber;
        }

        @Override
        public String toString() {
            return this.versionStr;
        }
    }
}
