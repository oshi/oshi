/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.demo;

import oshi.annotation.SuppressForbidden;
import oshi.spi.SystemInfoFactory;
import oshi.spi.SystemInfoProvider;
import oshi.util.SystemInfoHelper;

/**
 * Prints a full report of this system: the same report the {@code SystemInfoTest} classes log in CI.
 * <p>
 * The report goes to standard output, so it can be redirected to a file. Progress messages, and anything OSHI logs, go
 * to standard error.
 */
public class SystemReport {

    /**
     * Private constructor for utility class.
     */
    private SystemReport() {
    }

    /**
     * Entry point.
     *
     * @param args command line arguments (unused)
     */
    @SuppressForbidden(reason = "Using System.out in a demo class")
    public static void main(String[] args) {
        SystemInfoProvider si = SystemInfoFactory.create();
        System.err.println("Using " + si.getClass().getName());
        System.out.print(SystemInfoHelper.buildReport(si.getHardware(), si.getOperatingSystem(), System.err::println));
    }
}
