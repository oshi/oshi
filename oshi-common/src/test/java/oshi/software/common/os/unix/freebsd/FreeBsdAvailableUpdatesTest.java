/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.freebsd;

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
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.ApplicationInfo;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class FreeBsdAvailableUpdatesTest {

    // pkg upgrade -n -U as a non-root user on FreeBSD 15.1 after moving from the quarterly to the latest packages,
    // trimmed; pkg checks the available version against the vulnerability list for (vulnerable!)
    private static final List<String> PLAN = """
            Checking for upgrades (115 candidates): .......... done
            Processing candidates (115 candidates): .......... done
            The following 115 package(s) will be affected (of 0 checked):

            Installed packages to be UPGRADED:
            \tFreeBSD-bsnmp: 15.1p5 -> 15.1p8 [FreeBSD-base]
            \tbrotli: 1.2.1_1,1 -> 1.2.1_2,1 [FreeBSD-ports]
            \tpython312: 3.12.15 -> 3.12.16_1 [FreeBSD-ports] (vulnerable!)
            \tzstd: 1.5.7_2 -> 1.5.7_3 [FreeBSD-ports]

            Installed packages to be REINSTALLED:
            \tcurl-8.23.0_1 [FreeBSD-ports] (options changed)

            Number of packages to be upgraded: 115

            623 MiB to be downloaded.
            WARNING: 2 package(s) have known vulnerabilities
            """.lines().toList();

    private static final List<ApplicationInfo> INSTALLED = List.of(
            new ApplicationInfo("FreeBSD-bsnmp", "15.1p5", "re@FreeBSD.org", 0L,
                    Map.of("architecture", "FreeBSD:15:amd64")),
            new ApplicationInfo("brotli", "1.2.1_1,1", "", 0L, Map.of("architecture", "FreeBSD:15:amd64")),
            new ApplicationInfo("python312", "3.12.15", "", 0L, Map.of("architecture", "FreeBSD:15:amd64")),
            new ApplicationInfo("zstd", "1.5.7_2", "", 0L, Map.of("architecture", "FreeBSD:15:amd64")));

    @Test
    void testParsePkgUpgradeWithVulnerabilityList() {
        // pkg audit -q from the same system lists the installed versions
        List<SoftwareUpdate> updates = FreeBsdAvailableUpdates.parsePkgUpgrade(PLAN,
                Set.of("zstd-1.5.7_2", "python312-3.12.15"), INSTALLED);

        assertThat(updates, hasSize(4));
        assertUpdate(updates.get(0), "FreeBSD-bsnmp", "15.1p5", "15.1p8", Classification.OTHER, "FreeBSD-base");
        assertUpdate(updates.get(1), "brotli", "1.2.1_1,1", "1.2.1_2,1", Classification.OTHER, "FreeBSD-ports");
        // Vulnerable before and after, so upgrading fixes no known vulnerability
        assertUpdate(updates.get(2), "python312", "3.12.15", "3.12.16_1", Classification.OTHER, "FreeBSD-ports");
        assertUpdate(updates.get(3), "zstd", "1.5.7_2", "1.5.7_3", Classification.SECURITY, "FreeBSD-ports");
        assertThat(updates.get(3).getAdditionalInfo().get("architecture"), is("FreeBSD:15:amd64"));
    }

    @Test
    void testParsePkgUpgradeWithoutVulnerabilityList() {
        List<SoftwareUpdate> updates = FreeBsdAvailableUpdates.parsePkgUpgrade(PLAN, null, Collections.emptyList());

        assertThat(updates, hasSize(4));
        for (SoftwareUpdate update : updates) {
            assertThat(update.getClassification(), is(Classification.UNKNOWN));
        }
        assertThat("No installed application to take the architecture from",
                updates.get(0).getAdditionalInfo().keySet(), is(Set.of("repository")));
    }

    @Test
    void testParsePkgUpgradeUpToDate() {
        List<String> lines = """
                Checking for upgrades (1 candidates): . done
                Processing candidates (1 candidates): . done
                Checking integrity... done (0 conflicting)
                Your packages are up to date.
                """.lines().toList();
        assertThat(FreeBsdAvailableUpdates.parsePkgUpgrade(lines, Set.of(), INSTALLED), is(empty()));
        assertThat(FreeBsdAvailableUpdates.parsePkgUpgrade(Collections.emptyList(), null, INSTALLED), is(empty()));
    }

    @Test
    void testPkgLastCheckedReadsRepositoryDirectories(@TempDir Path dir) throws IOException {
        Path base = Files.createDirectories(dir.resolve("FreeBSD-base"));
        Path ports = Files.createDirectories(dir.resolve("FreeBSD-ports"));
        Path stray = Files.createFile(dir.resolve("stray"));
        Files.setLastModifiedTime(base, FileTime.fromMillis(3_000_000L));
        Files.setLastModifiedTime(ports, FileTime.fromMillis(5_000_000L));
        Files.setLastModifiedTime(stray, FileTime.fromMillis(9_000_000L));

        assertThat(FreeBsdAvailableUpdates.pkgLastChecked(dir.toString()), is(5_000_000L));
        assertThat(FreeBsdAvailableUpdates.pkgLastChecked(dir.resolve("none").toString()), is(0L));
    }

    private static void assertUpdate(SoftwareUpdate update, String name, String installed, String available,
            Classification classification, String repository) {
        assertThat(update.getName(), is(name));
        assertThat(update.getInstalledVersion(), is(installed));
        assertThat(update.getAvailableVersion(), is(available));
        assertThat(update.getClassification(), is(classification));
        assertThat(update.getAdditionalInfo().get("repository"), is(repository));
    }
}
