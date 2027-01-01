/*
 * Copyright 2026-2027 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.windows;

import oshi.annotation.concurrent.NotThreadSafe;

/**
 * Chooses the system boot time from the Windows System event log, read from the newest record backwards.
 * <p>
 * The most recent kernel boot event (ID 12) is the boot time. With Fast Startup enabled a start may log no event 12, so
 * the event log service's start event (ID 6005) serves as a close substitute: the newest one is used if a second, older
 * one is reached before any event 12, or if the log ends after only one.
 * <p>
 * An event ID's upper 16 bits carry its severity, customer and facility bits, which are set on event 6005 as logged, so
 * only the lower 16 bits are compared. An ID is only unique within its source: the System log also holds events with ID
 * 12 from other sources, such as Microsoft-Windows-UserModePowerService, which can be logged long after the boot.
 */
@NotThreadSafe
public final class BootEventSelector {

    private static final int EVENT_ID_MASK = 0xFFFF;
    private static final int SYSTEM_BOOT = 12;
    private static final String SYSTEM_BOOT_SOURCE = "Microsoft-Windows-Kernel-General";
    private static final int EVENT_LOG_STARTED = 6005;
    private static final String EVENT_LOG_STARTED_SOURCE = "EventLog";

    private long bootTime;
    private long eventLogStartTime;

    /**
     * Considers the next record, newer records first.
     *
     * @param source        the record's source name
     * @param eventId       the record's event ID, as logged
     * @param timeGenerated the record's time generated, in seconds since the epoch
     * @return {@code true} once the boot time is decided, after which no further records need be read
     */
    public boolean offer(String source, int eventId, long timeGenerated) {
        if (bootTime > 0) {
            return true;
        }
        switch (eventId & EVENT_ID_MASK) {
            case SYSTEM_BOOT:
                if (!SYSTEM_BOOT_SOURCE.equals(source)) {
                    return false;
                }
                bootTime = timeGenerated;
                return true;
            case EVENT_LOG_STARTED:
                if (!EVENT_LOG_STARTED_SOURCE.equals(source)) {
                    return false;
                }
                if (eventLogStartTime > 0) {
                    bootTime = eventLogStartTime;
                    return true;
                }
                eventLogStartTime = timeGenerated;
                return false;
            default:
                return false;
        }
    }

    /**
     * Gets the boot time chosen from the records offered so far.
     *
     * @return the boot time in seconds since the epoch, or 0 if no boot event was found
     */
    public long getBootTime() {
        return bootTime > 0 ? bootTime : eventLogStartTime;
    }
}
