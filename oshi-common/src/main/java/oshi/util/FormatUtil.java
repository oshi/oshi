/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import java.math.BigInteger;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import oshi.annotation.concurrent.ThreadSafe;

/**
 * Formatting utility for appending units or converting between number types.
 */
@ThreadSafe
public final class FormatUtil {
    /**
     * Binary prefixes, used in IEC Standard for naming bytes. (<a href=
     * "https://en.wikipedia.org/wiki/International_Electrotechnical_Commission">https://en.wikipedia.org/wiki/International_Electrotechnical_Commission</a>)
     *
     * Should be used for most representations of bytes
     */
    private static final long KIBI = 1L << 10;
    private static final long MEBI = 1L << 20;
    private static final long GIBI = 1L << 30;
    private static final long TEBI = 1L << 40;
    private static final long PEBI = 1L << 50;
    private static final long EXBI = 1L << 60;

    /**
     * Decimal prefixes, used for Hz and other metric units and for bytes by hard drive manufacturers
     */
    private static final long KILO = 1_000L;
    private static final long MEGA = 1_000_000L;
    private static final long GIGA = 1_000_000_000L;
    private static final long TERA = 1_000_000_000_000L;
    private static final long PETA = 1_000_000_000_000_000L;
    private static final long EXA = 1_000_000_000_000_000_000L;

    /*
     * Two's complement reference: 2^64.
     */
    private static final BigInteger TWOS_COMPLEMENT_REF = BigInteger.ONE.shiftLeft(64);

    /** Constant <code>HEX_ERROR="0x%08X"</code> */
    public static final String HEX_ERROR = "0x%08X";

    private FormatUtil() {
    }

    /**
     * Format bytes into a rounded string representation using IEC standard (matches Mac/Linux). For hard drive
     * capacities, use @link {@link #formatBytesDecimal(long)}. For Windows displays for KB, MB and GB, in JEDEC units,
     * edit the returned string to remove the 'i' to display the (incorrect) JEDEC units.
     *
     * @param bytes Bytes.
     * @return Rounded string representation of the byte size.
     */
    public static String formatBytes(long bytes) {
        if (bytes == 1L) { // bytes
            return String.format(Locale.ROOT, "%d byte", bytes);
        } else if (bytes < KIBI) { // bytes
            return String.format(Locale.ROOT, "%d bytes", bytes);
        }
        long[] prefixes = { KIBI, MEBI, GIBI, TEBI, PEBI, EXBI };
        String[] units = { "KiB", "MiB", "GiB", "TiB", "PiB", "EiB" };
        int i = 0;
        while (i < prefixes.length - 1 && bytes >= prefixes[i + 1]) {
            i++;
        }
        // A value just below the next unit rounds up to a whole unit at one decimal place (1048575 bytes
        // would print as "1024.0 KiB"); report it in the next unit instead, as "1.0 MiB"
        if (i < prefixes.length - 1 && Math.round((double) bytes / prefixes[i] * 10) >= 10240) {
            i++;
        }
        return formatUnits(bytes, prefixes[i], units[i]);
    }

    /**
     * Format units as exact integer or fractional decimal based on the prefix, appending the appropriate units
     *
     * @param value  The value to format
     * @param prefix The divisor of the unit multiplier
     * @param unit   A string representing the units
     * @return A string with the value
     */
    private static String formatUnits(long value, long prefix, String unit) {
        if (value % prefix == 0) {
            return String.format(Locale.ROOT, "%d %s", value / prefix, unit);
        }
        return String.format(Locale.ROOT, "%.1f %s", (double) value / prefix, unit);
    }

    /**
     * Format bytes into a rounded string representation using decimal SI units. These are used by hard drive
     * manufacturers for capacity. Most other storage should use {@link #formatBytes(long)}.
     *
     * @param bytes Bytes.
     * @return Rounded string representation of the byte size.
     */
    public static String formatBytesDecimal(long bytes) {
        if (bytes == 1L) { // bytes
            return String.format(Locale.ROOT, "%d byte", bytes);
        } else if (bytes < KILO) { // bytes
            return String.format(Locale.ROOT, "%d bytes", bytes);
        } else {
            return formatValue(bytes, "B");
        }
    }

    /**
     * Format hertz into a string to a rounded string representation.
     *
     * @param hertz Hertz.
     * @return Rounded string representation of the hertz size.
     */
    public static String formatHertz(long hertz) {
        return formatValue(hertz, "Hz");
    }

    /**
     * Format arbitrary units into a string to a rounded string representation.
     *
     * @param value The value
     * @param unit  Units to append metric prefix to
     * @return Rounded string representation of the value with metric prefix to extension
     */
    public static String formatValue(long value, String unit) {
        if (value < KILO) {
            return String.format(Locale.ROOT, "%d %s", value, unit).trim();
        }
        long[] prefixes = { KILO, MEGA, GIGA, TERA, PETA, EXA };
        String[] units = { "K", "M", "G", "T", "P", "E" };
        int i = 0;
        while (i < prefixes.length - 1 && value >= prefixes[i + 1]) {
            i++;
        }
        // As in formatBytes: 999950 Hz would print as "1000.0 KHz" rather than "1.0 MHz"
        if (i < prefixes.length - 1 && Math.round((double) value / prefixes[i] * 10) >= 10000) {
            i++;
        }
        return formatUnits(value, prefixes[i], units[i] + unit);
    }

    /**
     * Formats an elapsed time in seconds as days, hh:mm:ss.
     *
     * @param secs Elapsed seconds
     * @return A string representation of elapsed time
     */
    public static String formatElapsedSecs(long secs) {
        long eTime = secs;
        final long days = TimeUnit.SECONDS.toDays(eTime);
        eTime -= TimeUnit.DAYS.toSeconds(days);
        final long hr = TimeUnit.SECONDS.toHours(eTime);
        eTime -= TimeUnit.HOURS.toSeconds(hr);
        final long min = TimeUnit.SECONDS.toMinutes(eTime);
        eTime -= TimeUnit.MINUTES.toSeconds(min);
        final long sec = eTime;
        return String.format(Locale.ROOT, "%d days, %02d:%02d:%02d", days, hr, min, sec);
    }

    /**
     * Convert unsigned int to signed long.
     *
     * @param x Signed int representing an unsigned integer
     * @return long value of x unsigned
     */
    public static long getUnsignedInt(int x) {
        return x & 0x0000_0000_ffff_ffffL;
    }

    /**
     * Represent a 32 bit value as if it were an unsigned integer.
     *
     * This is a Java 7 implementation of Java 8's Integer.toUnsignedString.
     *
     * @param i a 32 bit value
     * @return the string representation of the unsigned integer
     */
    public static String toUnsignedString(int i) {
        if (i >= 0) {
            return Integer.toString(i);
        }
        return Long.toString(getUnsignedInt(i));
    }

    /**
     * Represent a 64 bit value as if it were an unsigned long.
     *
     * This is a Java 7 implementation of Java 8's Long.toUnsignedString.
     *
     * @param l a 64 bit value
     * @return the string representation of the unsigned long
     */
    public static String toUnsignedString(long l) {
        if (l >= 0) {
            return Long.toString(l);
        }
        return BigInteger.valueOf(l).add(TWOS_COMPLEMENT_REF).toString();
    }

    /**
     * Translate an integer error code to its hex notation
     *
     * @param errorCode The error code
     * @return A string representing the error as 0x....
     */
    public static String formatError(int errorCode) {
        return String.format(Locale.ROOT, HEX_ERROR, errorCode);
    }

    /**
     * Rounds a floating point number to the nearest integer
     *
     * @param x the floating point number
     * @return the integer
     */
    public static int roundToInt(double x) {
        return (int) Math.round(x);
    }

    /**
     * Formats a 6-byte MAC address stored in the lower 48 bits of a long to colon-separated uppercase hex (e.g.,
     * {@code AA:BB:CC:DD:EE:FF}).
     *
     * @param addr the MAC address as a long (lower 48 bits)
     * @return the formatted MAC address string
     */
    public static String formatMacAddress(long addr) {
        return String.format(Locale.ROOT, "%02X:%02X:%02X:%02X:%02X:%02X", (addr >> 40) & 0xFF, (addr >> 32) & 0xFF,
                (addr >> 24) & 0xFF, (addr >> 16) & 0xFF, (addr >> 8) & 0xFF, addr & 0xFF);
    }

    /**
     * Normalizes a MAC address string (which may use dashes, colons, or no separators) to colon-separated uppercase hex
     * (e.g., {@code AA:BB:CC:DD:EE:FF}).
     *
     * @param raw the raw MAC address string
     * @return the normalized MAC address, or the original string uppercased if it cannot be parsed as 6 bytes
     */
    public static String formatMacAddress(String raw) {
        String cleaned = raw.replace("-", "").replace(":", "").trim();
        if (cleaned.length() == 12 && isHex(cleaned)) {
            return String.format(Locale.ROOT, "%s:%s:%s:%s:%s:%s", cleaned.substring(0, 2), cleaned.substring(2, 4),
                    cleaned.substring(4, 6), cleaned.substring(6, 8), cleaned.substring(8, 10),
                    cleaned.substring(10, 12)).toUpperCase(Locale.ROOT);
        }
        return raw.toUpperCase(Locale.ROOT);
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }
}
