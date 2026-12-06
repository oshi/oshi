/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class UpdateQueriesTest {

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
}
