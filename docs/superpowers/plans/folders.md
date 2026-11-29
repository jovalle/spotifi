# Folder Covers Implementation Plan

**Goal** — Make playlist folders recognizable at a glance in Spotify desktop’s Your Library. A folder named `00 CORE` should show a square cover with a large `00`.

**Design** — Add a Spicetify library extension that reads each visible folder’s name from Spotify’s library model and generates a small, high-contrast PNG. Mount the image in the native artwork slot where it exists. In Spotifi’s compact layout, use the folder’s leading icon position so the number stays visible when the row has little or no accompanying text.

**Scope assumption** — This plan targets the desktop client shown in the preceding issue. Android’s Saved In and the Spotify web player would need their own integrations.

Spotify’s documented image-upload endpoint accepts playlist IDs. Rendering covers locally lets the extension use the existing folder identity and display them offline. [Spotify’s playlist cover API](https://developer.spotify.com/documentation/web-api/reference/upload-custom-playlist-cover)

## Cover rules

- Use a leading run of digits followed by a separator or the end of the title. Preserve it as text, including leading zeroes. `00 CORE` renders `00`, `07 — Archive` renders `07`, and `2024` renders `2024`.
- Use up to two Unicode initials when there is no numeric prefix. `Deep Cuts` renders `DC`. Use Spotify’s folder icon when there is no usable mark or when the artwork cannot render.
- Center the mark in bold type against a dark, contrasting background. Choose the background deterministically from the folder URI, and fit the text to the actual artwork area. Preserve Spotify’s full folder title and accessible name in every layout. The cover image is decorative.
- Use the existing library layout and preserve the row’s link, focus, tooltip, nesting and context menu. Existing playlist and album artwork continues through Spotify’s own renderer.

## 1. Generate the cover

**Files** — `modules/library/folders.js` and `tests/javascript/folders.test.js`.

- [ ] In the existing Node test style, add `folder marks preserve leading zeroes` and `folder marks handle unnumbered and missing titles`. Assert that `folderMark(name)` returns `00`, `07`, `2024`, `DC`, `ÉJ` for `Éxitos Jueves`, and `null` for an empty or whitespace-only name. Verify that a numeric string inside a word does not qualify as a prefix.
- [ ] Add `folder covers reuse art and refresh on rename`. Assert that repeated requests reuse the image, a rename from `00 CORE` to `09 CORE` redraws with `09`, and a failed render returns `null`.
- [ ] Run `node --test tests/javascript/folders.test.js` and confirm the missing behavior fails.
- [ ] Implement `folderMark(name) → string | null` and `folderCover(uri, name) → string | null` inside the extension. Render each mark to a square 128×128 canvas and return a PNG data URL. Use a small palette with at least 4.5:1 foreground contrast and a bounded in-memory cache keyed by URI and mark so scrolling reuses images and renames refresh them. Return `null` if canvas creation or encoding fails.
- [ ] Run the focused test again and confirm the cover checks pass.

## 2. Put covers on folder rows

**Files** — `modules/library/folders.js`, `modules/manifest.json` and `tests/javascript/folders.test.js`.

- [ ] Inspect actual desktop folder rows in expanded, collapsed and compact Your Library. Record the stable library root, folder type and artwork anchor for each layout in the fixture. Start from the `libraryItem` metadata pattern in `modules/settings/settings.js`.
- [ ] Add a fixture for a numbered folder next to a playlist, then recycle the folder row into another folder and into a playlist. Assert that the numbered folder gets one image with `alt=""`, a second scan creates no duplicate, the replacement folder gets its own image, and the playlist exposes its native art. Include a nested folder, absent metadata and a missing artwork anchor.
- [ ] Run `node --test tests/javascript/folders.test.js` and confirm the new row checks fail.
- [ ] Implement `syncFolderCover(row) → void`. Use folder type and URI from the row’s model, use the title solely to derive the mark, and replace or clear only the extension-owned image when the row identity changes. Use a non-interactive image in the existing leading space and retain the native icon as the fallback. Reconcile visible rows on mount and coalesce library DOM changes into one scan per frame. If the library remounts, bind to the new root. Ignore mutations caused by inserting the cover itself.
- [ ] Add `folders.js` to the `library` entry in `modules/manifest.json` and rerun the focused test. The existing installer and wheel resource paths read this manifest.

## 3. Verify in Spotify desktop

- [ ] Run `make check`. Run `make build` and check the newly built wheel with `uv run python tests/packaging/check_wheel.py <wheel>` to verify the extension ships and resolves from an installed copy.
- [ ] In the patched desktop client, verify that `00` is legible at the smallest folder slot in the collapsed sidebar and that the cover, full name and hierarchy read correctly in expanded and compact views. Check an unnumbered folder, a nested folder, two folders with the same prefix, and a rename while the folder row is visible.
- [ ] Scroll through enough items to recycle rows and switch library views. A folder cover should never briefly stick to a playlist, and each folder should show at most one image. Open a folder with the mouse and keyboard, and open its native context menu.
- [ ] Relaunch and test with the network unavailable after the library has loaded. Visible folder rows should still render their covers from their existing metadata. Confirm that the extension adds zero network requests.
