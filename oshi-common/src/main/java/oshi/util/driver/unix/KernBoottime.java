/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.driver.unix;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * Utility to read the boot time from the {@code kern.boottime} sysctl through the {@code sysctl} command, on macOS and
 * the BSDs.
 */
@ThreadSafe
public final class KernBoottime {

    // FreeBSD, DragonFly BSD and macOS print the timeval, then the date: { sec = 1700000000, usec = 123456 } Tue ...
    private static final Pattern TIMEVAL_SECONDS = Pattern.compile("\\bsec\\s*=\\s*(\\d+)");
    // OpenBSD and NetBSD print the seconds alone
    private static final Pattern SECONDS_ONLY = Pattern.compile("\\s*(\\d+)\\s*");

    private KernBoottime() {
    }

    /**
     * Runs {@code sysctl -n kern.boottime} and parses its output.
     *
     * @return the boot time in seconds since the epoch, or 0 if it cannot be read
     */
    public static long queryBootTime() {
        return parseBootTime(ExecutingCommand.getFirstAnswer("sysctl -n kern.boottime"));
    }

    /**
     * Parses the output of {@code sysctl -n kern.boottime}, which is either a timeval with its seconds field named
     * {@code sec}, or the seconds alone.
     *
     * @param output the command's first line of output
     * @return the boot time in seconds since the epoch, or 0 if the output is in neither form
     */
    public static long parseBootTime(String output) {
        Matcher m = TIMEVAL_SECONDS.matcher(output);
        if (m.find()) {
            return ParseUtil.parseLongOrDefault(m.group(1), 0L);
        }
        m = SECONDS_ONLY.matcher(output);
        return m.matches() ? ParseUtil.parseLongOrDefault(m.group(1), 0L) : 0L;
    }
}
