/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.platform.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import com.sun.jna.Native;
import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;

import oshi.software.os.unix.solaris.SolarisOperatingSystemJNA;
import oshi.util.platform.unix.solaris.KstatUtil.KstatChain;

@EnabledOnOs(OS.SOLARIS)
class KstatUtilTest {

    @Test
    void testLookupAllMatchesFullWalk() {
        try (KstatChain kc = KstatUtil.openChain()) {
            List<String> found = new ArrayList<>();
            for (Kstat ksp : kc.lookupAll("cpu", -1, "sys")) {
                found.add(describe(ksp));
            }
            // The same search with every entry read as a full structure
            List<String> expected = new ArrayList<>();
            Kstat first = kc.lookup("cpu", -1, "sys");
            for (Kstat ksp = first; ksp != null; ksp = ksp.next()) {
                if ("cpu".equals(Native.toString(ksp.ks_module, StandardCharsets.US_ASCII))
                        && "sys".equals(Native.toString(ksp.ks_name, StandardCharsets.US_ASCII))) {
                    expected.add(describe(ksp));
                }
            }
            assertThat(found, is(not(empty())));
            assertThat(found, contains(expected.toArray()));
        }
    }

    @Test
    void testQueryKstat2ListRepeats() {
        if (SolarisOperatingSystemJNA.HAS_KSTAT2) {
            // The second query looks up only the instances the first one found
            int first = KstatUtil.queryKstat2List("kstat:/system/cpu/", "/sys", "intr").size();
            int second = KstatUtil.queryKstat2List("kstat:/system/cpu/", "/sys", "intr").size();
            assertThat(first, is(not(0)));
            assertThat(second, is(first));
        }
    }

    private static String describe(Kstat ksp) {
        return Native.toString(ksp.ks_module, StandardCharsets.US_ASCII) + ":" + ksp.ks_instance + ":"
                + Native.toString(ksp.ks_name, StandardCharsets.US_ASCII);
    }
}
