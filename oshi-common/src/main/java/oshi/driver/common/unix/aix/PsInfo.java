/*
 * Copyright 2021-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.aix;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongFunction;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.util.FileUtil;
import oshi.util.tuples.Pair;

/**
 * Shared utility to query AIX {@code /proc/<pid>/psinfo} and {@code /proc/<pid>/lwp/<tid>/lwpsinfo}, and to read a
 * process's arguments and environment from {@code /proc/<pid>/as} through a {@link ProcAddressSpace} the JNA or FFM
 * backend opens.
 */
@ThreadSafe
public final class PsInfo {

    private static final Logger LOG = LoggerFactory.getLogger(PsInfo.class);

    /**
     * The largest exec argument area AIX allows for a process's arguments and environment together: 16 MiB, at the
     * maximum {@code ncargs} of 4096 blocks of 4 KiB.
     */
    public static final int MAX_ARG_BYTES = 4096 * 4096;

    /** The page size the address space is read in. AIX has several page sizes; 4 KiB is the smallest. */
    private static final long PAGE_SIZE = 4096L;

    private PsInfo() {
    }

    /**
     * Reads {@code /proc/<pid>/psinfo}.
     *
     * @param pid the process ID
     * @return a structure containing information for the requested process, or {@code null} if the file could not be
     *         read or could not be parsed
     */
    public static @Nullable AixPsInfo queryPsInfo(int pid) {
        String path = String.format(Locale.ROOT, "/proc/%d/psinfo", pid);
        ByteBuffer buff = FileUtil.readAllBytesAsBuffer(path);
        if (buff.remaining() == 0) {
            // Short-lived processes commonly disappear from /proc between enumeration and read, so this is expected
            // often enough that it belongs at debug rather than warn.
            LOG.debug("psinfo file empty or unreadable for pid {} ({})", pid, path);
            return null;
        }
        int sz = buff.remaining();
        try {
            return new AixPsInfo(buff);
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
     * @return a structure containing information for the requested thread, or {@code null} if the file could not be
     *         read or could not be parsed
     */
    public static @Nullable AixLwpsInfo queryLwpsInfo(int pid, int tid) {
        String path = String.format(Locale.ROOT, "/proc/%d/lwp/%d/lwpsinfo", pid, tid);
        ByteBuffer buff = FileUtil.readAllBytesAsBuffer(path);
        if (buff.remaining() == 0) {
            LOG.debug("lwpsinfo file empty or unreadable for pid {} tid {} ({})", pid, tid, path);
            return null;
        }
        try {
            return new AixLwpsInfo(buff);
        } catch (RuntimeException e) {
            LOG.debug("Failed to parse lwpsinfo for pid {} tid {}", pid, tid, e);
            return null;
        }
    }

    /**
     * Reads a process's arguments and environment from its address space, at the addresses its {@code psinfo} gives. On
     * AIX {@code pr_argv} and {@code pr_envp} give the addresses of the pointer tables, which are read first, and the
     * process's data model is in byte 17 of {@code /proc/<pid>/status}.
     *
     * @param pid    the process ID
     * @param psinfo the process's {@code psinfo}, or {@code null} if it could not be read
     * @param opener opens {@code /proc/<pid>/as} with buffers of the given page size, returning {@code null} if it
     *               cannot be opened
     * @return a pair of the argument list and the environment map, both empty if they could not be read
     */
    public static Pair<List<String>, Map<String, String>> queryArgsEnv(int pid, @Nullable AixPsInfo psinfo,
            LongFunction<@Nullable ProcAddressSpace> opener) {
        List<String> args = new ArrayList<>();
        Map<String, String> env = new LinkedHashMap<>();
        if (psinfo == null) {
            LOG.trace("Failed to read psinfo file for pid: {} ", pid);
            return new Pair<>(args, env);
        }
        int argc = psinfo.pr_argc;
        // A process may have no arguments; each one takes at least its terminating byte of the exec argument area
        if (argc < 0 || argc > MAX_ARG_BYTES) {
            LOG.trace("Failed argc sanity check: argc={}", argc);
            return new Pair<>(args, env);
        }
        long increment;
        try {
            byte[] status = Files.readAllBytes(Paths.get("/proc/" + pid + "/status"));
            increment = status.length > 17 && status[17] == 1 ? 8 : 4;
        } catch (IOException e) {
            return new Pair<>(args, env);
        }
        try (ProcAddressSpace reader = opener.apply(PAGE_SIZE)) {
            if (reader == null) {
                return new Pair<>(args, env);
            }
            // Read the pointers to the arg strings. On AIX argv points to the pointer array, so dereference once.
            long[] argPtr = new long[argc];
            long argp = reader.readPointer(psinfo.pr_argv, increment);
            if (argp != 0) {
                for (int i = 0; i < argc; i++) {
                    argPtr[i] = reader.readPointer(argp + i * increment, increment);
                }
            }
            // Also read the pointers to the env strings. As with argv, envp points to the pointer table, so
            // dereference once. The table is null-terminated; each string takes at least its terminating byte of the
            // exec argument area, which bounds their number if the null pointer is never found.
            List<Long> envPtrList = new ArrayList<>();
            long envTable = reader.readPointer(psinfo.pr_envp, increment);
            for (int i = 0; envTable != 0 && i < MAX_ARG_BYTES; i++) {
                long envPtr = reader.readPointer(envTable + i * increment, increment);
                if (envPtr == 0) {
                    break;
                }
                envPtrList.add(envPtr);
            }
            // Now read the arg strings
            for (int i = 0; i < argPtr.length && argPtr[i] != 0; i++) {
                String argStr = reader.readString(argPtr[i]);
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
}
