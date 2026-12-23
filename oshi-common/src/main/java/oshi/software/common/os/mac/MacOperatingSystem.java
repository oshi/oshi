/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import static oshi.software.os.OSService.State.RUNNING;
import static oshi.software.os.OSService.State.STOPPED;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.AbstractOperatingSystem;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.OSProcess;
import oshi.software.os.OSService;
import oshi.software.os.OSSession;
import oshi.software.os.OSThread;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;
import oshi.util.Util;
import oshi.util.tuples.Pair;

/**
 * macOS, previously Mac OS X and later OS X) is a series of proprietary graphical operating systems developed and
 * marketed by Apple Inc. since 2001. It is the primary operating system for Apple's Mac computers.
 */
@ThreadSafe
public abstract class MacOperatingSystem extends AbstractOperatingSystem {

    private static final Logger LOG = LoggerFactory.getLogger(MacOperatingSystem.class);

    /** Configuration key for macOS version properties file. */
    public static final String MACOS_VERSIONS_PROPERTIES = "oshi.macos.versions.properties";

    private static final String SYSTEM_LIBRARY_LAUNCH_AGENTS = "/System/Library/LaunchAgents";
    private static final String SYSTEM_LIBRARY_LAUNCH_DAEMONS = "/System/Library/LaunchDaemons";
    private static final String LIBRARY_LAUNCH_AGENTS = "/Library/LaunchAgents";
    private static final String LIBRARY_LAUNCH_DAEMONS = "/Library/LaunchDaemons";

    // proc_listpids types: every process, and the children of the process named by its typeinfo argument
    private static final int PROC_ALL_PIDS = 1;
    private static final int PROC_PPID_ONLY = 6;

    // The kernel walks its whole process list for each listing of children, so a tree of more than a few dozen
    // processes is cheaper to find by listing every process once, as the default does
    private static final int MAX_CHILD_LISTINGS = 64;

    // CHECKSTYLE:OFF VisibilityModifier - protected final, set by the constructor and read by both backends
    /** macOS version string. */
    protected final String osXVersion;
    /** Major version number. */
    protected final int major;
    /** Minor version number. */
    protected final int minor;
    // CHECKSTYLE:ON VisibilityModifier

    /**
     * Creates a MacOperatingSystem.
     */
    protected MacOperatingSystem() {
        String version = System.getProperty("os.version");
        int verMajor = ParseUtil.getFirstIntValue(version);
        int verMinor = ParseUtil.getNthIntValue(version, 2);
        // Big Sur (11.x) may return 10.16
        if (verMajor == 10 && verMinor > 15) {
            String swVers = ExecutingCommand.getFirstAnswer("sw_vers -productVersion");
            version = resolveVersion(version, swVers);
            verMajor = ParseUtil.getFirstIntValue(version);
            verMinor = ParseUtil.getNthIntValue(version, 2);
        }
        this.osXVersion = version;
        this.major = verMajor;
        this.minor = verMinor;
    }

    /**
     * Lists process IDs with {@code proc_listpids}.
     *
     * @param type     the kind of listing, a {@code PROC_*} constant
     * @param typeinfo the argument that kind of listing takes, or 0 if it takes none
     * @return the process IDs listed, empty if the call fails
     */
    protected abstract int[] queryPids(int type, int typeinfo);

    @Override
    public List<OSProcess> queryAllProcesses() {
        return queryProcesses(Arrays.stream(queryPids(PROC_ALL_PIDS, 0)));
    }

    @Override
    public int getProcessCount() {
        return queryPids(PROC_ALL_PIDS, 0).length;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads the default processor set's statistics, which count every thread on the system without privileges. If that
     * fails, sums the thread counts of the processes the caller can inspect, which omits the threads of other users'
     * processes unless running as root.
     */
    @Override
    public int getThreadCount() {
        int count = queryProcessorSetThreadCount();
        return count > 0 ? count : sumProcessThreadCounts();
    }

    /**
     * Reads the system-wide thread count from the default processor set's {@code PROCESSOR_SET_LOAD_INFO} statistics.
     *
     * @return the number of threads on the system, or -1 if the statistics could not be read
     */
    protected abstract int queryProcessorSetThreadCount();

    /**
     * Sums the thread counts of every process whose task information the caller can read.
     *
     * @return the summed thread count
     */
    protected abstract int sumProcessThreadCounts();

    /**
     * {@inheritDoc}
     * <p>
     * The kernel lists a process's children directly, so only the parent and its children are queried rather than every
     * process on the system.
     */
    @Override
    protected List<OSProcess> queryChildProcesses(int parentPid) {
        return inTree(
                queryProcesses(
                        IntStream.concat(IntStream.of(parentPid), Arrays.stream(queryPids(PROC_PPID_ONLY, parentPid)))),
                parentPid, false);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The kernel lists a process's children directly, so only the parent and its descendants are queried rather than
     * every process on the system, unless the tree is a large one.
     */
    @Override
    protected List<OSProcess> queryDescendantProcesses(int parentPid) {
        Set<Integer> treePids = new LinkedHashSet<>();
        treePids.add(parentPid);
        Queue<Integer> queue = new ArrayDeque<>();
        queue.add(parentPid);
        for (int listings = 0; !queue.isEmpty(); listings++) {
            if (listings >= MAX_CHILD_LISTINGS) {
                return super.queryDescendantProcesses(parentPid);
            }
            for (int pid : queryPids(PROC_PPID_ONLY, queue.remove())) {
                if (treePids.add(pid)) {
                    queue.add(pid);
                }
            }
        }
        return inTree(queryProcesses(treePids.stream().mapToInt(Integer::intValue)), parentPid, true);
    }

    /**
     * Keeps the processes whose current parent IDs place them in the tree. The kernel's listing of a process's children
     * matches the parent that started each one, which for a traced process differs from the debugger its parent ID now
     * names, so the listing is a set of candidates rather than the answer.
     *
     * @param candidates     the processes listed, and the parent
     * @param parentPid      the parent process ID
     * @param allDescendants whether to keep all descendants rather than only children
     * @return the candidates that are in the tree, including the parent
     */
    private static List<OSProcess> inTree(List<OSProcess> candidates, int parentPid, boolean allDescendants) {
        Set<Integer> treePids = getChildrenOrDescendants(candidates, parentPid, allDescendants);
        return candidates.stream().filter(p -> treePids.contains(p.getProcessID())).collect(Collectors.toList());
    }

    private List<OSProcess> queryProcesses(IntStream pids) {
        return pids.distinct().parallel().mapToObj(this::getProcess).filter(Objects::nonNull)
                .filter(ProcessFiltering.VALID_PROCESS).collect(Collectors.toList());
    }

    static String resolveVersion(String osVersion, String swVersOutput) {
        if (!swVersOutput.isEmpty()) {
            return swVersOutput;
        }
        return osVersion;
    }

    @Override
    public String queryManufacturer() {
        return "Apple";
    }

    /**
     * Parses the macOS code name from the version.
     *
     * @return the code name
     */
    protected @Nullable String parseCodeName() {
        Properties verProps = FileUtil.readPropertiesFromFilename(MACOS_VERSIONS_PROPERTIES);
        String codeName = null;
        if (this.major > 10) {
            codeName = verProps.getProperty(Integer.toString(this.major));
        } else if (this.major == 10) {
            codeName = verProps.getProperty(this.major + "." + this.minor);
        }
        if (Util.isBlank(codeName)) {
            LOG.warn("Unable to parse version {}.{} to a codename.", this.major, this.minor);
        }
        return codeName;
    }

    @Override
    public Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
        String family = this.major > 10 || (this.major == 10 && this.minor >= 12) ? "macOS"
                : System.getProperty("os.name");
        String codeName = parseCodeName();
        String buildNumber = querySysctl("kern.osversion", "");
        return new Pair<>(family, new OSVersionInfo(this.osXVersion, codeName, buildNumber));
    }

    @Override
    public List<OSSession> getSessions() {
        return USE_WHO_COMMAND ? super.getSessions() : queryWhoSessions();
    }

    /**
     * Reads a string-valued sysctl by name.
     *
     * @param name the sysctl name (e.g. {@code "kern.osversion"})
     * @param def  the default value if the sysctl can't be read
     * @return the sysctl value, or {@code def}
     */
    protected abstract String querySysctl(String name, String def);

    /**
     * Reads the login sessions natively via {@code getutxent}.
     *
     * @return the sessions
     */
    protected abstract List<OSSession> queryWhoSessions();

    /**
     * Reads the boot time natively from the {@code kern.boottime} sysctl.
     *
     * @return the boot time in seconds since the epoch, or 0 if the sysctl cannot be read
     */
    protected abstract long queryKernBoottimeSeconds();

    @Override
    protected long queryUptime() {
        // Read afresh each time: the kernel moves kern.boottime when the clock is set
        return uptimeFromKernelBootTime(queryKernBoottimeSeconds());
    }

    @Override
    protected int queryBitness(int jvmBitness) {
        if (jvmBitness == 64 || (this.major == 10 && this.minor > 6)) {
            return 64;
        }
        return ParseUtil.parseIntOrDefault(ExecutingCommand.getFirstAnswer("getconf LONG_BIT"), 32);
    }

    @Override
    public int getThreadId() {
        OSThread thread = getCurrentThread();
        if (thread == null) {
            return 0;
        }
        return thread.getThreadId();
    }

    @Override
    public OSThread getCurrentThread() {
        // Get oldest thread
        return getCurrentProcess().getThreadDetails().stream().sorted(Comparator.comparingLong(OSThread::getStartTime))
                .findFirst().orElse(new MacOSThread(getProcessId()));
    }

    @Override
    public List<OSService> getServices() {
        // Jobs launchd has loaded, with a pid when running: the system domain, then the current user's
        Map<String, OSService> services = new LinkedHashMap<>();
        for (OSService s : parseLaunchctlPrint(ExecutingCommand.runNative("launchctl print system"))) {
            services.putIfAbsent(s.getName(), s);
        }
        for (OSService s : parseLaunchctlList(ExecutingCommand.runNative("launchctl list"))) {
            services.putIfAbsent(s.getName(), s);
        }
        if (services.isEmpty()) {
            // launchctl unavailable: fall back to launchd's children, named by process
            for (OSProcess p : getChildProcesses(1, ProcessFiltering.ALL_PROCESSES, ProcessSorting.PID_ASC, 0)) {
                services.putIfAbsent(p.getName(), new OSService(p.getName(), p.getProcessID(), RUNNING));
            }
        }
        // Installed jobs launchd has not loaded, named by their plist
        String home = System.getProperty("user.home", "");
        for (String dir : Arrays.asList(SYSTEM_LIBRARY_LAUNCH_AGENTS, SYSTEM_LIBRARY_LAUNCH_DAEMONS,
                LIBRARY_LAUNCH_AGENTS, LIBRARY_LAUNCH_DAEMONS, home + LIBRARY_LAUNCH_AGENTS)) {
            File[] plists = new File(dir).listFiles((f, name) -> name.toLowerCase(Locale.ROOT).endsWith(".plist"));
            if (plists != null) {
                for (File f : plists) {
                    String label = f.getName().substring(0, f.getName().length() - 6);
                    services.putIfAbsent(label, new OSService(label, 0, STOPPED));
                }
            }
        }
        return new ArrayList<>(services.values());
    }

    /**
     * Parses the services block of {@code launchctl print <domain>}, whose rows are a pid (0 when not running), the
     * last exit status, and the job label.
     *
     * @param lines the command output
     * @return the loaded jobs
     */
    static List<OSService> parseLaunchctlPrint(List<String> lines) {
        List<OSService> services = new ArrayList<>();
        boolean inServices = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (!inServices) {
                inServices = "services = {".equals(trimmed);
            } else if ("}".equals(trimmed)) {
                break;
            } else {
                addLaunchdJob(services, ParseUtil.whitespaces.split(trimmed));
            }
        }
        return services;
    }

    /**
     * Parses {@code launchctl list}, whose rows are a pid ({@code -} when not running), the last exit status, and the
     * job label, after a header row.
     *
     * @param lines the command output
     * @return the loaded jobs
     */
    static List<OSService> parseLaunchctlList(List<String> lines) {
        List<OSService> services = new ArrayList<>();
        for (String line : lines) {
            addLaunchdJob(services, ParseUtil.whitespaces.split(line.trim()));
        }
        return services;
    }

    private static void addLaunchdJob(List<OSService> services, String[] row) {
        // Skip the header and the per-instance jobs launchd creates for each GUI application
        if (row.length != 3 || "Label".equals(row[2]) || row[2].startsWith("application.")) {
            return;
        }
        int pid = ParseUtil.parseIntOrDefault(row[0], 0);
        services.add(new OSService(row[2], Math.max(pid, 0), pid > 0 ? RUNNING : STOPPED));
    }

    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        return MacInstalledApps.queryInstalledApps();
    }
}
