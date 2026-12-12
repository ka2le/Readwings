import test from 'node:test';
import assert from 'node:assert/strict';
import { cleanNotes, EditHistory } from '../src/notes.js';
import { preferences, millis, t } from '../src/preferences.js';

test('legacy books start empty and backup comments preserve independent anchors, quotes, and drafts',()=>{
  const entry={section:0,offset:10,text:'',quote:'<text>'};
  assert.deepEqual(cleanNotes(),[]);
  assert.deepEqual(cleanNotes([null,entry,{...entry,offset:-1},{...entry,section:1.5},{...entry,text:123},{...entry,unknown:'drop'}]),[entry,entry]);
});
test('comment typing coalesces, replacement undo/redo stays independent, a new branch clears redo',()=>{
  const history=new EditHistory();
  history.record('','a',0);history.record('a','ab',320);history.record('ab','other',350);
  assert.equal(history.apply('undo'),'ab');assert.equal(history.apply('undo'),'');
  assert.equal(history.apply('redo'),'ab');
  history.record('ab','abc',1400);assert.equal(history.redo.length,0);
  assert.equal(history.apply('undo'),'ab');
});
test('edit history retains only the latest 80 changes per comment',()=>{
  const history=new EditHistory();
  for(let i=0;i<83;i++) history.record(String(i),String(i+1),i*1000);
  assert.equal(history.undo.length,80);assert.equal(history.undo[0].before,'3');
});
test('turn durations and interface language follow native values',()=>{
  for(const [speed,expected] of [[0,900],[50,391],[100,170]]) {
    preferences.speed=speed;assert.equal(millis(),expected);
  }
  preferences.language='sv';assert.equal(t('Reading'),'Läsning');
  preferences.language='en';assert.equal(t('Reading'),'Reading');
});
