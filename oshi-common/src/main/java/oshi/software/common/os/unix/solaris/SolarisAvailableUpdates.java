/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.solaris;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.UpdateQueries;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * Reads the updates available from the Image Packaging System of Solaris and illumos, from the catalogs it last
 * fetched. Neither command used here refreshes a catalog or needs privilege.
 */
@ThreadSafe
public final class SolarisAvailableUpdates {

    /** The image's publishers, each with a {@code last_refreshed} file. */
    private static final String PUBLISHERS = "/var/pkg/publisher";

    private SolarisAvailableUpdates() {
    }

    /**
     * Queries the available updates from {@code pkg}.
     *
     * @return the available updates, or {@link AvailableUpdates#NONE} if {@code pkg} could not be queried
     */
    public static AvailableUpdates queryAvailableUpdates() {
        long lastChecked = pkgLastChecked(PUBLISHERS);
        // --no-refresh keeps pkg from refreshing the catalogs, which it otherwise does when it can. pkg list exits with
        // 1
        // both when no package has an update and when it fails
        List<String> upgradable = ExecutingCommand
                .runNativeIfSucceeded(new String[] { "pkg", "list", "-Huv", "--no-refresh" }, 0, 1);
        if (upgradable == null) {
            return AvailableUpdates.NONE;
        }
        List<ApplicationInfo> installed = SolarisInstalledApps.parsePkgList(upgradable);
        if (installed.isEmpty()) {
            // So when it lists nothing, confirm that pkg works by listing pkg itself, which every image has installed
            return ExecutingCommand.runNativeIfSucceeded(
                    new String[] { "pkg", "list", "-H", "--no-refresh", "package/pkg" }, 0) == null
                            ? AvailableUpdates.NONE
                            : new AvailableUpdates(lastChecked, null);
        }
        // -n lists the newest version the catalogs hold of each package named
        List<String> cmd = new ArrayList<>();
        cmd.add("pkg");
        cmd.add("list");
        cmd.add("-Hnv");
        cmd.add("--no-refresh");
        for (ApplicationInfo app : installed) {
            cmd.add(app.getName());
        }
        List<String> newest = ExecutingCommand.runNativeIfSucceeded(cmd.toArray(new String[0]), 0);
        if (newest == null) {
            return AvailableUpdates.NONE;
        }
        return new AvailableUpdates(lastChecked, toUpdates(installed, SolarisInstalledApps.parsePkgList(newest)));
    }

    /**
     * Pairs each installed package that {@code pkg list -Huv} lists with the newest version {@code pkg list -Hnv} lists
     * for it. A package is often republished with only a newer timestamp in its FMRI, as OmniOS does for its core
     * packages, so the versions are compared with their timestamps, and shown with them when that is all that differs.
     * When more than one publisher offers a package, the newest version from the publisher it was installed from is
     * taken, as pkg updates a package only from that publisher unless it is made non-sticky. IPS reports nothing about
     * security, so the classification is unknown.
     *
     * @param installed the installed packages that have a newer version, as parsed from {@code pkg list -Huv}
     * @param newest    the newest version of each, as parsed from {@code pkg list -Hnv}
     * @return the updates
     */
    static List<SoftwareUpdate> toUpdates(List<ApplicationInfo> installed, List<ApplicationInfo> newest) {
        Map<String, ApplicationInfo> byPublisher = new HashMap<>();
        Map<String, ApplicationInfo> byName = new HashMap<>();
        for (ApplicationInfo app : newest) {
            byPublisher.putIfAbsent(app.getVendor() + '/' + app.getName(), app);
            byName.putIfAbsent(app.getName(), app);
        }
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (ApplicationInfo app : installed) {
            ApplicationInfo available = byPublisher.get(app.getVendor() + '/' + app.getName());
            if (available == null) {
                available = byName.get(app.getName());
            }
            String installedFmri = fmriVersion(app);
            String availableFmri = available == null ? "" : fmriVersion(available);
            if (available != null && !availableFmri.equals(installedFmri)) {
                boolean sameVersion = available.getVersion().equals(app.getVersion());
                // The installed applications record no architecture, so the update records none either
                updates.add(UpdateQueries.update(app.getName(), sameVersion ? installedFmri : app.getVersion(),
                        sameVersion ? availableFmri : available.getVersion(), Classification.UNKNOWN, null,
                        available.getVendor()));
            }
        }
        return updates;
    }

    /** The version and timestamp of a package's FMRI, as in {@code 0.5.11-151060.0:20261103T094152Z}. */
    private static String fmriVersion(ApplicationInfo app) {
        String fmri = ParseUtil.getStringValueOrEmpty(app.getAdditionalInfo().get("fmri"));
        return fmri.substring(fmri.indexOf('@') + 1);
    }

    /**
     * Gets when a publisher's catalog was last refreshed, the latest time a publisher's {@code last_refreshed} file was
     * written. pkg writes it on every successful refresh, changed or not, and not on a failed one.
     *
     * @param publishers the path of the image's publisher directory
     * @return the time in milliseconds since the epoch, or 0 if no publisher was found
     */
    static long pkgLastChecked(String publishers) {
        long latest = 0L;
        for (File publisher : UpdateQueries.listFiles(new File(publishers))) {
            latest = Math.max(latest, new File(publisher, "last_refreshed").lastModified());
        }
        return latest;
    }
}
