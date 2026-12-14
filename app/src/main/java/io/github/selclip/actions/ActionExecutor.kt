package io.github.selclip.actions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import io.github.selclip.MainActivity
import io.github.selclip.core.PopupMode
import io.github.selclip.core.TextTransforms
import io.github.selclip.data.PopAction
import io.github.selclip.data.PrefsStore
import io.github.selclip.data.ToolSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Executes popup actions cleanly and manages lazy handlers (network, TTS) + editable Undo state.
 * (Clipboard history & scratchpad notes removed.)
 */
class ActionExecutor(
    private val context: Context,
    private val clipboardManager: ClipboardManager,
    private val onSwitchMode: (PopupMode) -> Unit,
    private val onDismiss: () -> Unit
) {

    val networkClient = LazyNetworkClient()
    private val ttsSpeaker = LazyTtsSpeaker(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "sel-md-io").apply { isDaemon = true }
        }
    }

    private var undoOriginalText: String? = null
    private var undoNode: AccessibilityNodeInfo? = null
    private var undoTimestampMs: Long = 0L

    fun hasValidUndo(nowMs: Long): Boolean =
        undoOriginalText != null && undoNode != null && (nowMs - undoTimestampMs) < 45_000L

    fun clearUndo() {
        undoOriginalText = null
        undoNode = null
        undoTimestampMs = 0L
    }

    fun shutdown() {
        networkClient.shutdown()
        ttsSpeaker.shutdown()
        clearUndo()
    }

    fun executePopAction(
        act: PopAction,
        selectedText: String,
        editableNode: AccessibilityNodeInfo?,
        sourcePackage: String = ""
    ) {
        if (act.customTool != null) {
            PrefsStore.recordUse(context, act.customTool.id)
            executeToolSpec(act.customTool, selectedText, editableNode, sourcePackage)
            return
        }

        val trimmed = selectedText.trim()
        val encoded = Uri.encode(trimmed)

        when (act.id) {
            "undo" -> performUndo()
            "default_search" -> {
                PrefsStore.recordUse(context, "web_search_folder")
                val engine = PrefsStore.resolveDefaultSearchEngine(context)
                val target = engine.customTarget ?: "https://www.google.com/search?q={text}"
                openUrl(target.replace("{text}", encoded))
            }
            "youtube_direct" -> {
                PrefsStore.recordUse(context, "youtube_folder")
                openUrl("https://www.youtube.com/results?search_query=$encoded")
            }
            "phone_call" -> {
                val num = act.payload ?: trimmed
                if (!launchIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(num)}")))) {
                    Toast.makeText(context, "No dialer app available", Toast.LENGTH_SHORT).show()
                }
                onDismiss()
            }
            "phone_sms" -> {
                val num = act.payload ?: trimmed
                val ok = launchIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(num)}"))) ||
                    launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("sms:${Uri.encode(num)}")))
                if (!ok) Toast.makeText(context, "No SMS app available", Toast.LENGTH_SHORT).show()
                onDismiss()
            }
            "phone_wa" -> openWhatsApp(act.payload ?: "", isBusiness = false)
            "phone_w4b" -> openWhatsApp(act.payload ?: "", isBusiness = true)
            "open_url" -> {
                val raw = act.payload ?: trimmed
                val url = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
                openUrl(url)
            }
            "email_send" -> {
                val mail = act.payload ?: trimmed
                if (!launchIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(mail)}")))) {
                    Toast.makeText(context, "No email app available", Toast.LENGTH_SHORT).show()
                }
                onDismiss()
            }
            "open_magnet" -> {
                val mag = act.payload ?: trimmed
                if (!launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(mag)))) {
                    copyPlain(mag, "No torrent app — magnet copied")
                }
                onDismiss()
            }
            "apply_computed" -> act.payload?.let { applyResult(it, editableNode) }
            "pipe_json_pretty" -> applyResult(TextTransforms.applyPipeTool("pipe_json_pretty", selectedText), editableNode)
            "pipe_strip_html" -> applyResult(TextTransforms.applyPipeTool("pipe_strip_html", selectedText), editableNode)
            "clean_url" -> {
                PrefsStore.recordUse(context, "clean_url")
                applyResult(TextTransforms.cleanUrl(selectedText), editableNode)
            }
            "clean_text" -> {
                PrefsStore.recordUse(context, "clean_text")
                applyResult(TextTransforms.cleanText(selectedText), editableNode)
            }
            "sort" -> {
                PrefsStore.recordUse(context, "sort")
                applyResult(TextTransforms.sortUniqueLines(selectedText), editableNode)
            }
            "case" -> {
                PrefsStore.recordUse(context, "case")
                applyResult(TextTransforms.cycleCase(selectedText), editableNode)
            }
            "speak" -> {
                PrefsStore.recordUse(context, "speak")
                ttsSpeaker.speak(trimmed)
            }
            "define" -> {
                PrefsStore.recordUse(context, "define")
                onSwitchMode(PopupMode.Define)
            }
            "translate" -> {
                PrefsStore.recordUse(context, "translate")
                onSwitchMode(PopupMode.Translate)
            }
            "append_md" -> {
                PrefsStore.recordUse(context, "append_md")
                appendToMarkdownFile(selectedText, sourcePackage)
            }
            "markdown_folder" -> {
                PrefsStore.recordUse(context, "markdown_folder")
                onSwitchMode(PopupMode.Markdown)
            }
            "web_search_folder" -> onSwitchMode(PopupMode.WebSearch)
            "youtube_folder" -> onSwitchMode(PopupMode.YouTube)
            "qr" -> {
                PrefsStore.recordUse(context, "qr")
                onSwitchMode(PopupMode.QrCode)
            }
            "magnet" -> {
                PrefsStore.recordUse(context, "magnet")
                onSwitchMode(PopupMode.Magnet)
            }
            "extract" -> {
                PrefsStore.recordUse(context, "extract")
                onSwitchMode(PopupMode.Extract)
            }
            "regex_pipe" -> {
                PrefsStore.recordUse(context, "regex_pipe")
                onSwitchMode(PopupMode.RegexPipe)
            }
            else -> onSwitchMode(PopupMode.MoreTools)
        }
    }

    fun executePopActionLongPress(
        act: PopAction,
        selectedText: String,
        editableNode: AccessibilityNodeInfo?,
        sourcePackage: String = ""
    ) {
        when (act.id) {
            "default_search", "web_search_folder" -> onSwitchMode(PopupMode.WebSearch)
            "youtube_direct", "youtube_folder" -> onSwitchMode(PopupMode.YouTube)
            else -> executePopAction(act, selectedText, editableNode, sourcePackage)
        }
    }

    fun executeToolSpec(
        tool: ToolSpec,
        selectedText: String,
        editableNode: AccessibilityNodeInfo?,
        sourcePackage: String = ""
    ) {
        val trimmed = selectedText.trim()
        val encoded = Uri.encode(trimmed)

        if (tool.folderName != null && tool.customTarget == null) {
            onSwitchMode(PopupMode.CustomFolder(tool.folderName))
            return
        }
        if (tool.customTarget != null) {
            val target = tool.customTarget.trim()
            val directAppPkg = TextTransforms.extractAppPackageTarget(target)
            when {
                directAppPkg != null -> sendDirectToApp(directAppPkg, selectedText)
                TextTransforms.isLaunchableUriTarget(target) -> openUrl(TextTransforms.buildLaunchUri(target, encoded, trimmed))
                else -> applyResult(TextTransforms.executeCustomTargetTransform(target, selectedText), editableNode)
            }
            return
        }

        when (tool.id) {
            "web_search_folder" -> onSwitchMode(PopupMode.WebSearch)
            "youtube_folder" -> onSwitchMode(PopupMode.YouTube)
            "markdown_folder" -> onSwitchMode(PopupMode.Markdown)
            "regex_pipe" -> onSwitchMode(PopupMode.RegexPipe)
            "define" -> onSwitchMode(PopupMode.Define)
            "translate" -> onSwitchMode(PopupMode.Translate)
            "append_md" -> appendToMarkdownFile(selectedText, sourcePackage)
            "qr" -> onSwitchMode(PopupMode.QrCode)
            "magnet" -> onSwitchMode(PopupMode.Magnet)
            "extract" -> onSwitchMode(PopupMode.Extract)
            "clean_url" -> applyResult(TextTransforms.cleanUrl(selectedText), editableNode)
            "clean_text" -> applyResult(TextTransforms.cleanText(selectedText), editableNode)
            "case" -> applyResult(TextTransforms.cycleCase(selectedText), editableNode)
            "sort" -> applyResult(TextTransforms.sortUniqueLines(selectedText), editableNode)
            "speak" -> ttsSpeaker.speak(trimmed)
        }
    }

    fun copyPlain(text: String, toastMsg: String? = null) {
        clipboardManager.setPrimaryClip(ClipData.newPlainText("sel", text))
        val preview = text.replace("\n", " ").let { if (it.length > 28) it.take(27) + "…" else it }
        Toast.makeText(context, toastMsg ?: "Copied: $preview", Toast.LENGTH_SHORT).show()
    }

    fun applyResult(newText: String, editableNode: AccessibilityNodeInfo?) {
        var replaced = false
        if (editableNode != null && editableNode.isEditable) {
            runCatching { editableNode.refresh() }
            val full = editableNode.text?.toString() ?: ""
            val start = minOf(editableNode.textSelectionStart, editableNode.textSelectionEnd)
            val end = maxOf(editableNode.textSelectionStart, editableNode.textSelectionEnd)
            if (start >= 0 && end > start && end <= full.length) {
                undoOriginalText = full
                undoNode = editableNode
                undoTimestampMs = System.currentTimeMillis()
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        full.replaceRange(start, end, newText)
                    )
                }
                replaced = runCatching {
                    editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }.getOrDefault(false)
            }
            if (!replaced) {
                // Fallback to paste only when direct in-place ACTION_SET_TEXT is unsupported
                clipboardManager.setPrimaryClip(ClipData.newPlainText("sel", newText))
                replaced = runCatching {
                    editableNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                }.getOrDefault(false)
            }
        } else {
            clipboardManager.setPrimaryClip(ClipData.newPlainText("sel", newText))
        }

        if (!replaced) {
            val preview = newText.replace("\n", " ").let { if (it.length > 28) it.take(27) + "…" else it }
            Toast.makeText(context, "Copied: $preview", Toast.LENGTH_SHORT).show()
        }
        onDismiss()
    }

    fun openUrl(url: String) {
        if (!launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) {
            Toast.makeText(context, "No app found to open link", Toast.LENGTH_SHORT).show()
        }
        onDismiss()
    }

    fun shareText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            onDismiss()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        val chooser = Intent.createChooser(send, null)
        if (!launchIntent(chooser)) {
            Toast.makeText(context, "No share target available", Toast.LENGTH_SHORT).show()
        }
        onDismiss()
    }

    /**
     * Fires `ACTION_SEND` directly to a specific installed package (Obsidian, Keep, AnkiDroid,
     * Claude, Telegram, Termux, etc.) — completely skipping Android's Share Sheet!
     */
    fun sendDirectToApp(targetPackage: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            onDismiss()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
            setPackage(targetPackage)
        }
        if (!launchIntent(send)) {
            val label = resolveAppName(targetPackage).ifEmpty { targetPackage }
            Toast.makeText(context, "Couldn't open $label", Toast.LENGTH_SHORT).show()
        }
        onDismiss()
    }

    /**
     * Silently appends the highlighted text as a formatted Markdown bullet to the user's chosen
     * SAF `.md` / `.txt` file in ~5ms on a background thread — ZERO app-switching, ZERO clipboard!
     */
    fun appendToMarkdownFile(selectedText: String, sourcePackage: String) {
        val clean = selectedText.trim()
        if (clean.isEmpty()) {
            onDismiss()
            return
        }
        val uriStr = PrefsStore.getAppendMarkdownUri(context)
        if (uriStr.isNullOrBlank()) {
            Toast.makeText(context, "Pick a .md file in Sel → Settings first", Toast.LENGTH_LONG).show()
            launchIntent(Intent(context, MainActivity::class.java))
            onDismiss()
            return
        }
        val fileName = PrefsStore.getAppendMarkdownName(context)
        val appLabel = resolveAppName(sourcePackage)
        val ts = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date())
        val entry = TextTransforms.formatMarkdownAppendEntry(clean, appLabel, ts)
        onDismiss()

        ioExecutor.execute {
            val ok = runCatching {
                val uri = Uri.parse(uriStr)
                val out = context.contentResolver.openOutputStream(uri, "wa")
                    ?: return@runCatching false
                out.use { stream ->
                    stream.write(entry.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                true
            }.getOrDefault(false)

            mainHandler.post {
                val msg = if (ok) "✓ Saved to $fileName" else "Couldn't write $fileName — re-pick in Settings"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun resolveAppName(pkg: String): String {
        if (pkg.isBlank() || pkg == context.packageName) return ""
        return runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().trim()
        }.getOrDefault("")
    }

    private fun performUndo() {
        val prev = undoOriginalText
        val node = undoNode
        if (prev != null && node != null) {
            runCatching { node.refresh() }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, prev)
            }
            val ok = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)
            undoOriginalText = null
            undoNode = null
            if (ok) {
                Toast.makeText(context, "Restored original text", Toast.LENGTH_SHORT).show()
            } else {
                copyPlain(prev, "Copied original text")
            }
        }
        onDismiss()
    }

    private fun openWhatsApp(waDigits: String, isBusiness: Boolean) {
        val pkg = if (isBusiness) "com.whatsapp.w4b" else "com.whatsapp"
        val native = Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send?phone=$waDigits")).setPackage(pkg)
        if (launchIntent(native)) {
            onDismiss()
            return
        }
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$waDigits")).setPackage(pkg)
        if (launchIntent(web)) {
            onDismiss()
            return
        }
        openUrl("https://wa.me/$waDigits")
    }

    private fun launchIntent(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
