# Upstream Sync & Fork Architecture Guide (`XNotes MD`)

This fork tracks **`shardulvs/xnotes-android`** (`upstream`) while keeping all custom Markdown + Text-Anchored Ink/Image features cleanly isolated so future upstream releases merge smoothly.

## Branch Layout

| Branch | Purpose | Rule |
| :--- | :--- | :--- |
| `master` | Clean mirror of `upstream/master` | **Never commit directly here.** Only fast-forward from `upstream`. |
| `custom/main` | Your active custom build (`XNotes MD`) | All custom work lives here. Merge upstream releases into this branch. |

## Syncing Future Upstream Releases

Run the helper script from PowerShell:

```powershell
.\scripts\sync-upstream.ps1
```

Or specify a specific release tag:

```powershell
.\scripts\sync-upstream.ps1 -Ref v0.9.12
```

## Architectural Isolation Rules

To keep merge conflicts minimal when `shardulvs` updates `Editor.kt` and other large files:
1. **Custom code lives in dedicated packages:**
   - `com.xnotes.custom.markdown` — AI Markdown normalizer, Flow ↔ Markdown serializer, Raw Source editor dialog, paste styling helpers.
   - `com.xnotes.custom.anchor` — Persistent paragraph IDs, `FlowAnchor` model, `AnchorRegistry`, drift-free cross-page `AnchorEngine`, and `anchors.json` ZIP codec.
2. **Upstream files contain only tiny tagged hooks** marked with `// [FORK:markdown]` or `// [FORK:anchor]`.
3. **`.xnote` file compatibility:** Anchor metadata is stored in an optional `anchors.json` ZIP entry and `xnotes:uid` attributes in `flow.xml`. Official XNotes safely ignores both, so your notes remain 100% readable by stock XNotes.
4. **Side-by-side install:** Debug builds use `applicationIdSuffix = ".md.debug"` (`com.xnotes.md.debug`, app name **XNotes MD**) so you can install both official XNotes and your custom build side-by-side.
