/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class SolarisAvailableUpdatesTest {

    @Test
    void testUpdatesFromInstalledAndNewest() {
        // pkg list -Huv then pkg list -Hnv on cfarm's Solaris 11.4 SPARC
        List<String> upgradable = """
                pkg://solaris/consolidation/java-8/java-8-incorporation@1.8.0.503.1-0:20260826T181249Z i--
                pkg://solaris/developer/java/jdk-8@1.8.0.503.1:20260826T181252Z              i--
                pkg://solaris/runtime/java/jre-8@1.8.0.503.1:20260826T181323Z                i--
                """.lines().toList();
        List<String> newest = """
                pkg://solaris/consolidation/java-8/java-8-incorporation@1.8.0.511.9-0:20261009T005054Z ---
                pkg://solaris/developer/java/jdk-8@1.8.0.511.9:20261009T005056Z              ---
                pkg://solaris/runtime/java/jre-8@1.8.0.511.9:20261009T005125Z                ---
                """.lines().toList();

        List<SoftwareUpdate> updates = SolarisAvailableUpdates.toUpdates(SolarisInstalledApps.parsePkgList(upgradable),
                SolarisInstalledApps.parsePkgList(newest));

        assertThat(updates, hasSize(3));
        SoftwareUpdate incorporation = updates.get(0);
        assertThat(incorporation.getName(), is("consolidation/java-8/java-8-incorporation"));
        assertThat(incorporation.getInstalledVersion(), is("1.8.0.503.1-0"));
        assertThat(incorporation.getAvailableVersion(), is("1.8.0.511.9-0"));
        assertThat(incorporation.getClassification(), is(Classification.UNKNOWN));
        assertThat(incorporation.getAdditionalInfo(), is(Map.of("repository", "solaris")));
        assertThat(updates.get(2).getAvailableVersion(), is("1.8.0.511.9"));
    }

    @Test
    void testRepublishedWithNewerTimestampOnly() {
        // OmniOS r151060 republishes its core packages under the same version with a newer timestamp
        List<SoftwareUpdate> updates = SolarisAvailableUpdates.toUpdates(
                SolarisInstalledApps.parsePkgList(
                        List.of("pkg://omnios/SUNWcs@0.5.11-151060.0:20261022T141522Z                         i--")),
                SolarisInstalledApps.parsePkgList(
                        List.of("pkg://omnios/SUNWcs@0.5.11-151060.0:20261130T231402Z                         ---")));

        assertThat(updates, hasSize(1));
        assertThat(updates.get(0).getInstalledVersion(), is("0.5.11-151060.0:20261022T141522Z"));
        assertThat(updates.get(0).getAvailableVersion(), is("0.5.11-151060.0:20261130T231402Z"));
        assertThat(updates.get(0).getAdditionalInfo(), is(Map.of("repository", "omnios")));
    }

    @Test
    void testNewestFromTheInstalledPublisher() {
        // Constructed: two publishers offer vim, and the one listed first is not the one it was installed from
        List<SoftwareUpdate> updates = SolarisAvailableUpdates.toUpdates(
                SolarisInstalledApps.parsePkgList(
                        List.of("pkg://zpub/editor/vim@2.0:20261001T000000Z                               i--")),
                SolarisInstalledApps.parsePkgList(
                        List.of("pkg://apub/editor/vim@1.0:20261101T000000Z                               ---",
                                "pkg://zpub/editor/vim@3.0:20261101T000000Z                               ---")));

        assertThat(updates, hasSize(1));
        assertThat(updates.get(0).getAvailableVersion(), is("3.0"));
        assertThat(updates.get(0).getAdditionalInfo(), is(Map.of("repository", "zpub")));
    }

    @Test
    void testPackageMissingFromNewestOrCurrentIsSkipped() {
        List<SoftwareUpdate> updates = SolarisAvailableUpdates.toUpdates(
                SolarisInstalledApps.parsePkgList(
                        List.of("pkg://solaris/runtime/java/jre-8@1.8.0.511.9:20261009T005125Z                i--",
                                "pkg://solaris/editor/vim@9.1-11.4.96.0.1.227.0:20261001T032447Z               i--")),
                SolarisInstalledApps.parsePkgList(
                        List.of("pkg://solaris/runtime/java/jre-8@1.8.0.511.9:20261009T005125Z                ---")));
        assertThat(updates, is(empty()));
        assertThat(SolarisAvailableUpdates.toUpdates(Collections.emptyList(), Collections.emptyList()), is(empty()));
    }

    @Test
    void testPkgLastCheckedReadsLastRefreshed(@TempDir Path dir) throws IOException {
        Path omnios = Files.createDirectories(dir.resolve("omnios")).resolve("last_refreshed");
        Path extra = Files.createDirectories(dir.resolve("extra.omnios")).resolve("last_refreshed");
        Files.writeString(omnios, "20261206T040453Z");
        Files.writeString(extra, "20261206T040453Z");
        Files.setLastModifiedTime(omnios, FileTime.fromMillis(4_000_000L));
        Files.setLastModifiedTime(extra, FileTime.fromMillis(6_000_000L));
        Files.createDirectories(dir.resolve("never-refreshed"));

        assertThat(SolarisAvailableUpdates.pkgLastChecked(dir.toString()), is(6_000_000L));
        assertThat(SolarisAvailableUpdates.pkgLastChecked(dir.resolve("none").toString()), is(0L));
    }
}
