/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

class ProcAddressSpaceTest {

    private static final int PAGE = 16;
    private static final int ARG_BYTES = 100_000;

    /** An address space backed by a byte array, counting the reads it serves. */
    private static final class ArraySpace extends ProcAddressSpace {
        private final byte[] memory;
        private final ByteBuffer buffer;
        private int reads;

        ArraySpace(byte[] memory) {
            this(memory, ByteBuffer.allocate(2 * PAGE));
        }

        private ArraySpace(byte[] memory, ByteBuffer buffer) {
            super(buffer, PAGE, ARG_BYTES);
            this.memory = memory;
            this.buffer = buffer;
        }

        @Override
        protected long readPages(long offset) {
            reads++;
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

    @Test
    void testDecodePointer() {
        ByteBuffer buffer = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        buffer.putLong(0, 0x0000_1234_5678_9abcL);
        assertThat(ProcAddressSpace.decodePointer(buffer, 0, 8), is(0x0000_1234_5678_9abcL));
        buffer.putInt(0, 0x0040_1000);
        assertThat(ProcAddressSpace.decodePointer(buffer, 0, 4), is(0x0040_1000L));
        // A 32-bit pointer with the high bit set is read unsigned, not sign-extended
        buffer.putInt(0, 0x8000_0000);
        assertThat(ProcAddressSpace.decodePointer(buffer, 0, 4), is(0x8000_0000L));
        buffer.putInt(0, 0xFFFF_FFFF);
        assertThat(ProcAddressSpace.decodePointer(buffer, 0, 4), is(0xFFFF_FFFFL));
    }

    @Test
    void testReadsAcrossPages() {
        byte[] memory = new byte[4 * PAGE];
        ByteBuffer.wrap(memory).order(ByteOrder.nativeOrder()).putLong(PAGE + 4, 0x1234_5678_9abcL).putInt(2 * PAGE,
                0x8000_0001);
        byte[] text = "foo=bar".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(text, 0, memory, 3 * PAGE + 2, text.length);
        try (ArraySpace space = new ArraySpace(memory)) {
            assertThat(space.readPointer(PAGE + 4, 8), is(0x1234_5678_9abcL));
            // The start of the next page is still in the two-page buffer
            assertThat(space.readPointer(2 * PAGE, 4), is(0x8000_0001L));
            assertThat(space.reads, is(1));
            assertThat(space.readString(3 * PAGE + 2), is("foo=bar"));
            assertThat(space.reads, is(2));
            // An empty string at a NUL
            assertThat(space.readString(3 * PAGE), is(""));
        }
    }

    @Test
    void testStringLongerThanBuffer() {
        // A string spanning several buffer fills, with a two-byte character split across the first boundary
        byte[] memory = new byte[8 * PAGE];
        Arrays.fill(memory, 0, 5 * PAGE, (byte) 'x');
        memory[2 * PAGE - 1] = (byte) 0xC3;
        memory[2 * PAGE] = (byte) 0xA9;
        try (ArraySpace space = new ArraySpace(memory)) {
            String s = space.readString(4);
            assertThat(s.length(), is(5 * PAGE - 4 - 1));
            assertThat(s.charAt(2 * PAGE - 1 - 4), is((char) 0xE9));
        }
    }

    @Test
    void testRepeatedStringsShareOneBudget() {
        // A process can point every table entry at the same string; the reader decodes at most the argument area
        byte[] memory = new byte[1024];
        Arrays.fill(memory, 0, 999, (byte) 'x');
        try (ArraySpace space = new ArraySpace(memory)) {
            long total = 0;
            int reads = ARG_BYTES / 1000 + 10;
            for (int i = 0; i < reads; i++) {
                total += space.readString(0).length() + 1L;
            }
            assertThat(total - reads <= ARG_BYTES, is(true));
            assertThat(space.readString(0), is(""));
        }
    }

    @Test
    void testUnterminatedStringStopsWhereReadFails() {
        byte[] memory = new byte[2 * PAGE];
        Arrays.fill(memory, (byte) 'x');
        try (ArraySpace space = new ArraySpace(memory)) {
            assertThat(space.readString(PAGE - 2).length(), is(PAGE + 2));
        }
    }

    @Test
    void testShortReadDoesNotExposeEarlierBytes() {
        // The first read fills the whole buffer with 'x'; a later read at the end of memory fills only 4 bytes
        byte[] memory = new byte[2 * PAGE + 4];
        Arrays.fill(memory, (byte) 'x');
        try (ArraySpace space = new ArraySpace(memory)) {
            assertThat(space.readString(0).length(), is(2 * PAGE + 4));
            // Only the 4 bytes read are returned, not the stale bytes after them
            assertThat(space.readString(2 * PAGE).length(), is(4));
            // A pointer that would run past the bytes read fails rather than reading stale bytes
            assertThat(space.readPointer(2 * PAGE + 2, 4), is(0L));
        }
    }

    @Test
    void testFailedRead() {
        byte[] memory = new byte[2 * PAGE + 4];
        ByteBuffer.wrap(memory).order(ByteOrder.nativeOrder()).putLong(0, 42L);
        try (ArraySpace space = new ArraySpace(memory)) {
            assertThat(space.readPointer(8 * PAGE, 8), is(0L));
            assertThat(space.readString(8 * PAGE), is(""));
            // A read too short to hold the pointer fails too
            assertThat(space.readPointer(2 * PAGE + 2, 4), is(0L));
            // After a failure the page is read again
            assertThat(space.readPointer(0, 8), is(42L));
            assertThat(space.reads, is(4));
        }
    }
}
