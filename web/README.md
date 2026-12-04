# Readwings for the web

A static, browser-local reading companion to the Android app. Open your own unencrypted, reflowable EPUBs and ordinary PDFs. No book, position or preference is uploaded. No account or dedicated server is required.

## Use

Choose **Open books**, then select one or several `.epub` or `.pdf` files. A single import opens directly; several appear on the shelf. Select a book to resume. EPUBs scroll vertically; Previous/Next and arrow or Page Up/Page Down keys move a screen at a time and cross section boundaries. The chapter selector jumps directly to a section. PDF controls use the document's actual pages, with fit-width and zoom. Appearance changes save automatically per book.

Fullscreen is available in both the library and reader. Tap/click **Fullscreen**, then **Exit fullscreen**, or use Escape. Unsupported browsers retain the ordinary window. Mobile orientation and window resizing retain the reading session. The original book layout is retained for PDFs; night mode inverts illustrations too.

Books, places and preferences are stored in the `readwings-web-v1` IndexedDB database. Storage belongs to this browser/profile/origin, with no automatic phone or cross-device sync. Private mode, browser clearing and storage eviction can remove it. Storage failures keep the book available in the current tab and show a backup warning. **Library & help → Export backup** downloads a ZIP containing original books, places and preferences; import it in another browser to transfer them. Import preserves existing books and their places when the same file is already present. Backup imports are capped at 400 MB expanded size / 12,000 entries; individual books at 100 MB. If an import stops, successfully imported books remain available. Deleting a book offers Undo and never changes the original file.

The production service worker caches only this app's static build, scoped to its project directory. It does not intercept other GitHub Pages projects or upload/cache book content as network responses. Once the first install has completed, the cached app and locally stored books can reopen offline. An updated build becomes active after old app tabs close. Browser storage remains subject to eviction; backups are still necessary.

For libraries larger than 350 MB, export each book separately through **More → Export book backup**. This keeps every exported archive within the import limits, including saved places and preferences.

## EPUB security and limits

JSZip parses the publication locally. A strict DOMPurify HTML allowlist retains semantic text and raster illustrations; scripts, forms, frames, SVG, publication CSS, remote fonts and external resources are discarded. Raster illustration sources must match an archive manifest entry and become local blob URLs. Only links to spine chapters remain actionable. The resulting document is placed in an iframe sandbox without script permission, with a CSP blocking scripts, connections, external images, forms and base URLs. Reader fonts are bundled locally. Authored layout/CSS and embedded fonts are deliberately replaced with reader typography. EPUB progress is per section, not an asserted whole-book page count. Positions use block/fraction anchors so font changes preserve the passage, approximately within long paragraphs.

Encrypted/password-protected books, fixed-layout EPUB fidelity, DRM, OCR, PDF text selection/annotations, AI/narration, Android providers and filesystem scanning are omitted. Nothing depends on a proxy, daemon, cloud library or mock backend. PDFs are rendered by PDF.js with JavaScript evaluation disabled; publication actions and annotations are not executed.

## Develop and verify

Requires Node 22+ and npm.

```sh
cd web
npm ci
npm run build
npm test
node scripts/serve.mjs
```

The production preview runs at `http://127.0.0.1:4197/Readwings/` to exercise repository-subpath URLs. `node scripts/qa.mjs` uses installed Chrome through Playwright and creates its own synthetic EPUB/PDF fixtures in ignored `.qa/`. It checks actual import, script/network blocking, reading position and preferences after reload, narrow/landscape transitions, fullscreen, PDF page navigation, portable backup restoration into fresh browser storage and malformed-book recovery. `QA_URL` can target the deployed build. No user books, QA screenshots, APKs, native models or credentials are included in publication.

The web-only GitHub Actions workflow builds `web/dist` and deploys that directory to GitHub Pages. Android code and release workflows are unaffected.

## Notices

Bundled Literata and EB Garamond fonts retain their SIL Open Font Licenses in `public/licenses/`. Runtime dependencies: [PDF.js](https://github.com/mozilla/pdf.js) (Apache-2.0), [JSZip](https://github.com/Stuk/jszip) (MIT or GPLv3; used under MIT), and [DOMPurify](https://github.com/cure53/DOMPurify) (Apache-2.0 or MPL-2.0; used under Apache-2.0). Their license texts are copied into the published build at build time.
