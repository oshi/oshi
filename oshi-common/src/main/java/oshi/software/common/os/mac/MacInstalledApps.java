/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.software.os.ApplicationInfo;
import oshi.util.Constants;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;
import oshi.util.PlistUtil;

/**
 * Utility class for querying installed applications on macOS.
 */
public final class MacInstalledApps {

    private static final Logger LOG = LoggerFactory.getLogger(MacInstalledApps.class);

    private MacInstalledApps() {
    }

    /**
     * Queries installed applications.
     *
     * @return a list of installed applications
     */
    public static List<ApplicationInfo> queryInstalledApps() {
        List<String> output = ExecutingCommand.runNative("system_profiler -xml SPApplicationsDataType");

        try {
            List<Map<String, String>> plistValues = parseItems(PlistUtil.parse(output));

            if (!plistValues.isEmpty()) {
                Set<ApplicationInfo> appInfoSet = new LinkedHashSet<>();

                for (Map<String, String> dictValues : plistValues) {
                    try {
                        String vendor = resolveVendor(
                                ParseUtil.getStringValueOrUnknown(dictValues.get("obtained_from")),
                                ParseUtil.getStringValueOrUnknown(dictValues.get("signed_by")));

                        String version = dictValues.get("version");

                        long lastModifiedEpoch = parseLastModified(dictValues.get("lastModified"));

                        Map<String, String> additionalInfo = new LinkedHashMap<>();
                        additionalInfo.put("Kind", ParseUtil.getStringValueOrUnknown(dictValues.get("arch_kind")));
                        String location = ParseUtil.getStringValueOrUnknown(dictValues.get("path"));
                        additionalInfo.put("Location", location);
                        if (!Constants.UNKNOWN.equals(location)) {
                            File appPlistFile = new File(location, "/Contents/Info.plist");
                            if (appPlistFile.exists()) {
                                if ("bplist00"
                                        .equals(new String(readFirstBytes(appPlistFile), StandardCharsets.UTF_8))) {
                                    // convert binary plist to xml
                                    output = ExecutingCommand.runNative(new String[] { "plutil", "-convert", "xml1",
                                            "-o", "-", appPlistFile.getAbsolutePath() });
                                } else {
                                    output = FileUtil.readFile(appPlistFile.getAbsolutePath());
                                }
                                Object infoPlist = PlistUtil.parse(output);
                                String getInfoString = PlistUtil
                                        .asString(PlistUtil.find(infoPlist, "CFBundleGetInfoString"));
                                if (!getInfoString.isEmpty()) {
                                    additionalInfo.put("Get Info String", getInfoString);
                                }
                                if (version == null || version.isEmpty()) {
                                    version = PlistUtil.asString(PlistUtil.find(infoPlist, "CFBundleVersion"));
                                }
                            }
                        }

                        if (version == null || version.isEmpty()) {
                            version = Constants.UNKNOWN;
                        }

                        appInfoSet.add(new ApplicationInfo(ParseUtil.getStringValueOrUnknown(dictValues.get("_name")),
                                version, vendor, lastModifiedEpoch, additionalInfo));
                    } catch (Exception e) {
                        LOG.trace("Unable to parse dict values: {}", dictValues, e);
                    }
                }

                return Collections.unmodifiableList(new ArrayList<>(appInfoSet));
            }
        } catch (Exception e) {
            LOG.trace("Unable to read installed apps", e);
        }
        return Collections.emptyList();
    }

    static long parseLastModified(@Nullable String timestamp) {
        if (timestamp == null) {
            return 0L;
        }
        try {
            return Instant.parse(timestamp).toEpochMilli();
        } catch (DateTimeParseException | ArithmeticException e) {
            return 0L;
        }
    }

    private static byte[] readFirstBytes(File file) throws IOException {
        byte[] buffer = new byte[8];
        try (FileInputStream fis = new FileInputStream(file)) {
            int bytesRead = fis.read(buffer);
            if (bytesRead < buffer.length) {
                byte[] result = new byte[Math.max(0, bytesRead)];
                System.arraycopy(buffer, 0, result, 0, result.length);
                return result;
            }
            return buffer;
        }
    }

    /**
     * Resolves the vendor/publisher name from an application's {@code obtained_from} and {@code signed_by} values (as
     * reported by {@code system_profiler}). {@code apple}/{@code mac_app_store} map to display names; for an identified
     * developer the {@code Developer ID Application:} prefix is stripped from the signer.
     *
     * @param obtainedFrom the {@code obtained_from} value ({@link Constants#UNKNOWN} if absent)
     * @param signedBy     the {@code signed_by} value ({@link Constants#UNKNOWN} if absent)
     * @return the resolved vendor name
     */
    static String resolveVendor(String obtainedFrom, String signedBy) {
        if ("apple".equals(obtainedFrom)) {
            obtainedFrom = "Apple";
        } else if ("mac_app_store".equals(obtainedFrom)) {
            obtainedFrom = "App Store";
        }
        if ("identified_developer".equals(obtainedFrom)) {
            if (signedBy.startsWith("Developer ID Application: ")) {
                return signedBy.substring(26);
            }
            return signedBy;
        } else if (Constants.UNKNOWN.equals(obtainedFrom) && !Constants.UNKNOWN.equals(signedBy)) {
            return signedBy;
        }
        return obtainedFrom;
    }

    /**
     * Reads the applications from {@code system_profiler -xml SPApplicationsDataType} output. Each application's values
     * are flattened to strings: an array, such as the certificate chain in {@code signed_by}, gives its first string,
     * and a nested dictionary is left out.
     *
     * @param plist the parsed property list
     * @return one map of values per application, in the order listed
     */
    static List<Map<String, String>> parseItems(Object plist) {
        List<Map<String, String>> items = new ArrayList<>();
        for (Object item : PlistUtil.asArray(PlistUtil.find(plist, "_items"))) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : PlistUtil.asDict(item).entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) {
                    values.put(entry.getKey(), (String) value);
                } else if (value instanceof List) {
                    List<Object> array = PlistUtil.asArray(value);
                    values.put(entry.getKey(), array.isEmpty() ? "" : PlistUtil.asString(array.get(0)));
                }
            }
            items.add(Collections.unmodifiableMap(values));
        }
        return Collections.unmodifiableList(items);
    }
}
