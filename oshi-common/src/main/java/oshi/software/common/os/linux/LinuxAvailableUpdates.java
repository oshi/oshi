/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;

/**
 * Reads the updates available from a Linux package manager, from what it last fetched. No command used here refreshes a
 * package index or contacts a repository, and each runs as an unprivileged user.
 * <p>
 * The package manager is the one whose database {@link LinuxInstalledApps} reads, so that update names match the
 * installed applications: apt for dpkg, dnf or zypper for rpm, and apk and pacman for their own databases.
 */
@ThreadSafe
public final class LinuxAvailableUpdates {

    /** Updated by Ubuntu's apt hook only when a refresh succeeds. */
    private static final String APT_SUCCESS_STAMP = "/var/lib/apt/periodic/update-success-stamp";
    /** Changes whenever a refresh brings a new index file. */
    private static final String APT_LISTS = "/var/lib/apt/lists";
    /** dnf's configuration, which can move its cache. */
    private static final String DNF_CONF = "/etc/dnf/dnf.conf";
    /** dnf 5's default system cache; each repository's primary metadata is touched whenever dnf checks it. */
    private static final String DNF5_CACHE = "/var/cache/libdnf5";
    /** dnf 4's default cache, touched the same way. */
    private static final String DNF4_CACHE = "/var/cache/dnf";
    /** zypper's raw metadata, one directory per repository, its repomd.xml rewritten when a refresh succeeds. */
    private static final String ZYPP_RAW = "/var/cache/zypp/raw";
    /** apk's downloaded indexes, written when a refresh succeeds. */
    private static final String APK_CACHE = "/var/cache/apk";
    /** pacman's sync databases. */
    private static final String PACMAN_SYNC = "/var/lib/pacman/sync";

    /**
     * {@code Inst name [installed] (available origin/suite[, origin/suite] [arch])}; a package newly installed as a
     * dependency has no installed version in brackets, and is not an update.
     */
    private static final Pattern APT_INST = Pattern
            .compile("^Inst (\\S+) \\[([^\\]]+)\\] \\((\\S+) (.+) \\[(\\S+)\\]\\)");
    /** {@code name-version-rN arch {origin} (license) [upgradable from: name-version-rN]}. */
    private static final Pattern APK_UPGRADABLE = Pattern
            .compile("^(\\S+) (\\S+) \\{.*\\} \\(.*\\) \\[upgradable from: (\\S+)\\]$");
    /** An Alpine package and version: the version never contains a hyphen and ends in a revision. */
    private static final Pattern APK_NAME_VERSION = Pattern.compile("^(.+)-([^-]+-r\\d+)$");

    private static final String ARCHITECTURE = "architecture";
    private static final String REPOSITORY = "repository";

    private LinuxAvailableUpdates() {
    }

    /**
     * Queries the available updates from the package manager whose database the installed applications come from.
     *
     * @param installedApps supplies the installed applications, used to fill in the installed version or architecture
     *                      where the package manager's update list omits it; only called when needed
     * @return the available updates, or {@link AvailableUpdates#NONE} if no supported package manager is found
     */
    public static AvailableUpdates queryAvailableUpdates(Supplier<List<ApplicationInfo>> installedApps) {
        switch (LinuxInstalledApps.packageDatabase()) {
            case "dpkg":
                if (hasCommand("apt-get")) {
                    return query(aptLastChecked(APT_LISTS, APT_SUCCESS_STAMP),
                            new String[] { "apt-get", "-s", "-o", "Debug::NoLocking=1", "dist-upgrade" },
                            LinuxAvailableUpdates::parseApt, 0);
                }
                break;
            case "rpm":
                if (hasCommand("dnf5")) {
                    return queryDnf("dnf5",
                            dnfCacheDir(FileUtil.readFile(DNF_CONF, false), "system_cachedir", DNF5_CACHE),
                            installedApps);
                }
                if (hasCommand("dnf")) {
                    return queryDnf("dnf", dnfCacheDir(FileUtil.readFile(DNF_CONF, false), "cachedir", DNF4_CACHE),
                            installedApps);
                }
                if (hasCommand("zypper")) {
                    // zypper exits with 106 when a repository has no cache, and its list would be incomplete
                    return query(zypperLastChecked(ZYPP_RAW),
                            new String[] { "zypper", "--no-refresh", "--non-interactive", "--quiet", "list-updates" },
                            LinuxAvailableUpdates::parseZypper, 0);
                }
                break;
            case "apk":
                return query(apkLastChecked(APK_CACHE), new String[] { "apk", "--no-network", "list", "--upgradable" },
                        LinuxAvailableUpdates::parseApk, 0);
            case "pacman":
                // pacman -Qu exits with 1 both when nothing is upgradable and when it fails, so only a command that
                // could not run or was stopped is known to have failed
                return query(pacmanLastChecked(PACMAN_SYNC), new String[] { "pacman", "-Qu" },
                        lines -> parsePacman(lines, installedApps.get()), 0, 1);
            default:
                break;
        }
        return AvailableUpdates.NONE;
    }

    /**
     * Runs an update query and pairs its result with the last-checked time. The time is read first, so that a refresh
     * finishing during the query can make the time older than the list, but never newer.
     *
     * @param lastChecked     the last-checked time, read before the query runs
     * @param cmd             the query
     * @param parse           parses the query's output
     * @param successStatuses the exit statuses that mean the query succeeded
     * @return the available updates, or {@link AvailableUpdates#NONE} if the query failed
     */
    private static AvailableUpdates query(long lastChecked, String[] cmd,
            Function<List<String>, List<SoftwareUpdate>> parse, int... successStatuses) {
        List<String> lines = ExecutingCommand.runNativeIfSucceeded(cmd, successStatuses);
        return lines == null ? AvailableUpdates.NONE : new AvailableUpdates(lastChecked, parse.apply(lines));
    }

    /**
     * Queries dnf, reading the system cache directly. Without {@code cachedir}, dnf 5 run by a non-root user copies the
     * whole system cache into the user's home directory, and goes on reading that copy after the system cache is
     * refreshed. dnf 4 already reads its configured cache, which is the one passed. {@code dnf check-update} exits with
     * 0 when there are no updates and 100 when there are; a query that fails prints nothing, as one that finds nothing
     * does, so only its status tells them apart.
     */
    private static AvailableUpdates queryDnf(String dnf, String cache, Supplier<List<ApplicationInfo>> installedApps) {
        long lastChecked = dnfLastChecked(cache);
        String[] checkUpdate = { dnf, "-C", "-q", "--setopt=cachedir=" + cache, "check-update" };
        List<String> all = ExecutingCommand.runNativeIfSucceeded(checkUpdate, 0, 100);
        if (all == null) {
            return AvailableUpdates.NONE;
        }
        String[] checkSecurity = Arrays.copyOf(checkUpdate, checkUpdate.length + 1);
        checkSecurity[checkUpdate.length] = "--security";
        List<String> security = ExecutingCommand.runNativeIfSucceeded(checkSecurity, 0, 100);
        return new AvailableUpdates(lastChecked, parseDnf(all, security, installedApps.get()));
    }

    /**
     * Reads the cache directory set in the {@code [main]} section of dnf's configuration.
     *
     * @param conf     the lines of {@code dnf.conf}
     * @param key      the option naming the cache directory: {@code system_cachedir} for dnf 5, {@code cachedir} for
     *                 dnf 4
     * @param fallback the default cache directory
     * @return the configured directory, or the fallback if none is set
     */
    static String dnfCacheDir(List<String> conf, String key, String fallback) {
        boolean main = false;
        for (String line : conf) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[")) {
                main = "[main]".equals(trimmed);
            } else if (main) {
                int eq = trimmed.indexOf('=');
                if (eq > 0 && key.equals(trimmed.substring(0, eq).trim())) {
                    return ParseUtil.getStringValueOrDefault(trimmed.substring(eq + 1).trim(), fallback);
                }
            }
        }
        return fallback;
    }

    private static boolean hasCommand(String name) {
        return new File("/usr/bin", name).canExecute() || new File("/bin", name).canExecute();
    }

    /**
     * Parses the simulated {@code apt-get dist-upgrade}, whose {@code Inst} lines name each package to be upgraded, its
     * installed version, and the version, suites and architecture of the upgrade. A package from a {@code -security}
     * suite is a security update.
     *
     * @param lines the output of {@code apt-get -s dist-upgrade}
     * @return the updates
     */
    static List<SoftwareUpdate> parseApt(List<String> lines) {
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String line : lines) {
            Matcher m = APT_INST.matcher(line);
            if (m.find()) {
                String name = m.group(1);
                // A package of a foreign architecture is printed as name:arch; dpkg names it without the suffix
                int colon = name.indexOf(':');
                if (colon > 0) {
                    name = name.substring(0, colon);
                }
                String sources = m.group(4);
                Classification classification = Classification.OTHER;
                for (String source : sources.split(", ", -1)) {
                    if (source.endsWith("-security")) {
                        classification = Classification.SECURITY;
                    }
                }
                updates.add(toUpdate(name, m.group(2), m.group(3), classification, m.group(5), sources));
            }
        }
        return updates;
    }

    /**
     * Parses {@code dnf check-update}, which lists each update as {@code name.arch version repository}, run once for
     * all updates and once for the security updates only. dnf omits the installed version, so it is taken from the
     * installed applications. If the security query failed, every update is classified as unknown.
     *
     * @param all           the output listing every update
     * @param security      the output listing the security updates, or {@code null} if that query failed
     * @param installedApps the installed applications
     * @return the updates
     */
    static List<SoftwareUpdate> parseDnf(List<String> all, @Nullable List<String> security,
            List<ApplicationInfo> installedApps) {
        Set<String> securityKeys = new HashSet<>();
        if (security != null) {
            for (String[] fields : dnfEntries(security)) {
                securityKeys.add(fields[0] + ' ' + fields[1]);
            }
        }
        Map<String, String> installed = installedVersions(installedApps);
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String[] fields : dnfEntries(all)) {
            int dot = fields[0].lastIndexOf('.');
            String name = fields[0].substring(0, dot);
            String arch = fields[0].substring(dot + 1);
            Classification classification;
            if (security == null) {
                classification = Classification.UNKNOWN;
            } else if (securityKeys.contains(fields[0] + ' ' + fields[1])) {
                classification = Classification.SECURITY;
            } else {
                classification = Classification.OTHER;
            }
            updates.add(toUpdate(name, installed.get(name + '.' + arch), fields[1], classification, arch, fields[2]));
        }
        return updates;
    }

    /**
     * Reads the {@code name.arch version repository} entries of {@code dnf check-update}, skipping its headings and
     * stopping at the obsoleted packages. dnf 4 wraps a name too long for its column onto a line of its own, so a lone
     * name is joined with the line that follows.
     */
    private static List<String[]> dnfEntries(List<String> lines) {
        List<String[]> entries = new ArrayList<>();
        String pending = null;
        for (String line : lines) {
            if (line.startsWith("Obsoleting")) {
                break;
            }
            String[] fields = ParseUtil.whitespaces.split(line.trim(), -1);
            if (pending != null) {
                if (fields.length == 2) {
                    entries.add(new String[] { pending, fields[0], fields[1] });
                }
                pending = null;
            } else if (fields.length == 1 && fields[0].lastIndexOf('.') > 0 && !line.startsWith(" ")) {
                pending = fields[0];
            } else if (fields.length == 3 && fields[0].lastIndexOf('.') > 0 && !line.startsWith(" ")) {
                entries.add(fields);
            }
        }
        return entries;
    }

    /**
     * Parses zypper's {@code list-updates} table, whose columns are status, repository, name, current version,
     * available version and architecture.
     *
     * @param lines the output of {@code zypper list-updates}
     * @return the updates
     */
    static List<SoftwareUpdate> parseZypper(List<String> lines) {
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String line : lines) {
            String[] cols = line.split("\\|", -1);
            if (cols.length >= 6) {
                String name = cols[2].trim();
                if (!name.isEmpty() && !"Name".equals(name)) {
                    updates.add(toUpdate(name, cols[3].trim(), cols[4].trim(), Classification.UNKNOWN, cols[5].trim(),
                            cols[1].trim()));
                }
            }
        }
        return updates;
    }

    /**
     * Parses {@code apk list --upgradable}, whose lines give the available package and version, its architecture, and
     * the installed package and version.
     *
     * @param lines the output of {@code apk list --upgradable}
     * @return the updates
     */
    static List<SoftwareUpdate> parseApk(List<String> lines) {
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String line : lines) {
            Matcher m = APK_UPGRADABLE.matcher(line);
            if (m.matches()) {
                Matcher available = APK_NAME_VERSION.matcher(m.group(1));
                Matcher installed = APK_NAME_VERSION.matcher(m.group(3));
                if (available.matches() && installed.matches()) {
                    updates.add(toUpdate(available.group(1), installed.group(2), available.group(2),
                            Classification.UNKNOWN, m.group(2), null));
                }
            }
        }
        return updates;
    }

    /**
     * Parses {@code pacman -Qu}, whose lines read {@code name installed -> available}, followed by {@code [ignored]}
     * for a package pacman is configured not to upgrade. The architecture is taken from the installed applications.
     *
     * @param lines         the output of {@code pacman -Qu}
     * @param installedApps the installed applications
     * @return the updates
     */
    static List<SoftwareUpdate> parsePacman(List<String> lines, List<ApplicationInfo> installedApps) {
        Map<String, String> archs = new HashMap<>();
        for (ApplicationInfo app : installedApps) {
            String arch = app.getAdditionalInfo().get(ARCHITECTURE);
            if (arch != null) {
                archs.putIfAbsent(app.getName(), arch);
            }
        }
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String line : lines) {
            String[] fields = ParseUtil.whitespaces.split(line.trim(), -1);
            if (fields.length >= 4 && "->".equals(fields[2])) {
                updates.add(
                        toUpdate(fields[0], fields[1], fields[3], Classification.UNKNOWN, archs.get(fields[0]), null));
            }
        }
        return updates;
    }

    /**
     * Maps {@code name.arch} to the installed version, as rpm reports both.
     */
    private static Map<String, String> installedVersions(List<ApplicationInfo> installedApps) {
        Map<String, String> versions = new HashMap<>();
        for (ApplicationInfo app : installedApps) {
            String arch = app.getAdditionalInfo().get(ARCHITECTURE);
            versions.putIfAbsent(app.getName() + '.' + arch, app.getVersion());
        }
        return versions;
    }

    /**
     * Gets when apt last checked its repositories: the later of Ubuntu's success stamp, which only a successful refresh
     * touches, and the time the index directory last changed, which only a refresh that brings a new index file does.
     * Neither is touched by a failed refresh, so the later of the two is never after the last successful check. apt
     * keeps each index file's server timestamp, and a failed refresh touches its {@code partial} directory, so neither
     * of those is used.
     *
     * @param lists        the path of apt's index directory
     * @param successStamp the path of Ubuntu's update success stamp
     * @return the later of the two times in milliseconds since the epoch, or 0 if neither exists
     */
    static long aptLastChecked(String lists, String successStamp) {
        return Math.max(new File(successStamp).lastModified(), new File(lists).lastModified());
    }

    /**
     * Gets when dnf last checked its repositories, the latest of the times its repositories' primary metadata was
     * touched, which dnf 4 and dnf 5 do whenever they check a repository, whether or not it changed.
     *
     * @param cache the path of the dnf cache directory that the update query reads
     * @return the time in milliseconds since the epoch, or 0 if no metadata was found
     */
    static long dnfLastChecked(String cache) {
        long latest = 0L;
        for (File repo : listFiles(new File(cache), null)) {
            for (File file : listFiles(new File(repo, "repodata"), "primary")) {
                latest = Math.max(latest, file.lastModified());
            }
        }
        return latest;
    }

    /**
     * Gets when zypper last refreshed a repository, the latest time a repository's {@code repomd.xml} was written.
     *
     * @param raw the path of zypper's raw metadata cache
     * @return the time in milliseconds since the epoch, or 0 if no metadata was found
     */
    static long zypperLastChecked(String raw) {
        long latest = 0L;
        for (File repo : listFiles(new File(raw), null)) {
            latest = Math.max(latest, new File(repo, "repodata/repomd.xml").lastModified());
        }
        return latest;
    }

    /**
     * Gets when apk last downloaded an index.
     *
     * @param cache the path of apk's cache directory
     * @return the time in milliseconds since the epoch, or 0 if no index was found
     */
    static long apkLastChecked(String cache) {
        return latestModified(cache, "APKINDEX.");
    }

    /**
     * Gets when pacman's sync databases last changed. pacman keeps each database's server timestamp and touches no file
     * of its own on a successful sync, so this may be earlier than the last sync.
     *
     * @param sync the path of pacman's sync database directory
     * @return the time in milliseconds since the epoch, or 0 if no database was found
     */
    static long pacmanLastChecked(String sync) {
        long latest = 0L;
        for (File db : listFiles(new File(sync), null)) {
            if (db.getName().endsWith(".db")) {
                latest = Math.max(latest, db.lastModified());
            }
        }
        return latest;
    }

    private static long latestModified(String dir, String prefix) {
        long latest = 0L;
        for (File file : listFiles(new File(dir), null)) {
            if (file.getName().startsWith(prefix)) {
                latest = Math.max(latest, file.lastModified());
            }
        }
        return latest;
    }

    private static File[] listFiles(File dir, @Nullable String nameContains) {
        File[] files = nameContains == null ? dir.listFiles() : dir.listFiles((d, n) -> n.contains(nameContains));
        return files == null ? new File[0] : files;
    }

    private static SoftwareUpdate toUpdate(String name, @Nullable String installedVersion, String availableVersion,
            Classification classification, @Nullable String arch, @Nullable String repository) {
        Map<String, String> additionalInfo = new LinkedHashMap<>();
        additionalInfo.put(ARCHITECTURE, ParseUtil.getStringValueOrUnknown(arch));
        if (repository != null) {
            additionalInfo.put(REPOSITORY, repository);
        }
        return new SoftwareUpdate(name, installedVersion, availableVersion, classification, additionalInfo);
    }
}
