/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import oshi.annotation.PublicApi;
import oshi.annotation.concurrent.Immutable;

/**
 * The updates to installed applications that the operating system's package manager knows are available, and when it
 * last checked its repositories for them.
 * <p>
 * This is a best-effort report. The list reflects only what the system already knows: OSHI never refreshes a package
 * index or contacts a repository. An empty list can mean that the system is up to date, that it has not checked
 * recently, or that the package manager could not be read; {@link #getLastChecked()} helps tell these apart, and is
 * {@code 0} where nothing is known.
 */
@PublicApi
@Immutable
public class AvailableUpdates {

    /**
     * No updates, and no record of a check; returned on platforms that do not support listing updates.
     */
    public static final AvailableUpdates NONE = new AvailableUpdates(0L, null);

    private final long lastChecked;
    private final List<SoftwareUpdate> updates;

    /**
     * Constructs an {@code AvailableUpdates} with the specified details.
     *
     * @param lastChecked When the package manager last checked its repositories, in milliseconds since the epoch, or
     *                    {@code 0} if unknown.
     * @param updates     The available updates (can be {@code null}, in which case an empty list is used).
     */
    public AvailableUpdates(long lastChecked, @Nullable List<SoftwareUpdate> updates) {
        this.lastChecked = lastChecked;
        this.updates = updates != null ? Collections.unmodifiableList(new ArrayList<>(updates))
                : Collections.emptyList();
    }

    /**
     * Gets when the package manager last checked its repositories for updates. The updates are only as current as this
     * check.
     * <p>
     * Where the package manager does not record its last successful check, this is the time its package index last
     * changed, which may be earlier than the last check but is never later.
     *
     * @return The time of the last check in milliseconds since the epoch, or {@code 0} if unknown.
     */
    public long getLastChecked() {
        return lastChecked;
    }

    /**
     * Gets the available updates.
     *
     * @return An unmodifiable list of updates, empty if there are none or the platform does not support listing them.
     */
    public List<SoftwareUpdate> getUpdates() {
        return updates;
    }

    @Override
    public String toString() {
        return "AvailableUpdates{" + "lastChecked=" + lastChecked + ", updates=" + updates + '}';
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AvailableUpdates)) {
            return false;
        }
        AvailableUpdates that = (AvailableUpdates) o;
        return lastChecked == that.lastChecked && Objects.equals(updates, that.updates);
    }

    @Override
    public int hashCode() {
        return Objects.hash(lastChecked, updates);
    }
}
