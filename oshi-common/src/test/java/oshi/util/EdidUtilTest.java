/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.arrayWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import oshi.hardware.DisplayInfo;

/*
 * Tests EdidUtil
 */
class EdidUtilTest {

    private static final String EDID_HEADER = "00FFFFFFFFFFFF00";
    private static final String EDID_MANUFID = "06af";
    private static final String EDID_PRODCODE = "2792";
    private static final String EDID_SERIAL = "250C2C16";
    private static final String EDID_WKYR = "2C16";
    private static final String EDID_VERSION = "0104";
    private static final String EDID_VIDEO = "B53C2278226FB1A7554C9E250C5054000000";
    private static final String EDID_TIMING = "01010101010101010101010101010101";
    private static final String EDID_DESC1 = "565E00A0A0A029503020350055502100001A";
    private static final String EDID_DESC2 = "1A1D008051D01C204080350055502100001C";
    private static final String EDID_DESC3 = "000000FF004330324A4D325046463247430A";
    private static final String EDID_DESC4 = "000000FC005468756E646572626F6C740A20";
    private static final String EDID_DESC5 = "000000FA004330324A4D325046463247430A";
    private static final String EDID_DESC6 = "000000FB005468756E646572626F6C740A20";
    private static final String EDID_DESC7 = "000000FD004330324A4D325046463247430A";
    private static final String EDID_DESC8 = "000000FE005468756E646572626F6C740A20";
    private static final String EDID_EXTS = "01";
    private static final String EDID_CHKSUM = "C7";
    private static final String EDID_STR = EDID_HEADER + EDID_MANUFID + EDID_PRODCODE + EDID_SERIAL + EDID_WKYR
            + EDID_VERSION + EDID_VIDEO + EDID_TIMING + EDID_DESC1 + EDID_DESC2 + EDID_DESC3 + EDID_DESC4 + EDID_EXTS
            + EDID_CHKSUM;
    private static final String EDID_STR2 = EDID_HEADER + EDID_MANUFID + EDID_PRODCODE + EDID_SERIAL + EDID_WKYR
            + EDID_VERSION + EDID_VIDEO + EDID_TIMING + EDID_DESC5 + EDID_DESC6 + EDID_DESC7 + EDID_DESC8 + EDID_EXTS
            + EDID_CHKSUM;
    private static final byte[] EDID = ParseUtil.hexStringToByteArray(EDID_STR);

    @Test
    void testGetEdidAttrs() {
        assertThat("manufacturerId", EdidUtil.getManufacturerID(EDID), is("AUO"));
        assertThat("productId", EdidUtil.getProductID(EDID), is("9227"));
        assertThat("serialNo", EdidUtil.getSerialNo(EDID), is("162C0C25"));
        assertThat("week", EdidUtil.getWeek(EDID), is((byte) 44));
        assertThat("year", EdidUtil.getYear(EDID), is(2012));
        assertThat("version", EdidUtil.getVersion(EDID), is("1.4"));
        assertThat("digital", EdidUtil.isDigital(EDID), is(true));
        assertThat("hcm", EdidUtil.getHcm(EDID), is(60));
        assertThat("vcm", EdidUtil.getVcm(EDID), is(34));
        assertThat("preferredResolution", EdidUtil.getPreferredResolution(EDID), is("2560x1440"));
        assertThat("model", EdidUtil.getModel(EDID), is("Thunderbolt"));
        assertThat("productSerialNumber", EdidUtil.getProductSerialNumber(EDID), is("C02JM2PFF2GC"));
    }

    @Test
    void testGetDescriptors() {
        byte[][] descs = EdidUtil.getDescriptors(EDID);
        for (int i = 0; i < 4; i++) {
            int type = EdidUtil.getDescriptorType(descs[i]);
            String timing = EdidUtil.getTimingDescriptor(descs[i]);
            String range = EdidUtil.getDescriptorRangeLimits(descs[i]);
            switch (i) {
                case 0 -> {
                    assertThat("desc 0 type", type, is(0x565E00A0));
                    assertThat("desc 0 timing", timing, is("Clock 241MHz, Active Pixels 2560x1440 "));
                    assertThat("desc 0 range", range,
                            is("Field Rate 160-41 Hz vertical, 80-48 kHz horizontal, Max clock: 320 MHz"));
                }
                case 1 -> {
                    assertThat("desc 1 type", type, is(0x1A1D0080));
                    assertThat("desc 1 timing", timing, is("Clock 74MHz, Active Pixels 1280x720 "));
                    assertThat("desc 1 range", range,
                            is("Field Rate 208-28 Hz vertical, 32-64 kHz horizontal, Max clock: 1280 MHz"));
                }
                case 2 -> {
                    assertThat("desc 2 type", type, is(0xFF));
                    assertThat("desc 2 descriptorText", EdidUtil.getDescriptorText(descs[i]), is("C02JM2PFF2GC"));
                    assertThat("desc 2 descriptorHex", ParseUtil.byteArrayToHexString(descs[i]), is(EDID_DESC3));
                }
                case 3 -> {
                    assertThat("desc 3 type", type, is(0xFC));
                    assertThat("desc 3 descriptorText", EdidUtil.getDescriptorText(descs[i]), is("Thunderbolt"));
                }
                default -> {
                    // no further descriptors
                }
            }
        }
    }

    @Test
    void testTimingDescriptorUnsignedPixelClock() {
        byte[] desc = new byte[18];
        desc[0] = 0x08;
        desc[1] = (byte) 0xE8;
        desc[4] = (byte) 0xF0;
        desc[5] = 0x70;
        desc[7] = (byte) 0x80;

        assertThat(EdidUtil.getTimingDescriptor(desc), is("Clock 594MHz, Active Pixels 3840x2160 "));
    }

    @Test
    void testDescriptorRangeLimitsUnsigned() {
        byte[] desc = new byte[18];
        desc[3] = (byte) 0xFD;
        desc[5] = 48;
        desc[6] = (byte) 144;
        desc[7] = 30;
        desc[8] = (byte) 160;
        desc[9] = (byte) 129;

        assertThat(EdidUtil.getDescriptorRangeLimits(desc),
                is("Field Rate 48-144 Hz vertical, 30-160 kHz horizontal, Max clock: 1290 MHz"));
    }

    @Test
    void testDescriptorRangeLimitsVerticalOffsets() {
        assertThat("max offset", rangeLimitsWithOffsetFlags(0x02),
                is("Field Rate 48-360 Hz vertical, 30-160 kHz horizontal, Max clock: 1290 MHz"));
        assertThat("min and max offset", rangeLimitsWithOffsetFlags(0x03),
                is("Field Rate 303-360 Hz vertical, 30-160 kHz horizontal, Max clock: 1290 MHz"));
    }

    @Test
    void testDescriptorRangeLimitsHorizontalOffsets() {
        assertThat("max offset", rangeLimitsWithOffsetFlags(0x08),
                is("Field Rate 48-105 Hz vertical, 30-415 kHz horizontal, Max clock: 1290 MHz"));
        assertThat("min and max offset", rangeLimitsWithOffsetFlags(0x0C),
                is("Field Rate 48-105 Hz vertical, 285-415 kHz horizontal, Max clock: 1290 MHz"));
    }

    @Test
    void testDescriptorRangeLimitsReservedOffsets() {
        // A minimum offset without a maximum offset is reserved, so it is ignored
        String noOffset = "Field Rate 48-105 Hz vertical, 30-160 kHz horizontal, Max clock: 1290 MHz";
        assertThat("vertical", rangeLimitsWithOffsetFlags(0x01), is(noOffset));
        assertThat("horizontal", rangeLimitsWithOffsetFlags(0x04), is(noOffset));
    }

    private static String rangeLimitsWithOffsetFlags(int flags) {
        byte[] desc = new byte[18];
        desc[3] = (byte) 0xFD;
        desc[4] = (byte) flags;
        desc[5] = 48;
        desc[6] = 105;
        desc[7] = 30;
        desc[8] = (byte) 160;
        desc[9] = (byte) 129;
        return EdidUtil.getDescriptorRangeLimits(desc);
    }

    @Test
    void testToString() {
        assertThat("edid toString", EdidUtil.toString(EDID).split("\\n"), is(arrayWithSize(6)));
        assertThat("edid2 toString", EdidUtil.toString(ParseUtil.hexStringToByteArray(EDID_STR2)).split("\\n"),
                is(arrayWithSize(6)));
    }

    @Test
    void testGetModelAbsent() {
        // An EDID with no monitor-name (0xFC) descriptor returns an empty string rather than throwing
        assertThat("absent model", EdidUtil.getModel(EdidUtil.newEdidTemplate()), is(""));
    }

    @Test
    void testToStringNegativeDescriptorType() {
        // A descriptor whose type decodes to a negative int falls through to the preferred-timing branch
        byte[] edid = EdidUtil.newEdidTemplate();
        byte[] desc = new byte[18];
        desc[0] = (byte) 0x80; // high bit set so getDescriptorType is negative
        EdidUtil.setDescriptor(edid, 1, desc);
        assertThat("preferred timing", EdidUtil.toString(edid), containsString("Preferred Timing"));
    }

    @Test
    void testFieldRoundTrip() {
        // Synthesize an EDID from field values, then confirm each set* encoder inverts its get*/is* parser
        byte[] edid = EdidUtil.newEdidTemplate();
        EdidUtil.setManufacturerID(edid, "AUO");
        EdidUtil.setProductID(edid, "9227");
        EdidUtil.setSerialNo(edid, "162C0C25");
        EdidUtil.setWeek(edid, (byte) 44);
        EdidUtil.setYear(edid, 2012);
        EdidUtil.setVersion(edid, "1.4");
        EdidUtil.setDigital(edid, true);
        EdidUtil.setHcm(edid, 60);
        EdidUtil.setVcm(edid, 34);
        EdidUtil.setPreferredResolution(edid, "2560x1440");
        EdidUtil.setModel(edid, "Thunderbolt");
        EdidUtil.setProductSerialNumber(edid, "C02JM2PFF2GC");
        EdidUtil.updateChecksum(edid);

        assertThat("manufacturerId", EdidUtil.getManufacturerID(edid), is("AUO"));
        assertThat("productId", EdidUtil.getProductID(edid), is("9227"));
        assertThat("serialNo", EdidUtil.getSerialNo(edid), is("162C0C25"));
        assertThat("week", EdidUtil.getWeek(edid), is((byte) 44));
        assertThat("year", EdidUtil.getYear(edid), is(2012));
        assertThat("version", EdidUtil.getVersion(edid), is("1.4"));
        assertThat("digital", EdidUtil.isDigital(edid), is(true));
        assertThat("hcm", EdidUtil.getHcm(edid), is(60));
        assertThat("vcm", EdidUtil.getVcm(edid), is(34));
        assertThat("preferredResolution", EdidUtil.getPreferredResolution(edid), is("2560x1440"));
        assertThat("model", EdidUtil.getModel(edid), is("Thunderbolt"));
        assertThat("productSerialNumber", EdidUtil.getProductSerialNumber(edid), is("C02JM2PFF2GC"));

        // A valid EDID's 128 bytes sum to zero modulo 256
        int sum = 0;
        for (byte b : edid) {
            sum += b & 0xFF;
        }
        assertThat("checksum", sum % 256, is(0));
    }

    @Test
    void testByteRoundTrip() {
        // For injective fields, set*(template, get*(EDID)) reproduces the original EDID bytes exactly
        byte[] edid = EdidUtil.newEdidTemplate();
        EdidUtil.setManufacturerID(edid, EdidUtil.getManufacturerID(EDID));
        EdidUtil.setProductID(edid, EdidUtil.getProductID(EDID));
        EdidUtil.setSerialNo(edid, EdidUtil.getSerialNo(EDID));
        EdidUtil.setWeek(edid, EdidUtil.getWeek(EDID));
        EdidUtil.setYear(edid, EdidUtil.getYear(EDID));
        EdidUtil.setVersion(edid, EdidUtil.getVersion(EDID));
        EdidUtil.setHcm(edid, EdidUtil.getHcm(EDID));
        EdidUtil.setVcm(edid, EdidUtil.getVcm(EDID));

        assertThat("manufacturer bytes 8-9", Arrays.copyOfRange(edid, 8, 10), is(Arrays.copyOfRange(EDID, 8, 10)));
        assertThat("product bytes 10-11", Arrays.copyOfRange(edid, 10, 12), is(Arrays.copyOfRange(EDID, 10, 12)));
        assertThat("serial bytes 12-15", Arrays.copyOfRange(edid, 12, 16), is(Arrays.copyOfRange(EDID, 12, 16)));
        assertThat("week byte 16", edid[16], is(EDID[16]));
        assertThat("year byte 17", edid[17], is(EDID[17]));
        assertThat("version bytes 18-19", Arrays.copyOfRange(edid, 18, 20), is(Arrays.copyOfRange(EDID, 18, 20)));
        assertThat("hcm byte 21", edid[21], is(EDID[21]));
        assertThat("vcm byte 22", edid[22], is(EDID[22]));
    }

    @Test
    void testSetDescriptors() {
        byte[] edid = EdidUtil.newEdidTemplate();
        // Text descriptors can be written into any of the four slots, including the fourth
        EdidUtil.setDescriptorText(edid, 3, 0xFE, "Extra Text");
        byte[][] descs = EdidUtil.getDescriptors(edid);
        assertThat("slot 3 type", EdidUtil.getDescriptorType(descs[3]), is(0xFE));
        assertThat("slot 3 text", EdidUtil.getDescriptorText(descs[3]), is("Extra Text"));

        // A raw 18-byte descriptor round-trips through getDescriptors
        byte[] raw = descs[3];
        byte[] edid2 = EdidUtil.newEdidTemplate();
        EdidUtil.setDescriptor(edid2, 0, raw);
        assertThat("raw descriptor", EdidUtil.getDescriptors(edid2)[0], is(raw));

        // Out-of-range slot and wrong-size descriptor are rejected
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setDescriptorText(edid, 4, 0xFE, "x"));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setDescriptor(edid, 0, new byte[10]));
    }

    @Test
    void testEncoderEdgeCases() {
        byte[] edid = EdidUtil.newEdidTemplate();
        // Version with no minor component defaults the minor to 0
        EdidUtil.setVersion(edid, "2");
        assertThat("major-only version", EdidUtil.getVersion(edid), is("2.0"));
        // Analog (non-digital) display clears the digital bit
        EdidUtil.setDigital(edid, false);
        assertThat("analog", EdidUtil.isDigital(edid), is(false));
        // High unsigned byte values round-trip (guards against signed-byte sign extension)
        EdidUtil.setHcm(edid, 200);
        assertThat("hcm 200", EdidUtil.getHcm(edid), is(200));
        EdidUtil.setVcm(edid, 255);
        assertThat("vcm 255", EdidUtil.getVcm(edid), is(255));
        EdidUtil.setYear(edid, 2200);
        assertThat("year 2200", EdidUtil.getYear(edid), is(2200));
        // Descriptor text longer than 13 characters is truncated with no terminator/padding
        EdidUtil.setDescriptorText(edid, 3, 0xFE, "ThisIsAVeryLongName");
        assertThat("truncated descriptor", EdidUtil.getDescriptorText(EdidUtil.getDescriptors(edid)[3]),
                is("ThisIsAVeryLo"));
        // No serial-number descriptor present returns an empty string (never null), like getSerialNo/getModel
        assertThat("absent serial", EdidUtil.getProductSerialNumber(EdidUtil.newEdidTemplate()), is(""));
    }

    @Test
    void testEncoderValidation() {
        byte[] edid = EdidUtil.newEdidTemplate();
        // Manufacturer ID must be exactly three uppercase A-Z letters
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setManufacturerID(edid, "AB"));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setManufacturerID(edid, "auo"));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setManufacturerID(edid, "A1B"));
        // Product ID must be a hex value within 0-FFFF
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setProductID(edid, "10000"));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setProductID(edid, "GG"));
        // Year must be within 1990-2245
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setYear(edid, 1989));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setYear(edid, 2246));
        // Size in cm must be within 0-255
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setHcm(edid, 256));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setHcm(edid, -1));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setVcm(edid, 256));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setVcm(edid, -1));
        // A negative descriptor slot is rejected
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setDescriptor(edid, -1, new byte[18]));
    }

    @Test
    void testSetSerialNo() {
        // A 4-character all-alphanumeric serial round-trips
        byte[] edid = EdidUtil.newEdidTemplate();
        EdidUtil.setSerialNo(edid, "AB12");
        assertThat("alphanumeric serial", EdidUtil.getSerialNo(edid), is("AB12"));
        // Wrong length is rejected
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setSerialNo(edid, "ABC"));
        // Hex-looking ASCII whose bytes are letters does not round-trip (getSerialNo would render "ABCD")
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setSerialNo(edid, "41424344"));
        // Non-alphanumeric 4-character value does not round-trip
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setSerialNo(edid, "AB-1"));
    }

    @Test
    void testSetSerialNoNumeric() {
        // The numeric overload writes the raw 32-bit serial little-endian into bytes 12-15
        byte[] edid = EdidUtil.newEdidTemplate();
        EdidUtil.setSerialNo(edid, 0x162C0C25L);
        assertThat("numeric serial", EdidUtil.getSerialNo(edid), is("162C0C25"));
        // The full unsigned 32-bit range is accepted
        EdidUtil.setSerialNo(edid, 0xFFFFFFFFL);
        assertThat("max serial", EdidUtil.getSerialNo(edid), is("FFFFFFFF"));
        // Values outside the unsigned 32-bit range are rejected rather than truncated
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setSerialNo(edid, -1L));
        assertThrows(IllegalArgumentException.class, () -> EdidUtil.setSerialNo(edid, 0x1_0000_0000L));
    }

    @Test
    void testSerialNoHighBytesAndAllByteValues() {
        byte[] edid = EdidUtil.newEdidTemplate();
        // High bytes (0x80..0xFF) must format as uppercase hex rather than sign-extending to Unicode letters
        EdidUtil.setSerialNo(edid, 0x80818283L);
        assertThat("high bytes Katakana range", EdidUtil.getSerialNo(edid), is("80818283"));
        EdidUtil.setSerialNo(edid, "80818283");
        assertThat("high bytes hex string round-trip", EdidUtil.getSerialNo(edid), is("80818283"));
        EdidUtil.setSerialNo(edid, "C0E9AAB5");
        assertThat("Latin-1 letter byte values format as hex", EdidUtil.getSerialNo(edid), is("C0E9AAB5"));
        EdidUtil.setSerialNo(edid, "09Az");
        assertThat("ASCII alphanumeric boundaries", EdidUtil.getSerialNo(edid), is("09Az"));

        // Verify all 256 byte values: only ASCII 0-9, A-Z, a-z render as characters; all others render as %02X
        for (int b = 0; b <= 0xFF; b++) {
            long serial = ((long) b << 24);
            EdidUtil.setSerialNo(edid, serial);
            boolean asciiAlnum = (b >= '0' && b <= '9') || (b >= 'A' && b <= 'Z') || (b >= 'a' && b <= 'z');
            String expectedLead = asciiAlnum ? String.valueOf((char) b) : String.format(Locale.ROOT, "%02X", b);
            assertThat("byte 0x" + Integer.toHexString(b), EdidUtil.getSerialNo(edid), is(expectedLead + "000000"));
        }
    }

    @Test
    void testSetPreferredResolutionNoSeparator() {
        byte[] edid = EdidUtil.newEdidTemplate();
        // A string with no 'x' separator is a no-op rather than throwing
        EdidUtil.setPreferredResolution(edid, "");
        assertThat("no separator", EdidUtil.getPreferredResolution(edid), is("0x0"));
        // A valid resolution still encodes normally
        EdidUtil.setPreferredResolution(edid, "1920x1080");
        assertThat("valid resolution", EdidUtil.getPreferredResolution(edid), is("1920x1080"));
    }

    @Test
    void testSetPreferredResolutionNull() {
        byte[] edid = EdidUtil.newEdidTemplate();
        EdidUtil.setPreferredResolution(edid, null);
        assertThat("null resolution", EdidUtil.getPreferredResolution(edid), is("0x0"));
    }

    @Test
    void testDecodeManufacturerIdApple() {
        assertThat(EdidUtil.decodeManufacturerId(0x610), is("APP"));
    }

    @Test
    void testDecodeManufacturerIdDell() {
        assertThat(EdidUtil.decodeManufacturerId(0x10AC), is("DEL"));
    }

    @Test
    void testDecodeManufacturerIdZero() {
        assertThat(EdidUtil.decodeManufacturerId(0), is(nullValue()));
    }

    @Test
    void testDecodeManufacturerIdOutOfRange() {
        assertThat(EdidUtil.decodeManufacturerId(0x7C00), is(nullValue()));
    }

    @Test
    void testSynthesizeDisplayInfoNullManufacturer() {
        assertThat(EdidUtil.synthesizeDisplayInfo(null, null, null, null, null, null, null, null, null, null, null,
                null, null), is(nullValue()));
    }

    @Test
    void testSynthesizeDisplayInfoInvalidManufacturer() {
        assertThat(EdidUtil.synthesizeDisplayInfo(0L, null, null, null, null, null, null, null, null, null, null, null,
                null), is(nullValue()));
    }

    @Test
    void testSynthesizeDisplayInfoMinimalFields() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, null, null, null, null, null, null, null, null,
                null, null, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getManufacturerID(), is("APP"));
        assertThat(info.getProductID(), is("0"));
        assertThat(info.getSerialNo(), is("00000000"));
        assertThat(info.getWeek(), is((byte) 0));
        assertThat(info.getYear(), is(1990));
        assertThat(info.getHcm(), is(0));
        assertThat(info.getVcm(), is(0));
        assertThat(info.getModel(), is(""));
        assertThat(info.isEdidSynthetic(), is(true));
    }

    @Test
    void testSynthesizeDisplayInfoFullFields() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, 0xa050, 0x12345678, 10, 2023, "Retina", "ABC123",
                3456L, 2234L, "disp0 (Built-in Display)", 344.2, 222.5, "Built-in Retina Display");
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getManufacturerID(), is("APP"));
        assertThat(info.getProductID(), is("a050"));
        assertThat(info.getSerialNo(), is("12345678"));
        assertThat(info.getWeek(), is((byte) 10));
        assertThat(info.getYear(), is(2023));
        assertThat(info.getHcm(), is(34));
        assertThat(info.getVcm(), is(22));
        assertThat(info.getPreferredResolution(), is("3456x2234"));
        assertThat(info.getModel(), is("Retina"));
        assertThat(info.getProductSerialNumber(), is("ABC123"));
        assertThat(info.isEdidSynthetic(), is(true));
    }

    @Test
    void testSynthesizeDisplayInfoFallbackName() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, null, null, null, null, null, null, null,
                "disp0 (Built-in Display)", null, null, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getModel(), is("disp0 (Built-in Display)"));
    }

    @Test
    void testSynthesizeDisplayInfoDisplayNamePreferred() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, null, null, null, null, null, null, null,
                "disp0 (Built-in Display)", null, null, "Built-in Retina Display");
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getModel(), is("Built-in Retina Display"));
    }

    @Test
    void testSynthesizeDisplayInfoEmptyResolutionWhenDimensionsZero() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, null, null, null, null, null, 0L, 0L, null,
                null, null, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        // No resolution could be derived, but DisplayInfo getters never return null
        assertThat(info.getPreferredResolution(), is(""));
    }

    @Test
    void testSynthesizeDisplayInfoAbsentStringsAreEmptyNotNull() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, null, null, null, null, null, null, null, null,
                null, null, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        // Nothing was supplied but no getter returns null, and toString renders no "null"
        assertThat(info.getSerialNo(), is("00000000"));
        assertThat(info.getPreferredResolution(), is(""));
        assertThat(info.getModel(), is(""));
        assertThat(info.getProductSerialNumber(), is(""));
        assertThat(info.toString(), not(containsString("null")));
    }

    @Test
    void testSynthesizeDisplayInfoDimensionRounding() {
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, null, null, null, null, null, null, null, null,
                344.2, 225.9, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getHcm(), is(34));
        assertThat(info.getVcm(), is(23));
    }

    @Test
    void testSynthesizeDisplayInfoSerialFallbackToDescriptor() {
        // When productSerial is null but serialNumber is present, the numeric serial populates both fields
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, 0xFD626D62, null, null, null, null, null, null,
                null, null, null, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getSerialNo(), is("FD626D62"));
        assertThat(info.getProductSerialNumber(), is("FD626D62"));
    }

    @Test
    void testSynthesizeDisplayInfoProductSerialTakesPrecedence() {
        // When productSerial is explicitly provided, it takes precedence over the numeric fallback
        DisplayInfo info = EdidUtil.synthesizeDisplayInfo(0x610L, null, 0xFD626D62, null, null, null, "ABC123", null,
                null, null, null, null, null);
        assertNotNull(info, "synthesizeDisplayInfo returned null");
        assertThat(info.getSerialNo(), is("FD626D62"));
        assertThat(info.getProductSerialNumber(), is("ABC123"));
    }

    /**
     * The three letter codes are packed five bits each, most significant first, with {@code 1} meaning {@code 'A'}.
     * "AUO" is the manufacturer in the fixture above: A=1, U=21, O=15.
     */
    @Test
    void testManufacturerLetters() {
        assertThat("AUO", EdidUtil.manufacturerLetters((1 << 10) | (21 << 5) | 15), is("AUO"));
        assertThat("first and last letter", EdidUtil.manufacturerLetters((1 << 10) | (26 << 5) | 26), is("AZZ"));
        assertThat("everything above bit 14 is ignored",
                EdidUtil.manufacturerLetters(0xFFFF8000 | (1 << 10) | (21 << 5) | 15), is("AUO"));
    }

    /**
     * A zero code is not a letter. A manufacturer with a shorter ID leaves one empty, and it is dropped rather than
     * rendered as the character below 'A'.
     */
    @Test
    void testManufacturerLettersDropsEmptyCodes() {
        assertThat("trailing code empty", EdidUtil.manufacturerLetters((1 << 10) | (21 << 5)), is("AU"));
        assertThat("leading code empty", EdidUtil.manufacturerLetters((21 << 5) | 15), is("UO"));
        assertThat("all codes empty", EdidUtil.manufacturerLetters(0), is(""));
    }
}
