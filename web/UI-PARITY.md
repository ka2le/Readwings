# Reader UI parity

## 2027-01-01

The browser follows the Android 0.6.3 reading wheel, page count and word menus. Library views collapse to a selector on phones. Folder import reads only user-selected content. The shelf view uses expandable spines for groups of at least three. WordNet supplies English definitions locally. Speech uses local browser voices with optional word highlighting and a sleep timer. The Android speech and language models, companion app connections, system brightness, background services, filesystem moves, and automatic device-wide scanning remain native. See [the web guide](README.md) for the current browser features.

## Historical comparison · 2026-12-04

Destination: https://ka2le.github.io/Readwings/. Prior published comparison: `6d49e47`. This pass changes only the static reader website; unrelated dirty Android changes are preserved.

## Native evidence

[Durable reference inventory](<E:/Codex/App UI Reference/readwings/README.md>) — exact local path: `E:/Codex/App UI Reference/readwings/README.md`. It indexes Android originals, web comparisons, synthetic fixtures, hashes and source/build/display provenance for future portfolio work.

The owner inspected the current debug APK (`dev.kalle.leaf` 0.6.0/9), built after the relevant dirty UI sources, on a dedicated Android 16/API 36 emulator: 1080 × 2400, density 420, portrait, font scale 1.0. No personal phone, accounts, books or browser were used. The shared exclusive lease covered boot through shutdown and was released after the owned emulator stopped.

Observed interactions: open book; tap wheel; select EB Garamond; dismiss Font to the wheel; open Chapters; select a chapter; close to reading; return to the original passage; inspect Settings/Brightness; switch Day; swipe a page; return through Books; open PDF; swipe to page 2; inspect Zoom/navigation. Early emulator/tutorial images are explicitly marked diagnostic, not portfolio references.

## Web result

Reading has no standing header/footer. Tap or Enter opens the native-position wheel, with Books at middle left. Font/Zoom, text Brightness, Chapters and Settings follow native dismissal/back behavior. Chapters retains drafts and list context, supports percentage/whole-book pages, and provides local return after deliberate jumps. The return strip hides while controls are open, as on Android.

EPUB uses native column geometry and text-offset anchors. Pinch changes text size; swipe/keys/mouse wheel turn pages. PDF fits its whole page at 100%, with pinch zoom and drag pan. Defaults match Android; existing preferences, IndexedDB identity, old block/fraction positions and portable backups remain supported. Legacy oat paper/line spacing live under More page options. The last reader reopens after reload; choosing Books preserves library navigation.

Exactly one Fullscreen/Exit fullscreen action lives in the existing Settings surface, shared by library and reader. Its label follows real browser state. Unsupported/denied requests provide local feedback and retain reading. No extra fullscreen toolbar, floating button or duplicate item exists.

## Comparison and checks

Two new, different bounded agents implemented sequential alignment and cleanup using native source/callers. Those agents did not operate an emulator or claim screenshot-based native parity. The owner performed the subsequent actual native/web comparison and focused rendered corrections.

The same Quiet Hours fixture with EB Garamond 21 sp counts **63 pages on both Android and web**, with chapter starts **1, 19, 40**. Web comparison: isolated Chrome 158, 412 × 915 CSS pixels, DPR 2.625; original PNGs are 1082 × 2402.

Build and three storage/backup checks pass. The isolated browser journey verifies imports, paging, passage/typography persistence, viewport transitions, chapter jump/return, actual fullscreen entry/exit, backup transfer, removal/Undo, offline reopening, malformed-book recovery and publication script/network blocking. Separate real CDP touch events verify EPUB pinch/reload persistence and PDF pinch/pan. The deployed build receives a separate final check.

## Remaining differences

Android's corner-curl/fold/hinge animations and turn-duration controls are not ported. Physical screen brightness and Android vibration controls have no equivalent available to this static browser reader. Narration, notes/integrations, collection organization, phone scanning and cloud features remain outside the agreed reader-only scope.

The established security policy still strips publisher CSS/scripts and embedded/external fonts; Book font and exact publisher styling are omitted. Reader fonts are bundled; fallback, antialiasing and browser form rendering can differ. PDF text selection/annotations and OCR remain omitted.

Actual fullscreen entry/exit and state updates after external exit are verified. Headless Chrome does not turn simulated Escape into browser-level fullscreen exit; physical Escape/browser chrome, physical phones, Safari and Firefox remain unverified. Long/complex publication variants and very large libraries were not exhaustively audited.
