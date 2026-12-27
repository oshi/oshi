/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.software.os.ApplicationInfo;

class AixInstalledAppsTest {

    private static final String HEADER = "#Package Name:Fileset:Level";
    private static final String RPM = "bash:bash-5.0.18-1:5.0.18-1: : :C:R:The GNU Bourne Again shell:"
            + " :/bin/rpm -e bash: : : : :0: :(none):";

    @Test
    void testParseRpmBuildDate() {
        assertRpmBuildDate("Fri Sep 18 15:53:11 2020", 18);
    }

    @Test
    void testParseSpacePaddedRpmBuildDate() {
        assertRpmBuildDate("Fri Sep  4 15:53:11 2020", 4);
    }

    @Test
    void testParseZeroPaddedRpmBuildDate() {
        assertRpmBuildDate("Fri Sep 04 15:53:11 2020", 4);
    }

    private static void assertRpmBuildDate(String buildDate, int dayOfMonth) {
        List<ApplicationInfo> apps = AixInstalledApps.parseAixAppInfo(List.of(HEADER, RPM + buildDate));
        assertThat(apps, hasSize(1));
        ApplicationInfo bash = apps.get(0);
        assertThat(bash.getName(), is("bash"));
        assertThat(bash.getVersion(), is("5.0.18-1"));
        assertThat(bash.getTimestamp(), is(LocalDateTime.of(2020, Month.SEPTEMBER, dayOfMonth, 15, 53, 11)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()));
    }

    @Test
    void testParseRpmWithNoBuildDate() {
        List<ApplicationInfo> apps = AixInstalledApps.parseAixAppInfo(List.of(HEADER, RPM));
        assertThat(apps, hasSize(1));
        assertThat(apps.get(0).getTimestamp(), is(0L));
    }

    @Test
    void testIgnoreShortRows() {
        assertThat(AixInstalledApps.parseAixAppInfo(List.of(HEADER, "", "bash:bash-5.0.18-1:5.0.18-1")), is(empty()));
    }
}
