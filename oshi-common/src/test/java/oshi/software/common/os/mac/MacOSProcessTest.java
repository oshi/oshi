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
import java.util.ArrayList;
import java.util.Collections;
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

    /** The strings the kernel adds after the environment, as they are before the process clears the first ones. */
    private static final List<String> KERNEL_STRINGS = List.of("pfz=0xfffffc4b0", "stack_guard=0xd8c2f1a07b3e0051",
            "malloc_entropy=0x9f3c51e2a7b8d604,0x41d2e6b7980f3c5a", "ptr_munge=0x6b1f09d3c8e5a274",
            "main_stack=0x16f0e4000,0x7fc000,0x16b0e4000,0x4000000", "executable_file=0x1a0100000e,0xb555512",
            "dyld_file=0x1a0100000e,0xfffffff0011b3a7", "th_port=0x103");

    /**
     * Returns the environment followed by the kernel's strings as they are once the process has cleared the first ones:
     * zeroed in place, which leaves as many nulls, but for the anchors only their values.
     */
    private static String[] withClearedKernelStrings(String... env) {
        List<String> entries = new ArrayList<>(List.of(env));
        for (String kernelString : KERNEL_STRINGS) {
            boolean anchor = kernelString.startsWith("ptr_munge=") || kernelString.startsWith("main_stack=");
            entries.add(cleared(kernelString, anchor ? kernelString.indexOf('=') + 1 : 0));
        }
        return entries.toArray(new String[0]);
    }

    private static String cleared(String kernelString, int from) {
        return kernelString.substring(0, from) + "\0".repeat(kernelString.length() - from);
    }

    /** Returns the environment followed by the kernel's strings as they are before the process has cleared any. */
    private static String[] withKernelStrings(String... env) {
        List<String> entries = new ArrayList<>(List.of(env));
        entries.addAll(KERNEL_STRINGS);
        return entries.toArray(new String[0]);
    }

    private static Map<String, String> parseEnv(String... entries) {
        List<String> all = new ArrayList<>(List.of(EXEC));
        all.addAll(List.of(entries));
        byte[] buf = procargs(1, all.toArray(new String[0]));
        return MacOSProcess.parseProcArgs(buf, buf.length).getB();
    }

    @Test
    void testKernelStringsAreNotEnvironment() {
        Map<String, String> expected = Map.of("FOO", "bar", "EMPTY", "");
        assertThat("cleared", parseEnv(withClearedKernelStrings("FOO=bar", "EMPTY=")), is(expected));
        assertThat("not cleared yet", parseEnv(withKernelStrings("FOO=bar", "EMPTY=")), is(expected));
        assertThat("no environment, cleared", parseEnv(withClearedKernelStrings()), is(anEmptyMap()));
        assertThat("no environment, not cleared yet", parseEnv(withKernelStrings()), is(anEmptyMap()));

        // Only pfz is cleared so far
        String[] entries = withKernelStrings("FOO=bar", "EMPTY=");
        entries[2] = cleared(entries[2], 0);
        assertThat("partly cleared", parseEnv(entries), is(expected));
    }

    /**
     * macOS versions before 10.14 have no ptr_munge.
     */
    @Test
    void testKernelStringsWithoutPtrMunge() {
        List<String> cleared = new ArrayList<>(List.of(withClearedKernelStrings("A=1", "main_stack=", "B=2")));
        cleared.removeIf(entry -> entry.startsWith("ptr_munge="));
        assertThat("cleared", parseEnv(cleared.toArray(new String[0])),
                is(Map.of("A", "1", "main_stack", "", "B", "2")));

        cleared.add(1, "ptr_munge=x");
        assertThat("user ptr_munge", parseEnv(cleared.toArray(new String[0])),
                is(Map.of("A", "1", "ptr_munge", "x", "main_stack", "", "B", "2")));

        assertThat("no anchor", parseEnv("A=1", "pfz=0x1", "stack_guard=0x1"),
                is(Map.of("A", "1", "pfz", "0x1", "stack_guard", "0x1")));
    }

    /**
     * A variable that looks like a kernel string does not cut off the variables after it.
     */
    @Test
    void testVariablesThatLookLikeKernelStrings() {
        assertThat("pfz", parseEnv(withClearedKernelStrings("A=1", "pfz=0x1", "B=2")),
                is(Map.of("A", "1", "pfz", "0x1", "B", "2")));
        assertThat("pfz, not cleared yet", parseEnv(withKernelStrings("A=1", "pfz=0x1", "B=2")),
                is(Map.of("A", "1", "pfz", "0x1", "B", "2")));
        assertThat("ptr_munge", parseEnv(withClearedKernelStrings("A=1", "ptr_munge=", "B=2")),
                is(Map.of("A", "1", "ptr_munge", "", "B", "2")));
        assertThat("empty entry", parseEnv(withClearedKernelStrings("A=1", "", "B=2", "pfz=application")),
                is(Map.of("A", "1", "B", "2", "pfz", "application")));
    }

    /**
     * Once the process has cleared the kernel's strings, a variable in front of them is not one of them.
     */
    @Test
    void testLastVariablesThatLookLikeKernelStrings() {
        assertThat("pfz and nano zone", parseEnv(withClearedKernelStrings("A=1", "pfz=0x1", "MallocNanoZone=1")),
                is(Map.of("A", "1", "pfz", "0x1", "MallocNanoZone", "1")));
        assertThat("pfz and nano zone, not cleared yet",
                parseEnv(withKernelStrings("A=1", "pfz=0x1", "MallocNanoZone=1")),
                is(Map.of("A", "1", "pfz", "0x1", "MallocNanoZone", "1")));
        assertThat("pfz", parseEnv(withClearedKernelStrings("A=1", "pfz=0x1")), is(Map.of("A", "1", "pfz", "0x1")));
        assertThat("stack_guard", parseEnv(withClearedKernelStrings("A=1", "stack_guard=0x1")),
                is(Map.of("A", "1", "stack_guard", "0x1")));

        // The kernel's own MallocNanoZone=1 is dropped, the variable in front of it is not
        List<String> cleared = new ArrayList<>(List.of(withClearedKernelStrings("A=1", "pfz=0x1")));
        cleared.add(3, "MallocNanoZone=1");
        assertThat("pfz before the kernel's nano zone", parseEnv(cleared.toArray(new String[0])),
                is(Map.of("A", "1", "pfz", "0x1")));
    }

    /**
     * The kernel's MallocNanoZone=1 must not replace the value the process was given.
     */
    @Test
    void testKernelNanoZoneIsNotEnvironment() {
        List<String> cleared = new ArrayList<>(List.of(withClearedKernelStrings("MallocNanoZone=0", "B=2")));
        // It follows pfz, which comes after the two variables
        cleared.add(3, "MallocNanoZone=1");
        assertThat("cleared", parseEnv(cleared.toArray(new String[0])), is(Map.of("MallocNanoZone", "0", "B", "2")));

        List<String> starting = new ArrayList<>(List.of(withKernelStrings("MallocNanoZone=0", "B=2")));
        starting.add(3, "MallocNanoZone=1");
        assertThat("not cleared yet", parseEnv(starting.toArray(new String[0])),
                is(Map.of("MallocNanoZone", "0", "B", "2")));
    }

    @Test
    void testUserNanoZoneIsEnvironment() {
        Map<String, String> expected = Map.of("A", "1", "MallocNanoZone", "1");
        assertThat("last variable", parseEnv(withClearedKernelStrings("A=1", "MallocNanoZone=1")), is(expected));
        assertThat("after an empty entry", parseEnv(withClearedKernelStrings("A=1", "", "MallocNanoZone=1")),
                is(expected));
        assertThat("first variable", parseEnv(withClearedKernelStrings("MallocNanoZone=1", "A=1")), is(expected));

        // Empty arguments in front of it are not the nulls that pfz leaves
        List<String> entries = new ArrayList<>(List.of(EXEC));
        entries.addAll(Collections.nCopies(10, ""));
        entries.addAll(List.of(withClearedKernelStrings("MallocNanoZone=1")));
        byte[] buf = procargs(11, entries.toArray(new String[0]));
        assertThat("after empty arguments", MacOSProcess.parseProcArgs(buf, buf.length).getB(),
                is(Map.of("MallocNanoZone", "1")));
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
