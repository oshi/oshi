/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.util.tuples.Pair;

/**
 * Tests the {@code KERN_PROCARGS2} buffer parser.
 */
class MacOSProcessTest {

    private static final String EXEC = "/usr/bin/foo";

    /**
     * Builds a {@code KERN_PROCARGS2} buffer: a little-endian argument count, the null-terminated exec path, then the
     * null-terminated entries.
     */
    private static byte[] procargs(int nargs, String... entries) {
        return procargsPadded(nargs, 0, entries);
    }

    /**
     * As {@link #procargs}, with {@code padding} extra null bytes between the exec path and the first entry, as the
     * kernel emits for alignment.
     */
    private static byte[] procargsPadded(int nargs, int padding, String... entries) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(nargs & 0xff);
        out.write(nargs >> 8 & 0xff);
        out.write(nargs >> 16 & 0xff);
        out.write(nargs >> 24 & 0xff);
        writeCString(out, EXEC);
        for (int i = 0; i < padding; i++) {
            out.write(0);
        }
        for (String entry : entries) {
            writeCString(out, entry);
        }
        return out.toByteArray();
    }

    private static void writeCString(ByteArrayOutputStream out, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.write(bytes, 0, bytes.length);
        out.write(0);
    }

    @Test
    void testAsciiArgsAndEnv() {
        byte[] buf = procargs(3, EXEC, "-c", "value", "HOME=/Users/me", "LANG=en_US.UTF-8");
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length);
        assertThat("arguments", result.getA(), contains(EXEC, "-c", "value"));
        assertThat("HOME", result.getB(), hasEntry("HOME", "/Users/me"));
        assertThat("LANG", result.getB(), hasEntry("LANG", "en_US.UTF-8"));
    }

    /**
     * The regression this parser exists for: an entry containing multi-byte characters is longer in bytes than in
     * chars, so advancing the offset by the decoded String's length lands mid-character and corrupts every entry after
     * it.
     */
    @Test
    void testMultiByteArgsDoNotShiftLaterEntries() {
        byte[] buf = procargs(4, EXEC, "日本語", "café", "plain-ascii-tail", "TZ=Asia/Tokyo", "GREET=こんにちは");
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length);
        assertThat("arguments", result.getA(), contains(EXEC, "日本語", "café", "plain-ascii-tail"));
        assertThat("TZ", result.getB(), hasEntry("TZ", "Asia/Tokyo"));
        assertThat("multi-byte value", result.getB(), hasEntry("GREET", "こんにちは"));
    }

    @Test
    void testNullPaddingBetweenSections() {
        byte[] buf = procargsPadded(2, 3, EXEC, "arg1", "", "", "FOO=bar");
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length);
        assertThat("arguments", result.getA(), contains(EXEC, "arg1"));
        assertThat("FOO", result.getB(), hasEntry("FOO", "bar"));
    }

    /**
     * The kernel puts strings for the dynamic linker after the environment. The process clears the first ones at
     * startup, which leaves empty strings in their place.
     */
    @Test
    void testKernelStringsAreNotEnvironment() {
        byte[] buf = procargs(1, EXEC, "FOO=bar", "EMPTY=", "", "", "ptr_munge=", "", "main_stack=", "",
                "executable_file=0x1a0100000e,0xb555512", "th_port=");
        Map<String, String> env = MacOSProcess.parseProcArgs(buf, buf.length).getB();
        assertThat("environment", env, is(aMapWithSize(2)));
        assertThat("FOO", env, hasEntry("FOO", "bar"));
        assertThat("EMPTY", env, hasEntry("EMPTY", ""));

        byte[] noEnv = procargs(1, EXEC, "", "", "ptr_munge=", "", "main_stack=");
        assertThat("no environment", MacOSProcess.parseProcArgs(noEnv, noEnv.length).getB(), is(anEmptyMap()));

        // Read before the process has cleared them, with no alignment padding in front
        byte[] starting = procargs(1, EXEC, "A=xxxx", "pfz=0xffff94000", "stack_guard=0xe1", "ptr_munge=0x1");
        env = MacOSProcess.parseProcArgs(starting, starting.length).getB();
        assertThat("starting process", env, is(aMapWithSize(1)));
        assertThat("A", env, hasEntry("A", "xxxx"));
    }

    /**
     * The kernel's MallocNanoZone=1 must not replace the value the process was given.
     */
    @Test
    void testKernelNanoZoneIsNotEnvironment() {
        byte[] buf = procargs(1, EXEC, "MallocNanoZone=0", "B=2", "", "", "MallocNanoZone=1", "", "ptr_munge=");
        Map<String, String> env = MacOSProcess.parseProcArgs(buf, buf.length).getB();
        assertThat("environment", env, is(aMapWithSize(2)));
        assertThat("MallocNanoZone", env, hasEntry("MallocNanoZone", "0"));

        byte[] user = procargs(1, EXEC, "A=1", "MallocNanoZone=1", "B=2", "", "ptr_munge=");
        env = MacOSProcess.parseProcArgs(user, user.length).getB();
        assertThat("user variable", env, is(aMapWithSize(3)));
        assertThat("MallocNanoZone", env, hasEntry("MallocNanoZone", "1"));

        // An empty last argument is not the empty string that pfz= leaves
        byte[] emptyArg = procargs(2, EXEC, "", "MallocNanoZone=1", "B=2", "", "ptr_munge=");
        env = MacOSProcess.parseProcArgs(emptyArg, emptyArg.length).getB();
        assertThat("after an empty argument", env, is(aMapWithSize(2)));

        // Nor is an empty string between two variables
        byte[] emptyEntry = procargs(1, EXEC, "A=1", "", "MallocNanoZone=1", "B=2", "", "ptr_munge=");
        env = MacOSProcess.parseProcArgs(emptyEntry, emptyEntry.length).getB();
        assertThat("after an empty variable", env, is(aMapWithSize(3)));
        assertThat("MallocNanoZone", env, hasEntry("MallocNanoZone", "1"));
    }

    /**
     * Neither an empty string between two variables nor a variable that shares its name with a kernel string ends the
     * environment.
     */
    @Test
    void testEnvironmentContinuesUntilKernelStrings() {
        byte[] buf = procargs(1, EXEC, "A=1", "", "B=2", "pfz=application", "C=3", "", "ptr_munge=", "", "main_stack=");
        Map<String, String> env = MacOSProcess.parseProcArgs(buf, buf.length).getB();
        assertThat("environment", env, is(aMapWithSize(4)));
        assertThat("B", env, hasEntry("B", "2"));
        assertThat("pfz", env, hasEntry("pfz", "application"));
        assertThat("C", env, hasEntry("C", "3"));
    }

    /**
     * An empty string is a legal argv entry. Treating its terminator as padding would both drop it and shift an
     * environment entry into the argument list.
     */
    @Test
    void testEmptyArgumentIsPreserved() {
        byte[] buf = procargsPadded(4, 2, EXEC, "first", "", "third", "FOO=bar");
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length);
        assertThat("arguments", result.getA(), contains(EXEC, "first", "", "third"));
        assertThat("environment", result.getB(), is(aMapWithSize(1)));
        assertThat("FOO", result.getB(), hasEntry("FOO", "bar"));
    }

    /**
     * Processes with several thousand arguments are ordinary (a shell glob or a compiler invocation), so the argument
     * count is bounded only by the buffer that has to hold them.
     */
    @Test
    void testManyArguments() {
        String[] entries = new String[2000];
        entries[0] = EXEC;
        for (int i = 1; i < 1999; i++) {
            entries[i] = "arg" + i;
        }
        entries[1999] = "FOO=bar";
        byte[] buf = procargs(1999, entries);
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length);
        assertThat("argument count", result.getA(), hasSize(1999));
        assertThat("first argument", result.getA().get(0), is(EXEC));
        assertThat("last argument", result.getA().get(1998), is("arg1998"));
        assertThat("FOO", result.getB(), hasEntry("FOO", "bar"));
    }

    @Test
    void testEntryWithoutEqualsIsNotEnvironment() {
        byte[] buf = procargs(1, EXEC, "=novalue", "notanassignment", "OK=yes");
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length);
        assertThat("arguments", result.getA(), contains(EXEC));
        assertThat("environment", result.getB(), is(aMapWithSize(1)));
        assertThat("environment", result.getB(), hasEntry("OK", "yes"));
    }

    @Test
    void testSizeLimitsParsing() {
        byte[] buf = procargs(3, EXEC, "kept", "cut");
        // The sysctl-reported size bounds the parse: entries past it are not read even though the array holds them
        Pair<List<String>, Map<String, String>> result = MacOSProcess.parseProcArgs(buf, buf.length - 4);
        assertThat("arguments", result.getA(), contains(EXEC, "kept"));
    }

    /**
     * A size that cuts through the middle of an entry leaves it unterminated. The fragment is not a value the process
     * ever had, so it must be dropped rather than reported as a short argument or a truncated environment value.
     */
    @Test
    void testTruncatedEntriesAreDropped() {
        // "/usr/bin/foo\0" twice, then "kept\0"; stop 2 bytes into "kept"
        byte[] argBuf = procargs(3, EXEC, "kept", "cut");
        Pair<List<String>, Map<String, String>> argResult = MacOSProcess.parseProcArgs(argBuf, argBuf.length - 7);
        assertThat("partial argument dropped", argResult.getA(), contains(EXEC));

        // nargs=1, so the remaining entry is an environment assignment; stop inside its value
        byte[] envBuf = procargs(1, EXEC, "HOME=/Users/me");
        Pair<List<String>, Map<String, String>> envResult = MacOSProcess.parseProcArgs(envBuf, envBuf.length - 5);
        assertThat("arguments", envResult.getA(), contains(EXEC));
        assertThat("partial environment value dropped", envResult.getB(), is(anEmptyMap()));
    }

    @Test
    void testUnusableBuffers() {
        byte[] tooShort = { 1, 0, 0 };
        assertThat("short buffer args", MacOSProcess.parseProcArgs(tooShort, tooShort.length).getA(), is(empty()));

        byte[] zeroArgs = procargs(0, "ignored");
        assertThat("zero nargs args", MacOSProcess.parseProcArgs(zeroArgs, zeroArgs.length).getA(), is(empty()));
        assertThat("zero nargs env", MacOSProcess.parseProcArgs(zeroArgs, zeroArgs.length).getB(), is(anEmptyMap()));

        // More arguments than the remaining bytes could hold, even at one null terminator each
        byte[] impossibleArgs = procargs(1025, "ignored");
        assertThat("impossible nargs", MacOSProcess.parseProcArgs(impossibleArgs, impossibleArgs.length).getA(),
                is(empty()));

        byte[] negativeArgs = procargs(-1, "ignored");
        assertThat("negative nargs", MacOSProcess.parseProcArgs(negativeArgs, negativeArgs.length).getA(), is(empty()));
    }
}
