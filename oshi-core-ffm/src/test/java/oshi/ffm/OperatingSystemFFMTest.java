/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.OSProcess;
import oshi.software.os.OperatingSystem;
import oshi.software.os.mac.MacOperatingSystemFFM;

@EnabledForJreRange(min = JRE.JAVA_25)
@EnabledIf("oshi.ffm.FfmTestConditions#isTestedPlatform")
@TestInstance(Lifecycle.PER_CLASS)
class OperatingSystemFFMTest {

    @Test
    void testOperatingSystem() {
        OperatingSystem os = new SystemInfo().getOperatingSystem();
        assertThat("OS shouldn't be null", os, is(notNullValue()));
        assertThat("OS family shouldn't be null", os.getFamily(), is(notNullValue()));
        assertThat("OS should have 1 or more currently running processes", os.getProcessCount(), is(greaterThan(0)));
        assertThat("OS should have at least 1 currently running process", os.getProcesses(null, null, 0),
                is(not(empty())));
    }

    @Test
    void testCurrentIdsAndNegativePid() {
        OperatingSystem os = new SystemInfo().getOperatingSystem();
        assertThat("current process ID should be positive", os.getProcessId(), is(greaterThan(0)));
        assertThat("current thread ID should be 0 if unknown, never negative", os.getThreadId(),
                is(greaterThanOrEqualTo(0)));
        assertThat("a negative PID is not a process", os.getProcess(-1), is(nullValue()));
    }

    @Test
    void testCurrentProcessOpenFileLimits() {
        OperatingSystem os = new SystemInfo().getOperatingSystem();
        OSProcess process = os.getProcess(os.getProcessId());
        assertNotNull(process, "Current process shouldn\'t be null");
        long softLimit = process.getSoftOpenFileLimit();
        long hardLimit = process.getHardOpenFileLimit();
        assertThat("Soft open file limit for current process should be positive", softLimit, is(greaterThan(0L)));
        assertThat("Hard open file limit for current process should be at least the soft limit", hardLimit,
                is(greaterThanOrEqualTo(softLimit)));
    }

    @EnabledOnOs(OS.MAC)
    @Test
    void testGetMacOperatingSystem() {
        assertTrue(new SystemInfo().getOperatingSystem() instanceof MacOperatingSystemFFM);
    }

    /**
     * A child process should report exactly the environment it was started with, including variables that look like the
     * strings the kernel adds after it. If this fails on a new macOS version, compare those strings with the ones in
     * {@code MacOSProcess}.
     */
    @EnabledOnOs(OS.MAC)
    @Test
    void testMacEnvironmentOfChildProcess(@TempDir Path dir) throws IOException {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("A", "1");
        expected.put("pfz", "0x1");
        expected.put("ptr_munge", "");
        expected.put("MallocNanoZone", "1");
        expected.put("B", "2");
        // The child has to be a JDK process: macOS returns no environment for the binaries of the system
        Path source = Files.writeString(dir.resolve("Wait.java"), """
                class Wait {
                    public static void main(String[] args) throws java.io.IOException {
                        System.out.println("ready");
                        System.in.read();
                    }
                }
                """);
        // env replaces itself with java, and unlike ProcessBuilder.environment() it keeps the order of the variables
        List<String> command = new ArrayList<>(List.of("/usr/bin/env", "-i"));
        expected.forEach((name, value) -> command.add(name + "=" + value));
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add(source.toString());
        Process child = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (BufferedReader output = child.inputReader(StandardCharsets.UTF_8)) {
            assertThat("Child process should start", output.readLine(), is("ready"));
            OSProcess process = new SystemInfo().getOperatingSystem().getProcess(Math.toIntExact(child.pid()));
            assertNotNull(process, "Child process shouldn't be null");
            Map<String, String> actual = process.getEnvironmentVariables();
            // Names only, because the logs of a CI run are public
            Set<String> differing = new TreeSet<>(expected.keySet());
            differing.addAll(actual.keySet());
            differing.removeIf(name -> Objects.equals(expected.get(name), actual.get(name)));
            assertThat("Variables that are missing, extra or changed", differing, is(empty()));
        } finally {
            child.destroyForcibly();
        }
    }
}
