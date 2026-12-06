/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.freebsd;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.UpdateQueries;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;
import oshi.util.ExecutingCommand;

/**
 * Reads the updates available from {@code pkg}, the package manager of FreeBSD and of DragonFly BSD's DPorts, from the
 * repository catalogs it last fetched. Neither command used here updates a catalog or needs privilege.
 */
@ThreadSafe
public final class FreeBsdAvailableUpdates {

    /** pkg's database directory, holding a directory of catalog files for each repository. */
    private static final String PKG_REPOS = "/var/db/pkg/repos";
    /** The vulnerability list {@code pkg audit} reads, fetched by {@code pkg audit -F}. */
    private static final String VULN_XML = "/var/db/pkg/vuln.xml";

    /** The heading of the upgrades in a {@code pkg upgrade} plan. */
    private static final String UPGRADED = "Installed packages to be UPGRADED:";
    /**
     * An upgrade in the plan: {@code name: installed -> available [repository]}, then, from some versions of pkg,
     * {@code (vulnerable!)} if the available version is itself vulnerable, which the audit checks instead.
     */
    private static final Pattern UPGRADE = Pattern.compile("^\\s+(\\S+): (\\S+) -> (\\S+)(?: \\[([^\\]]+)\\])?.*$");

    private FreeBsdAvailableUpdates() {
    }

    /**
     * Queries the available updates from {@code pkg}.
     *
     * @param installedApps supplies the installed applications, used to fill in each update's architecture
     * @return the available updates, or {@link AvailableUpdates#NONE} if {@code pkg} could not be queried
     */
    public static AvailableUpdates queryAvailableUpdates(Supplier<List<ApplicationInfo>> installedApps) {
        long lastChecked = pkgLastChecked(PKG_REPOS);
        // -n plans the upgrade without performing it, and -U leaves the catalogs as they are
        List<String> plan = ExecutingCommand.runNativeIfSucceeded(new String[] { "pkg", "upgrade", "-n", "-U" }, 0);
        if (plan == null) {
            return AvailableUpdates.NONE;
        }
        List<SoftwareUpdate> updates = parsePkgUpgrade(plan, installedApps.get());
        if (!new File(VULN_XML).exists()) {
            return new AvailableUpdates(lastChecked, updates);
        }
        // pkg audit checks any package named, installed or not, and -q prints each vulnerable one as name-version
        return new AvailableUpdates(lastChecked, UpdateQueries.classifyByAudit(updates,
                new String[] { "pkg", "audit", "-q" }, line -> line.trim().isEmpty() ? null : line.trim()));
    }

    /**
     * Parses the upgrades in the plan {@code pkg upgrade -n} prints.
     *
     * @param lines         the output of {@code pkg upgrade -n}
     * @param installedApps the installed applications, whose architecture each update takes
     * @return the updates, with an unknown classification
     */
    static List<SoftwareUpdate> parsePkgUpgrade(List<String> lines, List<ApplicationInfo> installedApps) {
        Map<String, String> archs = new HashMap<>();
        for (ApplicationInfo app : installedApps) {
            String arch = app.getAdditionalInfo().get(UpdateQueries.ARCHITECTURE);
            if (arch != null) {
                archs.putIfAbsent(app.getName(), arch);
            }
        }
        List<SoftwareUpdate> updates = new ArrayList<>();
        boolean upgrades = false;
        for (String line : lines) {
            if (!line.startsWith(" ") && !line.startsWith("\t")) {
                upgrades = UPGRADED.equals(line.trim());
                continue;
            }
            Matcher m = UPGRADE.matcher(line);
            if (upgrades && m.matches()) {
                String name = m.group(1);
                updates.add(UpdateQueries.update(name, m.group(2), m.group(3), Classification.UNKNOWN, archs.get(name),
                        m.group(4)));
            }
        }
        return updates;
    }

    /**
     * Gets when a repository catalog last changed, the latest time a repository's directory was modified. pkg writes a
     * changed catalog into it, and touches only its lock file when a catalog is unchanged or a refresh fails, so this
     * may be earlier than the last check but is never later.
     *
     * @param repos the path of pkg's repositories directory
     * @return the time in milliseconds since the epoch, or 0 if no repository was found
     */
    static long pkgLastChecked(String repos) {
        long latest = 0L;
        for (File repo : UpdateQueries.listFiles(new File(repos))) {
            if (repo.isDirectory()) {
                latest = Math.max(latest, repo.lastModified());
            }
        }
        return latest;
    }
}
