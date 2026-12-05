/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import oshi.annotation.PublicApi;
import oshi.annotation.concurrent.Immutable;
import oshi.util.ParseUtil;

/**
 * An update to an installed application that the operating system's package manager knows is available.
 * <p>
 * The name is the package name, as {@link ApplicationInfo#getName()} reports it for the installed application. A
 * package may be installed for more than one architecture; where the platform reports one, the {@code architecture} key
 * of {@link #getAdditionalInfo()} holds it, matching the same key in {@link ApplicationInfo#getAdditionalInfo()}.
 */
@PublicApi
@Immutable
public class SoftwareUpdate {

    /**
     * Whether an update fixes a security problem, as far as the package manager says.
     */
    public enum Classification {
        /**
         * The package manager marks the update as fixing a security problem.
         */
        SECURITY,
        /**
         * The package manager marks the update as not being a security update.
         */
        OTHER,
        /**
         * The package manager does not say whether the update is a security update.
         */
        UNKNOWN
    }

    private final String name;
    private final String installedVersion;
    private final String availableVersion;
    private final Classification classification;
    private final Map<String, String> additionalInfo;

    /**
     * Constructs a {@code SoftwareUpdate} with the specified details.
     *
     * @param name             The name of the package, or {@code null} if not reported.
     * @param installedVersion The version currently installed, or {@code null} if not reported.
     * @param availableVersion The version the update would install, or {@code null} if not reported.
     * @param classification   Whether the update is a security update.
     * @param additionalInfo   A map of additional information (can be {@code null}, in which case an empty map is
     *                         used).
     */
    public SoftwareUpdate(@Nullable String name, @Nullable String installedVersion, @Nullable String availableVersion,
            Classification classification, @Nullable Map<String, String> additionalInfo) {
        this.name = ParseUtil.getStringValueOrEmpty(name);
        this.installedVersion = ParseUtil.getStringValueOrEmpty(installedVersion);
        this.availableVersion = ParseUtil.getStringValueOrEmpty(availableVersion);
        this.classification = classification;
        this.additionalInfo = additionalInfo != null ? Collections.unmodifiableMap(new LinkedHashMap<>(additionalInfo))
                : Collections.emptyMap();
    }

    /**
     * Gets the name of the package to be updated, which matches {@link ApplicationInfo#getName()} for the installed
     * application.
     *
     * @return The package name, or an empty string if not available.
     */
    public String getName() {
        return name;
    }

    /**
     * Gets the version currently installed.
     *
     * @return The installed version, or an empty string if not available.
     */
    public String getInstalledVersion() {
        return installedVersion;
    }

    /**
     * Gets the version the update would install.
     *
     * @return The available version, or an empty string if not available.
     */
    public String getAvailableVersion() {
        return availableVersion;
    }

    /**
     * Gets whether the update fixes a security problem, as far as the package manager says.
     *
     * @return The classification of the update.
     */
    public Classification getClassification() {
        return classification;
    }

    /**
     * Gets additional details that are platform-specific, such as the {@code architecture} of the package and the
     * {@code repository} offering the update.
     *
     * @return An unmodifiable map containing optional key-value pairs of update details.
     */
    public Map<String, String> getAdditionalInfo() {
        return additionalInfo;
    }

    @Override
    public String toString() {
        return "SoftwareUpdate{" + "name=" + name + ", installedVersion=" + installedVersion + ", availableVersion="
                + availableVersion + ", classification=" + classification + ", additionalInfo=" + additionalInfo + '}';
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SoftwareUpdate)) {
            return false;
        }
        SoftwareUpdate that = (SoftwareUpdate) o;
        return classification == that.classification && Objects.equals(name, that.name)
                && Objects.equals(installedVersion, that.installedVersion)
                && Objects.equals(availableVersion, that.availableVersion)
                && Objects.equals(additionalInfo, that.additionalInfo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, installedVersion, availableVersion, classification, additionalInfo);
    }
}
