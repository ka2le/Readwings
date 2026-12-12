import {metadata,preview,applyChanges} from './collection.js';
import {database} from './storage.js';
import {t} from './preferences.js';

export const collectionTools=`
  <div id="organization">
    <details><summary>Export collection</summary>
      <p>JSON includes book details and filenames. Book files, progress and comments stay private.</p>
      <button id="copyJson">Copy JSON</button>
      <button id="saveJson">Save JSON</button>
    </details>
    <input id="collectionFile" type="file" accept=".json,application/json" hidden>
    <button id="chooseCollection">Import organization</button>
    <div id="reviewCollection" hidden>
      <p>Review changes before saving</p>
      <ul></ul>
      <button id="applyCollection">Apply changes</button>
      <button id="cancelCollection">Cancel</button>
    </div>
    <button id="undoCollection" hidden>Undo last organization import</button>
    <p id="collectionStatus" role="status"></p>
  </div>`;

export function setupCollection(state,drawLibrary) {
  const root=document.querySelector('#organization');
  const get=id=>root.querySelector('#'+id);
  const review=get('reviewCollection'), picker=get('collectionFile'), undo=get('undoCollection');
  let pending=[], previous=[], busy=false;
  const status=key=>{get('collectionStatus').textContent=t(key);};
  function clear() {
    review.hidden=true; review.querySelector('ul').replaceChildren(); pending=[]; status('');
  }
  function lock(value) {
    busy=value;
    for(const button of root.querySelectorAll('button'))button.disabled=value;
  }
  get('copyJson').onclick=async()=>{
    try {
      const raw=metadata(state.books);
      if(raw.length>400000) return status('Use Save JSON for this large collection.');
      await navigator.clipboard.writeText(raw);
      status('Collection JSON copied');
    } catch { status('Could not copy. Try Save JSON.'); }
  };
  get('saveJson').onclick=()=>{
    try {
      const blob=new Blob([metadata(state.books)],{type:'application/json'});
      const link=document.createElement('a');
      link.href=URL.createObjectURL(blob);
      link.download='readwing-collection.json';
      setTimeout(()=>URL.revokeObjectURL(link.href),60000);
      link.click(); status('Download requested');
    } catch { status('Could not save. Try again or copy the JSON.'); }
  };
  get('chooseCollection').onclick=()=>picker.click();
  picker.onchange=async()=>{
    const file=picker.files[0]; picker.value='';
    if(!file || busy) return;
    clear(); lock(true);
    try {
      if(file.size>4000000) return status('Choose a JSON file smaller than 4 MB.');
      pending=preview(await file.text(),state.books);
      if(!pending.length)return status('No changes');
      for(const {book,before,after} of pending) {
        const row=document.createElement('li');
        row.textContent=book.name;
        for(const [key,value] of Object.entries(after)) {
          if(JSON.stringify(before[key])===JSON.stringify(value))continue;
          const line=document.createElement('div');
          const describe=v=>Array.isArray(v)?v.map(x=>typeof x==='string'?x:x.name+(x.number==null?'':' '+x.number)).join(', ')||'—':v??'—';
          const label={title:'Title',genres:'Genres',authors:'Authors',seriesPath:'Series',bookNumber:'Book number'}[key];
          line.textContent=t(label)+' · '+describe(before[key])+' → '+describe(value);
          row.append(line);
        }
        review.querySelector('ul').append(row);
      }
      review.hidden=false; review.scrollIntoView({block:'nearest'});
    } catch { clear(); status('Check the file and use IDs and filenames from this library.'); }
    finally { lock(false); }
  };
  get('cancelCollection').onclick=()=>{clear();get('chooseCollection').focus();};
  async function save(changes,isUndo) {
    if(!changes.length || busy)return;
    lock(true);
    try {
      if(state.volatile || !changes.every(a=>state.books.includes(a.book)))throw Error();
      await applyChanges(await database(),changes);
      previous=isUndo?[]:changes.map(({book,before,after})=>({book,before:after,after:before}));
      clear(); undo.hidden=!previous.length;
      drawLibrary();
      status(isUndo?'Previous organization restored':'Collection updated');
    } catch {status('Could not update the library. Reopen it and try again.');}
    finally {lock(false);}
  }
  get('applyCollection').onclick=()=>save(pending,false);
  undo.onclick=()=>save(previous,true);
  return ()=>{
    root.hidden=!state.books.length;
    if(!busy)clear();
    undo.hidden=!previous.length || previous.some(a=>!state.books.includes(a.book));
  };
}
