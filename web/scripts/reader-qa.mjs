import { chromium } from '@playwright/test';
import assert from 'node:assert/strict';
import JSZip from 'jszip';
import { readFile } from 'node:fs/promises';

// Run after qa.mjs. Only synthetic EPUB and PDF fixtures are used.
const browser = await chromium.launch({channel:'chrome',headless:true});
const phone={width:390,height:844}, url=process.env.QA_URL || 'http://127.0.0.1:4197/Readwings/';
const errors=[];
const p=await browser.newPage({viewport:phone,deviceScaleFactor:2,hasTouch:true,acceptDownloads:true});
p.setDefaultTimeout(5800);p.setDefaultNavigationTimeout(5800);
p.on('pageerror',e=>{errors.push(e.message);console.error(e.message);});
const el=id=>p.locator(id);
const click=async selector=>{await el(selector).click();};
const wheel=async(pdf=false)=>{
  await el(pdf?'#pdfView':'#epubFrame').focus(); await p.keyboard.press('Enter'); await el('#controls').waitFor();
};
const ready=()=>p.waitForFunction(()=>document.querySelector('#pageTotal').textContent.includes('/') && !document.querySelector('#readerMessage').textContent);
const back=async()=>{await p.goBack();await p.waitForTimeout(150);};
const select=async locator=>{
  const bounds = await locator.evaluate(e=>{
    const d=e.ownerDocument,r=d.createRange(); const start=e.textContent.indexOf('train');
    r.setStart(e.firstChild,Math.max(0,start)); r.setEnd(e.firstChild,Math.max(0,start)+4);
    const b=r.getBoundingClientRect();return {x:b.x+1,y:b.y+b.height/2,end:b.right-1};
  });
  await p.mouse.dblclick((bounds.x+bounds.end)/2,bounds.y);
  await click('#addNote');return bounds;
};
try {
  await p.goto(url);
  await click('#libraryTools');
  await p.waitForTimeout(350);
  await p.screenshot({path:'.qa/settings.png'});
  await el('#turn').selectOption('Instant'); assert(await el('#turnTime').isHidden());
  await el('#turn').selectOption('Side fold'); await el('#speed').fill('65');
  await click('#night'); await el('#defaultInk').fill('77');
  await click('#language summary'); await click('[name=language][value=sv]');
  assert.equal(await el('#panelTitle').innerText(),'Inställningar');
  await p.setViewportSize({width:320,height:480});
  await p.addStyleTag({content:'html{font-size:130%}'});
  await p.screenshot({path:'.qa/swedish.png'});
  assert(await el('#readerPanel').evaluate(e=>e.scrollWidth<=e.clientWidth));
  await click('#wishesGroup>summary');await click('#addWish');await p.keyboard.type('Winter');await p.keyboard.press('Enter');await p.keyboard.type('Autumn');
  await el('.wish summary').last().click();await el('.wish [open] button').first().click();
  assert.equal(await el('.wish input[type=text]').first().inputValue(),'Autumn');
  await el('.wish summary').first().click();await el('.wish [open] button').nth(1).click();await click('#undoWish');
  assert.equal(await el('.wish').count(),2);
  await back();assert(await el('#readerPanel').isHidden());
  await p.reload();await p.setViewportSize(phone);await click('#libraryTools');
  assert.equal(await el('#panelTitle').innerText(),'Inställningar');
  assert.equal(await el('#speed').inputValue(),'65');
  await click('#language summary');await click('[name=language][value=en]');await click('#closePanel');
  const book=await JSZip.loadAsync(await readFile('.qa/orchard.epub'));
  const prose=['The first train for the coast left before sunrise. In the blue light beside the platform, a woman in a yellow coat was folding a map.',
    'At the edge of town, the last of the garden walls slipped away. Beyond them the fields opened out into a wide plain of silver grass.',
    'I watched a heron rise from the shallows. It kept pace with us for a little while, then turned into the wind.',
    'The woman slid the map across the table and rested a finger on a small island. “That’s where the lighthouse used to stand,” she said.',
    'By the time the sea came into view the sun was up, and the glass of the carriage windows was warm to the touch.',
    'We stepped out onto the pier. Between the fishing boats, a little wooden ferry was waiting for the tide to turn.'];
  book.file('OEBPS/one.xhtml','<html><body><h1>The Morning Train</h1>'+Array.from({length:6},()=>prose.map(line=>'<p>'+line+'</p>').join('')).join('')+'</body></html>');
  await el('#bookFiles').setInputFiles({name:'morning.epub',mimeType:'application/epub+zip',buffer:await book.generateAsync({type:'nodebuffer'})});
  await ready();await p.waitForTimeout(480);
  assert.equal(await el('#reader').getAttribute('data-theme'),'day');
  assert.equal(await el('#ink').inputValue(),'0.77');
  await wheel();await click('#themeAction');await click('#brightnessAction');await el('#ink').fill('0.87');await click('#closePanel');
  await click('#fontAction');await el('input[value=garamond]').click();await click('#closePanel');await click('#closeControls');
  await ready();await p.waitForTimeout(340);
  const first=p.frameLocator('#epubFrame').locator('p').first();
  const cdp=await p.context().newCDPSession(p);
  const touch=(type,y)=>cdp.send('Input.dispatchTouchEvent',{type,touchPoints:y?[{id:1,x:80,y}]:[]});
  await touch('touchStart',120);await touch('touchMove',210);await touch('touchEnd');
  assert(Number(await el('#ink').inputValue())<.87);
  await wheel();await click('#brightnessAction');await el('#ink').fill('0.87');await click('#closePanel');await click('#closeControls');
  const box=await first.boundingBox();
  await touch('touchStart',box.y+13);await p.waitForTimeout(720);await touch('touchEnd');
  await el('#addNote').waitFor();
  await first.evaluate(e=>e.ownerDocument.getSelection().removeAllRanges());
  await el('#addNote').waitFor({state:'hidden'});
  const point=await select(first);
  const comment=el('#commentEditor textarea');
  await comment.fill('Check the map again at the end.');
  await click('#commentEditor [data-history=undo]');assert.equal(await comment.inputValue(),'');
  await click('#commentEditor [data-history=redo]');assert.equal(await comment.inputValue(),'Check the map again at the end.');
  await p.screenshot({path:'.qa/comment.png'});
  await back();assert(await comment.isHidden());await wheel();
  await p.waitForTimeout(300);await p.screenshot({path:'.qa/preview.png'});
  if (await p.evaluate(()=>speechSynthesis.getVoices().some(v=>v.localService))) {
    await click('#audioAction');await p.waitForTimeout(900);
    if(await el('#voiceError').isVisible()) {
      assert.match(await el('#voiceError').innerText(),/failed/);
      console.log('Verified local voice failure and retry', await el('#voiceError').innerText());
      assert(await el('#readHere').isVisible());await click('#closePanel');
    } else {
      await p.waitForFunction(()=>speechSynthesis.speaking);
      await click('#pauseSpeech');assert.equal(await el('#pauseSpeech').innerText(),'Resume');
      await click('#pauseSpeech');await p.waitForTimeout(300);
      await click('#stopSpeech');await p.waitForTimeout(380);await wheel();
      console.log('PASS local synthesis, pause/resume and stop.');
    }
  }
  await click('#settingsAction');assert.equal(await el('#turn').inputValue(),'Side fold');
  await click('#markRead');await back();assert(await el('#controls').isVisible());
  await click('#notesAction');assert.equal(await el('#noteList textarea').inputValue(),'Check the map again at the end.');
  assert.match(await el('.reference').innerText(),/Page 1/);
  await click('#showComments');await click('#closePanel');await click('#closeControls');await p.reload();await ready();
  assert.equal(await first.evaluate(e=>e.ownerDocument.defaultView.CSS.highlights.get('comments').size),0);
  await wheel();await click('#notesAction');await click('#showComments');await click('#closePanel');await click('#closeControls');
  await p.mouse.click((point.x+point.end)/2,point.y);
  await click('#commentEditor .comment-actions button:nth-child(3)');await click('#restoreComment');
  assert.equal(await comment.inputValue(),'Check the map again at the end.');
  await p.keyboard.press('Escape');
  await p.setViewportSize({width:1180,height:695});await p.waitForTimeout(400);await wheel();
  await click('#contentsAction');await click('[data-chapter-index="1"]');await p.frameLocator('#epubFrame').locator('#rain').waitFor();await click('#closePanel');
  await click('#dismissReturn');await p.waitForTimeout(350);await wheel();await click('#notesAction');
  await click('.reference');await first.waitFor();await click('#returnToPassage');
  await p.frameLocator('#epubFrame').locator('#rain').waitFor();await p.waitForTimeout(420);
  await wheel();await click('#back');await el('#library').waitFor();
  await el('#bookFiles').setInputFiles('.qa/notes.pdf');await ready();await p.waitForTimeout(500);
  await select(el('#pdfText span').first());await comment.fill('PDF note');
  await p.keyboard.press('Escape');await wheel(true);await click('#notesAction');
  assert.equal(await el('#noteList textarea').inputValue(),'PDF note');
  await click('#closePanel');await click('#back');await el('#library').waitFor();
  await click('#libraryTools');await click('#collectionGroup>summary');await click('#organization summary');
  const jsonFile=p.waitForEvent('download');await click('#saveJson');
  const collection=await jsonFile;
  assert.equal(collection.suggestedFilename(),'readwing-collection.json');
  const details=JSON.parse(await readFile(await collection.path(),'utf8'));
  assert.equal(details.books.length,2);
  assert(!JSON.stringify(details).includes('PDF note'));
  const upload=()=>el('#collectionFile').setInputFiles({name:'changes.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(details))});
  const editedBook=details.books.find(b=>b.filename.endsWith('.epub'));
  editedBook.title='Edited collection';editedBook.genres=['Travel'];
  await upload();await click('#cancelCollection');
  assert(!(await el('#shelves').innerText()).includes(editedBook.title));
  await upload();await click('#applyCollection');await el('#undoCollection').waitFor();
  assert((await el('#shelves').textContent()).includes(editedBook.title));
  await click('#undoCollection');await el('#undoCollection').waitFor({state:'hidden'});
  assert(!(await el('#shelves').textContent()).includes(editedBook.title));
  await upload();await click('#applyCollection');await el('#undoCollection').waitFor();
  await click('#filesGroup>summary');
  const download=p.waitForEvent('download');await click('#exportBackup');
  await (await download).saveAs('.qa/comment-backup.zip');
  const q = await browser.newPage({viewport:phone});await q.goto(url);
  await q.locator('#backupFile').setInputFiles('.qa/comment-backup.zip');
  await q.getByText('Imported 2 books.',{exact:true}).waitFor();
  assert((await q.locator('#shelves').textContent()).includes(editedBook.title));
  const pdf=q.locator('.shelf-book').filter({hasText:'notes.pdf'});await pdf.locator('summary').click();await pdf.locator('[data-notes]').click();
  assert.equal(await q.locator('#noteList textarea').inputValue(),'PDF note');
  await q.locator('#closePanel').click();await q.locator('#library').waitFor();
  assert.deepEqual(errors,[]);
  console.log('PASS settings, language, large text, history, wishes, style inheritance, EPUB and PDF selection, comments, editing, local undo/redo, hiding, reload, passage return and fresh backup restore.');
} catch(error) {
  console.error(await p.evaluate(()=>[location.href,history.state,document.body.innerText.slice(0,800)]));
  await p.screenshot({path:'.qa/error.png',timeout:1500}); throw error;
} finally { await browser.close(); }
