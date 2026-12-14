/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static oshi.util.SystemInfoHelper.buildReport;

import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.hardware.ComputerSystem;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;
import oshi.software.os.OperatingSystem;
import oshi.util.PlatformEnum;

/**
 * A demonstration of access to many of OSHI's capabilities.
 */
@Execution(ExecutionMode.SAME_THREAD)
public class SystemInfoTest { // NOSONAR java:S5786

    private static final Logger logger = LoggerFactory.getLogger(SystemInfoTest.class);

    /**
     * Test that this platform is implemented..
     */
    @Test
    // Dumps the whole system, which takes a few seconds on hardware and minutes under emulation
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void testPlatformEnum() {
        assertThat("Unsupported OS", PlatformEnum.getCurrentPlatform(), is(not(PlatformEnum.UNKNOWN)));
        // Exercise the main method
        main(null);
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

    /**
     * The main method, demonstrating use of classes.
     *
     * @param args the arguments (unused)
     */
    public static void main(String @Nullable [] args) {

        logger.info("------------------------------------------------------------------------");
        logger.info("Using JNA");
        logger.info("------------------------------------------------------------------------");
        logger.info("Initializing System...");
        SystemInfo si = new SystemInfo();

        HardwareAbstractionLayer hal = si.getHardware();
        OperatingSystem os = si.getOperatingSystem();

        String report = buildReport(hal, os, logger::info);
        logger.info("Printing Operating System and Hardware Info:{}{}", '\n', report);
    }
}
