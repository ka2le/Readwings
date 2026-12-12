import test from 'node:test';
import assert from 'node:assert/strict';
import {metadata,preview} from '../src/collection.js';

const book={name:'test.pdf',id:'a',title:'Title',author:'Author',notes:['private'],position:{page:3},blob:'secret'};
test('collection exports just the bibliographic fields, keeps original IDs and supports a partial correction',()=>{
  const text=metadata([book]);
  assert(!/private|position|secret|notes/.test(text));
  assert.deepEqual(preview(text,[book]),[]);
  const data=JSON.parse(text);
  data.books=[{id:'a',title:'New title'}];
  const [change]=preview(JSON.stringify(data),[book]);
  assert.equal(change.after.title,'New title');
  assert.deepEqual(change.after.authors,['Author']);
  assert.equal(book.title,'Title');
});

test('reject modified IDs, filenames, extra fields, duplicate entries and invalid series before editing a book',()=>{
  const data=JSON.parse(metadata([book]));
  for(const entry of [{id:'wrong'},{filename:'wrong'},{notes:[]},{title:' '},{authors:['']},{bookNumber:1},{seriesPath:[{name:'Series',number:-1}]},{seriesPath:[{name:'A'},{name:'a'}]}]){
    assert.throws(()=>preview(JSON.stringify({...data,books:[{id:'a',...entry}]}),[book]));
  }
  assert.throws(()=>preview(JSON.stringify({...data,books:[...data.books,...data.books]}),[book]));
});
