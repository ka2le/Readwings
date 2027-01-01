import { t } from './preferences.js';
import { progressLabel } from './progress.js';

export function groupedBooks(books,view) {
  const groups=new Map();
  for (const book of books) {
    const group=book.hidden ? t('Hidden books') :
      view==='authors' ? book.author || t('Unknown author') :
      view==='series' ? book.organization?.seriesPath?.map(p=>p.name).join(' › ') || t('No series') :
      book.shelf || t('Other');
    const key=(book.hidden?'hidden:':'group:')+group;
    if (!groups.has(key)) groups.set(key,{name:group,hidden:book.hidden,books:[]});
    groups.get(key).books.push(book);
  }
  for (const group of groups.values()) group.books.sort((a,b)=>
    Number(!!b.pinned)-Number(!!a.pinned) ||
    (view==='series' ? (a.organization?.bookNumber??Infinity)-(b.organization?.bookNumber??Infinity) : 0) ||
    (view==='all' ? b.updated-a.updated : a.title.localeCompare(b.title,undefined,{numeric:true})));
  return [...groups.values()].sort((a,b)=>Number(!!a.hidden)-Number(!!b.hidden)||a.name.localeCompare(b.name,undefined,{numeric:true}));
}

export function duplicateIds(books) {
  const seen=new Map(), ids=new Set();
  for (const book of books) {
    const key=JSON.stringify([book.title.trim().toLowerCase(),book.author.trim().toLowerCase()]);
    if (seen.has(key)) { ids.add(seen.get(key)); ids.add(book.id); }
    else seen.set(key,book.id);
  }
  return ids;
}

const colors=['#c99369','#8bab85','#7bada4','#ceaa56','#cc8575','#b5b69a'];
export function shelfHtml(books,view,escape,compact) {
  const groups=groupedBooks(books,view), duplicates=duplicateIds(books);
  const title=book=>escape(book.title);
  function card(book) {
    const color=colors[parseInt(book.id.slice(0,2),16)%colors.length];
    const label=[book.format.toUpperCase(),progressLabel(book),book.read?t('Finished'):'',book.favourite?'★':'',book.pinned?t('Pinned'):''].filter(Boolean).join(' · ');
    const percent=book.read?100:Math.max(0,Math.min(100,book.progress?.percent||0));
    const series=book.organization?.seriesPath?.map(p=>p.name).join(' › ');
    const number=book.organization?.bookNumber;
    const shelf=view!=='all' ? book.shelf:'';
    const extra=[series ? series+(number!=null?' · '+number:''):null,shelf].filter(Boolean).join(' · ');
    return `<article class="shelf-book" style="--spine:${color};--percent:${percent}%">
      <button class="open-book" data-id="${book.id}" aria-label="${title(book)} · ${escape(book.author||book.name)} · ${escape(label)}">
        <span class="book-cover" aria-hidden="true">${title(book)}</span>
        <span class="book-info">
          <strong>${title(book)}</strong><span>${escape(book.author||book.name)}</span>
          ${extra?'<em>'+escape(extra)+'</em>':''}
          ${duplicates.has(book.id) && book.author?'<span>'+escape(book.name)+'</span>':''}
          <small>${escape(label)}</small><span class="progress-track" aria-hidden="true"></span>
        </span>
        <span class="resume">${t(book.position?'Resume':'Read')} →</span>
      </button>
      <details class="book-actions">
        <summary aria-label="${t('More')} · ${title(book)}">${t('More')}</summary>
        <div class="book-action-menu">
          <label class="toggle"><span>${t('Favourite')}</span><input type="checkbox" role="switch" ${book.favourite?'checked':''}></label>
          <button data-read>${t(book.read?'Mark as unread':'Mark as read')}</button>
          ${book.position?'<button data-reset>'+t('Reset progress')+'</button>':''}
          <button data-copy>${t('Copy title')}</button>
          <button data-pin>${t(book.pinned?'Unpin':'Pin')}</button>
          <button data-move>${t('Move to a shelf')}</button>
          <button data-hide>${t(book.hidden?'Show everywhere':'Hide everywhere')}</button>
          ${book.notes?.length?'<button data-notes>'+t('Notes')+' ('+book.notes.length+')</button>':''}
          <button class="remove-book" data-remove="${book.id}">${t('Remove from browser')}</button>
        </div>
      </details>
    </article>`;
  }
  return groups.map(group=>{
    const heading=groups.length>1 || group.hidden || view!=='all' || group.books[0].shelf;
    const content=group.books.map(card).join('');
    const row=compact || group.books.length<3 ? content : `<div class="bindings">${content}</div>`;
    if (group.hidden) return `<details class="hidden-books"><summary>${escape(group.name)}</summary>${content}</details>`;
    return `<section class="book-group">${heading?'<h2>'+escape(group.name)+'</h2>':''}${row}</section>`;
  }).join('');
}

const $=selector=>document.querySelector(selector);
export function bindShelves(state,open) {
  const books=new Map(state.books.map(book=>[book.id,book]));
  const closeMenu=()=>document.querySelectorAll('.book-actions[open]').forEach(menu=>menu.open=false);
  $('#library').onclick=e=>{ if (!e.target.closest('.book-actions')) closeMenu(); };
  $('#library').onkeydown=e=>{
    if (e.key!=='Escape') return;
    const active=document.querySelector('.book-actions[open]');
    if (active) { closeMenu(); active.querySelector('summary').focus(); }
    if (!$('#moveShelf').hidden) $('#moveShelf button').click();
  };
  for (const binding of document.querySelectorAll('.bindings')) {
    const buttons=[...binding.querySelectorAll('.open-book')];
    const current=buttons.find(b=>b.dataset.id===state.currentShelfBook)??buttons[0];
    current.closest('article').classList.add('selected');
    current.setAttribute('aria-pressed','true');
    if (current.offsetLeft>binding.clientWidth) binding.scrollLeft=current.offsetLeft-binding.offsetLeft;
    function select(button) {
      binding.querySelector('.selected button').setAttribute('aria-pressed','false');
      button.setAttribute('aria-pressed','true');
      binding.querySelector('.selected').classList.remove('selected');
      button.closest('article').classList.add('selected');
      state.currentShelfBook=button.dataset.id;
      button.scrollIntoView({block:'nearest',inline:'center',behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'auto':'smooth'});
    }
    for (const [index,button] of buttons.entries()) {
      button.onkeydown=e=>{
        const next=e.key==='ArrowRight'?buttons[index+1]:e.key==='ArrowLeft'?buttons[index-1]:null;
        if (next) {e.preventDefault(); select(next); next.focus({preventScroll:true});}
      };
      button.onclick=()=>button.closest('article').classList.contains('selected')?open(books.get(button.dataset.id)):select(button);
    }
  }
  for (const button of document.querySelectorAll('.open-book')) {
    if (!button.onclick) button.onclick=()=>open(books.get(button.dataset.id));
  }
}

export function editShelves({menu,book,state,persist,drawLibrary}) {
  const find=s=>menu.querySelector(s), undo=$('#changeUndo');
  const focus=()=>document.querySelector('[data-id="'+book.id+'"]')?.focus({preventScroll:true});
  const change=(fields,label)=>{
    const before=Object.fromEntries(Object.keys(fields).map(key=>[key,book[key]]));
    Object.assign(book,fields); persist(book); drawLibrary();
    undo.hidden=false;
    undo.firstElementChild.textContent=book.title+' · '+label;
    undo.lastElementChild.onclick=()=>{undo.hidden=true; focus();};
    undo.querySelector('button').onclick=()=>{
      undo.hidden=true;
      if (!state.books.includes(book)) return;
      Object.assign(book,before); persist(book); drawLibrary(); focus();
    };
    undo.querySelector('button').focus({preventScroll:true});
  };
  for (const [selector,key] of [['[data-read]','read'],['[data-pin]','pinned'],['[data-hide]','hidden']]) {
    const button=find(selector);
    button.onclick=()=>change({[key]:!book[key]},button.textContent);
  }
  find('input').onchange=()=>change({favourite:!book.favourite},t('Favourite'));
  if (find('[data-reset]')) find('[data-reset]').onclick=()=>change({position:null,progress:null,read:false},t('Reset progress'));
  find('[data-copy]').onclick=async e=>{
    const button=e.currentTarget;
    try { await navigator.clipboard.writeText(book.title); button.textContent=t('Copied'); }
    catch { button.textContent=t('Retry'); }
  };
  find('[data-move]').onclick=()=>{
    menu.open=false;
    const controls=$('#moveShelf'), shelves=$('#shelves');
    controls.hidden=false;
    controls.querySelector('span').textContent=book.title;
    const input=controls.querySelector('input'), cancel=controls.querySelector('button');
    const done=()=>{
      controls.hidden=true; input.value=''; drawLibrary(); focus();
    };
    function move(shelf) {
      if (!shelf && shelf!=='') return;
      controls.hidden=true; input.value='';
      change({shelf},t('Move to a shelf')+' · '+(shelf||t('Other')));
    }
    const targets=new Set(['',...state.books.map(b=>b.shelf||'')]);
    const targetButton=name=>{
      const button=document.createElement('button');
      button.textContent=name||t('Other');
      button.className='move-target';
      button.setAttribute('aria-pressed',String((book.shelf||'')===name));
      button.onclick=()=>move(name);
      return button;
    };
    for (const section of shelves.querySelectorAll('section.book-group')) {
      const first=section.querySelector('[data-id]');
      const member=state.books.find(b=>b.id===first.dataset.id);
      const name=member.shelf||'';
      if (targets.delete(name)) section.replaceChildren(targetButton(name));
      else section.remove();
    }
    shelves.querySelector('.hidden-books')?.remove();
    for (const name of targets) shelves.append(targetButton(name));
    controls.onsubmit=e=>{e.preventDefault(); if(input.value.trim()) move(input.value.trim());};
    controls.onkeydown=e=>{if(e.key==='Escape') done();};
    cancel.onclick=done;
    cancel.focus();
  };
  menu.ontoggle=()=>{
    if (!menu.open) return;
    for (const other of document.querySelectorAll('.book-actions[open]')) if (other!==menu) other.open=false;
    const panel=find('.book-action-menu');
    const rect=menu.getBoundingClientRect();
    panel.style.right=Math.max(8,innerWidth-rect.right)+'px';
    const y=rect.bottom+panel.offsetHeight<=innerHeight-8?rect.bottom:Math.max(8,rect.top-panel.offsetHeight);
    panel.style.top=y+'px';
  };
}
