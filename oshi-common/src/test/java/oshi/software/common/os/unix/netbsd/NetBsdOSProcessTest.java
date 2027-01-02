/*
 * Copyright 2026-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.software.common.os.unix.bsd.BsdPsKeyword;
import oshi.software.common.os.unix.bsd.BsdPsThreadKeyword;

class NetBsdOSProcessTest {

    @Test
    void testParseEnvironment() {
        byte[] env = "HOME=/root\0PATH=/bin:/usr/bin\0EMPTY=\0NOEQUALS\0=novalue\0EQ=a=b\0\0".getBytes(UTF_8);
        Map<String, String> parsed = NetBsdOSProcess.parseEnvironment(env);
        assertThat(parsed.keySet(), contains("HOME", "PATH", "EMPTY", "EQ"));
        assertThat(parsed, hasEntry("HOME", "/root"));
        assertThat(parsed, hasEntry("PATH", "/bin:/usr/bin"));
        assertThat(parsed, hasEntry("EMPTY", ""));
        assertThat(parsed, hasEntry("EQ", "a=b"));
    }

    @Test
    void testParseEnvironmentMultibyte() {
        byte[] env = "GREETING=héllo wörld\0NEXT=ok\0".getBytes(UTF_8);
        Map<String, String> parsed = NetBsdOSProcess.parseEnvironment(env);
        assertThat(parsed, hasEntry("GREETING", "héllo wörld"));
        assertThat(parsed, hasEntry("NEXT", "ok"));
    }

    @Test
    void testParseEnvironmentLineBreak() {
        Map<String, String> parsed = NetBsdOSProcess.parseEnvironment("PS1=a\nb=c\0NEXT=ok\0".getBytes(UTF_8));
        assertThat(parsed.keySet(), contains("PS1", "NEXT"));
        assertThat(parsed, hasEntry("PS1", "a\nb=c"));
    }

    @Test
    void testParseEnvironmentEmpty() {
        assertThat(NetBsdOSProcess.parseEnvironment(new byte[0]), is(anEmptyMap()));
        assertThat(NetBsdOSProcess.parseEnvironment(new byte[] { 0, 0 }), is(anEmptyMap()));
    }

    @Test
    void testParseArgv0() {
        // The comm column would have clipped this to "/opt/bo", the width of ps's COMMAND header
        assertThat(NetBsdOSProcess.parseArgv0("/opt/bootstrap/bin/java -Xmx64m -cp /tmp/a.jar Main"),
                is("/opt/bootstrap/bin/java"));
        assertThat(NetBsdOSProcess.parseArgv0("/usr/sbin/sshd"), is("/usr/sbin/sshd"));
        // Started through PATH, so argv[0] is a bare name rather than a path
        assertThat(NetBsdOSProcess.parseArgv0("java /tmp/S.java"), is("java"));
        assertThat(NetBsdOSProcess.parseArgv0("  /bin/sh -c true  "), is("/bin/sh"));
        assertThat(NetBsdOSProcess.parseArgv0(null), is(""));
        assertThat(NetBsdOSProcess.parseArgv0(""), is(""));
    }

    @Test
    void testParseCommandLine() {
        assertThat(NetBsdOSProcess.parseCommandLine("/opt/bootstrap/bin/java -Xmx64m Main"),
                is("/opt/bootstrap/bin/java -Xmx64m Main"));
        assertThat(NetBsdOSProcess.parseCommandLine("java /tmp/S.java"), is("java /tmp/S.java"));
        // ps's placeholder is not a command line, so nothing is known
        assertThat(NetBsdOSProcess.parseCommandLine("(java)"), is(""));
        assertThat(NetBsdOSProcess.parseCommandLine("(sshd)"), is(""));
        assertThat(NetBsdOSProcess.parseCommandLine(null), is(""));
    }

    @Test
    void testIsPlaceholder() {
        // ps substitutes the command in parentheses where the kernel would not release the arguments
        assertTrue(NetBsdOSProcess.isPlaceholder("(java)"));
        assertTrue(NetBsdOSProcess.isPlaceholder("(sshd)"));
        assertFalse(NetBsdOSProcess.isPlaceholder("/opt/bootstrap/bin/java"));
        assertFalse(NetBsdOSProcess.isPlaceholder("java"));
        assertFalse(NetBsdOSProcess.isPlaceholder("()"));
        assertFalse(NetBsdOSProcess.isPlaceholder(""));
    }

    @Test
    void testParseName() {
        assertThat(NetBsdOSProcess.parseName("/opt/bootstrap/bin/java -Xmx64m -cp /tmp/a.jar Main"), is("java"));
        assertThat(NetBsdOSProcess.parseName("(java)"), is("java"));
        assertThat(NetBsdOSProcess.parseName("java /tmp/S.java"), is("java"));
        assertThat(NetBsdOSProcess.parseName(null), is(""));
    }

    @Test
    void testThreadNameIgnoresArgsPlaceholder() {
        // Two readings of one thread, seconds apart on NetBSD 10.1 CI: once the kernel released the arguments, once
        // the JVM was inside posix_spawn and ps printed its placeholder instead
        Map<BsdPsThreadKeyword, String> released = new EnumMap<>(BsdPsThreadKeyword.class);
        released.put(BsdPsThreadKeyword.LID, "1");
        released.put(BsdPsThreadKeyword.ARGS, "/opt/bootstrap/bin/java -enableassertions -classpath /tmp/a.jar Main");
        Map<BsdPsThreadKeyword, String> refused = new EnumMap<>(released);
        refused.put(BsdPsThreadKeyword.ARGS, "(java)");
        assertThat(new NetBsdOSThread(42, released).getName(), is("java"));
        assertThat(new NetBsdOSThread(42, refused).getName(), is("java"));
    }

    @Test
    void testThreadReadsItsOwnCpuTime() {
        // ltime is the LWP's own CPU time; NetBSD's ps has no per-LWP faults or context switches to read
        Map<BsdPsThreadKeyword, String> row = new EnumMap<>(BsdPsThreadKeyword.class);
        row.put(BsdPsThreadKeyword.LID, "3");
        row.put(BsdPsThreadKeyword.STATE, "S");
        row.put(BsdPsThreadKeyword.ETIME, "01:00");
        row.put(BsdPsThreadKeyword.LTIME, "0:02.50");
        row.put(BsdPsThreadKeyword.PRI, "43");
        row.put(BsdPsThreadKeyword.ARGS, "java");
        NetBsdOSThread thread = new NetBsdOSThread(42, row);
        assertThat(thread.getUserTime(), is(2500L));
        assertThat(thread.getKernelTime(), is(0L));
        assertThat(thread.getMinorFaults(), is(0L));
        assertThat(thread.getMajorFaults(), is(0L));
        assertThat(thread.getContextSwitches(), is(0L));
        assertThat(NetBsdOSThread.PS_THREAD_COLUMNS, is("lid,state,etime,ltime,pri,args"));
    }

    // A process whose kernel answers come from a map keyed by kern.proc_args subtype, absent meaning no answer
    private static NetBsdOSProcess stubProcess(String args, Map<Integer, String> kernelPaths) {
        return stubProcess(args, kernelPaths, Collections.emptyList());
    }

    private static NetBsdOSProcess stubProcess(String args, Map<Integer, String> kernelPaths,
            List<String> procArguments) {
        Map<BsdPsKeyword, String> psMap = new EnumMap<>(BsdPsKeyword.class);
        psMap.put(BsdPsKeyword.PID, "42");
        psMap.put(BsdPsKeyword.ARGS, args);
        return new NetBsdOSProcess(42, psMap, new NetBsdOperatingSystem()) {
            @Override
            protected String queryProcArgsPath(int subtype) {
                return kernelPaths.getOrDefault(subtype, "");
            }

            @Override
            protected List<String> queryArguments() {
                // Never the host's own /proc/42
                return procArguments;
            }

            @Override
            protected Map<BsdPsKeyword, String> queryPsRow() {
                // The fixture row has no counters, so it reads as torn; never re-read it from the host's ps
                return Collections.emptyMap();
            }
        };
    }

    @Test
    void testPathAndCwdFromKernel() {
        // sshd rewrites its arguments, so argv[0] is no path; the name still comes from argv[0], as its threads' does
        NetBsdOSProcess proc = stubProcess("sshd: oshi@pts/0", Map.of(NetBsdOSProcess.KERN_PROC_PATHNAME,
                "/usr/sbin/sshd", NetBsdOSProcess.KERN_PROC_CWD, "/var/chroot/sshd"));
        assertThat(proc.getPath(), is("/usr/sbin/sshd"));
        assertThat(proc.getName(), is("sshd:"));
        assertThat(proc.getCurrentWorkingDirectory(), is("/var/chroot/sshd"));
    }

    @Test
    void testPathFallsBackToArgv0() {
        // With no answer from the kernel, as for the kernel itself, the path is argv[0], unless that is the placeholder
        assertThat(stubProcess("/usr/sbin/cron", Map.of()).getPath(), is("/usr/sbin/cron"));
        assertThat(stubProcess("(java)", Map.of()).getPath(), is(""));
    }

    @Test
    void testPathFromArgumentsWhenPsPrintsPlaceholder() {
        // ps read the JVM inside posix_spawn, and /proc released the arguments on a later try
        NetBsdOSProcess proc = stubProcess("(java)", Map.of(), List.of("/opt/bootstrap/bin/java", "-Xmx64m", "Main"));
        assertThat(proc.getPath(), is("/opt/bootstrap/bin/java"));
        assertThat(proc.getName(), is("java"));
        // The kernel's own answer, where a build can ask for it, still comes first
        assertThat(
                stubProcess("(java)", Map.of(NetBsdOSProcess.KERN_PROC_PATHNAME, "/usr/pkg/bin/java"), List.of("java"))
                        .getPath(),
                is("/usr/pkg/bin/java"));
    }

    @Test
    void testParseKernelUserTime() {
        // cfarm428 (NetBSD 10.1): init, with 3 ticks of user and 61 of system time
        String init = "1 (init) S 0 1 1 0 -1 16517 197 2054930146 64 1217734 3 61 117112575 9651110 85 0 1 0 1 2";
        assertThat(NetBsdOSProcess.parseKernelUserTime(init), is(new long[] { 610L, 30L }));
        // A busy shell loop on cfarm428 read 403 ticks of user time, the 4.02 s that ps showed; other fields filler
        String busy = "6130 (sh) R 1 6130 6130 0 -1 16516 0 0 0 0 403 0 0 0 85 0 1 0 1 2";
        assertThat(NetBsdOSProcess.parseKernelUserTime(busy), is(new long[] { 0L, 4030L }));
        // Fields are counted from the last closing parenthesis, whatever the command name holds
        String odd = "42 (a) b (c)) S 1 42 42 0 -1 0 0 0 0 0 7 5 0 0 85 0 1 0 1 2";
        assertThat(NetBsdOSProcess.parseKernelUserTime(odd), is(new long[] { 50L, 70L }));
        // procfs not mounted, or the process exited
        assertThat(NetBsdOSProcess.parseKernelUserTime("").length, is(0));
        assertThat(NetBsdOSProcess.parseKernelUserTime("42 (short) S 1 2 3").length, is(0));
    }

    @Test
    void testIsTornRow() {
        Map<BsdPsKeyword, String> row = new EnumMap<>(BsdPsKeyword.class);
        row.put(BsdPsKeyword.STATE, "Sl");
        row.put(BsdPsKeyword.CPUTIME, "0:00.00");
        row.put(BsdPsKeyword.MINFLT, "0");
        row.put(BsdPsKeyword.NVCSW, "0");
        row.put(BsdPsKeyword.NIVCSW, "0");
        // A JVM read while one of its threads was inside posix_spawn
        assertTrue(NetBsdOSProcess.isTornRow(row));
        // Any one counter the kernel filled in marks a real row, even one that has used no measurable CPU
        row.put(BsdPsKeyword.MINFLT, "197");
        assertFalse(NetBsdOSProcess.isTornRow(row));
        row.put(BsdPsKeyword.MINFLT, "0");
        row.put(BsdPsKeyword.NVCSW, "4");
        assertFalse(NetBsdOSProcess.isTornRow(row));
        row.put(BsdPsKeyword.NVCSW, "0");
        row.put(BsdPsKeyword.CPUTIME, "0:00.01");
        assertFalse(NetBsdOSProcess.isTornRow(row));
        // A zombie has no counters to report
        row.put(BsdPsKeyword.CPUTIME, "0:00.00");
        row.put(BsdPsKeyword.STATE, "Z");
        assertFalse(NetBsdOSProcess.isTornRow(row));
    }
}
