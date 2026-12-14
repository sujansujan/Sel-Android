package io.github.selclip.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.selclip.SelAccessibilityService
import io.github.selclip.core.ContextActionResolver
import io.github.selclip.core.TextTransforms
import io.github.selclip.data.BuiltInRegistry
import io.github.selclip.data.FaviconRepository
import io.github.selclip.data.PopAction
import io.github.selclip.data.PrefsStore
import io.github.selclip.data.RulesRepository
import io.github.selclip.overlay.ActionIconFactory

/**
 * Tab 2 (Actions):
 * 1. Popup Bar Layout (choose exact left-to-right position of Smart Context, Search, YouTube & pinned items!).
 * 2. Default Search Engine picker (with live favicons).
 * 3. Custom Search Portals (auto-fetching favicons on creation).
 * 4. All Actions (choose ★ Bar vs Overflow Menu vs Off, drag ⋮⋮ to reorder overflow menu).
 */
class ActionsTab(private val activity: Activity) {

    private lateinit var barOrderContainer: LinearLayout
    private lateinit var defaultSearchContainer: LinearLayout
    private lateinit var customListContainer: LinearLayout
    private lateinit var builtInListContainer: LinearLayout
    private lateinit var rawRulesInput: EditText

    fun buildView(): View {
        val p = UiKit.pal(activity)
        val dp = { v: Int -> UiKit.dp(activity, v) }
        val rulesFile = RulesRepository.ensureRulesFile(activity)

        val existingUrls = PrefsStore.loadWebSearchTools(activity).mapNotNull { it.customTarget } + "https://www.youtube.com"
        FaviconRepository.prefetchAll(activity, existingUrls)

        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL

            // 1. Popup Bar Left-to-Right Order
            addView(UiKit.sectionTitle(activity, "Popup Bar Order (Left → Right)"))
            addView(
                UiKit.text(
                    activity,
                    "Choose exact placement of items on the popup bar. Tap ↑ / ↓ to move any slot.",
                    12.5f,
                    p.fgMutedInt
                ).apply { setPadding(dp(2), 0, dp(2), dp(8)) }
            )
            barOrderContainer = UiKit.card(activity, padH = 10, padV = 6)
            addView(barOrderContainer)

            // 2. Default Search Engine Picker
            addView(UiKit.sectionTitle(activity, "Default Search Engine"))
            addView(
                UiKit.text(
                    activity,
                    "Tap to search immediately; long-press Search on the bar to switch engines.",
                    12.5f,
                    p.fgMutedInt
                ).apply { setPadding(dp(2), 0, dp(2), dp(8)) }
            )
            defaultSearchContainer = UiKit.card(activity, padH = 10, padV = 10)
            addView(defaultSearchContainer)

            // 3. Direct-to-App Actions + Custom Search & URI Portals
            addView(UiKit.sectionTitle(activity, "Direct-to-App & Custom Portals"))
            addView(
                UiKit.text(
                    activity,
                    "Send highlighted text straight to an app (skipping Android's Share Sheet) or add web/URI links like spotify:search:{text}.",
                    12.5f,
                    p.fgMutedInt
                ).apply { setPadding(dp(2), 0, dp(2), dp(8)) }
            )
            addView(
                UiKit.fullButton(activity, "+ Add Direct-to-App Action (Skip Share Sheet)", p.accentSuccessInt, filled = true) {
                    showDirectAppPicker()
                }.apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(8)
                }
            )
            val presetRow1 = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val presetRow2 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(6))
            }
            BuiltInRegistry.quickSearchPresets.forEachIndexed { idx, preset ->
                val targetRow = if (idx < 3) presetRow1 else presetRow2
                targetRow.addView(UiKit.equalPill(activity, preset.buttonLabel, p.accentInfoInt) {
                    val added = RulesRepository.appendRule(activity, preset.glyph, preset.ruleName, preset.url)
                    FaviconRepository.getOrFetch(activity, preset.url) { refresh() }
                    refresh()
                    Toast.makeText(
                        activity,
                        if (added) "Added ${preset.ruleName.substringAfter("/")} (fetching icon…)" else "Already added",
                        Toast.LENGTH_SHORT
                    ).show()
                })
            }
            addView(presetRow1)
            addView(presetRow2)

            val addCard = UiKit.card(activity)
            val nameIn = UiKit.inputField(activity, "Name (e.g. Kagi, Spotify, Maps)")
            val urlIn = UiKit.inputField(activity, "https://kagi.com/search?q={text} or spotify:search:{text}").apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            addCard.addView(nameIn)
            addCard.addView(urlIn)
            addCard.addView(UiKit.fullButton(activity, "Add Portal / URI Action", p.accentPrimaryInt, filled = true) {
                val name = nameIn.text.toString().trim().uppercase()
                var url = urlIn.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) {
                    Toast.makeText(activity, "Enter both name and URL/URI", Toast.LENGTH_SHORT).show()
                    return@fullButton
                }
                val isDirectApp = TextTransforms.extractAppPackageTarget(url) != null
                val isCustomUri = TextTransforms.isLaunchableUriTarget(url)
                if (!isDirectApp && !isCustomUri && !url.startsWith("s/")) {
                    url = "https://$url"
                }
                val isHttp = url.startsWith("http://", true) || url.startsWith("https://", true)
                if (isHttp && !url.contains("{text}")) {
                    url = if (url.contains("?")) "$url&q={text}" else "$url?q={text}"
                }
                val label = when {
                    name.contains("/") -> name
                    isHttp -> "SEARCH/$name"
                    else -> name
                }
                val glyph = RulesRepository.inferShortCode("", label, url)
                RulesRepository.appendRule(activity, glyph, label, url)
                if (isHttp) FaviconRepository.getOrFetch(activity, url) { refresh() }
                nameIn.setText("")
                urlIn.setText("")
                refresh()
                Toast.makeText(
                    activity,
                    if (isHttp) "Added $name (fetching favicon…)" else "Added $name",
                    Toast.LENGTH_SHORT
                ).show()
            })
            addView(addCard)

            customListContainer = UiKit.card(activity, padH = 12, padV = 8).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            addView(customListContainer)

            val rawBox = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(0, dp(6), 0, 0)
            }
            rawRulesInput = UiKit.inputField(activity, "CODE | LABEL | TARGET", singleLine = false, mono = true).apply {
                minLines = 5
                setText(rulesFile.readText())
            }
            rawBox.addView(rawRulesInput)
            rawBox.addView(UiKit.fullButton(activity, "Save rules.txt", p.accentSuccessInt) {
                RulesRepository.writeRawRules(activity, rawRulesInput.text.toString())
                FaviconRepository.prefetchAll(activity, PrefsStore.loadWebSearchTools(activity).mapNotNull { it.customTarget })
                refresh()
                Toast.makeText(activity, "Saved rules.txt", Toast.LENGTH_SHORT).show()
            })

            lateinit var rawToggle: TextView
            rawToggle = UiKit.text(activity, "Advanced: Edit rules.txt ▾", 12.5f, p.fgMutedInt, bold = true).apply {
                setPadding(dp(4), dp(12), dp(4), dp(4))
                setOnClickListener {
                    val show = rawBox.visibility != View.VISIBLE
                    if (show) rawRulesInput.setText(RulesRepository.ensureRulesFile(activity).readText())
                    rawBox.visibility = if (show) View.VISIBLE else View.GONE
                    rawToggle.text = if (show) "Advanced: Edit rules.txt ▴" else "Advanced: Edit rules.txt ▾"
                }
            }
            addView(rawToggle)
            addView(rawBox)

            // 4. All Actions: Pin to Bar (★) or Overflow Menu (⋮), drag ⋮⋮ to order overflow menu
            addView(UiKit.sectionTitle(activity, "All Actions (★ Pin to Bar · ⋮⋮ Menu Order)"))
            addView(
                UiKit.text(
                    activity,
                    "Star ★ any action to place it on the main bar (then reorder it in Popup Bar Order above).",
                    12.5f,
                    p.fgMutedInt
                ).apply { setPadding(dp(2), 0, dp(2), dp(8)) }
            )
            builtInListContainer = UiKit.card(activity, padH = 10, padV = 6)
            addView(builtInListContainer)
        }
    }

    fun refresh() {
        if (!::barOrderContainer.isInitialized) return
        val p = UiKit.pal(activity)
        val dp = { v: Int -> UiKit.dp(activity, v) }
        val iconPx = dp(18)

        // 1. Refresh Popup Bar Order
        barOrderContainer.removeAllViews()
        val barSlots = PrefsStore.getBarSlotOrder(activity)
        val pinnedMap = PrefsStore.getPinnedToolSpecs(activity).associateBy { it.id }
        val defaultEng = PrefsStore.resolveDefaultSearchEngine(activity)

        barSlots.forEachIndexed { idx, slotId ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                setPadding(dp(4), dp(4), dp(2), dp(4))
            }

            val (slotTitle, slotIcon) = when (slotId) {
                ContextActionResolver.SLOT_CONTEXT -> {
                    "Smart Context (Call, Define, Open…)" to ActionIconFactory.createForAction(
                        activity, PopAction("clean_text", "Smart"), p.accentPrimaryInt, iconPx
                    )
                }
                ContextActionResolver.SLOT_DEFAULT_SEARCH -> {
                    "Search (${defaultEng.label})" to ActionIconFactory.createFaviconOrBadge(
                        activity, defaultEng.customTarget, defaultEng.glyph, p.fgPrimaryInt, iconPx
                    ) { refresh() }
                }
                ContextActionResolver.SLOT_YOUTUBE -> {
                    "YouTube" to ActionIconFactory.createFaviconOrBadge(
                        activity, "https://www.youtube.com", "YT", p.fgPrimaryInt, iconPx
                    ) { refresh() }
                }
                else -> {
                    val tool = pinnedMap[slotId]
                    val title = tool?.label ?: slotId
                    val icon = if (tool != null) {
                        ActionIconFactory.createForTool(activity, tool, p.fgPrimaryInt, iconPx) { refresh() }
                    } else {
                        ActionIconFactory.createForAction(activity, PopAction(slotId, title), p.fgPrimaryInt, iconPx)
                    }
                    "★ $title" to icon
                }
            }

            row.addView(UiKit.text(activity, "${idx + 1}.", 12f, p.fgMutedInt, bold = true).apply {
                minWidth = dp(22)
            })
            row.addView(ImageView(activity).apply {
                setImageDrawable(slotIcon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(iconPx, iconPx).apply { marginEnd = dp(8) }
            })
            row.addView(UiKit.text(activity, slotTitle, 13f, p.fgPrimaryInt, bold = slotId == ContextActionResolver.SLOT_CONTEXT).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })

            row.addView(UiKit.text(activity, "↑", 15f, if (idx > 0) p.accentPrimaryInt else p.dividerInt, bold = true).apply {
                minWidth = dp(36)
                minimumHeight = dp(38)
                gravity = Gravity.CENTER
                isEnabled = idx > 0
                setOnClickListener {
                    PrefsStore.moveBarSlot(activity, slotId, -1)
                    refresh()
                    SelAccessibilityService.instance?.refreshThemeIfVisible()
                }
            })
            row.addView(UiKit.text(activity, "↓", 15f, if (idx < barSlots.lastIndex) p.accentPrimaryInt else p.dividerInt, bold = true).apply {
                minWidth = dp(36)
                minimumHeight = dp(38)
                gravity = Gravity.CENTER
                isEnabled = idx < barSlots.lastIndex
                setOnClickListener {
                    PrefsStore.moveBarSlot(activity, slotId, +1)
                    refresh()
                    SelAccessibilityService.instance?.refreshThemeIfVisible()
                }
            })
            barOrderContainer.addView(row)
        }

        // 2. Default Search Engine Grid (with favicons!)
        defaultSearchContainer.removeAllViews()
        val engines = PrefsStore.loadWebSearchTools(activity)
        val defaultId = defaultEng.id
        var idx = 0
        while (idx < engines.size) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (col in 0 until 2) {
                val eng = engines.getOrNull(idx + col) ?: continue
                val selected = eng.id == defaultId
                val pill = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(42)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = StateListDrawable().apply {
                        addState(
                            intArrayOf(android.R.attr.state_pressed),
                            GradientDrawable().apply {
                                setColor(p.bgPressedInt)
                                cornerRadius = UiKit.dpF(activity, 10f)
                            }
                        )
                        addState(
                            intArrayOf(),
                            GradientDrawable().apply {
                                setColor(if (selected) p.accentPrimaryInt else p.bgSurfaceInt)
                                setStroke(dp(1), if (selected) p.accentPrimaryInt else p.borderInt)
                                cornerRadius = UiKit.dpF(activity, 10f)
                            }
                        )
                    }
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        topMargin = dp(3)
                        bottomMargin = dp(3)
                        marginStart = dp(3)
                        marginEnd = dp(3)
                    }
                    setOnClickListener {
                        PrefsStore.setDefaultSearchEngineId(activity, eng.id)
                        refresh()
                        SelAccessibilityService.instance?.refreshThemeIfVisible()
                        Toast.makeText(activity, "Default search: ${eng.label}", Toast.LENGTH_SHORT).show()
                    }
                }
                val icon = ActionIconFactory.createFaviconOrBadge(
                    context = activity,
                    urlTemplate = eng.customTarget,
                    fallbackText = eng.glyph,
                    tintColor = if (selected) p.onAccentInt else p.fgMutedInt,
                    sizePx = iconPx,
                    onFaviconLoaded = { refresh() }
                )
                pill.addView(ImageView(activity).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(iconPx, iconPx).apply { marginEnd = dp(6) }
                })
                pill.addView(
                    UiKit.text(activity, eng.label, 12.5f, if (selected) p.onAccentInt else p.fgPrimaryInt, bold = true).apply {
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                    }
                )
                row.addView(pill)
            }
            defaultSearchContainer.addView(row)
            idx += 2
        }

        // 3. Custom Rules (Direct-to-App, Search Portals, Custom URI Schemes)
        customListContainer.removeAllViews()
        val entries = RulesRepository.getEntries(activity)
        val pinnableByTarget = (PrefsStore.loadWebSearchTools(activity) +
            RulesRepository.parseSnapshot(activity).topLevelCustomTools)
            .associateBy { it.customTarget }
        if (entries.isEmpty()) {
            customListContainer.addView(UiKit.text(activity, "No custom actions yet.", 12.5f, p.fgMutedInt))
        } else {
            entries.forEach { entry ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(44)
                    setPadding(dp(2), dp(4), dp(2), dp(4))
                }
                val appPkg = TextTransforms.extractAppPackageTarget(entry.target)
                val rowIcon = when {
                    appPkg != null -> ActionIconFactory.createForAppPackage(
                        context = activity,
                        packageName = appPkg,
                        fallbackLabel = entry.glyph,
                        tintColor = p.fgMutedInt,
                        sizePx = iconPx
                    )
                    entry.target.startsWith("http://", true) || entry.target.startsWith("https://", true) -> {
                        ActionIconFactory.createFaviconOrBadge(
                            context = activity,
                            urlTemplate = entry.target,
                            fallbackText = entry.glyph,
                            tintColor = p.fgMutedInt,
                            sizePx = iconPx,
                            onFaviconLoaded = { refresh() }
                        )
                    }
                    else -> ActionIconFactory.createForAction(
                        context = activity,
                        action = PopAction("open_url", entry.glyph),
                        tintColor = p.fgMutedInt,
                        sizePx = iconPx
                    )
                }
                row.addView(ImageView(activity).apply {
                    setImageDrawable(rowIcon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(iconPx, iconPx).apply { marginEnd = dp(8) }
                })
                row.addView(UiKit.text(activity, entry.rawLabel, 13f, p.fgPrimaryInt).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                val matchedTool = pinnableByTarget[entry.target]
                if (matchedTool != null) {
                    val pinned = PrefsStore.isToolPinned(activity, matchedTool.id)
                    row.addView(UiKit.text(activity, if (pinned) "★" else "☆", 16f, if (pinned) p.accentPrimaryInt else p.fgMutedInt, bold = true).apply {
                        minWidth = dp(40)
                        minimumHeight = dp(40)
                        gravity = Gravity.CENTER
                        setOnClickListener {
                            val nowPinned = PrefsStore.toggleToolPinned(activity, matchedTool.id)
                            refresh()
                            Toast.makeText(
                                activity,
                                if (nowPinned) "Pinned ${matchedTool.label} to bar" else "Unpinned ${matchedTool.label}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    })
                }
                row.addView(UiKit.text(activity, "×", 17f, p.dangerInt, bold = true).apply {
                    minWidth = dp(38)
                    minimumHeight = dp(40)
                    gravity = Gravity.CENTER
                    setOnClickListener {
                        RulesRepository.deleteRuleAtLine(activity, entry.lineIndex)
                        refresh()
                    }
                })
                customListContainer.addView(row)
            }
        }

        // 4. Built-in & Top-Level Tools
        builtInListContainer.removeAllViews()
        PrefsStore.getManualOrderedTools(activity).forEach { tool ->
            val hidden = PrefsStore.isToolHidden(activity, tool.id)
            val alwaysOnBar = tool.id == "web_search_folder" || tool.id == "youtube_folder"
            val pinned = PrefsStore.isToolPinned(activity, tool.id)

            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(46)
                setPadding(dp(2), dp(4), dp(2), dp(4))
                tag = tool.id
            }

            val handle = UiKit.text(activity, "⋮⋮", 14f, p.fgMutedInt, bold = true).apply {
                minWidth = dp(32)
                minimumHeight = dp(40)
                gravity = Gravity.CENTER
            }
            val toolIcon = ActionIconFactory.createForTool(
                context = activity,
                tool = tool,
                tintColor = if (hidden) p.fgMutedInt else p.fgPrimaryInt,
                sizePx = iconPx,
                onFaviconLoaded = { refresh() }
            )
            val iconView = ImageView(activity).apply {
                setImageDrawable(toolIcon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(iconPx, iconPx).apply { marginEnd = dp(10) }
            }
            val title = UiKit.text(activity, tool.label, 13.5f, if (hidden) p.fgMutedInt else p.fgPrimaryInt).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            row.addView(handle)
            row.addView(iconView)
            row.addView(title)

            if (alwaysOnBar) {
                row.addView(UiKit.text(activity, "Bar", 11.5f, p.accentInfoInt, bold = true).apply {
                    setPadding(dp(6), dp(4), dp(8), dp(4))
                })
            } else {
                row.addView(UiKit.text(activity, if (pinned) "★" else "☆", 16f, if (pinned) p.accentPrimaryInt else p.fgMutedInt, bold = true).apply {
                    minWidth = dp(40)
                    minimumHeight = dp(40)
                    gravity = Gravity.CENTER
                    setOnClickListener {
                        val nowPinned = PrefsStore.toggleToolPinned(activity, tool.id)
                        if (nowPinned && hidden) PrefsStore.setToolHidden(activity, tool.id, false)
                        refresh()
                        Toast.makeText(
                            activity,
                            if (nowPinned) "Pinned ${tool.label} to bar" else "Unpinned ${tool.label}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                })
            }

            row.addView(UiKit.text(activity, if (hidden) "Off" else "On", 12.5f, if (hidden) p.fgMutedInt else p.accentSuccessInt, bold = true).apply {
                minWidth = dp(42)
                minimumHeight = dp(40)
                gravity = Gravity.CENTER
                setOnClickListener {
                    PrefsStore.setToolHidden(activity, tool.id, !hidden)
                    refresh()
                }
            })

            PrefsStore.attachDragHandle(handle, row, builtInListContainer) { refresh() }
            builtInListContainer.addView(row)
        }
    }

    private fun showDirectAppPicker() {
        val p = UiKit.pal(activity)
        val dp = { v: Int -> UiKit.dp(activity, v) }
        val pm = activity.packageManager
        val sendIntent = Intent(Intent.ACTION_SEND).apply { type = "text/plain" }
        val apps = runCatching { pm.queryIntentActivities(sendIntent, 0) }.getOrNull().orEmpty()
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == activity.packageName) return@mapNotNull null
                val appLabel = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().trim()
                }.getOrElse {
                    runCatching { info.loadLabel(pm).toString().trim() }.getOrDefault(pkg)
                }
                appLabel.ifEmpty { pkg } to pkg
            }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }

        val dialogRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bgPrimaryInt)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        dialogRoot.addView(UiKit.text(activity, "Direct Send to App (Skip Share Sheet)", 15f, p.fgPrimaryInt, bold = true).apply {
            setPadding(0, 0, 0, dp(4))
        })
        dialogRoot.addView(UiKit.text(activity, "Pick an app to add as a 1-tap action and pin to the bar.", 12f, p.fgMutedInt).apply {
            setPadding(0, 0, 0, dp(8))
        })

        val filterBox = UiKit.inputField(activity, "Search apps (Keep, Obsidian, Telegram…)")
        dialogRoot.addView(filterBox)

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (activity.resources.displayMetrics.heightPixels * 0.48f).toInt()
            ).apply { topMargin = dp(8) }
        }
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var dialog: AlertDialog? = null
        val iconPx = dp(22)

        fun renderList(q: String) {
            list.removeAllViews()
            val query = q.trim().lowercase()
            val filtered = if (query.isEmpty()) apps else apps.filter {
                it.first.lowercase().contains(query) || it.second.lowercase().contains(query)
            }
            if (filtered.isEmpty()) {
                list.addView(UiKit.text(activity, "No matching text-share apps found.", 12.5f, p.fgMutedInt).apply {
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                })
                return
            }
            filtered.forEach { (appName, pkg) ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(46)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = GradientDrawable().apply {
                        setColor(p.bgSurfaceInt)
                        setStroke(dp(1), p.dividerInt)
                        cornerRadius = UiKit.dpF(activity, 8f)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(5) }
                    setOnClickListener {
                        val target = "${TextTransforms.APP_TARGET_PREFIX}$pkg"
                        val cleanLabel = appName.replace("|", "").replace("/", " ").trim().take(16)
                        val glyph = cleanLabel.filter { it.isLetterOrDigit() }.take(5).uppercase().ifEmpty { "APP" }
                        val added = RulesRepository.appendRule(activity, glyph, cleanLabel, target)
                        val tool = RulesRepository.parseSnapshot(activity).topLevelCustomTools
                            .firstOrNull { it.customTarget.equals(target, ignoreCase = true) }
                        if (tool != null && !PrefsStore.isToolPinned(activity, tool.id)) {
                            PrefsStore.toggleToolPinned(activity, tool.id)
                        }
                        refresh()
                        SelAccessibilityService.instance?.refreshThemeIfVisible()
                        Toast.makeText(
                            activity,
                            if (added) "Added $appName (★ pinned to bar)" else "$appName already added",
                            Toast.LENGTH_SHORT
                        ).show()
                        dialog?.dismiss()
                    }
                }
                row.addView(ImageView(activity).apply {
                    setImageDrawable(ActionIconFactory.createForAppPackage(activity, pkg, appName, p.fgMutedInt, iconPx))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(iconPx, iconPx).apply { marginEnd = dp(10) }
                })
                val col = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(UiKit.text(activity, appName, 13.5f, p.fgPrimaryInt, bold = true).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
                col.addView(UiKit.text(activity, pkg, 11f, p.fgMutedInt).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
                row.addView(col)
                list.addView(row)
            }
        }

        filterBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderList(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) {}
        })

        renderList("")
        scroll.addView(list)
        dialogRoot.addView(scroll)
        dialogRoot.addView(UiKit.fullButton(activity, "Cancel", p.fgMutedInt) { dialog?.dismiss() })

        dialog = AlertDialog.Builder(activity).setView(dialogRoot).create()
        dialog.show()
    }
}
