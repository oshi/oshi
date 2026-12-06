/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.software.os.ApplicationInfo;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class NetBsdAvailableUpdatesTest {

    // pkgin -p -l '<' ls as a non-root user on NetBSD 10.1, after moving from the 10.0_2026Q2 packages to 10.1, trimmed
    private static final List<String> NEWER = """
            git-perlscripts-2.55.0nb1;<;Git commands that rely on Perl
            perl-5.44.0nb2;<;Practical Extraction and Report Language
            curl-8.23.0;<;Client that groks URLs
            """.lines().toList();

    // pkg_info on the same system
    private static final List<ApplicationInfo> INSTALLED = List.of(
            new ApplicationInfo("git-perlscripts", "2.54.0", "", 0L, Collections.emptyMap()),
            new ApplicationInfo("perl", "5.42.3", "", 0L, Collections.emptyMap()),
            new ApplicationInfo("curl", "8.21.0", "", 0L, Collections.emptyMap()));

    @Test
    void testParsePkginNewer() {
        List<SoftwareUpdate> updates = NetBsdAvailableUpdates.parsePkginNewer(NEWER, INSTALLED);

        assertThat(updates, hasSize(3));
        assertUpdate(updates.get(0), "git-perlscripts", "2.54.0", "2.55.0nb1", Classification.UNKNOWN);
        assertUpdate(updates.get(1), "perl", "5.42.3", "5.44.0nb2", Classification.UNKNOWN);
        assertThat("pkg_info records no architecture", updates.get(0).getAdditionalInfo(), is(anEmptyMap()));
    }

    @Test
    void testClassifyFromAuditOfBothVersions() {
        // pkg_admin audit-pkg on the installed and the available version of each: the perl lines are from the same
        // system, and the curl line, for the installed version only, is added to cover an update that fixes one
        List<String> audit = """
                Package perl-5.42.3 has a symlink-attack vulnerability, see https://nvd.nist.gov/vuln/detail/CVE-2011-4116
                Package perl-5.44.0nb2 has a symlink-attack vulnerability, see https://nvd.nist.gov/vuln/detail/CVE-2011-4116
                Package curl-8.21.0 has a buffer-overflow vulnerability, see https://curl.se/docs/security.html
                """
                .lines().toList();

        List<SoftwareUpdate> updates = NetBsdAvailableUpdates
                .classify(NetBsdAvailableUpdates.parsePkginNewer(NEWER, INSTALLED), audit);

        assertThat(updates, hasSize(3));
        assertUpdate(updates.get(0), "git-perlscripts", "2.54.0", "2.55.0nb1", Classification.OTHER);
        // Vulnerable before and after, so upgrading fixes no known vulnerability
        assertUpdate(updates.get(1), "perl", "5.42.3", "5.44.0nb2", Classification.OTHER);
        assertUpdate(updates.get(2), "curl", "8.21.0", "8.23.0", Classification.SECURITY);
    }

    @Test
    void testParseEmptyAndMalformed() {
        assertThat(NetBsdAvailableUpdates.parsePkginNewer(Collections.emptyList(), INSTALLED), is(empty()));
        assertThat(
                NetBsdAvailableUpdates.parsePkginNewer(List.of("nodash;<;comment", "curl-8.23.0;=;Client"), INSTALLED),
                is(empty()));
    }

    @Test
    void testPkginLastChecked() {
        // sqlite3 -readonly /var/db/pkgin/pkgin.db "SELECT MAX(REPO_MTIME) FROM REPOS;"
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(List.of("1796500940")), is(1_796_500_940_000L));
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(List.of("")), is(0L));
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(Collections.emptyList()), is(0L));
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(null), is(0L));
    }

    private static void assertUpdate(SoftwareUpdate update, String name, String installed, String available,
            Classification classification) {
        assertThat(update.getName(), is(name));
        assertThat(update.getInstalledVersion(), is(installed));
        assertThat(update.getAvailableVersion(), is(available));
        assertThat(update.getClassification(), is(classification));
        assertThat(update.getAdditionalInfo(), is(Map.of()));
    }
}
