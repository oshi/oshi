/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import oshi.driver.common.unix.ProcAddressSpace;
import oshi.util.tuples.Pair;

class PsInfoTest {

    private static final int PAGE = 64;
    private static final long ARGV = 0x100L;

    /** An address space backed by a byte array. */
    private static final class ArraySpace extends ProcAddressSpace {
        private final byte[] memory;
        private final ByteBuffer buffer;

        ArraySpace(byte[] memory) {
            this(memory, ByteBuffer.allocate(2 * PAGE));
        }

        private ArraySpace(byte[] memory, ByteBuffer buffer) {
            super(buffer, PAGE, PsInfo.MAX_ARG_BYTES);
            this.memory = memory;
            this.buffer = buffer;
        }

        @Override
        protected long readPages(long offset) {
            if (offset >= memory.length) {
                return -1;
            }
            int n = (int) Math.min(buffer.capacity(), memory.length - offset);
            for (int i = 0; i < n; i++) {
                buffer.put(i, memory[(int) offset + i]);
            }
            return n;
        }

        @Override
        public void close() {
            // nothing to release
        }
    }

    /**
     * Lays out a process's argument and environment tables and strings as a process of the given pointer size would.
     */
    private static byte[] addressSpace(int ptrSize, List<String> args, List<String> env) {
        byte[] memory = new byte[256 * PAGE];
        ByteBuffer bb = ByteBuffer.wrap(memory).order(ByteOrder.nativeOrder());
        long table = ARGV;
        long strings = 128L * PAGE;
        for (List<String> list : List.of(args, env)) {
            for (String s : list) {
                putPointer(bb, table, strings, ptrSize);
                byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
                System.arraycopy(bytes, 0, memory, (int) strings, bytes.length);
                strings += bytes.length + 1;
                table += ptrSize;
            }
            // Null terminator
            putPointer(bb, table, 0L, ptrSize);
            table += ptrSize;
        }
        return memory;
    }

    private static void putPointer(ByteBuffer bb, long at, long value, int ptrSize) {
        if (ptrSize == 8) {
            bb.putLong((int) at, value);
        } else {
            bb.putInt((int) at, (int) value);
        }
    }

    private static SolarisPsInfo psinfo(int argc, int ptrSize) {
        SolarisPsInfo info = new SolarisPsInfo(ByteBuffer.allocate(1024));
        info.pr_argc = argc;
        info.pr_argv = ARGV;
        info.pr_envp = ARGV + (argc + 1L) * ptrSize;
        info.pr_dmodel = (byte) (ptrSize / 4);
        return info;
    }

    @Test
    void testBytesToString() {
        assertThat(PsInfo.bytesToString(new byte[] { 'a', 'b', 'c', 0, 'd' }), is("abc"));
        assertThat(PsInfo.bytesToString(new byte[] { 'a', 'b', 'c' }), is("abc"));
        assertThat(PsInfo.bytesToString(new byte[0]), is(""));
        assertThat(PsInfo.bytesToString(new byte[] { 0 }), is(""));
    }

    @Test
    void testQueryArgsEnv() {
        List<String> args = List.of("/usr/bin/java", "-version");
        List<String> env = List.of("HOME=/root", "LANG=C.UTF-8");
        for (int ptrSize : new int[] { 4, 8 }) {
            byte[] memory = addressSpace(ptrSize, args, env);
            Pair<List<String>, Map<String, String>> result = PsInfo.queryArgsEnv(1, psinfo(args.size(), ptrSize),
                    pageSize -> new ArraySpace(memory));
            assertThat(result.getA(), is(args));
            assertThat(result.getB().keySet(), contains("HOME", "LANG"));
            assertThat(result.getB().get("LANG"), is("C.UTF-8"));
        }
    }

    @Test
    void testQueryEnvWithoutArgs() {
        byte[] memory = addressSpace(8, List.of(), List.of("A=1"));
        Pair<List<String>, Map<String, String>> result = PsInfo.queryArgsEnv(1, psinfo(0, 8),
                pageSize -> new ArraySpace(memory));
        assertThat(result.getA(), is(empty()));
        assertThat(result.getB().get("A"), is("1"));
    }

    @Test
    void testQueryManyEnv() {
        List<String> env = IntStream.range(0, 600).mapToObj(i -> "V" + i + "=" + i).toList();
        byte[] memory = addressSpace(8, List.of("a"), env);
        Pair<List<String>, Map<String, String>> result = PsInfo.queryArgsEnv(1, psinfo(1, 8),
                pageSize -> new ArraySpace(memory));
        assertThat(result.getB().size(), is(600));
        assertThat(result.getB().get("V599"), is("599"));
    }

    @Test
    void testQueryArgsEnvRejectsBadTables() {
        AtomicInteger opened = new AtomicInteger();
        byte[] memory = addressSpace(8, List.of("a"), List.of());
        // A data model that does not match the table spacing, and a negative argument count, are not read
        SolarisPsInfo wrongModel = psinfo(1, 8);
        wrongModel.pr_dmodel = 1;
        SolarisPsInfo negative = psinfo(1, 8);
        negative.pr_argc = -1;
        for (SolarisPsInfo info : List.of(wrongModel, negative)) {
            Pair<List<String>, Map<String, String>> result = PsInfo.queryArgsEnv(1, info, pageSize -> {
                opened.incrementAndGet();
                return new ArraySpace(memory);
            });
            assertThat(result.getA(), is(empty()));
            assertThat(result.getB(), is(anEmptyMap()));
        }
        assertThat(opened.get(), is(0));
        // Nor is a missing psinfo, or an address space that cannot be opened
        assertThat(PsInfo.queryArgsEnv(1, null, pageSize -> new ArraySpace(memory)).getA(), is(empty()));
        assertThat(PsInfo.queryArgsEnv(1, psinfo(1, 8), pageSize -> null).getA(), is(empty()));
    }
}
