/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.util.tuples.Pair;

@EnabledOnOs(OS.LINUX)
class LinuxOSProcessTest {

    @Test
    void testParseAffinityMaskHex() {
        assertThat(LinuxOSProcess.parseAffinityMask("pid 3283's current affinity mask: 3"), is(3L));
    }

    @Test
    void testParseAffinityMaskFullHex() {
        assertThat(LinuxOSProcess.parseAffinityMask("pid 9726's current affinity mask: f"), is(15L));
    }

    @Test
    void testParseAffinityMaskMultiCore() {
        assertThat(LinuxOSProcess.parseAffinityMask("pid 1234's current affinity mask: ff"), is(255L));
    }

    @Test
    void testParseAffinityMaskEmpty() {
        assertThat(LinuxOSProcess.parseAffinityMask(""), is(0L));
    }

    @Test
    void testParseAffinityMaskInvalid() {
        assertThat(LinuxOSProcess.parseAffinityMask("no mask here"), is(0L));
    }

    @Test
    void testGetMissingDetailsFillsNameFromStat() {
        Map<String, String> status = new HashMap<>();
        status.put("Name", "");
        status.put("State", "S");
        LinuxOSProcess.getMissingDetails(status, "1234 (java) S 1 1234 1234 0");
        assertThat(status.get("Name"), is("java"));
    }

    @Test
    void testGetMissingDetailsFillsStateFromStat() {
        Map<String, String> status = new HashMap<>();
        status.put("Name", "java");
        status.put("State", "");
        LinuxOSProcess.getMissingDetails(status, "1234 (java) S 1 1234 1234 0");
        assertThat(status.get("State"), is("S"));
    }

    @Test
    void testGetMissingDetailsDoesNotOverwriteExisting() {
        Map<String, String> status = new HashMap<>();
        status.put("Name", "myproc");
        status.put("State", "R");
        LinuxOSProcess.getMissingDetails(status, "1234 (java) S 1 1234 1234 0");
        assertThat(status.get("Name"), is("myproc"));
        assertThat(status.get("State"), is("R"));
    }

    @Test
    void testGetMissingDetailsNullStatusNoException() {
        assertDoesNotThrow(() -> LinuxOSProcess.getMissingDetails(null, "1234 (java) S 1 1234 1234 0"));
    }

    @Test
    void testGetMissingDetailsCommWithParentheses() {
        Map<String, String> status = new HashMap<>();
        status.put("Name", "");
        status.put("State", "");
        LinuxOSProcess.getMissingDetails(status, "1234 (Web Content (pid 42)) S 1 1234 1234 0");
        assertThat(status.get("Name"), is("Web Content (pid 42)"));
        assertThat(status.get("State"), is("S"));
    }

    @Test
    void testParseCpusAllowed() {
        assertThat(LinuxOSProcess.parseCpusAllowed("ff"), is(255L));
        assertThat(LinuxOSProcess.parseCpusAllowed("\t00000003 "), is(3L));
        // More than 32 CPUs: 32-bit words separated by commas, most significant first
        assertThat(LinuxOSProcess.parseCpusAllowed("00000001,00000000"), is(1L << 32));
        // More than 64 CPUs: the low 64 bits, as from taskset
        assertThat(LinuxOSProcess.parseCpusAllowed("ff,ffffffff,ffffffff"), is(-1L));
        assertThat(LinuxOSProcess.parseCpusAllowed(""), is(0L));
        assertThat(LinuxOSProcess.parseCpusAllowed("zz"), is(0L));
    }

    @Test
    void testReadBitness(@TempDir Path tempDir) throws IOException {
        Path elf = tempDir.resolve("elf");
        // The magic number, then the class: 1 for 32-bit, 2 for 64-bit
        Files.write(elf, new byte[] { 0x7f, 'E', 'L', 'F', 1, 1 });
        assertThat(LinuxOSProcess.readBitness(elf.toString()), is(32));
        Files.write(elf, new byte[] { 0x7f, 'E', 'L', 'F', 2, 1 });
        assertThat(LinuxOSProcess.readBitness(elf.toString()), is(64));
    }

    @Test
    void testReadBitnessUnknown(@TempDir Path tempDir) throws IOException {
        Path tooShort = tempDir.resolve("short");
        Files.write(tooShort, new byte[] { 0x7f, 'E', 'L', 'F' });
        assertThat(LinuxOSProcess.readBitness(tooShort.toString()), is(0));
        assertThat(LinuxOSProcess.readBitness(tempDir.resolve("missing").toString()), is(0));
        assertThat(LinuxOSProcess.readBitness(""), is(0));
    }

    @Test
    void testStripDeletedSuffix() {
        assertThat(LinuxOSProcess.stripDeletedSuffix("/usr/bin/java"), is("/usr/bin/java"));
        assertThat(LinuxOSProcess.stripDeletedSuffix("/usr/bin/java (deleted)"), is("/usr/bin/java"));
    }

    @Test
    void testStripDeletedSuffixOnlyAtTheEnd() {
        assertThat(LinuxOSProcess.stripDeletedSuffix("/opt/app (deleted) copy/java"),
                is("/opt/app (deleted) copy/java"));
        assertThat(LinuxOSProcess.stripDeletedSuffix("/opt/app (deleted) copy/java (deleted)"),
                is("/opt/app (deleted) copy/java"));
    }

    @Test
    void testCalculateStartTime() {
        // Booted at 1000 s, started 2.5 s later at 100 Hz
        assertThat(LinuxOSProcess.calculateStartTime(1000L, 250L, 100L, 2_000_000L), is(1_002_500L));
    }

    @Test
    void testCalculateStartTimeIsBeforeNow() {
        assertThat(LinuxOSProcess.calculateStartTime(1000L, 250L, 100L, 1_002_500L), is(1_002_499L));
        assertThat(LinuxOSProcess.calculateStartTime(1000L, 250L, 100L, 1_002_100L), is(1_002_099L));
        // An unknown boot time leaves the start unknown too, rather than counting jiffies from the epoch
        assertThat(LinuxOSProcess.calculateStartTime(0L, 250L, 100L, 2_000_000L), is(1_999_999L));
    }

    @Test
    void testParseResidentPages() {
        Pair<Long, Long> pages = LinuxOSProcess.parseResidentPages("5000 300 120 10 0 400 0", 999L);
        assertThat(pages.getA(), is(300L));
        assertThat(pages.getB(), is(180L));
    }

    @Test
    void testParseResidentPagesFallsBackToStat() {
        for (String statm : new String[] { "", "5000 300" }) {
            Pair<Long, Long> pages = LinuxOSProcess.parseResidentPages(statm, 999L);
            assertThat(pages.getA(), is(999L));
            assertThat(pages.getB(), is(999L));
        }
    }
}
