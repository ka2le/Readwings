# Readwing user guide

An offline Android book reader, in Kotlin and Jetpack Compose. EPUBs reflow into pages in Android WebView; PDFs use Android's PDF renderer. No account. Reading and speech generation work offline; downloading a speech model uses the network.

For download links, installation and portable build instructions, see the [project README](../README.md).

## Look

The bookshelf palette uses mustard, sage, mint, teal, terracotta, cream and brick. Day mode uses soft pastels on oat paper; night mode uses the icon's own colours on dark tea brown. Titles are set in a serif and the icons are Readwing's own line drawings. Reading pages use pure white in day mode and pure black at night. Turning pages have blank, opaque backs in that same colour, without mirrored text, shadows or highlights; their 3D geometry shows through the text they cover and reveal.

The collection opens as a **shelf**: slide sideways through book spines on a wooden shelf. Each spine is dressed in its own cover's colours and edge (books without a cover get a generated colour), and the book in the middle comes forward and turns to show its cover. Between the top row and the shelves sits one **current book** panel that stays put while the shelves scroll: it names whichever book you last slid to on any shelf (or last read, so it is waiting there when Readwing reopens) with a small cover, title, author, series and full-width progress. Tap the panel to read; its pen offers Mark as read/unread, Reset progress, Copy title, favourites, pin, Move to a shelf, Hide and Remove from Readwing. Tap the middle book to read, or tap another spine to slide to it. **Long-press a book** for Mark as read, favourites, pin, Move to a shelf and Hide. Folder and tag shelves contain their books directly; series runs inside a shelf are separated by a bookend. All books / Series / Authors sit in the top row beside search and the cog. The cog opens **Settings**: an inline **Books to get** checklist, Day/Night, a screen brightness slider, the collection (Favourites, Possible duplicates, New shelf, shelf or list view), library actions (find, add or refresh folders, gather into one folder, export/import, undo import) and reading feel.

**Books to get** expands at the top of Settings. Edit titles directly, press Enter/Next for the next checkbox row, tick books you have got, and drag the left handle to reorder. Tapping a handle also offers Move up/down. Delete appears on the row being edited, with local Undo. Titles, checks and order save automatically; blank trailing rows are not saved.

## Sir Knote connection

Install the updated Readwing and Sir Knote on the same Android phone. Opening Readwing Settings connects **Books to get** to a special list in Sir Knote and imports existing local entries once, preserving item identities, order and checks. Sir Knote owns the saved list and initially gives it a **Books** tag; its title, tags, color and pinned state remain editable there. Readwing continues to show only the list items. Renaming or retagging the note does not break the connection.

The connection uses a local Android content provider restricted to the two existing app signing identities. No account, network connection, server or standing service is needed. Updates reach an open editor automatically and refresh when Readwing resumes. If Sir Knote is unavailable, Readwing keeps its cached list and a durable edit queue; returning to the app or tapping the local Retry reconnects. Migration and queued-operation receipts prevent duplicate replay after interruption. Clearing or uninstalling Sir Knote removes its master note database.

## Book notes and highlights

Hold EPUB text to select it, adjust Android's selection handles, then choose the note icon or Copy. Thoughts save automatically to one linked **Book notes** list in Sir Knote. Tap faint highlights to read/edit comments; their left note icon opens Sir Knote, and Sir Knote's prominent page reference returns to the passage. Whole-book page and percentage share the reference column; quotes are smaller and italic. Existing EPUB note references update automatically when that book is opened, preserving their text anchors. The reading wheel's **Notes** controls comment visibility, passage navigation and linking an existing note. **Book notes…** is also in each book's overview menu. PDFs with embedded selectable text support the same actions on Android 15+.

See [Book notes](../BOOK_NOTES.md) for anchors, offline behaviour, version boundaries and the planned **Translate** selection action.

## Reading

- Tap **Find EPUBs on this phone**. On Android 11+, allow Readwing's **All files access** in the system screen; returning starts the search. It searches mounted shared storage (including SD cards) for EPUBs, with each file becoming its own book. After loading books, find this action in the non-reading Settings screen to discover new files. Android protects other apps' private storage; their internal libraries and cloud-only files cannot be searched. See [Android's access rules](https://developer.android.com/training/data-storage/manage-all-files).
- Whole-phone discovery uses the same identities as Android's standard external-storage folder provider. Switching from a selected folder to phone-wide discovery keeps organization and reading positions. A complete successful rescan reconciles removed EPUBs; unavailable volumes and unreadable branches retain their saved books. Source files are never changed. Broad search includes EPUBs only.
- **Settings → Add a folder** remains available for selected collections and PDFs. It searches all subfolders. Cancelling selection preserves the library. **Refresh folders** is beside it.
- Tap a book to resume. Reopening Readwing restores the book or library you left. Each book retains its own text position/page, theme, text brightness, screen brightness, font choice, and text size/zoom. The library keeps search and scroll position. Changes save immediately.
- Reading is fullscreen by default, hiding the status and navigation bars. **Fullscreen reading** in either overview Settings or wheel → Settings changes this immediately and saves app-wide. System bars can still be revealed temporarily with Android’s edge gesture. Cutouts remain clear of text.
- Pages follow your finger. Drag left for the next page, right for the previous one; let go past about halfway (or flick) and the page finishes its turn, otherwise it settles back. Chapter boundaries are crossed automatically, and the last page resists with a small bump.
- **Settings → Page turn** offers five styles: **Instant** (the page simply changes), **Slide** (a flat sheet slides away), **Hinge** (the page swings over its spine in 3D), **Side fold** (the edge rolls over a soft cylinder) and **Corner curl** (peel the bottom-right corner; it follows your finger, and a drag started near the top lifts the top corner). Going back plays the same motion in reverse, with the previous page coming back down. **Turn duration** shows the time in milliseconds and adjusts how quickly a page finishes once you let go. It is hidden for Instant. Android's "Remove animations" setting makes every style Instant.
- **Vibration** (on by default, toggled by its icon in Settings) give a soft tick when a page turns, a detent as books slide past on the shelf, and a little bump at the end of a book. They follow Android's touch-feedback setting.
- Tap anywhere to reveal the reading wheel near the tap. Tap its center (your progress) or outside to dismiss. The wheel provides day/night, text and screen brightness, font/zoom, read aloud, contents, the books shelf, and a **Settings** cog that opens page-turn style, duration and vibration without leaving the book.
- Drag vertically in the left third of the screen to adjust screen brightness from its current level (up brightens, down dims). Sensitivity follows your sliding speed: move very slowly for fine adjustments near dark, or swipe quickly to cover the full dark-to-bright range in one stroke. Start anywhere, pause, reverse or repeat swipes as needed. **Books** sits at the middle left of the reading wheel with a back arrow to return to the library. Use **Allow phone brightness control** beside the screen slider to grant Android's modify-system-settings access. With access, brightness changes also set the phone brightness and turn off adaptive brightness, so leaving Readwing keeps the same level. Without access, changes affect the Readwing window only. Overview Settings also has a brightness slider directly below Day/Night; it changes brightness immediately and saves automatically. Brightness does not change page ink; the circle's Text brightness control adjusts contrast separately.
- Pinch an EPUB to resize its text. The wheel’s **Font** popup combines text size with **Book font**, **Reader default** (Roboto/Noto Sans), **Literata**, and **EB Garamond**. The latter two ship in the app and work offline. Book font restores the EPUB’s declarations and embedded fonts. Position is anchored to text rather than an old page number when layout changes.
- PDFs keep their original layout. Pinch to zoom, drag to pan, and return to 100% via Zoom → Fit page to turn pages. Fonts cannot be replaced in PDFs. Dark mode inverts PDF page colors, including illustrations.
- The circle's **Chapters** is the place to find a spot: type a book percentage, drag the progress slider, enter a page, or pick an EPUB section with its starting percentage. Jumps keep this panel open, so you can select a chapter and then an exact page; close it to return directly to reading. EPUB page numbers span the entire book and change with text size or font. The full book is measured in the background and cached for its current layout; Chapters shows counting progress while it is first prepared. Percentages and percentage jumps use the measured book pages once ready. Section rows use authored EPUB navigation titles and show a compact chapter title, its whole-book start page (`p.93`) and the starting percentage at the right. PDF page numbers and percentages use the document's actual pages.
- Android Back dismisses an open panel, then the circle, then returns to the library. Keyboard arrows/Page Up/Page Down turn pages; Enter reveals reading controls.

## Automatic collection organization

Settings includes **Export collection** and **Import organization**. Export can copy JSON or save a file. It includes book IDs, filenames, relative source folders, titles, authors, genres, and ordered series metadata. Its embedded instructions tell an LLM how to organize the collection and preserve identities. It contains no document access URIs, book text, reading positions or screen settings.

1. Find EPUBs on your phone, or import a selected folder. Refresh existing folders once to extract newly supported EPUB metadata: multiple creators, subjects, Calibre series/index and EPUB 3 series collection metadata.
2. Choose **Export collection → Copy JSON** or **Save JSON**. Give it to an LLM and ask it to return the organized JSON using the instructions inside the export. Folder and author metadata can be wrong; uncertain facts should remain unclassified.
3. Choose **Import organization**, paste the result or open its file, then **Review changes**. Review the affected books and apply. Invalid entries, unknown/duplicate IDs, invalid numbers and conflicting series orders reject the whole import. Partial collections are supported; omitted books and fields keep their current metadata.
4. Browse **Series** or **Authors** from the selector above the same book list. Series are nested and numerically ordered; books use numeric order including entries such as 2.5. A book can have several authors and genres. Books without metadata stay visible. Search includes the organization fields, and each browsing location retains its scroll position.

The series representation is an outer-to-inner `seriesPath`, plus `bookNumber` within the innermost series. For example:

```json
{
  "seriesPath": [
    { "name": "Mistborn", "number": null },
    { "name": "Wax and Wayne", "number": 2 }
  ],
  "bookNumber": 4
}
```

Genres act as independent tags; series act as an ordered hierarchy. These are virtual groupings over the existing books. Files, duplicate editions, reading positions and book settings retain their identities. Organization is saved separately and survives rescans. **Undo** is available immediately after importing and in Settings after reopening the app. The app works offline; the LLM step takes place in the tool you choose.

## Boundaries

Supports unencrypted, reflowable EPUBs and ordinary PDFs. DRM, EPUB scripting/media overlays, interactive forms, PDF reflow, and fixed-layout EPUB fidelity are outside this first version. EPUB external network requests and publication scripts are blocked. Large tables or unusual publisher layouts may need a different edition. Publisher font availability depends on the book and device. A damaged book remains visible with a contextual opening error rather than preventing other books from loading.

Folders use Android's persistent document access. Refresh retains the previous library if a scan fails. Reselect the original folder to restore a lost permission; a successful repair retries the reader at its saved position. Successfully rescanned roots reconcile deleted/new files without erasing saved positions for surviving books.

## Verification

The project contains JVM checks for position/style bounds and archive path containment, plus an Android instrumentation runner that uses a test-only document provider, real EPUB WebView pagination, gestures, saved positions, and real PDF rendering. Final results and remaining device limitations are recorded in [VERIFICATION.md](../VERIFICATION.md) after the implementation/cleanup passes.

```powershell
# Build the device-check APK using the same configured JDK/cache as build.ps1.
.\gradlew.bat assembleDebugAndroidTest
# Install both APKs on an emulator, then:
adb -s EMULATOR_SERIAL shell am instrument -w dev.kalle.leaf.test/dev.kalle.leaf.ReaderChecks
```

Historical verification logs and helper scripts under `.tools/` are local development artifacts; recorded outcomes are retained in [VERIFICATION.md](../VERIFICATION.md).
Test fixtures and their exported document provider live only in the separate test APK. They are not included in `dist/Readwing.apk`.

## Shelves and a quieter collection

- **Settings → New shelf** creates a folder (one home per book) or an overlapping tag. Select books first (long-press → Move to a shelf…) to include them immediately. Tap a shelf's name to open it; long-press and drag the name to reorder shelves. Inside a shelf, its name edits in place and its Author/Title sort and menu (Hide everywhere, convert folder/tag) sit beside it. Fantasy, Sci fi, Classics, Novels, Non-fiction and Other are the six main folder shelves.
- **Hide everywhere** in a shelf's menu, or the eye beside a series, author or genre, hides its members **everywhere**. Hidden shelves appear faded at the bottom; their crossed-out eye restores them. Hidden books remain available at the bottom of the library.
- Switch to the list to organize by dragging a book's handle onto a shelf, reorder books within the current view, or reorder shelves by their handles. Long-press the handle before dragging. Selecting books exposes a local actions menu and makes the existing shelves move/tag targets.
- Tap a cover to read; its top-left document badge shows EPUB or PDF. Unknown authors are omitted.
- Book actions include **Pin**, **Favourite**, **Hide everywhere** and **Remove from Readwing**. Removal suppresses the entry across rescans and keeps its file and reading position. **Removed from Readwing** restores entries. Library edits have one persistent **Undo**.
- Matching title + author entries are grouped as **possible copies**. Review each file before removing an edition. **Duplicates** shows individual candidates and lets you turn grouping off. Select entries and **Merge entries** to link different titles manually; their files and reading positions stay separate. **Separate merged entries** reverses this and disables automatic grouping.
- **Settings → Gather books into one folder** gathers all books except removed entries into a folder selected in Android. Folder shelves become top-level directories; Author sort uses `Shelf/Author/Series/Subseries`, while Title sort uses `Shelf/Series/Subseries`. Filenames use book number, title and an ID suffix to distinguish editions. Each copy is verified with SHA-256, its new URI and stable identity are committed atomically, then its original is removed. Readwing reads the destination and retains organization, reading positions and shelf state. If source deletion is denied, the destination remains active and the leftover original is reported. Retry skips completed moves. Run the move action again after changing folder memberships or shelf sort to update the physical layout. Identity aliases prevent rescans from reintroducing the moved books as new entries.

Read tracking is independent of position: reaching the last page marks the book **Read**. In a book, open the wheel’s **Settings** panel to **Mark as read / unread**; there is no extra wheel slot. In the overview, long-press a book on the shelf (or use a list row's or selection's menu) to change its read state. Marking unread keeps the saved reading position, including the final page.


## Local audiobooks

The wheel’s **Read aloud** starts at the current reading position. **Read aloud from here** in the text-selection toolbar starts at the selection’s beginning, then continues beyond the selection through later pages and chapters. A rounded teal highlight with an underline glides through roughly one to two words and follows the page. It estimates word timing from the clip’s actual playback position, word length and punctuation; it is approximate. Pausing freezes it. Stopping keeps the last word marked and its page open, including after the player disappears and the page reflows; manual navigation then takes over. EPUB reading positions save at that word. Natural completion also keeps the final word marked. Comment highlights remain amber and keep their existing interaction. PDF narration needs Android 15+ and selectable embedded text; scanned images need a text layer first.

An unconfigured shortcut opens the **Audiobook** part of the settings popup. Configure the same, divided group in the library’s **Settings** or **wheel → Settings**:

- **Choose model folder** grants scoped, persistent Android Files access to a local phone/SD-card folder. **Scan** discovers compatible bundles, including nested folders. Cancelling the picker keeps the previous selection. No additional broad storage access is used for models.
- **Download ZONOS3-Mini** writes the pinned official backbone, matching ZAC decoder and 27 voice embeddings directly into `zonos3-mini/` in that folder (about 1.12 GB). File lengths and SHA-256 hashes are checked before and after storage. Completed files survive cancellation; incomplete app-owned files are cleaned on the next download, and retry verifies/reuses completed files. Keep Readwing open while downloading.
- Select any discovered **compatible ZONOS3 bundle**, a **voice**, and **playback speed** from 0.5× to 2×. Changes save immediately and are shared by both settings views. Other model architectures require their own inference backend; a chat GGUF cannot produce speech in this runtime. For a custom bundle, put the ZONOS3 backbone and a matching `mossdual_istft` ZAC decoder together, with `.embedding.npy` voice files beside them or in a voices subfolder. Filenames are unrestricted; scanning checks GGUF architecture metadata.

Speech runs inside the app through the bundled native CPU runtime, using fresh authorized file descriptors and no private working copies of the weights. There is no speech server or system-voice fallback. While a passage plays, a separate producer prepares up to two following passages. About 90 seconds of recent decoded audio stays cached for replay; older text anchors remain available and regenerate when revisited. Both C and C++ kernels are optimized, native workers are reused, and the decoder processes larger batches of the same frames. Model weights, precision, generation limits, sampling and the existing silence/invalid-audio checks are retained. On the connected ARM64 phone, four clips prepared about 5.5–5.9× faster than 0.5.1 with an audio output stream active; all had matching sample counts and at most one 16-bit PCM unit of difference. See `verification/narration/phone-comparison.json`. If synthesis is slower than playback, buffering can still occur; first-audio delay depends on the phone.

The bottom player reserves space below the book instead of covering text. It has estimated 30-second backward/forward controls, a larger centered Play/Pause dial and a power button in the bottom-right corner. The compact player is 128 dp tall; its upper-left status lamp blinks while preparing narration and glows steadily while reading, with the settings cog tucked into the matching upper-right corner. Loading and playback status remain available to accessibility services and through the lamp's tooltip. During playback the wheel’s **Audiobook** cog opens audio settings without restarting. Speed changes apply while listening; changing the model or voice stops the existing session. Cached skips use actual audio duration; jumps into unprepared text estimate speech at 150 words per minute.

A media playback foreground service owns narration independently of the reader, so Home, another app, activity recreation and switching the screen off preserve the session. The notification/lock-screen media controls provide pause, resume, backward, forward and stop; tapping the notification opens its book. A partial CPU wake lock covers active synthesis/playback and is released when paused or stopped. Android media-session notifications are [exempt from the notification permission prompt](https://developer.android.com/develop/ui/compose/notifications/notification-permission#exemptions). Audio-focus loss and headphone disconnection pause narration. Explicit Stop releases playback and generation resources. Android’s own Stop/force-stop or killing the app process ends the session. This integration uses the upstream tokenizer directly and does not include its optional Rust text normalizer.

Sources: [ZONOS3-Mini model and voices](https://huggingface.co/Zyphra/ZONOS3-Mini), [official runtime](https://github.com/Zyphra/zonos3-mini). Runtime and font licenses ship in `assets/licenses/`; pinned source revisions are recorded in `third_party/README.md`.


### Recovery and continuity

Deliberate jumps through Chapters, the page field or book progress keep one **Return to previous passage** action. Further jumps share that origin until you return or dismiss it. Ordinary page turns and narration following do not replace it. EPUB return points use section/text offsets so font changes keep the logical passage; PDF return points use document pages. This return point lasts while that reader is open.

While a narration session is active, the library shows its book with Pause/Resume and Stop. Tap the book title to return to its narrated passage. These controls retain library search, shelf selection and scroll. The row disappears when the session stops.

Narration errors identify model-file access, invalid voices, runtime generation, book text or audio output. **Restore model folder access** opens the saved model-folder picker directly; **Choose voice** opens Audiobook settings. **Details** keeps the original diagnostic available. Cancelling folder repair preserves the previous choices and error. Repair scans the folder but never starts narration automatically.
