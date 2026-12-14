package io.github.selclip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class TextTransformsTest {

    @Test
    fun extractNepalPhone_handlesMobileAndLandlines() {
        val mobile = TextTransforms.extractNepalPhone("9841234567")
        assertNotNull(mobile)
        assertEquals("+9779841234567", mobile?.dialNumber)
        assertEquals("9779841234567", mobile?.waDigits)

        val landline = TextTransforms.extractNepalPhone("+977-1-4412345")
        assertNotNull(landline)
        assertEquals("+97714412345", landline?.dialNumber)
    }

    @Test
    fun cleanUrl_stripsTrackingParameters() {
        val dirty = "https://example.com/p?id=42&utm_source=twitter&fbclid=xyz&si=123"
        assertEquals("https://example.com/p?id=42", TextTransforms.cleanUrl(dirty))

        // First param stripped must preserve '?' before remaining query params
        val firstDirty = "https://example.com/p?utm_source=ads&id=42&srsltid=abc&igsh=xyz#section"
        assertEquals("https://example.com/p?id=42#section", TextTransforms.cleanUrl(firstDirty))

        // All params stripped removes '?' cleanly
        assertEquals("https://example.com/p", TextTransforms.cleanUrl("https://example.com/p?fbclid=1&ref_src=tw"))
    }

    @Test
    fun evalSimpleMath_andUnits_andHex() {
        assertEquals("1740", TextTransforms.evalSimpleMath("145 * 12"))
        assertEquals("3.50", TextTransforms.evalSimpleMath("7 / 2"))
        assertEquals("226", TextTransforms.evalSimpleMath("(120 + 80) * 1.13"))
        assertEquals("37500", TextTransforms.evalSimpleMath("12,500 × 3"))
        assertEquals("360", TextTransforms.evalSimpleMath("15% of 2,400"))
        assertEquals("2712", TextTransforms.evalSimpleMath("2400 + 13%"))
        assertEquals("2040", TextTransforms.evalSimpleMath("2400 - 15%"))
        assertNull(TextTransforms.evalSimpleMath("10 / 0"))
        assertNull(TextTransforms.evalSimpleMath("2026-11-26"))
        assertNull(TextTransforms.evalSimpleMath("-42"))
        assertEquals("= 255 DEC", TextTransforms.evalUnitConversion("0xFF"))
        assertEquals("= rgb(26, 115, 232)", TextTransforms.evalUnitConversion("#1A73E8"))
        assertEquals("= rgb(255, 255, 255)", TextTransforms.evalUnitConversion("#FFF"))
        assertEquals("= 22.2 °C", TextTransforms.evalUnitConversion("72 F"))
        assertEquals("= 62.1 mph", TextTransforms.evalUnitConversion("100 km/h"))
        assertEquals("= 2048 MB", TextTransforms.evalUnitConversion("2 GB"))
    }

    @Test
    fun evalTimestamp_andBase64Decode() {
        val prev = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("2023-11-14 22:13:20", TextTransforms.evalTimestamp("1700000000"))
        } finally {
            TimeZone.setDefault(prev)
        }
        assertEquals("Hello World", TextTransforms.evalBase64Decode("SGVsbG8gV29ybGQ="))
    }

    @Test
    fun torrentHash_andMagnetUri() {
        val hash = "dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c"
        assertEquals(hash, TextTransforms.extractTorrentHash("Infohash: $hash"))
        val magnet = TextTransforms.buildMagnetUri(hash)
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:$hash"))
    }

    @Test
    fun markdown_pipe_andRegexTransform() {
        assertEquals("**sel**", TextTransforms.applyMarkdownTool("md_bold", "sel"))
        assertEquals("uryyb", TextTransforms.applyPipeTool("pipe_rot13", "hello"))
        assertEquals("Hello", TextTransforms.applyPipeTool("pipe_strip_html", "<b>Hello</b>"))
        assertEquals("foo_bar_baz", TextTransforms.executeCustomTargetTransform("s/\\s+/_/g", "foo  bar\tbaz"))
        assertEquals("HELLO", TextTransforms.cycleCase("Hello"))
        assertEquals("hello", TextTransforms.cycleCase("HELLO"))
        assertEquals("Hello World", TextTransforms.cycleCase("hello world"))
    }

    @Test
    fun evalCurrencyConversion_handlesSymbolsCodesAndBidirectionalHome() {
        val rates = mapOf("USD" to 1.0, "NPR" to 135.0, "INR" to 85.0, "EUR" to 0.90)

        val usdToNpr = TextTransforms.evalCurrencyConversion("$10", homeCurrency = "NPR", ratesPerUsd = rates)
        assertEquals("= NPR 1,350", usdToNpr?.first)
        assertEquals("NPR 1,350", usdToNpr?.second)

        val inrToNpr = TextTransforms.evalCurrencyConversion("₹850", homeCurrency = "NPR", ratesPerUsd = rates)
        assertEquals("= NPR 1,350", inrToNpr?.first)

        val eurSuffix = TextTransforms.evalCurrencyConversion("90 EUR", homeCurrency = "USD", ratesPerUsd = rates)
        assertEquals("= USD 100", eurSuffix?.first)

        // Same as home currency flips automatically to USD
        val nprToUsd = TextTransforms.evalCurrencyConversion("NPR 1,350", homeCurrency = "NPR", ratesPerUsd = rates)
        assertEquals("= USD 10", nprToUsd?.first)

        assertNull(TextTransforms.evalCurrencyConversion("hello world", homeCurrency = "NPR", ratesPerUsd = rates))
    }

    @Test
    fun extractOtpCode_extractsCodesAndRejectsYearsOrNonOtp() {
        assertEquals("482910", TextTransforms.extractOtpCode("Your verification code is 482910"))
        assertEquals("582914", TextTransforms.extractOtpCode("G-582 914 is your login code"))
        assertEquals("7392", TextTransforms.extractOtpCode("Use OTP 7392 to confirm your sign-in"))
        assertNull(TextTransforms.extractOtpCode("Please confirm your 2026 meeting"))
        assertNull(TextTransforms.extractOtpCode("Call me at 482910 later"))
    }

    @Test
    fun directAppAndCustomUriTargets_parseAndClassifyCleanly() {
        assertEquals("com.google.android.keep", TextTransforms.extractAppPackageTarget("app://com.google.android.keep"))
        assertEquals("md.obsidian", TextTransforms.extractAppPackageTarget("APP://md.obsidian/"))
        assertNull(TextTransforms.extractAppPackageTarget("https://example.com"))

        assertTrue(TextTransforms.isLaunchableUriTarget("https://kagi.com/search?q={text}"))
        assertTrue(TextTransforms.isLaunchableUriTarget("spotify:search:{text}"))
        assertTrue(TextTransforms.isLaunchableUriTarget("geo:0,0?q={text}"))
        assertTrue(TextTransforms.isLaunchableUriTarget("obsidian://new?content={text}"))
        assertFalse(TextTransforms.isLaunchableUriTarget("app://com.google.android.keep"))
        assertFalse(TextTransforms.isLaunchableUriTarget("s/foo/bar/g"))
        assertFalse(TextTransforms.isLaunchableUriTarget("**{text}**"))

        assertEquals(
            "spotify:search:hello%20world",
            TextTransforms.buildLaunchUri("spotify:search:{text}", "hello%20world", "hello world")
        )
    }

    @Test
    fun formatMarkdownAppendEntry_formatsSingleAndMultiLineCleanly() {
        assertEquals(
            "- \"Great quote\" — *Chrome* (Dec 14, 21:25)\n",
            TextTransforms.formatMarkdownAppendEntry("  Great quote  ", "Chrome", "Dec 14, 21:25")
        )
        assertEquals(
            "- Line one\n  Line two — *Firefox* (Dec 14, 21:25)\n",
            TextTransforms.formatMarkdownAppendEntry("Line one\r\nLine two", "Firefox", "Dec 14, 21:25")
        )
        assertEquals(
            "- \"Plain note\"\n",
            TextTransforms.formatMarkdownAppendEntry("Plain note", "", "")
        )
    }
}
