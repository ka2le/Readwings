import {chromium} from '@playwright/test';
import {mkdir,readFile,writeFile} from 'node:fs/promises';
import {strict as assert} from 'node:assert';
import JSZip from 'jszip';

// Uses only qa.mjs fixtures. Run from web/, after qa.mjs.
const browser=await chromium.launch({channel:'chrome',headless:true});
const phone={width:375,height:760}, desktop={width:1200,height:755};
const p=await browser.newPage({viewport:phone});
const url=process.env.QA_URL || 'http://127.0.0.1:4197/Readwings/';
const errors=[], requests=[];
p.on('pageerror',err=>errors.push(err.message));
p.on('request',req=>requests.push(req.url()));
p.setDefaultTimeout(15000);
const el=s=>p.locator(s);
const shot=name=>p.screenshot({path:'.qa/'+name+'.png'});
const click=s=>el(s).click();
const wheel=async(pdf=false)=>{
  await el(pdf?'#pdfView':'#epubFrame').focus();
  await p.keyboard.press('Enter'); await el('#controls').waitFor();
};
const ready=()=>p.waitForFunction(()=>document.querySelector('#pageTotal').textContent.includes('/') && !document.querySelector('#readerMessage').textContent);
try {
  await p.goto(url);
  await el('#bookFiles').setInputFiles('.qa/orchard.epub'); await ready();
  await p.evaluate(()=>navigator.serviceWorker.ready);
  await p.waitForTimeout(500);
  await wheel();
  const total=(await el('#pageTotal').textContent()).split(' ')[1];
  assert.equal(await el('#wheelProgress').textContent(),'1');
  assert.equal(await el('#wheelTotal').textContent(),'of '+total);
  await shot('page-count');
  await click('#closeControls');
  const first=p.frameLocator('#epubFrame').locator('p').first();
  const selectWord=()=>first.evaluate(e=>{
    const d=e.ownerDocument,r=d.createRange(),offset=e.textContent.indexOf('orchard');
    r.setStart(e.firstChild,offset); r.setEnd(e.firstChild,offset+7);
    d.getSelection().removeAllRanges(); d.getSelection().addRange(r);
  });
  await selectWord(); await el('#defineQuote').waitFor();
  await shot('lookup');
  const requestCount=requests.length;
  await p.context().setOffline(true);
  await click('#defineQuote');
  await el('#definition i').first().waitFor();
  assert.match(await el('#definition').textContent(),/orchard/i);
  assert(!requests.slice(requestCount).some(url=>url.includes('orchard')));
  await shot('dictionary');
  await p.keyboard.press('Escape');
  await el('#definition').waitFor({state:'hidden'});
  await el('#selectionActions').waitFor();
  await p.keyboard.press('Escape');
  await el('#selectionActions').waitFor({state:'hidden'});
  await p.context().setOffline(false);
  if (await p.evaluate(()=>speechSynthesis.getVoices().some(v=>v.localService))) {
    await selectWord(); await click('#sleepQuote');
    const timer=el('#sleepTime input'); await timer.waitFor();
    assert.equal(await timer.inputValue(),'15');
    await timer.fill('20'); await p.keyboard.press('Tab');
    assert.equal(await timer.inputValue(),'20');
    await click('#clearSleep'); assert(await timer.isHidden());
    await click('#stopSpeech');
    await p.waitForTimeout(360);
  }
  await first.evaluate(e=>{
    const d=e.ownerDocument,r=d.createRange();
    r.selectNodeContents(e);d.getSelection().removeAllRanges(); d.getSelection().addRange(r);
  });
  await el('#copyQuote').waitFor(); assert(await el('#searchQuote').isHidden());
  await p.keyboard.press('Escape');
  await wheel(); await click('#back');
  await el('#library').waitFor();
  assert((await el('#shelves').textContent()).includes('Page 1 of '+total));
  await click('.book-actions summary'); await click('[data-move]');
  await el('#moveShelf input').fill('Travel'); await p.keyboard.press('Enter');
  await p.getByRole('heading',{name:'Travel'}).waitFor();
  await click('#changeUndo button:first-of-type');
  assert(await p.getByRole('heading',{name:'Travel'}).isHidden());
  const books=['The coast','An orchard in autumn','Roads of the north'];
  const source=await JSZip.loadAsync(await readFile('.qa/orchard.epub'));
  const opf=await source.file('OEBPS/book.opf').async('string');
  await mkdir('.qa/Travel',{recursive:true});
  for (const [i,title] of books.entries()) {
    source.file('OEBPS/book.opf',opf.replace('The quiet orchard',title));
    await writeFile('.qa/Travel/book-'+i+'.epub',await source.generateAsync({type:'nodebuffer'}));
  }
  await el('#bookFolder').setInputFiles('.qa/Travel');
  await el('.bindings').waitFor();
  await shot('shelves-phone');
  await el('.bindings .open-book').first().focus();
  await p.keyboard.press('ArrowRight');
  const selected=await el('.bindings .selected strong').innerText();
  await p.setViewportSize(desktop); await shot('shelves-desktop');
  assert.equal(await el('.bindings .selected strong').innerText(),selected);
  await click('[data-view=authors]');
  await p.getByRole('heading',{name:'Readwings test'}).waitFor();
  await el('#search').fill('north'); await p.setViewportSize(phone);
  assert.equal(await el('#compactView').inputValue(),'authors');
  assert.equal(await el('.open-book').count(),1);
  await el('#search').fill('');
  await el('#compactView').selectOption('all');
  assert.equal(await el('.open-book').count(),4);
  await el('#bookFiles').setInputFiles('.qa/notes.pdf'); await ready();
  await el('#pdfText span').first().evaluate(e=>{
    const d=e.ownerDocument,r=d.createRange();
    r.setStart(e.firstChild,0); r.setEnd(e.firstChild,7); d.getSelection().addRange(r);
  });
  await click('#defineQuote'); await el('#definition i').first().waitFor();
  assert.match(await el('#definition').textContent(),/orchard/i);
  await p.goBack(); await el('#definition').waitFor({state:'hidden'});
  await p.goBack(); await el('#selectionActions').waitFor({state:'hidden'});
  assert(await el('#reader').isVisible());
  await el('#pdfText span').first().evaluate(e=>{
    const d=e.ownerDocument,r=d.createRange();
    r.setStart(e.firstChild,0); r.setEnd(e.firstChild,7); d.getSelection().addRange(r);
  });
  await p.context().route('https://www.google.com/search?*',route=>route.abort());
  const search=p.context().waitForEvent('request',req=>req.url().startsWith('https://www.google.com/search?'));
  await click('#searchQuote');
  assert.equal(new URL((await search).url()).searchParams.get('q'),'Orchard');
  assert.deepEqual(errors,[]);
  console.log('PASS page totals, offline EPUB and PDF word lookup, Back, long selections, shelf moves, Undo, folder import and responsive author search.');
} catch (error) {
  console.error(errors,await p.locator('body').innerText());
  await shot('parity-error');
  throw error;
} finally { await browser.close(); }
