import './style.css';
import { setupBack } from './navigation.js';
import './reader.css';
import { preferences as prefs, savePreferences, t, decimal, pageTurn, paintRange } from './preferences.js';
import { settingsHtml, setupSettings } from './settings.js';
import { setupNotes, cleanNotes } from './notes.js';
import { setupSpeech } from './speech.js';
import { assignInfo, readInfo } from './collection.js';
import { chapterStart } from './progress.js';
import { shelfHtml, duplicateIds, bindShelves, editShelves } from './shelves.js';
import { paginate } from './pagination.js';
import JSZip from 'jszip';
import * as pdfjs from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { openEpub, loadZip } from './epub.js';
import { stored, safePrefs, safePosition, clamp } from './storage.js';
pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;
const $ = s => document.querySelector(s);
const app = $('#app');
const escape = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const state = { books: [], current: null, document: null, chapter: 0, page: 1, generation: 0, query: '', volatile: false, returnPoint: null };
const base = new URL('.', location.href);
let saving, renderTask, removed, opener, resizing = false, pager, panelOrigin, countGeneration = 0;
const chapterCounts = [];
let wheelPoint = { x: innerWidth / 2, y: innerHeight / 2 }, chapterListKey = '', chapterListCurrent = -1;
const navigationDrafts = { percent: false, page: false };
const icon = (path) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${path}"/></svg>`;
const icons = {
  comment:icon('M3 4h18v13H10l-6 4v-4H3zM7 9h10M7 12h5'),
  copy:icon('M7 7h13v14H7zM3 17V3h13'),
  search:icon('M16 10a6.5 6.5 0 1 1-13 0 6.5 6.5 0 0 1 13 0M14 15l6 6'),
  notes:icon('M5 4h14v11l-5 5H5zM14 20v-5h5M9 9h6M9 12h3'),
  audio:icon('M4 16v-4a8 8 0 1 1 16 0v4M4 13h4v7H6a2 2 0 0 1-2-2zM20 13h-4v7h2a2 2 0 0 0 2-2z'),
  book:icon('M12 6Q7 3 2 5v15q5-2 10 0 5-2 10 0V5q-5-2-10 1v14'),
  shelf:icon('M3 20h18M5 16V4M9 16V7M13 16l2-11M19 16V9'),
  files:icon('M3 6h7l2 2h9v12H3z'),
  checks:icon('M4 6l1 1 2-3M4 12l1 1 2-3M4 18l1 1 2-3M11 6h9M11 12h9M11 18h9'),
  back:icon('M14.5 5.5L8 12l6.5 6.5'), close:icon('M6.5 6.5l11 11M17.5 6.5l-11 11'),
  cog:icon('M6 12a6 6 0 1 0 12 0 6 6 0 1 0-12 0M9.7 12a2.3 2.3 0 1 0 4.6 0 2.3 2.3 0 1 0-4.6 0M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M5.6 18.4l2.1-2.1M16.3 7.7l2.1-2.1'),
  sun:icon('M8 12a4 4 0 1 0 8 0 4 4 0 1 0-8 0M12 3v2M12 19v2M3 12h2M19 12h2M5.5 5.5L7 7M17 17l1.5 1.5M5.5 18.5L7 17M17 7l1.5-1.5'),
  moon:icon('M19.5 14.6A7.8 7.8 0 1 1 9.4 4.5a6.2 6.2 0 0 0 10.1 10.1z'),
  brightness:icon('M4 12a8 8 0 1 0 16 0 8 8 0 1 0-16 0') .replace('</svg>','<path d="M12 4a8 8 0 0 1 0 16z" fill="currentColor" stroke="none"/></svg>'),
  font:icon('M5 18l5-12 5 12M7 14h6M16.5 12.5c.6-1 1.6-1.5 2.7-1.2 1 .3 1.3 1.1 1.3 2.1V18M20.5 15.2c-2.6-.3-4.2.4-4.2 1.6 0 1.6 2.5 1.6 4.2-.2'),
  fit:icon('M4 9V5h4M20 9V5h-4M4 15v4h4M20 15v4h-4'),
  contents:icon('M9 7h10M9 12h10M9 17h7M4 7h1M4 12h1M4 17h1'),
  fullscreen:icon('M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5'),
  exit:icon('M9 4v5H4M20 9h-5V4M15 20v-5h5M4 15h5v5')
};
app.innerHTML = `<input id="bookFolder" type="file" webkitdirectory multiple hidden><input id="bookFiles" type="file" accept=".epub,.pdf" multiple hidden><input id="backupFile" type="file" accept=".zip,.readwings" hidden>
<section id="library"><header class="library-header"><h1>Readwings</h1><nav id="libraryViews" aria-label="Collection" hidden>
<button data-view="all">All books</button><button data-view="series">Series</button><button data-view="authors">Authors</button>
</nav><select id="compactView" aria-label="Collection" hidden><option value="all">All books</option><option value="series">Series</option><option value="authors">Authors</option></select><button id="addBooks" class="primary">Open books</button><button id="libraryTools" class="icon-action" aria-label="Settings">${icons.cog}<span class="tooltip">Settings</span></button></header>
<div id="storageWarning" class="notice" hidden></div><div id="libraryMessage" role="status" class="message"></div>
<div class="search-row"><input id="search" type="search" placeholder="Find a book…" aria-label="Find a book by title or author"></div><button id="allBooks" hidden>All books</button><form id="moveShelf" hidden><span></span><button type="button">Cancel</button><input maxlength="160" placeholder="Shelf name" aria-label="Shelf name"><button type="submit">New shelf</button></form><div id="shelves"></div><div id="changeUndo" role="status" hidden><span></span><button>Undo</button><button>Dismiss</button></div>
<div id="empty"><p class="empty-title">Open your first book</p><p>Choose an unencrypted EPUB or PDF.</p><button id="emptyOpen" class="primary">Open books</button><button id="emptyFolder">Add a folder</button></div></section>
<section id="reader" hidden><div id="returnPoint" class="return-point" hidden><button id="returnToPassage">Return to previous passage</button><button id="dismissReturn" class="icon-action" aria-label="Dismiss reading return point">${icons.close}</button></div>
<div id="readerMessage" role="status" class="message"></div><div id="readingArea"><iframe id="epubFrame" title="Book page. Tap for reading controls. Swipe left for next page, right for previous page." sandbox="allow-same-origin" referrerpolicy="no-referrer" hidden></iframe><div id="pdfView" tabindex="0" aria-label="Book page. Tap for reading controls. Swipe left for next page, right for previous page." hidden><div id="pdfSheet"><canvas id="pdfCanvas" role="img"></canvas><div id="pdfText" class="textLayer"></div></div></div></div>
<div id="selectionActions" hidden>
  <div class="selection-row">${[['speakQuote','Read','audio'],['addNote','Comment','comment'],['copyQuote','Copy','copy']].map(([id,label,i])=>`<button id="${id}"${id==='speakQuote'?' aria-label="Read aloud from here"':''}><span class="wheel-disc">${icons[i]}</span><span>${label}</span></button>`).join('')}</div>
  <div class="selection-row" id="wordActions"><button id="defineQuote"><span class="wheel-disc">${icons.book}</span><span>Define</span></button><button id="searchQuote" aria-label="Search the web"><span class="wheel-disc">${icons.search}</span><span>Search</span></button><button id="sleepQuote" aria-label="Read with a sleep timer"><span class="wheel-disc">${icons.moon}</span><span>Sleep</span></button></div>
</div>
<dialog id="definition" aria-labelledby="selectedWord"><header><strong id="selectedWord"></strong><button class="icon-action" aria-label="Close">${icons.close}</button></header><div role="status"></div><small>WordNet 3.1 · English</small></dialog>
<div id="player" hidden>
  <button id="setSleep">Sleep timer</button>
  <label id="sleepTime" hidden><input type="number" min="1" max="240" inputmode="numeric" aria-label="Sleep timer in minutes"> min</label>
  <button id="clearSleep" hidden>Off</button>
  <button id="pauseSpeech">Pause</button><button id="stopSpeech">Stop</button>
</div>
<div id="commentEditor" hidden></div>
<div id="undoComment" hidden role="status"><span>Comment deleted</span><button id="restoreComment">Undo</button><button id="dismissCommentUndo">Dismiss</button></div>
</section>
<dialog id="controls" aria-label="Reading controls"><div id="wheel">
${[['themeAction','Day','sun',225,0],['brightnessAction','Brightness','brightness',270,1],['fontAction','Font','font',315,2],['audioAction','Read aloud','audio',0,3],['notesAction','Notes','notes',45,4],['settingsAction','Settings','cog',90,5],['contentsAction','Chapters','contents',135,6],['back','Books','back',180,0]].map(([id,label,i,a,c])=>`<button id="${id}" class="wheel-slot" style="--angle:${a}deg;--accent:var(--accent-${c})" aria-label="${label}"><span class="wheel-disc">${icons[i]}</span><span class="wheel-label">${label}</span></button>`).join('')}
<button id="closeControls" aria-label="Close reading controls" aria-describedby="wheelProgress wheelTotal"><strong id="wheelProgress"></strong><span id="wheelTotal"></span></button></div></dialog>
<dialog id="readerPanel" aria-labelledby="panelTitle"><header class="panel-heading"><h2 id="panelTitle"></h2><button id="closePanel" class="icon-action" aria-label="Back to reading controls">${icons.close}</button></header>
<section id="appearance" hidden><div id="epubAppearance"><label class="range-label" for="size">Text size <output id="sizeValue"></output></label><input id="size" aria-label="Text size" type="range" min="12" max="48" step="1"><div id="fontChoices" role="radiogroup" aria-label="Font">${[['sans','Reader default'],['literata','Literata'],['garamond','EB Garamond']].map(([value,label])=>`<label class="font-option" style="font-family:${value==='sans'?'Roboto,system-ui':value==='garamond'?'Garamond':'Literata'}"><span>${label}</span><input type="radio" name="fontChoice" value="${value}"></label>`).join('')}</div><select id="font" hidden><option value="literata">Literata</option><option value="garamond">EB Garamond</option><option value="sans">Reader default</option></select></div><div id="pdfAppearance"><label class="range-label" for="zoom">Page zoom <output id="zoomValue"></output></label><input id="zoom" type="range" min="1" max="4" step="0.05" aria-label="Page zoom"><button id="fitPage">Fit page</button></div></section>
<section id="brightnessPanel" hidden><label class="range-label" for="ink">Text <output id="inkValue"></output></label><input id="ink" type="range" min="0.3" max="1" step="0.01" aria-label="Text brightness"></section>
<section id="contentsPanel" hidden><button id="returnFromContents" class="return-from-contents" hidden>Return to previous passage</button><label class="navigation-field" for="bookPercent"><span class="field-caption">Book position</span><span class="navigation-value"><span id="estimate">≈</span><input id="bookPercent" type="number" min="0" max="100" step="any" inputmode="decimal" aria-label="Book percentage" aria-describedby="percentValidation"> % <button id="goPercent" aria-label="Go to percentage">Go</button></span></label><p id="percentValidation" class="field-validation" role="status"></p><input id="positionSlider" type="range" min="0" max="100" step="0.1" aria-label="Book position slider"><label id="pageLabel" class="navigation-field"><span id="pageCaption" class="field-caption">Page</span><span class="navigation-value"><input id="pageNumber" type="number" min="1" inputmode="numeric" aria-label="Page number" aria-describedby="pageValidation pageStatus"> <span id="pageTotal"></span><button id="goPage" aria-label="Go to page">Go</button></span></label><p id="pageValidation" class="field-validation" role="status"></p><p id="pageStatus" role="status"></p><button id="retryCount" hidden>Retry</button><div id="chapterList"></div><select id="chapters" hidden aria-label="Chapter"></select><div class="navigation" hidden><button id="previous" aria-label="Previous page">←</button><p id="progress"></p><button id="next" aria-label="Next page">→</button></div></section>
<section id="notesPanel" hidden><label class="toggle"><span>Show comments</span><input id="showComments" type="checkbox" role="switch"></label><div id="noteList"></div></section>
${settingsHtml(icons)}</dialog>
<div id="globalMessage" role="status" class="global-message" hidden></div>`;
function message(text, reader = false) { const area=$(reader?'#readerMessage':'#libraryMessage');area.textContent=text;if(reader&&/could not be|could not be opened|Return to Books/.test(text)){const b=document.createElement('button');b.textContent='Back to books';b.onclick=()=>$('#back').click();area.append(b);} }
function fullscreenState() {
  const active=!!document.fullscreenElement, button=$('.fullscreen');
  button.innerHTML=`<span>${t(active?'Exit fullscreen':'Fullscreen')}</span><i aria-hidden="true"></i>`;
  button.setAttribute('aria-checked',String(active));button.disabled=!document.fullscreenEnabled;if(!document.fullscreenEnabled){$('#fullscreenHelp').hidden=false;$('#fullscreenHelp').textContent='Fullscreen is unavailable in this browser. Continue reading in this window.';}
}
document.addEventListener('fullscreenchange', fullscreenState); fullscreenState();
$('.fullscreen').onclick=async()=>{try{if(document.fullscreenElement) await document.exitFullscreen();else if(document.fullscreenEnabled) await document.documentElement.requestFullscreen();else throw Error();$('#fullscreenHelp').hidden=true;}catch{$('#fullscreenHelp').textContent='Fullscreen is unavailable in this browser or was denied. Continue reading in this window.';$('#fullscreenHelp').hidden=false;}fullscreenState();};
const notes = setupNotes({state,persist,jump:jumpToNote,speak:(offset,sleep)=>speech.start(offset,sleep),leaveReader:focusReader});
const speech = setupSpeech({
  ready:()=>!!state.current, openSettings:()=>openPanel('settingsPanel',null,true),
  pageText:readablePage, read:()=>{closePanelsOutside();focusReader();},
  pageOffset:()=>state.current?.format==='epub' ? pager?.offset()||0 : 0,
  mark:(offset,length)=>{
    notes.markSpeech(offset,length);
    if (state.current?.format==='epub' && pager && offset!=null) {
      if (offset<pager.offset() || offset>=pager.endOffset()) { pager.jumpOffset(offset); updateNavigation(); }
      state.spokenOffset=offset;
      scheduleSave();
    } else state.spokenOffset=null;
  },
  advance:async()=>{
    if ($('#next').disabled) return false;
    await turn(1,true);
    return true;
  },
});
const prepareSettings = setupSettings({state,drawLibrary,persist,closePanel,fullScreen:fullscreenState,
  refreshReader:()=>{applyAppearance();updateNavigation();speech.refresh();}});
function focusReader() {
  if (state.current) (state.current.format==='pdf' ? $('#pdfView') : $('#epubFrame')).focus({preventScroll:true});
}
function readablePage(offset) {
  if (!state.document) return '';
  if (state.current.format==='pdf') {
    const text = $('#pdfText').textContent;
    return text.slice(offset??0);
  }
  if (!pager) return '';
  return pager.flow.textContent.slice(offset ?? pager.offset(),pager.endOffset());
}
async function jumpToNote(note) {
  const book=state.current;
  if (book.format==='pdf' ? (note.section<1 || note.section>state.document.numPages) : !state.document.chapters[note.section]) return;
  state.notesFromLibrary=false;
  rememberReturnPoint(); speech.stop(); closePanelsOutside();
  clearTimeout(resizeTimer); resizing=false;
  try {
    if (book.format==='pdf') {state.page=note.section; await showPdf();}
    else await showChapter(note.section,{offset:note.offset});
    focusReader();
  } catch(error) {readerError(error);}
}
function openControls(x=innerWidth/2,y=innerHeight/2) {
  if(!state.document) return;
  notes.clearSelection();
  syncReturnPoint(true);
  wheelPoint = { x, y };
  updateNavigation(); const dialog=$('#controls'),d=Math.min(318,innerWidth-24,innerHeight-24);
  dialog.style.width=dialog.style.height=`${d}px`;dialog.style.left=`${Math.max(12,Math.min(innerWidth-d-12,x-d/2))}px`;dialog.style.top=`${Math.max(12,Math.min(innerHeight-d-12,y-d/2))}px`;
  if(!dialog.open)dialog.showModal();$('#closeControls').focus();
}
function openPanel(kind,origin,audio=false) {
  syncReturnPoint(true);
  notes.clearSelection();
  $('#readerPanel').classList.remove('collection-settings');
  panelOrigin=origin||document.activeElement;$('#controls').close();
  if(kind==='contentsPanel') { navigationDrafts.percent=navigationDrafts.page=false; chapterListCurrent=-1; }
  $('#readerPanel').dataset.panel=kind;
  if (kind!=='notesPanel') $('#undoComment').hidden=true;
  for(const id of ['appearance','brightnessPanel','contentsPanel','settingsPanel','notesPanel']) $(`#${id}`).hidden=id!==kind;
  $('#panelTitle').textContent=['contentsPanel','notesPanel'].includes(kind)?state.current.title:t(kind==='appearance'?(state.current?.format==='pdf'?'Page zoom':'Font'):kind==='brightnessPanel'?'Brightness':'Settings');
  if (kind==='settingsPanel') { prepareSettings(audio); speech.refresh(); }
  if (kind==='notesPanel') notes.showList(chapterCounts);
  $('#closePanel').innerHTML = state.current?icons.close:icons.back;
  $('#closePanel').setAttribute('aria-label',t(kind==='contentsPanel'?'Back to reading':state.current?'Back to reading controls':'Back to books'));
  updateNavigation();if(!$('#readerPanel').open)$('#readerPanel').showModal();$('#closePanel').focus();
  if(kind==='contentsPanel') revealCurrentChapter();
  if (audio) $('#audioGroup').scrollIntoView({block:'nearest'});
  else $('#readerPanel').scrollTop = 0;
}
function closePanel(backToWheel=false){
  if (state.notesFromLibrary) { state.notesFromLibrary=false; $('#back').click(); return; }
  const contents=!$('#contentsPanel').hidden;$('#readerPanel').close();if(state.current&&(!contents||backToWheel))openControls(wheelPoint.x,wheelPoint.y);else if(state.current)(state.current.format==='pdf'?$('#pdfView'):$('#epubFrame')).focus();else panelOrigin?.focus();}
$('#closePanel').onclick=()=>closePanel();$('#closeControls').onclick=()=>$('#controls').close();
for(const id of ['controls','readerPanel']) {const d=$(`#${id}`);d.addEventListener('close',()=>syncReturnPoint());d.addEventListener('click',e=>{if(e.target===d){const r=d.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom){if(id==='readerPanel')closePanel();else d.close();}}});d.addEventListener('cancel',e=>{e.preventDefault();if(id==='readerPanel')closePanel(true);else d.close();});}
$('#notesAction').onclick=()=>openPanel('notesPanel');
$('#fontAction').onclick=()=>openPanel('appearance');$('#brightnessAction').onclick=()=>openPanel('brightnessPanel');$('#contentsAction').onclick=()=>openPanel('contentsPanel');$('#settingsAction').onclick=$('#libraryTools').onclick=()=>openPanel('settingsPanel');
$('#themeAction').onclick=()=>{setPreference('theme',state.current.prefs.theme==='night'?'day':'night');};
for(const radio of document.querySelectorAll('[name=fontChoice]'))radio.onchange=()=>setPreference('font',radio.value);
$('#fitPage').onclick=()=>setPreference('zoom',1);
async function persist(book) {
  try { await stored('put', book); }
  catch { state.volatile = true; $('#storageWarning').hidden = false; $('#storageWarning').textContent = 'Browser storage is unavailable or full. New books and changes remain in this tab only. Export a backup before closing it, or free browser storage and reopen your books.'; message('This book’s latest changes could not be saved. Export a backup before closing this tab.', !!state.current); }
}
function drawLibrary() {
  const compact = !prefs.shelves || !!state.query || !!state.copies;
  $('#shelves').classList.toggle('list',compact);
  $('.library-header h1').hidden=!!state.books.length;
  $('#libraryViews').hidden=$('#compactView').hidden=!state.books.length;
  $('#compactView').value=prefs.view;
  const switchView=view=>{ prefs.view=view; savePreferences(); drawLibrary(); };
  $('#compactView').onchange=e=>switchView(e.target.value);
  for (const button of $('#libraryViews').querySelectorAll('button')) {
    button.setAttribute('aria-pressed',String(button.dataset.view===prefs.view));
    button.onclick=()=>switchView(button.dataset.view);
  }
  const duplicates=duplicateIds(state.books);
  $('#duplicates').hidden=!duplicates.size;
  $('#duplicates').onclick=()=>{state.copies=true; state.favourites=false; drawLibrary(); closePanel();};
  if (!duplicates.size) state.copies=false;
  $('#allBooks').hidden = !state.favourites && !state.copies;
  $('#allBooks').textContent=t(state.copies?'Possible copies':'Favourites')+' ×';
  $('#allBooks').setAttribute('aria-label',t('All books'));
  $('#allBooks').onclick = () => {state.favourites=state.copies=false;drawLibrary();};
  const books = state.books.filter(b => (!state.favourites || b.favourite) &&
    (!state.copies || duplicates.has(b.id)) &&
    [b.title,b.author,b.name,b.shelf,...(b.organization?.genres??[]),...(b.organization?.seriesPath??[]).map(part=>part.name)]
      .join(' ').toLowerCase().includes(state.query.toLowerCase())).sort((a,b) => b.updated - a.updated);
  $('#empty').hidden = state.books.length > 0;
  $('#addBooks').hidden = state.books.length === 0;
  $('.search-row').hidden = state.books.length === 0;
  $('#exportBackup').hidden = state.books.length === 0; $('#exportBackup').disabled = false;
  $('#moveShelf').hidden=true;
  $('#shelves').innerHTML = shelfHtml(books,prefs.view,escape,compact) || (state.books.length ? '<p class="no-results">'+t('No matching books.')+'</p>' : '');
  bindShelves(state,book=>{opener=book.id; openBook(book.id);});
  for (const menu of document.querySelectorAll('.book-actions')) {
    const id = menu.closest('article').querySelector('[data-id]').dataset.id, book = state.books.find(b=>b.id===id);
    editShelves({menu,book,state,persist,drawLibrary});
    const notesButton=menu.querySelector('[data-notes]');
    if (notesButton) notesButton.onclick=async()=>{ opener=id; await openBook(id); if(state.document && state.current===book) {
      state.notesFromLibrary=true; openPanel('notesPanel');
      $('#closePanel').setAttribute('aria-label',t('Back to books'));
    } };
    const button = document.createElement('button'); button.textContent = t('Export book backup');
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
  return { id, format, title: String(title), author: String(author), name: file.name, blob: new Blob([bytes]), prefs: { ...prefs.style }, notes: [], updated: Date.now() };
}
$('#emptyFolder').onclick=$('#addFolder').onclick=()=>$('#bookFolder').click();
for (const el of [$('#emptyFolder'),$('#addFolder')]) el.hidden=!('webkitdirectory' in $('#bookFolder'));
$('#bookFolder').onchange = $('#bookFiles').onchange = async e => {
  const folder=e.target.id==='bookFolder';
  const files = [...e.target.files].filter(f=>!folder || /\.(epub|pdf)$/i.test(f.name));
  e.target.value = '';
  if ($('#readerPanel').open) closePanel();
  if (!files.length) { message(t('No EPUBs or PDFs in this folder.')); return; }
  state.favourites=false;
  $('#addBooks').disabled = $('#emptyOpen').disabled = $('#emptyFolder').disabled = true; let last;
  let skipped=0;
  for (const file of files) { message(`Opening ${file.name}…`); try { const book = await makeBook(file); if (!state.books.some(b => b.id === book.id)) { if (folder) book.shelf=file.webkitRelativePath.split('/').at(-2)?.slice(0,160);
        state.books.push(book); await persist(book); } last = book; message(`${file.name} is ready.${state.volatile ? ' Export a backup before closing.' : ''}`); } catch (error) { message(`${file.name}: ${error.message} Choose another file using Open books.`); last = null; skipped++; } }
  drawLibrary();
  $('#addBooks').disabled = $('#emptyOpen').disabled = $('#emptyFolder').disabled = false;
  if (files.length>1) message(skipped?t('Could not open')+' '+skipped+' · '+t('Books opened')+' '+(files.length-skipped):'');
  if (!folder && files.length === 1 && last) openBook(last.id);
};
async function loadPdf(data) { const task = pdfjs.getDocument({ data, isEvalSupported: false, cMapUrl: new URL('pdf/cmaps/', base).href, cMapPacked: true, standardFontDataUrl: new URL('pdf/standard_fonts/', base).href, wasmUrl: new URL('pdf/wasm/', base).href, useSystemFonts: true }); try { return await task.promise; } catch (error) { await task.destroy(); throw error; } }
async function openBook(id) {
  $('#changeUndo').hidden=true;
  closePanelsOutside(null);
  await closeDocument();
  state.libraryScroll=window.scrollY;
  const generation = ++state.generation;
  state.current = state.books.find(b => b.id === id); const book = state.current; if (!book) return;
  book.notes ??= []; book.prefs = safePrefs(book.prefs); book.updated = Date.now();
  $('#library').hidden = true; $('#reader').hidden = false;
  document.title = `${book.title} · Readwings`;
  $('#epubFrame').hidden = book.format !== 'epub'; $('#pdfView').hidden = book.format !== 'pdf';
  $('#epubAppearance').hidden = book.format !== 'epub'; $('#pdfAppearance').hidden = book.format !== 'pdf';
  $('#fontAction').setAttribute('aria-label',t(book.format==='pdf'?'Zoom':'Font'));$('#fontAction .wheel-label').textContent=t(book.format==='pdf'?'Zoom':'Font');$('#fontAction .wheel-disc').innerHTML=book.format==='pdf'?icons.fit:icons.font;
  chapterCounts.length=0;pager=null;
  $('#previous').disabled = $('#next').disabled = true;
  $('#pageTotal').textContent=''; $('#retryCount').hidden=true;
  message(`Opening ${book.title}…`, true); applyAppearance();
  try {
    const bytes = await book.blob.arrayBuffer();
    const doc = book.format === 'epub' ? await openEpub(bytes) : await loadPdf(bytes);
    if (generation !== state.generation) { doc.release?.(); await doc.loadingTask?.destroy?.(); return; }
    state.document = doc;
    if (book.format === 'epub') {
      $('#chapters').innerHTML = doc.chapters.map((c,i) => `<option value="${i}">${escape(c.label)}</option>`).join('');
      await showChapter(clamp(book.position?.chapter || 0, 0, doc.chapters.length-1), book.position);
      countBookPages(doc);
    } else { state.page = clamp(book.position?.page || 1, 1, doc.numPages); await showPdf(); }
    if (state.current === book && state.document === doc) { try{localStorage.setItem('readwings-web-last-book',book.id);}catch{} message(state.volatile ? 'Changes are only in this tab. Export a backup before closing.' : '', true); (book.format==='pdf'?$('#pdfView'):$('#epubFrame')).focus(); await persist(book); }
  } catch (error) { if (state.current === book) message(`${book.title}: ${error.message} Return to Books and use Open books to choose a supported copy. Your saved place is retained.`, true); }
}
function frameDocument() { return $('#epubFrame').contentDocument; }
function blocks(doc) { return [...doc.querySelectorAll('main p, main h1, main h2, main h3, main h4, main li, main img, main blockquote, main pre')]; }
function capturePosition() {
  if (resizing && state.current?.format!=='pdf') return;
  if (!state.current || !state.document) return;
  if (state.current.format === 'pdf') state.current.position = { page: state.page };
  else if(pager) state.current.position = { chapter:state.chapter, offset:state.spokenOffset??pager.offset(), block:0, fraction:0 };
}
function scheduleSave() { capturePosition(); clearTimeout(saving); saving = setTimeout(() => { if (state.current) persist(state.current); }, 250); }
function rememberReturnPoint() {
  speech.stop();
  if (!state.document || state.returnPoint) return;
  capturePosition();
  if (state.current.position) { state.returnPoint = { ...state.current.position }; syncReturnPoint(); }
}
function syncReturnPoint(controlsOpening=false) {
  const strip=$('#returnPoint'),hidden=!state.returnPoint||controlsOpening||$('#controls').open||$('#readerPanel').open;
  $('#returnFromContents').hidden=!state.returnPoint;
  if(strip.hidden!==hidden) {
    capturePosition();
    strip.hidden=hidden;
    queueReaderResize();
  }
}
function dismissReturnPoint() { state.returnPoint = null; syncReturnPoint(); }
$('#dismissReturn').onclick = () => { dismissReturnPoint(); (state.current?.format === 'pdf' ? $('#pdfView') : $('#epubFrame')).focus(); };
$('#returnToPassage').onclick = $('#returnFromContents').onclick = async () => {
  const origin = state.returnPoint; if (!origin || !state.document) return;
  try {
    dismissReturnPoint();
    $('#readerPanel').close();$('#controls').close();
    // The destination is explicit; a pending return-strip resize must not restore the old page over it.
    clearTimeout(resizeTimer);resizing=false;
    if (state.current.format === 'epub') await showChapter(origin.chapter, origin);
    else { state.page = origin.page; await showPdf(); }
    (state.current.format === 'epub' ? $('#epubFrame') : $('#pdfView')).focus();
  } catch (error) { readerError(error); }
};
async function showChapter(index, position, anchor = '') {
  if (!state.document || state.current.format !== 'epub') return;
  notes.clearSelection();
  const generation = ++state.generation; pager=null; $('#returnToPassage').disabled=true; state.chapter = Number(index); $('#chapters').value = index;
  const html = await state.document.content(index);
  if (generation !== state.generation) return;
  // Replacing a populated frame avoids adding an iframe navigation to browser Back.
  const previous = $('#epubFrame'), frame=previous.cloneNode(false), wasFocused=document.activeElement===previous;
  frame.removeAttribute('srcdoc'); previous.replaceWith(frame);
  await new Promise(resolve => {
    frame.onload = async () => {
      const doc = frame.contentDocument;
      applyFrameStyle();
      await doc.fonts.ready;
      await Promise.all([...doc.images].map(img => img.complete ? null : new Promise(r => { img.onload = img.onerror = r; })));
      if (generation !== state.generation) return resolve();
      pager=paginate(frame,position);chapterCounts[index]=pager.count;$('#returnToPassage').disabled=false;
      if(anchor)pager.jumpAnchor(anchor);
      doc.addEventListener('click', e => { const link=e.target.closest('a[data-chapter]');if(link){e.preventDefault();rememberReturnPoint();showChapter(Number(link.dataset.chapter),null,link.dataset.anchor).catch(readerError);} });
      doc.addEventListener('keydown', onKey);
      notes.attach(doc);
      if (wasFocused && !$('#controls').open && !$('#readerPanel').open) focusReader();
      attachPageInput(doc,()=>doc.getSelection()?.isCollapsed!==false);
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
    const fit=Math.min(view.clientWidth/viewport.width,view.clientHeight/viewport.height);
    const scale = Math.min(fit*state.current.prefs.zoom,4); const outputScale = Math.min(devicePixelRatio || 1, 2);
    const display = page.getViewport({ scale }); const output = page.getViewport({ scale: scale * outputScale });
    canvas.width = output.width; canvas.height = output.height; canvas.style.width = `${display.width}px`; canvas.style.height = `${display.height}px`; canvas.setAttribute('aria-label', `${state.current.title}, page ${state.page} of ${doc.numPages}`);
    $('#pdfText').replaceChildren(); notes.clearSelection();
    renderTask = page.render({ canvasContext: canvas.getContext('2d'), viewport: output }); await renderTask.promise;
    if (generation !== state.generation) return; renderTask = null;
    const text = document.createElement('div'); text.className='textLayer'; text.id='pdfText';
    text.style.setProperty('--total-scale-factor',scale);
    try {
      const layer=new pdfjs.TextLayer({textContentSource:await page.getTextContent(),container:text,viewport:display});
      await layer.render();
      if (generation!==state.generation) return;
      $('#pdfText').replaceWith(text); notes.highlight();
    } catch { /* Image-only and damaged text layers still have a readable canvas. */ }
    if (generation===state.generation) { updateNavigation(); scheduleSave(); }
  } catch (error) { if (error.name !== 'RenderingCancelledException') readerError(error); }
}
function currentFraction(){if(!state.document)return 0;if(state.current.format==='pdf')return state.page/state.document.numPages;const total=chapterCounts.filter(Number.isFinite).length===state.document.chapters.length?chapterCounts.reduce((a,b)=>a+b,0):0;return total?(chapterCounts.slice(0,state.chapter).reduce((a,b)=>a+b,0)+(pager?.page||0)+1)/total:(state.chapter+((pager?.page||0)+1)/(pager?.count||1))/state.document.chapters.length;}
function revealCurrentChapter() {
  const list=$('#chapterList'),current=list.querySelector('[aria-current=location]');
  if(current&&!$('#contentsPanel').hidden) list.scrollTop=current.offsetTop-list.offsetTop;
}
function updateNavigationFields() {
  for(const [key,inputId,buttonId,errorId,current] of [
    ['percent','bookPercent','goPercent','percentValidation',String(Math.round(currentFraction()*1000)/10)],
    ['page','pageNumber','goPage','pageValidation',$('#pageNumber').dataset.current||'']
  ]) {
    const field=$(`#${inputId}`),valid=field.value!==''&&!field.disabled&&field.checkValidity();
    const invalid=field.value!==''&&!field.disabled&&!valid;
    field.setAttribute('aria-invalid',String(invalid));
    $(`#${errorId}`).textContent=invalid?(key==='percent'?'Enter 0–100':`Enter 1–${field.max}`):'';
    $(`#${buttonId}`).hidden=!(valid&&(document.activeElement===field||navigationDrafts[key]&&field.value!==current));
    $(`#${buttonId}`).disabled=!valid;
  }
}
function updateNavigation() {
  if(!state.document)return;const pdf=state.current.format==='pdf',all=pdf||chapterCounts.filter(Number.isFinite).length===state.document.chapters.length;
  const total=pdf?state.document.numPages:all?chapterCounts.reduce((a,b)=>a+b,0):null;
  const page=pdf?state.page:all?chapterCounts.slice(0,state.chapter).reduce((a,b)=>a+b,0)+(pager?.page||0)+1:null;
  $('#pageNumber').dataset.current=page?String(page):'';
  if(!navigationDrafts.page&&document.activeElement!==$('#pageNumber'))$('#pageNumber').value=page||'';
  $('#pageNumber').disabled=$('#goPage').disabled=!total;$('#pageNumber').max=total||1;$('#pageTotal').textContent=total?`/ ${total}`:'';$('#pageStatus').textContent=total?'':`${t('Counting book pages')} · ${chapterCounts.filter(Number.isFinite).length}/${state.document.chapters.length}`;
  $('#pageNumber').setAttribute('aria-label',t(pdf?'Page number':'Book page number'));
  $('#pageCaption').textContent=t(pdf?'Page':'Book page');
  const percent=Math.round(currentFraction()*1000)/10;
  if(!navigationDrafts.percent&&document.activeElement!==$('#bookPercent'))$('#bookPercent').value=percent;
  if(document.activeElement!==$('#positionSlider'))$('#positionSlider').value=navigationDrafts.percent&&$('#bookPercent').value!==''&&$('#bookPercent').checkValidity()?$('#bookPercent').value:percent;
  const book=state.current;
  if (total && page===total && book.progress?.page!==total && book.progress?.page!=null && book.progress.total===total) book.read=true;
  book.progress={page,total,percent};
  $('#estimate').hidden=all;
  $('#wheelProgress').textContent=all?String(page):`≈${Math.floor(percent)}%`;
  $('#wheelTotal').textContent=all?t('of')+' '+total:'';
  $('#wheel').style.setProperty('--progress',`${percent}%`);
  $('#progress').textContent=pdf?`Page ${state.page}`:`${state.chapter+1}/${state.document.chapters.length}`;
  $('#previous').disabled=pdf?state.page<=1:state.chapter===0&&(!pager||pager.page===0);
  $('#next').disabled=pdf?state.page>=state.document.numPages:state.chapter===state.document.chapters.length-1&&pager?.page===pager?.count-1;
  $('#chapterList').hidden=pdf;
  if(!pdf){
    const key=JSON.stringify([state.current.id,state.chapter,chapterCounts]);
    if(key!==chapterListKey){
      const scroll=$('#chapterList').scrollTop;
      $('#chapterList').innerHTML=state.document.chapters.map((c,i)=>{const start=chapterCounts.slice(0,i).reduce((a,b)=>a+b,0),percentage=chapterStart(all?start:i,all?total:state.document.chapters.length);return `<button data-chapter-index="${i}" aria-current="${i===state.chapter?'location':'false'}" aria-label="${escape(c.label)}, page ${all?start+1:'being counted'}" aria-description="Starts at ${percentage}% of book"><span>${escape(c.label)}</span><small class="chapter-page">p.${all?start+1:'…'}</small><small class="chapter-percent">${decimal(percentage)}%</small></button>`;}).join('');
      chapterListKey=key;$('#chapterList').scrollTop=scroll;
      for(const b of $('#chapterList').querySelectorAll('button'))b.onclick=()=>{navigationDrafts.percent=navigationDrafts.page=false;document.activeElement?.blur();rememberReturnPoint();showChapter(Number(b.dataset.chapterIndex)).catch(readerError);};
      if(chapterListCurrent!==state.chapter){chapterListCurrent=state.chapter;revealCurrentChapter();}
    }
  }
  paintRange($('#positionSlider'));
  if (!pdf && pager && state.current.notes?.length) notes.measure(state.chapter,pager);
  notes.references(chapterCounts);
  updateNavigationFields();
  const night=state.current.prefs.theme==='night';
  $('#fontAction').setAttribute('aria-label',t(pdf?'Zoom':'Font'));$('#fontAction .wheel-label').textContent=t(pdf?'Zoom':'Font');document.body.dataset.readingTheme=night?'night':'day';
  $('#themeAction .wheel-disc').innerHTML=night?icons.sun:icons.moon;$('#themeAction .wheel-label').textContent=t(night?'Day':'Night');$('#themeAction').setAttribute('aria-label',t(night?'Day':'Night'));
}
$('#retryCount').onclick=()=>countBookPages(state.document);
async function countBookPages(doc){
  $('#retryCount').hidden=true;
  const generation=++countGeneration,book=state.current;chapterCounts.length=doc.chapters.length;chapterCounts.fill(undefined);if(pager)chapterCounts[state.chapter]=pager.count;
  const frame=document.createElement('iframe');frame.setAttribute('sandbox','allow-same-origin');frame.className='page-counter';frame.setAttribute('aria-hidden','true');frame.tabIndex=-1;document.body.append(frame);
  try { for(let i=0;i<doc.chapters.length;i++) {if(generation!==countGeneration||state.document!==doc)return;const html=await doc.content(i);await new Promise(resolve=>{frame.onload=async()=>{applyFrameStyle(frame);await frame.contentDocument.fonts.ready;await Promise.all([...frame.contentDocument.images].map(img=>img.complete?null:new Promise(r=>{img.onload=img.onerror=r;})));resolve();};frame.style.width=`${$('#epubFrame').clientWidth}px`;frame.style.height=`${$('#epubFrame').clientHeight}px`;frame.srcdoc=`<!doctype html><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'none'; img-src blob:; style-src 'unsafe-inline'; font-src 'self'; connect-src 'none'"><style id="readerStyle"></style>${html}`;});if(generation!==countGeneration||state.current!==book)return;const measured=paginate(frame);chapterCounts[i]=measured.count;notes.measure(i,measured);updateNavigation();} }
  catch {if(state.current===book&&generation===countGeneration) {
    $('#pageStatus').textContent=t('Book page count unavailable. Chapters and percentage remain available.');
    $('#retryCount').hidden=false;
  }}
  finally{frame.remove();}
}
async function turn(direction,aloud=false){
  if(!state.document||!aloud&&($('#controls').open||$('#readerPanel').open||!$('#commentEditor').hidden))return;
  if (!aloud) speech.stop(); else state.spokenOffset=null;
  if ((direction>0?$('#next'):$('#previous')).disabled) return;
  notes.clearSelection();
  return pageTurn(direction, async()=>{
  if(state.current.format==='pdf'){const page=clamp(state.page+direction,1,state.document.numPages);if(page!==state.page){state.page=page;await showPdf();}}
  else if(pager){const page=pager.page+direction;if(page>=pager.count&&state.chapter<state.document.chapters.length-1)await showChapter(state.chapter+1);else if(page<0&&state.chapter>0){await showChapter(state.chapter-1);pager.setPage(pager.count-1);}else pager.setPage(page);updateNavigation();scheduleSave();}
  });
}
function attachPageInput(target,canOpen=()=>true){let touch,lastWheel=0,pinch,mouseTimer,holdTimer;const points=new Map();const distance=()=>{const p=[...points.values()];return Math.hypot(p[0].x-p[1].x,p[0].y-p[1].y);};
  target.addEventListener('wheel',e=>{if(e.ctrlKey||e.metaKey||!state.document||$('#controls').open||$('#readerPanel').open||state.current.format==='pdf'&&state.current.prefs.zoom>1)return;const delta=Math.abs(e.deltaX)>Math.abs(e.deltaY)?e.deltaX:e.deltaY;if(Math.abs(delta)>20){e.preventDefault();if(Date.now()-lastWheel>350){lastWheel=Date.now();turn(delta>0?1:-1).catch(readerError);}}},{passive:false});
  target.addEventListener('pointerdown',e=>{clearTimeout(mouseTimer);touch={x:e.clientX,y:e.clientY,time:Date.now(),pointer:e.pointerId,hadSelection:!canOpen()};if(e.pointerType==='touch'){
    clearTimeout(holdTimer);
    if (!points.size && canOpen()) holdTimer=setTimeout(()=>{
      if(touch && points.size===1 && canOpen()) touch.selecting=notes.selectAt(touch.x,touch.y);
    },480);
    points.set(e.pointerId,{x:e.clientX,y:e.clientY});if(points.size===2&&state.current){pinch={distance:distance(),initial:state.current.format==='pdf'?state.current.prefs.zoom:state.current.prefs.size,scale:1};touch=null;}}});
  target.addEventListener('pointermove',e=>{const before=points.get(e.pointerId);if(!before)return;
    if(touch && Math.hypot(e.clientX-touch.x,e.clientY-touch.y)>8){
      clearTimeout(holdTimer);
      if(touch.selecting){e.preventDefault(); notes.selectAt(e.clientX,e.clientY,true); return;}
    }
    points.set(e.pointerId,{x:e.clientX,y:e.clientY});if(pinch&&points.size>=2){e.preventDefault();pinch.scale=distance()/Math.max(1,pinch.distance);}else if(state.current?.format==='pdf'&&state.current.prefs.zoom>1){target.scrollLeft+=before.x-e.clientX;target.scrollTop+=before.y-e.clientY;e.preventDefault();}},{passive:false});
  target.addEventListener('pointerup',e=>{clearTimeout(holdTimer);points.delete(e.pointerId);if(pinch){const result=pinch.initial*pinch.scale;pinch=null;touch=null;if(state.current)setPreference(state.current.format==='pdf'?'zoom':'size',state.current.format==='pdf'?clamp(result,1,4):Math.round(clamp(result,12,48))).catch(readerError);return;}if(!touch||touch.pointer!==e.pointerId)return;const startX=touch.x,dx=e.clientX-touch.x,dy=e.clientY-touch.y,elapsed=Date.now()-touch.time,held=touch.selecting||touch.hadSelection;touch=null;if(held||!canOpen()||e.target.closest?.('a,button,input,select'))return;
    if (!$('#commentEditor').hidden) {notes.closeEditor(); return;}
    if(e.pointerType==='touch' && startX<innerWidth/3 && Math.abs(dy)>18 && Math.abs(dy)>Math.abs(dx) && state.current && (state.current.format!=='pdf'||state.current.prefs.zoom===1)){
      const distance=-dy/innerHeight, speed=Math.min(1,Math.abs(distance)*1000/Math.max(1,elapsed));
      const ink=clamp(state.current.prefs.ink+distance*(.04+5.96*speed*speed),.3,1);
      setPreference('ink',Math.round(ink*100)/100).catch(readerError);
      return;
    }
    if(Math.abs(dx)>50&&Math.abs(dx)>Math.abs(dy)*1.5){if(state.current?.format!=='pdf'||state.current.prefs.zoom===1)turn(dx<0?1:-1).catch(readerError);}
    else if(Math.abs(dx)<10&&Math.abs(dy)<10&&elapsed<500){if(notes.hit(e.clientX,e.clientY))return;const bounds=target===$('#pdfView')?{left:0,top:0}:$('#epubFrame').getBoundingClientRect();const open=()=>{if(canOpen()&&target.isConnected&&!$('#readerPanel').open)openControls(e.clientX+bounds.left,e.clientY+bounds.top);};
      if(e.pointerType==='mouse')mouseTimer=setTimeout(open,260);else open();}
  });target.addEventListener('pointercancel',()=>{clearTimeout(holdTimer);touch=null;pinch=null;points.clear();});
}
attachPageInput($('#pdfView'),()=>document.getSelection()?.isCollapsed!==false);
$('#previous').onclick=()=>{ $('#readerPanel').close();turn(-1).catch(readerError); };$('#next').onclick=()=>{ $('#readerPanel').close();turn(1).catch(readerError); };
$('#chapters').onchange=e=>{rememberReturnPoint();showChapter(Number(e.target.value)).catch(readerError);};
async function jumpBookPage(value){if(!state.document)return;rememberReturnPoint();if(state.current.format==='pdf'){state.page=Math.floor(clamp(value,1,state.document.numPages));await showPdf();}else{let remaining=Math.max(0,value-1),chapter=0;while(chapter<chapterCounts.length-1&&remaining>=chapterCounts[chapter])remaining-=chapterCounts[chapter++];if(chapter!==state.chapter)await showChapter(chapter);pager.setPage(remaining);updateNavigation();scheduleSave();}}
async function finishNavigation(action) {
  await action();navigationDrafts.percent=navigationDrafts.page=false;
  document.activeElement?.blur();updateNavigation();$('#closePanel').focus({preventScroll:true});
}
$('#goPage').onclick=()=>{if($('#pageNumber').checkValidity()&&$('#pageNumber').value)finishNavigation(()=>jumpBookPage(Number($('#pageNumber').value))).catch(readerError);else $('#pageNumber').reportValidity();};
$('#pageNumber').onkeydown=e=>{if(e.key==='Enter')$('#goPage').click();};
async function jumpPercent(value){if(!state.document)return;rememberReturnPoint();const fraction=clamp(value,0,100)/100;if(state.current.format==='pdf')await jumpBookPage(Math.max(1,Math.ceil(fraction*state.document.numPages)));else if(chapterCounts.filter(Number.isFinite).length===state.document.chapters.length)await jumpBookPage(Math.max(1,Math.ceil(fraction*chapterCounts.reduce((a,b)=>a+b,0))));else{const progress=fraction*state.document.chapters.length,chapter=Math.min(state.document.chapters.length-1,Math.floor(progress));await showChapter(chapter);pager.setPage(Math.floor((progress-chapter)*pager.count));updateNavigation();scheduleSave();}}
$('#goPercent').onclick=()=>{if($('#bookPercent').checkValidity()&&$('#bookPercent').value)finishNavigation(()=>jumpPercent(Number($('#bookPercent').value))).catch(readerError);else $('#bookPercent').reportValidity();};$('#bookPercent').onkeydown=e=>{if(e.key==='Enter')$('#goPercent').click();};
for(const [id,key] of [['bookPercent','percent'],['pageNumber','page']]) {
  const field=$(`#${id}`);field.oninput=()=>{navigationDrafts[key]=true;if(key==='percent'&&field.value!==''&&field.checkValidity())$('#positionSlider').value=field.value;updateNavigationFields();};
  field.onfocus=field.onblur=()=>updateNavigationFields();
}
$('#positionSlider').oninput=e=>{paintRange(e.target);navigationDrafts.percent=true;$('#bookPercent').value=e.target.value;updateNavigationFields();};
$('#positionSlider').onchange=e=>finishNavigation(()=>jumpPercent(e.target.value)).catch(readerError);
function onKey(e){
  if(e.key==='Escape'){if (!$('#definition').open) { notes.closeEditor(); notes.dismiss(); } return;}
  if (!state.current || $('#definition').open || /INPUT|SELECT|TEXTAREA|BUTTON|SUMMARY/.test(e.target.tagName) || e.altKey || e.ctrlKey || e.metaKey) return;
  if (!$('#selectionActions').hidden) {
    if (e.key==='Tab') { e.preventDefault(); $('#selectionActions button:not([hidden])').focus({preventScroll:true}); }
    return;
  }
  if(e.key==='Enter'){e.preventDefault();openControls();return;}
  const direction=['ArrowRight','PageDown'].includes(e.key)||(e.key===' '&&!e.shiftKey)?1:['ArrowLeft','PageUp'].includes(e.key)||(e.key===' '&&e.shiftKey)?-1:0;
  if(direction){e.preventDefault();turn(direction).catch(readerError);}
}
document.addEventListener('keydown',onKey);
function closePanelsOutside(){for(const panel of document.querySelectorAll('details[open]'))panel.open=false;$('#readerPanel').close();$('#controls').close();}
function applyFrameStyle(frame=$('#epubFrame')){
  const doc=frame.contentDocument,prefs=state.current?.prefs;if(!doc?.getElementById('readerStyle')||!prefs)return;
  const paper=prefs.theme==='night'?'#000':prefs.theme==='day'?'#fff':'#f3ead8';
  const ink=prefs.theme==='night'?[242,233,220]:[42,34,28],bg=prefs.theme==='night'?[0,0,0]:prefs.theme==='day'?[255,255,255]:[243,234,216];
  const text=`rgb(${ink.map((v,i)=>Math.round(bg[i]+(v-bg[i])*prefs.ink)).join(',')})`;
  const font=prefs.font==='sans'?'Roboto,"Noto Sans",Arial,sans-serif':prefs.font==='garamond'?'Garamond,serif':'Literata,serif';
  doc.getElementById('readerStyle').textContent=`@font-face{font-family:Roboto;src:url('${new URL('fonts/roboto.ttf',base)}')}@font-face{font-family:Literata;src:url('${new URL('fonts/literata.ttf',base)}')}@font-face{font-family:Garamond;src:url('${new URL('fonts/garamond.ttf',base)}')}*{box-sizing:border-box}html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:${paper};color:${text};color-scheme:${prefs.theme==='night'?'dark':'light'};overflow-wrap:break-word}html{-webkit-text-size-adjust:100%;touch-action:none}body{font:${prefs.size}px/${prefs.leading} ${font};position:relative}main{box-sizing:content-box}main *:not(code):not(pre){font-family:${font};font-size:inherit}p{margin:0 0 1em;line-height:inherit}h1,h2,h3{break-after:avoid}main h1,main h2,main h3{font-size:inherit;font-weight:400}img{max-width:100%;max-height:90vh;object-fit:contain}pre{white-space:pre-wrap;overflow-wrap:anywhere}table{max-width:100%}a{color:inherit;text-decoration:none}a[data-chapter]{cursor:pointer}::highlight(comments){background:#cfaa486b}::highlight(speech){background:#39bcab70;text-decoration:underline #39bcab}`;
}
function applyAppearance(){if(!state.current)return;const p=state.current.prefs;$('#reader').dataset.theme=p.theme;$('#pdfCanvas').style.opacity=p.ink;for(const key of ['theme','font','size','leading','zoom','ink'])$(`#${key}`).value=p[key];$('#sizeValue').textContent=`${p.size} sp`;$('#zoomValue').textContent=`${Math.round(p.zoom*100)}%`;$('#leadingValue').textContent=decimal(p.leading);for(const slider of document.querySelectorAll('input[type=range]'))paintRange(slider);$('#inkValue').textContent=`${Math.round(p.ink*100)}%`;for(const r of document.querySelectorAll('[name=fontChoice]'))r.checked=r.value===p.font;applyFrameStyle();}
async function setPreference(key,value){if(!state.current)return;capturePosition();const position={...state.current.position};state.current.prefs=safePrefs({...state.current.prefs,[key]:value});prefs.style={...state.current.prefs};savePreferences();applyAppearance();if(state.current.format==='epub'&&pager){await frameDocument().fonts.ready;pager=paginate($('#epubFrame'),position);chapterCounts[state.chapter]=pager.count;if(['font','size','leading'].includes(key))countBookPages(state.document);updateNavigation();}else if(key==='zoom')await showPdf();scheduleSave();updateNavigation();}
for(const key of ['theme','font','size','leading','zoom','ink'])$(`#${key}`).addEventListener('input',e=>setPreference(key,e.target.value).catch(readerError));
async function closeDocument() { speech.stop(true); notes.reset(); clearTimeout(saving); ++countGeneration; if (state.current && state.document) { capturePosition(); await persist(state.current); } state.spokenOffset=null; state.generation++; dismissReturnPoint(); if (renderTask) { renderTask.cancel(); try { await renderTask.promise; } catch {} renderTask = null; } state.document?.release?.(); await state.document?.loadingTask?.destroy?.(); state.document = null; const frame=$('#epubFrame'),blank=frame.cloneNode(false);blank.removeAttribute('srcdoc');frame.replaceWith(blank); }
$('#back').onclick = async () => { try{localStorage.removeItem('readwings-web-last-book');}catch{} await closeDocument(); state.current = null; $('#reader').hidden = true; $('#library').hidden = false; $('#controls').close();$('#readerPanel').close(); document.body.dataset.readingTheme=prefs.style.theme==='night'?'night':'day';document.title = 'Readwings'; drawLibrary(); window.scrollTo(0,state.libraryScroll||0);document.querySelector(`[data-id="${opener}"]`)?.focus({preventScroll:true}); };
document.addEventListener('visibilitychange', () => { if (document.hidden && state.current) { capturePosition(); persist(state.current); } });
let resizeTimer, resizeAnchor;
function queueReaderResize() {
  if(!state.document||(state.current?.format==='epub'&&!pager))return;
  if (!resizing) resizeAnchor = { book: state.current, chapter: state.chapter, position: state.current?.position ? { ...state.current.position } : null };
  resizing = true;
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => {
    resizing = false;
    if (!state.document || state.current.format==='epub'&&!pager) return;
    if (state.current.format === 'pdf') showPdf();
    else {
      if(resizeAnchor?.book===state.current&&resizeAnchor.chapter===state.chapter&&resizeAnchor.position) {
        pager=paginate($('#epubFrame'),resizeAnchor.position);chapterCounts[state.chapter]=pager.count;countBookPages(state.document);
      }
      updateNavigation(); scheduleSave();
    }
    notes.reposition();
  }, 180);
}
window.addEventListener('resize',()=>{queueReaderResize();if($('#controls').open)openControls(wheelPoint.x,wheelPoint.y);});
new ResizeObserver(queueReaderResize).observe($('#readingArea'));
$('#exportBackup').onclick = () => { closePanel(); exportBooks(state.books); };
async function exportBooks(books) {
  if (books.reduce((sum, book) => sum + book.blob.size, 0) > 350 * 1024 * 1024) { message('This library is too large for one portable backup. Use each book’s More → Export book backup to download smaller, importable backups.'); return; }
  message('Preparing your backup…'); $('#exportBackup').disabled = true;
  try { const zip = new JSZip(); const manifest = { app: 'readwings-web', version: 1, books: [] };
    for (const book of books) { const path = `books/${book.id}.${book.format}`; manifest.books.push({ path, name: book.name, organization:book.organization, position: book.position, prefs: book.prefs, notes: book.notes, showComments: book.showComments, read: book.read, favourite: book.favourite, progress:book.progress, pinned:book.pinned, hidden:book.hidden, shelf:book.shelf }); zip.file(path, book.blob.arrayBuffer()); }
    zip.file('readwings.json', JSON.stringify(manifest)); const blob = await zip.generateAsync({ type: 'blob', compression: 'STORE' }); const url = URL.createObjectURL(blob); const a = document.createElement('a'); a.href = url; a.download = `Readwings-${new Date().toISOString().slice(0,10)}.zip`; a.click(); setTimeout(() => URL.revokeObjectURL(url),60000); message('Backup downloaded. It includes your books, reading positions and preferences.');
  } catch (error) { message(`Backup could not be created: ${error.message}. Use each book’s More → Export book backup to try a smaller backup.`); } finally { drawLibrary(); }
}
$('#importBackup').onclick = () => $('#backupFile').click();
$('#backupFile').onchange = async e => {
  const file = e.target.files[0]; e.target.value = ''; if (!file) return; closePanel(); message('Checking backup…');
  try { if (file.size > 400*1024*1024) throw Error('Backup exceeds the 400 MB import limit.'); const zip = await loadZip(await file.arrayBuffer()); const manifest = JSON.parse(await zip.file('readwings.json')?.async('string'));
    if (manifest.app !== 'readwings-web' || manifest.version !== 1 || !Array.isArray(manifest.books) || manifest.books.length > 1000) throw Error('This is not a supported Readwings backup.');
    let added = 0, skipped = 0;
    for (const item of manifest.books) { if (!/^books\/[a-f0-9]{64}\.(epub|pdf)$/.test(item.path) || !zip.file(item.path)) throw Error('A book is missing from this backup.');
      const name = typeof item.name === 'string' && /\.(epub|pdf)$/i.test(item.name) ? item.name : item.path.split('/').pop();
      const book = await makeBook(new File([await zip.file(item.path).async('uint8array')], name));
      if (state.books.some(b => b.id === book.id)) { skipped++; continue; }
      if (item.organization) assignInfo(book,readInfo(item.organization));
      book.pinned=item.pinned===true; book.hidden=item.hidden===true;
      if (typeof item.shelf==='string') book.shelf=item.shelf.trim().slice(0,160);
      if (Number.isFinite(item.progress?.percent)) {
        const {page,total,percent}=item.progress;
        book.progress={page:Number.isSafeInteger(page)?page:null,total:Number.isSafeInteger(total)?total:null,percent:clamp(percent,0,100)};
      }
      book.notes=cleanNotes(item.notes); book.showComments=item.showComments!==false; book.read=item.read===true; book.favourite=item.favourite===true; book.prefs = safePrefs(item.prefs); book.position = item.position ? safePosition(item.position) : null; state.books.push(book); await persist(book); added++;
    } message(`Imported ${added} book${added===1?'':'s'}.${skipped ? ` Kept ${skipped} existing book${skipped===1?'':'s'} and their saved places.` : ''}`);
  } catch (error) { message(`Import stopped: ${error.message} Books already imported are available; existing books are kept. Choose a valid Readwings backup to retry.`); } drawLibrary();
};
try { state.books = await stored('getAll'); } catch { state.volatile = true; $('#storageWarning').hidden = false; $('#storageWarning').textContent = 'Browser storage is unavailable. You can read in this tab, then export a backup before closing it.'; }
drawLibrary();
try{const last=localStorage.getItem('readwings-web-last-book');if(state.books.some(b=>b.id===last))await openBook(last);}catch{}
setupBack({backToBooks:()=>$('#back').click(),closeEditor:notes.closeEditor,closePanel,focusReader,dismissSelection:notes.dismiss});
if ('serviceWorker' in navigator && import.meta.env.PROD) navigator.serviceWorker.register('./sw.js', { scope: './' }).catch(() => {});
