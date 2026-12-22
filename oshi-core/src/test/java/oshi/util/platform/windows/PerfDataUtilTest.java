/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.platform.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static oshi.util.LogLevel.ERROR;
import static oshi.util.LogLevel.WARN;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import com.sun.jna.platform.win32.PdhMsg;

@EnabledOnOs(OS.WINDOWS)
class PerfDataUtilTest {

    @Test
    void testHandleErrorBooleanDefault() {
        assertThat(PerfDataUtil.handleError(PdhMsg.PDH_INVALID_HANDLE, ERROR, "Expected test failure at ERROR.", false),
                is(false));
    }

    @Test
    void testHandleErrorLongDefault() {
        assertThat(PerfDataUtil.handleError(PdhMsg.PDH_INVALID_HANDLE, WARN, "Expected test failure at WARN.",
                (long) PdhMsg.PDH_INVALID_HANDLE), is((long) PdhMsg.PDH_INVALID_HANDLE));
    }

    @Test
    void testHandleErrorStringDefault() {
        assertThat(
                PerfDataUtil.handleError(PdhMsg.PDH_INVALID_HANDLE, WARN, "Expected test failure at WARN.", "default"),
                is("default"));
    }
}
