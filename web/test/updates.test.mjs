import test from 'node:test';
import assert from 'node:assert/strict';
import { chapterStart, progressLabel } from '../src/progress.js';
import { senses, lookupTerm } from '../src/definition.js';
import { groupedBooks, duplicateIds, shelfHtml } from '../src/shelves.js';

test('a chapter percentage navigates to its first page, including long works',()=>{
  for (const total of [1,3,179,1567,15381,98000]) {
    for(let i=0;i<total;i+=17) {
      assert.equal(Math.max(1,Math.ceil(chapterStart(i,total)/100*total)),i+1);
    }
  }
});
test('page totals stand apart from estimates and old saved positions',()=>{
  const book={format:'epub',position:{chapter:3},progress:{page:5,total:20,percent:25}};
  assert.equal(progressLabel(book),'Page 5 of 20');
  book.progress.page=null;
  assert.equal(progressLabel(book),'≈25%');
  delete book.progress;
  assert.equal(progressLabel(book),'Section 4');
});
test('short selections share normalized text and support inflections without inherited keys',()=>{
  assert.equal(lookupTerm(' \n  cold\t   rain '),'cold rain');
  assert.equal(lookupTerm('x'.repeat(161)),'');
  const data={entries:{rain:[0],stop:[1]},values:[['noun','drops'],['verb','halt']]};
  assert.equal(senses(data,'“Rains.”')[0][1],'drops');
  assert.equal(senses(data,'stopped')[0][1],'halt');
  assert.deepEqual(senses(data,'constructor'),[]);
});
test('shelves group, keep editions separate, and order volumes by number',()=>{
  const item=(id,number)=>({id,format:'epub',title:'The orchard',author:'A',name:id,
    organization:{seriesPath:[{name:'Orchard'}],bookNumber:number}});
  const books=[item('ab',5),item('cd',2),{...item('ef',1),hidden:true}];
  const grouped=groupedBooks(books,'series');
  assert.deepEqual(grouped.map(g=>g.name),['Orchard','Hidden books']);
  assert.deepEqual(grouped[0].books.map(b=>b.id),['cd','ab']);
  assert.equal(duplicateIds(books).size,3);
  assert.match(shelfHtml(books,'series',String,false),/Page|Not started/);
});
