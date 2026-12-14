/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.nativefree;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static oshi.util.SystemInfoHelper.buildReport;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.hardware.HardwareAbstractionLayer;
import oshi.software.os.OperatingSystem;
import oshi.util.PlatformEnum;

/**
 * Exercises the native-free provider (Linux and NetBSD) and logs human-readable output, mirroring the JNA and FFM
 * SystemInfoTest classes.
 */
@Execution(ExecutionMode.SAME_THREAD)
@EnabledIf("isNativeFreePlatform")
public class SystemInfoTest {

    private static final Logger logger = LoggerFactory.getLogger(SystemInfoTest.class);

    /**
     * Whether the native-free provider supports the current platform. Delegates to the production
     * {@link SystemInfo#isAvailable()} so the test enablement cannot drift from the provider's own gating.
     * ({@code @EnabledIf} requires a static method and cannot reference the instance method directly.)
     *
     * @return {@code true} on Linux or NetBSD
     */
    static boolean isNativeFreePlatform() {
        return new SystemInfo().isAvailable();
    }

    @Test
    // Dumps the whole system, which takes a few seconds on hardware and minutes under emulation
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void testPlatformEnum() {
        assertThat("Unsupported OS", PlatformEnum.getCurrentPlatform(), is(not(PlatformEnum.UNKNOWN)));
        main(new String[0]);
    }

    public static void main(String[] args) {
        logger.info("------------------------------------------------------------------------");
        logger.info("Using Native-Free (NF)");
        logger.info("------------------------------------------------------------------------");
        logger.info("Initializing System...");
        SystemInfo si = new SystemInfo();

        HardwareAbstractionLayer hal = si.getHardware();
        OperatingSystem os = si.getOperatingSystem();

        String report = buildReport(hal, os, logger::info);
        logger.info("Printing Operating System and Hardware Info:{}{}", '\n', report);
    }
}
