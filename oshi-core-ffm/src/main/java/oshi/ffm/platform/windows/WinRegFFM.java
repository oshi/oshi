/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.platform.windows;

public interface WinRegFFM {

    long HKEY_LOCAL_MACHINE = 0x80000002L;
    long HKEY_CURRENT_USER = 0x80000001L;
    long HKEY_USERS = 0x80000003L;
    long HKEY_PERFORMANCE_DATA = 0x80000004L;
    // The int literal intentionally sign-extends to match the Windows predefined HKEY.
    long HKEY_PERFORMANCE_TEXT = 0x80000050;
}
