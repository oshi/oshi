/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    /** dnf 5 and dnf 4 caches; each repository's primary metadata is touched whenever dnf checks it. */
    private static final String[] DNF_CACHES = { "/var/cache/libdnf5", "/var/cache/dnf" };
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
                    return new AvailableUpdates(aptLastChecked(APT_LISTS, APT_SUCCESS_STAMP),
                            parseApt(ExecutingCommand.runNative("apt-get -s -o Debug::NoLocking=1 dist-upgrade")));
                }
                break;
            case "rpm":
                if (hasCommand("dnf")) {
                    return new AvailableUpdates(dnfLastChecked(DNF_CACHES),
                            parseDnf(ExecutingCommand.runNative("dnf -C -q check-update"),
                                    ExecutingCommand.runNative("dnf -C -q check-update --security"),
                                    installedApps.get()));
                }
                if (hasCommand("zypper")) {
                    return new AvailableUpdates(zypperLastChecked(ZYPP_RAW), parseZypper(
                            ExecutingCommand.runNative("zypper --no-refresh --non-interactive --quiet list-updates")));
                }
                break;
            case "apk":
                return new AvailableUpdates(apkLastChecked(APK_CACHE),
                        parseApk(ExecutingCommand.runNative("apk --no-network list --upgradable")));
            case "pacman":
                return new AvailableUpdates(pacmanLastChecked(PACMAN_SYNC),
                        parsePacman(ExecutingCommand.runNative("pacman -Qu"), installedApps.get()));
            default:
                break;
        }
        return AvailableUpdates.NONE;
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
     * installed applications.
     *
     * @param all           the output listing every update
     * @param security      the output listing the security updates
     * @param installedApps the installed applications
     * @return the updates
     */
    static List<SoftwareUpdate> parseDnf(List<String> all, List<String> security, List<ApplicationInfo> installedApps) {
        Set<String> securityKeys = new HashSet<>();
        for (String[] fields : dnfEntries(security)) {
            securityKeys.add(fields[0] + ' ' + fields[1]);
        }
        Map<String, String> installed = installedVersions(installedApps);
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String[] fields : dnfEntries(all)) {
            int dot = fields[0].lastIndexOf('.');
            String name = fields[0].substring(0, dot);
            String arch = fields[0].substring(dot + 1);
            Classification classification = securityKeys.contains(fields[0] + ' ' + fields[1]) ? Classification.SECURITY
                    : Classification.OTHER;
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
     * Gets when apt last checked its repositories: Ubuntu's success stamp where it exists, which a failed refresh does
     * not touch, and otherwise when the index directory last changed. apt keeps each index file's server timestamp, and
     * a failed refresh touches its {@code partial} directory, so neither of those is used.
     *
     * @param lists        the path of apt's index directory
     * @param successStamp the path of Ubuntu's update success stamp
     * @return the time in milliseconds since the epoch, or 0 if neither exists
     */
    static long aptLastChecked(String lists, String successStamp) {
        return Math.max(new File(successStamp).lastModified(), new File(lists).lastModified());
    }

    /**
     * Gets when dnf last checked its repositories, the latest of the times its repositories' primary metadata was
     * touched, which dnf 4 and dnf 5 do whenever they check a repository, whether or not it changed.
     *
     * @param caches the paths of dnf's cache directories
     * @return the time in milliseconds since the epoch, or 0 if no metadata was found
     */
    static long dnfLastChecked(String... caches) {
        long latest = 0L;
        for (String cache : caches) {
            for (File repo : listFiles(new File(cache), null)) {
                for (File file : listFiles(new File(repo, "repodata"), "primary")) {
                    latest = Math.max(latest, file.lastModified());
                }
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
