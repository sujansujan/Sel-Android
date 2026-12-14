package io.github.selclip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionGeometryTest {

    // 1080x2400 @ 3.0 density (standard modern Android phone)
    private val d = 3.0f
    private val w = 1080
    private val h = 2400

    @Test
    fun `classifyWindow identifies status bar and nav bar as SYSTEM_BAR`() {
        val statusBar = Box(0, 0, 1080, 110)
        val navBar = Box(0, 2260, 1080, 2400)
        assertEquals(WindowRole.SYSTEM_BAR, DetectionGeometry.classifyWindow(statusBar, w, h, d))
        assertEquals(WindowRole.SYSTEM_BAR, DetectionGeometry.classifyWindow(navBar, w, h, d))
    }

    @Test
    fun `classifyWindow accepts full-width OEM floating toolbar and 2-row expanded bar`() {
        // Full-width floating toolbar (split-screen or large font scale)
        val fullWidthFloating = Box(0, 620, 1080, 770)
        assertEquals(WindowRole.FLOATING_CANDIDATE, DetectionGeometry.classifyWindow(fullWidthFloating, w, h, d))

        // 2-row expanded MIUI/HyperOS toolbar (~210dp tall = 630px)
        val twoRowToolbar = Box(60, 500, 1020, 1130)
        assertEquals(WindowRole.FLOATING_CANDIDATE, DetectionGeometry.classifyWindow(twoRowToolbar, w, h, d))

        // Small teardrop selection handle (104x104 px)
        val handle = Box(200, 800, 304, 904)
        assertEquals(WindowRole.FLOATING_CANDIDATE, DetectionGeometry.classifyWindow(handle, w, h, d))

        // Full-screen app window
        val fullApp = Box(0, 0, 1080, 2400)
        assertEquals(WindowRole.FULL_OR_LARGE, DetectionGeometry.classifyWindow(fullApp, w, h, d))
    }

    @Test
    fun `unionToolbarButtons merges 2-row OEM toolbar buttons cleanly`() {
        val row1A = Box(100, 500, 260, 610)
        val row1B = Box(270, 500, 430, 610)
        val row2A = Box(100, 620, 260, 730)
        val union = DetectionGeometry.unionToolbarButtons(listOf(row1A, row1B, row2A), d)
        assertNotNull(union)
        assertEquals(Box(100, 500, 430, 730), union)
    }

    @Test
    fun `matchIconOnlyToolbar recognizes non-English icon bar ONLY when 2 handles exist`() {
        val win = Box(120, 500, 860, 640)
        val btns = listOf(
            Box(140, 515, 260, 625),
            Box(280, 515, 400, 625),
            Box(420, 515, 540, 625)
        )
        val handles = listOf(
            Box(180, 740, 284, 844),
            Box(680, 740, 784, 844)
        )

        // Without handles -> must NOT false-trigger!
        assertNull(DetectionGeometry.matchIconOnlyToolbar(btns, win, emptyList(), w, d))
        assertNull(DetectionGeometry.matchIconOnlyToolbar(btns, win, handles.take(1), w, d))

        // With 2 handles -> recognized cleanly!
        val matched = DetectionGeometry.matchIconOnlyToolbar(btns, win, handles, w, d)
        assertEquals(win, matched)

        // Handle itself must never be mistaken for an icon-only toolbar
        assertNull(DetectionGeometry.matchIconOnlyToolbar(btns, handles.first(), handles, w, d))
    }

    @Test
    fun `selectNodesForHandles picks exact leaf and ignores wrapping parent container`() {
        val handles = listOf(
            Box(120, 720, 224, 824),
            Box(580, 720, 684, 824)
        )
        val tips = DetectionGeometry.computeHandleTips(handles, d)!!

        val parentContainer = TextNodeCandidate(0, "Whole container text", Box(60, 500, 1020, 900))
        val leafText = TextNodeCandidate(1, "Your OTP is 482910", Box(100, 640, 820, 720))

        val picked = DetectionGeometry.selectNodesForHandles(listOf(parentContainer, leafText), tips, d)
        assertEquals(1, picked.size)
        assertEquals(1, picked.first().index)
    }

    @Test
    fun `selectNodesForHandles captures multi-paragraph Compose selection in reading order`() {
        // Start handle under paragraph 1 (y=400..500), end handle under paragraph 3 (y=680..780)
        val handles = listOf(
            Box(200, 505, 304, 609),
            Box(460, 785, 564, 889)
        )
        val tips = DetectionGeometry.computeHandleTips(handles, d)!!

        val p1 = TextNodeCandidate(0, "First paragraph line one", Box(80, 400, 980, 500))
        val p2 = TextNodeCandidate(1, "Second middle paragraph", Box(80, 540, 980, 640))
        val p3 = TextNodeCandidate(2, "Third closing paragraph", Box(80, 680, 980, 780))

        val picked = DetectionGeometry.selectNodesForHandles(listOf(p3, p1, p2), tips, d)
        assertEquals(listOf(0, 1, 2), picked.map { it.index })
    }

    @Test
    fun `sliceTextByCharBoxes slices full span, start-to-end, and beginning-to-end accurately`() {
        val raw = "Hello world today"
        // Place each character at 30px width along baseline bottom=700
        val boxes = raw.indices.map { i ->
            val l = 100f + i * 30f
            CharBox(l, 640f, l + 30f, 700f)
        }
        // 'w' is at index 6 -> left=280; 'd' of "world" is index 10 -> right=430
        val full = DetectionGeometry.sliceTextByCharBoxes(
            raw = raw,
            charBoxes = boxes,
            startTipX = 280,
            startTipY = 700,
            endTipX = 430,
            endTipY = 700,
            maxDistPx = 420f,
            mode = SliceMode.FULL_SPAN
        )
        assertEquals("world", full)

        val fromStart = DetectionGeometry.sliceTextByCharBoxes(
            raw = raw,
            charBoxes = boxes,
            startTipX = 280,
            startTipY = 700,
            endTipX = 999,
            endTipY = 999,
            maxDistPx = 420f,
            mode = SliceMode.FROM_START_TO_END_OF_TEXT
        )
        assertEquals("world today", fromStart)

        val toEnd = DetectionGeometry.sliceTextByCharBoxes(
            raw = raw,
            charBoxes = boxes,
            startTipX = 0,
            startTipY = 0,
            endTipX = 430,
            endTipY = 700,
            maxDistPx = 420f,
            mode = SliceMode.FROM_BEGINNING_TO_END_TIP
        )
        assertEquals("Hello world", toEnd)
    }

    @Test
    fun `sliceTextByCharBoxes handles long messages beyond 400 chars`() {
        val prefix = "a".repeat(500) + " "
        val target = "482910"
        val raw = prefix + target
        // Simulate 10 lines of 60 chars each
        val boxes = raw.indices.map { i ->
            val line = i / 60
            val col = i % 60
            val l = 50f + col * 15f
            val b = 200f + line * 60f
            CharBox(l, b - 45f, l + 15f, b)
        }
        val startIdx = prefix.length
        val endIdx = raw.length - 1
        val startBox = boxes[startIdx]
        val endBox = boxes[endIdx]

        val sliced = DetectionGeometry.sliceTextByCharBoxes(
            raw = raw,
            charBoxes = boxes,
            startTipX = startBox.left.toInt(),
            startTipY = startBox.bottom.toInt(),
            endTipX = endBox.right.toInt(),
            endTipY = endBox.bottom.toInt(),
            maxDistPx = 420f,
            mode = SliceMode.FULL_SPAN
        )
        assertEquals("482910", sliced)
    }

    @Test
    fun `mergeSpanSlices joins non-empty multi-paragraph slices with newlines`() {
        assertEquals(
            "end of first\nwhole second\nstart of third",
            DetectionGeometry.mergeSpanSlices(listOf("  end of first ", "", "whole second", " start of third  "))
        )
    }

    @Test
    fun `computeHandleSignature changes when handle moves across drag threshold`() {
        val h1 = listOf(Box(100, 600, 204, 704), Box(350, 600, 454, 704))
        val h2 = listOf(Box(100, 600, 204, 704), Box(620, 600, 724, 704))
        val sig1 = DetectionGeometry.computeHandleSignature("app.clearsms", h1, d)
        val sig2 = DetectionGeometry.computeHandleSignature("app.clearsms", h2, d)
        assertTrue(sig1.isNotEmpty() && sig2.isNotEmpty() && sig1 != sig2)
    }

    @Test
    fun `isToolbarContainerId and matchToolbarContainerBounds match Android 17 browser floating_popup_container`() {
        assertTrue(DetectionGeometry.isToolbarContainerId("android:id/floating_popup_container"))
        assertTrue(DetectionGeometry.isToolbarContainerId("com.android.chrome:id/floating_popup_container"))
        assertTrue(DetectionGeometry.isToolbarContainerId("android:id/floating_toolbar_container"))
        assertTrue(!DetectionGeometry.isToolbarContainerId("com.android.chrome:id/url_bar"))

        // Real observed Android 17 Chrome toolbar rect (1280x2772 @ ~3.2x -> scaled check on 1280x2772)
        val chromeWin = Box(237, 848, 1153, 973)
        val matched = DetectionGeometry.matchToolbarContainerBounds(
            nodeBounds = chromeWin,
            windowBounds = chromeWin,
            screenW = 1280,
            topInset = 120,
            visBottom = 2600,
            density = 3.2f
        )
        assertEquals(chromeWin, matched)

        // Reject tiny tooltip or huge fullscreen container
        assertNull(
            DetectionGeometry.matchToolbarContainerBounds(
                nodeBounds = Box(0, 0, 1280, 2772),
                windowBounds = Box(0, 0, 1280, 2772),
                screenW = 1280,
                topInset = 120,
                visBottom = 2600,
                density = 3.2f
            )
        )
    }
}
