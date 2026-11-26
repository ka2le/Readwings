# Verification — 26 November 2026

Delivered APK: `dist/Leaf.apk`, package `dev.kalle.leaf`, version 0.1.0.

## Results

- `testDebugUnitTest`: **5 passed**, no failures. Covers style bounds, progress edge cases, stable document identities and archive path containment.
- `lintDebug`: **0 errors, 32 warnings**. Warnings include deliberate synchronous persistence, available dependency updates, custom-view drawing allocations and Kotlin convenience suggestions.
- `assembleDebug` and `assembleDebugAndroidTest`: passed.
- Android `ReaderChecks`: **21 passed**, using the dedicated LeafReaderChecks API 36 emulator and actual Android WebView/PdfRenderer.
- `apksigner verify --print-certs`: passed. Development signer: CN=Leaf Development.
- APK SHA-256: `0190A96159A91E177F6EB2AD3D2FE81EEC74EB16258DF3EED245B69F333806A4`.

The Android run checked recursive file discovery through a test content provider, metadata/DOCTYPE parsing, damaged-book isolation, stable identities on rescan, discrete pagination, blocked EPUB scripts, default/publisher fonts, hidden system bars, forward swiping, app reopening at the same book/page, passage preservation after resizing, an injected two-finger pinch, white theme and ink contrast, independent left-edge screen brightness, chapter selection, backward swiping across chapter boundaries, original PDF pages, independent PDF progress/settings, and return to the library.

Runtime checks exposed and fixed Android storage-path alias handling and a CSS inheritance rule that prevented the selected text size from applying. All 21 checks passed against the resulting APK.

## Independent UI cleanup

A fresh cleanup agent implemented improvements and inspected actual emulator interactions: repeated search with keyboard, retained filtering, PDF zoom and direct Fit page, EPUB contents at the selected chapter, panel/circle/reader/library Back order, and portrait/landscape controls. It also corrected control colors and made the settings circle opaque. This standalone app has no existing host surface, so the host alignment stage was not applicable.

Parent inspected final dark/light reading screenshots and the circle after the text-size fix. Reading contains only book content. Library text and actions remain associated with each book. Final captures are in `verification/final/`; independent cleanup captures are in `verification/cleanup-*.png`. Earlier cleanup captures predate the final text-size correction.

## Limits

Physical-phone brightness range, pinch/swipe feel, prolonged reading and accessibility services have not been checked. Folder scanning was tested through a controlled provider with document-shaped URIs; the real system folder-picker grant/revocation/recovery flow and cloud/removable-storage providers remain unverified. Reopening was checked by activity teardown/relaunch with persisted state, not a forced process crash or device reboot.

Fixtures contain ordinary prose, a serif publisher font, multiple chapters, a corrupt EPUB and a three-page PDF. Broad publisher compatibility, embedded-font variations, image-heavy books and very large books still need representative user files. DRM, fixed-layout EPUB fidelity and PDF reflow are outside the first version. PDF dark mode inverts illustrations along with the page.

Build/check logs are retained locally in `.tools/final-build.log`, `.tools/font-fix-build.log`, and `.tools/reader-checks.log`. The persistent development signing key is excluded from Git; retain `.signing/debug.keystore` for future updates.
