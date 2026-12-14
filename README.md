# Sel — Native PopClip Selection Bar for Android

**Sel** is an ultra-lightweight (~180 KB), zero-clipboard, PopClip-style floating action bar for Android. Highlight text in browsers or apps and Sel appears instantaneously in lockstep with Android's native selection bar—giving you smart inline answers, instant lookups, and in-place text tools without touching your clipboard or getting in the way of drag handles.

---

## What Sel Does

### Native Zero-Overlap Floating Bar
- **Zero-Overlap Native Docking:** Docks cleanly above Android's native selection toolbar (flipping below the selection and teardrop handles near the top edge, or above the keyboard when typing) so you can always drag handles to select multiple words or paragraphs.
- **Smart Writing Mode vs. Reading Mode:** Automatically morphs into a focused in-place **Writing Bar** (`Undo`, `Case`, `Tidy`, `Markdown`, `Translate`, inline math/URL clean) inside editable text fields, while keeping your **Reading Bar** (`Define`, `Translate`, `Search`, `YouTube`, `Append`, pinned apps) everywhere else.
- **Native Material Look:** Matches Android's `48dp` floating pill geometry with Android 12+ Material You dynamic theming (Auto, Dark, or Light) and smooth hardware-accelerated transitions.
- **Icons-Only Mode with Favicons:** Switch to compact **Icons Only** mode for crisp vector icons and automatically fetched, disk-cached favicons for your search portals. Long-press any icon to preview its label safely without running it.
- **Quick Settings Tile:** Pause or resume automatic popups in one tap directly from Android's notification shade.

### Smart Context-Aware Actions
Sel automatically adapts its bar to whatever you highlight:
- **Inline Math & Percentages:** Evaluates expressions with parentheses, commas, `×`/`÷`, and percentages (e.g. `15% of 2,400`, `2400 + 13%`).
- **Instant Currency Conversion:** Bidirectional FX conversion against your chosen home currency (24h disk-cached rates with built-in offline fallback).
- **Unit & Color Conversions:** Converts `km↔mi`, `kg↔lb`, `°C↔°F`, `km/h↔mph`, `oz↔g`, `gal↔L`, `MB/GB/TB`, and `#RRGGBB` → `rgb(...)`.
- **Smart OTP Extraction:** Highlights a one-tap OTP copy chip when you select a verification SMS or message.
- **Timestamps & Encodings:** Decodes Unix timestamps (seconds/ms) and Base64 strings inline.
- **URL Cleaning & Links:** Strips tracking parameters (`utm_*`, `fbclid`, `gclid`, `si`, etc.) while keeping real query parameters intact, and opens clean links or generates an on-device **QR code**.
- **Phone, Email & Torrents:** One-tap Dial, WhatsApp, or WhatsApp Business for phone numbers (including automatic Nepal number normalization), Email compose, and Magnet / info-hash opening.
- **Read & Research:** Built-in **Define** dictionary drawer, configurable multi-language **Translate** drawer with quick-switch language pills, **Speak** (TTS play/stop toggle), and one-tap **Search** & **YouTube** lookup (long-press for alternate search engines or YouTube time filters).
- **In-Place Editing & Power Pipes:** Format case, clean messy whitespace/invisible chars, apply Markdown wrappers, pretty-print or minify JSON, URL-encode/decode, SHA-256 hash, ROT13, strip HTML, or extract all URLs/emails/phones/tags—replacing editable text in-place with **Undo** and zero clipboard overwrite.

### Fully Customizable
- **Silent Append to Local Markdown (`.md` / `.txt`):** Pick any local Markdown file once via Android's document picker (e.g. an Obsidian `Inbox.md`). Highlight a quote anywhere and tap **Append** to save `- "quote" — *App* (timestamp)` silently in ~5 ms without ever leaving the app you're reading.
- **Direct-to-App Actions (Skip the Share Sheet):** Pick any installed text-sharing app (Keep, Obsidian, AnkiDroid, Claude, Telegram, Termux, etc.) and pin it straight to the bar with its native app icon—firing `ACTION_SEND` directly to that app in one tap.
- **Custom Search Portals & URI Schemes:** Add any `{text}` web URL or custom Android URI scheme (e.g. `spotify:search:{text}`, `geo:0,0?q={text}`, `obsidian://new?content={text}`), organize into folders, and pin favorites to the top bar.
- **Bar Ordering & Visibility:** Reorder bar slots, hide tools you don't use, and mute specific apps per-package.
- **JSON Backup & Restore:** Export and restore your entire configuration and custom rules anytime.

### Broad Browser & App Support
- **Chromium & WebView Browsers** (Chrome, Vivaldi, Helium, Hermit, Android System WebView): Automatic lockstep popups (including multi-word and cross-link HTML drag selection) via Android's extended selection API on Android 16.1+ / 17.
- **GeckoView Browsers** (Firefox, WebLibre, and Gecko forks): Automatic popups on the very first selection with tree pre-warming.
- **Jetpack Compose & Native Apps:** Resolves selections in standard Android `TextView`/`EditText` fields as well as Compose `SelectionContainer` apps via teardrop handle geometry and character bounds.
- **Universal Fallbacks:** Also registers as **"Sel"** in Android's native text selection menu (`ACTION_PROCESS_TEXT`) and **"Share → Sel"** (`ACTION_SEND`) for custom-canvas PDF readers and apps that don't expose selection ranges.

### Privacy & Efficiency
- **Zero Background Clipboard Access:** Sel never reads or overwrites your clipboard to detect selections—no clipboard history spam and no `"pasted from clipboard"` toasts.
- **Zero Telemetry & Zero Idle Drain:** Completely offline except when you explicitly tap Define, Translate, FX refresh, or a favicon lookup; strictly event-driven with zero idle polling.
- **Minimal Footprint:** Pure native Android Views with `com.google.zxing:core` as the sole dependency (~180 KB release APK).

---

## Installation & Setup

1. Download the latest signed APK from [**GitHub Releases**](https://github.com/sujansujan/Sel-Android/releases/latest) and install it.
2. Open **Sel** and enable **Sel Selection Bar** in **Settings → Accessibility**.
3. *(Recommended on HyperOS / MIUI / OneUI / ColorOS)* Tap **Open App Battery Settings** on Sel's Home tab and set Battery to **No restrictions / Unrestricted** so the OS doesn't freeze the Accessibility Service in the background.

---

## Building from Source

Requires **JDK 17**, **Android SDK (API 34)**, and **Gradle 8.7+**:

```bash
gradle testDebugUnitTest assembleDebug assembleRelease --no-daemon
```

Release signing uses environment variables (`RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASS`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASS`) and falls back to the local debug keystore when unset.
