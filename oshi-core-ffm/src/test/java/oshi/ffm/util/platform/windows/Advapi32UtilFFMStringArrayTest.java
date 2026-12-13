/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.util.platform.windows;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

class Advapi32UtilFFMStringArrayTest {

    @Test
    void testParseStringArrayUsesTerminatorPadding() {
        String payload = "Alpha\0Ω🚀";
        String[] expected = { "Alpha", "Ω🚀" };
        int bytesWritten = payload.length() * Character.BYTES;
        MemorySegment data = MemorySegment.ofArray((payload + "\0\0\0\0").toCharArray());

        // Missing terminators, including a read shorter than the probed buffer size.
        assertArrayEquals(expected, Advapi32UtilFFM.parseStringArray(data.asSlice(0, bytesWritten + 4L), bytesWritten));
        assertArrayEquals(expected, Advapi32UtilFFM.parseStringArray(data, bytesWritten));
        // A normally terminated value reports the two trailing nulls as part of its data.
        assertArrayEquals(expected, Advapi32UtilFFM.parseStringArray(data, bytesWritten + 4));
    }

    @Test
    void testParseStringArrayEmptyAndOddLength() {
        MemorySegment empty = MemorySegment.ofArray(new char[] { '\0', 'A', '\0', '\0' });
        assertArrayEquals(new String[0], Advapi32UtilFFM.parseStringArray(empty, 0));
        assertArrayEquals(new String[0], Advapi32UtilFFM.parseStringArray(empty, 4));

        MemorySegment odd = MemorySegment.ofArray(new char[] { 'A', '\0', 'B', '\0', '\0', '\0' });
        assertArrayEquals(new String[] { "A", "B" }, Advapi32UtilFFM.parseStringArray(odd, 7));

        // The nonzero first byte of the final character is followed by cleared padding.
        MemorySegment partial = MemorySegment.ofArray(new char[] { 'A', '\0', '\0', '\0', '\0' });
        partial.set(JAVA_BYTE, 4, (byte) 'B');
        char last = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 'B' : (char) ('B' << Byte.SIZE);
        assertArrayEquals(new String[] { "A", String.valueOf(last) }, Advapi32UtilFFM.parseStringArray(partial, 5));
    }
}
