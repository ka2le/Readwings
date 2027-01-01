# Reader verification

## 2027-01-01

The production build passed 13 Node tests and all four browser scripts in Chrome on Windows. The newest script, `node scripts/parity-qa.mjs`, uses the EPUB and PDF from `node scripts/qa.mjs`. It covers page counts, offline dictionary lookup, menu dismissal, a sleep timer on systems with a local voice, an intercepted search request, folder import, selection by arrow key, shelf moves, Undo, and phone to desktop transitions with search retained. The test edits the timer and turns it off. It does not wait through a real sleep session.

## Historical checks · 2026-12-04

See [UI-PARITY.md](UI-PARITY.md) for the comparison and limits, and [the durable reference inventory](<E:/Codex/App UI Reference/readwings/README.md>) for original images and provenance.

## Native reader check

Current APK, Android 16/API 36, 1080 × 2400, density 420, font scale 1.0. Actual wheel, font selection, chapter jump/return, Settings, Brightness, Day, swipe turns, Books dismissal and PDF paging/zoom/navigation were exercised with synthetic fixtures. Owned emulator stopped; shared lease released. No Android changes made.

## Browser reader check

`npm run build`, `npm test` (3 checks), and `node scripts/qa.mjs` pass at the `/Readwings/` production subpath. The journey covers hidden controls, EPUB paging/security, font/position continuity, responsive transitions, chapter return, one Settings fullscreen item with actual entry/exit, PDF navigation, portable backups, Undo, offline reopening, malformed EPUB recovery and denied/unsupported fullscreen handling.

`node scripts/touch-qa.mjs` uses real CDP touch events to check EPUB pinch, saved text size after reload, PDF pinch and one-finger pan. Run the main QA script first to generate its fixtures. Same-book native/web comparison: Garamond 21 sp yields 63 pages, chapter starts 1/19/40 in both. Final reference captures use the same synthetic EPUB/PDF as Android.

## Verification limits

Physical Escape/browser-chrome fullscreen exit, physical phones, Safari/Firefox, extensive publication corpora and very large libraries remain untested. Native animation/hardware controls, publisher styling/fonts, narration/notes/integrations, OCR and PDF selection remain outside delivered web capabilities.
