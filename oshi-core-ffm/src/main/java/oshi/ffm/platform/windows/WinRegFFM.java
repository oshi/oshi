/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.platform.windows;

public interface WinRegFFM {

    // The int literals intentionally sign-extend to match the Windows predefined HKEYs.
    long HKEY_LOCAL_MACHINE = 0x80000002;
    long HKEY_CURRENT_USER = 0x80000001;
    long HKEY_USERS = 0x80000003;
    long HKEY_PERFORMANCE_DATA = 0x80000004;
    long HKEY_PERFORMANCE_TEXT = 0x80000050;
}
