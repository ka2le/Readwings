# Leaf

An offline Android book reader, in Kotlin and Jetpack Compose. EPUBs reflow into pages in Android WebView; PDFs use Android's PDF renderer. No account or network permission.

## Build and install

Open this folder in Android Studio, or run:

```powershell
.\build.ps1
.\install.ps1 -Device YOUR_DEVICE_SERIAL
```

The APK is `dist/Leaf.apk`. The build uses JDK 21 and Android SDK 36. On this computer it reuses Blund's JDK and Gradle dependency cache; `local.properties` points to the installed Android SDK. Elsewhere, set `JAVA_HOME` and the SDK location. Keep `.signing/debug.keystore` for updates that preserve installed data.

## Reading

- Tap **Find EPUBs on this phone**. On Android 11+, allow Leaf's **All files access** in the system screen; returning starts the search. It searches mounted shared storage (including SD cards) for EPUBs, with each file becoming its own book. Repeat the action to discover new files. Android protects other apps' private storage; their internal libraries and cloud-only files cannot be searched. See [Android's access rules](https://developer.android.com/training/data-storage/manage-all-files).
- Whole-phone discovery uses the same identities as Android's standard external-storage folder provider. Switching from a selected folder to phone-wide discovery keeps organization and reading positions. A complete successful rescan reconciles removed EPUBs; unavailable volumes and unreadable branches retain their saved books. Source files are never changed. Broad search includes EPUBs only.
- **Collection menu → Add folder for EPUBs or PDFs** remains available for selected collections and PDFs. It searches all subfolders. Cancelling selection preserves the library. Folder refresh is also in that menu.
- Tap a book to resume. Reopening Leaf restores the book or library you left. Each book retains its own text position/page, theme, text brightness, screen brightness, font choice, and text size/zoom. The library keeps search and scroll position. Changes save immediately.
- Reading fills the screen, with no standing controls, title, page count or system bars. System bars can be temporarily revealed using Android's edge gesture. Cutouts remain clear of text.
- Swipe left for the next page, right for the previous page, with a folded-sheet transition. Chapter boundaries are crossed automatically.
- Tap anywhere to reveal the settings circle near the tap. Tap its center or outside to dismiss. The circle provides light/dark mode, text and screen brightness, size/zoom, library, contents, and publisher/default font choice.
- Drag vertically in the leftmost 40 dp to adjust screen brightness. This changes only Leaf's reading window and needs no system-settings permission. Brightness does not change page ink; the circle's Text brightness control adjusts contrast separately.
- Pinch an EPUB to resize its text. The default font is the device's Roboto/Noto Sans sans serif; the font toggle restores the EPUB's font declarations and embedded fonts. Position is anchored to text rather than an old page number when layout changes.
- PDFs keep their original layout. Pinch to zoom, drag to pan, and return to 100% via Zoom → Fit page to turn pages. Fonts cannot be replaced in PDFs. Dark mode inverts PDF page colors, including illustrations.
- The circle's Contents opens spine sections for EPUBs and page selection for PDFs. Book progress is an estimate weighted equally by EPUB section; PDF progress uses actual pages.
- Android Back dismisses an open panel, then the circle, then returns to the library. Keyboard arrows/Page Up/Page Down turn pages; Enter reveals reading controls.

## Automatic collection organization

The overview's collection menu includes **Export collection** and **Import organization**. Export can copy JSON or save a file. It includes book IDs, filenames, relative source folders, titles, authors, genres, and ordered series metadata. Its embedded instructions tell an LLM how to organize the collection and preserve identities. It contains no document access URIs, book text, reading positions or screen settings.

1. Find EPUBs on your phone, or import a selected folder. Refresh existing folders once to extract newly supported EPUB metadata: multiple creators, subjects, Calibre series/index and EPUB 3 series collection metadata.
2. Choose **Export collection → Copy JSON** or **Save JSON**. Give it to an LLM and ask it to return the organized JSON using the instructions inside the export. Folder and author metadata can be wrong; uncertain facts should remain unclassified.
3. Choose **Import organization**, paste the result or open its file, then **Review changes**. Review the affected books and apply. Invalid entries, unknown/duplicate IDs, invalid numbers and conflicting series orders reject the whole import. Partial collections are supported; omitted books and fields keep their current metadata.
4. Browse **Series**, **Authors**, or **Genres** from the selector above the same book list. Series are nested and numerically ordered; books use numeric order including entries such as 2.5. A book can have several authors and genres. Books without metadata stay visible. Search includes the organization fields, and each browsing location retains its scroll position.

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

Genres act as independent tags; series act as an ordered hierarchy. These are virtual groupings over the existing books. Files, duplicate editions, reading positions and book settings retain their identities. Organization is saved separately and survives rescans. **Undo** is available immediately after importing and in the collection menu after reopening the app. The app works offline; the LLM step takes place in the tool you choose.

## Boundaries

Supports unencrypted, reflowable EPUBs and ordinary PDFs. DRM, EPUB scripting/media overlays, interactive forms, PDF reflow, and fixed-layout EPUB fidelity are outside this first version. EPUB external network requests and publication scripts are blocked. Large tables or unusual publisher layouts may need a different edition. Publisher font availability depends on the book and device. A damaged book remains visible with a contextual opening error rather than preventing other books from loading.

Folders use Android's persistent document access. Refresh retains the previous library if a scan fails. Reselect the original folder to restore a lost permission; a successful repair retries the reader at its saved position. Successfully rescanned roots reconcile deleted/new files without erasing saved positions for surviving books.

## Verification

The project contains JVM checks for position/style bounds and archive path containment, plus an Android instrumentation runner that uses a test-only document provider, real EPUB WebView pagination, gestures, saved positions, and real PDF rendering. Final results and remaining device limitations are recorded in `VERIFICATION.md` after the implementation/cleanup passes.

```powershell
# Build the device-check APK using the same configured JDK/cache as build.ps1.
.\gradlew.bat assembleDebugAndroidTest
# Install both APKs on an emulator, then:
adb -s EMULATOR_SERIAL shell am instrument -w dev.kalle.leaf.test/dev.kalle.leaf.ReaderChecks
```

Test fixtures and their exported document provider live only in the separate test APK. They are not included in `dist/Leaf.apk`.
