/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.sameInstance;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class UpdateQueriesTest {

    private static final List<SoftwareUpdate> UPDATES = List.of(
            UpdateQueries.update("brotli", "1.2.1_1,1", "1.2.1_2,1", Classification.UNKNOWN, null, null),
            UpdateQueries.update("curl", null, "8.23.0", Classification.UNKNOWN, null, null),
            UpdateQueries.update("zstd", "1.5.7_2", "1.5.7_3", Classification.UNKNOWN, null, null));

    /** Runs a shell script as the audit command; the packages to audit are its positional parameters. */
    private static List<Classification> classifyByAudit(String script) {
        return UpdateQueries
                .classifyByAudit(UPDATES, new String[] { "sh", "-c", script, "audit" },
                        line -> line.startsWith("vulnerable ") ? line.substring("vulnerable ".length()) : null)
                .stream().map(SoftwareUpdate::getClassification).toList();
    }

    private static AvailableUpdates queryNames(String script, int... successStatuses) {
        return UpdateQueries.query(1234L, new String[] { "sh", "-c", script }, lines -> lines.stream()
                .map(name -> UpdateQueries.update(name, null, "2.0", Classification.UNKNOWN, null, null)).toList(),
                successStatuses);
    }

    @Test
    void testClassify() {
        // pkg audit -q on FreeBSD 15.1, run on the installed and the available version of each update
        List<SoftwareUpdate> updates = List.of(
                UpdateQueries.update("brotli", "1.2.1_1,1", "1.2.1_2,1", Classification.UNKNOWN, null, null),
                UpdateQueries.update("python312", "3.12.15", "3.12.16_1", Classification.UNKNOWN, null, null),
                UpdateQueries.update("zstd", "1.5.7_2", "1.5.7_3", Classification.UNKNOWN, null, null),
                UpdateQueries.update("curl", null, "8.23.0", Classification.UNKNOWN, null, null));
        Set<String> vulnerable = Set.of("python312-3.12.15", "python312-3.12.16_1", "zstd-1.5.7_2");

        List<SoftwareUpdate> classified = UpdateQueries.classify(updates, vulnerable);

        assertThat(classified.stream().map(SoftwareUpdate::getClassification).toList(), contains(Classification.OTHER,
                // Vulnerable before and after, so upgrading fixes no known vulnerability
                Classification.OTHER, Classification.SECURITY,
                // The installed version is not known, so neither is whether the update fixes anything
                Classification.UNKNOWN));
        assertThat(classified.get(2).getInstalledVersion(), is("1.5.7_2"));
        assertThat(classified.get(2).getAvailableVersion(), is("1.5.7_3"));
    }

    @Test
    void testUpdateOmitsUnknownKeys() {
        assertThat(UpdateQueries.update("perl", "5.42.3", "5.44.0nb2", Classification.UNKNOWN, null, null)
                .getAdditionalInfo(), is(anEmptyMap()));
        assertThat(
                UpdateQueries.update("zstd", "1.5.7_2", "1.5.7_3", Classification.UNKNOWN, "FreeBSD:15:amd64",
                        "FreeBSD-ports").getAdditionalInfo(),
                is(Map.of("architecture", "FreeBSD:15:amd64", "repository", "FreeBSD-ports")));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testClassifyByAudit() {
        // Finds the installed zstd vulnerable and the available one not, and fails if asked about curl, whose installed
        // version is not known
        assertThat(
                classifyByAudit("case $* in *curl*) exit 2;;"
                        + " *zstd-1.5.7_2*) echo vulnerable zstd-1.5.7_2; exit 1;; *) exit 0;; esac"),
                contains(Classification.OTHER, Classification.UNKNOWN, Classification.SECURITY));
        assertThat("no vulnerable packages", classifyByAudit("exit 0"),
                contains(Classification.OTHER, Classification.UNKNOWN, Classification.OTHER));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testFailedAuditLeavesUpdatesUnclassified() {
        // Status 1 is also how the audit reports that it cannot read its vulnerability list
        assertThat("status 1 naming no package", classifyByAudit("exit 1"), everyItem(is(Classification.UNKNOWN)));
        assertThat("status 1 with other output", classifyByAudit("echo 'no vulnerability list'; exit 1"),
                everyItem(is(Classification.UNKNOWN)));
        assertThat("other status", classifyByAudit("echo 'vulnerable zstd-1.5.7_2'; exit 2"),
                everyItem(is(Classification.UNKNOWN)));
        assertThat("available versions not audited",
                classifyByAudit("case $* in *zstd-1.5.7_2*) echo vulnerable zstd-1.5.7_2;; esac; exit 1"),
                everyItem(is(Classification.UNKNOWN)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testQuery() {
        AvailableUpdates updates = queryNames("echo curl; echo zstd; exit 100", 0, 100);
        assertThat(updates.getLastChecked(), is(1234L));
        assertThat(updates.getUpdates().stream().map(SoftwareUpdate::getName).toList(), contains("curl", "zstd"));

        // Success with no output still reports when the updates were last checked
        assertThat(queryNames("exit 0", 0), is(new AvailableUpdates(1234L, null)));
        assertThat("failed query", queryNames("echo curl; exit 1", 0, 100), is(sameInstance(AvailableUpdates.NONE)));
    }
}
