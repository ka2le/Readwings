<!-- code-map ["*.kts", "*.ps1", "app/*.kts", "app/src", "web", "!web/verification", ".github/workflows", "!web/public/pdf", "!web/.qa"] -->

# Code map

Edit a summary here or use `@purpose` in a file header. Refresh with `code-maintainability/scripts/code_map.py`.

## `.`

- `build.gradle.kts` — Android, Kotlin and Compose plugin versions
- `build.ps1` — Run checks and copy the chosen APK to dist
- `install.ps1` — Install the local APK and launch MainActivity
- `settings.gradle.kts` — Gradle repositories and app module registration

## `.github/workflows`

- `web-pages.yml` — Test and publish the web build to GitHub Pages

## `app`

- `build.gradle.kts` — Android SDKs, native targets, variants and dependencies

## `app/src/androidTest/java/dev/kalle/leaf`

- `AudiobookChecks.kt` — Exercise native synthesis, buffering and playback controls
- `BookNotesChecks.kt` — Check EPUB and PDF annotations and whole-book references
- `BooksLinkChecks.kt` — Exercise Books to get synchronization with Sir Knote
- `CollectionChecks.kt` — Check collection metadata and organization import
- `ContentsChecks.kt` — Exercise chapter, page and percentage navigation
- `FixtureProvider.java` — Serve synthetic EPUBs and PDFs through document URIs
- `PhoneChecks.kt` — Verify phone-wide EPUB discovery and reconciliation
- `ReaderChecks.kt` — Dispatch instrumentation suites and verify reader gestures
- `RecoveryChecks.kt` — Check passage return, comment undo and narration recovery
- `SettingsChecks.kt` — Exercise settings navigation, switches and brightness
- `ShelfChecks.kt` — Check shelf organization, verified moves and brightness

## `app/src/main/assets`

- `reader.js` — Paginate WebView text and anchor notes and narration

## `app/src/main/cpp`

- `CMakeLists.txt` — Embed ZONOS3 registries and build native audio with ggml
- `audiobook.cpp` — Bridge Kotlin to native ZONOS3 speech synthesis
- `model_files.cpp` — Route registered LiteRT model reads through Android document descriptors

## `app/src/main/java/dev/kalle/leaf`

- `AppLanguage.kt` — Persist English or Swedish and localize Compose resources
- `AudioModels.kt` — Scan model folders, verify downloads and save voice preferences
- `Audiobook.kt` — Extract EPUB and PDF speech and buffer synthesized playback
- `AudiobookService.kt` — Manage foreground narration, notifications and media controls
- `AudiobookUi.kt` — Show model settings, player controls and recovery actions
- `BookListLink.kt` — Queue and synchronize checklist edits with Sir Knote
- `BlundLink.kt` — Open Blund and verify its local playback commands
- `BlundService.kt` — Connect Blund to the audiobook and reopen the saved book for narration
- `BookNotesLink.kt` — Sync passage comments, link notes and replay queued edits
- `BookNotesUi.kt` — Display and edit passage comments and connection status
- `BookNotesWire.kt` — Encode and merge comments with passage anchors
- `BookPages.kt` — Convert section positions to whole-book pages and back
- `BooksToGet.kt` — Edit, check and reorder wishlist rows
- `BooksWire.kt` — Encode and merge checklist rows by stable ID
- `BrightnessSwipe.kt` — Convert swipe speed and distance to brightness changes
- `Collection.kt` — Group and filter book metadata and parse organization JSON
- `CollectionBrowser.kt` — Browse, reorder and edit shelves and book groups
- `CollectionUi.kt` — Coordinate library panels, folder moves and metadata transfers
- `CommentEditHistory.kt` — Group typing, undo comment edits and guard replay
- `Consolidate.kt` — Build safe folder paths and verify copies with SHA-256
- `CurrentBook.kt` — Display the focused book, progress and actions
- `DefinitionUi.kt` — Show definitions, lookup recovery and shared model settings
- `Epub.kt` — Extract EPUB archives and resolve spine, resources and titles
- `EpubPageIndex.kt` — Measure and cache EPUB section page counts in WebView
- `Feel.kt` — Define page-turn styles, timing and haptic feedback
- `FeelSettings.kt` — Render reading, language and brightness settings
- `GemmaDefinitions.kt` — Inspect LiteRT capabilities and generate a local definition
- `GemmaDownload.kt` — Download and verify the pinned Gemma 4 E2B bundle
- `GemmaLibrary.kt` — Scan shared folders and retain model choices and grants
- `LeafIcons.kt` — Draw shared reader and library vector icons
- `Library.kt` — Scan and persist books, reading positions and organization
- `LibraryLayout.kt` — Resolve shelf membership, ordering and duplicate groups
- `MainActivity.kt` — Handle launch intents, library navigation and the reading wheel
- `MetadataExport.kt` — Write collection JSON and retain retry details
- `NarrationFormats.kt` — Read GGUF architecture and NumPy voices and derive labels
- `NarrationProblem.kt` — Classify narration failures by component
- `NarrationTimeline.kt` — Track speech anchors, estimated durations and buffered audio
- `PageTurn.kt` — Draw animated page transitions from bitmap snapshots
- `PdfNotesLayer.kt` — Map PDF text selections, comments and speech to page coordinates
- `NativeModelFiles.kt` — Open fresh read-only descriptors for shared model files
- `PhoneBrightness.kt` — Apply permitted system brightness changes in manual mode
- `PhoneDiscovery.kt` — Find EPUBs across storage volumes and flag incomplete scans
- `PublicationWeb.kt` — Configure the EPUB WebView bridge and restrict resource requests
- `ReaderSurface.kt` — Coordinate EPUB and PDF rendering, gestures and passage jumps
- `ReadingContents.kt` — Display chapters and validate page and percentage jumps
- `SelectionActions.kt` — Share EPUB and PDF text actions and dispatch web search
- `SelectionMenu.kt` — Position two rows of wheel actions around selected text or together near an edge
- `Shelf.kt` — Lay out interactive book spines, covers and detail rows
- `ShelfArt.kt` — Cache covers, sample colors and draw wood textures
- `ShelfStore.kt` — Persist shelf layouts and undo changes
- `SpeechWords.kt` — Estimate spoken word boundaries and text positions
- `Theme.kt` — Choose spine colors and reading palettes

## `app/src/test/java/dev/kalle/leaf`

- `AppLanguageTest.kt` — Check language defaults, translations and template arguments
- `AudiobookModelTest.kt` — Check GGUF and voice parsing, speech chunks and setup
- `BookNotesWireTest.kt` — Check passage anchors and concurrent comment merges
- `BookPagesTest.kt` — Verify section offsets, progress and partial page counts
- `BooksWireTest.kt` — Check checklist encoding, ordering and concurrent changes
- `BrightnessSwipeTest.kt` — Verify swipe sensitivity, limits and direction changes
- `CollectionViewTest.kt` — Check grouping, search and numeric series ordering
- `CommentEditHistoryTest.kt` — Verify undo branches, typing groups and replay conflicts
- `DefinitionsTest.kt` — Check book progress, lookup terms, model choices and download integrity
- `DefinitionUiTest.kt` — Render progress and exercise selection, search and missing-model recovery
- `LibraryLayoutTest.kt` — Test shelf rules, duplicate groups and safe move paths
- `MetadataExportTest.kt` — Check recovery after output stream closure fails
- `NarrationProblemTest.kt` — Verify failure attribution and cancellation propagation
- `NarrationTimelineTest.kt` — Check audio retention and seek estimates
- `PhoneDiscoveryTest.kt` — Check scan exclusions and preservation after incomplete scans
- `ReaderModelTest.kt` — Test style bounds, progress, document IDs and archive paths
- `SpeechWordsTest.kt` — Verify Unicode word tracking and pause estimates

## `web`

- `index.html` — Mount the web reader and load its entry module
- `vite.config.js` — Configure relative URLs and copy PDF assets and licenses

## `web/scripts`

- `dictionary.mjs` — Build and license the compressed English WordNet dictionary
- `parity-qa.mjs` — Verify offline lookup, word actions, progress, folders and responsive shelves
- `offline.mjs` — Generate the scoped service worker from hashed build files
- `qa.mjs` — Generate books and exercise browser reading, safety and backups
- `serve.mjs` — Serve the production build locally under /Readwings/
- `touch-qa.mjs` — Check touch resizing, saved typography and PDF zoom and pan

## `web/src`

- `app.js` — Coordinate browser library, reader controls, pagination and backups
- `collection-ui.js`, `collection.js` — Preview and apply library metadata changes
- `definition.js` — Look up selected terms offline and show definitions beside the book
- `epub.js` — Parse EPUBs, sanitize chapters and resolve local illustrations
- `navigation.js` — Manage browser Back through selections, wheel and panels
- `notes.js` — Handle passage selection, highlighting, comments and undo
- `pagination.js` — Lay out chapter columns and restore text anchors
- `preferences.js`, `settings.js` — Localize and persist reading options and Books to get
- `progress.js` — Label page counts and resolve chapter percentages
- `reader.css` — Style reader controls, settings, notes and responsive shelves
- `shelves.js` — Group titles, switch books and edit shelf membership
- `speech.js` — Coordinate local browser narration, highlights and sleep timer
- `storage.js` — Store books in IndexedDB and validate preferences and positions
- `style.css` — Style the responsive library, reader, wheel and panels

## `web/test`

- `collection.test.mjs` — Check import validation and export privacy
- `reader.test.mjs` — Exercise comment history, settings and page transitions
- `storage.test.mjs` — Check backup preferences, text anchors and legacy positions
- `updates.test.mjs` — Exercise dictionary lookup, page totals and shelf grouping
