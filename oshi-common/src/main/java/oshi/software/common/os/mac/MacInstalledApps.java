/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.software.os.ApplicationInfo;
import oshi.util.Constants;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;

/**
 * Utility class for querying installed applications on macOS.
 */
public final class MacInstalledApps {

    private static final Logger LOG = LoggerFactory.getLogger(MacInstalledApps.class);

    private static final String TAG_STRING_OPEN = "<string>";
    private static final String TAG_STRING_CLOSE = "</string>";
    private static final String TAG_ARRAY_OPEN = "<array>";
    private static final String TAG_ARRAY_CLOSE = "</array>";
    private static final String TAG_DICT_OPEN = "<dict>";
    private static final String TAG_DICT_CLOSE = "</dict>";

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
            List<Map<String, String>> plistValues = parseItems(String.join("", output));

            if (!plistValues.isEmpty()) {
                Set<ApplicationInfo> appInfoSet = new LinkedHashSet<>();

                for (Map<String, String> dictValues : plistValues) {
                    try {
                        String vendor = resolveVendor(
                                ParseUtil.getStringValueOrUnknown(dictValues.get("obtained_from")),
                                ParseUtil.getStringValueOrUnknown(dictValues.get("signed_by")));

                        String version = dictValues.get("version");

                        String lastModified = dictValues.get("lastModified");
                        long lastModifiedEpoch = ParseUtil.parseDateToEpoch(lastModified, "yyyy-MM-dd'T'HH:mm:ss'Z'");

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
                                String xml = String.join("", output);
                                String getInfoString = readStringValue(xml, "CFBundleGetInfoString");
                                if (getInfoString != null && !getInfoString.isEmpty()) {
                                    additionalInfo.put("Get Info String", getInfoString);
                                }
                                if (version == null || version.isEmpty()) {
                                    version = readStringValue(xml, "CFBundleVersion");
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

    static List<Map<String, String>> parseItems(@Nullable String xml) {
        if (xml == null) {
            return Collections.emptyList();
        }

        Matcher m = Pattern.compile("<key>\\s*_items\\s*</key>").matcher(xml);
        if (!m.find()) {
            return Collections.emptyList();
        }

        int arrayOpen = xml.indexOf(TAG_ARRAY_OPEN, m.end());
        if (arrayOpen < 0) {
            return Collections.emptyList();
        }

        String arrayBody = extractBalancedInner(xml, arrayOpen, TAG_ARRAY_OPEN, TAG_ARRAY_CLOSE);
        if (arrayBody == null) {
            return Collections.emptyList();
        }

        return Collections.unmodifiableList(extractTopLevelBlocks(arrayBody, TAG_DICT_OPEN, TAG_DICT_CLOSE).stream()
                .map(MacInstalledApps::parseDict).collect(Collectors.toList()));
    }

    static Map<String, String> parseDict(String dictInner) {
        Map<String, String> map = new LinkedHashMap<>();
        int pos = 0;
        while (true) {
            int kStart = dictInner.indexOf("<key>", pos);
            if (kStart < 0) {
                break;
            }
            int kEnd = dictInner.indexOf("</key>", kStart + 5);
            if (kEnd < 0) {
                break;
            }

            String key = unescape(dictInner.substring(kStart + 5, kEnd).trim());
            int vOpen = dictInner.indexOf('<', kEnd + 6);
            if (vOpen < 0) {
                break;
            }

            String val;
            if (startsWith(dictInner, vOpen, TAG_STRING_OPEN)) {
                int vClose = dictInner.indexOf(TAG_STRING_CLOSE, vOpen);
                if (vClose < 0) {
                    break;
                }
                val = unescape(dictInner.substring(vOpen + TAG_STRING_OPEN.length(), vClose));
                pos = vClose + TAG_STRING_CLOSE.length();
            } else if (startsWith(dictInner, vOpen, "<date>")) {
                int vClose = dictInner.indexOf("</date>", vOpen);
                if (vClose < 0) {
                    break;
                }
                val = dictInner.substring(vOpen + "<date>".length(), vClose).trim();
                pos = vClose + "</date>".length();
            } else if (startsWith(dictInner, vOpen, TAG_ARRAY_OPEN)) {
                String inner = extractBalancedInner(dictInner, vOpen, TAG_ARRAY_OPEN, TAG_ARRAY_CLOSE);
                String parsed = inner == null ? null : parseStringArray(inner);
                val = ParseUtil.getStringValueOrEmpty(parsed);
                pos = balancedEnd(dictInner, vOpen, TAG_ARRAY_OPEN, TAG_ARRAY_CLOSE);
                if (pos < 0) {
                    break;
                }
            } else if (startsWith(dictInner, vOpen, TAG_DICT_OPEN)) {
                // nested dict: skip the whole block so its keys stay out of this map
                pos = balancedEnd(dictInner, vOpen, TAG_DICT_OPEN, TAG_DICT_CLOSE);
                if (pos < 0) {
                    break;
                }
                continue;
            } else {
                // other irrelevant tags: go to next tag
                pos = vOpen + 1;
                continue;
            }

            map.put(key, val);
        }
        return map;
    }

    static @Nullable String parseStringArray(String arrayInner) {
        int lt = arrayInner.indexOf('<');
        if (lt >= 0 && startsWith(arrayInner, lt, TAG_STRING_OPEN)) {
            String inner = extractSimpleInner(arrayInner, lt, TAG_STRING_OPEN, TAG_STRING_CLOSE);
            return unescape(inner);
        }
        return null;
    }

    private static boolean startsWith(String s, int pos, String tag) {
        int end = pos + tag.length();
        return end <= s.length() && s.regionMatches(false, pos, tag, 0, tag.length());
    }

    private static String extractSimpleInner(String s, int openPos, String openTag, String closeTag) {
        int start = s.indexOf(openTag, openPos);
        if (start < 0) {
            return "";
        }
        int end = s.indexOf(closeTag, start + openTag.length());
        if (end < 0) {
            return "";
        }
        return s.substring(start + openTag.length(), end);
    }

    private static @Nullable String extractBalancedInner(String s, int openPos, String openTag, String closeTag) {
        int end = balancedEnd(s, openPos, openTag, closeTag);
        if (end < 0) {
            return null;
        }
        return s.substring(openPos + openTag.length(), end - closeTag.length());
    }

    /**
     * Finds the end of the block that opens at {@code openPos}, counting nested blocks of the same tag.
     *
     * @return the index just past the matching close tag, or -1 if there is no open tag at {@code openPos} or the block
     *         is not closed
     */
    private static int balancedEnd(String s, int openPos, String openTag, String closeTag) {
        int pos = openPos;
        if (!startsWith(s, pos, openTag)) {
            return -1;
        }
        pos += openTag.length();
        int depth = 1;
        while (pos < s.length()) {
            int nextOpen = s.indexOf(openTag, pos);
            int nextClose = s.indexOf(closeTag, pos);
            if (nextClose == -1) {
                return -1;
            }
            if (nextOpen != -1 && nextOpen < nextClose) {
                depth++;
                pos = nextOpen + openTag.length();
            } else {
                depth--;
                pos = nextClose + closeTag.length();
                if (depth == 0) {
                    return pos;
                }
            }
        }
        return -1;
    }

    private static List<String> extractTopLevelBlocks(String containerInner, String openTag, String closeTag) {
        List<String> blocks = new ArrayList<>();
        int pos = 0;
        while (true) {
            int open = containerInner.indexOf(openTag, pos);
            if (open < 0) {
                break;
            }
            int end = balancedEnd(containerInner, open, openTag, closeTag);
            if (end < 0) {
                break;
            }
            blocks.add(containerInner.substring(open + openTag.length(), end - closeTag.length()));
            pos = end;
        }
        return blocks;
    }

    static String unescape(String s) {
        // &amp; goes last, so an escaped entity such as &amp;lt; decodes to &lt;, not <
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    private static @Nullable String readStringValue(String xml, String keyName) {
        int i = xml.indexOf("<key>" + keyName + "</key>");
        if (i > 0) {
            i = xml.indexOf(TAG_STRING_OPEN, i);
            if (i > 0) {
                i += TAG_STRING_OPEN.length();
                int e = xml.indexOf(TAG_STRING_CLOSE, i);
                if (e > 0) {
                    return xml.substring(i, e);
                }
            }
        }
        return null;
    }
}
