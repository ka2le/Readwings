import './style.css';
import JSZip from 'jszip';
import * as pdfjs from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { openEpub, loadZip } from './epub.js';
import { stored, defaultPrefs, safePrefs, safePosition, clamp } from './storage.js';
pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;
const $ = s => document.querySelector(s);
const app = $('#app');
const escape = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const state = { books: [], current: null, document: null, chapter: 0, page: 1, generation: 0, query: '', volatile: false, returnPoint: null };
const base = new URL('.', location.href);
let saving, renderTask, removed, opener, resizing = false;
app.innerHTML = `<input id="bookFiles" type="file" accept=".epub,.pdf" multiple hidden><input id="backupFile" type="file" accept=".zip,.readwings" hidden>
<section id="library"><header class="library-header"><h1>Readwings</h1><button id="addBooks" class="primary">Open books</button><details id="libraryTools"><summary>Library & help</summary><div class="tools"><button id="exportBackup">Export backup</button><button id="importBackup">Import backup</button><p>Choose your own unencrypted, reflowable EPUBs or ordinary PDFs. Books stay in this browser, with your reading positions and preferences. No account or automatic device sync.</p><p>Browser storage can be cleared or evicted. Export a backup to keep your books and places safe. Private browsing may forget everything when closed.</p><p>EPUB scripts, external images and network content are blocked. Publication styling is replaced with readable typography. PDFs keep their original layout; night mode also inverts images.</p><p>Use arrow keys or Page Up / Page Down to move while reading. Scroll or swipe vertically through a section. Choose Fullscreen, then use Escape or Exit fullscreen to leave it. Fullscreen availability depends on your browser.</p><p>Large books are limited to 100 MB each. Encrypted/password-protected files, fixed-layout EPUBs, OCR, annotations, narration, cloud libraries, phone scanning and Android companion integrations are outside this web reader.</p><p><a href="./licenses/Literata-OFL.txt">Literata license</a> · <a href="./licenses/EBGaramond-OFL.txt">EB Garamond license</a> · <a href="https://github.com/ka2le/Readwings/tree/main/web">Source & notices</a></p></div></details><button class="fullscreen">Fullscreen</button></header>
<div id="storageWarning" class="notice" hidden></div><div id="libraryMessage" role="status" class="message"></div>
<div class="search-row"><input id="search" type="search" placeholder="Find a book…" aria-label="Find a book by title or author"></div><div id="shelves"></div>
<div id="empty"><p class="empty-title">Open your first book</p><p>Choose an unencrypted EPUB or PDF.</p><button id="emptyOpen" class="primary">Open books</button></div></section>
<section id="reader" hidden><header class="reader-header"><button id="back">‹ Books</button><div class="book-heading"><h1 id="bookTitle"></h1><p id="bookAuthor"></p></div><details id="appearance"><summary>Appearance</summary><div class="appearance-controls"><label>Page <select id="theme"><option value="paper">Oat paper</option><option value="day">White</option><option value="night">Night</option></select></label><div id="epubAppearance"><label>Font <select id="font"><option value="literata">Literata</option><option value="garamond">EB Garamond</option><option value="sans">Sans serif</option></select></label><label>Text <input id="size" type="range" min="14" max="38" step="1"><output id="sizeValue"></output></label><label>Line spacing <input id="leading" type="range" min="1.2" max="2.2" step="0.05"></label></div><label id="pdfAppearance">Zoom <select id="zoom"><option value="1">Fit width</option><option value="1.25">125%</option><option value="1.5">150%</option><option value="2">200%</option><option value="3">300%</option></select></label></div></details><button class="fullscreen">Fullscreen</button></header>
<div id="readerMessage" role="status" class="message"></div><div id="readingArea"><iframe id="epubFrame" title="Book text" sandbox="allow-same-origin" referrerpolicy="no-referrer" hidden></iframe><div id="pdfView" tabindex="0" aria-label="PDF page. Use the page controls or arrow keys to navigate." hidden><canvas id="pdfCanvas" role="img"></canvas></div></div>
<div id="returnPoint" class="return-point" hidden><button id="returnToPassage">Return to previous passage</button><button id="dismissReturn">Dismiss</button></div><footer class="navigation"><button id="previous" aria-label="Previous page">← <span>Previous</span></button><div class="location"><label id="chapterLabel"><span class="sr-only">Chapter</span><select id="chapters" aria-label="Chapter"></select></label><label id="pageLabel">Page <input id="pageNumber" type="number" min="1" inputmode="numeric"> <span id="pageTotal"></span></label><p id="progress"></p></div><button id="next" aria-label="Next page"><span>Next</span> →</button></footer></section><div id="globalMessage" role="status" class="global-message" hidden></div>`;
function message(text, reader = false) { $(reader ? '#readerMessage' : '#libraryMessage').textContent = text; }
function fullscreenState() {
  for (const button of document.querySelectorAll('.fullscreen')) { button.textContent = !document.fullscreenEnabled ? 'Fullscreen unavailable' : document.fullscreenElement ? 'Exit fullscreen' : 'Fullscreen'; button.setAttribute('aria-pressed', String(!!document.fullscreenElement)); button.disabled = !document.fullscreenEnabled; if (!document.fullscreenEnabled) button.title = 'This browser does not support fullscreen. Browser controls remain available.'; }
}
document.addEventListener('fullscreenchange', fullscreenState); fullscreenState();
for (const button of document.querySelectorAll('.fullscreen')) button.onclick = async () => { try { if (document.fullscreenElement) await document.exitFullscreen(); else await document.documentElement.requestFullscreen(); } catch { message('Fullscreen was unavailable. You can continue reading in this window.', !!state.current); } };
async function persist(book) {
  try { await stored('put', book); }
  catch { state.volatile = true; $('#storageWarning').hidden = false; $('#storageWarning').textContent = 'Browser storage is unavailable or full. New books and changes remain in this tab only. Export a backup before closing it, or free browser storage and reopen your books.'; message('This book’s latest changes could not be saved. Export a backup before closing this tab.', !!state.current); }
}
function drawLibrary() {
  const books = state.books.filter(b => `${b.title} ${b.author} ${b.name}`.toLowerCase().includes(state.query.toLowerCase())).sort((a,b) => b.updated - a.updated);
  $('#empty').hidden = state.books.length > 0;
  $('#addBooks').hidden = state.books.length === 0;
  $('.search-row').hidden = state.books.length === 0;
  $('#exportBackup').disabled = state.books.length === 0;
  $('#shelves').innerHTML = books.map(b => `<article class="shelf-book"><button class="open-book" data-id="${b.id}" style="--spine:${['#c99369','#72947c','#7bada4','#b48b3a','#bb7361','#b5b69a'][parseInt(b.id.slice(0,2),16)%6]}"><span class="book-cover" aria-hidden="true">${escape(b.title)}</span><span class="book-info"><strong>${escape(b.title)}</strong><span>${escape(b.author || b.name)}</span><small>${b.format.toUpperCase()}${b.position ? ` · ${b.format === 'pdf' ? `Page ${b.position.page}` : `Section ${b.position.chapter+1}`}` : ' · Not started'}</small></span><span class="resume">${b.position ? 'Resume' : 'Read'} →</span></button><details class="book-actions"><summary aria-label="Options for ${escape(b.title)}">More</summary><div class="book-action-menu"><button class="remove-book" data-remove="${b.id}">Remove from browser</button></div></details></article>`).join('') || (state.books.length ? '<p class="no-results">No matching books.</p>' : '');
  for (const button of document.querySelectorAll('[data-id]')) button.onclick = () => { opener = button.dataset.id; openBook(button.dataset.id); };
  for (const menu of document.querySelectorAll('.book-actions')) {
    const button = document.createElement('button'); button.textContent = 'Export book backup';
    button.onclick = () => exportBooks([state.books.find(b => b.id === menu.closest('article').querySelector('[data-id]').dataset.id)]);
    menu.querySelector('.book-action-menu').prepend(button);
  }
  for (const button of document.querySelectorAll('[data-remove]')) button.onclick = async () => {
    removed = state.books.find(b => b.id === button.dataset.remove);
    try { await stored('delete', removed.id); } catch { message('The book could not be removed from browser storage. Try again after reloading.'); return; }
    state.books = state.books.filter(b => b.id !== removed.id); drawLibrary();
    $('#libraryMessage').innerHTML = `${escape(removed.title)} removed from this browser. <button id="undoRemove">Undo</button>`;
    $('#undoRemove').focus();
    $('#undoRemove').onclick = async () => { const book = removed; if (!book) return; removed = null; $('#undoRemove').disabled = true; state.books.push(book); await persist(book); message('Book restored.'); drawLibrary(); document.querySelector(`[data-id="${book.id}"]`)?.focus(); };
  };
}
$('#search').oninput = e => { state.query = e.target.value; drawLibrary(); };
$('#addBooks').onclick = $('#emptyOpen').onclick = () => $('#bookFiles').click();
async function makeBook(file) {
  if (!/\.(epub|pdf)$/i.test(file.name)) throw Error('Choose an .epub or .pdf file.');
  if (!file.size || file.size > 100 * 1024 * 1024) throw Error('Choose a nonempty book smaller than 100 MB.');
  const bytes = await file.arrayBuffer();
  const id = [...new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))].map(n => n.toString(16).padStart(2,'0')).join('');
  const existing = state.books.find(b => b.id === id); if (existing) return existing;
  const format = file.name.toLowerCase().endsWith('.pdf') ? 'pdf' : 'epub';
  let title = file.name.replace(/\.[^.]+$/, ''), author = '';
  if (format === 'epub') { const doc = await openEpub(bytes); title = doc.title || title; author = doc.author; doc.release(); }
  else { const doc = await loadPdf(bytes.slice(0)); const meta = await doc.getMetadata().catch(() => null); title = meta?.info?.Title || title; author = meta?.info?.Author || ''; await doc.loadingTask.destroy(); }
  return { id, format, title: String(title), author: String(author), name: file.name, blob: new Blob([bytes]), prefs: { ...defaultPrefs }, updated: Date.now() };
}
$('#bookFiles').onchange = async e => {
  const files = [...e.target.files]; e.target.value = ''; if (!files.length) return;
  $('#addBooks').disabled = $('#emptyOpen').disabled = true; let last;
  for (const file of files) { message(`Opening ${file.name}…`); try { const book = await makeBook(file); if (!state.books.some(b => b.id === book.id)) { state.books.push(book); await persist(book); } last = book; message(`${file.name} is ready.${state.volatile ? ' Export a backup before closing.' : ''}`); } catch (error) { message(`${file.name}: ${error.message} Choose another file using Open books.`); last = null; } drawLibrary(); }
  $('#addBooks').disabled = $('#emptyOpen').disabled = false;
  if (files.length === 1 && last) openBook(last.id);
};
async function loadPdf(data) { const task = pdfjs.getDocument({ data, isEvalSupported: false, cMapUrl: new URL('pdf/cmaps/', base).href, cMapPacked: true, standardFontDataUrl: new URL('pdf/standard_fonts/', base).href, wasmUrl: new URL('pdf/wasm/', base).href, useSystemFonts: true }); try { return await task.promise; } catch (error) { await task.destroy(); throw error; } }
async function openBook(id) {
  closePanelsOutside(null);
  await closeDocument();
  const generation = ++state.generation;
  state.current = state.books.find(b => b.id === id); const book = state.current; if (!book) return;
  book.prefs = safePrefs(book.prefs); book.updated = Date.now();
  $('#library').hidden = true; $('#reader').hidden = false;
  $('#bookTitle').textContent = book.title; $('#bookAuthor').textContent = book.author; $('#bookAuthor').hidden = !book.author; document.title = `${book.title} · Readwings`;
  $('#epubFrame').hidden = book.format !== 'epub'; $('#pdfView').hidden = book.format !== 'pdf';
  $('#chapterLabel').hidden = $('#epubAppearance').hidden = book.format !== 'epub'; $('#pageLabel').hidden = $('#pdfAppearance').hidden = book.format !== 'pdf';
  $('#previous').disabled = $('#next').disabled = true;
  message(`Opening ${book.title}…`, true); applyAppearance();
  try {
    const bytes = await book.blob.arrayBuffer();
    const doc = book.format === 'epub' ? await openEpub(bytes) : await loadPdf(bytes);
    if (generation !== state.generation) { doc.release?.(); await doc.loadingTask?.destroy?.(); return; }
    state.document = doc;
    if (book.format === 'epub') {
      $('#chapters').innerHTML = doc.chapters.map((c,i) => `<option value="${i}">${escape(c.label)}</option>`).join('');
      await showChapter(clamp(book.position?.chapter || 0, 0, doc.chapters.length-1), book.position);
    } else { state.page = clamp(book.position?.page || 1, 1, doc.numPages); await showPdf(); }
    if (state.current === book && state.document === doc) { message(state.volatile ? 'Changes are only in this tab. Export a backup before closing.' : '', true); $('#back').focus(); await persist(book); }
  } catch (error) { if (state.current === book) message(`${book.title}: ${error.message} Return to Books and use Open books to choose a supported copy. Your saved place is retained.`, true); }
}
function frameDocument() { return $('#epubFrame').contentDocument; }
function blocks(doc) { return [...doc.querySelectorAll('main p, main h1, main h2, main h3, main h4, main li, main img, main blockquote, main pre')]; }
function capturePosition() {
  if (resizing) return;
  if (!state.current || !state.document) return;
  if (state.current.format === 'pdf') state.current.position = { page: state.page };
  else { const doc = frameDocument(); if (!doc?.querySelector('main')) return; const list = blocks(doc); let index = list.findIndex(el => el.getBoundingClientRect().bottom > 4); if (index < 0) index = 0; const rect = list[index]?.getBoundingClientRect(); state.current.position = { chapter: state.chapter, block: index, fraction: rect ? clamp(-rect.top / Math.max(1,rect.height),0,1) : 0 }; }
}
function scheduleSave() { capturePosition(); clearTimeout(saving); saving = setTimeout(() => { if (state.current) persist(state.current); }, 250); }
function rememberReturnPoint() {
  if (!state.document || state.returnPoint) return;
  capturePosition();
  if (state.current.position) { state.returnPoint = { ...state.current.position }; $('#returnPoint').hidden = false; }
}
function dismissReturnPoint() { state.returnPoint = null; $('#returnPoint').hidden = true; }
$('#dismissReturn').onclick = () => { dismissReturnPoint(); (state.current?.format === 'pdf' ? $('#pageNumber') : $('#chapters')).focus(); };
$('#returnToPassage').onclick = async () => {
  const origin = state.returnPoint; if (!origin || !state.document) return;
  try {
    if (state.current.format === 'epub') await showChapter(origin.chapter, origin);
    else { state.page = origin.page; await showPdf(); }
    dismissReturnPoint();
    (state.current.format === 'epub' ? $('#epubFrame') : $('#pdfView')).focus();
  } catch (error) { readerError(error); }
};
async function showChapter(index, position, anchor = '') {
  if (!state.document || state.current.format !== 'epub') return;
  const generation = ++state.generation; state.chapter = Number(index); $('#chapters').value = index;
  const html = await state.document.content(index);
  if (generation !== state.generation) return;
  const frame = $('#epubFrame');
  await new Promise(resolve => {
    frame.onload = async () => {
      const doc = frame.contentDocument;
      applyFrameStyle();
      await doc.fonts.ready;
      await Promise.all([...doc.images].map(img => img.complete ? null : new Promise(r => { img.onload = img.onerror = r; })));
      if (generation !== state.generation) return resolve();
      if (anchor) doc.getElementById(anchor)?.scrollIntoView();
      else if (position) { const el = blocks(doc)[position.block || 0]; if (el) frame.contentWindow.scrollTo(0, el.getBoundingClientRect().top + frame.contentWindow.scrollY + el.getBoundingClientRect().height * (position.fraction || 0)); }
      doc.addEventListener('click', e => { const link = e.target.closest('a[data-chapter]'); if (link) { e.preventDefault(); rememberReturnPoint(); showChapter(Number(link.dataset.chapter), null, link.dataset.anchor).catch(readerError); } });
      doc.addEventListener('keydown', onKey);
      doc.addEventListener('pointerdown', () => closePanelsOutside($('#epubFrame')));
      frame.contentWindow.addEventListener('scroll', () => { scheduleSave(); updateNavigation(); }, { passive: true });
      updateNavigation(); scheduleSave(); resolve();
    };
    frame.srcdoc = `<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'none'; connect-src 'none'; img-src blob:; style-src 'unsafe-inline'; font-src 'self'; form-action 'none'; base-uri 'none'"><style id="readerStyle"></style></head><body>${html}</body></html>`;
  });
}
function readerError(error) { message(`This part of the book could not be displayed: ${error.message}. Choose another chapter or return to Books.`, true); }
async function showPdf() {
  const doc = state.document; if (!doc || state.current?.format !== 'pdf') return;
  const generation = ++state.generation;
  if (renderTask) { renderTask.cancel(); try { await renderTask.promise; } catch {} renderTask = null; }
  try {
    const page = await doc.getPage(state.page); if (generation !== state.generation) return;
    const view = $('#pdfView'), canvas = $('#pdfCanvas');
    const viewport = page.getViewport({ scale: 1 });
    const width = Math.max(240, view.clientWidth - 32) * state.current.prefs.zoom;
    const scale = Math.min(width / viewport.width, 4); const outputScale = Math.min(devicePixelRatio || 1, 2);
    const display = page.getViewport({ scale }); const output = page.getViewport({ scale: scale * outputScale });
    canvas.width = output.width; canvas.height = output.height; canvas.style.width = `${display.width}px`; canvas.style.height = `${display.height}px`; canvas.setAttribute('aria-label', `${state.current.title}, page ${state.page} of ${doc.numPages}`);
    renderTask = page.render({ canvasContext: canvas.getContext('2d'), viewport: output }); await renderTask.promise;
    if (generation !== state.generation) return; renderTask = null; view.scrollTo(0,0); updateNavigation(); scheduleSave();
  } catch (error) { if (error.name !== 'RenderingCancelledException') readerError(error); }
}
function updateNavigation() {
  const doc = state.document; if (!doc) return;
  const pdf = state.current.format === 'pdf';
  if (pdf) { $('#pageNumber').value = state.page; $('#pageNumber').max = doc.numPages; $('#pageTotal').textContent = `of ${doc.numPages}`; $('#progress').textContent = ''; $('#previous').disabled = state.page <= 1; $('#next').disabled = state.page >= doc.numPages; }
  else { const win = $('#epubFrame').contentWindow, height = frameDocument().documentElement.scrollHeight; const max = Math.max(0,height-win.innerHeight); const ratio = max ? win.scrollY/max : 1;
    $('#progress').textContent = `Section ${state.chapter+1} of ${doc.chapters.length} · ${Math.round(clamp(ratio,0,1)*100)}% through section`;
    $('#previous').disabled = state.chapter === 0 && win.scrollY < 2; $('#next').disabled = state.chapter === doc.chapters.length-1 && win.scrollY >= max-2;
  }
}
async function turn(direction) {
  if (!state.document) return;
  if (state.current.format === 'pdf') { const page = clamp(state.page+direction, 1, state.document.numPages); if (page !== state.page) { state.page = page; await showPdf(); } }
  else { const win = $('#epubFrame').contentWindow; const max = frameDocument().documentElement.scrollHeight-win.innerHeight;
    if (direction > 0 && win.scrollY >= max-3 && state.chapter < state.document.chapters.length-1) await showChapter(state.chapter+1);
    else if (direction < 0 && win.scrollY < 3 && state.chapter > 0) { await showChapter(state.chapter-1); const w = $('#epubFrame').contentWindow; w.scrollTo(0, frameDocument().documentElement.scrollHeight); }
    else win.scrollBy(0, direction*win.innerHeight*0.85);
  }
}
$('#previous').onclick = () => turn(-1).catch(readerError); $('#next').onclick = () => turn(1).catch(readerError);
$('#chapters').onchange = e => { rememberReturnPoint(); showChapter(Number(e.target.value)).catch(readerError); };
$('#pageNumber').onchange = e => { if (!state.document) return; const page = Math.floor(clamp(e.target.value,1,state.document.numPages)); if (page !== state.page) rememberReturnPoint(); state.page = page; showPdf(); };
function onKey(e) {
  if (e.key === 'Escape') {
    const panel = document.querySelector(state.current ? '#reader details[open]' : '#library details[open]');
    if (panel) { panel.open = false; panel.querySelector('summary').focus(); e.preventDefault(); }
    return;
  }
  if (!state.current || /INPUT|SELECT|TEXTAREA|BUTTON|SUMMARY/.test(e.target.tagName) || e.altKey || e.ctrlKey || e.metaKey) return;
  const direction = ['ArrowRight','PageDown'].includes(e.key) || (e.key === ' ' && !e.shiftKey) ? 1 : ['ArrowLeft','PageUp'].includes(e.key) || (e.key === ' ' && e.shiftKey) ? -1 : 0;
  if (direction) { e.preventDefault(); turn(direction).catch(readerError); }
}
document.addEventListener('keydown', onKey);
function closePanelsOutside(target) {
  for (const panel of document.querySelectorAll('details[open]')) if (!panel.contains(target)) panel.open = false;
}
document.addEventListener('pointerdown', e => closePanelsOutside(e.target));
function applyFrameStyle() {
  const doc = frameDocument(), prefs = state.current?.prefs; if (!doc?.getElementById('readerStyle') || !prefs) return;
  const color = prefs.theme === 'night' ? ['#000','#e9e4dc'] : prefs.theme === 'day' ? ['#fff','#211b17'] : ['#f3ead8','#302720'];
  const font = prefs.font === 'sans' ? 'system-ui,sans-serif' : prefs.font === 'garamond' ? 'Garamond,serif' : 'Literata,serif';
  doc.getElementById('readerStyle').textContent = `@font-face{font-family:Literata;src:url('${new URL('fonts/literata.ttf',base)}')}@font-face{font-family:Garamond;src:url('${new URL('fonts/garamond.ttf',base)}')}*{box-sizing:border-box}html{background:${color[0]};color:${color[1]};color-scheme:${prefs.theme==='night'?'dark':'light'};overflow-wrap:anywhere}body{margin:0;font:${prefs.size}px/${prefs.leading} ${font}}main{max-width:48rem;margin:auto;padding:28px clamp(20px,5vw,64px) 65vh}p{margin:0 0 1em}h1,h2,h3{line-height:1.25;margin:1.4em 0 .7em}h1{font-size:1.65em}h2{font-size:1.35em}img{max-width:100%;height:auto;max-height:85vh;object-fit:contain}pre{white-space:pre-wrap}table{max-width:100%;border-collapse:collapse}td,th{border:1px solid #888;padding:.3em}blockquote{margin:1em;padding-left:1em;border-left:2px solid #a68a62}a{color:inherit;text-decoration:underline;text-underline-offset:.2em}a[data-chapter]{cursor:pointer}`;
}
function applyAppearance() {
  if (!state.current) return; const p = state.current.prefs;
  $('#reader').dataset.theme = p.theme;
  for (const key of ['theme','font','size','leading','zoom']) $(`#${key}`).value = p[key]; $('#sizeValue').textContent = `${p.size}px`; applyFrameStyle();
}
for (const key of ['theme','font','size','leading','zoom']) $(`#${key}`).addEventListener('input', async e => {
  if (!state.current) return; capturePosition(); const position = { ...state.current.position }; state.current.prefs = safePrefs({ ...state.current.prefs, [key]: e.target.value }); applyAppearance();
  if (state.current.format === 'epub') { await frameDocument().fonts.ready; const el = blocks(frameDocument())[position.block]; if (el) $('#epubFrame').contentWindow.scrollTo(0, el.getBoundingClientRect().top + $('#epubFrame').contentWindow.scrollY + el.getBoundingClientRect().height*position.fraction); updateNavigation(); }
  else if (key === 'zoom') await showPdf();
  scheduleSave();
});
async function closeDocument() { clearTimeout(saving); if (state.current && state.document) { capturePosition(); await persist(state.current); } state.generation++; dismissReturnPoint(); if (renderTask) { renderTask.cancel(); try { await renderTask.promise; } catch {} renderTask = null; } state.document?.release?.(); await state.document?.loadingTask?.destroy?.(); state.document = null; $('#epubFrame').onload = null; $('#epubFrame').srcdoc = ''; }
$('#back').onclick = async () => { await closeDocument(); state.current = null; $('#reader').hidden = true; $('#library').hidden = false; $('#appearance').open = false; document.title = 'Readwings'; drawLibrary(); document.querySelector(`[data-id="${opener}"]`)?.focus(); };
document.addEventListener('visibilitychange', () => { if (document.hidden && state.current) { capturePosition(); persist(state.current); } });
let resizeTimer, resizeAnchor;
window.addEventListener('resize', () => {
  if (!resizing) resizeAnchor = { book: state.current, chapter: state.chapter, position: state.current?.position ? { ...state.current.position } : null };
  resizing = true;
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => {
    resizing = false;
    if (!state.document) return;
    if (state.current.format === 'pdf') showPdf();
    else {
      if (resizeAnchor?.book === state.current && resizeAnchor.chapter === state.chapter && resizeAnchor.position) {
        const el = blocks(frameDocument())[resizeAnchor.position.block];
        if (el) $('#epubFrame').contentWindow.scrollTo(0, el.getBoundingClientRect().top + $('#epubFrame').contentWindow.scrollY + el.getBoundingClientRect().height * resizeAnchor.position.fraction);
      }
      updateNavigation(); scheduleSave();
    }
  }, 180);
});
$('#exportBackup').onclick = () => exportBooks(state.books);
async function exportBooks(books) {
  if (books.reduce((sum, book) => sum + book.blob.size, 0) > 350 * 1024 * 1024) { message('This library is too large for one portable backup. Use each book’s More → Export book backup to download smaller, importable backups.'); return; }
  message('Preparing your backup…'); $('#exportBackup').disabled = true;
  try { const zip = new JSZip(); const manifest = { app: 'readwings-web', version: 1, books: [] };
    for (const book of books) { const path = `books/${book.id}.${book.format}`; manifest.books.push({ path, name: book.name, position: book.position, prefs: book.prefs }); zip.file(path, book.blob.arrayBuffer()); }
    zip.file('readwings.json', JSON.stringify(manifest)); const blob = await zip.generateAsync({ type: 'blob', compression: 'STORE' }); const url = URL.createObjectURL(blob); const a = document.createElement('a'); a.href = url; a.download = `Readwings-${new Date().toISOString().slice(0,10)}.zip`; a.click(); setTimeout(() => URL.revokeObjectURL(url),60000); message('Backup downloaded. It includes your books, reading positions and preferences.');
  } catch (error) { message(`Backup could not be created: ${error.message}. Use each book’s More → Export book backup to try a smaller backup.`); } finally { drawLibrary(); }
}
$('#importBackup').onclick = () => $('#backupFile').click();
$('#backupFile').onchange = async e => {
  const file = e.target.files[0]; e.target.value = ''; if (!file) return; message('Checking backup…');
  try { if (file.size > 400*1024*1024) throw Error('Backup exceeds the 400 MB import limit.'); const zip = await loadZip(await file.arrayBuffer()); const manifest = JSON.parse(await zip.file('readwings.json')?.async('string'));
    if (manifest.app !== 'readwings-web' || manifest.version !== 1 || !Array.isArray(manifest.books) || manifest.books.length > 1000) throw Error('This is not a supported Readwings backup.');
    let added = 0, skipped = 0;
    for (const item of manifest.books) { if (!/^books\/[a-f0-9]{64}\.(epub|pdf)$/.test(item.path) || !zip.file(item.path)) throw Error('A book is missing from this backup.');
      const name = typeof item.name === 'string' && /\.(epub|pdf)$/i.test(item.name) ? item.name : item.path.split('/').pop();
      const book = await makeBook(new File([await zip.file(item.path).async('uint8array')], name));
      if (state.books.some(b => b.id === book.id)) { skipped++; continue; }
      book.prefs = safePrefs(item.prefs); book.position = safePosition(item.position); state.books.push(book); await persist(book); added++;
    } message(`Imported ${added} book${added===1?'':'s'}.${skipped ? ` Kept ${skipped} existing book${skipped===1?'':'s'} and their saved places.` : ''}`);
  } catch (error) { message(`Import stopped: ${error.message} Books already imported are available; existing books are kept. Choose a valid Readwings backup to retry.`); } drawLibrary();
};
try { state.books = await stored('getAll'); } catch { state.volatile = true; $('#storageWarning').hidden = false; $('#storageWarning').textContent = 'Browser storage is unavailable. You can read in this tab, then export a backup before closing it.'; }
drawLibrary();
if ('serviceWorker' in navigator && import.meta.env.PROD) navigator.serviceWorker.register('./sw.js', { scope: './' }).catch(() => {});
