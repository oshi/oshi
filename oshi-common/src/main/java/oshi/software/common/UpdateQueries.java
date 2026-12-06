/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;
import oshi.util.ExecutingCommand;

/**
 * Helpers shared by the platforms that read available updates from a package manager.
 */
@ThreadSafe
public final class UpdateQueries {

    /** The additional-info key holding a package's architecture, as installed applications use it. */
    public static final String ARCHITECTURE = "architecture";
    /** The additional-info key holding the repository that offers an update. */
    public static final String REPOSITORY = "repository";

    private UpdateQueries() {
    }

    /**
     * Runs an update query and pairs its result with the last-checked time. The time is read by the caller before the
     * query runs, so that a refresh finishing during the query can make the time older than the list, but never newer.
     *
     * @param lastChecked     the last-checked time, read before the query runs
     * @param cmd             the query
     * @param parse           parses the query's output
     * @param successStatuses the exit statuses that mean the query succeeded
     * @return the available updates, or {@link AvailableUpdates#NONE} if the query failed
     */
    public static AvailableUpdates query(long lastChecked, String[] cmd,
            Function<List<String>, List<SoftwareUpdate>> parse, int... successStatuses) {
        List<String> lines = ExecutingCommand.runNativeIfSucceeded(cmd, successStatuses);
        return lines == null ? AvailableUpdates.NONE : new AvailableUpdates(lastChecked, parse.apply(lines));
    }

    /**
     * Creates an update, recording its architecture and repository where they are known.
     *
     * @param name             the package name
     * @param installedVersion the installed version, or {@code null} if not known
     * @param availableVersion the version the update would install
     * @param classification   whether the update is a security update
     * @param arch             the package's architecture, or {@code null} to record none, for a platform whose
     *                         installed applications record none
     * @param repository       the repository offering the update, or {@code null} if not known
     * @return the update
     */
    public static SoftwareUpdate update(String name, @Nullable String installedVersion, String availableVersion,
            Classification classification, @Nullable String arch, @Nullable String repository) {
        Map<String, String> additionalInfo = new LinkedHashMap<>();
        if (arch != null) {
            additionalInfo.put(ARCHITECTURE, arch);
        }
        if (repository != null) {
            additionalInfo.put(REPOSITORY, repository);
        }
        return new SoftwareUpdate(name, installedVersion, availableVersion, classification, additionalInfo);
    }

    /**
     * Classifies updates with a vulnerability audit, run on the installed and on the available versions, as
     * {@code name-version}. An update is a security update when the installed version is vulnerable and the available
     * version is not. An update whose installed version is not known is left unclassified, as are all of them if the
     * audit fails. The two sets of versions are audited separately, since {@code pkg audit} checks only the first
     * version it is given of each package.
     *
     * @param updates    the updates, with an unknown classification
     * @param audit      the audit command, to which the packages are appended
     * @param vulnerable parses a line of the audit's output into the {@code name-version} it reports vulnerable, or
     *                   {@code null} for a line that reports none
     * @return the updates, classified
     */
    public static List<SoftwareUpdate> classifyByAudit(List<SoftwareUpdate> updates, String[] audit,
            Function<String, @Nullable String> vulnerable) {
        List<String> installed = new ArrayList<>();
        List<String> available = new ArrayList<>();
        for (SoftwareUpdate update : updates) {
            if (!update.getInstalledVersion().isEmpty()) {
                installed.add(update.getName() + '-' + update.getInstalledVersion());
                available.add(update.getName() + '-' + update.getAvailableVersion());
            }
        }
        if (installed.isEmpty()) {
            return updates;
        }
        Set<String> found = audit(audit, installed, vulnerable);
        Set<String> foundAvailable = found == null ? null : audit(audit, available, vulnerable);
        if (found == null || foundAvailable == null) {
            return updates;
        }
        found.addAll(foundAvailable);
        return classify(updates, found);
    }

    /**
     * Runs a vulnerability audit. The audit is expected to exit with 0 when it finds nothing and with 1 both when it
     * finds a vulnerable package and when it cannot read its vulnerability list, as {@code pkg audit} and
     * {@code pkg_admin audit-pkg} do. A status 1 that names no vulnerable package is ambiguous, so when nothing is
     * found the audit is run again and trusted only if it exits with 0.
     *
     * @return the vulnerable packages, or {@code null} if the audit failed
     */
    private static @Nullable Set<String> audit(String[] audit, List<String> packages,
            Function<String, @Nullable String> vulnerable) {
        List<String> cmd = new ArrayList<>(Arrays.asList(audit));
        cmd.addAll(packages);
        String[] cmdArray = cmd.toArray(new String[0]);
        List<String> lines = ExecutingCommand.runNativeIfSucceeded(cmdArray, 0, 1);
        if (lines == null) {
            return null;
        }
        Set<String> found = new HashSet<>();
        for (String line : lines) {
            String pkg = vulnerable.apply(line);
            if (pkg != null) {
                found.add(pkg);
            }
        }
        if (found.isEmpty() && ExecutingCommand.runNativeIfSucceeded(cmdArray, 0) == null) {
            return null;
        }
        return found;
    }

    /**
     * Classifies updates from the set of vulnerable packages. An update is a security update when the installed version
     * is vulnerable and the available version is not; an update whose installed version is not known stays
     * unclassified.
     *
     * @param updates    the updates
     * @param vulnerable the vulnerable packages, as {@code name-version}
     * @return the updates, classified
     */
    static List<SoftwareUpdate> classify(List<SoftwareUpdate> updates, Set<String> vulnerable) {
        List<SoftwareUpdate> classified = new ArrayList<>();
        for (SoftwareUpdate update : updates) {
            Classification classification = Classification.UNKNOWN;
            if (!update.getInstalledVersion().isEmpty()) {
                boolean fixes = vulnerable.contains(update.getName() + '-' + update.getInstalledVersion())
                        && !vulnerable.contains(update.getName() + '-' + update.getAvailableVersion());
                classification = fixes ? Classification.SECURITY : Classification.OTHER;
            }
            classified.add(new SoftwareUpdate(update.getName(), update.getInstalledVersion(),
                    update.getAvailableVersion(), classification, update.getAdditionalInfo()));
        }
        return classified;
    }

    /**
     * Lists a directory.
     *
     * @param dir the directory
     * @return its entries, or an empty array if it does not exist or cannot be read
     */
    public static File[] listFiles(File dir) {
        File[] files = dir.listFiles();
        return files == null ? new File[0] : files;
    }
}
