/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
