package io.github.selclip.core

/**
 * Pure JVM rectangle (no android.graphics.Rect dependency) for deterministic geometry & unit tests.
 */
data class Box(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/**
 * Safe viewport metrics accounting for status bar, display cutout, nav bar, and active keyboard (IME).
 */
data class Viewport(
    val screenWidth: Int,
    val screenHeight: Int,
    val topSafeInset: Int,
    val bottomSafeInset: Int,
    val imeTop: Int? = null
) {
    val visibleBottom: Int
        get() {
            val baseBottom = screenHeight - bottomSafeInset
            val effective = if (imeTop != null && imeTop > topSafeInset + 80) {
                minOf(baseBottom, imeTop)
            } else {
                baseBottom
            }
            return effective.coerceAtLeast(topSafeInset + 120)
        }
}

/**
 * Anchor metadata telling [PopupPositioner] whether we are docking directly to Android's native
 * floating selection toolbar, the forbidden selection+handles exclusion zone ([avoidZone]), and
 * which side of the selection the native toolbar sits on.
 */
data class AnchorTarget(
    val zone: Box,
    val dockedToNativeToolbar: Boolean,
    val avoidZone: Box? = null,
    val toolbarIsAboveSelection: Boolean = true
)

/**
 * Final computed screen coordinates and drawer height budget for the floating popup window.
 */
data class PopupPlacement(
    val x: Int,
    val y: Int,
    val placedAbove: Boolean,
    val maxDrawerHeight: Int,
    val anchorZone: Box
)

/**
 * Pure, deterministic popup positioning & clamping engine modeled on Android's native FloatingToolbar.
 *
 * Zero-Overlap Placement Rules:
 * - Computes an explicit [AnchorTarget.avoidZone] covering BOTH the selected text AND teardrop drag
 *   handles so the user can always grab handles and expand selection across multiple words/lines.
 * - When Android's native floating toolbar is ABOVE the selection (default): stacks Sel cleanly
 *   ABOVE the native toolbar (`toolbar.top - 4dp - popupH`), or jumps BELOW selection+handles when
 *   near the top edge — NEVER placing Sel between the toolbar and the selected text.
 * - When Android flipped its native toolbar BELOW the selection (text near top of screen): stacks
 *   Sel cleanly BELOW the native toolbar (`toolbar.bottom + 4dp`), or jumps ABOVE selection if cramped.
 * - When no native toolbar is present (e.g. Jetpack Compose handles): takes the cue from Android's
 *   default popup and prefers ABOVE the selection so both teardrop handles below stay 100% open,
 *   flipping cleanly BELOW selection+handles only when near the top of the screen.
 */
object PopupPositioner {

    private fun Int.safeClamp(minVal: Int, maxVal: Int): Int =
        if (minVal <= maxVal) this.coerceIn(minVal, maxVal) else minVal

    private fun unionBoxes(boxes: List<Box>): Box? {
        if (boxes.isEmpty()) return null
        var l = boxes.first().left
        var t = boxes.first().top
        var r = boxes.first().right
        var b = boxes.first().bottom
        for (i in 1 until boxes.size) {
            val cur = boxes[i]
            if (cur.left < l) l = cur.left
            if (cur.top < t) t = cur.top
            if (cur.right > r) r = cur.right
            if (cur.bottom > b) b = cur.bottom
        }
        return Box(l, t, r, b).takeIf { !it.isEmpty }
    }

    fun computeAnchorTarget(
        selectionBounds: Box?,
        toolbarBounds: Box?,
        viewport: Viewport,
        density: Float,
        selectionHandles: List<Box> = emptyList()
    ): AnchorTarget {
        fun dp(v: Int): Int = (v * density).toInt()
        val topSafe = viewport.topSafeInset
        val visBottom = viewport.visibleBottom
        val realW = viewport.screenWidth.coerceAtLeast(dp(240))
        val realH = viewport.screenHeight.coerceAtLeast(dp(360))

        // Build exact selection + teardrop handles exclusion zone ("DO NOT OVERLAP")
        val validHandles = selectionHandles.filter { h ->
            !h.isEmpty && h.top < visBottom && h.bottom > topSafe
        }
        val handlesUnion = unionBoxes(validHandles)

        val usableSelection = selectionBounds?.takeIf { s ->
            !s.isEmpty &&
                s.height <= (realH * 0.45f).toInt() &&
                s.top < visBottom &&
                s.bottom > topSafe
        }

        val avoidZone: Box? = when {
            usableSelection != null && handlesUnion != null -> {
                val u = unionBoxes(listOf(usableSelection, handlesUnion))!!
                Box(
                    left = u.left.coerceAtLeast(dp(8)),
                    top = (u.top - dp(6)).safeClamp(topSafe, visBottom),
                    right = u.right.coerceAtMost(realW - dp(8)).coerceAtLeast(u.left.coerceAtLeast(dp(8)) + dp(24)),
                    bottom = (u.bottom + dp(6)).safeClamp(topSafe, visBottom)
                ).takeIf { !it.isEmpty }
            }
            handlesUnion != null -> {
                // Handle tops sit directly under the selected text baseline; extend upward ~28dp for text line
                Box(
                    left = handlesUnion.left.coerceAtLeast(dp(8)),
                    top = (handlesUnion.top - dp(28)).safeClamp(topSafe, visBottom),
                    right = handlesUnion.right.coerceAtMost(realW - dp(8)).coerceAtLeast(handlesUnion.left.coerceAtLeast(dp(8)) + dp(24)),
                    bottom = (handlesUnion.bottom + dp(6)).safeClamp(topSafe, visBottom)
                ).takeIf { !it.isEmpty }
            }
            usableSelection != null -> {
                // Reserve ~38dp below the selected text line for Android's teardrop drag handles
                val clampedTop = (usableSelection.top - dp(8)).safeClamp(topSafe, (visBottom - dp(48)).coerceAtLeast(topSafe))
                val clampedBottom = (usableSelection.bottom + dp(38)).safeClamp(
                    clampedTop + dp(28),
                    visBottom.coerceAtLeast(clampedTop + dp(28))
                )
                val left = usableSelection.left.coerceAtLeast(dp(12))
                val right = usableSelection.right.coerceAtMost(realW - dp(12)).coerceAtLeast(left + dp(24))
                Box(left, clampedTop, right, clampedBottom)
            }
            else -> null
        }

        // Priority 1: Dock cleanly alongside Android's native floating toolbar on the non-selection side!
        if (toolbarBounds != null && !toolbarBounds.isEmpty &&
            toolbarBounds.top >= topSafe - dp(12) &&
            toolbarBounds.bottom <= visBottom + dp(12)
        ) {
            val left = toolbarBounds.left.coerceAtLeast(dp(8))
            val right = toolbarBounds.right.coerceAtMost(realW - dp(8)).coerceAtLeast(left + dp(24))
            val top = toolbarBounds.top.safeClamp(topSafe, (visBottom - dp(32)).coerceAtLeast(topSafe))
            val bottom = toolbarBounds.bottom.safeClamp(top + dp(28), visBottom)
            val tbBox = Box(left, top, right, bottom)

            val toolbarIsAbove = if (avoidZone != null) {
                when {
                    tbBox.bottom <= avoidZone.top + dp(24) -> true
                    tbBox.top >= avoidZone.bottom - dp(24) -> false
                    else -> tbBox.centerY <= avoidZone.centerY
                }
            } else {
                // Default Android FloatingToolbar placement is ABOVE the selected text
                true
            }
            return AnchorTarget(
                zone = tbBox,
                dockedToNativeToolbar = true,
                avoidZone = avoidZone,
                toolbarIsAboveSelection = toolbarIsAbove
            )
        }

        if (avoidZone != null) {
            return AnchorTarget(
                zone = avoidZone,
                dockedToNativeToolbar = false,
                avoidZone = avoidZone,
                toolbarIsAboveSelection = true
            )
        }

        // Clean fallback anchor when an app omits both selection and toolbar bounds
        val midY = (topSafe + (visBottom - topSafe) * 0.36f).toInt()
            .safeClamp(topSafe + dp(40), (visBottom - dp(88)).coerceAtLeast(topSafe + dp(40)))
        return AnchorTarget(
            zone = Box(dp(16), midY - dp(24), (realW - dp(16)).coerceAtLeast(dp(120)), midY + dp(32)),
            dockedToNativeToolbar = false,
            avoidZone = null,
            toolbarIsAboveSelection = true
        )
    }

    fun place(
        target: AnchorTarget,
        viewport: Viewport,
        popupWidth: Int,
        popupHeight: Int,
        density: Float,
        isDrawerOpen: Boolean
    ): PopupPlacement {
        fun dp(v: Int): Int = (v * density).toInt()
        val anchorZone = target.zone
        val avoid = target.avoidZone
        val topSafe = viewport.topSafeInset
        val visBottom = viewport.visibleBottom
        val realW = viewport.screenWidth.coerceAtLeast(dp(240))
        val marginH = dp(10)
        // Tight 4dp native attachment gap when stacked alongside Android's floating toolbar
        val gap = if (target.dockedToNativeToolbar) dp(4) else dp(10)

        val effectiveW = popupWidth.takeIf { it > dp(72) }
            ?: (realW - marginH * 2).coerceAtMost(dp(348))
        val effectiveH = popupHeight.takeIf { it > dp(28) }
            ?: if (isDrawerOpen) dp(260) else dp(48)

        val maxTop = (visBottom - effectiveH - dp(4)).coerceAtLeast(topSafe)

        fun overlapPx(yTop: Int, box: Box?): Int {
            if (box == null || box.isEmpty) return 0
            val oTop = maxOf(yTop, box.top)
            val oBot = minOf(yTop + effectiveH, box.bottom)
            return (oBot - oTop).coerceAtLeast(0)
        }

        fun fitsInViewport(yTop: Int): Boolean =
            yTop >= topSafe && (yTop + effectiveH) <= visBottom

        val x = (anchorZone.centerX - effectiveW / 2)
            .safeClamp(marginH, (realW - effectiveW - marginH).coerceAtLeast(marginH))

        val y: Int
        val placeAbove: Boolean
        val chosenSpace: Int

        if (target.dockedToNativeToolbar) {
            val aboveTbY = anchorZone.top - gap - effectiveH
            val aboveTbSpace = (anchorZone.top - gap) - topSafe
            val belowTbY = anchorZone.bottom + gap
            val belowTbSpace = visBottom - (anchorZone.bottom + gap)

            val belowAvoidY = avoid?.let { it.bottom + dp(8) }
            val belowAvoidSpace = avoid?.let { visBottom - (it.bottom + dp(8)) } ?: 0
            val aboveAvoidY = avoid?.let { it.top - dp(8) - effectiveH }
            val aboveAvoidSpace = avoid?.let { (it.top - dp(8)) - topSafe } ?: 0

            if (target.toolbarIsAboveSelection) {
                when {
                    // 1. Primary: stack directly ABOVE Android's toolbar (leaves selection + handles below 100% clear!)
                    fitsInViewport(aboveTbY) && overlapPx(aboveTbY, avoid) == 0 -> {
                        y = aboveTbY
                        placeAbove = true
                        chosenSpace = aboveTbSpace
                    }
                    // 2. Near top edge: jump cleanly BELOW the entire selection + teardrop handles!
                    belowAvoidY != null && fitsInViewport(belowAvoidY) && overlapPx(belowAvoidY, anchorZone) == 0 -> {
                        y = belowAvoidY
                        placeAbove = false
                        chosenSpace = belowAvoidSpace
                    }
                    // 3. No known selection bounds & cramped at top: fall back below toolbar
                    avoid == null && fitsInViewport(belowTbY) -> {
                        y = belowTbY
                        placeAbove = false
                        chosenSpace = belowTbSpace
                    }
                    // 4. Extreme cramp (giant selection / IME open): choose whichever edge has strictly less overlap
                    else -> {
                        val topY = topSafe
                        val botY = maxTop
                        val topCost = overlapPx(topY, avoid) * 2 + overlapPx(topY, anchorZone)
                        val botCost = overlapPx(botY, avoid) * 2 + overlapPx(botY, anchorZone)
                        if (topCost <= botCost) {
                            y = topY
                            placeAbove = true
                            chosenSpace = maxOf(aboveTbSpace, dp(120))
                        } else {
                            y = botY
                            placeAbove = false
                            chosenSpace = maxOf(belowAvoidSpace, belowTbSpace, dp(120))
                        }
                    }
                }
            } else {
                // Native toolbar was flipped BELOW selection+handles by Android -> stack Sel BELOW native toolbar!
                when {
                    // 1. Primary: stack directly BELOW Android's toolbar
                    fitsInViewport(belowTbY) && overlapPx(belowTbY, avoid) == 0 -> {
                        y = belowTbY
                        placeAbove = false
                        chosenSpace = belowTbSpace
                    }
                    // 2. Cramped by IME/bottom: jump cleanly ABOVE selection!
                    aboveAvoidY != null && fitsInViewport(aboveAvoidY) && overlapPx(aboveAvoidY, anchorZone) == 0 -> {
                        y = aboveAvoidY
                        placeAbove = true
                        chosenSpace = aboveAvoidSpace
                    }
                    // 3. No known selection bounds & cramped at bottom: flip above toolbar
                    avoid == null && fitsInViewport(aboveTbY) -> {
                        y = aboveTbY
                        placeAbove = true
                        chosenSpace = aboveTbSpace
                    }
                    // 4. Extreme cramp: minimize overlap with selection+handles
                    else -> {
                        val topY = topSafe
                        val botY = maxTop
                        val topCost = overlapPx(topY, avoid) * 2 + overlapPx(topY, anchorZone)
                        val botCost = overlapPx(botY, avoid) * 2 + overlapPx(botY, anchorZone)
                        if (botCost <= topCost) {
                            y = botY
                            placeAbove = false
                            chosenSpace = maxOf(belowTbSpace, dp(120))
                        } else {
                            y = topY
                            placeAbove = true
                            chosenSpace = maxOf(aboveAvoidSpace, aboveTbSpace, dp(120))
                        }
                    }
                }
            }
        } else {
            // No native toolbar: mirror Android's default FloatingToolbar by preferring ABOVE the selection
            // so both selected text and the teardrop handles underneath stay 100% touchable!
            val aboveY = anchorZone.top - gap - effectiveH
            val spaceAbove = (anchorZone.top - gap) - topSafe
            val belowY = anchorZone.bottom + gap
            val spaceBelow = visBottom - (anchorZone.bottom + gap)

            when {
                fitsInViewport(aboveY) -> {
                    y = aboveY
                    placeAbove = true
                    chosenSpace = spaceAbove
                }
                fitsInViewport(belowY) -> {
                    y = belowY
                    placeAbove = false
                    chosenSpace = spaceBelow
                }
                spaceAbove >= spaceBelow -> {
                    y = aboveY.safeClamp(topSafe, maxTop)
                    placeAbove = true
                    chosenSpace = maxOf(spaceAbove, dp(120))
                }
                else -> {
                    y = belowY.safeClamp(topSafe, maxTop)
                    placeAbove = false
                    chosenSpace = maxOf(spaceBelow, dp(120))
                }
            }
        }

        val maxDrawerH = (chosenSpace - dp(54)).safeClamp(dp(120), dp(310))
        return PopupPlacement(
            x = x,
            y = y,
            placedAbove = placeAbove,
            maxDrawerHeight = maxDrawerH,
            anchorZone = anchorZone
        )
    }

    fun clampDragged(
        targetX: Int,
        targetY: Int,
        popupWidth: Int,
        popupHeight: Int,
        viewport: Viewport,
        density: Float
    ): Pair<Int, Int> {
        fun dp(v: Int): Int = (v * density).toInt()
        val margin = dp(6)
        val maxX = (viewport.screenWidth - popupWidth - margin).coerceAtLeast(margin)
        val maxY = (viewport.visibleBottom - popupHeight - margin).coerceAtLeast(viewport.topSafeInset)
        return targetX.safeClamp(margin, maxX) to targetY.safeClamp(viewport.topSafeInset, maxY)
    }
}
