/*
 * Copyright 2026-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.util;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class SysctlFFMTest {

    private static final Logger LOG = LoggerFactory.getLogger(SysctlFFMTest.class);

    @Test
    void testSysctlShortReadTrimsToReturnedLength() {
        long sized = 16L;
        byte[] payload = { 1, 2, 3, 4, 5, 6 };
        byte[] tail = new byte[(int) (sized - payload.length)];
        Arrays.fill(tail, (byte) 0x5A);
        AtomicInteger calls = new AtomicInteger();
        AtomicLong sizePassedToDataCall = new AtomicLong(-1L);

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            if (calls.getAndIncrement() == 0) {
                assertEquals(MemorySegment.NULL, oldp);
                oldlenp.set(SysctlFFM.SIZE_T, 0, sized);
            } else {
                sizePassedToDataCall.set(oldlenp.get(SysctlFFM.SIZE_T, 0));
                MemorySegment.copy(payload, 0, oldp, JAVA_BYTE, 0, payload.length);
                MemorySegment.copy(tail, 0, oldp, JAVA_BYTE, payload.length, tail.length);
                oldlenp.set(SysctlFFM.SIZE_T, 0, payload.length);
            }
            return true;
        }, LOG, "test.short");

        assertEquals(2, calls.get());
        assertEquals(sized, sizePassedToDataCall.get());
        assertNotNull(result);
        assertEquals(payload.length, result.byteSize());
        assertArrayEquals(payload, result.toArray(JAVA_BYTE));
    }

    @Test
    void testSysctlExactSizeRead() {
        byte[] payload = { 10, 20, 30, 40, 50, 60, 70, 80 };
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            if (calls.getAndIncrement() == 0) {
                oldlenp.set(SysctlFFM.SIZE_T, 0, payload.length);
            } else {
                MemorySegment.copy(payload, 0, oldp, JAVA_BYTE, 0, payload.length);
                oldlenp.set(SysctlFFM.SIZE_T, 0, payload.length);
            }
            return true;
        }, LOG, "test.exact");

        assertEquals(2, calls.get());
        assertNotNull(result);
        assertEquals(payload.length, result.byteSize());
        assertArrayEquals(payload, result.toArray(JAVA_BYTE));
    }

    @Test
    void testSysctlSizingCallFailureReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            calls.incrementAndGet();
            return false;
        }, LOG, "test.sizing.fail");

        assertNull(result);
        assertEquals(1, calls.get());
    }

    @Test
    void testSysctlDataCallFailureReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            if (calls.getAndIncrement() == 0) {
                oldlenp.set(SysctlFFM.SIZE_T, 0, 16L);
                return true;
            }
            return false;
        }, LOG, "test.data.fail");

        assertNull(result);
        assertEquals(2, calls.get());
    }

    @Test
    void testSysctlZeroReturnedLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            oldlenp.set(SysctlFFM.SIZE_T, 0, calls.getAndIncrement() == 0 ? 16L : 0L);
            return true;
        }, LOG, "test.returned.zero");

        assertNull(result);
        assertEquals(2, calls.get());
    }

    @Test
    void testSysctlZeroSizingLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            calls.incrementAndGet();
            oldlenp.set(SysctlFFM.SIZE_T, 0, 0L);
            return true;
        }, LOG, "test.sizing.zero");

        assertNull(result);
        assertEquals(1, calls.get());
    }

    @Test
    void testSysctlOversizedReturnedLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            oldlenp.set(SysctlFFM.SIZE_T, 0, calls.getAndIncrement() == 0 ? 8L : 16L);
            return true;
        }, LOG, "test.returned.oversized");

        assertNull(result);
        assertEquals(2, calls.get());
    }

    @Test
    void testSysctlNegativeReturnedLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        MemorySegment result = SysctlFFM.sysctl((arena, oldp, oldlenp) -> {
            oldlenp.set(SysctlFFM.SIZE_T, 0, calls.getAndIncrement() == 0 ? 8L : -1L);
            return true;
        }, LOG, "test.returned.negative");

        assertNull(result);
        assertEquals(2, calls.get());
    }
}
