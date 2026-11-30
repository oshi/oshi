/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

/**
 * Shared test utility for facts about the process running the tests.
 */
public final class TestProcessUtil {

    private TestProcessUtil() {
    }

    /**
     * Gets the ID of the process running the tests. Tests compile for Java 17, so this reads it from the JDK rather
     * than from {@code RuntimeMXBean.getName()}, whose {@code pid@hostname} form resolves the local host name and
     * stalls on a host whose name service does not answer.
     *
     * @return the process ID
     */
    public static int currentProcessId() {
        return Math.toIntExact(ProcessHandle.current().pid());
    }
}
