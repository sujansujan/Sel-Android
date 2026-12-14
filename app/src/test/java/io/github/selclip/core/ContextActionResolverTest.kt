package io.github.selclip.core

import io.github.selclip.data.ToolSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextActionResolverTest {

    @Test
    fun nepalPhone_showsCallSmsWaW4bSearchAndYoutubeWithoutCopy() {
        val ctx = ContextActionResolver.analyze("9841234567", isEditable = false)
        val ids = ContextActionResolver.resolveBarActions(ctx, searchLabel = "Google").map { it.id }
        assertEquals(
            listOf("phone_call", "phone_sms", "phone_wa", "phone_w4b", "default_search", "youtube_direct"),
            ids
        )
        assertFalse("copy" in ids)
        assertFalse("cut" in ids)
        assertFalse("paste" in ids)
    }

    @Test
    fun dirtyUrl_showsOpenCleanQrSearchYoutube_cleanUrlOmitsClean() {
        val dirtyCtx = ContextActionResolver.analyze("https://example.com/item?utm_source=ads&fbclid=99")
        assertEquals(
            listOf("open_url", "clean_url", "qr", "default_search", "youtube_direct"),
            ContextActionResolver.resolveBarActions(dirtyCtx).map { it.id }
        )

        val cleanCtx = ContextActionResolver.analyze("https://example.com/docs")
        assertEquals(
            listOf("open_url", "qr", "default_search", "youtube_direct"),
            ContextActionResolver.resolveBarActions(cleanCtx).map { it.id }
        )
    }

    @Test
    fun singleWord_showsDefineTranslateCustomSearchAndYoutube() {
        val ctx = ContextActionResolver.analyze("serendipity")
        val actions = ContextActionResolver.resolveBarActions(ctx, searchLabel = "Brave")
        assertEquals(listOf("define", "translate", "default_search", "youtube_direct"), actions.map { it.id })
        assertEquals("Brave", actions.first { it.id == "default_search" }.label)
        assertEquals("YT", actions.first { it.id == "youtube_direct" }.label)
    }

    @Test
    fun editableWithUndo_includesUndoAndNeverIncludesCopyCutPaste() {
        val ctx = ContextActionResolver.analyze("serendipity", isEditable = true, hasUndo = true)
        val ids = ContextActionResolver.resolveBarActions(ctx).map { it.id }
        assertTrue("undo" in ids)
        assertFalse("copy" in ids)
        assertFalse("cut" in ids)
        assertFalse("paste" in ids)
    }

    @Test
    fun pinnedTools_alwaysAppearAndDeduplicateContextMatches() {
        val pinned = listOf(
            ToolSpec("qr", "QR", "QR Code"),
            ToolSpec("translate", "TR", "Translate"),
            ToolSpec("custom_gpt", "GPT", "ChatGPT", customTarget = "https://chatgpt.com/?q={text}")
        )
        val ctx = ContextActionResolver.analyze("serendipity")
        val actions = ContextActionResolver.resolveBarActions(
            ctx,
            pinnedTools = pinned,
            searchLabel = "DDG",
            defaultSearchUrl = "https://duckduckgo.com/?q={text}"
        )
        val ids = actions.map { it.id }
        assertEquals(
            listOf("define", "translate", "default_search", "youtube_direct", "qr", "custom_gpt"),
            ids
        )
        assertEquals(1, ids.count { it == "translate" })
        assertEquals("https://duckduckgo.com/?q={text}", actions.first { it.id == "default_search" }.faviconUrl)
        assertEquals("https://chatgpt.com/?q={text}", actions.first { it.id == "custom_gpt" }.faviconUrl)
    }

    @Test
    fun mathJsonAndParagraphLinks_surfaceRightContextActions() {
        val mathActions = ContextActionResolver.resolveBarActions(ContextActionResolver.analyze("145 * 12"))
        assertEquals("apply_computed", mathActions.first().id)
        assertEquals("= 1740", mathActions.first().label)
        assertEquals("1740", mathActions.first().payload)

        val pctActions = ContextActionResolver.resolveBarActions(ContextActionResolver.analyze("15% of 2400"))
        assertEquals("apply_computed", pctActions.first().id)
        assertEquals("= 360", pctActions.first().label)

        val hexActions = ContextActionResolver.resolveBarActions(ContextActionResolver.analyze("#1A73E8"))
        assertEquals("apply_computed", hexActions.first().id)
        assertEquals("= rgb(26, 115, 232)", hexActions.first().label)

        val fxActions = ContextActionResolver.resolveBarActions(
            ContextActionResolver.analyze("$10", homeCurrency = "NPR", fxRatesPerUsd = mapOf("USD" to 1.0, "NPR" to 135.0))
        )
        assertEquals("apply_computed", fxActions.first().id)
        assertEquals("= NPR 1,350", fxActions.first().label)

        val otpActions = ContextActionResolver.resolveBarActions(
            ContextActionResolver.analyze("Your verification code is 482910")
        )
        assertEquals("apply_computed", otpActions.first().id)
        assertEquals("OTP 482910", otpActions.first().label)
        assertEquals("482910", otpActions.first().payload)

        val jsonIds = ContextActionResolver.resolveBarActions(ContextActionResolver.analyze("{\"a\":1}")).map { it.id }
        assertTrue("pipe_json_pretty" in jsonIds)

        val paraIds = ContextActionResolver.resolveBarActions(
            ContextActionResolver.analyze("Check out https://example.com for more details about this release")
        ).map { it.id }
        assertTrue("extract" in paraIds)
        assertFalse("define" in paraIds)
    }

    @Test
    fun customBarOrder_controlsExactPlacementOfSearchYoutubePinnedAndContextSlots() {
        val pinned = listOf(ToolSpec("qr", "QR", "QR Code"))
        val ctx = ContextActionResolver.analyze("serendipity")
        val customOrder = listOf(
            ContextActionResolver.SLOT_YOUTUBE,
            "qr",
            ContextActionResolver.SLOT_DEFAULT_SEARCH,
            ContextActionResolver.SLOT_CONTEXT
        )
        val ids = ContextActionResolver.resolveBarActions(
            ctx = ctx,
            pinnedTools = pinned,
            barOrder = customOrder
        ).map { it.id }

        assertEquals(
            listOf("youtube_direct", "qr", "default_search", "define", "translate"),
            ids
        )
    }

    @Test
    fun writingModeBar_morphsToInPlaceEditingToolsAndHidesReadingClutter() {
        val pinned = listOf(
            ToolSpec("append_md", "MD+", "Append to .md"),
            ToolSpec("custom_keep", "KEEP", "Keep", customTarget = "app://com.google.android.keep"),
            ToolSpec("regex_pipe", "s/", "Regex / Pipe")
        )
        val editCtx = ContextActionResolver.analyze("hello   world", isEditable = true, hasUndo = true)
        val writingActions = ContextActionResolver.resolveBarActions(
            ctx = editCtx,
            pinnedTools = pinned,
            writingModeEnabled = true
        )
        val writingIds = writingActions.map { it.id }

        assertEquals("undo", writingIds.first())
        assertTrue("clean_text" in writingIds)
        assertTrue("case" in writingIds)
        assertTrue("markdown_folder" in writingIds)
        assertTrue("regex_pipe" in writingIds)
        assertFalse("default_search" in writingIds)
        assertFalse("youtube_direct" in writingIds)
        assertFalse("append_md" in writingIds)
        assertFalse("custom_keep" in writingIds)

        // When Writing Mode is disabled, keeps standard Reading Bar + Undo
        val sameBarIds = ContextActionResolver.resolveBarActions(
            ctx = editCtx,
            pinnedTools = pinned,
            writingModeEnabled = false
        ).map { it.id }
        assertEquals("undo", sameBarIds.first())
        assertTrue("default_search" in sameBarIds)
        assertTrue("append_md" in sameBarIds)
    }

    @Test
    fun readingMode_populatesAppPackageForDirectAppToolAndShortLabelForAppend() {
        val pinned = listOf(
            ToolSpec("append_md", "MD+", "Append to .md"),
            ToolSpec("custom_keep", "KEEP", "KEEP NOTES", customTarget = "app://com.google.android.keep")
        )
        val readCtx = ContextActionResolver.analyze("serendipity", isEditable = false)
        val actions = ContextActionResolver.resolveBarActions(ctx = readCtx, pinnedTools = pinned)

        val appendAct = actions.first { it.id == "append_md" }
        assertEquals("Append", appendAct.label)

        val keepAct = actions.first { it.id == "custom_keep" }
        assertEquals("Keep", keepAct.label)
        assertEquals("com.google.android.keep", keepAct.appPackage)
    }
}
