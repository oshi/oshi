/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static oshi.util.SystemInfoHelper.buildReport;

import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.hardware.ComputerSystem;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;
import oshi.software.os.OperatingSystem;
import oshi.util.PlatformEnum;

@Execution(ExecutionMode.SAME_THREAD)
@EnabledForJreRange(min = JRE.JAVA_25)
@EnabledIf("oshi.ffm.FfmTestConditions#isTestedPlatform")
public class SystemInfoTest {

    private static final Logger logger = LoggerFactory.getLogger(SystemInfoTest.class);

    SystemInfoTest() {
    }

    @Test
    // Dumps the whole system, which takes a few seconds on hardware and minutes under emulation
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void testPlatformEnum() {
        assertThat("Unsupported OS", PlatformEnum.getCurrentPlatform(), is(not(PlatformEnum.UNKNOWN)));
        main(null);
    }

    @Test
    void testGetOperatingSystem() {
        assertNotNull(new SystemInfo().getOperatingSystem());
    }

    @Test
    void testGetHardware() {
        assertNotNull(new SystemInfo().getHardware());
    }

    @Test
    void testIsAvailable() {
        // This suite only runs on JDK 25+ where the FFM API is present, so the provider must report available.
        assertThat("FFM provider should be available when java.lang.foreign is present", new SystemInfo().isAvailable(),
                is(true));
    }

    /**
     * Asserts that a GitHub-hosted runner, which is a virtual machine, is detected as one.
     * <p>
     * {@code RUNNER_ENVIRONMENT} is set to {@code github-hosted} by Actions itself, so this covers every hosted job
     * without per-workflow configuration and picks up new ones for free. It cannot run unconditionally: OSHI's tests
     * must also pass on physical hardware, where an empty result is the correct answer. The workflows set
     * {@code OSHI_BARE_METAL_RUNNER} on the one hosted runner that is not a guest.
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "RUNNER_ENVIRONMENT", matches = "github-hosted")
    @DisabledIfEnvironmentVariable(named = "OSHI_BARE_METAL_RUNNER", matches = "true")
    void testVirtualizationDetected() {
        HardwareAbstractionLayer hal = new SystemInfo().getHardware();
        ComputerSystem cs = hal.getComputerSystem();
        // Report the signatures on failure, so the fix is to add whichever one is missing from the tables
        assertThat(
                "Runner is virtualized but no signature matched. CPU vendor: '"
                        + hal.getProcessor().getProcessorIdentifier().getVendor() + "', manufacturer: '"
                        + cs.getManufacturer() + "', model: '" + cs.getModel() + "', MACs: "
                        + hal.getNetworkIFs().stream().map(NetworkIF::getMacaddr).collect(Collectors.joining(", ")),
                hal.getVirtualization().isPresent(), is(true));
    }

    public static void main(String @Nullable [] args) {
        logger.info("------------------------------------------------------------------------");
        logger.info("Using FFM");
        logger.info("------------------------------------------------------------------------");
        logger.info("Initializing System...");
        SystemInfo si = new SystemInfo();

        HardwareAbstractionLayer hal = si.getHardware();
        OperatingSystem os = si.getOperatingSystem();

        String report = buildReport(hal, os, logger::info);
        logger.info("Printing Operating System and Hardware Info:{}{}", '\n', report);
    }
}
