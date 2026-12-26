/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.util.Constants;
import oshi.util.PlistUtil;

class MacInstalledAppsTest {

    // Fixture: minimal system_profiler -xml SPApplicationsDataType output
    private static final String PLIST_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<plist version=\"1.0\"><array><dict>" + "<key>_items</key><array>" + "<dict>"
            + "<key>_name</key><string>Safari</string>" + "<key>version</key><string>17.0</string>"
            + "<key>obtained_from</key><string>apple</string>"
            + "<key>path</key><string>/Applications/Safari.app</string>"
            + "<key>lastModified</key><date>2024-01-15T10:30:00Z</date>"
            + "<key>arch_kind</key><string>arch_arm_i64</string>"
            + "<key>signed_by</key><array><string>Apple Root CA</string></array>" + "</dict>" + "<dict>"
            + "<key>_name</key><string>Firefox</string>" + "<key>version</key><string>120.0</string>"
            + "<key>obtained_from</key><string>identified_developer</string>"
            + "<key>path</key><string>/Applications/Firefox.app</string>"
            + "<key>signed_by</key><array><string>Developer ID Application: Mozilla Corporation</string></array>"
            + "</dict>" + "</array></dict></array></plist>";

    @Test
    void testParseLastModified() {
        List<Map<String, String>> items = MacInstalledApps.parseItems(PlistUtil.parse(PLIST_XML));
        assertThat(MacInstalledApps.parseLastModified(items.get(0).get("lastModified")), is(1_705_314_600_000L));
        assertThat(MacInstalledApps.parseLastModified(items.get(1).get("lastModified")), is(0L));
        assertThat(MacInstalledApps.parseLastModified("2024-01-15T10:30:00.123Z"), is(1_705_314_600_123L));
        assertThat(MacInstalledApps.parseLastModified("invalid"), is(0L));
        assertThat(MacInstalledApps.parseLastModified("+999999999-12-31T23:59:59Z"), is(0L));
    }

    // --- parseItems ---

    @Test
    void testParseItemsValidPlist() {
        List<Map<String, String>> items = MacInstalledApps.parseItems(PlistUtil.parse(PLIST_XML));
        assertThat(items, hasSize(2));
        assertThat(items.get(0), hasEntry("_name", "Safari"));
        assertThat(items.get(0), hasEntry("version", "17.0"));
        assertThat(items.get(0), hasEntry("obtained_from", "apple"));
        assertThat(items.get(0), hasEntry("path", "/Applications/Safari.app"));
        assertThat(items.get(0), hasEntry("lastModified", "2024-01-15T10:30:00Z"));
        assertThat(items.get(1), hasEntry("_name", "Firefox"));
        assertThat(items.get(1), hasEntry("version", "120.0"));
    }

    @Test
    void testParseItemsArrayGivesItsFirstString() {
        List<Map<String, String>> items = MacInstalledApps.parseItems(PlistUtil.parse(PLIST_XML));
        assertThat(items.get(0), hasEntry("signed_by", "Apple Root CA"));
        assertThat(items.get(1), hasEntry("signed_by", "Developer ID Application: Mozilla Corporation"));
        Map<String, String> item = MacInstalledApps.parseItems(PlistUtil.parse(items("<dict>"
                + "<key>empty</key><array/>" + "<key>dicts</key><array><dict><key>leak</key><string>L</string></dict>"
                + "</array>" + "<key>nested</key><array><array><string>X</string></array></array>" + "</dict>")))
                .get(0);
        assertThat(item, hasEntry("empty", ""));
        assertThat(item, hasEntry("dicts", ""));
        assertThat(item, hasEntry("nested", ""));
        assertThat(item.containsKey("leak"), is(false));
    }

    @Test
    void testParseItemsSkipsNestedDicts() {
        List<Map<String, String>> items = MacInstalledApps.parseItems(PlistUtil.parse(items(
                "<dict><key>_name</key><string>One</string>" + "<key>a</key><dict><key>x</key><string>1</string></dict>"
                        + "<key>b</key><dict><key>_name</key><string>Inner</string></dict></dict>"
                        + "<dict><key>_name</key><string>Two</string></dict>")));
        assertThat(items, hasSize(2));
        assertThat(items.get(0), hasEntry("_name", "One"));
        assertThat(items.get(0).containsKey("a"), is(false));
        assertThat(items.get(0).containsKey("x"), is(false));
        assertThat(items.get(1), hasEntry("_name", "Two"));
    }

    @Test
    void testParseItemsDecodesEntities() {
        List<Map<String, String>> items = MacInstalledApps.parseItems(
                PlistUtil.parse(items("<dict><key>_name</key><string>Tom &amp; Jerry&apos;s App</string></dict>")));
        assertThat(items.get(0), hasEntry("_name", "Tom & Jerry's App"));
    }

    @Test
    void testParseItemsSkipsNonDictionaries() {
        List<Map<String, String>> items = MacInstalledApps.parseItems(
                PlistUtil.parse(items("<string>stray</string><dict><key>_name</key><string>App</string></dict>")));
        assertThat(items, hasSize(1));
        assertThat(items.get(0), hasEntry("_name", "App"));
    }

    @Test
    void testParseItemsNoItems() {
        assertThat(MacInstalledApps.parseItems(PlistUtil.parse(items(""))), is(empty()));
        assertThat(
                MacInstalledApps.parseItems(
                        PlistUtil.parse("<plist><dict><key>other</key><string>value</string></dict></plist>")),
                is(empty()));
        assertThat(
                MacInstalledApps.parseItems(
                        PlistUtil.parse("<plist><dict><key>_items</key><string>not an array</string></dict></plist>")),
                is(empty()));
    }

    @Test
    void testParseItemsTruncated() {
        // A cut-off listing is dropped whole rather than read in part
        assertThat(MacInstalledApps.parseItems(PlistUtil.parse(PLIST_XML.substring(0, PLIST_XML.length() - 20))),
                is(empty()));
        assertThat(MacInstalledApps.parseItems(PlistUtil.parse("")), is(empty()));
    }

    /**
     * Wraps the entries of an {@code _items} array in the rest of a {@code system_profiler -xml} document.
     */
    private static String items(String entries) {
        return "<plist version=\"1.0\"><array><dict><key>_items</key><array>" + entries
                + "</array></dict></array></plist>";
    }

    // --- resolveVendor ---

    @Test
    void testResolveVendorAppleAndAppStore() {
        assertThat(MacInstalledApps.resolveVendor("apple", "Software Signing"), is("Apple"));
        assertThat(MacInstalledApps.resolveVendor("mac_app_store", "Apple Mac OS Application Signing"),
                is("App Store"));
    }

    @Test
    void testResolveVendorIdentifiedDeveloper() {
        // The "Developer ID Application: " prefix is stripped
        assertThat(
                MacInstalledApps.resolveVendor("identified_developer", "Developer ID Application: Acme Corp (ABC123)"),
                is("Acme Corp (ABC123)"));
        // Without the prefix, the signer is returned as-is
        assertThat(MacInstalledApps.resolveVendor("identified_developer", "Some Other Signer"),
                is("Some Other Signer"));
    }

    @Test
    void testResolveVendorUnknownAndFallthrough() {
        // Unknown obtained_from but a known signer -> use the signer
        assertThat(MacInstalledApps.resolveVendor(Constants.UNKNOWN, "A Signer"), is("A Signer"));
        // Both unknown -> unknown
        assertThat(MacInstalledApps.resolveVendor(Constants.UNKNOWN, Constants.UNKNOWN), is(Constants.UNKNOWN));
        // Any other obtained_from is used verbatim
        assertThat(MacInstalledApps.resolveVendor("web_download", "irrelevant"), is("web_download"));
    }
}
