/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

/**
 * Test general utility methods
 */
class UtilTest {

    @Test
    void testSleep() {
        // Windows counters may be up to 1/64 second (16ms) off
        long now = System.nanoTime();
        Util.sleep(100);
        assertThat(System.nanoTime() - now, is(greaterThan(84_375_000L)));
    }

    @Test
    void testSleepInterrupted() {
        Thread.currentThread().interrupt();
        Util.sleep(0);
        // Verify the interrupt flag is restored
        assertThat(Thread.interrupted(), is(true));
    }

    @Test
    void testWildcardMatch() {
        assertThat("Test should not match est", Util.wildcardMatch("Test", "est"), is(false));
        assertThat("Test should match ^est", Util.wildcardMatch("Test", "^est"), is(true));
        assertThat("Test should not match ^^est", Util.wildcardMatch("Test", "^^est"), is(false));
        assertThat("Test should match ?est", Util.wildcardMatch("Test", "?est"), is(true));
        assertThat("Test should not match ^?est", Util.wildcardMatch("Test", "^?est"), is(false));
        assertThat("Test should match *est", Util.wildcardMatch("Test", "*est"), is(true));
        assertThat("Test should not match ^*est", Util.wildcardMatch("Test", "^*est"), is(false));

        assertThat("Test should not match T?t", Util.wildcardMatch("Test", "T?t"), is(false));
        assertThat("Test should match T??t", Util.wildcardMatch("Test", "T??t"), is(true));
        assertThat("Test should match T*t", Util.wildcardMatch("Test", "T*t"), is(true));

        assertThat("Test should not match Tes", Util.wildcardMatch("Test", "Tes"), is(false));
        assertThat("Test should match Tes?", Util.wildcardMatch("Test", "Tes?"), is(true));
        assertThat("Test should match Tes*", Util.wildcardMatch("Test", "Tes*"), is(true));

        assertThat("Test should not match Te?", Util.wildcardMatch("Test", "Te?"), is(false));
        assertThat("Test should match Te*", Util.wildcardMatch("Test", "Te*"), is(true));
    }

    @Test
    void testWildcardMatchIsLiteral() {
        // ? is exactly one character, and anything but ? and * matches only itself
        assertThat("ab should not match a?b", Util.wildcardMatch("ab", "a?b"), is(false));
        assertThat("axb should not match a.b", Util.wildcardMatch("axb", "a.b"), is(false));
        assertThat("aab should not match a+b", Util.wildcardMatch("aab", "a+b"), is(false));
        assertThat("svchost(1) should match svchost(1)", Util.wildcardMatch("svchost(1)", "svchost(1)"), is(true));
        assertThat("svchost1 should not match svchost(1)", Util.wildcardMatch("svchost1", "svchost(1)"), is(false));
        assertThat("a should not match a[", Util.wildcardMatch("a", "a["), is(false));
        assertThat("a should not match a(b", Util.wildcardMatch("a", "a(b"), is(false));
        assertThat("*a should match *", Util.wildcardMatch("*a", "*"), is(true));
    }

    @Test
    void testWildcardMatchCodePoints() {
        // U+1F600, a supplementary code point: one character, two UTF-16 units
        String emoji = new String(Character.toChars(0x1F600));
        assertThat("supplementary code point should match ?", Util.wildcardMatch(emoji, "?"), is(true));
        assertThat("supplementary code point with suffix should match ?a", Util.wildcardMatch(emoji + "a", "?a"),
                is(true));
        assertThat("supplementary code point should not match ??", Util.wildcardMatch(emoji, "??"), is(false));
        assertThat("supplementary code point should match itself", Util.wildcardMatch(emoji, emoji), is(true));
        assertThat("supplementary code point should match *", Util.wildcardMatch("a" + emoji + "b", "a*b"), is(true));
        // a lone high surrogate in the pattern is not the code point
        assertThat("lone surrogate should not match half of a pair", Util.wildcardMatch(emoji, emoji.charAt(0) + "?"),
                is(false));
    }

    @Test
    void testWildcardMatchAlternatives() {
        // | separates alternatives; a leading ^ negates the whole list
        assertThat("_Total should match _Total|Idle", Util.wildcardMatch("_Total", "_Total|Idle"), is(true));
        assertThat("Idle should match _Total|Idle", Util.wildcardMatch("Idle", "_Total|Idle"), is(true));
        assertThat("Other should not match _Total|Idle", Util.wildcardMatch("Other", "_Total|Idle"), is(false));
        assertThat("_Total should not match ^_Total|Idle", Util.wildcardMatch("_Total", "^_Total|Idle"), is(false));
        assertThat("Other should match ^_Total|Idle", Util.wildcardMatch("Other", "^_Total|Idle"), is(true));
    }

    @Test
    void testIsBlank() {
        assertThat("\"\" should be Blank", Util.isBlank(""), is(true));
        assertThat("null should be Blank", Util.isBlank(null), is(true));
        assertThat("\"Not blank\" should not be Blank", Util.isBlank("Not blank"), is(false));
    }

    @Test
    void testIsSessionValid() {
        assertThat("Session is invalid because user is empty", Util.isSessionValid("", "device", 0L), is(false));
        assertThat("Session is invalid because device is empty", Util.isSessionValid("user", "", 0L), is(false));
        assertThat("Session is invalid because loginTime is greater than current system time",
                Util.isSessionValid("user", "device", Long.MAX_VALUE), is(false));
        assertThat("Session is invalid because loginTime is lesser than zero",
                Util.isSessionValid("user", "device", Long.MIN_VALUE), is(false));
        assertThat("Session is valid because all the arguments are appropriate",
                Util.isSessionValid("user", "device", 999999999L), is(true));
    }
}
