import { t } from './preferences.js';
import { lookupTerm, setupDefinition } from './definition.js';

export function cleanNotes(notes) {
  if (!Array.isArray(notes)) return [];
  return notes.filter(n => n && typeof n.quote === 'string' && n.quote.trim() && typeof n.text === 'string' &&
    [n.section,n.offset].every(v => Number.isSafeInteger(v) && v>=0)).map(({section,offset,quote,text}) => ({section,offset,quote,text}));
}
export class EditHistory {
  undo = [];
  redo = [];
  record(before, after, now = Date.now()) {
    if (before === after) return;
    const last = this.undo.at(-1), typing = Math.abs(before.length-after.length)===1;
    if (typing && last?.typing && last.after === before && !this.redo.length && now-last.time<750) {
      last.after = after; last.time = now;
      if (last.before === after) this.undo.pop();
    } else this.undo.push({before,after,time:now,typing});
    if (this.undo.length>80) this.undo.shift();
    this.redo.length = 0;
  }
  apply(direction) {
    const edit = this[direction].pop(), undo = direction==='undo';
    this[undo?'redo':'undo'].push(edit);
    return undo ? edit.before : edit.after;
  }
}
function rangeAt(root,offset,length) {
  const doc = root.ownerDocument, range = doc.createRange(), walker = doc.createTreeWalker(root,4);
  let i = 0, started = false;
  while (walker.nextNode()) {
    const node = walker.currentNode;
    if (!started && i+node.length>offset) { range.setStart(node,offset-i); started = true; }
    if (started && i+node.length>=offset+length) { range.setEnd(node,offset+length-i); return range; }
    i += node.length;
  }
}
const $ = s => document.querySelector(s);
const element = (tag,label) => {
  const el = document.createElement(tag);
  if (label) el.textContent = t(label);
  return el;
};

export function setupNotes({state,persist,jump,speak,leaveReader}) {
  const history = new WeakMap(), pages = new WeakMap(), buttons = new Map();
  let lastCounts = [], selected, highlighted = [], active, deleted;
  const section = () => state.current.format==='pdf' ? state.page : state.chapter;
  const root = () => state.current?.format==='pdf' ? $('#pdfText') : $('#epubFrame').contentDocument?.querySelector('main');
  const currentNotes = () => state.current.notes.filter(n=>n.section===section());
  const editor = $('#commentEditor'), panel = $('#noteList');
  const define=setupDefinition();
  function clearSelection() {
    selected = null; $('#selectionActions').hidden = true;
  }
  // Some touch browsers suppress native selection in a paginated, non-scrolling frame.
  // Keep the actual DOM selection so handles, keyboard extensions and Copy still work.
  function selectAt(x,y,extend=false) {
    const flow=root();
    if (!flow) return false;
    const doc=flow.ownerDocument, selection=doc.getSelection();
    const caret = doc.caretPositionFromPoint?.(x,y);
    const range = caret ? null : doc.caretRangeFromPoint?.(x,y);
    const node = caret?.offsetNode || range?.startContainer, offset=caret?.offset ?? range?.startOffset;
    if (!node || node.nodeType!==3 || !flow.contains(node) || !selection) return false;
    if (extend && selection.rangeCount) selection.extend(node,offset);
    else {
      const match = [...node.data.matchAll(/[\p{L}\p{M}\p{N}’'-]+/gu)].find(m=>m.index<=offset && offset<=m.index+m[0].length);
      if (!match) return false;
      selection.setBaseAndExtent(node,match.index,node,match.index+match[0].length);
    }
    updateSelection();
    return true;
  }
  function updateSelection() {
    const flow = root();
    if (!flow || !state.document || active || $('#readerPanel').open || $('#controls').open || $('#definition').open) return;
    const selection = flow.ownerDocument.getSelection();
    if (!selection?.rangeCount || selection.isCollapsed) return clearSelection();
    const range = selection.getRangeAt(0), quote = range.toString();
    if (!flow.contains(range.commonAncestorContainer) || !quote.trim()) return clearSelection();
    const before = range.cloneRange();
    before.selectNodeContents(flow); before.setEnd(range.startContainer,range.startOffset);
    selected = {section:section(),offset:before.toString().length,quote,text:''};
    const toolbar = $('#selectionActions'), bounds = range.getBoundingClientRect();
    const frame = state.current.format==='pdf' ? {top:0,left:0} : $('#epubFrame').getBoundingClientRect();
    const short=!!lookupTerm(quote);
    $('#defineQuote').hidden=$('#searchQuote').hidden=!short;
    $('#wordActions').hidden=!short && $('#sleepQuote').hidden;
    $('#copyQuote span:last-child').textContent=t('Copy');
    toolbar.hidden = false;
    const x=frame.left+bounds.left+bounds.width/2;
    const above=bounds.top+frame.top-10, below=bounds.bottom+frame.top+34;
    toolbar.classList.remove('split');
    toolbar.style.maxHeight='';
    const top=toolbar.firstElementChild.offsetHeight, bottom=$('#wordActions').offsetHeight;
    const split=bottom && above>=top+8 && below+bottom<=innerHeight-8;
    toolbar.classList.toggle('split',!!split);
    toolbar.style.left=Math.max(8,Math.min(innerWidth-toolbar.offsetWidth-8,x-toolbar.offsetWidth/2))+'px';
    let y;
    if (split) {
      y=above-top;
      toolbar.style.setProperty('--gap',(below-above)+'px');
    } else {
      const room=Math.max(above,innerHeight-below)-8;
      if (room>=top && room<toolbar.offsetHeight) toolbar.style.maxHeight=room+'px';
      y=room<top ? (innerHeight-toolbar.offsetHeight)/2 : above>=innerHeight-below ? above-toolbar.offsetHeight : below;
    }
    toolbar.style.top=Math.max(8,y)+'px';
  }
  function highlight() {
    const flow = root();
    highlighted = [];
    if (!flow || !state.current) return;
    const win = flow.ownerDocument.defaultView;
    if (state.current.showComments !== false) for (const note of currentNotes()) {
      const range = rangeAt(flow,note.offset,note.quote.length);
      if (range?.toString()===note.quote) highlighted.push({note,range});
    }
    if (win.CSS.highlights) win.CSS.highlights.set('comments',new win.Highlight(...highlighted.map(h=>h.range)));
  }
  function hit(x,y) {
    const entry = highlighted.find(h=>[...h.range.getClientRects()].some(r=>x>=r.left-2&&x<=r.right+2&&y>=r.top-2&&y<=r.bottom+2));
    if (entry) edit(entry.note);
    return !!entry;
  }
  function noteRow(note,direct) {
    const row = element('article');
    const edit = element('div'), quote = element('blockquote'), input = element('textarea');
    quote.textContent = note.quote; input.value = note.text; input.placeholder = t('Your thought…');
    input.rows = 1; input.setAttribute('aria-label',t('Book comment'));
    const autoSize = () => { input.style.height='auto'; input.style.height=Math.min(input.scrollHeight+3,innerHeight*.28)+'px'; };
    if (!history.has(note)) history.set(note,new EditHistory());
    const changes = history.get(note);
    const actions = element('div'); actions.className='comment-actions';
    const refresh = () => {
      for (const button of actions.querySelectorAll('[data-history]')) button.hidden=!changes[button.dataset.history].length;
      autoSize(); persist(state.current);
    };
    for (const direction of ['undo','redo']) {
      const button = element('button',direction==='undo'?'Undo':'Redo');
      button.dataset.history=direction; button.hidden=!changes[direction].length;
      button.onclick = () => {
        input.value = note.text = changes.apply(direction); refresh(); input.focus();
      };
      actions.append(button);
    }
    input.oninput = () => { changes.record(note.text,input.value); note.text=input.value; refresh(); };
    input.onkeydown = e => {
      if ((e.ctrlKey||e.metaKey) && ['z','y'].includes(e.key.toLowerCase())) {
        e.preventDefault();
        const key = e.shiftKey||e.key.toLowerCase()==='y'?'redo':'undo';
        if (changes[key].length) actions.querySelector('[data-history='+key+']').click();
      }
    };
    const del = element('button','Delete comment');
    del.onclick=()=>{
      deleted = note;
      state.current.notes = state.current.notes.filter(n=>n!==note);
      persist(state.current); closeEditor(); highlight(); showList();
      const host = direct ? $('#reader') : $('#notesPanel');
      host.prepend($('#undoComment')); $('#undoComment').hidden = false; $('#restoreComment').focus();
    };
    actions.append(del);
    if (!direct) {
      const page = element('button'); page.className='reference';
      page.setAttribute('aria-label',t('Read this passage'));
      page.onclick=()=>jump(note); row.append(page); buttons.set(note,page);
    } else {
      const close = element('button','Close');
      close.onclick = closeEditor; actions.append(close);
    }
    edit.append(quote,input,actions); row.append(edit);
    requestAnimationFrame(autoSize);
    return row;
  }
  function closeEditor() {
    if (!active) return;
    editor.replaceChildren(); active=null; editor.hidden=true;
    leaveReader();
  }
  function edit(note) {
    clearSelection();
    root()?.ownerDocument.getSelection()?.removeAllRanges();
    active=note; editor.hidden=false; editor.replaceChildren(noteRow(note,true));
    editor.querySelector('textarea').focus({preventScroll:true});
  }
  function references(counts) {
    lastCounts = counts;
    if (!state.current) return;
    const pdf = state.current.format==='pdf';
    const count = pdf ? state.document.numPages : counts.length===state.document.chapters.length && counts.every(Number.isFinite) ? counts.reduce((a,b)=>a+b,0):0;
    for (const [note,button] of buttons) {
      const page = pdf ? note.section : count && pages.has(note) ? counts.slice(0,note.section).reduce((a,b)=>a+b,0)+pages.get(note)+1 : 0;
      button.textContent = page ? (t('Page')+' '+page) : '…';
      if (page && count) {
        const small = element('small'); small.textContent = Math.round(page*100/count)+'%'; button.append(small);
      }
    }
  }
  function measure(index, pager) {
    const flow = pager.flow;
    for (const note of state.current.notes.filter(n=>n.section===index)) {
      const range = rangeAt(flow,note.offset,note.quote.length);
      if (range?.toString()===note.quote) {
        const rect = range.getClientRects()[0];
        if (rect) pages.set(note,Math.floor((rect.left+1)/flow.ownerDocument.defaultView.innerWidth)+pager.page);
      }
    }
  }
  function showList(counts=lastCounts) {
    buttons.clear();
    $('#showComments').checked = state.current.showComments !== false;
    const notes = [...state.current.notes].sort((a,b)=>a.section-b.section||a.offset-b.offset);
    panel.replaceChildren(...notes.map(n=>noteRow(n,false)));
    if (!notes.length) panel.append(element('p','Select text in the book, then choose Comment.'));
    references(counts);
  }
  $('#showComments').onchange = e => { state.current.showComments=e.target.checked; persist(state.current); highlight(); };
  $('#restoreComment').onclick = () => {
    $('#undoComment').hidden=true; state.current.notes.push(deleted); persist(state.current); highlight();
    if ($('#readerPanel').open) showList(); else edit(deleted);
  };
  $('#dismissCommentUndo').onclick = () => $('#undoComment').hidden=true;
  $('#selectionActions').onpointerdown = e=>e.preventDefault();
  $('#addNote').onclick = () => {
    if (!selected) return;
    state.current.notes.push(selected); persist(state.current); highlight(); edit(selected);
  };
  $('#copyQuote').onclick = async () => {
    if (!selected) return;
    try { await navigator.clipboard.writeText(selected.quote); root()?.ownerDocument.getSelection()?.removeAllRanges(); clearSelection(); }
    catch { $('#copyQuote span:last-child').textContent=t('Retry'); }
  };
  $('#defineQuote').onclick=()=>{
    const term=lookupTerm(selected?.quote??'');
    if (term) define(term,$('#selectionActions').getBoundingClientRect().top>innerHeight/2-80);
  };
  $('#searchQuote').onclick=()=>{
    const term=lookupTerm(selected?.quote??'');
    if (term) window.open('https://www.google.com/search?q='+encodeURIComponent(term),'_blank','noopener,noreferrer');
  };
  $('#definition').addEventListener('close',()=>{updateSelection(); $('#defineQuote').focus({preventScroll:true});});
  for (const id of ['speakQuote','sleepQuote']) $('#'+id).onclick=()=>{
    if (selected) speak(selected.offset,id==='sleepQuote');
    root()?.ownerDocument.getSelection()?.removeAllRanges();
    clearSelection();
  };
  document.addEventListener('selectionchange',()=>{ if (state.current?.format==='pdf') updateSelection(); });
  return {selectAt,hit,showList,measure,references,highlight,clearSelection,closeEditor,
    dismiss(){ root()?.ownerDocument.getSelection()?.removeAllRanges(); clearSelection(); },
    reposition(){ if (selected) updateSelection(); },
    markSpeech(offset,length) {
      const flow=root(), win=flow?.ownerDocument.defaultView;
      if (!win?.CSS.highlights) return;
      if (offset==null) { win.CSS.highlights.delete('speech'); return; }
      const range=rangeAt(flow,offset,length);
      if (range) win.CSS.highlights.set('speech',new win.Highlight(range));
    },
    attach(doc) { doc.addEventListener('selectionchange',updateSelection); highlight(); },
    reset() {
      closeEditor(); clearSelection(); highlighted=[]; buttons.clear(); panel.replaceChildren();
      $('#undoComment').hidden=true; deleted=null;
    }
  };
}
