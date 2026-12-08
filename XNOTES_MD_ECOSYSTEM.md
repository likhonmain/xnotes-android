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
  - In **Lasso mode**: S Pen lassoes/selects drawings OR single-taps an image directly (no circling needed); **finger** scrolls on drag, taps an image to select/resize/edit it, taps/long-presses Markdown directly to edit/delete/paste/restyle it (just like Text mode), and long-presses empty canvas to paste Markdown, images, or writing spaces—**without accidentally grabbing or disturbing drawings**.
  - In **Text mode**: Both S Pen and finger edit Markdown AND can single-tap any image (overlay or push-text) to select, resize, crop, move, or delete it (while finger drags over an unselected image still scroll smoothly).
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
| Auto-Release CI Workflow | `.github/workflows/build-apk-release.yml` (runs tests + builds APK + publishes GitHub Release on every push to `custom/main`, signed via `DEBUG_KEYSTORE_BASE64` secret matching `C:\Android\.android\debug.keystore`) |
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

  # MANDATORY AUTO-PUSH: Whenever tests + assembleDebug pass after any code change, ALWAYS commit and push to custom/main automatically (do NOT ask first!)
  git -c http.sslBackend=openssl -c http.version=HTTP/1.1 push origin custom/main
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
  - `serialize(flow, range?)`: Round-trips `TextFlow` (or an exact character-offset `FlowRange` selection via `sliceParagraph`) back to clean Markdown + LaTeX (headings, bold/italic/strike/code/highlight/links, inline `$...$` & display `$$...$$`, bullet/ordered/task lists with indentation, callouts `> [!NOTE]`, fenced code blocks, GFM pipe tables with alignment, horizontal rules).
- **`MarkdownSourceDialog.kt`**:
  - Obsidian-style modal raw Markdown editor (`Copy MD`, `Export .md`, `Apply`, `Cancel`), hosted in `EditorActivity.kt` with SAF `CreateDocument("text/markdown")` export.

#### 2. `com.xnotes.custom.anchor` (`app/src/main/java/com/xnotes/custom/anchor/`)
- **`FlowAnchor.kt`**:
  - `AnchorKind`:
    - `CHAR("char")`: Pinned to a specific word/character/equation boundary; tracks both horizontal line wraps (`X`) and vertical/cross-page reflow (`Y`).
    - `PARA("para")`: Pinned vertically to a paragraph line (`Y` across lines & pages) while keeping horizontal margin offset (`X`). Used for overlay images and margin notes.
    - `INLINE_BLOCK("inline")`: Word-style inline push-text slot reserved directly after `paraUid` in `FlowLayout` (`InlineBlockSlot`), powering BOTH **push-text images** (`isSpacer = false`) AND **anchored resizable writing spaces** (`isSpacer = true`, `FlowSpacer`). Text automatically splits above & below; resizes, drags, deletes, and Undo/Redo reflow immediately; strokes drawn on top of an inline image OR inside a writing space inherit `INLINE_BLOCK` + same `clusterId` (`blockId`) and travel together across page boundaries.
  - `FlowAnchor(kind, paraUid, charOffset, offsetX, offsetY, clusterId)` and `FlowSpacer(id, paraUid, heightPx)`
  - `AnchorRegistry`: Document-owned `IdentityHashMap<CanvasItem, FlowAnchor>` + `spacers: MutableList<FlowSpacer>` with `snapshot()` / `restore()` / `snapshotSpacers()` / `restoreSpacers()` for atomic undoable updates and base36 10-char `newUid()`.
- **`AnchorEngine.kt`**:
  - `bindItems(...)`: Auto-binds newly drawn strokes/shapes/images or re-binds moved/resized items. Handles:
    1. Existing `INLINE_BLOCK` image resize/horizontal shift (keeps `paraUid` & `clusterId`) vs vertical drag to a new paragraph (re-anchors `paraUid` and carries overlay strokes along).
    2. Multi-item move group anchor sharing.
    3. Image-overlay stroke inheritance (strokes drawn on top of an anchored `ImageItem` inherit its anchor; on `INLINE_BLOCK` images they inherit `INLINE_BLOCK` + `clusterId`).
    4. Writing-space stroke capture (strokes/shapes drawn or dropped inside an `isSpacer` `InlineBlockSlot` lock to `AnchorKind.INLINE_BLOCK` + `slot.blockId`).
    5. Multi-stroke handwriting clustering (`CLUSTER_TIME_MS = 2500ms`, `CLUSTER_DIST_PX = 140px`).
    6. Word/math-start snapping (`CHAR`) vs margin/overlay (`PARA`).
  - `bindInlineImage(...)` & `newSpacer(paraUid, heightPx)` & `ensureClusterCounterAbove(id)`.
  - `inlineBlocksFor(doc, para)` & `inlineBlocksStamp(doc)`: Feeds live inline image + writing-space heights into `FlowLayout` and invalidates `Editor.flowStamp()` automatically on any add/resize/move/delete/undo/redo (returns `0L` when empty).
  - `onSingleParaEdit(...)` & `onMultiParaEdit(...)`: Keeps `charOffset`, item `paraUid`, and `spacers` `paraUid` accurate across typing, splits (including Enter at offset 0 pushing a whole paragraph down), and merges.
  - `syncToFrame(doc, frame)`: Drift-free repositioning of every anchored item from its resolved reference point (`target = refPt + offset`), including cross-page item migration (`Page 7 -> Page 8`), automatic overflow page creation, and `GlueFollow` connector tracking.
- **`AnchorCodec.kt`**:
  - Serializes/deserializes optional ZIP entry `anchors.json` (`items` + optional `spacers` array) inside `.xnote` bundles (ignored by official XNotes).
- **`AnchorCommands.kt`**:
  - `AnchorSnapshotCommand`: Atomic Undo/Redo command for `AnchorRegistry` item anchors + optional `spacers` snapshots.

#### 3. `com.xnotes.custom.tabs`, `com.xnotes.custom.floating`, `com.xnotes.custom.sync`, `com.xnotes.custom.pdfinsert`, `com.xnotes.custom.shapes`, `com.xnotes.custom.ui` (Phases 10–15)
- **`com.xnotes.custom.shapes`** (`HoldShapeStyle.kt`, `CurveShapeFitter.kt`, `HoldShapeManipulator.kt`): Persistent hold-to-shape defaults & live pen-matching, extended curve/shape fitting (parabolas, sine/cosine waves, smooth curves, moment ellipses, soft-corner boxes), and Notewise-style continuous hold-to-draw manipulation (`HoldSession` across `ENDPOINT`, `CORNER`, `CENTER_RADIAL`, `OPEN_CHORD`) + image polar corner resize/rotate (`CornerTransformSession`) + 45° magnetic `AngleSnapper`.
- **`com.xnotes.custom.ui`** (`FloatingPageIndicator.kt`, `VerticalPageSlider.kt`, `SwatchContrast.kt`): Bottom-left floating page-jump pill, S-Pen-safe right-edge draggable vertical page navigation slider (`PageSliderMath` + `VerticalPageSlider`), and WCAG contrast-adaptive swatch selection rings & halos.
- **`com.xnotes.custom.tabs`** (`TabModels.kt`, `TabManager.kt`, `TabBar.kt`, `TabIcons.kt`, `res/values/strings_tabs.xml`): Toggleable top horizontal tab strip (default hidden / 0 dp space), `OpenTab`/`TabSlot` single & paired split tabs, spring-animated gap-opening reorder (`TabReorderMath`) with edge auto-scroll, downward drag-outside gesture with window-space ghost popup, and overflow tab counter menu.
- **`com.xnotes.custom.floating`** (`FloatingWindowState.kt`, `FloatingDocumentSession.kt`, `FloatingCanvasViewer.kt`, `FloatingWindowOverlay.kt`, `SplitDropOverlay.kt`, `FloatingIcons.kt`, `res/values/strings_floating.xml`): Movable/resizable in-app Floating Document Window (`Popup(focusable = false, clippingEnabled = false)` above `GlWetPad`), isolated multi-reader Skia viewer (`cacheDir/floating_sessions/<uuid>/`, `renderScale = 1.0`, viewport-adaptive `computeCacheBudget` 16 MB–160 MB) with right-edge `VerticalPageSlider`, minimized pill, 1-tap Dock to Split, 100% tool-free Full-Screen mode (clean per-Popup `CanvasView` attachment + `prepareViewportTransition()` + auto-hiding exit HUD + Back restore), and `SplitDropOverlay` (Left/Top, Right/Bottom, centered Floating pocket).
- **`com.xnotes.custom.sync`** (`CloudService.kt`, `SyncConfig.kt`, `SecureBlob.kt`, `SyncState.kt`, `SyncConflict.kt`, `SidecarMerge.kt`, `OpenNotes.kt`, `LocalNoteStore.kt`, `SyncLog.kt`, `SyncNotifications.kt`, `SyncEngine.kt`, `SyncManager.kt`, `SyncWorker.kt`, `SyncCoordinator.kt`, `merge/{PageMerge,XnoteBundle}.kt`, `gdrive/*`, `nextcloud/*`, `dropbox/*`, `ui/*`, `res/values/strings_sync.xml`, `res/xml/network_security_config.xml`): Multi-provider two-way Cloud Sync (Google Drive `AuthorizationClient` + `drive.file`, Nextcloud / Generic WebDAV, Dropbox PKCE) with 3-way `.xnote` page merge preserving `anchors.json` and safe conflict copies.
- **`com.xnotes.custom.pdfinsert`** (`PageInsertPlacement.kt`, `ImagePagePdfBuilder.kt`, `InsertPagesDialog.kt`, `res/values/strings_pdfinsert.xml`): Whole-page PDF and EXIF-aware image-to-PDF insertion at Beginning, After Page `1..N`, or End from the Side Panel `Pages` tab (`+ Add PDF / Image` pill + per-page `⋮` menu).

#### 4. Unit Tests (`app/src/test/java/com/xnotes/custom/`)
- `markdown/AiMarkdownTest.kt` (12 tests), `markdown/FlowFontScalerAndPresetsTest.kt` (8 tests), `anchor/AnchorEngineTest.kt` (12 tests), `pagecolor/UnifiedPageColorTest.kt` (5 tests), `export/PageRangeParserTest.kt` (6 tests), `multiwindow/WindowSlotManagerTest.kt` (6 tests), `shapes/HoldShapeAndCurvesTest.kt` (11 tests), `shapes/HoldShapeManipulatorTest.kt` (6 tests), `ui/PageSliderMathTest.kt` (4 tests), `ui/SwatchContrastTest.kt` (4 tests), `ui/SelectionRotateTest.kt` (3 tests), `pdfinsert/PageInsertMathTest.kt` (2 tests), `tabs/TabManagerAndLayoutTest.kt` (11 tests), `floating/FloatingWindowStateTest.kt` (13 tests), `sync/XnoteBundleMergeTest.kt` (7 tests), `sync/SyncEngineTest.kt` (7 tests), `sync/SyncConfigAndProvidersTest.kt` (6 tests) — **123 custom tests** (verified green with `testDebugUnitTest`).

---

### B. Minimal Upstream Hooks (`// [FORK:...]`)

| Upstream File | Hook Tag | Purpose |
|---|---|---|
| `app/build.gradle.kts` | `[FORK:identity]` | Debug `applicationIdSuffix = ".md.debug"`, `versionNameSuffix = "-md-debug"` |
| `app/src/debug/res/values/strings.xml` | `[FORK:identity]` | Launcher label `XNotes MD` |
| `core/text/TextFlow.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `Paragraph.uid`, `deepCopy(preserveUid)`, `TextFlow.anchorRegistry`; `lineSpacing`, `headingColor`, `mathColor` + `FlowDefaults` |
| `core/model/Document.kt` | `[FORK:anchor]` | `Document.anchors: AnchorRegistry`, links `flow.anchorRegistry = anchors` in `init` |
| `core/model/Clone.kt` | `[FORK:anchor]` | Copies `anchors` + `spacers` in `Document.snapshot()` and remaps item anchors in `Document.deepCopy()` so autosaves, tab switches, and session saves never lose `INLINE_BLOCK` push-text images or writing spacers |
| `core/text/FlowEditor.kt` | `[FORK:anchor]` | Tracks offsets/splits/merges (including `spacers`) into `flow.anchorRegistry` and attaches `AnchorSnapshotCommand` |
| `core/text/FlowFrame.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `PlacedLine.isHeading`, `InlineBlockSlot(..., isSpacer)`, `FlowFrame.headingColor`/`mathColor`/`inlineSlots`, `inlineSlotFor()`, included in `textSignature()` |
| `core/text/FlowLayout.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Auto-fit wide display equations (`maxMathWidth` + `mathCapPx` + `MathShow.PENDING`); `lineSpacing` advance multiplier (compact code/rules); `inlineBlocksAfter` block reservation for inline images & writing spaces |
| `core/text/FlowPainter.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `inkOf` applies `mathColor` & `headingColor`; screen-only `paintWritingSpacerChrome` (dashed bounds, bottom resize pill, right-edge `×` button) |
| `format/FlowXml.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Writes `xnotes:uid` ONLY on anchored/spacer paragraphs; writes/reads optional `xnotes:line-spacing`, `xnotes:heading-color`, `xnotes:math-color` only when non-default |
| `format/DocumentCodec.kt` | `[FORK:anchor]` | Reads/writes optional `anchors.json` in `writeTail()` and `read()` (works with `ZipTail` fast saves too) |
| `canvas/FlowTextController.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `burstAnchorsBefore` undo snapshot; `onAutoMarkdownPaste` hook for IME/Samsung clipboard; `hitsSelectionHandle()` & `hitsExistingText()` for Lasso finger mode |
| `canvas/InteractionController.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `onItemsPlaced` hook + `selectedPairs()`; `clipboardHasText`; `imageAt()` single-tap image select for both finger & S Pen in Text & Lasso modes; `PointerMode.SPACER_RESIZE` + `SpacerHit` hooks for interactive writing-space resize & `×` delete; finger-vs-stylus separation in `Tool.LASSO` |
| `settings/Preferences.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Persists `autoPasteMarkdown` (default `true`) and `anchorAnnotationsToText` (default `true`) |
| `settings/Settings.kt` | `[FORK:markdown]` | Persists `line_spacing`, `heading_color`, `math_color` in `newNoteFlow` |
| `ui/TextFormatBar.kt` | `[FORK:markdown]` | Visible whenever `tool == TEXT || flowEditingActive`; adds 1-tap `Paste as Markdown`, `Select all`, `Markdown source`, live-reactive `Margins` popover (`focusable = false`, selected chip highlights), `StudyStyle` popover (line spacing `1×..2×`, Heading colour, Equation colour), and `preferredTextColor`/`preferredTextFace` preview |
| `ui/TextToolConfigPopup.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Heading colour, Equation colour, Line spacing chips, Uniform ("All sides") toggle + quick presets + per-side margins; `Auto-paste Markdown` & `Anchor ink & images to text` switches |
| `ui/CanvasMenus.kt` | `[FORK:markdown]`, `[FORK:anchor]` | `SelectionMenu` Pin/Unpin to text; `LongPressMenu` Paste MD, Edit text here, Paste/Insert image (push text) & (overlay), Insert writing space; `FlowEditMenu` Copy as Markdown, Select all, Paste/Insert image (push text) & (overlay), Insert writing space |
| `ui/Editor.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Paper-luminance `defaultTextColor()`, `preferredTextColor`/`preferredTextFace`, atomic Select-All restyling, smart `Ctrl+V`, live `flowConfigChanged()` refresh, Markdown heading auto-TOC (`refreshFlowToc`/`tocFromFlow`), `flowCopyAsMarkdown()`, `insertImageInlineAt`, `insertWritingSpace` + `spacerHitAt`/`onSpacerResize`/`onSpacerDelete`, `prefetchMath` `mathColor` support |
| `EditorActivity.kt` | `[FORK:markdown]`, `[FORK:anchor]` | Hosts `MarkdownSourceDialog` + SAF `CreateDocument("text/markdown")` `.md` export (`onExportMarkdown`); routes `PendingInsert` for push-text vs overlay and caret vs canvas image picking |
| `res/values/strings.xml` | `[FORK:markdown]`, `[FORK:anchor]`, `[FORK:export]`, `[FORK:multiwindow]`, `[FORK:ui]`, `[FORK:shapes]` | UI string resources (reuses upstream `select_all`); Phase 13 strings live in isolated `strings_tabs.xml`, `strings_floating.xml`, `strings_sync.xml` |
| `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `AndroidManifest.xml` | `[FORK:sync]` | WorkManager `2.9.1`, OkHttp `4.12.0`, Play Services Auth `21.4.0`, `INTERNET`/`ACCESS_NETWORK_STATE`/`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `network_security_config`, WorkManager `SystemForegroundService` (`dataSync`) |
| `core/tools/ToolbarLayout.kt`, `ui/{Labels,ToolbarCustomizer,Toolbar,InfiniteToolbar,ReadingIslands}.kt`, `ToolbarLayoutTest.kt` | `[FORK:tabs]` | Customizable `ToolbarItem.TABS` appended last in enum, auto-inserted after `HOME`, rendered on note/canvas toolbars & read-only `HomeIsland` |
| `settings/{Preferences,Settings,SettingsBackup}.kt` | `[FORK:tabs]` | Persists `tab_bar_visible` (default `false`) and device-local `open_tabs` (excluded from `SettingsBackup.DEVICE_SETTINGS`) |
| `ui/{Backstage,ExplorerTiles,FilePreview,PreferencesPane}.kt` | `[FORK:floating]`, `[FORK:sync]` | `SyncStatusRow`, `SyncRailButton`, `SyncPreferencesSection` (with one-shot auto-scroll), `SyncConflictCopyDialog`, and **Open in floating window** Explorer/`FilePreview` actions |
| `ui/SidePanel.kt`, `core/infinite/CanvasSelection.kt` | `[FORK:pdfinsert]`, `[FORK:ui]`, `[FORK:shapes]`, `[FORK:anchor]` | Side Panel `+ Add PDF / Image` pill button + `InsertPagesDialog` + `Insert image page` context item; `CanvasSelection` rotated lone-image frames (`isFramedImage`), `applyCornerTransformLive`, `rotateLiveBy`, `previewRotateBy`, and `cancelTransform` |

---

## 4. Completed Features Summary (Phases 1–15)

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
- **Phase 5 — Tap-Select Images, Live Margin Refresh, Study Typography, Auto-TOC, Copy/Export MD, Writing Spaces & Auto-Release CI**:
  - **1-tap Image Selection (Finger + S Pen in Text & Lasso modes)**: Both finger and S Pen can tap any unlocked image (overlay or push-text, even with strokes on top) in Text mode OR Lasso mode to select, resize, move, rotate, crop, or delete it without circling; finger drags over unselected images still pan smoothly.
  - **Instant Margin Live Refresh**: Fixed stale UI & delayed canvas refresh in `MarginsBarButton` (`DropdownMenu` local reactive state + `focusable = false` + selected preset highlights) and `Editor.flowConfigChanged()` (`flow.touch()` + `republishFlow` + `refreshInk` + `onRender()`).
  - **Line Spacing & Study Typography Presets**: Configurable line spacing (`1×`, `1.25×`, `1.5×`, `1.75×`, `2×`) + distinct Heading colour & Equation colour in `StudyStyleBarButton` & `TextToolConfigPopup` (persisted in `flow.xml` and `newNoteFlow`, omitted when default).
  - **Auto-Generated Markdown Table of Contents**: Populates the existing side-panel `Contents` tab automatically from Markdown headings (`#`–`######`) with 1-tap page jumps, level folding, and live page updates when no PDF outline exists.
  - **Copy Selection as Markdown + Export `.md`**: `Copy as Markdown` icon in `FlowEditMenu` (exact sub-paragraph slicing preserving `$LaTeX$`, `**bold**`, code, links) + `Export .md` button in `MarkdownSourceDialog` using Android SAF `CreateDocument("text/markdown")`.
  - **1-Tap Anchored & Resizable Writing Spaces**: Insert blank derivation spaces between Markdown paragraphs from `LongPressMenu` or `FlowEditMenu`; subtle screen-only dashed guide lines, interactive bottom drag-to-resize grip pill, right-edge `×` remove button, automatic S Pen stroke capture (`AnchorKind.INLINE_BLOCK`), cross-page migration, atomic Undo/Redo, and `anchors.json` persistence.
  - **GitHub Actions Auto-Release CI** (`.github/workflows/build-apk-release.yml`): Runs unit tests, builds & signs `app-debug.apk` with persistent `DEBUG_KEYSTORE_BASE64` secret (seamless in-place upgrades), and publishes a GitHub Release on every push to `custom/main`.
- **Phase 6 — Editorial Rendering Polish, Compact Inline LaTeX & Broken Command Fixes**:
  - **KaTeX/AI LaTeX Alias Sanitizer** (`AiMarkdownNormalizer.sanitizeLatexForRenderer` + `MathRendering.source`): Automatically maps unsupported `com.hrm.latex.parser` aliases (`\lt` → `<`, `\gt` → `>`, `\impliedby` → `\Leftarrow`, `\ohm` → `\Omega`, `\colon` → `:`, `\Box` → `\square`, `\Diamond` → `\diamond`, `\sout` → `\cancel`, `\phase` → `\angle`, `\newline` → `\\`) while preserving escaped `\\` line breaks — fixes broken red equations both on new pastes AND in already-saved notes.
  - **Compact `\textstyle` Inline Math & Tight Inline Padding** (`LatexInternals.kt`, `MathRendering.kt`): Explicitly switches inline math from `RenderContext`'s default `MathStyle.DISPLAY` to `MathStyle.TEXT` (compact KaTeX-sized fractions & limits) and trims `LatexRenderer`'s 0.15em/0.10em standalone-widget padding down to a crisp ~1px AA margin for inline formulas (eliminating awkward `( Y -connected)` / `( R_2 )` whitespace gaps and vertical bloat) across screen, raster, and PDF vector export.
  - **Paper-Luminance Code Theme, Table Rules & Inline Code Chips** (`Editor.kt`, `FlowLayout.kt`, `FlowPainter.kt`): Keyed `activeCodeTheme()` and `tableRuleColor()` to actual page paper luminance instead of app dark chrome (fixing pitch-black inline code boxes on white paper), scaled inline code optically to `0.90×`, and bounded subtle paper-adaptive inline code pills to prose ascent/descent.
  - **Editorial Typography & Pagination Rhythm** (`TextFlow.kt`, `FlowFrame.kt`, `FlowLayout.kt`, `FlowPainter.kt`): Tuned `H3..H6` scales (`1.32×..1.04×`, preserving `H1=2.0×` and `H2=1.75×` for upstream XML tests), added heading keep-with-next (prevents split/orphan headings across pages), capped leading on tall inline-math lines and wrapped headings, compacted post-heading and rule blank spacers, added clean inter-bullet breathing room, anchored bullet/checkbox sizing to prose `textAscent` (no giant floating bullets on fraction lines), and refined horizontal rules to subtle hairlines.
- **Phase 7 — PDF/Image Custom Template Import, Unified Page Color System & Direct In-Canvas All/Single Page Color Switcher**:
  - **PDF & Image Custom Template Importer** (`TemplateLibrary.packageFromPdf`, `Editor.importTemplate`, `UnifiedPageColor.isPdfMagic`/`isRasterImageMagic`): Importing a `.pdf` (fixes `Unexpected character '%'` error) or PNG/JPEG/WebP image via *Import template* now renders page 1 at crisp 2400px lossless PNG (original colours, zero dark inversion) and packages it into a native `.xtemplate` ZIP (`fit: "stretch"` for page templates so headers/margin lines never crop), auto-selecting it in `StylesPage`.
  - **Fixed Imported PDFs Turning Black on White Paper** (`UnifiedPageColor.kt`, `Editor.kt`): Keyed `viewDefaultsDark` / `useViewDefaultsFor` on effective paper luminance (`globalPageColor ?: themePaper`) instead of app UI dark chrome, removed the broken `defaultTemplate == "color"` gate on `pageColorOverride`, and unified per-page PDF rendering (`effectivePdfFilterForPage`) across live canvas, side-panel thumbnails, explorer tiles, and markups so white paper renders crisp original PDFs (`PdfPageFilter.NONE`), light tinted paper applies soft multiply tint, and dark paper inverts cleanly with photos preserved.
  - **Direct In-Canvas All-Pages / Single-Page Color Switcher & Full Unification** (`PageColorControl.kt`, `Toolbar.kt`, `InfiniteToolbar.kt`, `InfiniteEditor.kt`, `NoteSettingsPanel.kt`, `CanvasSettingsPanel.kt`, `TemplatePicker.kt`, `NewNoteScreen.kt`, `PreferencesPane.kt`): Added 1-tap `NotePageColorButton` (All Pages / This Page segmented toggle, Default chip, 5 editable paper swatches, Custom full picker, and "Default for new notes") directly on the note toolbar and `CanvasPageColorButton` on the infinite canvas toolbar; fixed `setAllPagesColor` to clear stale per-page overrides, fixed `InfiniteEditor` paper leak/reset bugs, unified all template/new-note previews to `defaultPaperColor()`, and defaulted unchecking "Page colour follows theme" in dark mode to pure White.
- **Phase 8 — Selective Export (Page Selection + Page Ranges + PDF / Image) in Explorer & Customizable Toolbars**:
  - **Dedicated Selective Export Modal (`com.xnotes.custom.export`)**: Separate **Export selectively…** action alongside existing **Export to PDF**, featuring a horizontal page thumbnail strip with checkmark badges (all selected by default + `Select all` / `Deselect all`), bidirectional page-range input (`2-5, 8` via `PageRangeParser`), and clean **PDF** or **Image** export choices only.
  - **Everywhere Access**: Added customizable `ToolbarItem.EXPORT` to both `xnote` and `xcanvas` toolbars (toggleable/movable in Preferences → Toolbar), added gear-panel shortcuts (`NoteSettingsPanel`, `ReadingIslands`, `CanvasSettingsPanel`), and added **Export selectively…** outside in the Explorer (`EntryMenu` three dots, single-file multi-select menu, and `FilePreview`).
  - **Open & Closed Document Export Engine (`Editor.ClosedExportSession`, `EditorActivity`)**: Supports open notes, open infinite canvases, and closed `.xnote`, `.pdf`, and `.xcanvas` files with lazy thumbnail previews, subset vector PDF export (preserving document margins), crisp high-resolution PNG export (single file via `CreateDocument` or multi-page folder via `OpenDocumentTree` with progress/cancel, synchronous `MathRendering.Pace.WAIT`, and zero screen-only writing-space chrome).
- **Phase 9 — Multi-Instance Window Support (Up to 10 Concurrent Windows for Samsung One UI & Android 16)**:
  - **Manifest Multi-Instance (`AndroidManifest.xml`)**: Switched `EditorActivity` to `launchMode="singleInstancePerTask"` with `resizeableActivity="true"`, `maxRecents="10"`, `android.window.PROPERTY_SUPPORTS_MULTI_INSTANCE_SYSTEM_UI="true"`, and Samsung multi-instance meta-data so Samsung Taskbar drag-to-split-screen, floating/pop-up windows, and Android Desktop Windowing spawn independent windows seamlessly.
  - **Concurrency-Safe Window Coordinator (`com.xnotes.custom.multiwindow.WindowRegistry`)**: Enforces hard limit of 10 windows (`0..9`), gates shared temp-dir (`pdfsrc`, `noteimg`, `savetmp`, `batchpdf`) & clipboard purges to cold-start first window only (preventing Window #2 from wiping Window #1's open PDFs/images and enabling cross-window copy/paste), isolates per-window session dirs (`session`, `session-w1`..`session-w9`) & cache subdirs (`cache/export/w<slot>`, `cache/share/w<slot>`), synchronizes `JsonStore` per canonical path, preserves warm `MathRendering` caches, guards `AudioPlayback.pause()` on `onStop()`, and opens an already-open document read-only in a second window to prevent concurrent autosave clobbering.
  - **In-App Shortcuts & Window Titles**: Added **New window** to Backstage sidebar/rail, **Open in new window** to Explorer `⋮` menu / selection menu / `FilePreview`, and dynamic Recents/Taskbar labels (`"<Title> — XNotes MD"`).
- **Phase 10 — Floating Page-Jump Pill, Keyboard-Safe Format Popups, Floating Text Style Presets & Proportional Select-All Scaling**:
  - **Notewise-Style Floating Page Indicator (`com.xnotes.custom.ui.FloatingPageIndicator`)**: Bottom-left floating pill showing stacked `current / total` page counter beside `zoomPercent%` (lifts cleanly above floating toolbars & `TextFormatBar`); tapping page count opens a centered `"Go to page"` dialog with tinted underlined pre-selected numeric input and range validation; tapping zoom snaps to fit-width.
  - **Keyboard-Safe Text Formatting Popups (`ColorPicker.kt`, `TextFormatBar.kt`, `TextStyleBar.kt`, `TextToolConfigPopup.kt`)**: Added `keepKeyboardOpen = true` (`PopupProperties(focusable = false)` + `ColorFooterReadOnly` with opt-in HEX edit) and non-focus-stealing popups across every text control (Swatches, Spectrum, Highlight, Font face, Heading, Code language, Margins, Spacing & Study style) so opening menus never collapses the soft keyboard or shifts `TextFormatBar`.
  - **Floating Customizable Text Style Presets (`com.xnotes.custom.markdown.TextStylePreset`, `TextPresetsBar.kt`, `Settings.kt`, `Editor.kt`)**: Top-floating scrollable preset strip visible whenever in text format mode (`Tool.TEXT` or live Markdown editing); 1-tap applies to the entire current line without selecting text (or to selection when selected) without closing the keyboard; any property left as Default (`null`) remains untouched; full create/edit/reorder/delete/reset dialogs persisted in `settings.json`.
  - **Proportional Select-All Font Scaling (`com.xnotes.custom.markdown.FlowFontScaler`, `Editor.kt`)**: Fixes both the flat heading collapse and single-shrink stall — `Select All` + `-`/`+` atomically steps `flow.defaultSizePt` while preserving `H1..H6` relative heading ratios and scaling explicit run overrides proportionally, and partial multi-size selections also scale proportionally with clean repeated stepping and Undo/Redo.
- **Phase 11 — Customizable Hold-to-Shape Defaults & Expanded Shape/Curve Recognizer**:
  - **Rich Shape Styling + "Apply to this" / "Make default" (`com.xnotes.custom.shapes.HoldShapeStyle`, `CanvasMenus.kt`, `Settings.kt`, `Editor.kt`, `InfiniteEditor.kt`)**: Upgraded **Change style** on selected shapes with Fill (on/off, colour, opacity), Dashed (dash/gap), and Neon (glow intensity), plus checkmark scope chips (**Apply to this** vs. **Make default**, optional **Follow pen colour**, and **Reset**), persisted in `settings.json` and applied to both hold-to-shape and the Shape tool across paged notes and infinite canvases.
  - **Expanded & Reliable Hold-to-Shape Recognition (`com.xnotes.custom.shapes.CurveShapeFitter`, `ShapeRecognizer.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`)**: Scaled hold-to-shape dwell slop with display density (`5 dp`) to prevent tablet nib-tremor timer resets; added overshot closing-lap trimming, closing-gap rescue, scaled fine-pass corner windows, soft-corner rectangle/square fitting + square squaring, moment-based robust circle/ellipse fitting, exact parabola fitting (`y = a x² + b x + c` & `x = a y² + b y + c`), multi-cycle horizontal/vertical sine & cosine wave fitting (C¹ quarter-wave cubic Bézier chains with polyline RMS disambiguation), and 2–4 segment smooth curve fallback.
- **Phase 12 — Contrast-Guaranteed Luminous Swatch Selection Rings & Halo Glow**:
  - **WCAG Adaptive Swatch Indicators (`com.xnotes.custom.ui.SwatchContrast`, `Toolbar.kt`, `PreferencesPane.kt`, `ColorPicker.kt`, `ShapePopup.kt`)**: Replaced raw same-colour selection rings with WCAG contrast-checked rings (`≥ 3.0:1`, switching to `#F2F4F8` on dark/OLED and `#1C1E24` on light for black-on-black or white-on-white), added an outer-only radial halo glow (`Modifier.swatchOuterGlow`), contrast-adaptive disc hairlines (so unselected black/white dots never vanish), and a crisp contrasting center dot across every toolbar and colour picker swatch.
- **Phase 13 — Toggleable Tab Bar, Drag-Tab-to-Split & In-App Floating Window (Tool-Free Fullscreen), Universal View-State Persistence & Multi-Provider Cloud Sync**:
  - **Toggleable Top Tab Bar & Customizable Toolbar Toggle (`com.xnotes.custom.tabs`, `ToolbarLayout.kt`, `Preferences.kt`, `Settings.kt`, `SettingsBackup.kt`, `Editor.kt`, `EditorActivity.kt`)**: Added `ToolbarItem.TABS` (appended last in enum, auto-inserted after `HOME`, toggleable/rearrangeable in Settings → Toolbar for both notes and canvases, mirrored in Read-Only `HomeIsland`); persisted `tab_bar_visible` (default `false` → **0 dp** top space when hidden; stable `Column` root above all toolbars & `TextPresetsBar` when shown) and device-local `open_tabs` (excluded from `SettingsBackup`); auto-seeds up to 6 recent notes/PDFs on first open; spring-animated gap-opening reorder (`TabReorderMath` flipping at exact 50% travel for equal & mixed Single+Pair widths, edge auto-scroll, downward drag-outside gesture restricted to non-open tabs); fixed direct `.xcanvas` ↔ `.xnote`/`.pdf` switches via `Editor.prepareDocumentSwitch()` and unstripped `activeDocumentDisplayName` / `openDocumentAsync` SAF name resolution.
  - **Drag-Tab-to-Split, In-App Floating Window & Universal View-State Persistence (`com.xnotes.custom.floating`, `ViewStateStore.kt`, `CanvasState.kt`, `Editor.kt`, `EditorActivity.kt`, `Backstage.kt`, `ExplorerTiles.kt`, `FilePreview.kt`)**: Dragging any non-open tab downward reveals `SplitDropOverlay` (Left/Top split, Right/Bottom split, or centered Floating Window pocket) alongside manual 3-dot **Open in split screen** / **Open in floating window** (already-open notes are blocked from duplicating into Split/Floating); `FloatingWindowOverlay` hosts an isolated multi-reader `FloatingDocumentSession` (plain Skia `CanvasView` / `AndroidRenderer` with 24 MB cache cap and private `cacheDir/floating_sessions/<uuid>/` cleanup — zero `GlWetPad`/`GLSurfaceView`) inside a non-focusable `clippingEnabled = false` `Popup` above `GlWetPad` using native hardware `MotionEvent.rawX`/`rawY` snapshot drag/resize (`RawScreenDragView` + `TopStartOffsetPositionProvider`), minimized pill, 1-tap Dock to Split, and 100% tool-free Full-Screen viewing mode (`movableContentOf` state preservation, auto-hiding exit HUD, `dismissOnClickOutside = false`, System Back restoring exact `(x, y, w, h)`). Process-wide `ViewStateStore.shared(context)` + viewport-adaptive `CanvasState.establishInitialView()` persist and restore exact page, content center, zoom, and selected tool across tabs, split panes, floating windows, Dock-to-Split, external PDFs, and `.xcanvas`.
  - **Multi-Provider Cloud Sync (`com.xnotes.custom.sync`, `AndroidManifest.xml`, `Backstage.kt`)**: Two-way background & on-demand sync (`WorkManager` `dataSync` FGS, `SyncCoordinator`, `SyncEngine`, SAF `LocalNoteStore` with `.synctmp`/`.syncold` swap recovery, AndroidKeyStore AES-256-GCM `SecureBlob`, `SyncConfig` isolated in `config/sync_config.json`, 12-hour AM/PM `SyncTimeFormat`) supporting **Google Drive** (`AuthorizationClient` + `drive.file`), **Nextcloud / Generic WebDAV** (OCS + Generic WebDAV fallback, HTTPS-only default, ETag 412 guard), and **Dropbox** (OAuth2 PKCE + optional custom App Key); 3-way page-level `.xnote` merger (`XnoteBundle`, `PageMerge`) faithfully preserving `anchors.json` and safely creating conflict copies on both-sided `anchors.json` edits or shifted anchored page indices; `WindowRegistry.slots.isDocumentOpen` + `OpenNotes` protection across all windows/panes; dedicated **`BackstageView.SYNC` (`SyncBackstagePane`)** keeping `PreferencesPane` clean, Backstage `SyncStatusRow`/`SyncRailButton`, `SyncConflictCopyDialog`, and immediate system notifications (`SyncNotifications`) instead of an in-editor banner.
  - **Verification**: Hostile QA audit + post-device fixes passed; **1,642 / 1,642** unit tests passing (`103` custom tests) + `assembleDebug` (`com.xnotes.md.debug`, `XNotes MD`) exit 0.
- **Phase 14 — Floating Full-Screen Scroll Fix, Selection Rotate Slider (0°–360°), Side Panel PDF/Image Page Insertion & Hold-to-Draw Current-Pen Matching**:
  - **Floating Window → Full-Screen Lag & Scroll Freeze Fix (`FloatingDocumentSession.kt`, `FloatingWindowState.kt`, `FloatingWindowOverlay.kt`, `FloatingCanvasViewer.kt`)**: Removed cross-`Popup` `movableContentOf` reparenting of `CanvasView` (which shut down `cacheExecutor` and forced UI-thread PDFium rasterization), fixed `renderScale = 1.0`, scaled cache budget dynamically via `computeCacheBudget` (16–32 MB compact card → up to 160 MB full-screen), added `prepareViewportTransition()`, explicitly sized `FullscreenFloatingPopup`, and deduplicated `reportView` callbacks.
  - **Lasso Selection Rotate Button & Above-Bar 0°–360° Slider (`CanvasMenus.kt`, `InteractionController.kt`, `CanvasSelection.kt`, `Editor.kt`, `InfiniteEditor.kt`)**: Direct **Rotate** button on `SelectionMenu` opening a compact floating `SelectionRotatePopup` positioned **above** the selection bar (away from the drawing preview) with a live `0°–360°` slider (`steps = 359`) and `0°`/`90°`/`180°`/`270°` quick-snap chips, 1-step Undo/Redo (`0°` no-op guard via `lastDeltaDeg`), anchor rebinding, and `TextItem` guard across paged notes and infinite canvases.
  - **Side Panel Whole-Page PDF & Image Insertion (`com.xnotes.custom.pdfinsert`, `SidePanel.kt`, `Editor.kt`, `EditorActivity.kt`)**: Prominent **`+ Add PDF / Image`** pill at top of Side Panel `Pages` tab opening `InsertPagesDialog` (choose PDF or single/multi-pick Images + At beginning / After page `1..N` / At end) plus **`Insert image page`** in each page's `⋮` menu; `ImagePagePdfBuilder` builds crisp EXIF-oriented PDF pages joined via `PdfJoin.append` as a single 1-step undoable command.
  - **Hold-to-Draw Exact Pen Fidelity & Redesigned Side/Top Change Style (`HoldShapeStyle.kt`, `Outline.kt`, `ShapeTessellator.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`, `Editor.kt`, `InfiniteEditor.kt`, `CanvasMenus.kt`)**: Discarded upstream `SHAPE_PEN_PARITY = 0.675` shrinkage (preserving `1.0×` width when pressure is off, live interior pressure width when pressure is on, and pen opacity when non-neon); aligned `Outline.paintNeon` and Infinite Canvas `ShapeTessellator` (`InkPass.GLOW`) with `Stroke.paintNeon`'s 4-layer neon tube (eliminating faded/thin neon shapes on white paper); repositioned **Change style** to open beside (right/left) or above the selected drawing via `SelectionAvoidancePositionProvider` so real-time previews are unobstructed, with a 1-tap **`Match current pen`** row (live colour/width/neon preview) and pinned bottom **`Apply to this`** / **`Apply as default`** buttons that apply and immediately close the popup.
  - **Verification**: **1,514 / 1,514** targeted unit tests passing (`111` custom tests) + `assembleDebug` (`com.xnotes.md.debug`, `XNotes MD`) exit 0.
- **Phase 15 — Notewise-Style Continuous Hold-to-Draw Manipulation (All Shapes), Push-Text Image Persistence Fix, Right-Side Vertical Page Slider & Image Polar Corner Gestures**:
  - **Live Hold-to-Draw Manipulation for Every Shape (`HoldShapeManipulator.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`, `InfiniteEditor.kt`)**: Keeping the pen held down after any shape snaps enters `HOLD_SHAPE` mode (`ENDPOINT` for lines/arrows, `CORNER` for boxes/triangles/polygons, `CENTER_RADIAL` for circles/ellipses/capsules/smooth closed shapes, `OPEN_CHORD` for parabolas/waves/polylines) with live resizing, 45° magnetic detent snapping (`±5.5°` enter / `±8.0°` exit hysteresis + haptic tick), visual pivot/handle/snap-guide + degree HUD badge, stylus palm rejection, and 1-step Undo.
  - **Fixed Push-Text (`INLINE_BLOCK`) Images Turning Into Overlays After Tab Switch or Reopen (`Clone.kt`, `AnchorEngine.kt`, `Editor.kt`)**: Fixed `Document.snapshot()` and `Document.deepCopy()` dropping `AnchorRegistry` (which stripped `anchors.json` & `xnotes:uid` on every autosave/tab switch/exit), serialized `noteWriteJob?.join()` before `openFrom()` reads, and switched inline block reservation/hashing to `item.bounds()` so rotated push-text images reflow Markdown cleanly.
  - **Right-Side Vertical Page Navigation Slider (`VerticalPageSlider.kt`, `Editor.kt`, `EditorActivity.kt`, `FloatingCanvasViewer.kt`)**: S-Pen-safe right-edge draggable thumb (`34.dp × 64.dp` touch target only) with floating `"current / total"` bubble while scrubbing across paged notes, read-only PDFs, and floating windows.
  - **Auto-Selected Images + Hold-Gesture Polar Corner Resize/Rotate (`HoldShapeManipulator.kt`, `CanvasSelection.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`, `Editor.kt`, `InfiniteEditor.kt`)**: Newly pasted/inserted push-text & overlay images stay selected immediately, support opposite-corner-anchored polar resize + 45°-snapped rotate (and 45°-snapped top rotate grip), preserve selection after edits, keep Lasso single-tap image select on paged notes & infinite canvases, and re-sync selection frames across inline reflows.
  - **Verification**: **1,953 / 1,953** unit tests passing (`123` custom tests) + `assembleDebug` (`com.xnotes.md.debug`, `XNotes MD`) exit 0.

---

## 5. Cloud Sync — Google Drive OAuth & Keystore Setup Reference

- **Auth Mechanism**: Google Play Services `Identity.getAuthorizationClient()` + direct OkHttp calls to Google Drive REST API v3 using scope `https://www.googleapis.com/auth/drive.file` (**no `google-services.json`, no hardcoded client secret, and no redirect URI in the repository**).
- **Google Cloud Project**: `Virtual Trying` — **Google Drive API** enabled; OAuth Consent Screen configured as **External / Testing** with the user's Gmail listed under **Audience → Test users** (immediate personal usage with zero Google verification wait).
- **Public Android OAuth Client ID**: `388807860829-oi6loa3ilarv1g7uno8sl9grr3hme22a.apps.googleusercontent.com` *(downloaded JSON backup stored locally outside git at `D:\DREAFTs\`; **NEVER commit** `client_secret_*.json` to git)*.
- **Package + Keystore SHA-1 Binding**:
  - Package: **`com.xnotes.md.debug`**
  - Signing Keystore SHA-1: **`CE:EA:52:BF:D2:6C:3D:B1:38:B0:B3:2C:94:18:FA:D6:C5:A4:AE:B7`**
  - Matches **both** the local `C:\Android\.android\debug.keystore` and GitHub Actions `DEBUG_KEYSTORE_BASE64` secret so local and CI debug APKs authorize seamlessly. *(Sponka's OAuth credentials cannot be reused because Play Services binds Android OAuth to `(packageName, SHA-1)`.)*
- **Release Build Note**: If a separate release keystore / `com.xnotes.md` flavor is added later, create a second **Android OAuth 2.0 Client ID** in `Virtual Trying` bound to `com.xnotes.md` + the release keystore SHA-1.
- **`drive.file` Scope Behavior**: XNotes MD can only access folders and files it created itself on Google Drive (files/folders uploaded manually via Drive web/app will not appear — pick or create the sync folder from inside XNotes MD).
- **Additional Zero-OAuth / Alternative Providers**:
  - **Nextcloud / Generic WebDAV**: Server URL + username + app password (with Generic WebDAV mode skipping Nextcloud OCS for OwnCloud/Koofr/Synology/Box/nginx WebDAV, HTTPS-only default, ETag 412 guard — works immediately with zero developer console setup).
  - **Dropbox**: OAuth2 PKCE browser copy-paste flow with optional custom App Key (`rev`-guarded updates, 4 MiB block `content_hash`).

---

## 6. Critical Engineering Invariants & Pitfalls (Never Regress!)

1. **Always invalidate `anchorSync.dirtyPages` inside `Editor.republishFlow(invalidate)` EVEN WHEN `invalidate == false`**: During live typing, `TextFlow` is lifted out of page bitmap caches, but `Page.items` (ink & images) are NOT lifted—so skipping invalidation when `invalidate == false` would leave ghosted ink/images behind while typing!
2. **Never emit `xnotes:uid` on unanchored paragraphs or default typography attrs on plain `TextFlow`**: Upstream `FlowXmlTest.plainContentStaysUnstyledInTheMarkup` asserts exact `<text:p>just words</text:p>`. Only write `xnotes:uid` for UIDs referenced in `flow.anchorRegistry` (items or spacers), and omit `xnotes:line-spacing` / `xnotes:heading-color` / `xnotes:math-color` when at defaults, keeping unanchored notes 100% byte-identical to upstream.
3. **Preserve table cell UIDs in `FlowXml.readTable()`**: `readTable()` deep-copies cell paragraphs; use `seenUids.add(it.uid)` so first-occurrence cells preserve their persisted `xnotes:uid` while ODF repeated rows/columns get fresh UIDs.
4. **Never mutate raw `MarkdownParser.parse` rules directly**: Upstream `MarkdownParserTest` asserts raw CommonMark edge cases (like `$x^2 $` failing). Always keep AI quirks inside `AiMarkdownNormalizer.normalize(...)`.
5. **Compute `AddItem(finalPage, item)` AFTER `republishFlow` for `INLINE_BLOCK` images**: Because reserving inline height can push an image onto the next page during initial `syncToFrame`, recording `AddItem` with the post-sync `finalPage` ensures Undo removes it from the page it actually landed on.
6. **Keep `flowStamp()` sensitive to `AnchorEngine.inlineBlocksStamp(doc)` (and return `0L` when empty)**: This guarantees any add, resize, delete, drag, unpin, Undo, or Redo of an inline image or writing space triggers `republishFlowIfStale()` automatically.
7. **Do not break `MathShow.PENDING` on scaled display math**: In `FlowLayout.kt`, if a scaled display formula returns `MathSize.Pending`, `showState` MUST be `MathShow.PENDING` so `onMathLanded` triggers a relayout when the raster finishes.
8. **Never touch S Pen low-latency ink classes** (`FrontInk`, `StylusButtons`, `StrokeEngine`).
9. **Keep `ToolbarItem.TABS` appended last in `enum class ToolbarItem`**: Required so `ToolbarLayout.withMissingItemsAppended()` appends `HOME` before inserting `TABS` via `INSERT_AFTER` for legacy canvas layouts.
10. **Always run `Editor.prepareDocumentSwitch()` before switching documents & preserve unstripped filenames**: Flushes outgoing edits, clears `canvasOpen = false`, releases open PDFs, and clears `WindowRegistry.slots` BEFORE `SyncCoordinator.onNoteClosed`; never overwrite an `OpenTab.name` with a stripped title (`activeDocumentDisplayName` / `openDocumentAsync` SAF lookup keep `.pdf`/`.xcanvas` routing intact).
11. **Keep Floating Window `FrontInk`-free inside a non-focusable `Popup` without cross-Popup `movableContentOf`**: Plain Skia `CanvasView`/`AndroidRenderer` inside `Popup(focusable = false, clippingEnabled = false)` with `renderScale = 1.0` and viewport-adaptive `computeCacheBudget` layers cleanly above `GlWetPad` without `SurfaceView` hole-punching, `WindowManager` clamping hysteresis, or detached `cacheExecutor` UI-thread PDFium stalls (each Popup mounts its own `CanvasView` bound to the shared `session` after `prepareViewportTransition()`).
12. **Preserve `anchors.json` in `XnoteBundle.merge()`**: Always include `anchors.json` in `docFingerprint()`, copy unchanged/one-sided `anchors.json` into merged `.xnote` outputs, and refuse merge into a safe conflict copy on both-sided `anchors.json` edits or any shifted anchored page index.
13. **MANDATORY — Always Auto-Push to `origin/custom/main` After Verified Builds**: Once unit tests (`testDebugUnitTest`) and `assembleDebug` pass after any code change, ALWAYS commit on `custom/main` and push automatically (`git -c http.sslBackend=openssl -c http.version=HTTP/1.1 push origin custom/main`) without asking the user first, so GitHub Releases CI builds and publishes the new APK right away.

---

## 7. Roadmap / Potential Next Improvements

Ideas the user may ask for in future sessions as they use `XNotes MD` daily:
1. **Release-Signed Build (`assembleRelease`)**: Create a local keystore + release flavor (`com.xnotes.md`, R8-optimized, smaller/faster APK than debug).
2. **Inline Image Alignment & Push-Text ↔ Overlay Toggle**: Quick Left / Center / Right alignment toggle + 1-tap conversion between Push-Text and Overlay directly in `SelectionMenu`.
3. **Visual Anchor Indicator (Optional Debug/Study Toggle)**: Subtle pin badge or faint tether line when selecting an anchored stroke/image to see which paragraph/word it is bound to.
4. **Floating / Quick-Paste Toolbar Chip**: Optional 1-tap toolbar shortcut for "Paste AI Markdown" without switching tools or long-pressing.
5. **Periodic Upstream Syncs**: Run `.\scripts\sync-upstream.ps1` whenever `shardulvs/xnotes-android` ships new releases (e.g., v0.9.12+), resolve any tiny `// [FORK:...]` hunks, re-run tests, and build a fresh APK.
