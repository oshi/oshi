/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static oshi.software.os.OSService.State.RUNNING;
import static oshi.software.os.OSService.State.STOPPED;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.AbstractOperatingSystem;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.CgroupInfo;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.OSProcess;
import oshi.software.os.OSProcess.State;
import oshi.software.os.OSService;
import oshi.software.os.OSSession;
import oshi.software.os.OSThread;
import oshi.util.Constants;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.Memoizer;
import oshi.util.ParseUtil;
import oshi.util.driver.linux.Who;
import oshi.util.driver.linux.proc.CpuStat;
import oshi.util.driver.linux.proc.ProcessStat;
import oshi.util.driver.linux.proc.UpTime;
import oshi.util.linux.ProcPath;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Triplet;

/**
 * Linux is a family of open source Unix-like operating systems based on the Linux kernel, an operating system kernel
 * first released on September 17, 1991, by Linus Torvalds. Linux is typically packaged in a Linux distribution.
 */
@ThreadSafe
public abstract class LinuxOperatingSystem extends AbstractOperatingSystem {
    private static final Pattern PARENTHESES = Pattern.compile("[()]");
    private static final Pattern COMMA_SPACE = Pattern.compile(", ");

    private static final Logger LOG = LoggerFactory.getLogger(LinuxOperatingSystem.class);

    private static final String OS_RELEASE_LOG = "os-release: {}";
    private static final String LSB_RELEASE_A_LOG = "lsb_release -a: {}";
    private static final String LSB_RELEASE_LOG = "lsb-release: {}";
    private static final String RELEASE_DELIM = " release ";
    private static final Pattern DOUBLE_QUOTES = Pattern.compile("(?:^\"|\"$)");
    private static final String FILENAME_PROPERTIES = "oshi.linux.filename.properties";

    private final Supplier<CgroupInfo> cgroupInfoSupplier = Memoizer.memoize(LinuxCgroupInfo::new);

    /**
     * OS Name for manufacturer
     */
    private static final String OS_NAME = ExecutingCommand.getFirstAnswer("uname -o");

    // Process and thread start times are computed from it, so it is resolved once here for all of them. Those start
    // times are relative to the boot, so the oldest process cannot stand in for it.
    private static final long BOOTTIME = resolveBootTime(CpuStat.getBootTime(), queryProcUptime(), () -> 0L,
            System.currentTimeMillis() / 1000L);

    // PPID is 4th numeric value in proc pid stat; subtract 1 for 0-index
    private static final int[] PPID_INDEX = { 3 };

    /**
     * <p>
     * Constructor for LinuxOperatingSystem.
     * </p>
     */
    protected LinuxOperatingSystem() {
        super.getVersionInfo();
    }

    @Override
    public String queryManufacturer() {
        return OS_NAME;
    }

    @Override
    public Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
        Triplet<String, String, String> familyVersionCodename = queryFamilyVersionCodenameFromReleaseFiles();
        String buildNumber = null;
        List<String> procVersion = FileUtil.readFile(ProcPath.VERSION);
        if (!procVersion.isEmpty()) {
            String[] split = ParseUtil.whitespaces.split(procVersion.get(0), -1);
            for (String s : split) {
                if (!"Linux".equals(s) && !"version".equals(s)) {
                    buildNumber = s;
                    break;
                }
            }
        }
        OSVersionInfo versionInfo = new OSVersionInfo(familyVersionCodename.getB(), familyVersionCodename.getC(),
                buildNumber);
        return new Pair<>(familyVersionCodename.getA(), versionInfo);
    }

    @Override
    protected int queryBitness(int jvmBitness) {
        if (jvmBitness < 64 && !ExecutingCommand.getFirstAnswer("uname -m").contains("64")) {
            return jvmBitness;
        }
        return 64;
    }

    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new LinuxInternetProtocolStats();
    }

    @Override
    public List<OSProcess> queryAllProcesses() {
        return queryChildProcesses(-1);
    }

    @Override
    public List<OSProcess> queryChildProcesses(int parentPid) {
        File[] pidFiles = ProcessStat.getPidFiles();
        if (parentPid >= 0) {
            return queryProcessList(getChildrenOrDescendants(getParentPidsFromProcFiles(pidFiles), parentPid, false));
        }
        Set<Integer> descendantPids = new HashSet<>();
        for (File procFile : pidFiles) {
            int pid = ParseUtil.parseIntOrDefault(procFile.getName(), -2);
            if (pid != -2) {
                descendantPids.add(pid);
            }
        }
        return queryProcessList(descendantPids);
    }

    @Override
    public List<OSProcess> queryDescendantProcesses(int parentPid) {
        File[] pidFiles = ProcessStat.getPidFiles();
        return queryProcessList(getChildrenOrDescendants(getParentPidsFromProcFiles(pidFiles), parentPid, true));
    }

    private List<OSProcess> queryProcessList(Set<Integer> descendantPids) {
        List<OSProcess> procs = new ArrayList<>();
        for (int pid : descendantPids) {
            OSProcess proc = createOSProcess(pid);
            if (!proc.getState().equals(State.INVALID)) {
                procs.add(proc);
            }
        }
        return procs;
    }

    /**
     * Creates an OS process for the given PID.
     *
     * @param pid the process ID
     * @return the OS process
     */
    protected abstract OSProcess createOSProcess(int pid);

    /**
     * Gets parent PIDs from proc filesystem files.
     *
     * @param pidFiles the proc pid directories
     * @return a map of PID to parent PID
     */
    protected static Map<Integer, Integer> getParentPidsFromProcFiles(File[] pidFiles) {
        Map<Integer, Integer> parentPidMap = new HashMap<>();
        for (File procFile : pidFiles) {
            int pid = ParseUtil.parseIntOrDefault(procFile.getName(), 0);
            parentPidMap.put(pid, getParentPidFromProcFile(pid));
        }
        return parentPidMap;
    }

    private static int getParentPidFromProcFile(int pid) {
        return getParentPidFromStat(FileUtil.getStringFromFile(String.format(Locale.ROOT, ProcPath.PID_STAT, pid)));
    }

    /**
     * Parse the parent PID from a /proc/[pid]/stat line.
     *
     * @param stat contents of /proc/[pid]/stat
     * @return the parent PID, or 0 if unparseable
     */
    static int getParentPidFromStat(String stat) {
        if (stat.isEmpty()) {
            return 0;
        }
        long[] statArray = ParseUtil.parseStringToLongArray(stat, PPID_INDEX, ProcessStat.PROC_PID_STAT_LENGTH, ' ');
        return (int) statArray[0];
    }

    @Override
    public int getProcessCount() {
        return ProcessStat.getPidFiles().length;
    }

    @Override
    public OSThread getCurrentThread() {
        return new LinuxOSThread(getProcessId(), getThreadId(), this);
    }

    @Override
    protected long queryUptime() {
        return queryProcUptime();
    }

    /**
     * {@inheritDoc}
     * <p>
     * On Linux the boot time is resolved once for the class, so that this method and the process and thread start times
     * computed from it always agree.
     */
    @Override
    public long getSystemBootTime() {
        return BOOTTIME;
    }

    @Override
    protected long queryBootTime() {
        return BOOTTIME;
    }

    @Override
    protected long queryOldestProcessStartTime() {
        // Start times are computed from the boot time, so they cannot stand in for it
        return 0L;
    }

    private static long queryProcUptime() {
        return (long) UpTime.getSystemUptimeSeconds();
    }

    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        return LinuxInstalledApps.queryInstalledApps();
    }

    @Override
    protected AvailableUpdates queryAvailableUpdates() {
        return LinuxAvailableUpdates.queryAvailableUpdates(this::getInstalledApplications);
    }

    @Override
    public CgroupInfo getCgroupInfo() {
        return cgroupInfoSupplier.get();
    }

    private static Triplet<String, String, String> queryFamilyVersionCodenameFromReleaseFiles() {
        Triplet<String, String, String> familyVersionCodename;
        // There are two competing options for family/version information.
        // Newer systems are adopting a standard /etc/os-release file:
        // https://www.freedesktop.org/software/systemd/man/os-release.html
        //
        // Some systems are still using the lsb standard which parses a
        // variety of /etc/*-release files and is most easily accessed via
        // the commandline lsb_release -a, see here:
        // https://linux.die.net/man/1/lsb_release
        // In this case, the /etc/lsb-release file (if it exists) has
        // optional overrides to the information in the /etc/distrib-release
        // files, which show: "Distributor release x.x (Codename)"

        // Attempt to read /etc/system-release which has more details than
        // os-release on (CentOS and Fedora)
        if ((familyVersionCodename = readDistribRelease("/etc/system-release")) != null) {
            return familyVersionCodename;
        }

        // Attempt to read /etc/os-release file.
        if ((familyVersionCodename = readOsRelease()) != null) {
            return familyVersionCodename;
        }

        // Attempt to execute the `lsb_release` command
        if ((familyVersionCodename = execLsbRelease()) != null) {
            return familyVersionCodename;
        }

        // Attempt to read /etc/lsb-release file
        if ((familyVersionCodename = readLsbRelease()) != null) {
            return familyVersionCodename;
        }

        // Search for any /etc/*-release (or similar) filename
        String etcDistribRelease = getReleaseFilename();
        if ((familyVersionCodename = readDistribRelease(etcDistribRelease)) != null) {
            return familyVersionCodename;
        }
        return new Triplet<>(releaseFilenameToFamily(etcDistribRelease), Constants.UNKNOWN, Constants.UNKNOWN);
    }

    /**
     * Attempts to read /etc/os-release, or /usr/lib/os-release where /etc has none
     *
     * @return a triplet with the parsed family, versionID and codeName if file successfully read and NAME= found, null
     *         otherwise
     */
    private static @Nullable Triplet<String, String, String> readOsRelease() {
        // os-release(5): read /etc/os-release, falling back to /usr/lib/os-release, which images with a read-only /usr
        // and no /etc copy (some minimal and distroless containers) ship alone
        List<String> osRelease = FileUtil.readFile("/etc/os-release", false);
        return readOsRelease(osRelease.isEmpty() ? FileUtil.readFile("/usr/lib/os-release", false) : osRelease);
    }

    /**
     * Parse /etc/os-release content.
     *
     * @param osRelease lines from /etc/os-release
     * @return a triplet with the parsed family, versionID and codeName if NAME= found, null otherwise
     */
    static @Nullable Triplet<String, String, String> readOsRelease(List<String> osRelease) {
        String family = null;
        String versionId = Constants.UNKNOWN;
        String codeName = Constants.UNKNOWN;
        // Search for NAME=
        for (String line : osRelease) {
            if (line.startsWith("VERSION=")) {
                LOG.debug(OS_RELEASE_LOG, line);
                line = DOUBLE_QUOTES.matcher(line.replace("VERSION=", "")).replaceAll("").trim();
                String[] split = PARENTHESES.split(line);
                if (split.length <= 1) {
                    split = COMMA_SPACE.split(line);
                }
                if (split.length > 0) {
                    versionId = split[0].trim();
                }
                if (split.length > 1) {
                    codeName = split[1].trim();
                }
            } else if (line.startsWith("NAME=") && family == null) {
                LOG.debug(OS_RELEASE_LOG, line);
                family = DOUBLE_QUOTES.matcher(line.replace("NAME=", "")).replaceAll("").trim();
            } else if (line.startsWith("VERSION_ID=") && versionId.equals(Constants.UNKNOWN)) {
                LOG.debug(OS_RELEASE_LOG, line);
                versionId = DOUBLE_QUOTES.matcher(line.replace("VERSION_ID=", "")).replaceAll("").trim();
            }
        }
        return family == null ? null : new Triplet<>(family, versionId, codeName);
    }

    /**
     * Attempts to execute `lsb_release -a`
     *
     * @return a triplet with the parsed family, versionID and codeName if the command successfully executed and
     *         Distributor ID: or Description: found, null otherwise
     */
    private static @Nullable Triplet<String, String, String> execLsbRelease() {
        return execLsbRelease(ExecutingCommand.runNative("lsb_release -a"));
    }

    /**
     * Parse lsb_release -a output.
     *
     * @param lines output of {@code lsb_release -a}
     * @return a triplet with the parsed family, versionID and codeName if Distributor ID: or Description: found, null
     *         otherwise
     */
    static @Nullable Triplet<String, String, String> execLsbRelease(List<String> lines) {
        String family = null;
        String versionId = Constants.UNKNOWN;
        String codeName = Constants.UNKNOWN;
        for (String line : lines) {
            if (line.startsWith("Description:")) {
                LOG.debug(LSB_RELEASE_A_LOG, line);
                line = line.replace("Description:", "").trim();
                if (line.contains(RELEASE_DELIM)) {
                    Triplet<String, String, String> triplet = parseRelease(line, RELEASE_DELIM);
                    family = triplet.getA();
                    if (versionId.equals(Constants.UNKNOWN)) {
                        versionId = triplet.getB();
                    }
                    if (codeName.equals(Constants.UNKNOWN)) {
                        codeName = triplet.getC();
                    }
                }
            } else if (line.startsWith("Distributor ID:") && family == null) {
                LOG.debug(LSB_RELEASE_A_LOG, line);
                family = line.replace("Distributor ID:", "").trim();
            } else if (line.startsWith("Release:") && versionId.equals(Constants.UNKNOWN)) {
                LOG.debug(LSB_RELEASE_A_LOG, line);
                versionId = line.replace("Release:", "").trim();
            } else if (line.startsWith("Codename:") && codeName.equals(Constants.UNKNOWN)) {
                LOG.debug(LSB_RELEASE_A_LOG, line);
                codeName = line.replace("Codename:", "").trim();
            }
        }
        return family == null ? null : new Triplet<>(family, versionId, codeName);
    }

    /**
     * Attempts to read /etc/lsb-release
     *
     * @return a triplet with the parsed family, versionID and codeName if file successfully read and and DISTRIB_ID or
     *         DISTRIB_DESCRIPTION, null otherwise
     */
    private static @Nullable Triplet<String, String, String> readLsbRelease() {
        return readLsbRelease(FileUtil.readFile("/etc/lsb-release"));
    }

    /**
     * Parse /etc/lsb-release content.
     *
     * @param lines lines from /etc/lsb-release
     * @return a triplet with the parsed family, versionID and codeName if DISTRIB_ID or DISTRIB_DESCRIPTION found, null
     *         otherwise
     */
    static @Nullable Triplet<String, String, String> readLsbRelease(List<String> lines) {
        String family = null;
        String versionId = Constants.UNKNOWN;
        String codeName = Constants.UNKNOWN;
        for (String line : lines) {
            if (line.startsWith("DISTRIB_DESCRIPTION=")) {
                LOG.debug(LSB_RELEASE_LOG, line);
                line = DOUBLE_QUOTES.matcher(line.replace("DISTRIB_DESCRIPTION=", "")).replaceAll("").trim();
                if (line.contains(RELEASE_DELIM)) {
                    Triplet<String, String, String> triplet = parseRelease(line, RELEASE_DELIM);
                    family = triplet.getA();
                    if (versionId.equals(Constants.UNKNOWN)) {
                        versionId = triplet.getB();
                    }
                    if (codeName.equals(Constants.UNKNOWN)) {
                        codeName = triplet.getC();
                    }
                }
            } else if (line.startsWith("DISTRIB_ID=") && family == null) {
                LOG.debug(LSB_RELEASE_LOG, line);
                family = DOUBLE_QUOTES.matcher(line.replace("DISTRIB_ID=", "")).replaceAll("").trim();
            } else if (line.startsWith("DISTRIB_RELEASE=") && versionId.equals(Constants.UNKNOWN)) {
                LOG.debug(LSB_RELEASE_LOG, line);
                versionId = DOUBLE_QUOTES.matcher(line.replace("DISTRIB_RELEASE=", "")).replaceAll("").trim();
            } else if (line.startsWith("DISTRIB_CODENAME=") && codeName.equals(Constants.UNKNOWN)) {
                LOG.debug(LSB_RELEASE_LOG, line);
                codeName = DOUBLE_QUOTES.matcher(line.replace("DISTRIB_CODENAME=", "")).replaceAll("").trim();
            }
        }
        return family == null ? null : new Triplet<>(family, versionId, codeName);
    }

    /**
     * Attempts to read /etc/distrib-release (for some value of distrib)
     *
     * @param filename The /etc/distrib-release file
     * @return a triplet with the parsed family, versionID and codeName if file successfully read and " release " or "
     *         VERSION " found, null otherwise
     */
    private static @Nullable Triplet<String, String, String> readDistribRelease(String filename) {
        if (new File(filename).exists()) {
            return readDistribRelease(FileUtil.readFile(filename));
        }
        return null;
    }

    /**
     * Parse distrib-release file content.
     *
     * @param lines lines from a distrib-release file
     * @return a triplet with the parsed family, versionID and codeName if " release " or " VERSION " found, null
     *         otherwise
     */
    static @Nullable Triplet<String, String, String> readDistribRelease(List<String> lines) {
        for (String line : lines) {
            if (line.contains(RELEASE_DELIM)) {
                return parseRelease(line, RELEASE_DELIM);
            } else if (line.contains(" VERSION ")) {
                return parseRelease(line, " VERSION ");
            }
        }
        return null;
    }

    /**
     * Helper method to parse version description line style
     *
     * @param line      a String of the form "Distributor release x.x (Codename)"
     * @param splitLine A literal delimiter to split on, e.g. " release "; matched with indexOf, not as a regex
     * @return a triplet with the parsed family, versionID and codeName
     */
    static Triplet<String, String, String> parseRelease(String line, String splitLine) {
        // The delimiter is a literal, so it is matched with indexOf rather than compiled as a regex on every line
        int delim = line.indexOf(splitLine);
        String family = (delim < 0 ? line : line.substring(0, delim)).trim();
        String versionId = Constants.UNKNOWN;
        String codeName = Constants.UNKNOWN;
        // An empty remainder leaves both unknown, matching split()'s dropping of a trailing empty field
        String rest = delim < 0 ? "" : line.substring(delim + splitLine.length());
        if (!rest.isEmpty()) {
            String[] split = PARENTHESES.split(rest, -1);
            if (split.length > 0) {
                versionId = split[0].trim();
            }
            if (split.length > 1) {
                codeName = split[1].trim();
            }
        }
        return new Triplet<>(family, versionId, codeName);
    }

    /**
     * Looks for a collection of possible distrib-release filenames
     *
     * @return The first valid matching filename
     */
    protected static String getReleaseFilename() {
        return getReleaseFilename("/etc");
    }

    /**
     * Looks for a collection of possible distrib-release filenames in the given directory.
     *
     * @param etcPath the directory to search (normally {@code /etc})
     * @return The first valid matching filename, or the {@code release}/{@code issue} fallback within {@code etcPath}
     */
    static String getReleaseFilename(String etcPath) {
        // Look for any *-release, *-version, and variants
        File etc = new File(etcPath);
        File[] matchingFiles = etc.listFiles(//
                f -> (f.getName().endsWith("-release") || //
                        f.getName().endsWith("-version") || //
                        f.getName().endsWith("_release") || //
                        f.getName().endsWith("_version")) //
                        // Exact names, as a suffix would also skip centos-release
                        && !(f.getName().equals("os-release") || //
                                f.getName().equals("lsb-release") || //
                                f.getName().equals("system-release")));
        if (matchingFiles != null && matchingFiles.length > 0) {
            return matchingFiles[0].getPath();
        }
        File release = new File(etc, "release");
        if (release.exists()) {
            return release.getPath();
        }
        return new File(etc, "issue").getPath();
    }

    /**
     * Converts a distrib-release path (e.g. /etc/redhat-release) to a mixed case string representing the family (e.g.,
     * Red Hat Linux)
     *
     * @param path The path {@link #getReleaseFilename()} returned
     * @return Mixed case family
     */
    static String releaseFilenameToFamily(String path) {
        return filenameToFamily(path.replace("/etc/", "").replace("release", "").replace("version", "").replace("-", "")
                .replace("_", ""));
    }

    /**
     * Converts a portion of a filename (e.g. the 'redhat' in /etc/redhat-release) to a mixed case string representing
     * the family (e.g., Red Hat)
     *
     * @param name Stripped version of filename after removing /etc and -release
     * @return Mixed case family
     */
    static String filenameToFamily(String name) {
        if (name.isEmpty()) {
            return "Solaris";
        } else if ("issue".equalsIgnoreCase(name)) {
            return "Unknown";
        } else {
            Properties filenameProps = FileUtil.readPropertiesFromFilename(FILENAME_PROPERTIES);
            String family = filenameProps.getProperty(name.toLowerCase(Locale.ROOT));
            return family != null ? family : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads {@code who}, which reads utmp, then systemd-logind's {@code /run/systemd/sessions} records for
     * distributions that no longer write utmp. The native backends override this to read utmp directly.
     */
    @Override
    public List<OSSession> getSessions() {
        List<OSSession> sessions = Who.queryWho();
        return sessions.isEmpty() ? Who.querySystemdFiles() : sessions;
    }

    @Override
    public List<OSService> getServices() {
        List<OSService> services = new ArrayList<>();
        Set<String> running = new HashSet<>();
        for (OSProcess p : getChildProcesses(1, ProcessFiltering.ALL_PROCESSES, ProcessSorting.PID_ASC, 0)) {
            OSService s = new OSService(p.getName(), p.getProcessID(), RUNNING);
            services.add(s);
            running.add(p.getName());
        }
        services.addAll(parseServices(ExecutingCommand.runNative("systemctl list-unit-files"), running, "/etc/init",
                "/etc/init.d"));
        return services;
    }

    /**
     * Parse enabled-but-not-running services from {@code systemctl list-unit-files}. When systemctl reports none, as on
     * OpenRC (Alpine, Gentoo), SysV init and most containers, fall back to the service scripts in the init.d directory
     * and the job files in the Upstart directory.
     *
     * @param systemctl output of {@code systemctl list-unit-files}
     * @param running   names of services already known to be running (used to avoid duplicates)
     * @param initDir   the Upstart directory of {@code .conf} jobs (normally {@code /etc/init})
     * @param initdDir  the OpenRC and SysV directory of executable service scripts (normally {@code /etc/init.d})
     * @return the list of stopped services
     */
    static List<OSService> parseServices(List<String> systemctl, Set<String> running, String initDir, String initdDir) {
        List<OSService> services = new ArrayList<>();
        boolean systemctlFound = false;
        for (String str : systemctl) {
            String[] split = ParseUtil.whitespaces.split(str, -1);
            if (split.length >= 2 && split[0].endsWith(".service") && "enabled".equals(split[1])) {
                // systemctl produced usable output; the /etc/init fallback is only for systems without systemctl,
                // so mark it found even if every enabled unit turns out to be already running
                systemctlFound = true;
                String name = split[0].substring(0, split[0].length() - 8);
                int index = name.lastIndexOf('.');
                String shortName = (index < 0 || index > name.length() - 2) ? name : name.substring(index + 1);
                if (!running.contains(name) && !running.contains(shortName)) {
                    services.add(new OSService(name, 0, STOPPED));
                }
            }
        }
        if (!systemctlFound) {
            Set<String> seen = new HashSet<>(running);
            // A script that is not executable is a helper such as RHEL's init.d/functions, not a service
            File[] scripts = new File(initdDir)
                    .listFiles(f -> f.isFile() && f.canExecute() && !f.getName().startsWith("."));
            addStoppedServices(services, scripts, "", seen);
            File[] confFiles = new File(initDir)
                    .listFiles((f, name) -> name.toLowerCase(Locale.ROOT).endsWith(".conf"));
            addStoppedServices(services, confFiles, ".conf", seen);
            if (scripts == null && confFiles == null) {
                LOG.debug("No systemctl, {} or {}; listing only running services", initdDir, initDir);
            }
        }
        return services;
    }

    private static void addStoppedServices(List<OSService> services, File @Nullable [] files, String suffix,
            Set<String> seen) {
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName().substring(0, f.getName().length() - suffix.length());
            int index = name.lastIndexOf('.');
            String shortName = (index < 0 || index > name.length() - 2) ? name : name.substring(index + 1);
            if (!seen.contains(name) && !seen.contains(shortName)) {
                services.add(new OSService(name, 0, STOPPED));
                seen.add(name);
            }
        }
    }

    /**
     * Gets Jiffies per second, useful for converting ticks to milliseconds and vice versa.
     *
     * @return Jiffies per second.
     */
    public abstract long getHz();

    /**
     * Gets Page Size, for converting memory stats from pages to bytes
     *
     * @return Page Size
     */
    public abstract long getPageSize();

    /**
     * Gets the system boot time in seconds since the epoch.
     *
     * @return Boot time in seconds since the epoch.
     */
    public static long getBootTime() {
        return BOOTTIME;
    }
}
