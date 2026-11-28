# XNotes MD — Complete Project Ecosystem & Engineering Blueprint

> **Purpose of this document**: Single source of truth for any AI assistant or developer starting a fresh session on **XNotes MD** (`likhonmain/xnotes-android`). Read this file completely before planning, debugging, or modifying code.

---

## 1. User Motive, Target Device & Core Study Workflow

- **Primary Device**: Samsung Galaxy Tab S9 with **S Pen** (pressure, tilt, side eraser button) and touch/finger input.
- **Why XNotes Was Chosen**: Open-source MIT Android handwriting/notebook app with native low-latency S Pen ink (`FrontInk`), working S Pen eraser/side buttons, rich text flow (`TextFlow`), built-in CommonMark parser + LaTeX math rendering, and native `.xnote` ZIP bundles.
- **Core Study Problem**:
  - The user studies primarily with AI assistants (ChatGPT, DeepSeek, Gemini), which output **Markdown + LaTeX** (equations, tables, callouts, lists, code blocks).
  - Previously, the user built a web Markdown-to-PDF renderer (**Markdown Render Studio**, source at `D:\Deepseek\Markdown`, live at `https://likhonmain.github.io/markdown-render-studio/`).
  - Goal: Paste AI Markdown directly into XNotes notes (Obsidian-style), edit/delete/restyle it effortlessly, annotate it with the S Pen (circling words/equations, writing margin notes, inserting diagrams/images), and **keep every annotation and image permanently locked to its text** even when editing earlier pages (e.g., pressing Enter on Page 3 pushes Page 7 content to Page 8 — every circle, margin note, image, and drawing on top of an image MUST move together with zero drift!).
- **Dual Input Philosophy (S Pen vs. Finger)**:
  - The tablet distinguishes `MotionEvent.TOOL_TYPE_STYLUS` (S Pen) from `MotionEvent.TOOL_TYPE_FINGER`.
  - In **Pen mode**: S Pen writes; finger scrolls.
  - In **Lasso mode**: S Pen lassoes/selects drawings; **finger** scrolls on drag, taps/long-presses Markdown directly to edit/delete/paste/restyle it (just like Text mode), and long-presses empty canvas to paste Markdown or images—**without accidentally grabbing or disturbing drawings**.
- **Upstream Maintainability Goal**:
  - Original repo (`shardulvs/xnotes-android`) updates frequently with bug fixes and new features.
  - Customizations MUST stay isolated in `com.xnotes.custom.*` packages with minimal `// [FORK:...]` hooks in upstream files so future upstream updates rebase/merge cleanly via `scripts/sync-upstream.ps1`.

---

## 2. Repository, Fork, Branches & Build Toolchain

| Item | Exact Value |
|---|---|
| Local Repo Path | `d:\Antigravity\Xnotes-integration\xnotes-android` |
| GitHub Fork (`origin`) | `https://github.com/likhonmain/xnotes-android.git` |
| Official Upstream (`upstream`) | `https://github.com/shardulvs/xnotes-android.git` |
| Clean Upstream Mirror Branch | `master` (never commit custom code here; fast-forward from `upstream/master` only) |
| Active Custom Branch | `custom/main` (tracks `origin/custom/main`) |
| Side-by-Side Debug Package ID | `com.xnotes.md.debug` (`versionNameSuffix = "-md-debug"`) |
| Side-by-Side Launcher Name | **`XNotes MD`** (`app/src/debug/res/values/strings.xml`) |
| Built Debug APK Path | `d:\Antigravity\Xnotes-integration\xnotes-android\app\build\outputs\apk\debug\app-debug.apk` |
| Upstream Sync Script & Guide | `scripts/sync-upstream.ps1`, `SYNC_UPSTREAM.md` |
| Reference Markdown Webapp | `D:\Deepseek\Markdown` (`src/markdown.ts`, `src/htmlmd.ts`, `src/ink.ts`) |

### Build Environment (CRITICAL — Windows)
- **JDK 17 is mandatory** (Windows default `JAVA_HOME` is Java 11, which Gradle/AGP rejects!):
  ```powershell
  $ErrorActionPreference = 'Continue'
  $env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.8-hotspot'
  $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
  Set-Location 'd:\Antigravity\Xnotes-integration\xnotes-android'
  ```
- **Android SDK (`local.properties`, gitignored)**:
  - `sdk.dir=C\:\\Users\\Likhon\\AppData\\Local\\Android\\Sdk`
  - Installed components: `android-36`, `ndk/27.0.12077973`, `cmake/3.22.1` (compiles native PDFium + Tree-sitter grammars for `arm64-v8a`, `armeabi-v7a`, `x86_64`).
- **Git HTTP/1.1**: Repo config sets `http.version=HTTP/1.1` (HTTP/2 stalls on Windows `git-remote-https`).
- **Standard Test & Build Commands**:
  ```powershell
  # Targeted unit tests covering all custom + text + format logic (~20-50s)
  .\gradlew.bat testDebugUnitTest --tests "com.xnotes.custom.*" --tests "com.xnotes.format.*" --tests "com.xnotes.core.text.*" --no-configuration-cache

  # Incremental Debug APK build (~30-60s once NDK/CMake cache is warm)
  .\gradlew.bat assembleDebug --no-configuration-cache

  # Verify APK package ID & label
  & (Get-ChildItem 'C:\Users\Likhon\AppData\Local\Android\Sdk\build-tools' -Recurse -Filter 'aapt2.exe' | Select-Object -First 1 -ExpandProperty FullName) dump badging 'app\build\outputs\apk\debug\app-debug.apk' | Select-String '^package:|^application-label:'

  # Install via USB ADB (side-by-side with official XNotes)
  adb install -r 'd:\Antigravity\Xnotes-integration\xnotes-android\app\build\outputs\apk\debug\app-debug.apk'
  ```
- **Known Windows Unit-Test Note**: Upstream `TemplateTest.theBundledAiGuideHoldsTheSpecAndExamplesThatRead` checks `\n# xtemplate...` against `app/src/main/assets/templates/AI.md`, which fails on Windows solely due to `core.autocrlf=true` converting untouched `AI.md` to CRLF. Do not modify upstream `AI.md` or `TemplateTest.kt`.

---

## 3. Complete Architecture & File Map

### A. Isolated Custom Packages (Owned by This Fork)

#### 1. `com.xnotes.custom.markdown` (`app/src/main/java/com/xnotes/custom/markdown/`)
- **`AiMarkdownNormalizer.kt`**:
  - `normalize(raw)`: Pre-processes AI output while preserving fenced code blocks (` ``` ` / `~~~`) and inline backtick code spans untouched:
    - Converts `\[...\]` and `\(...\)` to `$$...$$` / `$...$`
    - Promotes single-line `$$...$$` inside lists or paragraphs into clean display math blocks
    - Strips LaTeX `%` line comments inside multi-line display math (`aligned`, `cases`, `pmatrix`) without breaking `\%`
    - Trims asymmetric inner whitespace (`$ x^2$` / `$x^2 $`) without breaking currency (`$5 and $10`)
    - Normalizes `<br>` tags
  - `looksLikeMarkdown(text)`: Heuristic gate for auto-paste Markdown (detects headings, bold/italic, math delimiters, tables, lists, code fences, blockquotes; rejects plain prose & currency).
  - `contrastInkForPaper(paper: Rgba)`: Computes paper luminance; returns dark ink (`#1C1C1C`) for light/white/cream paper and light ink (`#ECECEC`) for dark paper—regardless of UI dark theme.
  - `applyPasteStyle(paras, color, face, sizePt)`: Applies user-selected bottom-bar color/face/size to pasted Markdown runs (headings preserve level scaling; code/math keep monospace/math fonts; links preserve link styling).
- **`FlowToMarkdown.kt`**:
  - `serialize(flow)`: Round-trips `TextFlow` back to clean Markdown + LaTeX (headings, bold/italic/strike/code/highlight/links, inline `$...$` & display `$$...$$`, bullet/ordered/task lists with indentation, callouts `> [!NOTE]`, fenced code blocks, GFM pipe tables with alignment, horizontal rules).
- **`MarkdownSourceDialog.kt`**:
  - Obsidian-style modal raw Markdown editor (`Copy MD`, `Apply`, `Cancel`), hosted in `EditorActivity.kt`.

#### 2. `com.xnotes.custom.anchor` (`app/src/main/java/com/xnotes/custom/anchor/`)
- **`FlowAnchor.kt`**:
  - `AnchorKind`:
    - `CHAR("char")`: Pinned to a specific word/character/equation boundary; tracks both horizontal line wraps (`X`) and vertical/cross-page reflow (`Y`).
    - `PARA("para")`: Pinned vertically to a paragraph line (`Y` across lines & pages) while keeping horizontal margin offset (`X`). Used for overlay images and margin notes.
    - `INLINE_BLOCK("inline")`: Word-style inline push-text image slot reserved directly after `paraUid` in `FlowLayout` (`InlineBlockSlot`). Text automatically splits above & below the image; resizes, drags, deletes, and Undo/Redo reflow immediately; strokes drawn on top inherit `INLINE_BLOCK` + same `clusterId` (`blockId`) and lock to the image's top-left corner.
  - `FlowAnchor(kind, paraUid, charOffset, offsetX, offsetY, clusterId)`
  - `AnchorRegistry`: Document-owned `IdentityHashMap<CanvasItem, FlowAnchor>` with `snapshot()` / `restore()` for atomic undoable updates and base36 10-char `newUid()`.
- **`AnchorEngine.kt`**:
  - `bindItems(...)`: Auto-binds newly drawn strokes/shapes/images or re-binds moved/resized items. Handles:
    1. Existing `INLINE_BLOCK` image resize/horizontal shift (keeps `paraUid` & `clusterId`) vs vertical drag to a new paragraph (re-anchors `paraUid` and carries overlay strokes along).
    2. Multi-item move group anchor sharing.
    3. Image-overlay stroke inheritance (strokes drawn on top of an anchored `ImageItem` inherit its anchor; on `INLINE_BLOCK` images they inherit `INLINE_BLOCK` + `clusterId`).
    4. Multi-stroke handwriting clustering (`CLUSTER_TIME_MS = 2500ms`, `CLUSTER_DIST_PX = 140px`).
    5. Word/math-start snapping (`CHAR`) vs margin/overlay (`PARA`).
  - `bindInlineImage(...)`: Binds an `ImageItem` as `AnchorKind.INLINE_BLOCK` after a target paragraph UID.
  - `inlineBlocksFor(doc, para)` & `inlineBlocksStamp(doc)`: Feeds live inline image heights into `FlowLayout` and invalidates `Editor.flowStamp()` automatically on any add/resize/move/delete/undo/redo.
  - `onSingleParaEdit(...)` & `onMultiParaEdit(...)`: Keeps `charOffset` and `paraUid` accurate across typing, splits (including Enter at offset 0 pushing a whole paragraph down), and merges.
  - `syncToFrame(doc, frame)`: Drift-free repositioning of every anchored item from its resolved reference point (`target = refPt + offset`), including cross-page item migration (`Page 7 -> Page 8`), automatic overflow page creation, and `GlueFollow` connector tracking.
- **`AnchorCodec.kt`**:
  - Serializes/deserializes optional ZIP entry `anchors.json` inside `.xnote` bundles (ignored by official XNotes).
- **`AnchorCommands.kt`**:
  - `AnchorSnapshotCommand`: Atomic Undo/Redo command for `AnchorRegistry` state snapshots.

#### 3. Unit Tests (`app/src/test/java/com/xnotes/custom/`)
- `markdown/AiMarkdownTest.kt` (7 tests covering AI LaTeX normalization, currency safety, code fence safety, detection heuristics, paper-contrast ink, paste styling, `FlowToMarkdown` round-trip).
- `anchor/AnchorEngineTest.kt` (9 tests covering Page 3 Enter → Page 7→8 cross-page migration of circle/image/overlay stroke/margin cluster + zero-drift Undo, line-wrap tracking, Enter at offset 0, paragraph deletion + Undo reconnect, table cell UID persistence, inline push-text image reflow + cross-page overlay stroke + Undo, inline image resize & delete gap collapse, and `FlowXml` + `AnchorCodec` round-trip).

---

### B. Minimal Upstream Hooks (`// [FORK:...]`)

| Upstream File | Hook Tag | Purpose |
|---|---|---|
| `app/build.gradle.kts` | `[FORK:identity]` | Debug `applicationIdSuffix = ".md.debug"`, `versionNameSuffix = "-md-debug"` |
| `app/src/debug/res/values/strings.xml` | `[FORK:identity]` | Launcher label `XNotes MD` |
| `core/text/TextFlow.kt` | `[FORK:anchor]` | `Paragraph.uid`, `deepCopy(preserveUid)`, `TextFlow.anchorRegistry` |
| `core/model/Document.kt` | `[FORK:anchor]` | `Document.anchors: AnchorRegistry`, links `flow.anchorRegistry = anchors` in `init` |
| `core/text/FlowEditor.kt` | `[FORK:anchor]` | Tracks offsets/splits/merges into `flow.anchorRegistry` and attaches `AnchorSnapshotCommand` |
| `core/text/FlowFrame.kt` | `[FORK:anchor]` | `InlineBlockSlot`, `FlowFrame.inlineSlots`, `inlineSlotFor()`, included in `textSignature()` |
| `core/text/FlowLayout.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Auto-fit wide display equations (`maxMathWidth` + `mathCapPx` + `MathShow.PENDING`); `inlineBlocksAfter` block reservation after paragraphs & tables |
| `format/FlowXml.kt` | `[FORK:anchor]` | Writes `xnotes:uid` ONLY on anchored paragraphs; restores `uid` on read (including `readTable` with `seenUids`) |
| `format/DocumentCodec.kt` | `[FORK:anchor]` | Reads/writes optional `anchors.json` in `writeTail()` and `read()` (works with `ZipTail` fast saves too) |
| `canvas/FlowTextController.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `burstAnchorsBefore` undo snapshot; `onAutoMarkdownPaste` hook for IME/Samsung clipboard; `hitsSelectionHandle()` & `hitsExistingText()` for Lasso finger mode |
| `canvas/InteractionController.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `onItemsPlaced` hook + `selectedPairs()`; `clipboardHasText`; finger-vs-stylus separation in `Tool.LASSO` (S Pen exits flow & lassoes; finger edits Markdown on text, scrolls on drag, opens paste menu on long-press without grabbing drawings) |
| `settings/Preferences.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Persists `autoPasteMarkdown` (default `true`) and `anchorAnnotationsToText` (default `true`) |
| `ui/TextFormatBar.kt` | `[FORK:markdown]` | Visible whenever `tool == TEXT || flowEditingActive`; adds 1-tap `Paste as Markdown`, `Select all`, `Markdown source`, 1-tap `Margins` popover (uniform + per-side + presets + default for new notes), and `preferredTextColor`/`preferredTextFace` preview |
| `ui/TextToolConfigPopup.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Uniform ("All sides") toggle + quick presets + per-side margins; `Auto-paste Markdown` & `Anchor ink & images to text` switches |
| `ui/CanvasMenus.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `SelectionMenu` Pin/Unpin to text; `LongPressMenu` Paste MD, Edit text here, Paste/Insert image (push text) & (overlay); `FlowEditMenu` Select all + Paste/Insert image (push text) & (overlay) |
| `ui/Editor.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Paper-luminance `defaultTextColor()`, `preferredTextColor`/`preferredTextFace` (reset on doc switch), atomic undoable Select-All color/face restyling, smart `Ctrl+V` / `Ctrl+Shift+V`, keeps Lasso active during finger MD edits, `insertImageInlineAt` + `inlineBlocksStamp` + PDF export `inlineBlocksAfter`, `republishFlow` anchor sync & dirty-page invalidation |
| `EditorActivity.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Hosts `MarkdownSourceDialog`; routes `PendingInsert` for push-text vs overlay and caret vs canvas image picking |
| `res/values/strings.xml` | `[FORK:markdown]`, `[FORK:anchor]` | UI string resources (reuses upstream `select_all`) |

---

## 4. Completed Features Summary (Phases 1–4)

- **Phase 1 — GitHub Fork, Upstream Sync & Side-by-Side Build**: Forked repo, `upstream` remote, clean `master`, `custom/main`, `scripts/sync-upstream.ps1`, `SYNC_UPSTREAM.md`, side-by-side `com.xnotes.md.debug` (`XNotes MD`).
- **Phase 2 — AI Markdown + LaTeX, Paper-Contrast Colors, Fonts, Select All & Obsidian Source Mode**:
  - AI Markdown/LaTeX normalizer + wide display equation auto-fit scaling.
  - Paper-luminance default ink (fixes white text on white paper in dark mode, auto-adapts when paper color changes).
  - Bottom-bar font color & font face honored on paste and typing (even picked before tapping canvas).
  - 1-tap Paste MD, 1-tap Select All + atomic undoable full-note restyling, `Ctrl+V` / Samsung Keyboard auto-paste Markdown, `Edit text here` from any tool, raw `Markdown source` editor dialog.
- **Phase 3 — Permanently Flow-Anchored Ink & Images**:
  - `CHAR` (word/equation circles) + `PARA` (margin notes & overlay images) anchoring, multi-stroke clustering, image-overlay stroke inheritance, cross-page migration (Page 3 Enter → Page 7→8), zero-drift Undo/Redo, `.xnote` persistence, Pin/Unpin selection menu & global toggle.
- **Phase 4 — Margins UI, Lasso Finger Markdown Access & Dual Image Modes**:
  - Uniform ("All sides") + quick presets (5/10/15/20/30 mm) + per-side (L/R/T/B) margin controls directly on `TextFormatBar` AND in `TextToolConfigPopup`.
  - Lasso mode S Pen vs. finger separation: S Pen lassoes drawings; finger taps/edits/deletes Markdown directly (surfacing `TextFormatBar` & `FlowEditMenu`), scrolls smoothly on drag, taps outside to dismiss keyboard, and long-presses anywhere off text to open Paste Markdown / Paste Image / Insert Image without touching drawings.
  - Two image paste & insert modes in BOTH Lasso mode and Text mode (`LongPressMenu` + `FlowEditMenu`):
    1. **Push text (inline block)**: Reserves space in `FlowLayout`, splits/shifts Markdown cleanly above & below, auto-adjusts on resize/move/delete/undo, exports cleanly to PDF, and locks overlay S Pen strokes to the image across page boundaries.
    2. **Overlay (floating)**: Places freely over the page while still staying flow-anchored across multi-page edits.

---

## 5. Critical Engineering Invariants & Pitfalls (Never Regress!)

1. **Always invalidate `anchorSync.dirtyPages` inside `Editor.republishFlow(invalidate)` EVEN WHEN `invalidate == false`**: During live typing, `TextFlow` is lifted out of page bitmap caches, but `Page.items` (ink & images) are NOT lifted—so skipping invalidation when `invalidate == false` would leave ghosted ink/images behind while typing!
2. **Never emit `xnotes:uid` on unanchored paragraphs**: Upstream `FlowXmlTest.plainContentStaysUnstyledInTheMarkup` asserts exact `<text:p>just words</text:p>`. Only write `xnotes:uid` for UIDs referenced in `flow.anchorRegistry`, keeping unanchored notes 100% byte-identical to upstream.
3. **Preserve table cell UIDs in `FlowXml.readTable()`**: `readTable()` deep-copies cell paragraphs; use `seenUids.add(it.uid)` so first-occurrence cells preserve their persisted `xnotes:uid` while ODF repeated rows/columns get fresh UIDs.
4. **Never mutate raw `MarkdownParser.parse` rules directly**: Upstream `MarkdownParserTest` asserts raw CommonMark edge cases (like `$x^2 $` failing). Always keep AI quirks inside `AiMarkdownNormalizer.normalize(...)`.
5. **Compute `AddItem(finalPage, item)` AFTER `republishFlow` for `INLINE_BLOCK` images**: Because reserving inline height can push an image onto the next page during initial `syncToFrame`, recording `AddItem` with the post-sync `finalPage` ensures Undo removes it from the page it actually landed on.
6. **Keep `flowStamp()` sensitive to `AnchorEngine.inlineBlocksStamp(doc)`**: This guarantees any resize, delete, drag, unpin, Undo, or Redo of an inline image triggers `republishFlowIfStale()` automatically.
7. **Do not break `MathShow.PENDING` on scaled display math**: In `FlowLayout.kt`, if a scaled display formula returns `MathSize.Pending`, `showState` MUST be `MathShow.PENDING` so `onMathLanded` triggers a relayout when the raster finishes.
8. **Never touch S Pen low-latency ink classes** (`FrontInk`, `StylusButtons`, `StrokeEngine`).

---

## 6. Roadmap / Potential Next Improvements

Ideas the user may ask for in future sessions as they use `XNotes MD` daily:
1. **Release-Signed Build (`assembleRelease`)**: Create a local keystore + release flavor (`com.xnotes.md`, R8-optimized, smaller/faster APK than debug).
2. **Inline Image Alignment & Caption Support**: Quick Left / Center / Right alignment toggle in `SelectionMenu` for `INLINE_BLOCK` images, or converting an existing Overlay image ↔ Push-Text inline image with 1 tap in `SelectionMenu`.
3. **Visual Anchor Indicator (Optional Debug/Study Toggle)**: Subtle pin badge or faint tether line when selecting an anchored stroke/image to see which paragraph/word it is bound to.
4. **Markdown Export (`.md` + images)**: Export a note's `TextFlow` (via `FlowToMarkdown`) directly as a `.md` file / Share sheet target.
5. **Floating / Quick-Paste Toolbar Chip**: Optional 1-tap toolbar shortcut for "Paste AI Markdown" without even switching tools or long-pressing.
6. **Periodic Upstream Syncs**: Run `.\scripts\sync-upstream.ps1` whenever `shardulvs/xnotes-android` ships new releases (e.g., v0.9.12+), resolve any tiny `// [FORK:...]` hunks, re-run tests, and build a fresh APK.
