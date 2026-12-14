package io.github.selclip.core

import kotlin.math.abs

/**
 * Classification of an Android window by screen geometry so toolbar & handle detection
 * works reliably across split-screen, large font scales, and 2-row OEM floating toolbars.
 */
enum class WindowRole {
    SYSTEM_BAR,
    FLOATING_CANDIDATE,
    FULL_OR_LARGE
}

/**
 * Pure JVM float rect for character bounding boxes (mirrors Android's RectF without android.* deps).
 */
data class CharBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

/**
 * Slicing mode for mapping selection handle tip coordinates onto a text node's character boxes.
 */
enum class SliceMode {
    FULL_SPAN,
    FROM_START_TO_END_OF_TEXT,
    FROM_BEGINNING_TO_END_TIP
}

/**
 * Computed tip coordinates and bounding envelope for a pair of selection teardrop handles.
 */
data class HandleTips(
    val startHandle: Box,
    val endHandle: Box,
    val startTipX: Int,
    val startTipY: Int,
    val endTipX: Int,
    val endTipY: Int,
    val minHandleX: Int,
    val maxHandleX: Int,
    val minTipY: Int,
    val maxTipY: Int
)

/**
 * Lightweight text-node geometry descriptor used by pure multi-node selection matching.
 */
data class TextNodeCandidate(
    val index: Int,
    val text: String,
    val bounds: Box
)

/**
 * Pure, deterministic selection-detection geometry engine (zero Android framework dependencies).
 *
 * Centralizes:
 * - Window role classification (status/nav bar vs. floating toolbar/handle vs. full app window)
 * - 1-row and 2-row OEM toolbar bounding union + icon-only toolbar recognition when handles exist
 * - Teardrop handle tip computation & signature quantization
 * - Single-node and multi-paragraph handle-to-node matching and character-box text slicing
 */
object DetectionGeometry {

    private val toolbarContainerIdTokens = listOf(
        "floating_popup_container",
        "floating_toolbar_popup_container",
        "floating_toolbar_container",
        "floating_toolbar_main_panel",
        "text_selection_popup",
        "action_mode_floating"
    )

    private fun dp(v: Int, density: Float): Int = (v * density).toInt()

    /**
     * Recognizes AOSP / Android 17 / Chromium / OEM `LocalFloatingToolbarPopup` container IDs
     * (e.g. `android:id/floating_popup_container`) where the OS may not expose inner button text
     * nodes to Accessibility services.
     */
    fun isToolbarContainerId(viewIdResourceName: String): Boolean {
        if (viewIdResourceName.isEmpty()) return false
        val lower = viewIdResourceName.lowercase()
        return toolbarContainerIdTokens.any { it in lower }
    }

    /**
     * Validates and returns the toolbar bounding box for a matched floating-toolbar container ID.
     */
    fun matchToolbarContainerBounds(
        nodeBounds: Box,
        windowBounds: Box,
        screenW: Int,
        topInset: Int,
        visBottom: Int,
        density: Float
    ): Box? {
        val candidate = when {
            !windowBounds.isEmpty &&
                windowBounds.width in dp(72, density)..(screenW * 0.99f).toInt() &&
                windowBounds.height in dp(24, density)..dp(180, density) -> windowBounds
            !nodeBounds.isEmpty &&
                nodeBounds.width in dp(72, density)..(screenW * 0.99f).toInt() &&
                nodeBounds.height in dp(24, density)..dp(160, density) -> nodeBounds
            else -> return null
        }
        if (candidate.bottom < topInset - dp(16, density) || candidate.top > visBottom + dp(16, density)) {
            return null
        }
        return candidate
    }

    fun classifyWindow(
        bounds: Box,
        screenW: Int,
        screenH: Int,
        density: Float
    ): WindowRole {
        if (bounds.isEmpty) return WindowRole.FULL_OR_LARGE
        val isFullWidth = bounds.width >= (screenW * 0.96f).toInt()
        val isStatusBar = isFullWidth && bounds.top <= dp(8, density) && bounds.height <= dp(72, density)
        val isNavBar = isFullWidth && bounds.bottom >= screenH - dp(8, density) && bounds.height <= dp(96, density)
        if (isStatusBar || isNavBar) return WindowRole.SYSTEM_BAR

        val maxFloatingH = minOf(dp(240, density), (screenH * 0.35f).toInt().coerceAtLeast(dp(140, density)))
        val isCompactFullWidthBar = bounds.height in dp(24, density)..dp(148, density) &&
            bounds.top > dp(8, density) &&
            bounds.bottom < screenH - dp(8, density)
        val isNarrowFloating = bounds.height in dp(14, density)..maxFloatingH &&
            bounds.width < (screenW * 0.97f).toInt()

        return if (isNarrowFloating || isCompactFullWidthBar) {
            WindowRole.FLOATING_CANDIDATE
        } else {
            WindowRole.FULL_OR_LARGE
        }
    }

    /**
     * Unions plausible toolbar button rectangles (supporting both 1-row AOSP and 2-row OEM
     * expanded floating toolbars) while rejecting vertical lists or unrelated tall containers.
     */
    fun unionToolbarButtons(buttons: List<Box>, density: Float): Box? {
        if (buttons.isEmpty()) return null
        val anchor = buttons.first()
        var left = anchor.left
        var top = anchor.top
        var right = anchor.right
        var bottom = anchor.bottom
        val rowTol = dp(64, density)

        for (i in 1 until buttons.size) {
            val other = buttons[i]
            if (abs(other.centerY - anchor.centerY) <= rowTol) {
                if (other.left < left) left = other.left
                if (other.top < top) top = other.top
                if (other.right > right) right = other.right
                if (other.bottom > bottom) bottom = other.bottom
            }
        }
        val result = Box(left, top, right, bottom)
        return if (result.height > dp(148, density) || result.isEmpty) null else result
    }

    /**
     * Recognizes a non-English or icon-only floating selection toolbar ONLY when >= 2 selection
     * handles from the same app are simultaneously visible on screen (preventing false positives).
     */
    fun matchIconOnlyToolbar(
        clickableButtons: List<Box>,
        windowBounds: Box,
        handles: List<Box>,
        screenW: Int,
        density: Float
    ): Box? {
        if (handles.size < 2 || clickableButtons.size < 2) return null
        // Never treat one of the tiny teardrop handles itself as a toolbar
        if (windowBounds.width <= dp(64, density) && windowBounds.height <= dp(64, density)) return null
        if (handles.any { h ->
                abs(h.left - windowBounds.left) <= dp(6, density) &&
                    abs(h.top - windowBounds.top) <= dp(6, density) &&
                    abs(h.width - windowBounds.width) <= dp(8, density)
            }
        ) return null

        val union = unionToolbarButtons(clickableButtons, density) ?: return null
        val finalBox = if (windowBounds.height in dp(28, density)..dp(148, density) &&
            windowBounds.width in dp(72, density)..(screenW * 0.99f).toInt()
        ) {
            windowBounds
        } else {
            union
        }
        if (finalBox.width < dp(72, density) || finalBox.height !in dp(24, density)..dp(148, density)) {
            return null
        }
        // Require buttons to span horizontally (not a narrow vertical menu)
        return if (finalBox.width >= finalBox.height) finalBox else null
    }

    fun sortHandlesReadingOrder(handles: List<Box>, density: Float): List<Box> {
        val band = dp(16, density).coerceAtLeast(1)
        return handles.sortedWith(compareBy<Box> { it.top / band }.thenBy { it.left })
    }

    fun computeHandleSignature(pkg: String, handles: List<Box>, density: Float): String {
        if (handles.size < 2) return ""
        val sorted = sortHandlesReadingOrder(handles, density)
        val q = dp(12, density).coerceAtLeast(16)
        val first = sorted.first()
        val last = sorted.last()
        return "h_${pkg}_${first.left / q}_${first.top / q}_${last.left / q}_${last.top / q}"
    }

    fun computeHandleTips(handles: List<Box>, density: Float): HandleTips? {
        if (handles.size < 2) return null
        val sorted = sortHandlesReadingOrder(handles, density)
        val startHandle = sorted.first()
        val endHandle = sorted.last()

        val minSep = dp(6, density)
        if (abs(startHandle.centerX - endHandle.centerX) < minSep &&
            abs(startHandle.centerY - endHandle.centerY) < minSep
        ) {
            return null
        }

        // Teardrop tips sit just above the top edge of each handle window:
        // start handle leans left (tip near right edge), end handle leans right (tip near left edge).
        val tipLift = dp(6, density)
        val startTipX = startHandle.right
        val startTipY = startHandle.top - tipLift
        val endTipX = endHandle.left
        val endTipY = endHandle.top - tipLift

        return HandleTips(
            startHandle = startHandle,
            endHandle = endHandle,
            startTipX = startTipX,
            startTipY = startTipY,
            endTipX = endTipX,
            endTipY = endTipY,
            minHandleX = minOf(startTipX, endTipX, startHandle.left, endHandle.left),
            maxHandleX = maxOf(startTipX, endTipX, startHandle.right, endHandle.right),
            minTipY = minOf(startTipY, endTipY),
            maxTipY = maxOf(startTipY, endTipY)
        )
    }

    /**
     * Selects the exact leaf text node(s) spanned by [tips]:
     * - Drops parent container nodes that strictly enclose smaller matched leaf text nodes.
     * - If a single node vertically contains both start and end tips, returns just that best leaf.
     * - If tips span across multiple stacked paragraphs/messages, returns the ordered span of
     *   leaf nodes from start tip through end tip (capped at 12 nodes).
     */
    fun selectNodesForHandles(
        candidates: List<TextNodeCandidate>,
        tips: HandleTips,
        density: Float
    ): List<TextNodeCandidate> {
        if (candidates.isEmpty()) return emptyList()

        // Remove ancestor containers that strictly wrap another matched text candidate
        val leaves = candidates.filter { a ->
            candidates.none { b ->
                b.index != a.index &&
                    b.bounds.left >= a.bounds.left - 2 &&
                    b.bounds.top >= a.bounds.top - 2 &&
                    b.bounds.right <= a.bounds.right + 2 &&
                    b.bounds.bottom <= a.bounds.bottom + 2 &&
                    (b.bounds.width.toLong() * b.bounds.height) < (a.bounds.width.toLong() * a.bounds.height)
            }
        }.ifEmpty { candidates }

        val topPad = dp(12, density)
        val bottomPad = dp(20, density)

        fun containsTipY(b: Box, y: Int): Boolean =
            y in (b.top - topPad)..(b.bottom + bottomPad)

        fun distToPoint(b: Box, x: Int, y: Int): Int {
            val dy = when {
                y in b.top..b.bottom -> 0
                else -> minOf(abs(b.top - y), abs(b.bottom - y))
            }
            val dx = when {
                x in b.left..b.right -> 0
                else -> minOf(abs(b.left - x), abs(b.right - x))
            }
            return dy * 3 + dx
        }

        // Case 1: Single text node covers both start and end handle tips (most common)
        val singleNodeMatches = leaves.filter { c ->
            containsTipY(c.bounds, tips.startTipY) && containsTipY(c.bounds, tips.endTipY)
        }
        if (singleNodeMatches.isNotEmpty()) {
            val best = singleNodeMatches.minWith(
                compareBy<TextNodeCandidate> { c ->
                    distToPoint(c.bounds, tips.startTipX, tips.startTipY) +
                        distToPoint(c.bounds, tips.endTipX, tips.endTipY)
                }.thenBy { c -> c.bounds.width.toLong() * c.bounds.height }
            )
            return listOf(best)
        }

        // Case 2: Multi-node span (handles placed across 2+ paragraphs or adjacent text nodes)
        val rowBand = dp(12, density).coerceAtLeast(1)
        val ordered = leaves.sortedWith(
            compareBy<TextNodeCandidate> { it.bounds.top / rowBand }.thenBy { it.bounds.left }
        )
        if (ordered.size == 1) return ordered

        val startNode = ordered.minBy { c -> distToPoint(c.bounds, tips.startTipX, tips.startTipY) }
        val endNode = ordered.minBy { c -> distToPoint(c.bounds, tips.endTipX, tips.endTipY) }
        val iStart = ordered.indexOfFirst { it.index == startNode.index }
        val iEnd = ordered.indexOfFirst { it.index == endNode.index }
        if (iStart < 0 || iEnd < 0) return listOf(ordered.first())

        val lo = minOf(iStart, iEnd)
        val hi = maxOf(iStart, iEnd)
        return ordered.subList(lo, hi + 1).take(12)
    }

    /**
     * Maps handle tip coordinates onto per-character bounding boxes and returns the exact
     * highlighted substring according to [mode].
     */
    fun sliceTextByCharBoxes(
        raw: String,
        charBoxes: List<CharBox?>,
        startTipX: Int,
        startTipY: Int,
        endTipX: Int,
        endTipY: Int,
        maxDistPx: Float,
        mode: SliceMode = SliceMode.FULL_SPAN
    ): String? {
        if (raw.isEmpty() || charBoxes.isEmpty()) return null
        val limit = minOf(raw.length, charBoxes.size)
        if (limit == 0) return null

        var bestStartIdx = -1
        var bestStartDist = Float.MAX_VALUE
        var bestEndIdx = -1
        var bestEndDist = Float.MAX_VALUE

        for (i in 0 until limit) {
            val r = charBoxes[i] ?: continue
            if (r.isEmpty) continue

            if (mode == SliceMode.FULL_SPAN || mode == SliceMode.FROM_START_TO_END_OF_TEXT) {
                val dyS = abs(r.bottom - startTipY) * 2.2f
                val dxS = abs(r.left - startTipX)
                val dS = dxS + dyS
                if (dS < bestStartDist) {
                    bestStartDist = dS
                    bestStartIdx = i
                }
            }

            if (mode == SliceMode.FULL_SPAN || mode == SliceMode.FROM_BEGINNING_TO_END_TIP) {
                val dyE = abs(r.bottom - endTipY) * 2.2f
                val dxE = abs(r.right - endTipX)
                val dE = dxE + dyE
                if (dE < bestEndDist) {
                    bestEndDist = dE
                    bestEndIdx = i
                }
            }
        }

        return when (mode) {
            SliceMode.FULL_SPAN -> {
                if (bestStartIdx < 0 || bestEndIdx < 0) return null
                if (bestStartDist > maxDistPx || bestEndDist > maxDistPx) return null
                val s = minOf(bestStartIdx, bestEndIdx).coerceIn(0, raw.length - 1)
                val e = (maxOf(bestStartIdx, bestEndIdx) + 1).coerceIn(s + 1, raw.length)
                raw.substring(s, e).trim().takeIf { it.isNotEmpty() }
            }
            SliceMode.FROM_START_TO_END_OF_TEXT -> {
                if (bestStartIdx < 0 || bestStartDist > maxDistPx) return null
                val s = bestStartIdx.coerceIn(0, raw.length - 1)
                raw.substring(s).trim().takeIf { it.isNotEmpty() }
            }
            SliceMode.FROM_BEGINNING_TO_END_TIP -> {
                if (bestEndIdx < 0 || bestEndDist > maxDistPx) return null
                val e = (bestEndIdx + 1).coerceIn(1, raw.length)
                raw.substring(0, e).trim().takeIf { it.isNotEmpty() }
            }
        }
    }

    /**
     * Merges ordered text slices from multi-node selections into one clean string.
     */
    fun mergeSpanSlices(parts: List<String>): String =
        parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}
