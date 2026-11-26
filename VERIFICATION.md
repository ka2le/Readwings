# Verification — Leaf 0.2.0 — 26 November 2026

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
