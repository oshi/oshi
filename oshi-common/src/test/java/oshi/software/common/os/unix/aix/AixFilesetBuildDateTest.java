/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.software.os.ApplicationInfo;

class AixFilesetBuildDateTest {

    private static final String HEADER = "#Package Name:Fileset:Level";
    private static final String FILESET = "devices.chrp.IBM.lhca:devices.chrp.IBM.lhca.rte:7.1.5.30: : :C:F:"
            + "Infiniband Logical HCA Runtime Environment: : : : : : :0:0:/:";

    @Test
    void testParseFilesetBuildWeek() {
        assertFilesetBuildWeek("1125", LocalDate.of(2011, Month.JUNE, 20));
        assertFilesetBuildWeek("2053", LocalDate.of(2020, Month.DECEMBER, 28));
        assertFilesetBuildWeek("2001", LocalDate.of(2019, Month.DECEMBER, 30));
    }

    private static void assertFilesetBuildWeek(String buildDate, LocalDate monday) {
        List<ApplicationInfo> apps = AixInstalledApps.parseAixAppInfo(List.of(HEADER, FILESET + buildDate));
        assertThat(apps, hasSize(1));
        assertThat(apps.get(0).getTimestamp(),
                is(monday.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()));
    }

    @Test
    void testIgnoreInvalidFilesetBuildWeek() {
        List<ApplicationInfo> apps = AixInstalledApps.parseAixAppInfo(List.of(HEADER, FILESET + "2153"));
        assertThat(apps, hasSize(1));
        assertThat(apps.get(0).getTimestamp(), is(0L));
    }
}
