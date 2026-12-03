# Verification — Readwing 0.3.2

## Relative brightness and Books return — 27 November 2026

Left-third brightness swipes now change the current level by 50 percentage points per quarter-screen of travel. Each swipe starts wherever the finger lands, includes its initial movement after gesture recognition, and can be repeated to reach the existing 1% and 100% limits. Books is anchored at the middle left of the quick wheel and uses the existing back-chevron icon.

- Build, all **26 JVM tests**, and lint passed (**0 errors, 70 warnings**).
- **13 emulator checks passed at each size**, ordinary 411 dp width and compact 320 dp width: relative downward/upward deltas, different starting positions, repeated swipes, both limits, preserved ink/position, keyboard opening, middle-left Books placement, tapping Books to leave the reader, and retained brightness. Four of these checks cover fixture scanning. Reading preferences/position and emulator dimensions were restored afterward.
- Inspected rendered ordinary and compact menus: `verification/reader-controls/wheel.png` and `wheel-compact.png`. Logs: `.tools/reader-controls-{build,checks,compact-checks,package}.log`. The first test attempt selected an accessibility label without a click action; the final harness uses the same coordinate fallback as the existing Contents checks and both runs pass.
- Final APK: `dist/Readwing.apk`, SHA-256 `9F03E45F18B3140BC7B1F8D75DA31BC112D83CFC43715182EF58FA500A7B6F9D`, matching the build output. Checked on the dedicated emulator; no physical-phone installation performed.

## Local Sir Knote connection — 27 November 2026

Readwing Books to get now edits a special Sir Knote list on the same Android phone/profile. Sir Knote owns the note and its normal title, Books tag, color and pinned state; Readwing exposes only the rows. Both editors use the same transactional writer for this note. Item IDs and field-level changes preserve unrelated edits. The provider checks the caller's package and existing signing certificate; Readwing also verifies Sir Knote's certificate. The client has no INTERNET permission, periodic worker or standing service.

Existing Readwing rows migrate once with their IDs, checks and order. SQLite receipts make migration and operation replay idempotent. The Readwing cache and outgoing journal are committed before sending; unavailable Sir Knote leaves edits queued, and resume/Retry reconnects. Stale updates do not resurrect deleted rows or a deleted master list. Blank Sir Knote input drafts remain private to that editor's representation and are omitted from Readwing's shared snapshot.

- **26 Readwing JVM checks passed**, including 8 new protocol/concurrent-edit cases. **121 Sir Knote JVM checks passed** using JUnitCore with the Gradle-resolved test classpath; Gradle's test worker intermittently failed its local socket connection. Running the same compiled suite directly passed and regenerated the existing Android fixture assets.
- **14 isolated Sir Knote repository/controller checks passed:** migration/replay, special type/tag, metadata retention, concurrent text/check updates, the existing controller writer, live editor changes, Undo, deleted-list behavior and stored decoding.
- **14 actual cross-app checks passed on the dedicated API 36 emulator:** existing-data migration and reconnect, writing through Readwing's real UI, the same list in Sir Knote, editing there, live update of an already-open Sir Knote editor, title/pin/color retention, Readwing's items-only view, a shared checkbox, and a durable outgoing edit while Sir Knote was disabled followed by exactly-once replay when re-enabled. Confirmed that Readwing has no network permission.
- An independent shell caller was denied provider access with SecurityException. Both APK signatures match the pre-existing certificates. The mirrored protocol files are identical apart from package declarations.
- **Lint: 0 errors** in both apps (Readwing 70 warnings; Sir Knote 40). The exported-provider warning is covered by the explicit caller/certificate gate and denial check; the client retains application context and intentionally commits its outgoing journal before IPC.
- Inspected both rendered surfaces, color/tag/pin controls, live updated contents and Readwing's keyboard state. Captures: `verification/books-link/`. Earlier UI harness failures involved targeted input injection and accessibility label/selection child nodes; the final complete run passed without further product changes.
- Logs: `.tools/books-link-build.log`, `.tools/books-link-repository.log`, `.tools/books-link-cross-app.log`, `.tools/books-link-denied-caller.log`; Sir Knote logs in `E:/Codex/AIChat/.tools/books-link-{jvm-direct,emulator-check-build,phone-build}.log`. Pre-change snapshots are in each app's `.tools/books-link-before/`.
- Delivered **Readwing** `dist/Readwing.apk` (0.3.2 / code 5), SHA-256 `5E92C16A1A7C255C62DDAA2F99EE94B608E45C851E19DB0BAF7643981811229F`.
- Delivered **Sir Knote** `E:/Codex/AIChat/dist/SirKnote.apk` (0.3 / code 3, arm64-v8a), SHA-256 `404BF42E9BC1DD15E16DF1A421EA8D620C1B9BF715EEA8F456AB335AB6E5290A`.

Both updated APKs must be installed to connect. The emulator used a separately built x86_64 Sir Knote APK from the same Kotlin sources. No physical-phone installation or physical-phone behavior check was performed. The fixture list remains on the disposable emulator and Sir Knote was re-enabled after the unavailable-app check. Cross-device sync is outside this local connection.

## Settings cleanup and Books to get — 27 November 2026

Settings now shows setting names and values without the descriptive paragraphs, speed nicknames, animation-preview cards or tea sign-off. Page turn is a local choice menu, duration displays milliseconds (hidden for Instant), and vibration uses an accessible on/off icon. Library actions retain their existing behavior with their names alone.

Books to get expands first within Settings. It borrows Sir Knotes' editable checklist rows, Enter/Next continuation, handle-based dragging with a drop marker and edge scrolling, tap/accessibility Move up/down, and active-row deletion with local Undo. Titles, checked states and stable item order persist separately from the book collection; unused blank drafts are not saved. The compact check exposed a wrapped caret below the keyboard, which was fixed by bringing the caret into view as text, selection and keyboard bounds change.

- Final build, all **18 JVM tests**, and lint passed (**0 errors, 63 existing warnings**).
- **14 targeted settings workflow checks passed at each size**: the ordinary emulator layout and 320 dp width / 1.3 font scale. Covered consecutive entries, saved checks, drag/drop, tap reorder, editing, deletion/Undo, collapse/reopen, empty-entry exit and activity restart. Inspected day/night and keyboard captures in `verification/settings/` and `verification/settings/compact/`. The tests restore their saved preferences and list; emulator density/font scale were restored.
- Reader regression also passed all **30 checks** after the settings controls changed; the subsequent caret fix only affects the new checklist.
- Evidence logs: `.tools/settings-final-build.log`, `.tools/settings-workflow-final.log`, `.tools/settings-compact-final.log`. Pre-change source/screen snapshot: `.tools/settings-before/`. Earlier failed test captures are kept under `.tools/settings-earlier-checks/`.
- Delivered `dist/Readwing.apk`, version 0.3.2 / code 5, SHA-256: `566479FBF9CA599FBB1DBB49A2BB3BBC25CD288D129EE00FDDF8C1C5055650FA`. Installed and checked on the dedicated emulator; this update has not been installed on the physical phone.

## Empty shelves — 27 November 2026

Shelf view omits shelves with no visible matching books. Empty shelves remain in the plain list and as destinations when books are selected; shelf records and hidden-shelf recovery are preserved.

- Built 0.3.2 / code 5. All 18 unit tests and 29 Android shelf checks passed. The first shelf run missed the inline creation field; the complete rerun passed without product or test changes.
- Inspected the rendered overview with an empty shelf first and a populated shelf second. Checked that shelf view omits the empty shelf, list view retains it, and a search with no matches omits both shelf headers. Evidence: `verification/readwing/empty-shelves.png`; build/check logs: `.tools/readwing-empty-shelves-{build,checks,recheck}.log`.
- APK SHA-256: `64198A94B1D900BD948579C4EF783A578E6C67B74D5A7368B719AC05175E5DE4`.
- Installed on the physical phone and verified the installed APK hash. All 49 books, organization and shelf JSON matched the pre-update snapshot. Reading-state changes were confined to the same active book (day mode, font size and position changed during this work); other reading-state entries matched, and no preferences were overwritten.

## Readwing rename and Claude shelf update — 27 November 2026

Built and installed `dist/Readwing.apk`, version 0.3.1 / code 4. Android reports the launcher label as **Readwing**. The package, signing key, stored preferences and collection schema retain their identities for an in-place update.

- Included Claude's current shelf artwork and interaction changes: wood boards, cover-derived spine colours, bookends, long-press book actions, the quieter overview header, and collection actions inside Settings.
- Replaced the incomplete crossed-out-eye strokes with a complete interrupted eye outline, pupil and diagonal slash. Inspected the actual rendered icon and tapped it to restore a hidden fixture shelf.
- Renamed displayed app references, launcher label, project display name, export filename and build/install artifact to Readwing. Kept internal package/bridge/schema identifiers compatible with existing books and exports.
- **18 unit tests and 79 Android checks passed:** 29 shelf/read/move/UI, 30 reader, 20 collection. The settings-based New shelf path is exercised, including scrolling to it. The long-press shelf menu was also checked with the current read/favourite/pin state.
- **Lint:**0 errors, 63 warnings. Logs: `.tools/readwing-build.log`, `.tools/readwing-{shelves,reader}-checks.log`, `.tools/readwing-populated-preview.log`. Rendered evidence: `verification/readwing/overview.png`, `hidden-eye.png` and `book-menu.png`.
- Installed APK SHA-256 matched the delivered artifact. On the physical phone, the 49-book library, complete shelf/organization JSON and 78 stored reading-state entries were unchanged across the update.

APK SHA-256: `8528ECD08DF43D120A3455AA3ECD65AACC262A9A8FD802BF44E0329BDE1E4966`.


## Shelf organization and phone curation — 27 November 2026

Delivered and installed `dist/Leaf.apk`, version 0.3.0 / code 3, retaining the signing identity and app data.

- **18 JVM checks passed**, including coarse categories, exclusive folders with overlapping tags, global hiding, grouping, ordering and safe physical folder names.
- **90 Android checks passed:** 29 shelf/read-state/move/UI checks, 20 collection checks, 11 phone-discovery checks and 30 reader checks. Actual interactions covered pin/favourite, selected-book read toggle, long-press transfer, global hide and inline creation; actual PDF completion, manual unread, the left-third brightness gesture and brightness persistence passed.
- **Lint:**0 errors, 62 warnings. Logs: `.tools/shelves-semantics-build.log` and `.tools/shelves-final-{shelves,collection,phone,reader}.log`. The runner requires a final passed-check marker and rejects process crashes.
- **Rendered checks:**populated shelves keep series/subseries on the same board, covers have top-left format marks, no reading CTA, and unknown author placeholders are omitted. At 320 dp / 1.3 font, shelf creation keeps name/type/Done/Create above the keyboard; actual create, Done and Undo were exercised. Evidence: `verification/shelves/fantasy-sections.png` and `verification/shelves/compact-keyboard-fixed.png`.
- A contextual-selection crash exposed Compose 1.9.3 eager semantics visiting a detached Material node. Leaf uses lazy semantics as a scoped compatibility workaround; accessible UI lookup and the complete selection/read/drag sequence then passed. Leaf has no system-autofill fields.

### Physical phone result

The complete shared-storage EPUB inventory matched the loaded library: 56 EPUBs plus 11 selected PDFs. Curated 67 entries into **49 distinct books**, with **18 redundant EPUB editions removed from the phone**. Text comparisons identified formatting-only copies and a mislabelled Hunters file containing Chapterhouse. The adjusted edition with an existing reading position was retained, as were other editions already in meaningful reading progress.

All 49 retained files now live under **Internal storage/Books**, organized by shelf, author and series/subseries. Each file was verified during the move and independently hashed afterward; moved IDs include destination aliases for stable rescans. All 10 original saved-position records and all 67 per-book style records matched their pre-move values. The final app-private library has 49 unique IDs.

Fantasy, Sci fi, Classics, Novels, Non-fiction and the fallback Other shelf are available. The 28 Dune-related books are hidden globally via a recoverable Dune tag, leaving 21 visible books. A Gentleman in Moscow and The Covenant of Water are in Novels. Metadata corrects authors, titles and nested series; the six cooking volumes remain distinct books. Local recovery EPUBs, state snapshots, organization JSON and the hash/deletion audit are retained under ignored `.tools/phone-*` paths.

The final APK was installed on the physical phone and its installed SHA-256 matched the delivered APK. Phone brightness permission is enabled; its prior screen timeout was restored. Physical-phone page-turn feel, long reading sessions and additional storage hardware were not exercised. The automated suite used the dedicated API 36 emulator.

APK SHA-256: `A891F04DDD70360ABEF031CFEFF693D16E8C9BEAA8E75B95A6A2D8C6D5700466`.

Historical note: that 0.3.0 APK preceded Claude's later shelf artwork/settings changes. They are included and checked in 0.3.1 above.


## Current update — 27 November 2026

Claude's shelf, theme, icons, reading-feel settings and page-turn styles are included in `dist/Leaf.apk`. Reading paper and turning-page backs now match exactly: opaque white by day and opaque black at night. The renderer retains its page geometry and gesture behavior, with no ghost print, lighting gradients or cast shadows.

- Build, all 11 JVM checks and lint passed (0 errors, 46 warnings).
- All 27 Android reader checks passed, including the five turn styles forward/backward, a cancelled drag, position restoration, EPUB layout and PDF rendering.
- Updated the connected physical phone using `adb install -r` and launched Leaf; installed data was retained. Physical-phone gesture feel was not tested.
- Fixed the gallery runner to finish the shelf activity before starting the reader, avoiding root-activity reuse during `startActivitySync`.
- Completed the gallery on the dedicated API 36 `LeafReaderChecks` emulator. Inspected day/night curl and side-fold captures, plus the shelf and reading wheel. Backs are solid white/black and hide the print underneath; the retained geometry covers and reveals text. Current turn/gallery captures are in `verification/solid-page/` (other copied reader/collection captures there are historical).
- Build/check logs: `.tools/solid-page-build.log`, `.tools/solid-page-reader-checks.log`.

Current APK SHA-256: `5D9460134C5AE8F1E6EDA5FE1599EC894250C4809ECF54F0E448523875F5DEB9`.

## Earlier verification — 26 November 2026

Delivered APK: `dist/Leaf.apk`, package `dev.kalle.leaf`, version code 2. It retains the original signing identity and installed data.

## Final checks

- **11 JVM checks passed:** reader bounds/progress/archive safety, nested series and fractional ordering, independent authors/genres, search, duplicate editions, recursive EPUB discovery, protected-directory exclusions and unavailable-storage reconciliation.
- **20 Android collection checks passed:** provider scanning, Calibre/EPUB3 metadata, legacy scroll migration, metadata-only export, exact IDs, atomic updates, saved positions, persistent Undo, roundtrip, partial updates/clears and invalid ID/type/filename/series-order rejection.
- **11 Android phone-discovery checks passed:** real All files access, nested shared-storage EPUBs, PDF exclusion, opening a discovered file URI, stable identity/progress on rescan, JSON participation and deletion reconciliation retaining saved position. Tests create and remove their own shared-storage fixtures.
- **21 Android reader regression checks passed:** discrete pages, blocked publication scripts, fonts, hidden bars, swipes, saved page on reopening, passage-preserving resize, actual pinch, theme/ink, left-edge brightness, chapter boundaries, PDF rendering/progress/zoom and library return.
- `lintDebug`: **0 errors, 41 warnings**, including broad-storage/deprecation notices, available dependency updates, deliberate synchronous persistence and custom drawing suggestions.
- Main/test APK builds and signature verification passed.

Final APK SHA-256: `4185CE4E294517E771FD0141271A1603E7DBFF54EE352E86EE7B355D38533C53`.

## Rendered workflow

Host alignment implemented and checked JSON copy/paste/file import, unchanged/changed reviews, field clears, Edit JSON/draft retention, keyboard handling, Apply, persistent menu Undo, numbered series/book context and host colors. Independent cleanup fixed competing review scrolling, retained Review/Apply controls, compact wrapping, full-width numbered breadcrumbs, duplicate actions and empty-clipboard draft preservation.

Actual emulator checks covered normal dark and 320 dp / 1.3-font light layouts, long reviews, keyboard → review → Apply → persistent Undo, and Export Save JSON through Android's picker. The saved export parsed with the expected schema/version and four books.

Phone-search follow-up checked actual Settings denial/return, local permission recovery, grant/return and automatic search while preserving existing books. A queued-progress race was found and fixed. Parent then observed a final `Found 0 EPUBs` result with the action enabled; the existing emulator fixture library lives in app-private provider storage. Phone integration separately found and opened actual shared-storage EPUBs.

Evidence: `verification/collection/`. Compact organization captures predate replacing Add folder with Find EPUBs. Earlier `verification/final/` captures are historical 0.1 evidence. Local logs: `.tools/final-collection-build.log`, `.tools/phone-status-build.log`, `.tools/final-collection-checks.log`, `.tools/final-phone-checks.log`, `.tools/final-reader-checks.log`.

## Scope and limits

Testing used a dedicated API 36 emulator. Physical phone inspection was read-only (56 EPUB filenames found); this APK was not installed or granted permissions there. Physical-phone scan duration, SD/USB hardware, gesture feel, long reading sessions, accessibility services, pre-Android-11 permissions and cloud providers remain unverified. Reopening tests use activity teardown/relaunch, rather than force-crash/reboot. Empty-clipboard handling was source-reviewed; persistent menu Undo was exercised, while the cleanup pass's immediate snackbar Undo expired before its tap.

Phone search covers mounted shared storage and excludes protected Android/data and Android/obb branches. Other apps' private libraries and cloud-only files are outside Android's permitted search surface. [Android's All files access rules](https://developer.android.com/training/data-storage/manage-all-files) describe this boundary.

Organization uses embedded EPUB metadata plus the requested external LLM JSON roundtrip. Users review bibliographic classifications; unknown facts can stay blank. Genres/authors are independent memberships; series have one primary ordered hierarchy. Files, IDs, reading positions and styles are retained. Organization survives rescans and has one persistent import Undo.

Reader limits remain: unencrypted reflowable EPUBs and ordinary PDFs; DRM, fixed-layout EPUB fidelity and PDF reflow are outside this version. PDF dark mode inverts illustrations. Broad publisher/embedded-font and very large-book compatibility still needs representative files. Retain `.signing/debug.keystore` for future updates.

## Contents navigation and UI cleanup — 27 November 2026

Contents now combines whole-book percentage entry, a progress slider, direct page entry and EPUB sections in one panel. Section rows show their estimated starting percentage. All jumps keep the panel open, allowing a chapter selection followed by an exact page; its close button returns straight to the book. EPUB pages remain local to the selected section and depend on reading layout. EPUB percentages retain the existing equally weighted section estimate; PDF navigation uses actual document pages.

The second UI pass applied Kalle's requirements to the rendered workflow: numbers edit where displayed, Go appears contextually, field boxes and the explanatory line were removed, and an approximation marker preserves the distinction between EPUB estimates and PDF page progress. Existing colors, typography, selected chapter treatment and tooltips are reused. Incomplete input survives position updates; invalid targets show a local range and cannot jump. The panel's disabled container was replaced with a gesture handler so it does not mark its editable contents as disabled.

- All **26 JVM tests passed**. Lint completed with **0 errors, 70 warnings**.
- **14 navigation checks passed at each size**: ordinary emulator dimensions and 320 dp width / 1.3 font scale. Covered chapter percentages, cross-section percentage navigation, direct pages, keyboard Go, invalid inputs, 0% and 100%, accessible slider adjustment, chapter-to-page continuation, direct close, and PDF page/percentage navigation.
- Inspected rendered EPUB, PDF and numeric-keyboard views at both sizes. On the compact keyboard view the contextual page label wraps while the input, total and Go remain reachable. The test clears Android's accessibility node cache before reading updated section labels.
- Fixture reading positions/styles and last-opened book were restored. Emulator display size/font scale were restored. No physical-phone installation or physical-device check was performed.
- Final APK: `dist/Readwing.apk`, SHA-256 `728E4A1C1C52292969906023D5DF6E12CA3C33635BA9DA0B6203938DE36727F9`.

Evidence: `.tools/contents-validation.log`, `.tools/contents-workflow-final.log`, `.tools/contents-compact.log`; final captures in `verification/contents/verified-normal/` and `verification/contents/verified-compact/` (`epub.png`, `epub-keyboard.png`, `chapter-selected.png`, `pdf.png`). Earlier diagnostic captures are retained separately or alongside these captures.


## Book notes and reading highlights — 27 November 2026

Delivered in both projects. Readwing creates one Sir Knote Book notes list on the first annotation or explicit Open. Native EPUB selection exposes a note icon and Copy; faint highlights open a directly editable comment with the left Sir shortcut. Notes in the wheel controls visibility, edits, passage jumps and existing-note selection; the book overview menu opens the same linked note. Sir Knote uses keyed list rows with prominent clickable page, subordinate percentage, smaller italic quotation and regular comment text. Existing text-note body/photos and Sir metadata survive linking. A local Undo restores a deleted Readwing comment. Translation is documented for later in BOOK_NOTES.md.

Verified on the dedicated Android emulator **emulator-5556**, using both signed app processes and real EPUB/PDF content:

- **19/19 EPUB workflow checks:** ordinary tap versus hold, native selection actions, real clipboard text, immediate typing focus, quote/anchor persistence, faint highlight reopening, Sir rendering and editing, passage return, idempotent operations, unavailable-app cache/queue and exactly-once replay, hide/show, chooser cancellation and linking an existing text note.
- **4/4 PDF checks:** embedded text selection, Copy, page/quote capture and saved-highlight reopening. PDF anchors retain document-space endpoints because Android point selections need not supply character indices.
- **2/2 cleanup interaction checks:** two Sir comments remain visible beside their references; comment deletion has local Undo. Inspected active comment, More menu above the actual soft keyboard, the wheel, and two Sir rows. Host alignment and a separate fresh cleanup pass completed.
- **30/30 existing reader checks:** pagination, script blocking, restore/reflow, pinch/font/theme/brightness, chapter crossings, cancelled turns, every turn style both ways, PDF rendering/zoom/read tracking and exit behaviour.
- **13/13 isolated book-note repository checks:** lazy creation, replay receipts, metadata preservation, stale deletion protection, existing-note linking, one-note/one-book ownership, stored type/anchor decoding, normal-editor writes and live updates.
- **14/14 existing Books-to-get connection checks**, preserving the earlier integration.
- Readwing JVM checks: **32 passed**. Sir Knote targeted protocol checks: **14 passed**, covering both book-note and existing book-list merges. Both apps built; Readwing lint passed. Mirrored book-note protocols match.

Evidence is in `verification/book-notes/`: `selection.png`, `reading-comment.png`, `wheel-notes.png`, `note-selection.png`, `sir-knote.png`, `sir-knote-two-comments-active.png`, `reading-comment-keyboard.png`, `comment-options-keyboard.png`, `pdf-selection.png`, and `pdf-comment.png`. The options capture caught a fade animation; its bounds and menu reachability were reviewed. Detailed check logs are `.tools/book-notes-*.log`; earlier failed iterations remain for diagnosis, and the final logs named above contain the successful results.

Platform limits: physical phones were not connected/tested in this pass. PDF selection needs Android 15+ and embedded selectable text; scanned PDFs need OCR. EPUB page labels capture the page within the section at annotation time and change with reflow; navigation uses section/text anchors. Percentages retain the reader's existing section-weighted estimate. Older WebViews have a non-mutating canvas highlight fallback; that fallback was implemented but not exercised on an old WebView binary. Publication scripts remain blocked. No personal-phone data was modified.

Install both updated APKs together:

- `dist/Readwing.apk` — SHA-256 `7bfcff6959a56a855637163a06e99c925f984ecc447e43c9facae170a0b90c76`
- `E:/Codex/AIChat/dist/SirKnote.apk` — SHA-256 `f4b023dd115d1be57ea90a6c4a9b1d1346ddeb2032eae46e7b5f7dc2a819c089`

The Sir Knote emulator/test APKs are retained under `E:/Codex/AIChat/.tools/book-notes-apks/` to avoid Gradle removing an earlier build-directory output when switching ABI builds. Installation is checked before running device tests.


## Whole-book pages and authored section titles — follow-up, 27 November 2026

This follow-up replaces the section-page limitation described in the earlier book-notes pass.

Readwing now counts every EPUB spine document using the same controlled WebView, typography and viewport as the visible page. A separate transparent view measures the book without moving the reader, and complete section counts are cached by file metadata, spine, viewport/density, font configuration and WebView version. Contents navigates in whole-book pages. Reading progress, percentage jumps, section start percentages and note percentages use those measured pages once ready; an initial count is identified while it runs.

Older notes are upgraded automatically from their section/text anchor. A field-level metadata merge updates the derived whole-book page and percentage while preserving concurrent comment edits and the original quote/anchor. Font or size changes recount the layout and update references. Until a reference is resolved, both apps show an ellipsis instead of presenting an old section number as a whole-book page.

EPUB 3 table-of-contents navigation and EPUB 2 NCX titles now take precedence over repeated document headings/titles. The left Contents column shows **only the section number**, such as `11`, with its starting percentage below, following the user's clarification. The total remains available to accessibility; it is not repeated visually.

Verification:

- 16 Contents interaction checks passed, including global page jumps across sections, keyboard Go, validation, percentage jumps, numbered/name navigation and existing PDF navigation.
- 9 focused checks passed for EPUB 3/NCX labels, unequal section page counts, whole-book destinations, old-note migration, comment/quote/anchor preservation, Sir Knote rendering and font reflow.
- The user's specifically named Priory EPUB was copied read-only for verification. All 100 spine documents use its authored navigation labels. All 3 real-book checks passed; its emulator layout measured 2,170 pages at 21sp. This total is layout-specific, not a printed-edition count.
- All 30 existing reader interaction checks passed, preserving page-turn styles, cancelled gestures, pinch, themes/brightness, chapter crossings, PDF behaviour and restore.
- All 37 Readwing JVM checks and 8 Sir Knote protocol checks passed. A local Gradle test-worker IPC failure was bypassed by running the same compiled suites directly through JUnit; no failed assertions were suppressed. Final builds and Readwing lint passed.
- Rendered evidence: `verification/book-notes/priory-numbered-sections.png` and `whole-book-sir-knote.png`. The former shows plain `11`, `12`, `13` section numbers, authored names and matching measured percentages.

Both final APKs were installed **in place** on the connected phone as explicitly requested, Sir Knote first and Readwing second. Recovery copies of the prior APKs and state snapshots are retained in `.tools/book-pages-phone-before/` and `.tools/book-pages-phone-install/`. The library bytes, all 26 note records (excluding derived pagination metadata), current book, chapter and exact saved text anchor were verified preserved. Readwing was reopened at that position; the phone measured the book as 1,033 pages for its own layout, and resumed at book page 93. Installation hashes and the reopened position are recorded in `.tools/book-pages-phone-install/installation.json`.

The phone was not uninstalled, cleared or rescanned. Its EPUB file was not changed. The private check EPUB remains outside the source and APK assets. Final packages remain `dist/Readwing.apk` and `E:/Codex/AIChat/dist/SirKnote.apk`.


### Compact Contents and explicit note-page prefix

Reduced section rows to a 34dp minimum with tighter margins, 14sp titles, a small number column at the far left and 11sp percentages on the right. Sir Knote page references now use `p.93` in its editor and previews. Both APK builds passed and both updates were installed in place on the connected phone; Readwing was reopened at the saved book. No test suite or extended visual check was run, following the user's request to check the layout themselves. Install hashes are in `.tools/compact-contents-install.json`.


### Chapters label and start-page columns

Renamed the reading-wheel action to Chapters. Compact rows now show chapter name, `p.` plus its measured whole-book starting page, then percentage; the ordinal column was removed. Build passed and the Readwing update was installed in place on the phone. No test suite or extended visual review was run, following the requested tiny fix/build/install scope.

### Speed-sensitive reading brightness — 2026-11-28

The left-third vertical reading gesture now accelerates with sliding speed. A quarter-screen stroke over five seconds adjusts about 1.4 percentage points; the same stroke over 200ms spans the full 1–100% range. Up brightens and down dims. Timing uses each touch sample, including Android's historical batches and the final release position. Each sample clamps at the brightness limits so reversal responds immediately. A new touch starts from the saved current level; pinch and cancellation discard the previous swipe's timing.

Verification: all 42 JVM tests passed, including five brightness tests covering speed, resolution/sample-count independence, reversal, pauses and duplicate timestamps. The existing Gradle test-worker communication failure recurred; the compiled suites were run directly through JUnit without suppressing assertions. APK and test APK builds passed; lint reported 0 errors and 81 warnings.

On emulator-5556, all 26 focused controls checks passed across EPUB and PDF, including identical slow/fast distances, fine adjustment near dark, batched events, both limits, cancellation, saved brightness, unchanged ink and reading position. All 30 existing reader regression checks also passed. Rendered reading views and the existing wheel were inspected; evidence is in `verification/brightness/`. These screenshots verify content/layout, not physical display luminance. Physical-phone gesture feel remains unverified; this task did not install to the phone.

The updated package is `dist/Readwing.apk`. Build and check logs are `.tools/brightness-final-build.log`, `.tools/brightness-junit.log`, `.tools/brightness-controls.log` and `.tools/brightness-reader-regression.log`.

### Overview settings brightness — 2026-11-28

Added a 1–100% screen brightness slider with a percentage directly beneath Day/Night in overview Settings. It uses the same control as the reader, applies immediately to the overview window, and saves through the existing style preferences. Existing per-book settings retain their behavior. With previously granted phone-brightness access, overview changes also use the existing phone-brightness behavior.

Build, all 42 JVM tests and lint passed. Nine focused Android checks passed at normal size and again at 320dp width / 1.3 font scale: placement, range, accessibility adjustment, immediate saving/window brightness, keyboard input, touch dragging without ink changes, Day/Night preservation, closing Settings and reopening the activity. Day/night rendered views were inspected at both sizes. Display settings and fixture preferences were restored. Physical display luminance and phone permission flows were not exercised; no physical-phone installation was performed.

Evidence: `verification/settings/overview-brightness-*.png`; logs: `.tools/overview-brightness-build.log`, `.tools/overview-brightness-checks.log`, `.tools/overview-brightness-compact-checks.log`. Updated package: `dist/Readwing.apk`, SHA-256 `CFCC002B7FFE60B6A58758D15D4B8BF6F201A09D950B73A723843B7B2EFF2F5F`.


## 2026-11-29 — Local audiobooks and combined fonts (0.4.0)

Implemented native ZONOS3-Mini speech, a scoped shared-folder model library with pinned verified downloads, compatible bundle/voice selection, 0.5–2× playback speed, page-top wheel start and selection-start continuation through EPUB chapters and PDF pages. Both Settings views reuse the divided Audiobook group. Font size and font family share one wheel popup, with publisher/default, bundled Literata and EB Garamond. Independent alignment and cleanup passes adjusted shared value rows, radio semantics, wrapping names, progress/cancel placement and player/error controls above the popup scroller.

Validation: 46 JVM tests, lintDebug, ARM64/x86_64 app builds and test APK build passed. Targeted Android runs on the dedicated API 37 development emulator passed 19 source/font/settings/selection checks, 8 real playback/lifecycle/recovery checks, and 5 native model checks. Native generation produced 320,460 finite samples (7.27 s at 44.1 kHz, peak 0.804); a near-silent short phrase passed after one retake with a different seed. Cancellation produced no replay. Retained captures and the WAV are in verification/audiobook/. Logs are .tools/audio-complete-build.log, .tools/audiobook-ui-isolated.log, .tools/audiobook-player-final.log and .tools/zonos-native-retake.log.

Early test failures included whitespace-anchor assertions, exact float comparison, an unchanged slider target and leaked test configuration after an interrupted run. Test isolation and tolerant persisted-value checks were corrected. A test's startActivitySync waited for an already-existing singleTask activity; resuming through startActivity fixed the test. Host commit-memory exhaustion interrupted some build/emulator runs; running stages separately with a small initial JVM heap resolved it. These interrupted runs are not counted as passes.

The signed dist/Readwing.apk was installed with -r on the connected SM_S948B phone. Package verification reports versionCode 6 / versionName 0.4.0. Installed delivery APK SHA-256: 5D5F714AB78E3BE4B71F15B2C790DB61F25FCCCDE787314E2D94279074C7B15A. Existing app data/signing identity were retained; the test APK and model test fixtures were not installed on the phone.

Limits: live speech was tested on x86_64 emulator, not measured on the phone. The 1.12 GB catalog was downloaded/hash-verified on the development computer; the full in-app network-download and Android Files grant/scanning path were not exhaustively exercised end to end. Native integration checks used app-readable test descriptors. PDF speech requires Android 15+ embedded text. Only compatible ZONOS3/ZAC bundles run in this backend. Playback intentionally stops when leaving the reader or backgrounding; this pass does not implement screen-off/background audio. The runtime uses the upstream tokenizer without its Rust text normalizer. Compact landscape/keyboard states were not exhaustively captured.


## 2026-11-29 — Buffered audiobooks, background media and fullscreen (0.5.0)

Narration now prepares up to two passages ahead while AudioTrack plays the current passage. The model stays loaded for the session; roughly 90 seconds of recent PCM is retained for replay, with older text/anchors kept for regeneration. Cached seeks use actual sample counts; unprepared text uses a 150 words/minute estimate for the requested ±30 seconds. The native model, sampling seeds/limits, decoder, soft limiter and existing non-finite/silence checks were not changed.

A process-owned engine and mediaPlayback foreground service replace the reader-lifecycle stop. Android MediaSession/notification controls support play, pause, backward, forward and stop. A partial CPU wake lock covers active synthesis/playback and is released on pause, stop and teardown. The independent EPUB extraction WebView uses the application context and survives reader recreation. Resuming reasserts the foreground service and retains already-owned audio focus; actual focus loss still pauses playback and requires reacquisition.

The bottom player reserves page height and provides a 76dp central Play/Pause circle, flanking 30-second controls and a top-right × when paused. It stays reachable beneath audio settings, and the active wheel shortcut opens those settings without restarting narration. Fullscreen reading defaults on and saves through the shared general Settings content used by the overview and wheel. The status/navigation bars reapply on window focus and toggle immediately; the composition explicitly observes the fullscreen preference before applying window effects.

Verification on the dedicated API 37 emulator (emulator-5564):

- All **48 JVM checks passed**, including timeline history bounds and finite skip estimates.
- **18 focused Android checks passed at normal size and again at 320dp width / 1.3 font scale**: default/disabled fullscreen and persistence, two prepared passages during playback, reserved page height and control geometry, both seeks while paused, cached replay, active wheel settings, Home/background continuation, Android media metadata, screen-off advancement, media pause/resume with subsequent screen-off advancement, stop/resource release and activity recreation.
- **8 real-model playback checks passed** with the existing ZONOS3-Mini bundle, including real audio output, pause/resume, live playback speed, stop, missing-model recovery and returning from the background. The first native passage produced **532,140 finite samples / 12.07 seconds**, peak **0.624**, invalid samples **0**. Generation took **32.96 seconds on the emulator**; this is not a phone benchmark.
- All **30 existing reader regression checks passed**, covering EPUB position/reflow/turns and PDF navigation/zoom/read tracking.
- ARM64/x86_64 APK and Android test builds passed. Final lint completed with **0 errors and 90 warnings**.
- Rendered ordinary and compact player, paused controls, audio settings and enabled system bars were inspected. The player remains below the text and the settings remain reachable. Emulator size/font scale were restored.

Earlier verification iterations exposed a test selecting a label rather than its switch, a window effect that did not subscribe to fullscreen changes, and unnecessary audio-focus reacquisition on resume. These were corrected. Shell permission identity is now limited to discovering the media controller; leaving it adopted interfered with Android 17 focus enforcement during subsequent test actions. Failed attempts remain in diagnostic logs and are not counted as completed passes. A stale Readwing test emulator from 27 November was closed to release host memory before the successful runs.

Evidence: `.tools/audio-buffer-device.log`, `audio-buffer-compact.log`, `audio-buffer-native-playback.log`, `audio-buffer-reader-regression.log`, `audio-buffer-junit.log`, and `audio-buffer-runtime.log`. Captures are `verification/audiobook/buffered-player-*.png` and `verification/audiobook/compact/`. Final build/lint details are in `.tools/audio-buffer-resume-build.log` and `.tools/audio-buffer-final-lint.log`.

Physical-phone speed, audible continuity and hardware/Bluetooth controls have not been measured in this pass. Preloading removes the sequential generation/playback wait, but devices generating slower than listening can still buffer. Long-duration playback and compact landscape were not exhaustively tested. No physical-phone installation was performed.

Delivery: `dist/Readwing.apk`, versionCode **7** / versionName **0.5.0**. SHA-256: `66CD345304B822F9FBFC1492C8946574E5D500834888A8A278E7DC62B2EC369D`.


## 2026-11-29 — Audiobook UI cleanup (0.5.1)

Removed the routine Paused and Reading aloud labels from the player and media notification; the transport buttons convey those states. Preparation, completion and failures remain visible. Both 30-second controls now use integrated vector numerals with clearance from the arrowhead and outer stroke, so font scaling cannot overlap or clip the digits. Touch targets, tooltips and accessible action names remain intact.

The audio-settings cog disappears while its settings are already open. Recovery messages use the entire player width above their actions. Audio setup no longer repeats a ready message after the selected model appears, suppresses stale progress copy beside an error, and omits the redundant device claim in the download catalogue. Media metadata no longer attributes the book to Readwing as an artist. Playback quality and synthesis parameters were not changed.

Validation: 25 focused Android checks passed at normal dimensions and again at 320dp width / 1.3 font scale. They cover actual playing/paused/preparing/error views, missing redundant status labels, the notification payload, settings continuation without a repeated cog, full-width recovery and dismissal, seek controls, reserved text space and the existing background/recreation contracts. The rendered player, loading, settings and recovery states were inspected. The final numeral clearance was refined after that inspection and rechecked in the compact build with all 25 checks passing again. These repeated checks are not counted as additional distinct coverage. All 48 JVM checks passed. ARM64/x86_64 app/test builds and lint passed; lint reported 0 errors and 90 warnings. Emulator display settings were restored.

Evidence: `.tools/player-cleanup-normal.log`, `player-cleanup-compact.log`, `player-cleanup-compact-final.log`, `player-cleanup-junit.log`, `player-cleanup-build.log`, `player-cleanup-package.log` and `player-cleanup-icon-final-build.log`. Rendered evidence is under `verification/player-cleanup/normal/` and `verification/player-cleanup/compact/`; the compact player captures contain the final arrow/numeral spacing. The attempted notification-shade capture did not expose the shade, so notification copy was verified through Android's active-notification payload instead. The recovery point is `.tools/player-cleanup-before/`.

Delivery: `dist/Readwing.apk`, versionCode 8 / versionName 0.5.1. SHA-256: `5EA52E2B7F03C1DC2AC4D8073886EAD437F9611C76C94346117891FFFC1AA385`. No physical-phone installation was performed in this pass.

## 2026-11-29 — Narration performance, return crash and word following (0.6.0)

The connected phone's crash log identified a `NullPointerException` in `ReaderSurface.loadChapter`, called by speech following before the reopened EPUB had finished loading. Playback progress is now retained until the publication/page is ready. Chapter access is guarded, and a premature start reports a local opening message. Returning from the collection reattaches the existing narration session.

The skip controls now use the complete official Material outlined `replay_30` and `forward_30` paths, rendered at 48dp within 52dp targets. Their numerals and arrowheads were inspected at normal size and 320dp width with 1.3 font scale. The bundled Apache license and attribution were added. Routine Paused/Reading aloud labels remain absent.

EPUB and selectable PDFs now show a rounded teal wash with a darker underline, spanning approximately 1.5 words and gliding between estimated word positions. Timing follows AudioTrack's playback head, with word-length and punctuation weighting; it is approximate rather than forced alignment. Pause freezes the marker, Stop clears it, and page changes follow it. Paragraph boundaries stay separate even when their raw text nodes touch. The EPUB marker uses ranges and an untouchable canvas without inserting text/spans, preserving comment and selection offsets. PDF word bounds are searched once per clip. Comment targets remain separate. Canvas dimensions are integer-stable and drawing is limited to about 30fps; PDF drawing reuses its rectangles. Frequent playback progress is separated from Compose controls and media-notification state.

### Native performance and quality

Android's existing `cppFlags -O3` did not optimize ggml's C kernels. Both languages now use `-O3`, without fast-math or reduced precision. A persistent native worker pool replaces repeated thread creation. ZAC decodes batches of 64 frames instead of 3, processing every generated frame. Model weights, voice, seeds, sampling, 450-frame ceiling, output gain/limiting and silence/nonfinite checks are retained; cancellation can interrupt native graph work.

A temporary ARM64 executable loaded the existing 0.5.1 native library with its original worker/decoder behavior, then the updated library and behavior. Both used the phone's same local ZONOS3-Mini/ZAC/Wyatt files and an active silent AAudio output stream. The installed phone app was not replaced. Temporary phone diagnostic files were removed after copying the results.

| Clip audio | 0.5.1 preparation | 0.6.0 preparation | Speedup |
| --- | --- | --- | --- |
| 8.53 s | 19.23 s | 3.39 s | 5.68× |
| 11.73 s | 29.93 s | 5.08 s | 5.90× |
| 13.60 s | 36.83 s | 6.58 s | 5.60× |
| 16.80 s | 47.95 s | 8.80 s | 5.45× |

All four output sample counts matched exactly. The maximum difference was **one 16-bit PCM unit**; relative RMS differences were **5.1e-7 to 7.4e-7**. All outputs were finite and non-silent. This is synthesis with output active, not a long-duration full-app phone playback test. Exact measurements and comparison method are in `verification/narration/phone-comparison.json`; raw timing logs are `.tools/narration-phone-baseline.log` and `.tools/narration-phone-output.log`.

The isolated emulator sample improved from 14.881 s to 5.654 s, with matching 320,460 samples and at most one PCM unit of difference. Ten native checks passed, covering finite speech, repeated identical outputs, successive longer passages, the existing silent-output retry and cancellation. Evidence: `.tools/narration-native-before-timed.log`, `.tools/narration-native-after-timed.log`, `.tools/narration-phrases-native.log`, `.tools/narration-quality-comparison.json`.

The strict three-passage zero-buffering test **did not pass on the emulator**: native work slowed during AudioTrack playback and exhausted its reserve. Reducing workers did not resolve it and was reverted. Profiling showed substantial native barrier time; the UI consumed little CPU. These attempts are not counted as passes. The runner now reports preparation-gap counts separately from playback/recovery checks; `-e strictContinuity true -e audioPlayback true` retains the strict benchmark. Hardware slower than playback, high listening speeds, or sustained throttling can still buffer. No quality reduction was introduced to hide that limit.

### Reader and player checks

All **50 JVM checks passed**, including estimated word timing and supplementary characters. **33 focused Android checks passed** at normal dimensions and at 320dp width / 1.3 font scale. They include moving/frozen word bounds, untouched publication text and comment-range registration, three collection/book round trips, PDF word geometry, reserved page height, clear skip controls, fullscreen preference, buffered seeks, activity recreation and screen-off media pause/resume/advancement. The paragraph-boundary refinement also passed the 33 checks at normal dimensions. Captures are under `verification/narration/normal/` and `verification/narration/compact/`.

The waveform checks establish numerical output equivalence, not a subjective listening study. Long-duration full-app phone continuity and Bluetooth transport were not exercised in this pass. The dedicated test emulator and temporary phone diagnostic were owned by this task; other emulator sessions were left in place.

All **30 existing EPUB/PDF reader regression checks passed**. The real-model app playback run passed **9 integration checks**, including pause/resume, speed, stop, missing-model recovery and background return; it reported **two preparation gaps** across three passages on the emulator. Final ARM64/x86_64 app and Android test builds passed. Lint completed with **0 errors and 90 warnings**. Evidence: `.tools/narration-junit-final.log`, `.tools/narration-ui-normal.log`, `.tools/narration-ui-compact.log`, `.tools/narration-ui-delivery.log`, `.tools/narration-reader-regression.log`, `.tools/narration-native-delivery.log`, and `.tools/narration-final-package.log`.

One subsequent UI verification attempt was interrupted by starting another instrumentation run before it had finished. Its process termination is a test-orchestration failure and is excluded from the pass counts. The clean final-package rerun passed **all 33 checks**, including the PDF allocation refinement, and is recorded separately in `.tools/narration-ui-package-clean.log`.

Delivery: `dist/Readwing.apk`, versionCode **9** / versionName **0.6.0**, ARM64 and x86_64. SHA-256: `00FC4FD2601A3C554DD3D6C1FCC9C4144A97258D161E859D5F6CAC8D6FE8FE45`. The APK has not been installed on the physical phone.

### Audiobook player corner controls (2026-11-29)

The active player is now 128 dp high (previously 151 dp, about 15% shorter). Play/Pause grows from 70 to 84 dp, with a 40 dp glyph. Power stays available at bottom right; the settings glyph matches the status lamp's upper-corner inset while retaining a 48 dp target. The lamp blinks during preparation and glows steadily during playback; ordinary status text is removed, with status preserved in accessibility semantics and contextual help. Error recovery text remains visible.

Build and lint passed. All 37 focused Android playback checks passed at normal width and at 320 dp width with 1.3 font scale, including reserved reader space, the larger dial, disjoint power/skip targets, settings placement, accessible loading/reading status, pause/resume, seek, screen-off playback and error recovery. The emulator's first-use fullscreen hint is now dismissed in test setup. Rendered loading, active, paused, settings and error states were inspected; captures are in `verification/player-corners/normal/` and `verification/player-corners/compact/`. Logs: `.tools/player-corners-normal.log`, `.tools/player-corners-compact.log`, `.tools/player-corners-recheck-build.log`, `.tools/player-corners-lint.log`.

Updated artifact: `dist/Readwing.apk`. Emulator display size and font scale were restored. The APK was not installed on the physical phone.

### Keep the audiobook's last word and page on stop (2026-11-29)

Stopping now pauses the AudioTrack and captures its actual playback head before cancellation/flush, retaining a frozen narration position after the transport disappears. The reader follows that retained position even when inactive. EPUB reports save the marked word's text offset, and repagination starts from that word immediately instead of briefly restoring an older page anchor. Paused and stopped markers settle on one word. Natural completion retains the final word; playback errors also freeze the remaining marker. Deliberate navigation clears a stopped bookmark, while a cancelled page turn restores it.

All **44 focused audiobook Android checks passed** on `emulator-5554` (API 37), including active stop on a later chapter/page, the larger page after removing the player, a stable saved word after layout settles, reader recreation without restarting playback, subsequent manual page turns, paused stop, natural completion/dismissal, existing media controls/background playback and PDF word bounds. The stopped EPUB page was visually inspected with its word marked and no player: `verification/stopped-word/stopped-word-retained.png`. All **30 existing reader regression checks** and **50 JVM checks** passed. APK/test builds and lint passed with **0 lint errors**. Logs: `.tools/stopped-word-emulator.log`, `.tools/stopped-word-reader-regression.log`, `.tools/stopped-word-junit.log`, `.tools/stopped-word-final-build.log`, `.tools/stopped-word-package.log`.

The build was completed using the Kotlin compiler in process after local Gradle connection errors; JVM checks ran directly through JUnit. Updated artifact: `dist/Readwing.apk` (0.6.0 / 9), SHA-256 `82692C46A1E89AEDF888834BC4AE9EFA8838F70D119D2FF3278035CEDF925821`. Word timing remains the existing approximation, and the frozen highlight is process-owned; the EPUB word offset/page is persisted. No physical-phone installation or live-model timing comparison was performed for this change.

## GitHub release preparation — 1 December 2026

Prepared Readwings 0.6.0 (Android launcher label Readwing), version code 9, for public source publication and APK distribution. The project README now provides installation, screenshots, permissions, model setup and build instructions. The previous detailed README is retained as `docs/USER_GUIDE.md`. Signing keys, local SDK configuration, generated verification captures, build outputs and model weights are excluded from Git.

`./build.ps1 -Release` passed: all 50 release JVM unit tests passed (0 failures, 0 errors, 0 skipped); Android release lint completed with 0 errors. The APK includes ARM64 and x86_64 native runtimes. Android's APK verifier confirmed a valid v2 signature matching the existing development/distribution APK's certificate, and the package remains `dev.kalle.leaf`. The release manifest is not debuggable.

Distribution asset: `Readwings.apk` (also retained locally as `dist/Readwing.apk`). SHA-256: `3b6173557e434b8b0014504209063b39fb9b3e11f0a150cf81c6635b0004733e`. A matching `SHA256SUMS.txt` accompanies the release. No new emulator or physical-phone interaction checks were run for this documentation/publication task; earlier device results above remain historical evidence.


## Recovery and continuity — 3 December 2026

Implemented the four selected Readwing improvements: typed narration component failures with direct scoped model-folder repair; bounded per-comment text Undo/Redo with current-anchor copies, incoming-text invalidation and recovery-chain checks before offline replay; one logical return point for explicit contents/page/progress jumps; and an active-only library narration row with Pause/Resume, Stop and return to the narrated book. Library search, bulk selection and scroll state are retained across the reader route. The reading return row reserves page space. Original inspiration reports were read-only references.

Final debug verification: **60 JVM tests passed**, with zero failures/errors/skips, including 10 new history/conflict and narration-classification checks. `testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` passed with Kotlin incremental compilation disabled, the compiler in process, one worker and a 768 MB Gradle heap. Android lint reported **0 errors and 91 warnings**. `git diff --check` passed. Build log: `.verification-delivery-build.log`.

Focused Android workflow fixtures compile and are selectable with `adb -s SERIAL shell am instrument -w -e recovery true dev.kalle.leaf.test/dev.kalle.leaf.ReaderChecks`. They cover EPUB return after font reflow/repeated jumps/ordinary turns, PDF return, comment replacement/Undo/Redo and incoming text, library transport/return, classified error details and folder-picker cancellation. **These interaction checks did not run:** isolated emulator starts failed or remained offline; Windows also reported insufficient committed memory during one attempt. There is no fresh rendered ordinary/compact/keyboard verification, no physical-phone update, and no new real-model or two-process Sir Knote test. Historical screenshots are context only.

The companion's version-1 protocol has no atomic conditional write. Readwing rejects stale observed history and checks the latest remote text before replay, including preceding offline autosaves in a recovery chain, but a simultaneous companion write between read and apply remains a protocol limitation. History lasts for this app process; return points last for the open reader.

Review APK: `dist/Readwing-recovery-debug.apk` (existing version 0.6.0 / 9; debug build). SHA-256: `b240136754cb77987b68eb29c1e3ecf61555445d47f93e85e185ace206a4b78b`. The existing `dist/Readwing.apk` distribution file was preserved.
