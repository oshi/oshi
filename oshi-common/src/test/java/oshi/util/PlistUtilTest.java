/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class PlistUtilTest {

    /** What {@link PlistUtil#parse(String)} returns for anything that is not a well-formed property list. */
    private static final Object EMPTY = Collections.emptyMap();

    /**
     * The shape of {@code system_profiler -xml SPMemoryDataType} on macOS 26, trimmed: a root array of one dictionary
     * per data type, carrying reals, integers, nested dictionaries and the {@code _items} array.
     */
    private static final String SYSTEM_PROFILER = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <array>
            \t<dict>
            \t\t<key>_SPCommandLineArguments</key>
            \t\t<array>
            \t\t\t<string>/usr/sbin/system_profiler</string>
            \t\t\t<string>-xml</string>
            \t\t\t<string>SPMemoryDataType</string>
            \t\t</array>
            \t\t<key>_SPCompletionInterval</key>
            \t\t<real>0.025323033332824707</real>
            \t\t<key>_dataType</key>
            \t\t<string>SPMemoryDataType</string>
            \t\t<key>_detailLevel</key>
            \t\t<integer>-1</integer>
            \t\t<key>_items</key>
            \t\t<array>
            \t\t\t<dict>
            \t\t\t\t<key>SPMemoryDataType</key>
            \t\t\t\t<string>64 GB</string>
            \t\t\t\t<key>dimm_manufacturer</key>
            \t\t\t\t<string>Hynix</string>
            \t\t\t\t<key>dimm_type</key>
            \t\t\t\t<string>LPDDR5</string>
            \t\t\t</dict>
            \t\t</array>
            \t\t<key>_properties</key>
            \t\t<dict>
            \t\t\t<key>_name</key>
            \t\t\t<dict>
            \t\t\t\t<key>_isColumn</key>
            \t\t\t\t<string>YES</string>
            \t\t\t\t<key>_order</key>
            \t\t\t\t<string>10</string>
            \t\t\t</dict>
            \t\t</dict>
            \t\t<key>_timeStamp</key>
            \t\t<date>2026-12-22T15:40:13Z</date>
            \t\t<key>_versionInfo</key>
            \t\t<dict>
            \t\t\t<key>com.apple.SystemProfiler.SPMemoryReporter</key>
            \t\t\t<string>1.0</string>
            \t\t</dict>
            \t</dict>
            </array>
            </plist>
            """;

    /** The shape of a kext's {@code Info.plist}: a root dictionary with a nested dictionary of library versions. */
    private static final String INFO_PLIST = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
            \t<key>BuildMachineOSBuild</key>
            \t<string>25G83</string>
            \t<key>CFBundleShortVersionString</key>
            \t<string>940.17</string>
            \t<key>CFBundleSupportedPlatforms</key>
            \t<array>
            \t\t<string>MacOSX</string>
            \t</array>
            \t<key>OSBundleLibraries</key>
            \t<dict>
            \t\t<key>com.apple.driver.AppleHDAController</key>
            \t\t<string>1.7.2a1</string>
            \t\t<key>com.apple.iokit.IOAudioFamily</key>
            \t\t<string>1.1</string>
            \t</dict>
            \t<key>OSBundleRequired</key>
            \t<string>Root</string>
            \t<key>UIDeviceFamily</key>
            \t<true/>
            </dict>
            </plist>
            """;

    @Test
    void testParseSystemProfiler() {
        Object root = PlistUtil.parse(SYSTEM_PROFILER);
        List<Object> dataTypes = PlistUtil.asArray(root);
        assertThat(dataTypes, hasSize(1));
        Map<String, Object> memory = PlistUtil.asDict(dataTypes.get(0));
        assertThat(memory, hasEntry("_dataType", "SPMemoryDataType"));
        assertThat(memory, hasEntry("_SPCompletionInterval", "0.025323033332824707"));
        assertThat(memory, hasEntry("_detailLevel", "-1"));
        assertThat(memory, hasEntry("_timeStamp", "2026-12-22T15:40:13Z"));
        assertThat(PlistUtil.asArray(memory.get("_SPCommandLineArguments")),
                contains("/usr/sbin/system_profiler", "-xml", "SPMemoryDataType"));

        List<Object> items = PlistUtil.asArray(memory.get("_items"));
        assertThat(items, hasSize(1));
        Map<String, Object> item = PlistUtil.asDict(items.get(0));
        assertThat(item, hasEntry("SPMemoryDataType", "64 GB"));
        assertThat(item, hasEntry("dimm_manufacturer", "Hynix"));
        assertThat(item, hasEntry("dimm_type", "LPDDR5"));
        // Keys keep the order they were printed in
        assertThat(item.keySet(), contains("SPMemoryDataType", "dimm_manufacturer", "dimm_type"));

        Map<String, Object> name = PlistUtil.asDict(PlistUtil.asDict(memory.get("_properties")).get("_name"));
        assertThat(name, hasEntry("_order", "10"));
    }

    @Test
    void testParseInfoPlist() {
        Map<String, Object> info = PlistUtil.asDict(PlistUtil.parse(INFO_PLIST));
        assertThat(info.keySet(), contains("BuildMachineOSBuild", "CFBundleShortVersionString",
                "CFBundleSupportedPlatforms", "OSBundleLibraries", "OSBundleRequired", "UIDeviceFamily"));
        assertThat(info, hasEntry("CFBundleShortVersionString", "940.17"));
        assertThat(info, hasEntry("UIDeviceFamily", "true"));
        assertThat(PlistUtil.asDict(info.get("OSBundleLibraries")),
                hasEntry("com.apple.driver.AppleHDAController", "1.7.2a1"));
    }

    @Test
    void testParseLines() {
        // Lines are joined with newlines, so a string that spans lines keeps its line break
        Object root = PlistUtil.parse(List.of("<plist version=\"1.0\">", "<dict>", "\t<key>CFBundleGetInfoString</key>",
                "\t<string>Copyright 2001", "All rights reserved</string>", "</dict>", "</plist>"));
        assertThat(PlistUtil.asDict(root), hasEntry("CFBundleGetInfoString", "Copyright 2001\nAll rights reserved"));
        assertThat(PlistUtil.asDict(PlistUtil.parse(Collections.emptyList())), is(anEmptyMap()));
    }

    @Test
    void testScalarTypes() {
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse("<plist><dict>"
                + "<key>string</key><string> padded  text </string>" + "<key>integer</key><integer> 42 </integer>"
                + "<key>hex</key><integer>0x1e</integer>" + "<key>real</key><real>2.5</real>"
                + "<key>date</key><date>2024-01-15T10:30:00Z</date>" + "<key>data</key><data>\n\tAAEC\n\tAwQ=\n</data>"
                + "<key>yes</key><true/>" + "<key>no</key><false/>" + "</dict></plist>"));
        // A string keeps its whitespace; the other scalars are trimmed, and data loses the whitespace that wraps it
        assertThat(dict, hasEntry("string", " padded  text "));
        assertThat(dict, hasEntry("integer", "42"));
        assertThat(dict, hasEntry("hex", "0x1e"));
        assertThat(dict, hasEntry("real", "2.5"));
        assertThat(dict, hasEntry("date", "2024-01-15T10:30:00Z"));
        assertThat(dict, hasEntry("data", "AAECAwQ="));
        assertThat(dict, hasEntry("yes", "true"));
        assertThat(dict, hasEntry("no", "false"));
    }

    @Test
    void testEmptyElements() {
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse("<plist><dict>" + "<key>a</key><string/>"
                + "<key>b</key><string></string>" + "<key>c</key><dict/>" + "<key>d</key><array/>"
                + "<key>e</key><dict></dict>" + "<key></key><string>empty key</string>" + "</dict></plist>"));
        assertThat(dict, hasEntry("a", ""));
        assertThat(dict, hasEntry("b", ""));
        assertThat(PlistUtil.asDict(dict.get("c")), is(anEmptyMap()));
        assertThat(PlistUtil.asArray(dict.get("d")), is(empty()));
        assertThat(PlistUtil.asDict(dict.get("e")), is(anEmptyMap()));
        assertThat(dict, hasEntry("", "empty key"));
        // An empty root, as envstat -x prints with no sensors
        assertThat(PlistUtil.asDict(PlistUtil.parse("<plist version=\"1.0\">\n<dict/>\n</plist>")), is(anEmptyMap()));
    }

    @Test
    void testEntities() {
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse("<plist><dict>"
                + "<key>Tom &amp; Jerry</key><string>0x392039 &lt; HFP AVRCP &gt; &quot;a&quot; &apos;b&apos;</string>"
                + "<key>numeric</key><string>&#38; &#x26; &#X26; &#169;</string>"
                + "<key>once</key><string>&amp;lt; &amp;amp;</string>"
                + "<key>unknown</key><string>&nbsp; &#xZZ; &#; &#-65; &#x10000000000000041; &amp</string>"
                + "</dict></plist>"));
        assertThat(dict, hasEntry("Tom & Jerry", "0x392039 < HFP AVRCP > \"a\" 'b'"));
        assertThat(dict, hasEntry("numeric", "& & & ©"));
        // Each entity is decoded once, so escaped entity text stays entity text
        assertThat(dict, hasEntry("once", "&lt; &amp;"));
        // Anything that is not an entity is kept as written, including a reference too large to be a character, which
        // must not wrap around to one
        assertThat(dict, hasEntry("unknown", "&nbsp; &#xZZ; &#; &#-65; &#x10000000000000041; &amp"));
    }

    @Test
    void testPrologAndComments() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- a comment -->\n"
                + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"PropertyList-1.0.dtd\">\n"
                + "<plist version=\"1.0\">\n<!-- before --><dict>\n<!-- inside -->\n<key>a</key>\n<!-- between -->"
                + "<string>1</string>\n<array><!-- in array --></array>\n</dict><!-- after -->\n</plist>\n";
        // The array is a value without a key, so it is malformed; drop it and the rest parses
        assertThat(PlistUtil.parse(xml), is(EMPTY));
        assertThat(PlistUtil.asDict(PlistUtil.parse(xml.replace("<array><!-- in array --></array>", ""))),
                hasEntry("a", "1"));
        // The plist wrapper is optional
        assertThat(PlistUtil.asDict(PlistUtil.parse("<dict><key>a</key><string>1</string></dict>")),
                hasEntry("a", "1"));
        // A root may be an array or a single value
        assertThat(PlistUtil.asArray(PlistUtil.parse("<plist><array><string>x</string></array></plist>")),
                contains("x"));
        assertThat(PlistUtil.asString(PlistUtil.parse("<plist><string>x</string></plist>")), is("x"));
    }

    @Test
    void testDuplicateKeyKeepsLastValue() {
        Map<String, Object> dict = PlistUtil
                .asDict(PlistUtil.parse("<plist><dict><key>a</key><string>1</string><key>b</key><string>2</string>"
                        + "<key>a</key><string>3</string></dict></plist>"));
        assertThat(dict, hasEntry("a", "3"));
        assertThat(dict.keySet(), contains("a", "b"));
    }

    @Test
    void testMalformedIsEmpty() {
        for (String xml : new String[] { "", "   ", "envstat: no drivers registered", "<plist></plist>",
                "<plist><foo>x</foo></plist>", "<plist><dict><key>a</key></dict></plist>",
                "<plist><dict><string>no key</string></dict></plist>",
                "<plist><dict><key>a</key><key>b</key><string>1</string></dict></plist>",
                "<plist><dict><key>a</key><string>1</array></dict></plist>",
                "<plist><dict></dict><dict></dict></plist>", "<plist><dict></dict></plist>trailing",
                "<plist><dict></dict>", "<plist><!-- unterminated <dict></dict></plist>",
                "<plist><string>a &lt; b</plist>", "<plist><dict><key>a</key><string>1</string></dict></plist></plist>",
                "<dict><key>a<b</key><string>1</string></dict>", "<plist><integer>1<integer></plist>",
                "<plist><dict><key>a</key><string>b</string WRONG></dict></plist>", "<!broken><plist><dict/></plist>",
                "<plist><![CDATA[x]]></plist>", "<plist><string>a<![CDATA[unterminated</string></plist>",
                "<plist><string>a<!-- unterminated</string></plist>", "<plist><string>x</string></plist>\uFEFF",
                "<!DOCTYPEbroken><dict><key>a</key><string>b</string></dict>", "<plist>\u2028<dict/></plist>",
                "<plist><dict\f/></plist>", "<dict><key>a</key><string>b</string\u000b></dict>",
                "<plist><dict><!DOCTYPE plist><key>a</key><string>b</string></dict></plist>",
                "<plist><dict/></plist><!DOCTYPE plist>", "<plist>< dict/></plist>",
                "<plist><dict junk><key>a</key><string>b</string></dict></plist>", "<plist><true x=\"1\"/></plist>",
                "<!DOCTYPE plist [ <!ENTITY e \"x\"> ]><plist><dict><key>a</key><string>b</string></dict></plist>",
                "<!DOCTYPE plist [ ]><dict><key>a</key><string>b</string></dict>",
                "<!DOCTYPE plist SYSTEM \"x><dict><key>a</key><string>b</string></dict>",
                "<plist version=\"1.0><dict><key>a</key><string>b</string></dict></plist>",
                "<plist version='1.0\"><dict><key>a</key><string>b</string></dict></plist>" }) {
            assertThat(xml, PlistUtil.parse(xml), is(EMPTY));
        }
    }

    @Test
    void testByteOrderMark() {
        // FileUtil.readFile keeps a leading byte-order mark, which comes before any markup
        String xml = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict>"
                + "<key>a</key><string>1</string><key>b</key><string>\uFEFFkept</string></dict></plist>";
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse(xml));
        assertThat(dict, hasEntry("a", "1"));
        // Only at the start of the document: inside a value it is data
        assertThat(dict, hasEntry("b", "\uFEFFkept"));
        assertThat(PlistUtil.asDict(PlistUtil.parse(List.of("\uFEFF<plist>", "<dict/>", "</plist>"))),
                is(anEmptyMap()));
    }

    @Test
    void testCdataAndCommentsInValues() {
        Map<String, Object> dict = PlistUtil
                .asDict(PlistUtil.parse("<plist><dict>" + "<key>CFBundleVersion</key><string>1.2</string>"
                        + "<key>cdata</key><string>a<![CDATA[<b> &amp; c]]>d<!-- note -->e &amp; f</string>"
                        + "<key>k<!-- in key --><![CDATA[&]]></key><string>v</string>"
                        + "<key>number</key><integer> <!-- n --> 7 </integer>" + "</dict></plist>"));
        assertThat(dict, hasEntry("CFBundleVersion", "1.2"));
        // CDATA is taken as written, entities are decoded only outside it, and comments are dropped
        assertThat(dict, hasEntry("cdata", "a<b> &amp; cde & f"));
        assertThat(dict, hasEntry("k&", "v"));
        assertThat(dict, hasEntry("number", "7"));
    }

    @Test
    void testProcessingInstructionsInValues() {
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil
                .parse("<plist><dict><key>a<?pi data?></key><string>x<?pi ?>y</string><?between?></dict></plist>"));
        assertThat(dict, hasEntry("a", "xy"));
        assertThat(PlistUtil.parse("<plist><string>x<?unterminated</string></plist>"), is(EMPTY));
    }

    @Test
    void testCharacterReferencesToForbiddenCharacters() {
        // XML has no such characters, so the references stay as written
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse("<plist><dict><key>forbidden</key>"
                + "<string>&#0; &#x1; &#xD800; &#xDFFF; &#xFFFE; &#xFFFF; &#x110000;</string>"
                + "<key>allowed</key><string>&#9;&#xA;&#13;&#x20;&#xD7FF;&#xE000;&#xFFFD;&#x10000;&#x10FFFF;</string>"
                + "</dict></plist>"));
        assertThat(dict, hasEntry("forbidden", "&#0; &#x1; &#xD800; &#xDFFF; &#xFFFE; &#xFFFF; &#x110000;"));
        assertThat(dict, hasEntry("allowed",
                "\t\n\r " + new String(new int[] { 0xD7FF, 0xE000, 0xFFFD, 0x10000, 0x10FFFF }, 0, 5)));
    }

    @Test
    void testCharacterReferencesWithLeadingZeros() {
        String zeros = "0".repeat(40);
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse("<plist><dict><key>decimal</key><string>&#" + zeros
                + "65;</string><key>hex</key><string>&#x" + zeros + "41;</string></dict></plist>"));
        assertThat(dict, hasEntry("decimal", "A"));
        assertThat(dict, hasEntry("hex", "A"));
    }

    @Test
    void testQuotedDelimiters() {
        // A '>' inside a quoted literal does not end the declaration or the tag
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse(
                "<!DOCTYPE plist SYSTEM \"urn:a>b\"><plist><dict><key>a</key><string>b</string></dict></plist>"));
        assertThat(dict, hasEntry("a", "b"));
        dict = PlistUtil.asDict(PlistUtil.parse("<!DOCTYPE plist PUBLIC '-//x>y//EN' \"z'>\"><plist version=\"1>0\">"
                + "<dict><key>a</key><string>b</string></dict></plist>"));
        assertThat(dict, hasEntry("a", "b"));
    }

    @Test
    void testLineEndingsAreNormalized() {
        // XML turns CRLF and a lone CR into LF before parsing, but a character reference to CR is kept
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil.parse("<plist><dict>\r\n<key>raw</key>"
                + "<string>a\r\nb\rc</string>\r<key>cdata</key><string><![CDATA[x\r\ny\rz]]></string>"
                + "<key>reference</key><string>p&#13;&#xD;&#10;q</string></dict></plist>"));
        assertThat(dict, hasEntry("raw", "a\nb\nc"));
        assertThat(dict, hasEntry("cdata", "x\ny\nz"));
        assertThat(dict, hasEntry("reference", "p\r\r\nq"));
    }

    @Test
    void testWhitespaceInTags() {
        Map<String, Object> dict = PlistUtil.asDict(PlistUtil
                .parse("<plist version=\"1.0\" ><dict ><key >a</key ><string\t>1</string\n></dict\r\n></plist >"));
        assertThat(dict, hasEntry("a", "1"));
    }

    @Test
    void testDecodingIsLinear() {
        // Ampersands with no semicolon, or one far away, must not make decoding search the rest of the text for each.
        // Each case is timed against decoding text of the same length made of complete entities rather than against a
        // fixed limit, so the bound holds on a slow or emulated machine: searching the rest of the text for every
        // ampersand takes thousands of times as long as the entities do at this length, not a few times.
        int length = 200_000;
        String many = "&".repeat(length);
        String entities = "&lt;".repeat(length / 4);
        String decodedEntities = "<".repeat(length / 4);
        long baseline = fastestNanos(() -> assertThat(PlistUtil.decode(entities), is(decodedEntities)));
        long bound = 50 * baseline + TimeUnit.MILLISECONDS.toNanos(50);
        assertThat("no semicolon", fastestNanos(() -> assertThat(PlistUtil.decode(many), is(many))),
                is(lessThan(bound)));
        assertThat("semicolon at the end", fastestNanos(() -> assertThat(PlistUtil.decode(many + ";"), is(many + ";"))),
                is(lessThan(bound)));
        assertThat("entity at the end",
                fastestNanos(() -> assertThat(PlistUtil.decode(many + "&amp;"), is(many + "&"))), is(lessThan(bound)));
    }

    /** Runs a task once to warm it up, then returns the fastest of five timed runs, which a pause rarely reaches. */
    private static long fastestNanos(Runnable task) {
        task.run();
        long fastest = Long.MAX_VALUE;
        for (int i = 0; i < 5; i++) {
            long start = System.nanoTime();
            task.run();
            fastest = Math.min(fastest, System.nanoTime() - start);
        }
        return fastest;
    }

    @Test
    void testTruncatedIsEmpty() {
        // Output cut off anywhere, as by a command that timed out, yields nothing rather than a partial tree
        for (String xml : new String[] { SYSTEM_PROFILER, INFO_PLIST }) {
            String complete = xml.trim();
            for (int length = 0; length < complete.length(); length++) {
                assertThat("prefix of length " + length, PlistUtil.parse(complete.substring(0, length)), is(EMPTY));
            }
        }
    }

    @Test
    void testDeepNestingIsEmpty() {
        StringBuilder sb = new StringBuilder("<plist>");
        for (int i = 0; i < 10_000; i++) {
            sb.append("<array>");
        }
        for (int i = 0; i < 10_000; i++) {
            sb.append("</array>");
        }
        sb.append("</plist>");
        assertThat(PlistUtil.parse(sb.toString()), is(EMPTY));
        // Nesting at the depth real output reaches is fine
        assertThat(PlistUtil.asArray(PlistUtil.parse("<plist><array><array><array><array><string>deep</string>"
                + "</array></array></array></array></plist>")), hasSize(1));
    }

    @Test
    void testFind() {
        Object info = PlistUtil.parse(INFO_PLIST);
        assertThat(PlistUtil.find(info, "CFBundleShortVersionString"), is("940.17"));
        // Found inside a nested dictionary
        assertThat(PlistUtil.find(info, "com.apple.driver.AppleHDAController"), is("1.7.2a1"));
        assertThat(PlistUtil.find(info, "OSBundleLibraries"), instanceOf(Map.class));
        assertThat(PlistUtil.find(info, "Missing"), is(nullValue()));
        // Found inside an array, as system_profiler's root is
        assertThat(PlistUtil.asArray(PlistUtil.find(PlistUtil.parse(SYSTEM_PROFILER), "_items")), hasSize(1));
        // The first in document order wins, so a nested key printed earlier beats a later one at the top
        Object root = PlistUtil.parse("<plist><dict><key>outer</key><dict><key>x</key><string>nested</string></dict>"
                + "<key>x</key><string>top</string></dict></plist>");
        assertThat(PlistUtil.find(root, "x"), is("nested"));
        assertThat(PlistUtil.find("not a container", "x"), is(nullValue()));
        assertThat(PlistUtil.find(null, "x"), is(nullValue()));
    }

    @Test
    void testAccessorsReturnSentinels() {
        Object root = PlistUtil.parse(INFO_PLIST);
        Map<String, Object> info = PlistUtil.asDict(root);
        assertThat(PlistUtil.asArray(root), is(empty()));
        assertThat(PlistUtil.asString(root), is(""));
        assertThat(PlistUtil.asDict(info.get("CFBundleShortVersionString")), is(anEmptyMap()));
        assertThat(PlistUtil.asArray(info.get("CFBundleSupportedPlatforms")), contains("MacOSX"));
        assertThat(PlistUtil.asString(info.get("Missing")), is(""));
        assertThat(PlistUtil.asDict(null), is(anEmptyMap()));
        assertThat(PlistUtil.asArray(null), is(empty()));
        assertThat(PlistUtil.asString(null), is(""));
    }

    @Test
    void testResultIsUnmodifiable() {
        Map<String, Object> memory = PlistUtil.asDict(PlistUtil.asArray(PlistUtil.parse(SYSTEM_PROFILER)).get(0));
        assertThrows(UnsupportedOperationException.class, () -> memory.put("x", "y"));
        List<Object> items = PlistUtil.asArray(memory.get("_items"));
        assertThrows(UnsupportedOperationException.class, () -> items.add("x"));
    }
}
