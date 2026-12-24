/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;

/**
 * A class for executing on the command line and returning the result of execution.
 * <p>
 * A command named without a path that cannot be started from the {@code PATH} is looked for in the {@code sbin}
 * directories, where many of the system tools OSHI runs live. A non-login shell, a cron job or a service manager may
 * leave those directories off the {@code PATH} that OSHI inherits; NetBSD's {@code sshd}, for one, gives a non-login
 * session only {@code /usr/bin:/bin:/usr/pkg/bin:/usr/local/bin}, without the {@code /sbin/sysctl} that most of its
 * values come from.
 */
@ThreadSafe
public final class ExecutingCommand {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutingCommand.class);

    private static final String[] DEFAULT_ENV = getDefaultEnv();

    /**
     * How long a command may run before it is stopped, in milliseconds; zero or negative for no limit.
     */
    static final int TIMEOUT_MILLIS = GlobalConfig.get(GlobalConfig.OSHI_UTIL_COMMAND_TIMEOUT, 60_000);

    // How long a command asked to end may take before it is stopped forcibly
    private static final long STOP_GRACE_MILLIS = 1000L;

    // How long after a command has been stopped forcibly its output may still be arriving
    private static final long READ_GRACE_MILLIS = 500L;

    /**
     * Where a command's error output goes. Only its standard output is read, and error output left in its pipe would
     * stop a command that wrote more than the pipe holds.
     */
    private static final ProcessBuilder.Redirect DISCARD = ProcessBuilder.Redirect
            .to(new File(PlatformEnum.getCurrentPlatform() == PlatformEnum.WINDOWS ? "NUL" : "/dev/null"));

    /**
     * Where to look, in order, for a command that cannot be started from the {@code PATH}.
     */
    private static final List<String> SBIN_DIRS = Collections
            .unmodifiableList(Arrays.asList("/sbin", "/usr/sbin", "/usr/local/sbin", "/usr/pkg/sbin"));

    /**
     * Commands found in {@link #SBIN_DIRS} after failing to start by name, keyed by that name, so that a later run
     * starts them by path without failing first.
     */
    private static final Map<String, String> SBIN_PATHS = new ConcurrentHashMap<>();

    private ExecutingCommand() {
    }

    private static String[] getDefaultEnv() {
        if (PlatformEnum.getCurrentPlatform() == PlatformEnum.WINDOWS) {
            return new String[] { "LANGUAGE=C" };
        } else {
            return new String[] { "LC_ALL=C" };
        }
    }

    /**
     * Executes a command on the native command line and returns the result. This is a convenience method to call
     * {@link java.lang.Runtime#exec(String)} and capture the resulting output in a list of Strings. On Windows,
     * built-in commands not associated with an executable program may require {@code cmd.exe /c} to be prepended to the
     * command.
     *
     * @param cmdToRun Command to run
     * @return A list of Strings representing the result of the command, or empty string if the command failed
     */
    public static List<String> runNative(String cmdToRun) {
        String[] cmd = cmdToRun.split(" ");
        return runNative(cmd);
    }

    /**
     * Executes a command on the native command line and returns the result line by line. This is a convenience method
     * to call {@link java.lang.Runtime#exec(String[])} and capture the resulting output in a list of Strings. On
     * Windows, built-in commands not associated with an executable program may require the strings {@code cmd.exe} and
     * {@code /c} to be prepended to the array.
     *
     * @param cmdToRunWithArgs Command to run and args, in an array
     * @return A list of Strings representing the result of the command, or empty string if the command failed
     */
    public static List<String> runNative(String[] cmdToRunWithArgs) {
        return runNative(cmdToRunWithArgs, DEFAULT_ENV);
    }

    /**
     * Executes a command on the native command line and returns the result line by line. This is a convenience method
     * to call {@link java.lang.Runtime#exec(String[])} and capture the resulting output in a list of Strings. On
     * Windows, built-in commands not associated with an executable program may require the strings {@code cmd.exe} and
     * {@code /c} to be prepended to the array.
     *
     * @param cmdToRunWithArgs Command to run and args, in an array
     * @param envp             array of strings, each element of which has environment variable settings in the format
     *                         name=value, or null if the subprocess should inherit the environment of the current
     *                         process.
     * @return A list of Strings representing the result of the command, or empty string if the command failed
     */
    public static List<String> runNative(String[] cmdToRunWithArgs, String @Nullable [] envp) {
        return runNative(cmdToRunWithArgs, envp, TIMEOUT_MILLIS);
    }

    /**
     * Executes a command, stopping it if it runs longer than a timeout.
     *
     * @param cmdToRunWithArgs Command to run and args, in an array
     * @param envp             the environment, or {@code null} to inherit this process's
     * @param timeoutMillis    how long the command may run, in milliseconds; zero or negative for no limit
     * @return the lines of the command's output, or an empty list if it failed or was stopped
     */
    static List<String> runNative(String[] cmdToRunWithArgs, String @Nullable [] envp, long timeoutMillis) {
        List<String> output = runNative(cmdToRunWithArgs, envp, timeoutMillis, null);
        return output == null ? Collections.emptyList() : output;
    }

    /**
     * Executes a command, stopping it if it runs longer than a timeout, and checks its exit status if asked to.
     *
     * @param cmdToRunWithArgs Command to run and args, in an array
     * @param envp             the environment, or {@code null} to inherit this process's
     * @param timeoutMillis    how long the command may run, in milliseconds; zero or negative for no limit
     * @param successStatuses  the exit statuses that mean the command succeeded, or {@code null} to accept any
     * @return the lines of the command's output, or {@code null} if it failed, was stopped, or exited with a status not
     *         among {@code successStatuses}
     */
    static @Nullable List<String> runNative(String[] cmdToRunWithArgs, String @Nullable [] envp, long timeoutMillis,
            int @Nullable [] successStatuses) {
        Process p = null;
        ScheduledFuture<?> timer = null;
        AtomicBoolean stopped = new AtomicBoolean();
        try {
            p = exec(cmdToRunWithArgs, envp, SBIN_DIRS);
            timer = stopAfter(p, timeoutMillis, stopped);
            List<String> output = getProcessOutput(p, cmdToRunWithArgs, timeoutMillis, stopped);
            if (!stopped.get()) {
                if (successStatuses == null) {
                    return output;
                }
                // Still running only if the read ended before the command did, which leaves no status to check
                if (!p.isAlive() && hasStatus(p.exitValue(), successStatuses)) {
                    return output;
                }
                LOG.debug("Command {} did not succeed", Arrays.toString(cmdToRunWithArgs));
                return null;
            }
            // Its output may end part way through a line or a table, so report it as failed
            LOG.debug("Stopped command {} after {} ms", Arrays.toString(cmdToRunWithArgs), timeoutMillis);
        } catch (SecurityException | IOException e) {
            LOG.trace("Couldn't run command {}", Arrays.toString(cmdToRunWithArgs), e);
        } finally {
            // Ensure all resources are released
            if (p != null) {
                destroyProcess(p);
                // One still running has not been stopped by the timeout yet, which only an interrupted read gets ahead
                // of. Its stop is left scheduled, since destroyProcess only asks it to end and a command that ignores
                // that would otherwise outlive the limit it was given: cancelling here would drop the forced stop
                // behind it. A timer exists only once the command has started.
                if (timer != null && !p.isAlive()) {
                    timer.cancel(false);
                }
            }
        }
        return null;
    }

    /**
     * Executes a command and returns its output only if it exits with one of the given statuses. Use it where a command
     * that fails and one that finds nothing both print nothing, and only the exit status tells them apart.
     *
     * @param cmdToRunWithArgs Command to run and args, in an array
     * @param successStatuses  the exit statuses that mean the command succeeded
     * @return the lines of the command's output, or {@code null} if it could not be run, was stopped, or exited with
     *         any other status
     */
    public static @Nullable List<String> runNativeIfSucceeded(String[] cmdToRunWithArgs, int... successStatuses) {
        return runNative(cmdToRunWithArgs, DEFAULT_ENV, TIMEOUT_MILLIS, successStatuses);
    }

    private static boolean hasStatus(int status, int[] statuses) {
        for (int s : statuses) {
            if (s == status) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stops a command once a timeout passes, unless the returned task is cancelled first. A command blocked on a
     * resource that does not answer, such as a network file system, would otherwise hold its caller for as long.
     *
     * @param p             the command
     * @param timeoutMillis how long it may run, in milliseconds; zero or negative for no limit
     * @param stopped       set once the command has been stopped
     * @return the task to cancel when the command finishes, or {@code null} if there is no limit
     */
    static @Nullable ScheduledFuture<?> stopAfter(Process p, long timeoutMillis, AtomicBoolean stopped) {
        if (timeoutMillis <= 0) {
            return null;
        }
        return Timer.EXECUTOR.schedule(() -> {
            // One that has exited may still be having its output read, which is then complete
            if (p.isAlive()) {
                stopped.set(true);
                // Asked to end first, as a command that runs another, such as sudo, passes that on to it, while a
                // forced stop ends only the command, leaving the other holding the output open
                p.destroy();
                Timer.EXECUTOR.schedule(() -> {
                    if (p.isAlive()) {
                        p.destroyForcibly();
                    }
                }, STOP_GRACE_MILLIS, TimeUnit.MILLISECONDS);
            }
        }, timeoutMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * Holds the threads that read command output, created on first use. They are pooled because every command uses one,
     * and a command costs far more than a thread; one is held past its command only when it is left waiting on a child
     * the command left behind, which is rare.
     */
    private static final class Reader {
        private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
            // A daemon, so that a read left waiting on a command's child cannot keep the JVM alive
            Thread t = new Thread(r, "oshi-command-reader");
            t.setDaemon(true);
            return t;
        });

        private Reader() {
        }
    }

    /**
     * Holds the thread that stops commands, created on first use.
     */
    private static final class Timer {
        private static final ScheduledThreadPoolExecutor EXECUTOR = create();

        private Timer() {
        }

        private static ScheduledThreadPoolExecutor create() {
            ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, r -> {
                // A daemon, so that a command still being timed cannot keep the JVM alive
                Thread t = new Thread(r, "oshi-command-timeout");
                t.setDaemon(true);
                return t;
            });
            executor.setRemoveOnCancelPolicy(true);
            // Ends the thread once no command has run for a while
            executor.setKeepAliveTime(1, TimeUnit.MINUTES);
            executor.allowCoreThreadTimeOut(true);
            return executor;
        }
    }

    /**
     * Starts a command. Its input is closed at once, as no command run here reads it, so one that would wait on it ends
     * instead.
     *
     * @param cmd   the command and its arguments
     * @param envp  the environment, as {@code name=value} strings, or {@code null} to inherit this process's
     * @param error where the command's error output goes
     * @return the started process
     * @throws IOException if the command cannot be started
     */
    static Process start(String[] cmd, String @Nullable [] envp, ProcessBuilder.Redirect error) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectError(error);
        if (envp != null) {
            // Replaces the environment, as Runtime.exec does
            Map<String, String> env = pb.environment();
            env.clear();
            for (String entry : envp) {
                int eq = entry.indexOf('=', 1);
                if (eq > 0) {
                    env.put(entry.substring(0, eq), entry.substring(eq + 1));
                }
            }
        }
        Process p = pb.start();
        ExceptionUtil.runSilently(() -> p.getOutputStream().close());
        return p;
    }

    /**
     * Starts a command, looking for one named without a path in the given directories if it cannot be started by name.
     * A path found that way is remembered once the command has started from it, and forgotten if it later fails to.
     *
     * @param cmd  the command and its arguments
     * @param envp the environment, or {@code null} to inherit this process's
     * @param dirs the directories to search, in order
     * @return the started process
     * @throws IOException if the command cannot be started
     */
    static Process exec(String[] cmd, String @Nullable [] envp, List<String> dirs) throws IOException {
        String name = cmd.length > 0 ? cmd[0] : "";
        String known = SBIN_PATHS.get(name);
        if (known != null) {
            try {
                return start(withExecutable(cmd, known), envp, DISCARD);
            } catch (IOException e) {
                // Moved or removed since it was found: look for it again
                SBIN_PATHS.remove(name, known);
            }
        }
        try {
            return start(cmd, envp, DISCARD);
        } catch (IOException e) {
            String found = PlatformEnum.getCurrentPlatform() == PlatformEnum.WINDOWS ? null
                    : findExecutable(dirs, name);
            if (found == null) {
                throw e;
            }
            Process p = start(withExecutable(cmd, found), envp, DISCARD);
            SBIN_PATHS.put(name, found);
            return p;
        }
    }

    /**
     * Finds an executable file of the given name in the given directories.
     *
     * @param dirs the directories to search, in order
     * @param name the command name, which must not contain a path separator
     * @return the path of the first executable file found, or {@code null} if the name contains a separator or no
     *         directory holds one
     */
    static @Nullable String findExecutable(List<String> dirs, String name) {
        if (name.isEmpty() || name.indexOf('/') >= 0) {
            return null;
        }
        for (String dir : dirs) {
            File file = new File(dir, name);
            if (file.isFile() && file.canExecute()) {
                return file.getPath();
            }
        }
        return null;
    }

    private static String[] withExecutable(String[] cmd, String path) {
        String[] resolved = cmd.clone();
        resolved[0] = path;
        return resolved;
    }

    /**
     * Reads a command's output, waiting no longer than the command itself is allowed to take.
     * <p>
     * The read runs on another thread so that this wait can end on time. A child the command leaves behind keeps the
     * output open after the command itself is gone, and the read then blocks for as long as that child runs, which
     * without this would leave the timeout bounding nothing: a 200 ms limit has waited 30 s on AIX, whose shell
     * forwards the stop to its child only through a trap it never runs while blocked in {@code wait}. Nothing can end
     * that read from here. Closing the stream does not: a read already blocked in the kernel holds the open file, so
     * dropping the descriptor leaves it waiting. The forced stop does not either, since it reaches only the command.
     *
     * @param p             the command
     * @param cmd           the command and its arguments, for logging
     * @param timeoutMillis how long the command may run, in milliseconds; zero or negative for no limit
     * @param stopped       set if the output could not be read to its end
     * @return the lines read
     */
    private static List<String> getProcessOutput(Process p, String[] cmd, long timeoutMillis, AtomicBoolean stopped) {
        List<String> sa = Collections.synchronizedList(new ArrayList<String>());
        Future<?> read = Reader.EXECUTOR.submit(() -> readInto(p, cmd, sa));
        try {
            if (timeoutMillis <= 0) {
                read.get();
            } else {
                // By this point the command has been stopped forcibly, so a read still waiting is waiting on a child
                read.get(timeoutMillis + STOP_GRACE_MILLIS + READ_GRACE_MILLIS, TimeUnit.MILLISECONDS);
            }
        } catch (TimeoutException e) {
            // Left to finish whenever its child does, holding only a daemon thread. The command counts as stopped:
            // its output ends wherever the read got to, which is no more trustworthy than a stopped command's
            stopped.set(true);
            LOG.debug("Gave up reading output from {} after {} ms", Arrays.toString(cmd),
                    timeoutMillis + STOP_GRACE_MILLIS + READ_GRACE_MILLIS);
        } catch (ExecutionException e) {
            LOG.trace("Problem reading output from {}", Arrays.toString(cmd), e);
        } catch (InterruptedException ie) {
            // Ends the wait where the old synchronous read ignored it, so the output is as partial as a stopped
            // command's and counts the same. Only the read's own wait ends here; the command is left to the timeout
            stopped.set(true);
            LOG.trace("Interrupted while reading output from {}", Arrays.toString(cmd), ie);
            Thread.currentThread().interrupt();
        }
        // A snapshot, since the read may still be adding to the list
        synchronized (sa) {
            return new ArrayList<>(sa);
        }
    }

    private static void readInto(Process p, String[] cmd, List<String> sa) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream(), Charset.defaultCharset()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sa.add(line);
            }
            p.waitFor();
        } catch (IOException e) {
            LOG.trace("Problem reading output from {}", Arrays.toString(cmd), e);
        } catch (InterruptedException ie) {
            LOG.trace("Interrupted while reading output from {}", Arrays.toString(cmd), ie);
            Thread.currentThread().interrupt();
        }
    }

    static void destroyProcess(Process p) {
        // Windows and Solaris don't close descriptors on destroy,
        // so we must handle separately
        if (PlatformEnum.getCurrentPlatform() == PlatformEnum.WINDOWS
                || PlatformEnum.getCurrentPlatform() == PlatformEnum.SOLARIS) {
            ExceptionUtil.runSilently(() -> p.getOutputStream().close());
            ExceptionUtil.runSilently(() -> p.getInputStream().close());
            ExceptionUtil.runSilently(() -> p.getErrorStream().close());
        }
        p.destroy();
    }

    /**
     * Return first line of response for selected command.
     *
     * @param cmd2launch String command to be launched
     * @return String or empty string if command failed
     */
    public static String getFirstAnswer(String cmd2launch) {
        return getAnswerAt(cmd2launch, 0);
    }

    /**
     * Return response on selected line index (0-based) after running selected command.
     *
     * @param cmd2launch String command to be launched
     * @param answerIdx  int index of line in response of the command
     * @return String whole line in response or empty string if invalid index or running of command fails
     */
    public static String getAnswerAt(String cmd2launch, int answerIdx) {
        List<String> sa = ExecutingCommand.runNative(cmd2launch);

        if (answerIdx >= 0 && answerIdx < sa.size()) {
            return sa.get(answerIdx);
        }
        return "";
    }

    /**
     * Executes a command that may require elevated privileges. If already running as root or no sudo prefix is
     * configured, delegates directly to {@link #runNative(String)}. If a sudo prefix is configured and the command is
     * in the allowlist, prepends the prefix before execution. If the command is not in the allowlist, attempts to run
     * without the prefix (the command may still succeed if permissions allow).
     *
     * @param cmdToRun Command to run
     * @return A list of Strings representing the result of the command, or empty list if the command failed
     */
    public static List<String> runPrivilegedNative(String cmdToRun) {
        // If already elevated or no sudo prefix configured, run directly
        String prefix = PrivilegedUtil.getPrefix();
        if (UserGroupInfo.isElevated() || prefix.isEmpty()) {
            return runNative(cmdToRun);
        }

        // Check if command is in allowlist
        if (!PrivilegedUtil.isCommandAllowed(cmdToRun, PrivilegedUtil.getCommandAllowlist())) {
            LOG.debug("Command not in allowlist, running without prefix: {}", cmdToRun);
            return runNative(cmdToRun);
        }

        // Prepend prefix and execute
        String privilegedCmd = prefix + " " + cmdToRun;
        LOG.debug("Executing privileged command: {}", privilegedCmd);
        return runNative(privilegedCmd);
    }

    /**
     * Return first line of response for selected privileged command.
     *
     * @param cmd2launch String command to be launched with privilege escalation if needed
     * @return String or empty string if command failed or privilege requirements were not met
     */
    public static String getFirstPrivilegedAnswer(String cmd2launch) {
        List<String> sa = runPrivilegedNative(cmd2launch);
        if (sa.isEmpty()) {
            return "";
        }
        return sa.get(0);
    }

}
