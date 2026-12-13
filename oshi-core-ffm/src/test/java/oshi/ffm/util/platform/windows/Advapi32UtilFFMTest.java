/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.util.platform.windows;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static oshi.ffm.platform.windows.Advapi32FFM.RegCloseKey;
import static oshi.ffm.platform.windows.Advapi32FFM.RegOpenKeyEx;
import static oshi.ffm.platform.windows.Advapi32FFM.RegQueryValueEx;
import static oshi.ffm.platform.windows.WinErrorFFM.ERROR_SUCCESS;
import static oshi.ffm.platform.windows.WinNTFFM.KEY_READ;
import static oshi.ffm.platform.windows.WindowsForeignFunctions.toWideString;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.ffm.platform.windows.WinRegFFM;

/**
 * Tests {@link Advapi32UtilFFM} registry reads and missing-key handling. Value-type checks use
 * {@code HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion}, which holds values of each supported type. Assertions are
 * guarded on {@link Advapi32UtilFFM#registryValueExists} so the tests tolerate Windows editions that lack a given
 * value.
 */
@EnabledOnOs(OS.WINDOWS)
class Advapi32UtilFFMTest {

    private static final int ERROR_FILE_NOT_FOUND = 2;

    private static final MemorySegment HKLM = MemorySegment.ofAddress(WinRegFFM.HKEY_LOCAL_MACHINE);

    private static final String CURVER = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion";

    @Test
    void testRegistryGetString() {
        // ProductName is a REG_SZ present on every Windows edition.
        assertThat(Advapi32UtilFFM.registryGetValue(HKLM, CURVER, "ProductName"), is(instanceOf(String.class)));
        assertArrayEquals(new String[0], Advapi32UtilFFM.registryGetStringArray(HKLM, CURVER, "ProductName"));
    }

    @Test
    void testRegistryGetDword() {
        // CurrentMajorVersionNumber is a REG_DWORD on Windows 10/11 and Server 2016+.
        if (Advapi32UtilFFM.registryValueExists(HKLM, CURVER, "CurrentMajorVersionNumber")) {
            assertThat(Advapi32UtilFFM.registryGetValue(HKLM, CURVER, "CurrentMajorVersionNumber"),
                    is(instanceOf(Integer.class)));
        }
    }

    @Test
    void testRegistryGetQword() {
        // InstallTime is a REG_QWORD (FILETIME) on Windows 10/11 and Server 2016+.
        if (Advapi32UtilFFM.registryValueExists(HKLM, CURVER, "InstallTime")) {
            assertThat(Advapi32UtilFFM.registryGetValue(HKLM, CURVER, "InstallTime"), is(instanceOf(Long.class)));
        }
    }

    @Test
    void testRegistryGetBinary() {
        // DigitalProductId is a REG_BINARY present on every Windows edition.
        if (Advapi32UtilFFM.registryValueExists(HKLM, CURVER, "DigitalProductId")) {
            Object value = Advapi32UtilFFM.registryGetValue(HKLM, CURVER, "DigitalProductId");
            assertThat(value, is(notNullValue()));
            assertThat(value, is(instanceOf(byte[].class)));
        }
    }

    @Test
    void testMissingStringArrayKey() throws Throwable {
        MemorySegment root = MemorySegment.ofAddress(WinRegFFM.HKEY_CURRENT_USER);
        String path = "Software\\OSHI\\__missing_string_array_key__";
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment result = arena.allocate(ADDRESS);
            int rc = RegOpenKeyEx(root, toWideString(arena, path), 0, KEY_READ, result);
            if (rc == ERROR_SUCCESS) {
                assertEquals(ERROR_SUCCESS, RegCloseKey(result.get(ADDRESS, 0)));
            }
            assumeTrue(rc == ERROR_FILE_NOT_FOUND, "Test requires an absent key");
            assertArrayEquals(new String[0], Advapi32UtilFFM.registryGetStringArray(root, path, "missing"));
        }
    }

    @Test
    void testRegistryGetStringArrayRetainsBorrowedHandle() throws Throwable {
        String path = "SYSTEM\\CurrentControlSet\\Control\\Session Manager";
        String value = "BootExecute";
        assumeTrue(Advapi32UtilFFM.registryValueExists(HKLM, path, value), "System REG_MULTI_SZ value unavailable");
        String[] expected = Advapi32UtilFFM.registryGetStringArray(HKLM, path, value);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment result = arena.allocate(ADDRESS);
            assertEquals(ERROR_SUCCESS, RegOpenKeyEx(HKLM, toWideString(arena, path), 0, KEY_READ, result));
            MemorySegment key = result.get(ADDRESS, 0);
            try {
                assertArrayEquals(expected, Advapi32UtilFFM.registryGetStringArray(key, value));
                assertEquals(ERROR_SUCCESS, RegQueryValueEx(key, toWideString(arena, value), MemorySegment.NULL,
                        MemorySegment.NULL, arena.allocate(JAVA_INT)));
                assertArrayEquals(new String[0],
                        Advapi32UtilFFM.registryGetStringArray(key, "__oshi_missing_string_array_value__"));
                assertEquals(ERROR_SUCCESS, RegQueryValueEx(key, toWideString(arena, value), MemorySegment.NULL,
                        MemorySegment.NULL, arena.allocate(JAVA_INT)));
            } finally {
                assertEquals(ERROR_SUCCESS, RegCloseKey(key));
            }
        }
    }
}
