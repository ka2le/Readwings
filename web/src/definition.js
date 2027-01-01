import { t } from './preferences.js';

export function lookupTerm(quote) {
  const term=quote.trim().replace(/\s+/g,' ');
  return term.length<=160 ? term : '';
}

export function senses({entries,values}, term) {
  const key=term.toLowerCase().replaceAll('’',"'").replace(/^[^\p{L}\d]+|[^\p{L}\d]+$/gu,'');
  const variants=[key];
  for (const [pattern,replacement] of [[/'s$/,''],[/ies$/,'y'],[/s$/,''],[/es$/,''],[/ied$/,'y'],
    [/(ed|ing)$/,''],[/(ed|ing)$/,'e'],[/(.)\1(ed|ing)$/,'$1']]) {
    if (pattern.test(key)) variants.push(key.replace(pattern,replacement));
  }
  const found=variants.find(k=>Object.hasOwn(entries,k));
  return found ? entries[found].map(id=>values[id]) : [];
}

let dictionary;
async function load() {
  // The first page may go offline after installation but before the worker controls it.
  const cached=await globalThis.caches?.match('./wordnet.dat').catch(()=>undefined);
  const response=cached ?? await fetch('./wordnet.dat');
  if (!response.ok) throw Error(response.statusText);
  const bytes=response.body.pipeThrough(new DecompressionStream('gzip'));
  return new Response(bytes).json();
}

export function setupDefinition() {
  const panel=document.querySelector('#definition');
  const title=panel.querySelector('strong'), body=panel.querySelector('div');
  const result=text=>{ const p=document.createElement('p'); p.textContent=text; body.append(p); };
  let version=0;
  panel.querySelector('button').onclick=()=>panel.close();
  panel.addEventListener('close',()=>version++);
  panel.addEventListener('click',e=>{
    if (e.target!==panel) return;
    const rect=panel.getBoundingClientRect();
    if (e.clientX<rect.left||e.clientX>rect.right||e.clientY<rect.top||e.clientY>rect.bottom) panel.close();
  });
  async function show(term,lowerHalf) {
    const request=++version;
    title.textContent=term;
    body.replaceChildren();
    result(t('Looking up…'));
    panel.classList.toggle('above',lowerHalf);
    if (!panel.open) panel.showModal();
    panel.scrollTop=0;
    try {
      dictionary??=load().catch(error=>{ dictionary=null; throw error; });
      const definitions=senses(await dictionary,term);
      if (request!==version) return;
      body.replaceChildren();
      if (!definitions.length) result(t('No entry in the English dictionary. Try a shorter phrase or use Search.'));
      for (const [part,gloss] of definitions) {
        const row=document.createElement('p'), kind=document.createElement('i');
        kind.textContent=t(part);
        row.append(kind,' ',gloss); body.append(row);
      }
    } catch {
      if (request!==version) return;
      body.replaceChildren();
      result(t('The English dictionary could not load. Reconnect and retry.'));
      const retry=document.createElement('button');
      retry.textContent=t('Retry'); retry.onclick=()=>show(term,lowerHalf); body.append(retry);
    }
  }
  return show;
}
