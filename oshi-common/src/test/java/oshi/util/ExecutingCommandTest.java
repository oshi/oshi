/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;

/**
 * Test command line and returning the result of execution.
 */
@Execution(SAME_THREAD)
class ExecutingCommandTest {

    private static final String ECHO = PlatformEnum.getCurrentPlatform().equals(PlatformEnum.WINDOWS)
            ? "cmd.exe /C echo Test"
            : "echo Test";
    private static final String BAD_COMMAND = "noOSshouldHaveACommandNamedThis";

    static boolean isElevated() {
        return UserGroupInfo.isElevated();
    }

    @BeforeEach
    void setUp() {
        GlobalConfig.clear();
        PrivilegedUtil.clearCaches();
    }

    @AfterEach
    void tearDown() {
        GlobalConfig.clear();
        PrivilegedUtil.clearCaches();
    }

    @Test
    void testRunNative() {
        List<String> test = ExecutingCommand.runNative(ECHO);
        assertThat("echo output", test, hasSize(1));
        assertThat("echo output", test.get(0), is("Test"));
        assertThat("echo first answer", ExecutingCommand.getFirstAnswer(ECHO), is("Test"));

        assertThat("bad command", ExecutingCommand.runNative(BAD_COMMAND), is(empty()));
        assertThat("bad command first answer", ExecutingCommand.getFirstAnswer(BAD_COMMAND), is(emptyString()));
    }

    @Test
    @DisabledIf("isElevated")
    void testRunPrivilegedNativeNoConfig() {
        // Without config, runPrivilegedNative runs command directly
        List<String> result = ExecutingCommand.runPrivilegedNative(ECHO);
        assertThat("no config should run directly", result, hasSize(1));
    }

    @Test
    @DisabledIf("isElevated")
    @EnabledOnOs(OS.LINUX)
    void testRunPrivilegedNativeAppliesPrefixOnlyToAllowlisted() {
        // An "echo" prefix shows in the output whether the prefix was applied
        GlobalConfig.set(GlobalConfig.OSHI_OS_LINUX_PRIVILEGED_PREFIX, "echo");

        GlobalConfig.set(GlobalConfig.OSHI_OS_LINUX_PRIVILEGED_ALLOWLIST, "echo");
        PrivilegedUtil.clearCaches();
        assertThat("allowlisted command should run with prefix", ExecutingCommand.runPrivilegedNative(ECHO),
                contains("echo Test"));

        GlobalConfig.set(GlobalConfig.OSHI_OS_LINUX_PRIVILEGED_ALLOWLIST, "lshw");
        PrivilegedUtil.clearCaches();
        assertThat("command not in allowlist should run without prefix", ExecutingCommand.runPrivilegedNative(ECHO),
                contains("Test"));
    }

    @Test
    @DisabledIf("isElevated")
    void testRunPrivilegedNativeRunsCommand() {
        // Without allowlist config, command runs directly without prefix
        // Test that runPrivilegedNative actually executes the command
        List<String> result = ExecutingCommand.runPrivilegedNative(ECHO);
        assertThat("command should execute", result, hasSize(1));
        assertThat("output should be Test", result.get(0), is("Test"));
    }

    @Test
    @DisabledIf("isElevated")
    void testGetFirstPrivilegedAnswer() {
        // Test getFirstPrivilegedAnswer returns first line
        String answer = ExecutingCommand.getFirstPrivilegedAnswer(ECHO);
        assertThat("first privileged answer", answer, is("Test"));
    }

    @Test
    void testGetAnswerAtOutOfRange() {
        assertThat("negative index", ExecutingCommand.getAnswerAt(ECHO, -1), is(emptyString()));
        assertThat("index past end", ExecutingCommand.getAnswerAt(ECHO, 999), is(emptyString()));
    }

    @Test
    void testGetAnswerAtValidIndex() {
        assertThat("index 0", ExecutingCommand.getAnswerAt(ECHO, 0), is("Test"));
    }

    @Test
    void testRunNativeWithArray() {
        String[] cmd = PlatformEnum.getCurrentPlatform().equals(PlatformEnum.WINDOWS)
                ? new String[] { "cmd.exe", "/C", "echo", "Hello" }
                : new String[] { "echo", "Hello" };
        List<String> result = ExecutingCommand.runNative(cmd);
        assertThat("array command", result, hasSize(1));
        assertThat("array command output", result.get(0), is("Hello"));
    }

    @Test
    void testFindExecutableSearchesDirectoriesInOrder(@TempDir Path tmp) throws IOException {
        Path first = Files.createDirectory(tmp.resolve("sbin"));
        Path second = Files.createDirectory(tmp.resolve("usr-sbin"));
        Path tool = Files.createFile(second.resolve("sysctl"));
        assertThat(tool.toFile().setExecutable(true), is(true));
        List<String> dirs = List.of(first.toString(), second.toString());
        assertThat(ExecutingCommand.findExecutable(dirs, "sysctl"), is(tool.toString()));
        assertThat(ExecutingCommand.findExecutable(dirs, BAD_COMMAND), is(nullValue()));
        // A name with a path is the caller's to resolve, and an empty one names nothing
        assertThat(ExecutingCommand.findExecutable(dirs, "../usr-sbin/sysctl"), is(nullValue()));
        assertThat(ExecutingCommand.findExecutable(dirs, ""), is(nullValue()));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testFindExecutableSkipsFilesThatCannotRun(@TempDir Path tmp) throws IOException {
        Files.createDirectory(tmp.resolve("route"));
        assertThat(ExecutingCommand.findExecutable(List.of(tmp.toString()), "route"), is(nullValue()));
        // access(X_OK) lets root execute a file with no execute bit, so only an unprivileged run can see it skipped
        assumeFalse(UserGroupInfo.isElevated(), "root may execute any file");
        Path tool = Files.createFile(tmp.resolve("sysctl"));
        assertThat(tool.toFile().setExecutable(false, false), is(true));
        assertThat(ExecutingCommand.findExecutable(List.of(tmp.toString()), "sysctl"), is(nullValue()));
    }

    private static String firstLine(Process p) throws IOException, InterruptedException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            p.waitFor();
            return line == null ? "" : line;
        }
    }

    private static boolean isRunnable(Path script) throws InterruptedException {
        try {
            return "found".equals(firstLine(Runtime.getRuntime().exec(new String[] { script.toString() })));
        } catch (IOException e) {
            return false;
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testExecFindsAndRefindsACommandOffThePath(@TempDir Path tmp) throws IOException, InterruptedException {
        // A name unique to this test, so that no other test shares its remembered path
        String name = "oshi-exec-test-" + System.nanoTime();
        Path first = Files.createDirectory(tmp.resolve("first"));
        Path second = Files.createDirectory(tmp.resolve("second"));
        Path tool = first.resolve(name);
        Files.writeString(tool, "#!/bin/sh\necho found\n");
        assertThat(tool.toFile().setExecutable(true), is(true));
        // A temporary directory on a noexec mount cannot run the script at all
        assumeTrue(isRunnable(tool), "temporary directory does not allow execution");
        List<String> dirs = List.of(first.toString(), second.toString());
        assertThat(firstLine(ExecutingCommand.exec(new String[] { name }, null, dirs)), is("found"));
        // Moved after it was remembered: the stale path is dropped and the command found again
        Files.move(tool, second.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        assertThat(firstLine(ExecutingCommand.exec(new String[] { name }, null, dirs)), is("found"));
        // Gone entirely: starting it fails as it would have without the search
        Files.delete(second.resolve(name));
        assertThrows(IOException.class, () -> ExecutingCommand.exec(new String[] { name }, null, dirs));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testCommandThatRunsPastTheTimeoutIsStoppedAndReportsNothing() {
        long start = System.nanoTime();
        // exec, so that sleep replaces the shell: only some shells do so unasked, and a child left holding the
        // output open would keep the read waiting after the shell is stopped
        List<String> output = ExecutingCommand.runNative(new String[] { "sh", "-c", "echo partial; exec sleep 30" },
                null, 200L);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        assertThat("Output of a stopped command may be cut short, so none is reported", output, is(empty()));
        assertThat("The command should be stopped at about the timeout", millis, is(lessThan(10_000L)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testCommandThatPassesTheStopToItsChildIsStoppedWithIt() {
        // Like sudo, the shell runs a child that holds the output open and ends it when asked to end itself
        long start = System.nanoTime();
        List<String> output = ExecutingCommand
                .runNative(new String[] { "sh", "-c", "sleep 30 & c=$!; trap 'kill $c' TERM; wait $c" }, null, 200L);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        assertThat(output, is(empty()));
        assertThat("The child should end with the command, closing the output", millis, is(lessThan(10_000L)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testChildHoldingTheOutputDoesNotOutlastTheTimeout() {
        // The shell ignores the stop and backgrounds a child, so the forced stop ends the shell while the child
        // keeps the output open. AIX reaches the same state unasked, from a shell that forwards the stop only
        // through a trap it never runs while blocked in wait; there this waited for the child, 30 s for a 200 ms
        // timeout. Most shells close the output as the shell dies, so elsewhere this only guards the bound.
        long start = System.nanoTime();
        List<String> output = ExecutingCommand.runNative(new String[] { "sh", "-c", "trap '' TERM; sleep 30 & wait" },
                null, 200L);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        assertThat(output, is(empty()));
        assertThat("The read should not wait for the orphaned child", millis, is(lessThan(10_000L)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testInterruptedCallerIsGivenNoPartialOutput() throws InterruptedException {
        // The wait for the output now ends when its caller is interrupted, where the synchronous read it replaced
        // could not be interrupted and went on to the command's end. What it has read by then is as partial as a
        // stopped command's, so none of it is reported, and the command is left to the timeout as one.
        AtomicReference<List<String>> output = new AtomicReference<>();
        AtomicBoolean interrupted = new AtomicBoolean();
        Thread caller = new Thread(() -> {
            output.set(ExecutingCommand.runNative(new String[] { "sh", "-c", "echo partial; exec sleep 30" }, null,
                    5_000L));
            interrupted.set(Thread.currentThread().isInterrupted());
        });
        caller.start();
        // Long enough for the first line to have been read, and well short of the timeout the command is given
        Thread.sleep(300L);
        caller.interrupt();
        caller.join(3_000L);
        assertThat("The interrupt should end the call before the timeout", caller.isAlive(), is(false));
        assertThat("Output read before an interrupt may be cut short, so none is reported", output.get(), is(empty()));
        assertThat("The caller's interrupt should be preserved", interrupted.get(), is(true));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testCommandThatIgnoresTheStopIsStoppedForcibly() {
        // A signal ignored before exec stays ignored, so sleep does not end when asked to
        long start = System.nanoTime();
        List<String> output = ExecutingCommand.runNative(new String[] { "sh", "-c", "trap '' TERM; exec sleep 30" },
                null, 200L);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        assertThat(output, is(empty()));
        assertThat("The command should be stopped soon after the timeout", millis, is(lessThan(10_000L)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testErrorOutputLargerThanThePipeDoesNotStopTheCommand() {
        // About 140 KB of error output, more than a pipe holds on any platform tested, then one line of output
        String script = "i=0; while [ $i -lt 2000 ]; do "
                + "echo 0123456789012345678901234567890123456789012345678901234567890123456789 >&2; "
                + "i=$((i+1)); done; echo done";
        assertThat(ExecutingCommand.runNative(new String[] { "sh", "-c", script }, null, 30_000L),
                is(Collections.singletonList("done")));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testCommandThatReadsItsInputFindsItClosed() {
        // cat with no file copies its input, so it waits for input until that is closed
        long start = System.nanoTime();
        assertThat(ExecutingCommand.runNative(new String[] { "cat" }, null, 30_000L), is(empty()));
        assertThat((System.nanoTime() - start) / 1_000_000L, is(lessThan(10_000L)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testEnvironmentIsReplacedByTheOneGiven() {
        String[] envp = { "OSHI_FIXTURE=a=b" };
        assertThat(ExecutingCommand.runNative(new String[] { "sh", "-c", "echo \"$OSHI_FIXTURE|${HOME-unset}\"" }, envp,
                30_000L), is(Collections.singletonList("a=b|unset")));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testRunNativeIfSucceededChecksTheExitStatus() {
        assertThat(ExecutingCommand.runNativeIfSucceeded(new String[] { "sh", "-c", "echo found; exit 100" }, 0, 100),
                is(Collections.singletonList("found")));
        assertThat(ExecutingCommand.runNativeIfSucceeded(new String[] { "sh", "-c", "exit 0" }, 0, 100), is(empty()));
        assertThat(ExecutingCommand.runNativeIfSucceeded(new String[] { "sh", "-c", "echo partial; exit 1" }, 0, 100),
                is(nullValue()));
        assertThat(ExecutingCommand.runNativeIfSucceeded(new String[] { "oshi-no-such-command" }, 0), is(nullValue()));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testStoppedCommandDoesNotSucceed() {
        assertThat(
                ExecutingCommand.runNative(new String[] { "sh", "-c", "exec sleep 30" }, null, 200L, new int[] { 0 }),
                is(nullValue()));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testZeroTimeoutMeansNoLimit() {
        assertThat(ExecutingCommand.runNative(new String[] { "sh", "-c", "sleep 1; echo done" }, null, 0L),
                is(Collections.singletonList("done")));
    }
}
