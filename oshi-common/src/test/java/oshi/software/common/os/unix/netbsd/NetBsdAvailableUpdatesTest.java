/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.software.os.ApplicationInfo;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class NetBsdAvailableUpdatesTest {

    private static final String REPO = "https://cdn.netbsd.org/pub/pkgsrc/packages/NetBSD/aarch64/10.1/All";

    // sqlite3 -readonly /var/db/pkgin/pkgin.db "SELECT PKGNAME, PKGVERS, REPOSITORY FROM REMOTE_PKG;" on NetBSD 10.1,
    // trimmed, with an older copy of perl as a second repository would offer it
    private static final List<String> AVAILABLE = List.of("curl|8.23.0|" + REPO, "git-perlscripts|2.55.0nb1|" + REPO,
            "glib2|2.88.3nb1|" + REPO, "p5-Socket6|0.29nb8|" + REPO, "perl|5.44.0nb2|" + REPO,
            "perl|5.42.3|https://example.org/older/All");

    // pkg_info after installing from the 10.0_2026Q2 packages and moving to 10.1
    private static final List<ApplicationInfo> INSTALLED = List.of(app("curl", "8.23.0"),
            app("git-perlscripts", "2.54.0"), app("glib2", "2.88.1"), app("p5-Socket6", "0.29nb7"),
            app("perl", "5.42.3"), app("pkgin", "26.4.0"));

    @Test
    void testNewer() {
        List<SoftwareUpdate> updates = NetBsdAvailableUpdates.newer(INSTALLED, AVAILABLE);

        assertThat(updates, hasSize(4));
        assertUpdate(updates.get(0), "git-perlscripts", "2.54.0", "2.55.0nb1");
        assertUpdate(updates.get(1), "glib2", "2.88.1", "2.88.3nb1");
        assertUpdate(updates.get(2), "p5-Socket6", "0.29nb7", "0.29nb8");
        assertUpdate(updates.get(3), "perl", "5.42.3", "5.44.0nb2");
    }

    @Test
    void testNewerEmptyAndMalformed() {
        assertThat(NetBsdAvailableUpdates.newer(INSTALLED, Collections.emptyList()), is(empty()));
        assertThat(NetBsdAvailableUpdates.newer(Collections.emptyList(), AVAILABLE), is(empty()));
        assertThat(NetBsdAvailableUpdates.newer(INSTALLED, List.of("perl|5.44.0", "|9.0|" + REPO, "perl||" + REPO)),
                is(empty()));
        List<SoftwareUpdate> noRepository = NetBsdAvailableUpdates.newer(INSTALLED, List.of("perl|5.44.0|"));
        assertThat(noRepository, hasSize(1));
        assertThat(noRepository.get(0).getAdditionalInfo(), is(Map.of()));
    }

    @Test
    void testCompareVersions() {
        String[][] olderNewer = { { "2.54.0", "2.55.0nb1" }, { "0.29nb7", "0.29nb8" }, { "1.75nb9", "1.75nb10" },
                { "2.88.1", "2.88.3nb1" }, { "1.0alpha1", "1.0beta1" }, { "1.0beta2", "1.0rc1" }, { "1.0pre1", "1.0" },
                { "1.0rc1", "1.0" }, { "1.0", "1.0a" }, { "1.0a", "1.0b" }, { "9.1", "10.0" }, { "1.2.1", "1.2.1.1" },
                { "20260101", "20261231" } };
        for (String[] pair : olderNewer) {
            assertThat(pair[0] + " < " + pair[1], NetBsdAvailableUpdates.compareVersions(pair[0], pair[1]),
                    is(lessThan(0)));
            assertThat(pair[1] + " > " + pair[0], NetBsdAvailableUpdates.compareVersions(pair[1], pair[0]),
                    is(greaterThan(0)));
        }
        String[][] same = { { "1.0", "1.0" }, { "1.0", "1.0.0" }, { "1.0pl1", "1.0.1" }, { "1.0_1", "1.0.1" },
                { "1.0RC1", "1.0rc1" }, { "5.42.3nb0", "5.42.3" } };
        for (String[] pair : same) {
            assertThat(pair[0] + " == " + pair[1], NetBsdAvailableUpdates.compareVersions(pair[0], pair[1]), is(0));
        }
    }

    @Test
    void testPkginLastChecked() {
        // sqlite3 -readonly /var/db/pkgin/pkgin.db "SELECT MAX(REPO_MTIME) FROM REPOS;"
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(List.of("1796500940")), is(1_796_500_940_000L));
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(List.of("")), is(0L));
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(Collections.emptyList()), is(0L));
        assertThat(NetBsdAvailableUpdates.pkginLastChecked(null), is(0L));
    }

    private static ApplicationInfo app(String name, String version) {
        return new ApplicationInfo(name, version, "", 0L, Collections.emptyMap());
    }

    private static void assertUpdate(SoftwareUpdate update, String name, String installed, String available) {
        assertThat(update.getName(), is(name));
        assertThat(update.getInstalledVersion(), is(installed));
        assertThat(update.getAvailableVersion(), is(available));
        assertThat(update.getClassification(), is(Classification.UNKNOWN));
        assertThat(update.getAdditionalInfo(), is(Map.of("repository", REPO)));
    }
}
