# Web reader verification — 2026-12-04

Completed against the production build served at `/Readwings/` in Chrome with generated, locally selected EPUB/PDF fixtures. No Android emulator or APK build was used.

- EPUB import, authored chapter labels and chapter navigation.
- Publication script, frame, remote-image and CSS network attempts blocked; no publication requests or script execution observed.
- Saved reading passage, font and theme after returning to the library and reloading.
- Desktop → compact portrait → landscape transitions retain the visible paragraph (within one paragraph) and avoid horizontal app overflow.
- Fullscreen enter/exit; unsupported-browser state remains explicit and disabled.
- EPUB and PDF deliberate jumps return to the original passage/page.
- Three-page PDF rendering, next-page navigation and restored page after backup import.
- Full-library and individual-book portable backups; import into fresh browser storage.
- Contextual removal, Undo and focus recovery.
- Malformed EPUB recovery keeps the existing library available.
- Offline reload and PDF resume after static-shell caching.
- Disabled browser storage: visible warning, continued reading, usable backup export.
- Focused backup preference/position validation tests: 2 passed.
- Production dependency audit: 0 known vulnerabilities.

Independent host alignment and cleanup implementation passes completed. Their in-app browser surface was unavailable; the owner performed final rendered checks in Chrome and inspected compact/library/PDF captures. Screenshots, fixture books and downloaded backups remain in ignored `.qa/` and are excluded from publication.

Not verified on physical phones, Safari or Firefox, with very large libraries, or with an extensive corpus of publisher EPUB/PDF variants. PDF rendering is canvas-only; text selection, annotation and OCR are omitted. EPUB publisher CSS/fonts and SVG are excluded by the publication security policy. DRM/encryption, fixed-layout EPUB fidelity, narration, sync and Android integrations are outside this version.
