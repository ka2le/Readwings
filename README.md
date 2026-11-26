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

- Choose a book folder. Leaf searches all subfolders for EPUB and PDF files, with each file becoming its own book. Source files are never changed. Add more folders or refresh them from the library. Cancelling folder selection preserves the library.
- Tap a book to resume. Reopening Leaf restores the book or library you left. Each book retains its own text position/page, theme, text brightness, screen brightness, font choice, and text size/zoom. The library keeps search and scroll position. Changes save immediately.
- Reading fills the screen, with no standing controls, title, page count or system bars. System bars can be temporarily revealed using Android's edge gesture. Cutouts remain clear of text.
- Swipe left for the next page, right for the previous page, with a folded-sheet transition. Chapter boundaries are crossed automatically.
- Tap anywhere to reveal the settings circle near the tap. Tap its center or outside to dismiss. The circle provides light/dark mode, text and screen brightness, size/zoom, library, contents, and publisher/default font choice.
- Drag vertically in the leftmost 40 dp to adjust screen brightness. This changes only Leaf's reading window and needs no system-settings permission. Brightness does not change page ink; the circle's Text brightness control adjusts contrast separately.
- Pinch an EPUB to resize its text. The default font is the device's Roboto/Noto Sans sans serif; the font toggle restores the EPUB's font declarations and embedded fonts. Position is anchored to text rather than an old page number when layout changes.
- PDFs keep their original layout. Pinch to zoom, drag to pan, and return to 100% via Zoom → Fit page to turn pages. Fonts cannot be replaced in PDFs. Dark mode inverts PDF page colors, including illustrations.
- The circle's Contents opens spine sections for EPUBs and page selection for PDFs. Book progress is an estimate weighted equally by EPUB section; PDF progress uses actual pages.
- Android Back dismisses an open panel, then the circle, then returns to the library. Keyboard arrows/Page Up/Page Down turn pages; Enter reveals reading controls.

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
