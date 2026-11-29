package io.github.selclip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupPositionerTest {

    private val density = 3f // xxhdpi (1dp = 3px)
    private val phoneViewport = Viewport(
        screenWidth = 1080,
        screenHeight = 2400,
        topSafeInset = 120,
        bottomSafeInset = 144,
        imeTop = null
    )

    private fun assertNoVerticalOverlap(popupY: Int, popupH: Int, forbidden: Box, label: String) {
        val popupBottom = popupY + popupH
        val overlaps = popupY < forbidden.bottom && popupBottom > forbidden.top
        assertFalse(
            "$label: popup [$popupY..$popupBottom] must not overlap [$forbidden.top..$forbidden.bottom]",
            overlaps
        )
    }

    @Test
    fun nativeToolbarAboveSelection_stacksDirectlyAboveToolbar_neverOverlapsSelectionOrHandles() {
        val toolbar = Box(180, 540, 860, 684)
        val sel = Box(200, 720, 700, 780)
        val handles = listOf(Box(180, 780, 284, 884), Box(620, 780, 724, 884))
        val target = PopupPositioner.computeAnchorTarget(sel, toolbar, phoneViewport, density, handles)
        assertTrue(target.dockedToNativeToolbar)
        assertTrue(target.toolbarIsAboveSelection)

        val popupH = 144
        val placement = PopupPositioner.place(target, phoneViewport, popupWidth = 760, popupHeight = popupH, density, isDrawerOpen = false)
        assertTrue("Should stack directly ABOVE native toolbar when toolbar is above selection", placement.placedAbove)
        assertEquals(toolbar.top - (4 * density).toInt() - popupH, placement.y)
        assertNoVerticalOverlap(placement.y, popupH, toolbar, "toolbar")
        assertNoVerticalOverlap(placement.y, popupH, sel, "selection")
        handles.forEach { assertNoVerticalOverlap(placement.y, popupH, it, "handle") }
        assertTrue(placement.x >= 0 && placement.x + 760 <= phoneViewport.screenWidth)
    }

    @Test
    fun nativeToolbarAboveSelectionNearTopEdge_jumpsBelowSelectionAndHandles() {
        // Native toolbar sits right beneath status bar (no room above toolbar!)
        val toolbar = Box(180, 136, 860, 280)
        val sel = Box(200, 310, 700, 370)
        val handles = listOf(Box(180, 370, 284, 474), Box(620, 370, 724, 474))
        val target = PopupPositioner.computeAnchorTarget(sel, toolbar, phoneViewport, density, handles)
        assertTrue(target.dockedToNativeToolbar)
        assertTrue(target.toolbarIsAboveSelection)

        val popupH = 144
        val placement = PopupPositioner.place(target, phoneViewport, popupWidth = 760, popupHeight = popupH, density, isDrawerOpen = false)
        assertFalse("Should jump BELOW selection + handles when no room above toolbar", placement.placedAbove)
        assertTrue("Must clear both selection and teardrop handles", placement.y >= 474)
        assertNoVerticalOverlap(placement.y, popupH, toolbar, "toolbar")
        assertNoVerticalOverlap(placement.y, popupH, sel, "selection")
        handles.forEach { assertNoVerticalOverlap(placement.y, popupH, it, "handle") }
    }

    @Test
    fun nativeToolbarFlippedBelowSelection_stacksDirectlyBelowToolbar() {
        // Text is near top of screen so Android already flipped its toolbar BELOW handles
        val sel = Box(200, 150, 700, 210)
        val handles = listOf(Box(180, 210, 284, 314), Box(620, 210, 724, 314))
        val toolbar = Box(180, 336, 860, 480)
        val target = PopupPositioner.computeAnchorTarget(sel, toolbar, phoneViewport, density, handles)
        assertTrue(target.dockedToNativeToolbar)
        assertFalse(target.toolbarIsAboveSelection)

        val popupH = 144
        val placement = PopupPositioner.place(target, phoneViewport, popupWidth = 760, popupHeight = popupH, density, isDrawerOpen = false)
        assertFalse("Should stack directly BELOW flipped native toolbar", placement.placedAbove)
        assertEquals(toolbar.bottom + (4 * density).toInt(), placement.y)
        assertNoVerticalOverlap(placement.y, popupH, toolbar, "toolbar")
        assertNoVerticalOverlap(placement.y, popupH, sel, "selection")
        handles.forEach { assertNoVerticalOverlap(placement.y, popupH, it, "handle") }
    }

    @Test
    fun nativeToolbarNearIme_flipsCleanlyDirectlyAboveToolbar() {
        val imeViewport = phoneViewport.copy(imeTop = 1350)
        val toolbar = Box(160, 1180, 880, 1320)
        val target = PopupPositioner.computeAnchorTarget(null, toolbar, imeViewport, density)
        assertTrue(target.dockedToNativeToolbar)

        val placement = PopupPositioner.place(target, imeViewport, popupWidth = 760, popupHeight = 144, density, isDrawerOpen = false)
        assertTrue("Should stay above native toolbar when IME leaves no room below", placement.placedAbove)
        assertEquals(toolbar.top - (4 * density).toInt() - 144, placement.y)
        assertTrue(placement.y >= imeViewport.topSafeInset)
    }

    @Test
    fun noToolbar_prefersAboveSelectionLikeAndroidDefault_keepingHandlesClear() {
        val sel = Box(200, 720, 700, 780)
        val handles = listOf(Box(180, 780, 284, 884), Box(620, 780, 724, 884))
        val target = PopupPositioner.computeAnchorTarget(sel, toolbarBounds = null, phoneViewport, density, handles)
        assertFalse(target.dockedToNativeToolbar)

        val popupH = 144
        val placement = PopupPositioner.place(target, phoneViewport, popupWidth = 760, popupHeight = popupH, density, isDrawerOpen = false)
        assertTrue("Should mirror Android default popup and place ABOVE selection when room exists", placement.placedAbove)
        assertTrue(placement.y + popupH <= sel.top)
        assertNoVerticalOverlap(placement.y, popupH, sel, "selection")
        handles.forEach { assertNoVerticalOverlap(placement.y, popupH, it, "handle") }
    }

    @Test
    fun noToolbarNearTopEdge_flipsBelowSelectionAndTeardropHandles() {
        val sel = Box(200, 140, 700, 200)
        val handles = listOf(Box(180, 200, 284, 304), Box(620, 200, 724, 304))
        val target = PopupPositioner.computeAnchorTarget(sel, toolbarBounds = null, phoneViewport, density, handles)
        assertFalse(target.dockedToNativeToolbar)

        val popupH = 144
        val placement = PopupPositioner.place(target, phoneViewport, popupWidth = 760, popupHeight = popupH, density, isDrawerOpen = false)
        assertFalse("Should flip BELOW selection + handles when too close to top bar", placement.placedAbove)
        assertTrue(placement.y >= 304)
        assertNoVerticalOverlap(placement.y, popupH, sel, "selection")
        handles.forEach { assertNoVerticalOverlap(placement.y, popupH, it, "handle") }
    }

    @Test
    fun missingSelectionAndToolbarBounds_usesSafeFallbackAnchorInsideViewport() {
        val target = PopupPositioner.computeAnchorTarget(null, null, phoneViewport, density)
        val placement = PopupPositioner.place(target, phoneViewport, popupWidth = 700, popupHeight = 144, density, isDrawerOpen = false)

        assertFalse(target.zone.isEmpty)
        assertTrue(placement.y >= phoneViewport.topSafeInset)
        assertTrue(placement.y + 144 <= phoneViewport.visibleBottom)
        assertTrue(placement.x >= 0 && placement.x + 700 <= phoneViewport.screenWidth)
    }

    @Test
    fun clampDragged_keepsPopupStrictlyInsideSafeViewport() {
        val (x1, y1) = PopupPositioner.clampDragged(-500, -100, 600, 144, phoneViewport, density)
        assertTrue(x1 >= 0)
        assertTrue(y1 >= phoneViewport.topSafeInset)

        val (x2, y2) = PopupPositioner.clampDragged(5000, 5000, 600, 144, phoneViewport, density)
        assertTrue(x2 + 600 <= phoneViewport.screenWidth)
        assertTrue(y2 + 144 <= phoneViewport.visibleBottom)
    }
}
