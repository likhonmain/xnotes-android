# XNotes MD — Progress & Edit Log (`PROGRESS.md`)

> **Purpose:** Complete chronological record of every phase, commit, bug fix, feature, and modified file in **XNotes MD** so any AI assistant (or developer) starting a fresh session immediately understands the full project context, architecture, build commands, and exact current state.
>
> **Companion Blueprint:** See [`XNOTES_MD_ECOSYSTEM.md`](./XNOTES_MD_ECOSYSTEM.md) for deep architecture details, user device workflow (Galaxy Tab S9 + S Pen), and upstream sync instructions.

---

## 1. Quick Orientation (Start Here in a Fresh Session)

| Item | Value |
| :--- | :--- |
| **Local Repo Root** | `d:\Antigravity\Xnotes-integration\xnotes-android` |
| **GitHub Fork (`origin`)** | `https://github.com/likhonmain/xnotes-android` |
| **Upstream (`upstream`)** | `https://github.com/shardulvs/xnotes-android` (MIT License, v0.9.11 base) |
| **Branches** | `master` = clean upstream mirror (never edit directly) · `custom/main` = active fork branch · `fix/*` = isolated upstream PR branches off `master` |
| **App Package / Label** | `com.xnotes.md.debug` / **XNotes MD** (installs side-by-side with official XNotes) |
| **Local APK Output** | `app/build/outputs/apk/debug/app-debug.apk` |
| **Auto-Release CI** | `.github/workflows/build-apk-release.yml` — runs unit tests, builds & signs APK with persistent `DEBUG_KEYSTORE_BASE64`, and publishes to [GitHub Releases](https://github.com/likhonmain/xnotes-android/releases) on every push to `custom/main` |
| **Reference Webapp** | `D:\Deepseek\Markdown` (`https://likhonmain.github.io/markdown-render-studio/`) |
| **Upstream Sync Script** | `.\scripts\sync-upstream.ps1` (see `SYNC_UPSTREAM.md`) |

### Mandatory Local Build & Test Commands (Windows PowerShell)

```powershell
# 1. Always set JDK 17 first (default system Java may be 11, which AGP rejects)
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.8-hotspot'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
Set-Location 'd:\Antigravity\Xnotes-integration\xnotes-android'

# 2. Run unit test suite (custom + affected upstream suites)
.\gradlew.bat testDebugUnitTest --tests "com.xnotes.custom.*" --tests "com.xnotes.canvas.*" --tests "com.xnotes.format.*" --tests "com.xnotes.core.model.*" --tests "com.xnotes.core.text.*" --no-configuration-cache

# 3. Build side-by-side debug APK
.\gradlew.bat assembleDebug --no-configuration-cache

# 4. ALWAYS commit & push to GitHub once unit tests + assembleDebug pass (NO need to ask first; triggers Release CI)
#    Uses OpenSSL TLS backend + HTTP/1.1 to avoid Windows schannel SEC_E_UNTRUSTED_ROOT & HTTP/2 resets
git -c http.sslBackend=openssl -c http.version=HTTP/1.1 push origin custom/main
```

---

## 2. Current Snapshot

- **Last Code Commit:** Phase 17 (BrokenNote) — Nectarlink-Grade Optical AGSL Liquid Glass, Zero-Lag Scroll & Floating Toolbar Fix, Redesigned Spring TabBar, Pen Neon + Opacity Fix, and Live Liquid Glass Settings + Reset to Default (2026-12-27).
- **Completed Phases:** Phases 1–17 + CI Auto-Release.
- **Test Status:** **1,611 / 1,611** targeted unit tests passing (`testDebugUnitTest` across `custom.*` [129], `canvas.*`, `format.*`, `core.model.*`, `core.text.*`, `settings.*`, `platform.*` — exit 0, 0 failed, 0 skipped).
- **Build Status:** `assembleDebug` passing (`com.xnotes.md.debug`, `XNotes MD`, exit 0).
- **Custom Isolated Packages:**
  - `com.xnotes.custom.markdown` — AI Markdown/LaTeX normalizer, KaTeX alias sanitizer, serializer, raw Markdown editor dialog, proportional font scaler (`FlowFontScaler.kt`), floating customizable text style presets (`TextStylePreset.kt`, `TextPresetsBar.kt`)
  - `com.xnotes.custom.ui` — Notewise-style floating page-number pill & "Go to page" jump dialog (`FloatingPageIndicator.kt`), right-edge S-Pen-safe draggable vertical page navigation slider (`VerticalPageSlider.kt`), WCAG contrast-adaptive swatch rings & outer halo glow (`SwatchContrast.kt`)
  - `com.xnotes.custom.shapes` — Persistent hold-to-shape default style (`HoldShapeStyle.kt`, including live `ActivePenStyle` & `followPenStyle`), extended curve/closed-shape fitter (`CurveShapeFitter.kt`), and live Notewise-style continuous hold-to-draw + image polar corner resize/rotate & 45° magnetic detent snapper (`HoldShapeManipulator.kt`)
  - `com.xnotes.custom.pdfinsert` — Whole-page PDF & image insertion placement math (`PageInsertPlacement.kt`), EXIF-aware lossless/downsampled image-to-PDF builder (`ImagePagePdfBuilder.kt`), and Side Panel insert modal (`InsertPagesDialog.kt`)
  - `com.xnotes.custom.anchor` — Flow-anchored ink, images, writing spaces, cross-page migration, `.xnote` sidecar persistence
  - `com.xnotes.custom.pagecolor` — Unified page-color & PDF filter resolver + PDF/image magic-byte detector
  - `com.xnotes.custom.export` — Page-range parser/formatter (`PageRangeParser.kt`) & Selective Export modal dialog (`SelectiveExportDialog.kt`)
  - `com.xnotes.custom.multiwindow` — Multi-instance slot manager, hard cap of 10 windows, open-document conflict guard & launcher (`WindowRegistry.kt`)
  - `com.xnotes.custom.tabs` — Toggleable top horizontal `TabBar` (default hidden / 0 dp space), `OpenTab` / `TabSlot` models, pure immutable `TabManager` (single & paired split tabs, recent seeding, colour codes, per-tab reading state), spring-animated gap-opening reorder (`TabReorderMath`) with edge auto-scroll & drag-down-outside hooks, self-contained `TabIcons`
  - `com.xnotes.custom.floating` — Movable/resizable in-app Floating Document Window (`FloatingWindowOverlay`, `FloatingWindowState`, `FloatingCanvasViewer`), isolated read-only multi-reader `FloatingDocumentSession` (plain Skia `CanvasView` / `AndroidRenderer` with viewport-adaptive cache budget & `renderScale = 1.0` — zero `GlWetPad`/`GLSurfaceView`), minimized pill, 1-tap Dock to Split, 100% tool-free Full-Screen viewing mode (clean per-Popup `CanvasView` attachment + `prepareViewportTransition()` + auto-hiding exit HUD + Back restore), and `SplitDropOverlay` (Left/Top, Right/Bottom, centered Floating drop pocket)
  - `com.xnotes.custom.sync` — Multi-provider two-way Cloud Sync (`GoogleDriveService` via Play Services `AuthorizationClient` + `drive.file`, `NextcloudService` with Nextcloud OCS + Generic WebDAV fallback, `DropboxService` via OAuth2 PKCE), `SyncEngine` (SHA-256 `localHash` SAF mtime-drift protection, baseline fast-forward, single-file sync `syncSingleFile`, duplicate-name newest-wins tie-break) + `SyncDeviceRegistry` (`.xnote/sync-devices.json` synced multi-device conflict priority `1..5` / Auto Newest-Wins) + `CloudSettingsSync` (manual on-demand `.xnote/settings-backup.zip` push/pull with `"Keep Finger draws"` option) + `SyncManager` + `SyncWorker` (`dataSync` FGS + delayed single-file jobs) + `SyncCoordinator`, AndroidKeyStore AES-256-GCM `SecureBlob`, SAF `LocalNoteStore` with crash-safe `.synctmp`/`.syncold` swap recovery, 3-way page-level `.xnote` merge (`XnoteBundle`, `PageMerge` with `preferRemote` and same-shape per-page resolution) with `anchors.json` preservation & page-shift protection, `SidecarMerge`, conflict-copy records, and Compose UI (`SyncPreferencesSection`, `FileSyncSettingsDialog`, `SyncStatusRow`, `SyncRailButton`, `SyncProgressStrip`, `SyncConflictCopyDialog`)
- **Upstream Fork Markers:** `// [FORK:identity]`, `// [FORK:markdown]`, `// [FORK:anchor]`, `// [FORK:pagecolor]`, `// [FORK:export]`, `// [FORK:multiwindow]`, `// [FORK:ui]`, `// [FORK:shapes]`, `// [FORK:tabs]`, `// [FORK:floating]`, `// [FORK:sync]`, `// [FORK:pdfinsert]`.
- **Prepared Upstream PR Branches (pushed to `origin`, NOT submitted yet — awaiting user confirmation):**
  - `fix/inline-math-and-flow-layout` (3 commits off `master`: `151038f`, `fb63c60`, `ac3aa85`)
  - `fix/paper-color-theme-and-canvas-reset` (2 commits off `master`: `d6d25aa`, `22b09c4`)

---

## 3. Chronological Progress & Edit Log

### Phase 1 — Fork Setup, Side-by-Side Identity & Upstream Sync Workflow
- **Commit:** `201a795` (`2026-11-28 19:42`)
- **Goal:** Fork `shardulvs/xnotes-android` so custom features evolve cleanly on `custom/main` while pulling official upstream releases without conflicts, and install alongside official XNotes on Galaxy Tab S9.
- **Files Created / Edited:**
  - `app/build.gradle.kts` — configured `applicationIdSuffix = ".md.debug"` and `versionNameSuffix = "-md-debug"`.
  - `app/src/debug/res/values/strings.xml` — set launcher label to `XNotes MD`.
  - `scripts/sync-upstream.ps1`, `SYNC_UPSTREAM.md` — repeatable upstream fetch/merge workflow.

### Phase 2 & Phase 3 — AI Markdown + LaTeX Engine, Paper-Contrast Ink, Select All & Permanent Flow-Anchored Ink/Images
- **Commit:** `ead8b2e` (`2026-11-28 19:42`)
- **Goal:** Enable direct Obsidian-style paste/edit of AI responses (ChatGPT, DeepSeek, Gemini, Claude) with full LaTeX/tables, fix invisible white-on-white paste in dark mode, honor bottom-bar font/color, and keep handwritten ink & images permanently locked to their text across reflows and page boundaries.
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/markdown/AiMarkdownNormalizer.kt` — normalizes `\[...\]`, `\(...\)`, display math inside list items, `%` comments, `<br>`, asymmetric `$ ...$`, `looksLikeMarkdown()`, `applyPasteStyle()`, `contrastInkForPaper()`.
  - `app/src/main/java/com/xnotes/custom/markdown/FlowToMarkdown.kt` — converts `TextFlow` back to Markdown for source editing.
  - `app/src/main/java/com/xnotes/custom/markdown/MarkdownSourceDialog.kt` — Obsidian-style raw Markdown editor dialog.
  - `app/src/main/java/com/xnotes/custom/anchor/FlowAnchor.kt` — `AnchorKind` (`CHAR`, `PARA`, `INLINE_BLOCK`), `AnchorRegistry`, `AnchorLink`, `WritingSpacer`.
  - `app/src/main/java/com/xnotes/custom/anchor/AnchorEngine.kt` — stroke/image binding, multi-stroke clustering, image-overlay stroke inheritance, cross-page migration (`syncToFrame`), undo/redo stability.
  - `app/src/main/java/com/xnotes/custom/anchor/AnchorCodec.kt` — optional `anchors.json` sidecar inside `.xnote` ZIP (100% backward compatible with official XNotes).
  - `app/src/main/java/com/xnotes/custom/anchor/AnchorCommands.kt` — undoable anchor/pin commands.
  - `app/src/test/java/com/xnotes/custom/markdown/AiMarkdownTest.kt` & `app/src/test/java/com/xnotes/custom/anchor/AnchorEngineTest.kt`.
- **Modified Upstream Files:**
  - `EditorActivity.kt`, `FlowTextController.kt`, `InteractionController.kt`, `Document.kt`, `FlowEditor.kt`, `FlowLayout.kt`, `TextFlow.kt`, `DocumentCodec.kt`, `FlowXml.kt`, `Preferences.kt`, `CanvasMenus.kt`, `Editor.kt`, `TextFormatBar.kt`, `TextToolConfigPopup.kt`, `strings.xml`.
  - Key behaviors added: wide display-equation auto-fit scaling in `FlowLayout`, paper-luminance contrast ink, 1-tap Paste MD, 1-tap Select All + atomic restyle, `Ctrl+V` / IME auto-paste Markdown, `Edit text here` from any tool, Pin/Unpin in selection menu + global anchor toggle.

### Phase 4 — Margins Controls, Lasso Finger Markdown Editing, Push-Text vs. Overlay Images & Ecosystem Skill
- **Commit:** `fbc5545` (`2026-11-28 21:50`)
- **Goal:** Give user direct margin control, allow finger-driven Markdown editing/pasting while staying in Lasso mode (S Pen still lassoes drawings), support both **Push-Text (inline block)** and **Overlay (floating)** image insertion, and create the persistent ecosystem blueprint.
- **Files Created / Edited:**
  - `XNOTES_MD_ECOSYSTEM.md` (and global skill copy) — architecture & context reference.
  - `TextFormatBar.kt`, `TextToolConfigPopup.kt` — uniform "All sides", quick presets (5/10/15/20/30 mm), and per-side L/R/T/B margin controls.
  - `InteractionController.kt`, `FlowTextController.kt`, `CanvasMenus.kt`, `Editor.kt`, `EditorActivity.kt` — Lasso S Pen vs. finger separation (finger taps/edits/scrolls/long-presses Markdown & images; S Pen lassoes ink).
  - `FlowFrame.kt`, `FlowLayout.kt`, `AnchorEngine.kt`, `FlowAnchor.kt` — `InlineBlockSpec` / `InlineBlockSlot` reservations for push-text images (reflows text cleanly above/below, exports to PDF, migrates with overlay strokes across pages).
  - `AnchorEngineTest.kt` — push-text reservation, migration, and undo tests.

### Phase 5 — 1-Tap Image Selection, Instant Margin Refresh, Study Typography, Auto-TOC, Copy/Export MD & Writing Spaces
- **Commit:** `39d993f` (`2026-11-29 00:07`)
- **Goal:** Fix image tap-selection with finger/S Pen in both Text & Lasso modes, fix delayed margin UI refresh, and add high-impact study features (#1, #2, #4, #5 from roadmap).
- **Files Edited:**
  - `InteractionController.kt` — 1-tap image select for both finger & S Pen in Text and Lasso modes (even with strokes on top; finger drags still pan smoothly).
  - `TextFormatBar.kt`, `TextToolConfigPopup.kt`, `Editor.kt` — fixed instant live margin refresh (`focusable = false`, local reactive state, `flow.touch()` + `republishFlow` + `refreshInk` + `onRender()`).
  - `TextFlow.kt`, `FlowFrame.kt`, `FlowLayout.kt`, `FlowPainter.kt`, `FlowXml.kt`, `Settings.kt` — study typography controls: `lineSpacing` (`1×..2×`), `headingColor`, `mathColor` (persisted in `flow.xml`, omitted when default).
  - `Editor.kt` — auto-generated Markdown Table of Contents in the side-panel `Contents` tab from `#..######` headings with 1-tap page jumps.
  - `FlowToMarkdown.kt`, `CanvasMenus.kt`, `MarkdownSourceDialog.kt`, `EditorActivity.kt` — `Copy as Markdown` for exact sub-paragraph selections + SAF `Export .md`.
  - `FlowAnchor.kt`, `AnchorEngine.kt`, `AnchorCodec.kt`, `AnchorCommands.kt`, `FlowPainter.kt` — 1-tap anchored & resizable **Writing Spaces** (`isSpacer = true`, screen-only dashed guide lines, drag-to-resize pill, `×` remove button, automatic stroke capture).
  - `AiMarkdownTest.kt`, `AnchorEngineTest.kt` — unit tests for range Markdown copy, study typography XML round-trip, line spacing, and writing spaces.

### CI Automation — GitHub Actions Auto-Build & Release APK on Every Push
- **Commits:** `0823fda`, `c72a112`, `75788fb` (`2026-11-29 02:07–02:10`)
- **Goal:** Automatically test, build, sign (with persistent keystore so tablet upgrades install cleanly in-place), and publish `XNotes-MD-debug.apk` to GitHub Releases on every push to `custom/main`.
- **Files Created / Edited:**
  - `.github/workflows/build-apk-release.yml` — runs targeted Gradle unit tests, installs NDK/CMake via preinstalled runner `sdkmanager`, restores persistent debug keystore from `DEBUG_KEYSTORE_BASE64` secret, builds `assembleDebug`, and creates a GitHub Release tagged `md-b<run_number>-<sha>`.
  - **Verified Live:** Run `46184990032` succeeded (`16m 28s`) and published `md-b3-75788fb`.

### Phase 6 — Editorial Rendering Polish, Compact Inline LaTeX, Paper-Aware Code Chips & KaTeX Alias Fixes
- **Commit:** `65f202b` (`2026-11-29 11:45`)
- **Goal:** Match the clean readability of the user's web app (`Markdown Render Studio`) after side-by-side PDF comparison and fix broken `\lt` / `\gt` equations (Phase 2 Part 1, Phase 3 Part 2, Phase 4 Part 5).
- **Root Causes Diagnosed (via `com.hrm.latex` bytecode disassembly) & Fixed:**
  - `AiMarkdownNormalizer.kt`, `MathRendering.kt` — added character-by-character `sanitizeLatexForRenderer()` mapping unsupported `com.hrm.latex.parser` aliases (`\lt`→`<`, `\gt`→`>`, `\impliedby`→`\Leftarrow`, `\ohm`→`\Omega`, `\colon`→`:`, `\Box`→`\square`, `\Diamond`→`\diamond`, `\sout`→`\cancel`, `\phase`→`\angle`, `\newline`→`\\`) while preserving `\\` line breaks, currency, and code spans. Applied on both new pastes AND render-time (fixes existing notes automatically).
  - `LatexInternals.kt`, `MathRendering.kt` — switched inline math from `RenderContext`'s default `MathStyle.DISPLAY` to `MathStyle.TEXT` (compact KaTeX-sized fractions & limits) and trimmed standalone-widget `0.15em`/`0.10em` padding down to ~1px AA margin for inline formulas (eliminates awkward `( Y -connected)` / `( R_2 )` gaps across screen, raster, and PDF vector export).
  - `Editor.kt` — added `isDarkPaper(doc)` so `activeCodeTheme(doc)` and `tableRuleColor(doc)` follow actual paper luminance instead of app dark chrome (fixes pitch-black inline code boxes and heavy table grids on white paper).
  - `TextFlow.kt` — tuned `HEADING_SCALE` to `[2.0, 1.75, 1.32, 1.18, 1.10, 1.04]` (preserving `H1=2.0×` & `H2=1.75×` for upstream `FlowXmlTest` compatibility while making `H3..H6` sleek).
  - `FlowFrame.kt`, `FlowLayout.kt`, `FlowPainter.kt` — `0.90×` inline code optical sizing; soft paper-adaptive inline code chips bounded to prose `textAscent`/`textDescent`; heading keep-with-next (eliminates split & orphan headings across page breaks); capped extra leading on tall inline-math lines and wrapped headings; compact post-heading & rule spacers; inter-bullet breathing room (`0.24×`); bullets/checkboxes anchored to `textAscent` (no giant floating bullets on fraction lines); hairline `---` rules.
  - `AiMarkdownTest.kt` — added unit tests for alias sanitization and typography/pagination invariants (**678/678 tests passing**).

### Phase 7 — PDF/Image Custom Template Importer, Unified Page Color System & Direct In-Canvas All/Single Page Color Switcher
- **Commit:** `5e4a67e` (`2026-11-29 12:25`)
- **Goal:** Fix `"Could not import the template: Unexpected character '%'"` when importing a PDF notebook template, fix imported PDFs (`power.pdf`) turning black despite White page color preference, unify the fragmented page color system app-wide, and add a direct 1-tap All-Pages / Single-Page colour changer on the canvas/note toolbar.
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/pagecolor/UnifiedPageColor.kt` — `isPdfMagic()`, `isRasterImageMagic()`, `shouldUseDarkViewDefaults()`, `hasExplicitColorFilters()`, `effectivePdfFilterForPage()` (pure white → `PdfPageFilter.NONE`; light tint → multiply tint; dark paper → invert + screen tint with images kept true; manual PDF Filter sliders still win when explicitly set), `defaultUnfollowedPaper()`.
  - `app/src/main/java/com/xnotes/ui/PageColorControl.kt` — 1-tap `NotePageColorButton` (All Pages / Current Page segmented switcher, Default chip, 5 editable paper swatches, Custom full picker, "Default for new notes" checkbox) and `CanvasPageColorButton` for infinite canvases.
  - `app/src/test/java/com/xnotes/custom/pagecolor/UnifiedPageColorTest.kt` — unit tests for magic-byte detection, white-paper anti-inversion, per-page/all-pages PDF tinting/inversion, manual override precedence, and dark-theme unfollow default.
- **Modified Files:**
  - `TemplateLibrary.kt` — added `packageFromPdf()` (renders page 1 via `PdfSource` at crisp 2400px lossless PNG with `PdfPageFilter.NONE`, packages into `.xtemplate` ZIP with `fit: "stretch"` for page templates so headers & edge-to-edge lines never crop).
  - `Editor.kt` — updated `importTemplate()` to auto-detect PDF/PNG/JPEG/WebP by magic bytes; removed broken `defaultTemplate == "color"` gate on `pageColorOverride`; keyed `viewDefaultsDark`/`useViewDefaultsFor` on effective paper luminance instead of dark UI chrome; added `defaultPaperColor()`, `currentPagePaperColor()`, `setAllPagesColor()` (clears stale per-page overrides + conflicting PDF filter overrides), `setCurrentPageColor()`; unified per-page PDF filter across `paintBackground`, `markupOverlay`, and all thumbnail pipelines (`renderThumbnail`, `noteTileThumbnail`, `pageThumbnail`, `pageStrip`, `regenerateClosedNoteThumb`); fixed `applyStyleChange` to invalidate PDF backgrounds & thumbnails on colour change.
  - `InfiniteEditor.kt` — added `globalPaperOverride`, `defaultPaperColor()`, `backgroundVersion`; fixed stale paper-color leak on canvas switch (`replaceDocument`) and broken "Theme/Default" reset (`setBackground`).
  - `Toolbar.kt`, `InfiniteToolbar.kt` — mounted `NotePageColorButton` and `CanvasPageColorButton` beside the settings gear.
  - `NoteSettingsPanel.kt`, `CanvasSettingsPanel.kt`, `TemplatePicker.kt`, `NewNoteScreen.kt`, `PreferencesPane.kt` — unified all default-paper previews to `defaultPaperColor()`, wired `StylesPage` to `setAllPagesColor`/`setCurrentPageColor` + auto-select freshly imported templates, and defaulted unchecking "Page colour follows theme" in dark mode to pure White.

### Phase 8 — Selective Export (Page Thumbnails + Range Input + PDF / Image) Everywhere
- **Commit:** `e84797d` (`2026-11-30`)
- **Goal:** Add a dedicated **Export selectively…** flow (separate from the existing full-file **Export to PDF**) supporting 1-tap page thumbnail selection (all selected by default with Select all / Deselect all), standard page-range input (`2-5, 8`), and clean **PDF** or **Image** output only (no page scale, invert, rasterization, Notewise, or `.xnote` clutter), accessible from both the customizable Note & Canvas toolbars (Settings → Toolbar), the Note/Canvas settings gear panels (including Read-Only mode), and outside in the Explorer (file `⋮` overflow menu, single-file selection `⋮` menu, and file preview bar).
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/export/PageRangeParser.kt` — pure JVM 1-based range parser (`2-5, 8`, en/em dashes, semicolons, deduplication, sorting, live incomplete-input handling, out-of-range/reversed/syntax errors) and canonical range formatter.
  - `app/src/main/java/com/xnotes/custom/export/SelectiveExportDialog.kt` — theme-adaptive modal dialog with horizontal page thumbnail strip, checkmark selection badges, `Select all` / `Deselect all`, bidirectional range input field, and clean **PDF** / **Image** format chooser.
  - `app/src/test/java/com/xnotes/custom/export/PageRangeParserTest.kt` — unit tests covering range parsing, edge/error cases, formatting round-trips, and `ToolbarItem.EXPORT` migration & visibility toggling for both `xnote` and `xcanvas`.
- **Modified Files:**
  - `core/tools/ToolbarLayout.kt`, `ui/Labels.kt`, `ui/ToolbarCustomizer.kt` — added `ToolbarItem.EXPORT("export")` to both `NOTE_ITEMS` and `CANVAS_ITEMS` (slotted beside `IMAGE` by default and fully toggleable/draggable in Settings → Toolbar for both notes and canvases; all upstream `ToolbarLayoutTest` suites remain green).
  - `ui/Toolbar.kt`, `ui/InfiniteToolbar.kt`, `ui/NoteSettingsPanel.kt`, `ui/CanvasSettingsPanel.kt`, `ui/ReadingIslands.kt` — rendered `ToolbarItem.EXPORT` on both toolbars and added an **Export selectively…** row inside the Note, Read-Only, and Canvas gear panels.
  - `ui/Backstage.kt`, `ui/ExplorerTiles.kt`, `ui/FilePreview.kt` — added **Export selectively…** beside **Export to PDF** in every file's three-dots `⋮` menu, single-file multi-select `⋮` menu, and file preview action bar.
  - `ui/Editor.kt` — added `openSelectiveExportSource()`, `exportOpenCanvasToPdf()`, `openCanvasImagePng()`, and disposable `ClosedExportSession` (lazy per-page thumbnails, subset vector PDF export, crisp high-res PNG export for `.xnote`, `.pdf`, and `.xcanvas`); fixed `renderThumbnail(..., forExport = true)` to suppress screen-only writing-space chrome and wait synchronously on LaTeX math (`MathRendering.Pace.WAIT`); preserved `doc.margins` in subset PDF exports and preserved exact aspect ratio on high-res PNG scaling.
  - `EditorActivity.kt` — hosted `SelectiveExportDialog` with cancellation-safe session cleanup, SAF `CreateDocument` (PDF / single PNG) and `OpenDocumentTree` (multi-page PNG folder) launchers, cancellable image export progress dialog, and uncommitted text flush before open-note export.
  - `res/values/strings.xml` — added `// [FORK:export]` UI strings.

### Phase 9 — Multi-Instance Window Support (Hard Limit of 10 Concurrent Windows)
- **Date:** `2026-11-30`
- **Goal:** Enable opening multiple independent XNotes MD windows simultaneously — via Samsung One UI Taskbar drag into Split Screen or Pop-up/Floating Window, Android 15/16 System UI multi-instance controls, or in-app **New window** / **Open in new window** actions — with a hard limit of 10 concurrent windows and full multi-window concurrency safety.
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/multiwindow/WindowRegistry.kt` — `WindowSlotManager` (hard cap of 10 slots `0..9`, cold-start temp-purge gating, per-window session dir naming, open-document cross-window lock tracking, started-window tracking) + process-wide `WindowRegistry` (live primary editor delegation for `PdfExports`, `launchNewWindow`).
  - `app/src/test/java/com/xnotes/custom/multiwindow/WindowSlotManagerTest.kt` — unit tests covering 10-window hard cap, slot reclamation, cold-start purge gating, cross-window document conflict detection, started-window audio tracking, and session isolation.
- **Modified Files:**
  - `app/src/main/AndroidManifest.xml` — switched `EditorActivity` from `launchMode="singleTask"` to `launchMode="singleInstancePerTask"` with `resizeableActivity="true"`, `maxRecents="10"`, Android 15/16 `android.window.PROPERTY_SUPPORTS_MULTI_INSTANCE_SYSTEM_UI="true"`, and Samsung multi-instance `<meta-data>` flags.
  - `platform/JsonStore.kt` — synchronized reads/writes per canonical file path with per-thread `.tmp` names so concurrent window `onPause()` saves never collide.
  - `platform/MathRendering.kt` — preserved warm LaTeX formula caches when additional windows install with matching density & fonts.
  - `ui/Editor.kt` — gated shared temp-dir (`pdfsrc`, `noteimg`, `savetmp`, `batchpdf`) & clipboard purges to cold-start first window only (preventing Window #2 from wiping Window #1's open PDFs/images and enabling cross-window copy/paste); isolated per-window session directories (`session`, `session-w1`..`session-w9`); delegated `PdfExports.exporter` to any live primary editor; added cross-window same-document conflict guard (automatically opens an already-open file read-only so two windows can view different pages of the same PDF side-by-side without autosave corruption); guarded `releaseOpenPdf` while another window still holds the PDF; added `ownsAudioPlayback()`, `refreshExplorerIfVisible()`, `clearWindowSessionDir()`, and `persist(saveWorkingSession)`.
  - `EditorActivity.kt` — acquired/released `WindowRegistry` slots with hard cap of 10 (graceful toast + `finishAndRemoveTask()` on overflow), preserved slot across recreation, updated Recents/Taskbar window title (`"<Note> — XNotes MD"`), isolated per-window `cache/export/w<slot>` & `cache/share/w<slot>`, guarded `AudioPlayback.pause()` on `onStop()` so minimizing one window never stops audio in another, refreshed Explorer on window focus, and handled `EXTRA_OPEN_URI` for direct **Open in new window**.
  - `ui/Backstage.kt`, `ui/ExplorerTiles.kt`, `ui/FilePreview.kt`, `res/values/strings.xml` — added **New window** to the Backstage sidebar & rail and **Open in new window** to Explorer file `⋮` menus, single-file selection `⋮` menu, and `FilePreview`.

### Phase 10 — Floating Page-Jump Pill, Keyboard-Safe Format Popups, Floating Text Style Presets & Proportional Select-All Scaling
- **Date:** `2026-12-01`
- **Goal:** Add Notewise-style bottom-left page indicator + "Go to page" jump dialog, stop the soft keyboard from closing when opening color swatches/spectrum/font/heading/style menus in Markdown text format mode, add a customizable persistent floating text style presets bar at the top of the canvas (applies to the current line without selecting text, with strict "Default = leave unchanged" semantics), and fix Select-All `+/-` font sizing so headings scale proportionally and repeated `+/-` taps work every time.
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/ui/FloatingPageIndicator.kt` — bottom-left floating pill showing stacked `current / total` page counter (tapping opens centered `"Go to page"` dialog with tinted underlined pre-selected numeric input + range validation + Cancel/OK) beside `zoomPercent%` (tapping snaps to fit-width), automatically lifting above floating toolbars and `TextFormatBar`.
  - `app/src/main/java/com/xnotes/custom/markdown/FlowFontScaler.kt` — proportional font-size readout (`shownSizePt`) and `+/-` scaler (`adjustSize`): on Select All (`coversAll`), atomically steps `flow.defaultSizePt` while keeping inherited headings `sizePt = null` (preserving exact `HEADING_SCALE` hierarchy) and scaling explicit per-run overrides proportionally; on partial selections, skips empty leading lines and scales multi-size selections proportionally without flattening.
  - `app/src/main/java/com/xnotes/custom/markdown/TextStylePreset.kt` — immutable persistent preset model (`id`, `name`, nullable `sizePt`, `textColor`, `backgroundColor`, `align`, `bold`, `italic`), JSON serializer, and `applyToFlow()` (collapsed caret styles the entire current paragraph + updates `pendingStyle`; active selection styles the selection; every `null`/Default property remains completely untouched).
  - `app/src/main/java/com/xnotes/custom/markdown/TextPresetsBar.kt` — top-floating scrollable preset pill bar visible whenever entering text format mode (`Tool.TEXT` or live Markdown editing), with 1-tap apply (never steals IME focus), long-press edit, `+` new preset dialog (live preview, Default chips for every property, quick swatches + full `ColorPickerPopup`, alignment, bold/italic), and `✎` preset manager dialog (edit, reorder, delete, reset to defaults).
  - `app/src/test/java/com/xnotes/custom/markdown/FlowFontScalerAndPresetsTest.kt` — unit tests for repeated Select-All `-`/`+` scaling with empty leading paragraphs, proportional heading hierarchy, explicit run override scaling, partial multi-size selection scaling, single-line no-selection preset application with null-field preservation, undo/redo, and `Settings` JSON round-trip (including empty list).
- **Modified Files:**
  - `ui/ColorPicker.kt` — added `keepKeyboardOpen: Boolean = false` to `ColorPickerPopup`: uses `PopupProperties(focusable = false)`, non-focus-stealing `ColorFooterReadOnly` (with opt-in edit button for HEX/RGB typing), and compact close icon so opening Swatches or Spectrum never closes the soft keyboard or shifts `TextFormatBar`.
  - `ui/TextFormatBar.kt`, `ui/TextStyleBar.kt`, `ui/TextToolConfigPopup.kt` — switched all dropdown/picker popups (`FontColorButton`, `HighlightButton`, `FontFaceButton`, `HeadingButton`, `CodeBlockButton`, `MarginsBarButton`, `StudyStyleBarButton`, `FacePicker`, `TextToolConfigPopup`) to non-focus-stealing popups (`PopupProperties(focusable = false)` / `keepKeyboardOpen = true`) with debounced toggle so the keyboard stays rock-solid open across every text formatting action.
  - `settings/Settings.kt` — persisted `textStylePresets` under `"text_style_presets"` (omitted when equal to `TextStylePreset.DEFAULTS`, preserves empty list when user deletes all presets).
  - `ui/Editor.kt` — exposed `textStylePresets` + `saveTextStylePreset` / `deleteTextStylePreset` / `moveTextStylePreset` / `resetTextStylePresets` / `applyTextStylePreset` (synced across split panes & settings backups); replaced flat `flowShownSizePt()` and `flowAdjustSize(delta)` with `FlowFontScaler`.
  - `EditorActivity.kt` — mounted `TextPresetsBar` (`Alignment.TopCenter`, clear of `LocalToolbarCover`) and `FloatingPageIndicator` (`Alignment.BottomStart`, clear of `LocalToolbarCover` + floating `TextFormatBar` height) inside paged-note `EditorPane`.
  - `res/values/strings.xml` — added `// [FORK:ui][FORK:markdown]` strings for Go-to-page and Text Style Presets.

### Phase 11 — Customizable Hold-to-Shape Defaults & Expanded Curve/Shape Recognition
- **Date:** `2026-12-01`
- **Goal:** Allow full customization of hold-to-shape styles directly inside the **Change style** popup with explicit **Apply to this** vs. **Make default** (+ optional **Follow pen colour** & **Reset**) persisted across sessions, fix intermittent hold-to-shape failures on rectangles/squares/circles/ellipses across sizes, and add recognition for parabolas, sine/cosine waves, and smooth multi-bend curves.
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/shapes/HoldShapeStyle.kt` — persistent `HoldShapeStyle` model (colour, thickness, fill + fill colour + opacity, dashed + dash/gap, neon + strength, optional `followPenColor`), `ShapeStyleSnapshot`, `ShapeAppearance`, and atomic undoable `RestyleShapeExtras` command.
  - `app/src/main/java/com/xnotes/custom/shapes/CurveShapeFitter.kt` — pure JVM fitters for exact vertical/horizontal parabolas (degree-elevated cubic Bézier), multi-cycle horizontal/vertical sine & cosine waves (frequency-swept linear least squares → C¹-smooth quarter-wave cubic Bézier chains, with RMS disambiguation vs. zig-zag polylines), 2–4 segment smooth multi-cubic curves, overshot closing-lap trimming (`trimClosingLap`), moment-based ellipse/circle fitting (`momentEllipseBox`), near-square squaring (`maybeSquareRect`), and rounded-corner rectangle outline fallback (`fitRectOutline`).
  - `app/src/test/java/com/xnotes/custom/shapes/HoldShapeAndCurvesTest.kt` — unit tests covering `HoldShapeStyle` resolution, `Settings` JSON round-trip, `RestyleShapeExtras` undo/redo, overshot bumpy circles, small/wide/rounded-corner boxes & squares, upward/sideways parabolas, 1/1.5/2-cycle sine & cosine waves, and chaotic scribble rejection.
- **Modified Files:**
  - `core/stroke/ShapeRecognizer.kt` — added optional `contours` on `RecognizedShape`, integrated lap trimming, closing-gap rescue (`0.30 * diag`), scaled `isSharpCorner` window (`n / 32`), softer retry corners, moment-based ellipse fallback, soft-corner box fallback, square snapping, parabola fitting, sine/cosine wave fitting (with polyline RMS disambiguation), and multi-cubic fallback.
  - `canvas/InteractionController.kt` & `ui/InfiniteInteraction.kt` — scaled hold-to-shape dwell slop by display density (`max(4.0, 5.0 * devicePxPerDp)`) so high-DPI tablet nib tremor stops resetting the 500ms timer; wired `holdShapeStyle.resolveForHold(...)` into `commitRecognizedShape` / `onDwellElapsed`; added `selectionShapeStyle()` & `restyleSelectionShapes()`.
  - `settings/Settings.kt`, `ui/Editor.kt`, `ui/InfiniteEditor.kt` — persisted `hold_shape_style`, synced across primary/secondary panes, infinite canvas, and `ShapeConfig`.
  - `ui/CanvasMenus.kt`, `res/values/strings.xml` — expanded **Change style** (`SelectionStylePopup`) for selected shapes with Fill (toggle + colour + opacity), Dashed (toggle + dash/gap), Neon (toggle + intensity), and explicit **Apply to this** / **Make default** checkmark chips (+ **Follow pen colour** & **Reset**).

### Phase 12 — High-Contrast Swatch Selection Rings, Outer Halo Glow & Adaptive Hairlines
- **Date:** `2026-12-01`
- **Goal:** Fix invisible swatch selection rings and vanishing colour dots when selecting dark colours (like pure black) on dark/OLED toolbars or light colours (like pure white) on light toolbars.
- **New Custom Files:**
  - `app/src/main/java/com/xnotes/custom/ui/SwatchContrast.kt` — WCAG 2.1 sRGB relative-luminance contrast math (`selectionRingColor` switches to `#F2F4F8` on dark surfaces or `#1C1E24` on light surfaces whenever contrast drops below `3.0:1`; `discBorderColor` adds a strong visibility hairline whenever disc contrast is below `2.2:1`; `centerIndicatorColor` adds a crisp contrasting active dot; `Modifier.swatchOuterGlow` paints a clean outer-only radial halo glow around active swatches without clouding the ring-to-disc gap).
  - `app/src/test/java/com/xnotes/custom/ui/SwatchContrastTest.kt` — unit tests covering pure black on OLED/dark, pure white on white/light, vibrant chromatic swatches keeping their own ring hue, and center dot contrast.
- **Modified Files:**
  - `ui/Toolbar.kt` (`Swatch` — powers both paged notes & infinite canvas), `ui/PreferencesPane.kt` (`ColorDot`, `ColorPickerDot` — powers Change style, Preferences, Pen overrides, Page colour), `ui/ColorPicker.kt` (`RecentDot`), `ui/ShapePopup.kt` (`Swatch`) — upgraded all colour swatches uniformly with `SwatchContrast` rings, outer halo glow, adaptive hairlines, and active center dots.

### Phase 13 — Toggleable Tab Bar, Drag-to-Split & In-App Floating Window (Tool-Free Fullscreen), and Multi-Provider Cloud Sync
- **Date:** `2026-12-01`
- **Goal:** Add a browser-style toggleable top Tab Bar (0 dp when hidden, customizable toolbar toggle, smooth spring-animated gap-opening reorder, split-tab pairing, and drag-down-to-split/float), an in-app movable/resizable Floating Document Window with a 100% tool-free Full-Screen viewing mode safe above S Pen `GlWetPad`, and opt-in two-way Cloud Sync (Google Drive, Nextcloud / Generic WebDAV, Dropbox) preserving XNotes MD's `anchors.json` sidecar.
- **New Custom Files (48 total across `tabs`, `floating`, `sync`, resources & tests):**
  - **Tabs (`com.xnotes.custom.tabs`)**: `TabModels.kt` (`OpenTab`, `TabSlot.Single`/`Pair`, `TabPairInfo`), `TabManager.kt` (pure immutable upsert/normalize/reorder/pair/unpair/swap/ratio/color/rename/drop), `TabBar.kt` (spring-animated gap-opening sibling slides via `TabReorderMath` flipping at exact 50% travel for equal & mixed widths, tinted drop-slot pill, edge auto-scroll, downward drag-outside gesture with window-space ghost popup, overflow counter menu), `TabIcons.kt`, `res/values/strings_tabs.xml`, `test/.../tabs/TabManagerAndLayoutTest.kt` (11 tests).
  - **Floating Window & Split Drop (`com.xnotes.custom.floating`)**: `FloatingWindowState.kt` (`FloatingWindowController`, `FloatingWindowRect`, `defaultRect`, `clampRect`, `resizeRect`, `clampPillPosition`), `FloatingDocumentSession.kt` (isolated read-only multi-reader loader in `cacheDir/floating_sessions/<uuid>/` with 24 MB cache cap, plain Skia paged `CanvasState` + `FlowLayout`/`AnchorEngine`/`UnifiedPageColor` and Skia `.xcanvas` `AndroidRenderer` — zero `GlWetPad`/`GLSurfaceView`), `FloatingCanvasViewer.kt`, `FloatingWindowOverlay.kt` (non-focusable `clippingEnabled = false` `Popup` card & minimized pill with screen-space jitter-free drag/resize; 1-tap Dock to Split; tool-free Full-Screen `Popup` with `dismissOnClickOutside = false`, `movableContentOf` viewer preservation, auto-hiding exit HUD & `BackHandler` restore), `SplitDropOverlay.kt` (`resolveSplitDropZone` for Left/Top, Right/Bottom & centered Floating pocket), `FloatingIcons.kt`, `res/values/strings_floating.xml`, `test/.../floating/FloatingWindowStateTest.kt` (9 tests).
  - **Cloud Sync (`com.xnotes.custom.sync`)**: `CloudService.kt`, `SyncConfig.kt` (`filesDir/config/sync_config.json`, isolated from `settings.json`), `SecureBlob.kt` (AndroidKeyStore AES-256-GCM), `SyncState.kt`, `SyncConflict.kt`, `SidecarMerge.kt`, `OpenNotes.kt`, `LocalNoteStore.kt` (SAF crawler + `.synctmp`/`.syncold` swap recovery), `SyncLog.kt`, `SyncNotifications.kt` (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`), `SyncEngine.kt`, `SyncManager.kt`, `SyncWorker.kt`, `SyncCoordinator.kt`; `merge/PageMerge.kt`, `merge/XnoteBundle.kt` (3-way page merge including `anchors.json` in `docFingerprint()`, preserving unchanged/one-sided `anchors.json`, refusing merge into conflict copy on both-sided `anchors.json` edits or shifted anchored page indices); `gdrive/{DriveApi,DriveStorage,GoogleDriveService,GoogleDriveSignIn}.kt` (`AuthorizationClient` + `drive.file`, 401 refresh, `ApiException(10)` setup guide); `nextcloud/{NextcloudDav,NextcloudService}.kt` (Nextcloud OCS + Generic WebDAV fallback, HTTPS-only default, ETag 412 guard); `dropbox/{DropboxApi,DropboxService}.kt` (OAuth2 PKCE copy-paste + optional custom App Key); `ui/{BatteryRestriction,SyncIcons,SyncPreferencesSection,SyncProgressStrip,SyncStatusRow}.kt`; `res/values/strings_sync.xml`, `res/xml/network_security_config.xml`; `test/.../sync/{XnoteBundleMergeTest,SyncEngineTest,SyncConfigAndProvidersTest}.kt` (19 tests).
- **Modified Upstream / Glue Files (`// [FORK:tabs]`, `// [FORK:floating]`, `// [FORK:sync]`):**
  - `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml` — added WorkManager `2.9.1`, OkHttp `4.12.0`, Play Services Auth `21.4.0`, `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `networkSecurityConfig`, and `SystemForegroundService` (`dataSync`).
  - `core/tools/ToolbarLayout.kt`, `ui/Labels.kt`, `ui/ToolbarCustomizer.kt`, `ui/Toolbar.kt`, `ui/InfiniteToolbar.kt`, `ui/ReadingIslands.kt`, `test/.../ToolbarLayoutTest.kt` — added customizable `ToolbarItem.TABS` appended at the end of the enum, auto-inserted after `HOME` via `INSERT_AFTER`, rendered in note/canvas toolbars and read-only `HomeIsland`.
  - `settings/Preferences.kt`, `settings/Settings.kt`, `settings/SettingsBackup.kt`, `custom/multiwindow/WindowRegistry.kt` — persisted `tab_bar_visible` (default `false`) and device-local `open_tabs` (excluded in `DEVICE_SETTINGS`); added `WindowSlotManager.isDocumentOpen(docKey)`.
  - `ui/Editor.kt` — added reactive `sharedTabs`, `openTabs`, `tabBarVisible`, `activeDocumentUri`/`activeDocumentTitle`/`activeDocumentDisplayName`, recent seeding (`recentEntries().take(6)` on first open), tab sync across rename/move/trash/read-only, **`prepareDocumentSwitch()`** fixing direct `.xcanvas` ↔ `.xnote`/`.pdf` switches & clearing `WindowRegistry` locks before `SyncCoordinator.onNoteClosed`, sibling toolbar-layout sync, split-pair management (`splitSwapped`, `openDocumentAsync`, `openTabInSplit`, `pairTabs`, `unpairTab`, `swapTabPair`, `updateSplitRatio`), `floatingRenderConfigFor()`, `SyncCoordinator` hooks, and `onRemoteSyncPulled()`.
  - `EditorActivity.kt` — converted `SplitHost` root to stable `Column` (`SyncProgressStrip` + `AnimatedVisibility(TabBar)` + `BoxWithConstraints` with `splitSwapped` preserving `paneOffset(0.dp)`, `SplitDivider` ratio persistence + long-press Swap sides, `SplitDropOverlay`), added `restoreSplitPair()` (cross-pane read-only collision-free) & `openInSplitGuarded()`, mounted `FloatingWindowOverlay`, and wired `SyncCoordinator` lifecycle & cold-start floating temp cleanup.
  - `ui/Backstage.kt`, `ui/ExplorerTiles.kt`, `ui/FilePreview.kt`, `ui/PreferencesPane.kt` — mounted `SyncStatusRow` / `SyncRailButton` (with one-shot auto-scroll to `SyncPreferencesSection` above Backup), added **Open in floating window** to Explorer `⋮` menus & `FilePreview`, and wired `SyncConflictCopyDialog` for conflict copies.
- **Verification:** Hostile QA audit passed with 8 bugs discovered & fixed; **1,584 / 1,584** unit tests passing (`testDebugUnitTest` exit 0, 101 custom tests); `assembleDebug` passing (exit 0; `aapt2 dump badging`: `package: name='com.xnotes.md.debug'`, `application-label:'XNotes MD'`).
- **Post-Device Testing Polish & Architectural Fixes (2026-12-01 – 2026-12-02):**
  - **Fixed Floating Window move/resize instability & oscillation (`FloatingWindowOverlay.kt`, `FloatingWindowState.kt`, `FloatingWindowStateTest.kt`):** Replaced Compose `pointerInput` + `LocalView.current.getLocationOnScreen()` (which resolved the fixed Activity host view instead of the moving `PopupLayout` and suffered `positionInWindow()` resize feedback loops) with native `RawScreenDragOverlay` (`RawScreenDragView` reading hardware display-space `MotionEvent.rawX`/`rawY` directly), gesture-start snapshot methods (`moveFrom`, `resizeFrom`, `movePillFrom`), explicit `TopStartOffsetPositionProvider`, and larger `14.dp`/`32.dp` z-indexed edge/corner handles.
  - **12-hour AM/PM sync timestamps (`SyncTimeFormat.kt`, `SyncPreferencesSection.kt`, `SyncStatusRow.kt`, `SyncManager.kt`, `SyncConfigAndProvidersTest.kt`):** Switched all user-facing sync timestamps (Cloud Sync pane, Backstage sidebar, conflict copy dialog, and Sync Log run headers) to 12-hour `h:mm a` / `MMM d, h:mm a` / `yyyy-MM-dd h:mm:ss a` format.
  - **Universal Process-Wide View-State Persistence (`ViewStateStore.kt`, `CanvasState.kt`, `Editor.kt`, `FloatingDocumentSession.kt`, `FloatingCanvasViewer.kt`, `FloatingWindowStateTest.kt`):**
    - Switched `Editor` and `FloatingDocumentSession` to a single process-wide shared `ViewStateStore.shared(context)` (eliminating stale per-pane caches and disk clobbering across primary, secondary split panes, floating windows, and multi-instance windows) and keyed ALL documents (including external Downloads/SAF PDFs and `.xcanvas`) by `documentKey(uri)`.
    - Stored viewport-independent content center `(cx, cy)`, `fitW`, `vw`, `pageIndex`, and `toolName` (preserving existing overrides/tool via `putPreservingMeta` when saving from read-only floating windows); upgraded `CanvasState.establishInitialView()` so restoring a PDF/note between Full-Screen, Split Screen, and Floating Window lands on the exact same page, spot, zoom (or re-fitted width when fit-width was active), and selected tool — with live debounced saves + synchronous flush before switch/split/float/Dock-to-Split/close.
  - **Blocked Opening the Currently Open Note into Split Screen or Floating Window (`TabBar.kt`, `EditorActivity.kt`, `Editor.kt`):** Added `canDragOutside` and `canOpenInFloating` guards in `TabBar`, defensive checks in `EditorActivity` (`isOpenInWorkspace`) and `Editor.openTabInSplit` so dragging or menu-clicking an already-open note cannot duplicate it into Split Screen or Floating Window.
  - **Notification-Only Sync Status & Dedicated Backstage Cloud Sync Section (`EditorActivity.kt`, `SyncNotifications.kt`, `SyncPreferencesSection.kt`, `SyncStatusRow.kt`, `Backstage.kt`, `PreferencesPane.kt`):** Removed `SyncProgressStrip` from the top of the note-taking screen (sync progress appears cleanly in immediate Android notifications with `FOREGROUND_SERVICE_IMMEDIATE` + permission request on Sync Now) and moved Cloud Sync out of `PreferencesPane` into its own dedicated `BackstageView.SYNC` (`SyncBackstagePane`) destination accessible from the sidebar and rail so Preferences stays clean.
  - **Final Verification:** **1,642 / 1,642** unit tests passing (`testDebugUnitTest` exit 0, 103 custom tests) + `assembleDebug` passing (exit 0).

### Phase 14 — Floating Full-Screen Scroll Fix, Selection Rotate Slider (0°–360°), Side Panel PDF/Image Page Insertion & Hold-to-Draw Current-Pen Matching
- **Date:** `2026-12-04`
- **Goal:** Fix severe lag and frozen scrolling when expanding the in-app Floating Window to Full-Screen; add a direct **Rotate** button with a live `0°–360°` slider to the Lasso selection floating bar; add whole-page PDF & image insertion (at beginning, after a specific page, or at end) from the Side Panel; and add a **Match current pen** option inside **Change style** for Hold-to-Draw shapes supporting both **Apply to this** and **Make default**.
- **Root Causes Diagnosed & Fixed / Features Built:**
  1. **Floating Window → Full-Screen Lag & Scroll Freeze (`FloatingDocumentSession.kt`, `FloatingWindowState.kt`, `FloatingWindowOverlay.kt`, `FloatingCanvasViewer.kt`, `FloatingWindowStateTest.kt`):**
     - Removed `movableContentOf` reparenting of `AndroidView(CanvasView)` across separate `Popup` windows (`FloatingCardPopup` ↔ `FullscreenFloatingPopup`), which caused `CanvasView.onDetachedFromWindow()` to shut down `cacheExecutor` and force synchronous UI-thread PDFium rasterization. Each Popup now mounts a cleanly window-attached `FloatingCanvasViewer` bound to the preserved `controller.session`, with `Paged.prepareViewportTransition()` snapshotting the exact reading spot and clearing stale sharp viewports across transitions.
     - Fixed `renderScale = 1.0` (viewport dimensions are already physical pixels; multiplying by `devicePixelRatio` previously quadrupled Full-Screen bitmaps to 5,120px wide) and replaced the fixed 24 MB cache cap with viewport-adaptive `computeCacheBudget(viewportW, viewportH, deviceRamBytes)` (16–32 MB compact card → up to 160 MB / `CacheBudget.ceiling` full-screen).
     - Sized `FullscreenFloatingPopup` explicitly from `(viewportW, viewportH)` anchored to `(anchorBounds.left, anchorBounds.top)`, deduplicated `warmLinks`/telemetry updates in `reportView`, identity-checked `onRequestRender` cleanup, and removed unconditional `view.requestRender()` from `AndroidView.update`.
  2. **Lasso Selection Rotate Button & Live 0°–360° Slider (`CanvasMenus.kt`, `InteractionController.kt`, `CanvasSelection.kt`, `Editor.kt`, `InfiniteEditor.kt`, `SelectionRotateTest.kt`):**
     - Added a direct **Rotate** action (`XnotesIcons.rotateRight`) on the Lasso floating `SelectionMenu` (alongside Delete, Cut, Copy, Arrange, Duplicate) opening `SelectionRotatePopup` with a live `0°–360°` slider (`steps = 359`, `"%d°"` readout) plus `0°`, `90°`, `180°`, `270°` quick-snap chips.
     - Works across both paged notes (`InteractionController` with `RotateSession`, `TransformItems` + `GlueFollow` + `reassignSelectionPages()` + `onItemsPlaced` anchor rebinding) and infinite canvases (`InfiniteEditor` + `CanvasSelection.rotateLiveBy`, holding `selectionMenuRect` steady during drag). Tracks explicit `lastDeltaDeg` so dragging out and returning to `0°` pushes no empty undo entry; non-rotatable `TextItem`-only selections are safely guarded.
  3. **Side Panel Whole-Page PDF & Image Insertion (`com.xnotes.custom.pdfinsert/{PageInsertPlacement,ImagePagePdfBuilder,InsertPagesDialog}.kt`, `res/values/strings_pdfinsert.xml`, `SidePanel.kt`, `Editor.kt`, `EditorActivity.kt`, `PageInsertMathTest.kt`):**
     - Added a prominent **`+ Add PDF / Image`** pill button at the top of the Side Panel `Pages` tab (matching `+ Add bookmark` in `Bookmarks`) opening `InsertPagesDialog` to choose **PDF** (all pages) or **Image** (single or multi-pick as whole pages) and exact placement (**At beginning**, **After page [1..N]** stepper/input, or **At end**), plus an **`Insert image page`** shortcut in each page thumbnail's `⋮` menu.
     - Converts picked images via `ImagePagePdfBuilder` (EXIF orientation, lossless JPEG pass-through when upright & within 3200px cap, downsampled lossless/high-quality PdfBox embedding otherwise, matching surrounding page width without stretching/cropping) and joins onto `doc.pdfFile` via `PdfJoin.append` inside `Editor.insertPdfAt` / `Editor.insertImagesAsPagesAt` as a single 1-step undoable `CompositeCommand(AddPage)` while preserving cover-at-index-0, existing `pdfPage` indices, markups, and bookmarks.
  4. **Hold-to-Draw Change Style "Match Current Pen" Option (`HoldShapeStyle.kt`, `InteractionController.kt`, `Editor.kt`, `InfiniteEditor.kt`, `CanvasMenus.kt`, `strings.xml`, `HoldShapeAndCurvesTest.kt`):**
     - Added `ActivePenStyle` and persisted `followPenStyle: Boolean` (`"follow_pen_style"` in `settings.json`, backward-compatible) to `HoldShapeStyle`; tracked `lastPenTool` so active pen attributes (color, width, neon on/off, neon intensity, plus dash if dashed) resolve accurately even while in Lasso/Select mode.
     - Added a **`Match current pen`** switch inside **Change style**'s Hold-to-Shape card working cleanly with both **`Apply to this`** (atomically restyles the selected shape in 1 undo step via `applyShapeStyleAtomically` without modifying defaults) and **`Make default`** (persists `followPenStyle = true` so all future Hold-to-Draw shapes track the live active pen dynamically while respecting Fill choices).
- **Verification:** **1,940 / 1,940** unit tests passing (`testDebugUnitTest` across `custom.*` [110], `canvas.*`, `format.*`, `core.model.*`, `core.text.*`, `settings.*`, `core.tools.*`, `core.infinite.*` — exit 0, 0 failed, 0 skipped); `assembleDebug` passing (`com.xnotes.md.debug`, `XNotes MD`, exit 0).
- **Post-Device Fixes & Polish (`2026-12-04`, follow-up to `38f4c6e`):**
  1. **Rotate Slider Positioned Above the Selection Bar (`CanvasMenus.kt`):** Replaced `ToolMenu` (Material3 downward `DropdownMenu`, which dropped straight over the selected drawing below the bar) with a compact floating `Popup` anchored to the full `SelectionMenu` bar using an upward-preferring `PopupPositionProvider` (`preferAbove = barAbove`) so the Rotate slider always sits cleanly above the bar (or below when the selection touches the top edge) and never blocks the live rotation preview.
  2. **Hold-to-Draw Exact Pen Width & 4-Layer Neon Fidelity (`HoldShapeStyle.kt`, `Outline.kt`, `ShapeTessellator.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`, `InfiniteEditor.kt`):**
     - Discarded upstream's `SHAPE_PEN_PARITY = 0.675` shrinkage on Hold-to-Draw and active-pen style matching (`HoldShapeStyle.exactPenHoldWidth` preserves exact `1.0× baseWidth` when pressure is off and the live interior ribbon pressure width when pressure is on; `exactPenHoldColor` preserves pen opacity when non-neon).
     - Upgraded `Outline.paintNeon` (paged shapes & connectors) and `ShapeTessellator.tessellate` (infinite canvas shapes & connectors via `InkPass.GLOW` + `GlowSpec`) to match `Stroke.paintNeon`'s 4-layer neon tube (wide bloom + tight saturated inner bloom + 10%-lightened body + exact 30% white core with no `1.0px` floor that washed out thin red neon lines on white paper), while preserving `Outline.glowRadius` bounds for upstream `NeonPaintBoundsTest`.
     - Fixed `InfiniteEditor.activePenShapeStyle()` reading stale `cfg.rgba` instead of `cfg.colorOverride ?: inkColor`, and stopped `saveHoldShapeDefault` from mutating unrelated `ShapeConfig` (preventing standalone Shape tool Fill from leaking into Hold-to-Draw).
  3. **Redesigned & Repositioned Change Style Popup (`CanvasMenus.kt`, `strings.xml`):** Moved `SelectionStylePopup` out of the downward `DropdownMenu` into a custom `Popup` using `SelectionAvoidancePositionProvider` (automatically opening to the right, left, or above the selected drawing so real-time live changes are never covered); removed the confusing `Follow pen colour` switch; added a live-preview 1-tap **`Match current pen`** row (colour/neon dot + exact width/neon/dash badge), truthful `Default: ...` status + `Reset to pen` chip, and pinned bottom **`Apply to this`** and **`Apply as default`** buttons that immediately apply and close the popup.
  - **Verification:** **1,514 / 1,514** targeted unit tests passing (`testDebugUnitTest` across `custom.*` [111], `canvas.*`, `core.model.*`, `core.infinite.*`, `settings.*`, `format.*` — exit 0) + `assembleDebug` passing (`com.xnotes.md.debug`, `XNotes MD`, exit 0).

### Phase 15 — Notewise-Style Continuous Hold-to-Draw Manipulation (All Shapes), Push-Text Image Persistence Fix, Right-Side Vertical Page Slider & Image Polar Corner Gestures
- **Date:** `2026-12-08`
- **Goal:** Keep hold-to-draw shapes live-adjustable while the pen remains held down after snapping (with 45° magnetic detents for every shape), fix the bug where push-text (`INLINE_BLOCK`) images turned into overlays after switching tabs or exiting/reopening, add a right-side draggable vertical page navigation slider, and keep pasted/inserted images selected with matching hold-gesture corner resize + 45°-snapped rotate.
- **What Changed:**
  1. **Notewise-Style Continuous Hold-to-Draw Manipulation for Every Shape (`com.xnotes.custom.shapes.HoldShapeManipulator.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`, `InfiniteEditor.kt`, `HoldShapeManipulatorTest.kt`):**
     - Added `HoldShapeManipulator` with `AngleSnapper` (45° magnetic detents at `0°, 45°, 90°, 135°, 180°, 225°, 270°, 315°` using `±5.5°` enter / `±8.0°` exit hysteresis + tactile haptic tick on snap) and `HoldSession` covering every recognized shape via 4 anchor modes: `ENDPOINT` (lines/arrows: fixed far endpoint, pen stretches/rotates near end), `CORNER` (rectangles/squares/diamonds/triangles/polygons: grabs corner nearest pen tip, anchors opposite corner or opposite edge midpoint for triangles), `CENTER_RADIAL` (circles/ellipses/capsules/rings/pies/arcs/clouds/hearts: center-anchored radial resize & rotation), and `OPEN_CHORD` (parabolas/sine-cosine waves/open curves/polylines: far-end anchored chord scale & rotation).
     - Added `PointerMode.HOLD_SHAPE` (paged notes) and `CanvasPointerMode.HOLD_SHAPE` (infinite canvases) with stylus palm rejection, `3dp` jitter slop so stationary lifts stay crisp, live visual pivot dot + active grabbed handle halo + dashed snap guide + viewport degree badge (`drawReadout(..., snapped)`), deferred `SelectionMenu` until pen-up, clean `abortGesture`/`beginPinch` finalization, and 1-step Undo.
  2. **Fixed Push-Text (`INLINE_BLOCK`) Images Turning Into Overlays After Tab Switch or Exit/Reopen (`Clone.kt`, `AnchorEngine.kt`, `Editor.kt`, `AnchorEngineTest.kt`):**
     - **Root Cause:** `Document.snapshot()` (used by every autosave, tab switch `flushAutosave()`, exit `flushThen()`, and session persist) and `Document.deepCopy()` constructed fresh `Document` instances with empty `AnchorRegistry` maps, silently stripping `anchors.json` and `xnotes:uid` attributes on every save!
     - Fixed `Document.snapshot()` to copy `anchors.snapshot()` and `anchors.snapshotSpacers()`, fixed `Document.deepCopy(measurer)` to remap item anchors onto cloned items + copy spacers, added `noteWriteJob?.join()` in `Editor.openFrom()` after `flushOutgoingBeforeSwitch()` to eliminate rapid-tab-switch read races, and updated `AnchorEngine` (`itemOrigin`, `inlineBlocksFor`, `inlineBlocksStamp`, `bindInlineImage`, `computeAnchorForItem`, overlay-stroke inheritance) to use `item.bounds()` so rotated push-text images reserve their full rotated bounding-box height and reflow text cleanly.
  3. **Right-Side Draggable Vertical Page Navigation Slider (`com.xnotes.custom.ui.VerticalPageSlider.kt`, `Editor.kt`, `EditorActivity.kt`, `FloatingCanvasViewer.kt`, `strings.xml`, `PageSliderMathTest.kt`):**
     - Built S-Pen-safe `VerticalPageSlider` + pure-JVM `PageSliderMath` mounted at `Alignment.CenterEnd` in `EditorPane` (respecting `LocalToolbarCover` & floating strip clearance) and `PagedFloatingViewer` (10 dp inset clear of floating card resize border), replacing `CanvasView`'s raw 4dp square scrollbar (`view.scrollbarEnabled = false`).
     - Only the compact right-edge thumb hit target (`34.dp × 64.dp`) consumes touch (leaving the rest of the right margin completely free for S Pen writing); press-and-hold scrubs smoothly across continuous vertical scroll and paginated horizontal modes with a floating `"current / total"` page bubble, `try/finally` cancellation guard, `onGloballyPositioned` offset-loop immunity, and `controller.haltFling()`.
  4. **Auto-Selected Pasted/Inserted Images + Matching Hold-Gesture Corner Resize & Rotate (`HoldShapeManipulator.kt`, `CanvasSelection.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`, `Editor.kt`, `InfiniteEditor.kt`):**
     - `Editor.insertImageAt`, `Editor.insertImageInlineAt`, and `InfiniteEditor.insertImage` end any active text session and immediately select the newly added/pasted image (scrolling it into view if push-text reflow placed it on another page).
     - `selectionBox()` / `CanvasSelection.boxOf()` give lone `ImageItem`s their true rotated `Obb`; dragging any corner (`TL/TR/BL/BR`) invokes `CornerTransformSession` (opposite corner anchored, zero-tilt diagonal resize within `±8°`, smooth 45°-snapped rotation past `±8°` with haptic ticks & angle HUD); top rotate grip also snaps at 45° detents; `maybeSwitchBackAfterSelect()` never dismisses selected images; `syncSelectionPages()` and `endMove()` re-sync selection frame after inline reflow; Lasso single-tap image selection preserved on paged notes and mirrored on infinite canvases.
- **Verification:** **1,953 / 1,953** unit tests passing (`testDebugUnitTest` across 147 suites, `custom.*` [123] — exit 0, 0 failed, 0 skipped); `assembleDebug` passing (`com.xnotes.md.debug`, `XNotes MD`, exit 0).

### Phase 16 — Cloud Sync Conflict Fixes, Synced Multi-Device Priority, Per-File Sync & Custom Schedules, and Manual On-Demand App Settings Sync
- **Date:** `2026-12-11`
- **Goal:** Fix false sync conflicts where an outdated phone copy stayed as the main file while the updated tablet copy turned into `(Sync Conflict ...)`; add synced multi-device conflict priority (`1..5` / Auto Newest-Wins) while keeping normal one-sided edits syncing cleanly both ways (`Priority 2 → Priority 1` and `Priority 1 → Priority 2`); add per-file **Sync now** and per-file **Sync settings…** (with post-close delay) from every file's three-dot (`⋮`) menu; and add manual on-demand Cloud Sync for app settings & preferences (never auto-synced, with a `"Keep this device's 'Finger draws' setting"` option).
- **Root Causes Diagnosed & Fixed / Features Built:**
  1. **Sync Conflict Bug Fixes (`SyncState.kt`, `SyncEngine.kt`, `SyncConflict.kt`, `PageMerge.kt`, `XnoteBundle.kt`, `OpenNotes.kt`, `SessionStore.kt`, `Editor.kt`):**
     - Added local SHA-256 content hash (`localHash`) to `SyncState.Entry` and `verifyUnchangedFromBaseline()` in `SyncEngine.reconcileFile()` so Android SAF/FUSE/SD `COLUMN_LAST_MODIFIED` drift never falsely flags an unchanged local file as edited; added `.xnote` baseline fingerprint fast-forward inside `doConflict()` as defense-in-depth before merge refusal.
     - Fixed `SyncEngine.doConflict()` unconditionally keeping local and demoting remote to `(Sync Conflict ...)`: it now resolves conflicts via `SyncDeviceRegistry.decideConflictWinner()` (Device Priority first, Newest Modified Wins fallback on equal/unset priority). When remote wins, the cloud copy stays intact, replaces the local main file, and (when `keepConflictCopyOnPriorityOverride` is enabled) saves the losing local copy as `(Sync Conflict ...)` with `Record.localKept = false`.
     - Upgraded `PageMerge.merge()` & `XnoteBundle.merge()` with `preferRemote: Boolean` and same-shape per-page resolution so non-overlapping edits on both devices merge cleanly even when another page clashes, while the higher-priority device wins any clashed page.
     - Fixed open-file & session races: `Editor.prepareDocumentSwitch()` waits for in-flight `noteWriteJob`/`canvasWriteJob` (holding `OpenNotes.markWriting`) before firing `SyncCoordinator.onNoteClosed()`; `SessionStore` persists `diskModified`/`diskSize` so `Editor.restoreSession()` reloads fresh disk content pulled by background sync while the process was dead; `Editor.openFrom()` avoids marking unmodified PDFs `PdfExports.stale()` solely from read-only opens when Cloud Sync is active; `SyncEngine.walkRemote()` picks the newest file if Google Drive has duplicate filenames.
  2. **Synced Multi-Device Priority (`SyncDeviceRegistry.kt`, `SyncConfig.kt`, `LocalNoteStore.kt`, `SyncEngine.kt`, `SyncManager.kt`, `SyncPreferencesSection.kt`):**
     - Added `.xnote/sync-devices.json` (synced and merged by `priorityUpdatedAt` / `lastSeenAt` / `writtenAt` across Google Drive, Nextcloud/WebDAV, and Dropbox) reconciled first in every sync run.
     - Priority is consulted ONLY during genuine conflicts; normal one-sided edits from Priority 2 → Priority 1 and Priority 1 → Priority 2 always sync cleanly. Added `DevicePriorityCard` inside Cloud Sync showing this device and all synced devices with `Auto (Newest wins)` and `Priority 1 (Highest)`..`Priority 5` selectors plus `"Keep backup copy of lower-priority edit"` toggle.
  3. **Per-File Sync & Per-File Sync Settings (`SyncConfig.kt`, `SyncEngine.kt`, `SyncManager.kt`, `SyncWorker.kt`, `SyncCoordinator.kt`, `FileSyncSettingsDialog.kt`, `ExplorerTiles.kt`, `Backstage.kt`, `FilePreview.kt`, `Editor.kt`):**
     - Added `FileSyncRule` overrides (`direction`, `intervalMinutes`, `wifiOnly`, `syncOnAppOpen`, `syncOnNoteExit`, `noteExitDelaySeconds` `[0/10s/30s/1m/5m]`, `syncOnAppClose`) persisted per relative path in `sync_config.json` and automatically re-keyed/cleaned up on file rename, move, or delete (`Editor.onDocumentMoved` / `purgeDeleted`).
     - Added fast single-file `SyncEngine.syncSingleFile()` + WorkManager `SyncWorker.SINGLE_PATH` delayed jobs, and mounted **Sync now** and **Sync settings…** / **Sync settings (Custom)…** in Explorer file `⋮` menus, single-file selection `⋮` menu, and `FilePreview`.
  4. **Manual On-Demand App Settings & Preferences Cloud Sync (`CloudSettingsSync.kt`, `SyncPreferencesSection.kt`, `Editor.kt`, `strings_sync.xml`):**
     - Added manual **Upload settings** / **Download & apply** card inside Cloud Sync storing `.xnote/settings-backup.zip` and `.xnote/settings-backup.meta.json` directly in remote `.xnote/` (excluded from `LocalNoteStore.syncsFile()` so automatic note sync never touches them).
     - Added `preserveFingerDraws: Boolean = false` to `Editor.applySettingsBackup()` with a checked-by-default `"Keep this device's 'Finger draws' setting"` confirmation checkbox so Galaxy Tab S9 (S Pen) and Phone (finger) keep their preferred input mode while sharing pens, swatches, toolbars, presets, hold-to-shape defaults, theme, and custom fonts.
- **Verification:** **1,611 / 1,611** unit tests passing (`testDebugUnitTest` across `custom.*` [129], `canvas.*`, `format.*`, `core.model.*`, `core.text.*`, `settings.*`, `platform.*` — exit 0, 0 failed, 0 skipped); `assembleDebug` passing (`com.xnotes.md.debug`, `XNotes MD`, exit 0).

### Phase 17 (BrokenNote) — Live Optical AGSL Liquid Glass, Floating Toolbar & Scroll Fix, Redesigned Spring TabBar, Pen Neon + Opacity Fix, and Interactive Glass Settings
- **Date:** `2026-12-27`
- **Goal:** Eliminate the frozen ghosting/popping scrolling glass bug in BrokenNote, upgrade floating note-taking chrome to Nectarlink-level live optical convex lens refraction + crisp frost, fix the Floating Toolbar's missing blur/refraction, redesign the cramped Top Tab Bar with zero-recomposition spring gliding, fix Pen Neon hiding/stripping Opacity everywhere, and add live-preview Liquid Glass settings (`On/Off`, `Lens refraction %`, `Glass frost %`, and `Reset to default`).
- **Root Causes Diagnosed & Fixed:**
  1. **Zero-Lag Optical Liquid Glass Engine & Floating Toolbar Fix (`LiquidGlassBackdrop.kt`, `AppleGlass.kt`, `XnotesTheme.kt`, `InteractionController.kt`, `CanvasView.kt`, `ToolbarFrame.kt`, `TextFormatBar.kt`, `TextPresetsBar.kt`, `FloatingPageIndicator.kt`, `EditorActivity.kt`):**
     - Replaced the 0.25× throttled full-screen Gaussian blur with an Android 13+ AGSL `RuntimeShader` (`LiquidGlassLens`) implementing a C¹-continuous rounded-rect SDF outward normal (convex edge bending + subtle chromatic dispersion + directional top-left specular bevel + interior fast-exit path) chained over crisp hardware frost blur inside a pill-sized `GraphicsLayer` cached in `drawWithCache` (API 31–32 hardware blur fallback preserved).
     - Fixed the scrolling freeze/pop bug by restricting `interactionFrozen` in `InteractionController.updateBackdropFreeze()` strictly to `PointerMode.DRAW || PointerMode.ERASE` (preserving 0 ms S-Pen wet ink) while keeping live updates active during `PAN`, `PINCH`, and inertial fling, and calling `backdropBridge?.markCanvasPendingFrame()` in `CanvasView.requestRender()` for 0-frame-latency sync. Wired `pairedBackdrop` for split-screen dual-pane refraction under `TabBar`.
     - Fixed the main Floating Toolbar rendering unblurred/too transparent: moved `LocalInsideLiquidGlassSurface provides look.floating` inside the outer `Column`/`Row` content block of `ToolbarFrame.kt` (matching `TabBar`, `Popups`, `SidePanel`, `TextFormatBar`, `TextPresetsBar`, `FloatingPageIndicator`) so `Modifier.barPill()` materializes outside the nested-glass guard and gets identical optical refraction and frost.
  2. **Redesigned Top Tab Bar & Interruptible Spring Physics (`TabBar.kt`, `Toolbar.kt`, `EditorActivity.kt`):**
     - Replaced recomposing `Box` indicator sizing in `TabBar.kt` with a zero-recomposition `drawBehind` spring-gliding active pill (`dampingRatio = 0.78f, stiffness = 400f`), expanded tab width range (`128.dp..228.dp`), hid `×` on inactive tabs (freeing +26 dp for readable titles while keeping overflow-menu close), added subtle vertical hairline dividers between adjacent inactive tabs, tactile press scale, and a frosted capsule `TabCounterButton`. Upgraded `Toolbar.kt`'s `rememberGlide` to interruptible spring physics (`dampingRatio = 0.80f, stiffness = 430f`).
  3. **Pen Neon + Opacity Fix (`Popups.kt`, `Stroke.kt`, `Outline.kt`, `ItemMesher.kt`, `ShapeTessellator.kt`, `InteractionController.kt`, `InfiniteEditor.kt`, `HoldShapeStyle.kt`):**
     - Removed `&& !(hasGlow && glow)` in `Popups.kt` so the Opacity toggle & slider stay visible with Neon enabled; wrapped 4-layer neon rendering in `saveLayerAlpha(bounds, alpha)` in `Stroke.paintNeon` & `Outline.paintNeon`; scaled `GlowSpec` alpha channels in infinite-canvas GL (`ItemMesher`, `ShapeTessellator`); preserved pen opacity for Neon Hold-to-Shape strokes.
  4. **Interactive Liquid Glass Settings + Live Preview + Reset to Default (`Preferences.kt`, `Editor.kt`, `PreferencesPane.kt`, `strings.xml`, `SettingsTest.kt`, `HoldShapeAndCurvesTest.kt`):**
     - Added persisted `liquidGlassEnabled` (default `true`), `liquidGlassRefraction` (`0.65f`), and `liquidGlassFrost` (`0.35f`) synced across panes, calibrated wide unmistakable optical ranges (`0%` frost = crystal-clear `0 dp` blur; `100%` frost = `20 dp` heavy frost; `0%..100%` refraction = `0..20 dp` convex lens bend; OFF = 100% opaque solid surfaces), added a real-time `LiquidGlassLivePreview` card right inside **Preferences → General → Liquid Glass** plus a one-tap **Reset to default** button, and ensured static/OFF→ON toggles immediately re-snapshot (`invalidateSnapshot` / `scheduleFrameNotify`).
- **Verification:** Targeted unit tests passing (`SettingsTest`, `HoldShapeAndCurvesTest`, full targeted suites); both `app-release.apk` (36.25 MB, R8 + verified `assets/dexopt/baseline.prof` [6,422 bytes]) and `app-debug.apk` (64.04 MB) built cleanly; closed-loop live visible QA verified on `tablet_qa` (`2560×1600 @ 340dpi`, Android 16 API 36) across Light Mode, Dark Mode, Crystal Clear (`100%/0%`), Heavy Frost (`100%/100%`), Liquid Glass OFF (solid), Reset to default, Neon+Opacity live preview, motion filmstrip (`0` black frames, zero ghosting), `gfx-bench` (`0.0%` jank — 0/149 frames), and `logcat-check` (`0` crashes, `0` ANRs).

### Upstream PR Prep — Isolated Bug-Fix Branches Off `master` (Pending User Confirmation)
- **Date:** `2026-11-29`
- **Goal:** Prepare clean, minimal, `CONTRIBUTING.md`-compliant bug-fix branches directly off `upstream/master` (`96357d8`) for the highest-acceptance upstream fixes (zero fork bloat, zero `[FORK:...]` comments, plain imperative commit messages wrapped <= 72 columns, no AI commit trailers), verified with upstream unit tests and Kotlin compilation, pushed to `origin` without submitting upstream yet.
- **Branch 1 — `fix/inline-math-and-flow-layout`** (3 commits, 7 files, `+199/-19`):
  - `151038f` — `Set inline formulas in text style with tight inline padding` (`LatexInternals.kt`, `MathRendering.kt`)
  - `fb63c60` — `Scale list markers to prose ascent on tall math lines` (`FlowFrame.kt`, `FlowLayout.kt`, `FlowPainter.kt`, `FlowPainterTest.kt`)
  - `ac3aa85` — `Keep headings together and with their first line` (`FlowLayout.kt`, `FlowPaginationTest.kt`)
  - **Verification:** `:app:compileDebugKotlin` + `:app:testDebugUnitTest --tests "com.xnotes.core.text.*"` PASS (exit 0); full `:app:testDebugUnitTest` 2,675/2,676 PASS (sole failure is pre-existing Windows CRLF checkout check on `AI.md` in `TemplateTest.theBundledAiGuideHoldsTheSpecAndExamplesThatRead`).
- **Branch 2 — `fix/paper-color-theme-and-canvas-reset`** (2 commits, 2 files, `+50/-15`):
  - `d6d25aa` — `Reset infinite canvas paper colour when clearing or switching` (`InfiniteEditor.kt`)
  - `22b09c4` — `Resolve flow ink, code theme and table rules from paper luminance` (`Editor.kt`)
  - **Verification:** `:app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:testDebugUnitTest --tests "com.xnotes.core.model.*" --tests "com.xnotes.core.text.*" --tests "com.xnotes.ui.*" --tests "com.xnotes.platform.*"` PASS (exit 0).
- **Status:** Pushed to `origin` only; awaiting user review (Android version confirmation + optional before/after screenshots) before opening PR(s) on `shardulvs/xnotes-android`.

---

## 4. Master File Edit Map

### Custom Files (Zero Upstream Merge Conflicts)
- `app/src/main/java/com/xnotes/custom/markdown/AiMarkdownNormalizer.kt`
- `app/src/main/java/com/xnotes/custom/markdown/FlowToMarkdown.kt`
- `app/src/main/java/com/xnotes/custom/markdown/MarkdownSourceDialog.kt`
- `app/src/main/java/com/xnotes/custom/markdown/FlowFontScaler.kt`
- `app/src/main/java/com/xnotes/custom/markdown/TextStylePreset.kt`
- `app/src/main/java/com/xnotes/custom/markdown/TextPresetsBar.kt`
- `app/src/main/java/com/xnotes/custom/ui/FloatingPageIndicator.kt`
- `app/src/main/java/com/xnotes/custom/ui/VerticalPageSlider.kt`
- `app/src/main/java/com/xnotes/custom/ui/SwatchContrast.kt`
- `app/src/main/java/com/xnotes/custom/shapes/HoldShapeStyle.kt`
- `app/src/main/java/com/xnotes/custom/shapes/HoldShapeManipulator.kt`
- `app/src/main/java/com/xnotes/custom/shapes/CurveShapeFitter.kt`
- `app/src/main/java/com/xnotes/custom/pdfinsert/{PageInsertPlacement,ImagePagePdfBuilder,InsertPagesDialog}.kt`
- `app/src/main/java/com/xnotes/custom/anchor/FlowAnchor.kt`
- `app/src/main/java/com/xnotes/custom/anchor/AnchorEngine.kt`
- `app/src/main/java/com/xnotes/custom/anchor/AnchorCodec.kt`
- `app/src/main/java/com/xnotes/custom/anchor/AnchorCommands.kt`
- `app/src/main/java/com/xnotes/custom/pagecolor/UnifiedPageColor.kt`
- `app/src/main/java/com/xnotes/ui/PageColorControl.kt`
- `app/src/main/java/com/xnotes/custom/export/PageRangeParser.kt`
- `app/src/main/java/com/xnotes/custom/export/SelectiveExportDialog.kt`
- `app/src/main/java/com/xnotes/custom/multiwindow/WindowRegistry.kt`
- `app/src/main/java/com/xnotes/custom/tabs/{TabModels,TabManager,TabBar,TabIcons}.kt`
- `app/src/main/java/com/xnotes/custom/floating/{FloatingWindowState,FloatingDocumentSession,FloatingCanvasViewer,FloatingWindowOverlay,SplitDropOverlay,FloatingIcons}.kt`
- `app/src/main/java/com/xnotes/custom/sync/{CloudService,CloudSettingsSync,LocalNoteStore,OpenNotes,SecureBlob,SidecarMerge,SyncConfig,SyncConflict,SyncCoordinator,SyncDeviceRegistry,SyncEngine,SyncLog,SyncManager,SyncNotifications,SyncState,SyncTimeFormat,SyncWorker}.kt`
- `app/src/main/java/com/xnotes/custom/sync/merge/{PageMerge,XnoteBundle}.kt`
- `app/src/main/java/com/xnotes/custom/sync/gdrive/{DriveApi,DriveStorage,GoogleDriveService,GoogleDriveSignIn}.kt`
- `app/src/main/java/com/xnotes/custom/sync/nextcloud/{NextcloudDav,NextcloudService}.kt`
- `app/src/main/java/com/xnotes/custom/sync/dropbox/{DropboxApi,DropboxService}.kt`
- `app/src/main/java/com/xnotes/custom/sync/ui/{BatteryRestriction,FileSyncSettingsDialog,SyncIcons,SyncPreferencesSection,SyncProgressStrip,SyncStatusRow}.kt`
- `app/src/main/res/values/{strings_tabs,strings_floating,strings_sync,strings_pdfinsert}.xml`, `app/src/main/res/xml/network_security_config.xml`
- `app/src/test/java/com/xnotes/custom/markdown/AiMarkdownTest.kt`
- `app/src/test/java/com/xnotes/custom/markdown/FlowFontScalerAndPresetsTest.kt`
- `app/src/test/java/com/xnotes/custom/shapes/HoldShapeAndCurvesTest.kt`
- `app/src/test/java/com/xnotes/custom/shapes/HoldShapeManipulatorTest.kt`
- `app/src/test/java/com/xnotes/custom/ui/PageSliderMathTest.kt`
- `app/src/test/java/com/xnotes/custom/ui/SwatchContrastTest.kt`
- `app/src/test/java/com/xnotes/custom/ui/SelectionRotateTest.kt`
- `app/src/test/java/com/xnotes/custom/pdfinsert/PageInsertMathTest.kt`
- `app/src/test/java/com/xnotes/custom/anchor/AnchorEngineTest.kt`
- `app/src/test/java/com/xnotes/custom/pagecolor/UnifiedPageColorTest.kt`
- `app/src/test/java/com/xnotes/custom/export/PageRangeParserTest.kt`
- `app/src/test/java/com/xnotes/custom/multiwindow/WindowSlotManagerTest.kt`
- `app/src/test/java/com/xnotes/custom/tabs/TabManagerAndLayoutTest.kt`
- `app/src/test/java/com/xnotes/custom/floating/FloatingWindowStateTest.kt`
- `app/src/test/java/com/xnotes/custom/sync/{XnoteBundleMergeTest,SyncEngineTest,SyncConfigAndProvidersTest}.kt`
- `.github/workflows/build-apk-release.yml`, `scripts/sync-upstream.ps1`, `SYNC_UPSTREAM.md`, `XNOTES_MD_ECOSYSTEM.md`, `PROGRESS.md`

### Modified Upstream Files (Keep Diffs Minimal & Marked with `// [FORK:...]`)
- **Build & Identity:** `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`, `app/src/debug/res/values/strings.xml`, `app/src/main/res/values/strings.xml`
- **Model & Serialization:** `Document.kt`, `Clone.kt`, `DocumentCodec.kt`, `FlowXml.kt`, `Outline.kt`, `Preferences.kt`, `Settings.kt`, `SettingsBackup.kt`, `JsonStore.kt`, `ViewStateStore.kt`, `SessionStore.kt`
- **Text, Layout & LaTeX:** `TextFlow.kt`, `FlowEditor.kt`, `FlowFrame.kt`, `FlowLayout.kt`, `FlowPainter.kt`, `LatexInternals.kt`, `MathRendering.kt`
- **Templates & Interaction:** `TemplateLibrary.kt`, `ShapeRecognizer.kt`, `ShapeTessellator.kt`, `CanvasState.kt`, `CanvasSelection.kt`, `FlowTextController.kt`, `InteractionController.kt`, `InfiniteInteraction.kt`
- **UI & Editors:** `EditorActivity.kt`, `Editor.kt`, `InfiniteEditor.kt`, `SidePanel.kt`, `ColorPicker.kt`, `Toolbar.kt`, `InfiniteToolbar.kt`, `ToolbarCustomizer.kt`, `Labels.kt`, `ReadingIslands.kt`, `Backstage.kt`, `ExplorerTiles.kt`, `FilePreview.kt`, `CanvasMenus.kt`, `TextFormatBar.kt`, `TextStyleBar.kt`, `TextToolConfigPopup.kt`, `NoteSettingsPanel.kt`, `CanvasSettingsPanel.kt`, `TemplatePicker.kt`, `NewNoteScreen.kt`, `PreferencesPane.kt`
- **Tools Model & Tests:** `ToolbarLayout.kt`, `ToolbarLayoutTest.kt`

---

## 5. Critical Invariants (Never Break These!)

1. **Upstream Unit Tests Must Stay 100% Green:**
   - `FlowXmlTest.plainContentStaysUnstyledInTheMarkup`: never emit `xnotes:uid` on unanchored paragraphs, and omit `xnotes:line-spacing` / `xnotes:heading-color` / `xnotes:math-color` when at defaults.
   - `FlowXmlTest.aHeadingWritesTheSizeItsLevelSetsForOlderReaders`: `HEADING_SCALE[0]` MUST stay `2.0` and `HEADING_SCALE[1]` MUST stay `1.75` (`12pt * 1.75 = 21.0pt`).
   - `MarkdownParserTest`: keep AI normalization inside `AiMarkdownNormalizer`, never alter raw CommonMark rules directly.
2. **S Pen Low-Latency Ink Untouched:** Never modify `FrontInk`, `StylusButtons`, or `StrokeEngine`.
3. **Anchor Dirty-Page Invalidation:** Always invalidate `anchorSync.dirtyPages` inside `Editor.republishFlow(invalidate)` even when `invalidate == false`, and keep `flowStamp()` sensitive to `AnchorEngine.inlineBlocksStamp(doc)` (returning `0L` when empty).
4. **Scaled Display Math Pending State:** In `FlowLayout.kt`, if a scaled display formula returns `MathSize.Pending`, `showState` MUST stay `MathShow.PENDING`.
5. **PDF Color Precedence:** Manual per-note PDF filter sliders (`ViewOverrides`) take priority unless cleared by an explicit `setAllPagesColor` / `setCurrentPageColor` action; otherwise `page.resolvedPageColor(doc, globalPageColor)` drives PDF tinting/anti-inversion cleanly.
6. **`ToolbarItem.TABS` Enum Ordering:** `TABS("tabs")` MUST remain appended at the end of `enum class ToolbarItem` (after `EXPORT`), with `TABS to HOME` in `INSERT_AFTER`, so legacy canvas layout migrations in `ToolbarLayoutTest` append `HOME` before slotting `TABS`.
7. **Direct Document Switching (`Editor.prepareDocumentSwitch()`):** Always invoke `prepareDocumentSwitch()` before installing any new `.xnote`/`.pdf`/`.xcanvas` so outgoing edits flush, `canvasOpen` resets to `false`, open PDFs release, and `WindowRegistry.slots` clears BEFORE `SyncCoordinator.onNoteClosed` fires. Preserve unstripped filenames (`activeDocumentDisplayName` / `queryDisplayName`) in `openTabs` and `openDocumentAsync`.
8. **Floating Window `GlWetPad` & Full-Screen Safety:** The Floating Window MUST render through a plain Skia `CanvasView` / `AndroidRenderer` inside a non-focusable Compose `Popup` (`clippingEnabled = false`) with `renderScale = 1.0` and viewport-adaptive `computeCacheBudget`, NEVER instantiate `GlWetPad` or `GLSurfaceView`, NEVER move `AndroidView(CanvasView)` via `movableContentOf` across separate `Popup` windows (let each Popup attach its own `CanvasView` bound to the shared `session` after `prepareViewportTransition()`), and isolate temp files in `cacheDir/floating_sessions/<uuid>/`.
9. **Cloud Sync `anchors.json` Preservation:** `XnoteBundle.merge()` MUST include `anchors.json` in `docFingerprint()`, preserve unchanged or one-sided `anchors.json`, and refuse merge (`Reason.NOTE_SETTINGS` → safe conflict copy) on both-sided `anchors.json` edits or any shifted anchored page index.

---

## 6. Cloud Sync — Google Drive OAuth & Keystore Setup Reference

| Item | Exact Configuration |
| :--- | :--- |
| **Auth Mechanism** | Google Play Services `Identity.getAuthorizationClient()` + direct OkHttp Drive REST API v3 with scope `https://www.googleapis.com/auth/drive.file` (**no `google-services.json`, no hardcoded client secret, no redirect URI in repo**). |
| **Google Cloud Project** | `Virtual Trying` — **Google Drive API** enabled; OAuth Consent Screen set to **External / Testing** mode with the user's Gmail under **Audience → Test users** (zero Google verification wait for personal use). |
| **Public Android OAuth Client ID** | `388807860829-oi6loa3ilarv1g7uno8sl9grr3hme22a.apps.googleusercontent.com` *(local JSON backup kept outside git at `D:\DREAFTs\`; **NEVER commit** `client_secret_*.json` to the repo).* |
| **Package + Keystore SHA-1 Binding** | Package **`com.xnotes.md.debug`** + SHA-1 **`CE:EA:52:BF:D2:6C:3D:B1:38:B0:B3:2C:94:18:FA:D6:C5:A4:AE:B7`** — matches **both** local `C:\Android\.android\debug.keystore` and GitHub Actions `DEBUG_KEYSTORE_BASE64` secret so local & CI debug APKs authorize automatically. *(Sponka's OAuth credentials cannot be reused because Play Services binds Android OAuth to `(packageName, SHA-1)`.)* |
| **Release Build Note** | If a separate release keystore / `com.xnotes.md` build is added later, create a second **Android OAuth 2.0 Client ID** in `Virtual Trying` bound to `com.xnotes.md` + the release keystore SHA-1. |
| **Google Drive Scope Behavior** | `drive.file` grants access **only** to folders and files created by XNotes MD itself — manually uploaded Drive web/app folders won't appear; create or choose the sync folder from inside XNotes MD. |
| **Zero-OAuth / Alternative Providers** | **Nextcloud / Generic WebDAV** (server URL + username + app password; optional Generic WebDAV mode skipping Nextcloud OCS; HTTPS-only default; zero cloud console setup) and **Dropbox** (OAuth2 PKCE browser copy-paste flow with optional custom App Key). |

---

## 7. Roadmap / Open Ideas

- [ ] **Release-Signed Build (`assembleRelease`)**: Dedicated release keystore + R8-shrunk `com.xnotes.md` build.
- [ ] **Inline Image Alignment & Mode Toggle**: Left/Center/Right alignment + 1-tap Push-Text ↔ Overlay switch inside `SelectionMenu`.
- [ ] **Optional Visual Anchor Indicator**: Subtle pin badge / tether preview when selecting anchored strokes or images.
- [ ] **Periodic Upstream Syncs**: Run `.\scripts\sync-upstream.ps1` when `shardulvs/xnotes-android` ships v0.9.12+.

---

## 8. Protocol for Future AI Sessions

After completing any new phase or notable fix on `custom/main`:
1. Append a new `### Phase N — ...` entry under **Section 3** with commit hash, goal, root cause/fix, and exact files created/modified.
2. Update **Section 2 (Current Snapshot)** and **Section 4 (Master File Edit Map)** if new files were added.
3. Keep `XNOTES_MD_ECOSYSTEM.md` (both repo root and skill reference) in sync for architectural changes.
4. **MANDATORY AUTO-PUSH RULE (User-Requested Standing Rule):** After every code change, once unit tests (`testDebugUnitTest`) AND debug APK build (`assembleDebug`) pass and verify cleanly, **ALWAYS commit on `custom/main` and push to `origin/custom/main` automatically without asking first** (`git -c http.sslBackend=openssl -c http.version=HTTP/1.1 push origin custom/main`), so GitHub Actions immediately builds and publishes the updated Release APK for the user's tablet.
5. For docs-only commits (no code changes), include `[skip ci]` in the commit message so GitHub Actions does not publish a duplicate APK release.
