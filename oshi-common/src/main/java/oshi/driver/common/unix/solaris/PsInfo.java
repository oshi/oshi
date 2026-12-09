/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.solaris;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongFunction;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.Memoizer;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * Shared utility to parse Solaris {@code /proc/<pid>/psinfo}, {@code /proc/<pid>/lwp/<tid>/lwpsinfo} and
 * {@code /proc/<pid>/usage}, and to read a process's arguments and environment from {@code /proc/<pid>/as} through a
 * {@link ProcAddressSpace} the JNA or FFM backend opens.
 */
@ThreadSafe
public final class PsInfo {

    private static final Logger LOG = LoggerFactory.getLogger(PsInfo.class);

    /**
     * The size of a process's exec argument area: the 2 MiB that Solaris allows a 64-bit process for its arguments and
     * environment together ({@code NCARGS64}).
     */
    public static final int MAX_ARG_BYTES = 0x200000;

    private static final Supplier<Long> PAGE_SIZE = Memoizer
            .memoize(() -> ParseUtil.parseLongOrDefault(ExecutingCommand.getFirstAnswer("pagesize"), 4096L));

    private PsInfo() {
    }

    /**
     * Reads {@code /proc/<pid>/psinfo}.
     *
     * @param pid the process ID
     * @return populated {@link SolarisPsInfo}, or {@code null} if the file isn't readable
     */
    public static @Nullable SolarisPsInfo queryPsInfo(int pid) {
        String path = String.format(Locale.ROOT, "/proc/%d/psinfo", pid);
        ByteBuffer buff = FileUtil.readAllBytesAsBuffer(path);
        if (buff.remaining() == 0) {
            // Short-lived processes (e.g. test forks) commonly disappear from /proc
            // between enumeration and read. Logging at debug avoids CI noise.
            LOG.debug("psinfo file empty or unreadable for pid {} ({})", pid, path);
            return null;
        }
        int sz = buff.remaining();
        try {
            return new SolarisPsInfo(buff);
        } catch (RuntimeException e) {
            LOG.warn("Failed to parse psinfo for pid {} (file size {} bytes)", pid, sz, e);
            return null;
        }
    }

    /**
     * Reads {@code /proc/<pid>/lwp/<tid>/lwpsinfo}.
     *
     * @param pid the process ID
     * @param tid the thread ID (lwpid)
     * @return populated {@link SolarisLwpsInfo}, or {@code null} if not readable
     */
    public static @Nullable SolarisLwpsInfo queryLwpsInfo(int pid, int tid) {
        ByteBuffer buff = FileUtil
                .readAllBytesAsBuffer(String.format(Locale.ROOT, "/proc/%d/lwp/%d/lwpsinfo", pid, tid));
        if (buff.remaining() == 0) {
            return null;
        }
        try {
            return new SolarisLwpsInfo(buff);
        } catch (RuntimeException e) {
            LOG.debug("Failed to parse lwpsinfo for pid {} tid {}", pid, tid, e);
            return null;
        }
    }

    /**
     * Reads {@code /proc/<pid>/usage}.
     *
     * @param pid the process ID
     * @return populated {@link SolarisPrUsage}, or {@code null} if not readable
     */
    public static @Nullable SolarisPrUsage queryPrUsage(int pid) {
        ByteBuffer buff = FileUtil.readAllBytesAsBuffer(String.format(Locale.ROOT, "/proc/%d/usage", pid));
        if (buff.remaining() == 0) {
            return null;
        }
        try {
            return new SolarisPrUsage(buff);
        } catch (RuntimeException e) {
            LOG.debug("Failed to parse usage for pid {}", pid, e);
            return null;
        }
    }

    /**
     * Reads {@code /proc/<pid>/lwp/<tid>/lwpusage}, the LWP's {@code prusage_t}.
     *
     * @param pid the process ID
     * @param tid the thread ID
     * @return populated {@link SolarisPrUsage}, or {@code null} if not readable
     */
    public static @Nullable SolarisPrUsage queryPrUsage(int pid, int tid) {
        ByteBuffer buff = FileUtil
                .readAllBytesAsBuffer(String.format(Locale.ROOT, "/proc/%d/lwp/%d/lwpusage", pid, tid));
        if (buff.remaining() == 0) {
            return null;
        }
        try {
            return new SolarisPrUsage(buff);
        } catch (RuntimeException e) {
            LOG.debug("Failed to parse lwp usage for pid {} tid {}", pid, tid, e);
            return null;
        }
    }

    /**
     * Gets the memory page size, from the {@code pagesize} command on first use.
     *
     * @return the page size in bytes
     */
    public static long pageSize() {
        return PAGE_SIZE.get();
    }

    /**
     * Reads a process's arguments and environment from its address space, at the addresses its {@code psinfo} gives.
     *
     * @param pid    the process ID
     * @param psinfo the process's {@code psinfo}, or {@code null} if it could not be read
     * @param opener opens {@code /proc/<pid>/as} with buffers of the given page size, returning {@code null} if it
     *               cannot be opened
     * @return a pair of the argument list and the environment map, both empty if they could not be read
     */
    public static Pair<List<String>, Map<String, String>> queryArgsEnv(int pid, @Nullable SolarisPsInfo psinfo,
            LongFunction<@Nullable ProcAddressSpace> opener) {
        List<String> args = new ArrayList<>();
        Map<String, String> env = new LinkedHashMap<>();
        if (psinfo == null) {
            LOG.trace("Failed to read psinfo file for pid: {} ", pid);
            return new Pair<>(args, env);
        }
        int argc = psinfo.pr_argc;
        long argv = psinfo.pr_argv;
        long envp = psinfo.pr_envp;
        // Process data model 1 = 32 bit, 2 = 64 bit
        long increment = psinfo.pr_dmodel * 4L;
        // The argv table and its null terminator immediately precede envp. A process may have no arguments; each one
        // takes at least its terminating byte of the exec argument area.
        if (argc < 0 || argc > MAX_ARG_BYTES || increment == 0 || increment != (envp - argv) / (argc + 1)) {
            LOG.trace("Failed argument table sanity check: argc={} dm={} diff={}", argc, psinfo.pr_dmodel, envp - argv);
            return new Pair<>(args, env);
        }
        try (ProcAddressSpace reader = opener.apply(pageSize())) {
            if (reader == null) {
                return new Pair<>(args, env);
            }
            // Read the pointers to the arg strings. We know argc so we can count them.
            long[] argp = new long[argc];
            long offset = argv;
            for (int i = 0; i < argc; i++) {
                argp[i] = reader.readPointer(offset, increment);
                offset += increment;
            }
            // Also read the pointers to the env strings. We don't know how many, so stop at the null pointer. Each
            // string takes at least its terminating byte of the exec argument area, which bounds their number if the
            // null pointer is never found.
            List<Long> envPtrList = new ArrayList<>();
            offset = envp;
            for (int i = 0; i < MAX_ARG_BYTES; i++) {
                long addr = reader.readPointer(offset, increment);
                if (addr == 0) {
                    break;
                }
                envPtrList.add(addr);
                offset += increment;
            }
            // Now read the arg strings
            for (int i = 0; i < argp.length && argp[i] != 0; i++) {
                String argStr = reader.readString(argp[i]);
                if (!argStr.isEmpty()) {
                    args.add(argStr);
                }
            }
            // And now read the env strings
            for (Long envPtr : envPtrList) {
                String envStr = reader.readString(envPtr);
                int idx = envStr.indexOf('=');
                if (idx > 0) {
                    env.put(envStr.substring(0, idx), envStr.substring(idx + 1));
                }
            }
        }
        return new Pair<>(args, env);
    }

    /**
     * Trims a NUL-terminated byte array to a UTF-8 String.
     *
     * @param bytes the buffer
     * @return the trimmed String
     */
    public static String bytesToString(byte[] bytes) {
        int len = 0;
        while (len < bytes.length && bytes[len] != 0) {
            len++;
        }
        return new String(Arrays.copyOf(bytes, len), StandardCharsets.UTF_8);
    }
}
