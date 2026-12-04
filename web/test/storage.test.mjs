import test from 'node:test';
import assert from 'node:assert/strict';
import { safePrefs, safePosition } from '../src/storage.js';
test('backup preferences reject unknown values and clamp finite ranges',()=>{
  assert.deepEqual(safePrefs({theme:'<script>',font:'remote',size:900,leading:0,zoom:Infinity}),{theme:'night',font:'sans',size:48,leading:1.2,zoom:1,ink:0.87});
});
test('new text anchors survive portable backup validation alongside legacy positions',()=>{
  assert.equal(safePosition({chapter:2,offset:1250}).offset,1250);
  assert.equal(safePosition({offset:Infinity}).offset,undefined);
  assert.deepEqual(safePrefs({theme:'paper',font:'garamond',size:25,leading:1.7,zoom:2}),{theme:'paper',font:'garamond',size:25,leading:1.7,zoom:2,ink:0.87});
});
test('backup positions cannot introduce invalid indexes',()=>{
  assert.deepEqual(safePosition({chapter:-10,block:3.9,page:NaN,fraction:9}),{chapter:0,block:3,page:1,fraction:1});
});
