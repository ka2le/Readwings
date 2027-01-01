import { readFileSync, writeFileSync } from 'node:fs';
import { gzipSync } from 'node:zlib';

// Index entries list senses in frequency order. Keep glosses once, even for synonyms.
// The complete dictionary is a single static resource, so lookups never disclose terms.
export function buildDictionary() {
  const values = [], entries = new Map();
  const read = file => readFileSync('node_modules/wordnet-db/dict/'+file, 'utf8').split(/\r?\n/);
  let license;
  for (const type of ['noun', 'verb', 'adj', 'adv']) {
    const data = read('data.'+type);
    license ??= data.filter(line=>line.startsWith(' ')).map(line=>line.replace(/^\s*\d+ /,'').trimEnd()).join('\n');
    const offsets = new Map();
    for (const line of data) {
      if (!/^\d/.test(line)) continue;
      offsets.set(line.slice(0,8),values.length);
      values.push([type,line.slice(line.indexOf('|')+1).split(/;\s*"/)[0].trim()]);
    }
    for (const line of read('index.'+type)) {
      if (!line || line.startsWith(' ')) continue;
      const fields=line.trim().split(/\s+/), word=fields[0].replaceAll('_',' ');
      const group=entries.get(word) ?? [];
      for (const offset of fields.slice(-Number(fields[2]),undefined).slice(0,3)) {
        const id=offsets.get(offset);
        if (id===undefined) throw new Error('Missing WordNet gloss '+offset);
        group.push(id);
      }
      entries.set(word,group);
    }
  }
  writeFileSync('public/licenses/WordNet-3.1.txt',license+'\n');
  const bytes=JSON.stringify({license,values,entries:Object.fromEntries(entries)});
  writeFileSync('public/wordnet.dat',gzipSync(bytes));
}
