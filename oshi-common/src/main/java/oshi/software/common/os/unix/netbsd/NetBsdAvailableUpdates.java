/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.UpdateQueries;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * Reads the updates available from pkgin, the binary package manager most NetBSD systems use over pkgsrc's package
 * tools, from the package summaries it last fetched. None of the commands used here fetches anything or needs
 * privilege. Without pkgin there is no offline record of newer packages, and no updates are reported.
 */
@ThreadSafe
public final class NetBsdAvailableUpdates {

    /** pkgin's database, holding the installed and the available packages. */
    private static final String PKGIN_DB = "/var/db/pkgin/pkgin.db";

    /** A line of {@code pkg_admin audit-pkg}: {@code Package name-version has a ... vulnerability, see ...}. */
    private static final Pattern VULNERABLE = Pattern.compile("^Package (\\S+) has ");

    private NetBsdAvailableUpdates() {
    }

    /**
     * Queries the available updates from pkgin.
     *
     * @param pkgDb         the package database directory, which holds the vulnerability list
     * @param installedApps supplies the installed applications, used to fill in each update's installed version
     * @return the available updates, or {@link AvailableUpdates#NONE} if pkgin is not installed or could not be queried
     */
    public static AvailableUpdates queryAvailableUpdates(String pkgDb, Supplier<List<ApplicationInfo>> installedApps) {
        if (!new File(PKGIN_DB).exists()) {
            return AvailableUpdates.NONE;
        }
        long lastChecked = pkginLastChecked(ExecutingCommand.runNativeIfSucceeded(
                new String[] { "sqlite3", "-readonly", PKGIN_DB, "SELECT MAX(REPO_MTIME) FROM REPOS;" }, 0));
        // -l '<' lists the installed packages that have a newer version, each under the newer version's name
        List<String> newer = ExecutingCommand.runNativeIfSucceeded(new String[] { "pkgin", "-p", "-l", "<", "ls" }, 0);
        if (newer == null) {
            return AvailableUpdates.NONE;
        }
        List<SoftwareUpdate> updates = parsePkginNewer(newer, installedApps.get());
        if (updates.isEmpty() || !new File(pkgDb, "pkg-vulnerabilities").exists()) {
            return new AvailableUpdates(lastChecked, updates);
        }
        List<String> cmd = new ArrayList<>();
        cmd.add("pkg_admin");
        cmd.add("audit-pkg");
        for (SoftwareUpdate update : updates) {
            cmd.add(update.getName() + '-' + update.getInstalledVersion());
            cmd.add(update.getName() + '-' + update.getAvailableVersion());
        }
        // pkg_admin exits with 1 when it finds a vulnerable package
        List<String> audit = ExecutingCommand.runNativeIfSucceeded(cmd.toArray(new String[0]), 0, 1);
        return new AvailableUpdates(lastChecked, audit == null ? updates : classify(updates, audit));
    }

    /**
     * Parses {@code pkgin -p -l '<' ls}, which lists each installed package that has a newer version as
     * {@code name-version;<;comment}, under the newer version. pkgsrc never puts a dash in a version, so the name ends
     * at the last dash. The installed version comes from the installed applications.
     *
     * @param lines         the output of {@code pkgin -p -l '<' ls}
     * @param installedApps the installed applications
     * @return the updates, with an unknown classification
     */
    static List<SoftwareUpdate> parsePkginNewer(List<String> lines, List<ApplicationInfo> installedApps) {
        Map<String, String> installed = new HashMap<>();
        for (ApplicationInfo app : installedApps) {
            installed.putIfAbsent(app.getName(), app.getVersion());
        }
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (String line : lines) {
            String[] fields = line.split(";", 3);
            int dash = fields[0].lastIndexOf('-');
            if (fields.length == 3 && "<".equals(fields[1]) && dash > 0) {
                String name = fields[0].substring(0, dash);
                // The installed applications record no architecture, so the update records none either
                updates.add(UpdateQueries.update(name, installed.get(name), fields[0].substring(dash + 1),
                        Classification.UNKNOWN, null, null));
            }
        }
        return updates;
    }

    /**
     * Classifies updates from {@code pkg_admin audit-pkg}, run on both the installed and the available version of each.
     * An update is a security update when the installed version is vulnerable and the available version is not.
     *
     * @param updates the updates
     * @param audit   the output of {@code pkg_admin audit-pkg}
     * @return the updates, classified
     */
    static List<SoftwareUpdate> classify(List<SoftwareUpdate> updates, List<String> audit) {
        Set<String> vulnerable = new HashSet<>();
        for (String line : audit) {
            Matcher m = VULNERABLE.matcher(line);
            if (m.find()) {
                vulnerable.add(m.group(1));
            }
        }
        List<SoftwareUpdate> classified = new ArrayList<>();
        for (SoftwareUpdate update : updates) {
            boolean fixes = vulnerable.contains(update.getName() + '-' + update.getInstalledVersion())
                    && !vulnerable.contains(update.getName() + '-' + update.getAvailableVersion());
            classified.add(
                    new SoftwareUpdate(update.getName(), update.getInstalledVersion(), update.getAvailableVersion(),
                            fixes ? Classification.SECURITY : Classification.OTHER, update.getAdditionalInfo()));
        }
        return classified;
    }

    /**
     * Gets when a repository's package summary last changed, from the modification time pkgin records for each
     * repository's summary. pkgin records it only when a refresh brings a changed summary, so this may be earlier than
     * the last check but is never later.
     *
     * @param output the output of the {@code sqlite3} query of pkgin's database, or {@code null} if it failed
     * @return the time in milliseconds since the epoch, or 0 if unknown
     */
    static long pkginLastChecked(@Nullable List<String> output) {
        return output == null || output.isEmpty() ? 0L : ParseUtil.parseLongOrDefault(output.get(0).trim(), 0L) * 1000L;
    }
}
