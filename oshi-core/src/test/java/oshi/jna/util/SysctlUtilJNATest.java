/*
 * Copyright 2026-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.jna.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Memory;

import oshi.util.LogLevel;

/**
 * Tests buffer sizing and length handling in {@link SysctlUtilJNA}.
 */
@DisabledIfSystemProperty(named = "os.name", matches = "(?i)netbsd")
class SysctlUtilJNATest {

    private static final Logger LOG = LoggerFactory.getLogger(SysctlUtilJNATest.class);

    @Test
    void testSysctlShortReadTrimsToReturnedLength() {
        long sized = 16L;
        byte[] payload = { 1, 2, 3, 4, 5, 6 };
        byte[] tail = new byte[(int) (sized - payload.length)];
        Arrays.fill(tail, (byte) 0x5A);
        AtomicInteger calls = new AtomicInteger();
        AtomicLong sizePassedToDataCall = new AtomicLong(-1L);

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            if (calls.getAndIncrement() == 0) {
                assertNull(oldp);
                oldlenp.setValue(sized);
            } else {
                assertNotNull(oldp);
                sizePassedToDataCall.set(oldlenp.longValue());
                oldp.write(0, payload, 0, payload.length);
                oldp.write(payload.length, tail, 0, tail.length);
                oldlenp.setValue(payload.length);
            }
            return 0;
        }, "test.short", LOG, LogLevel.WARN)) {
            assertEquals(2, calls.get());
            assertEquals(sized, sizePassedToDataCall.get());
            assertNotNull(result);
            assertEquals(payload.length, result.size());
            assertArrayEquals(payload, result.getByteArray(0, (int) result.size()));
        }
    }

    @Test
    void testSysctlExactSizeRead() {
        byte[] payload = { 10, 20, 30, 40, 50, 60, 70, 80 };
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            if (calls.getAndIncrement() == 0) {
                oldlenp.setValue(payload.length);
            } else {
                assertNotNull(oldp);
                oldp.write(0, payload, 0, payload.length);
                oldlenp.setValue(payload.length);
            }
            return 0;
        }, "test.exact", LOG, LogLevel.WARN)) {
            assertEquals(2, calls.get());
            assertNotNull(result);
            assertEquals(payload.length, result.size());
            assertArrayEquals(payload, result.getByteArray(0, (int) result.size()));
        }
    }

    @Test
    void testSysctlSizingCallFailureReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            calls.incrementAndGet();
            return 1;
        }, "test.sizing.fail", LOG, LogLevel.WARN)) {
            assertNull(result);
            assertEquals(1, calls.get());
        }
    }

    @Test
    void testSysctlDataCallFailureReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            if (calls.getAndIncrement() == 0) {
                oldlenp.setValue(16L);
                return 0;
            }
            return 1;
        }, "test.data.fail", LOG, LogLevel.ERROR)) {
            assertNull(result);
            assertEquals(2, calls.get());
        }
    }

    @Test
    void testSysctlZeroReturnedLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            oldlenp.setValue(calls.getAndIncrement() == 0 ? 16L : 0L);
            return 0;
        }, "test.returned.zero", LOG, LogLevel.WARN)) {
            assertNull(result);
            assertEquals(2, calls.get());
        }
    }

    @Test
    void testSysctlZeroSizingLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            calls.incrementAndGet();
            oldlenp.setValue(0L);
            return 0;
        }, "test.sizing.zero", LOG, LogLevel.WARN)) {
            assertNull(result);
            assertEquals(1, calls.get());
        }
    }

    @Test
    void testSysctlOversizedReturnedLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            oldlenp.setValue(calls.getAndIncrement() == 0 ? 8L : 16L);
            return 0;
        }, "test.returned.oversized", LOG, LogLevel.WARN)) {
            assertNull(result);
            assertEquals(2, calls.get());
        }
    }

    @Test
    void testSysctlNegativeReturnedLengthReturnsNull() {
        AtomicInteger calls = new AtomicInteger();

        try (Memory result = SysctlUtilJNA.sysctl((oldp, oldlenp) -> {
            oldlenp.setValue(calls.getAndIncrement() == 0 ? 8L : -1L);
            return 0;
        }, "test.returned.negative", LOG, LogLevel.WARN)) {
            assertNull(result);
            assertEquals(2, calls.get());
        }
    }
}
