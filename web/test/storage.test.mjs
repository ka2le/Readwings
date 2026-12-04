import test from 'node:test';
import assert from 'node:assert/strict';
import { safePrefs, safePosition } from '../src/storage.js';
test('backup preferences reject unknown values and clamp finite ranges',()=>{
  assert.deepEqual(safePrefs({theme:'<script>',font:'remote',size:900,leading:0,zoom:Infinity}),{theme:'paper',font:'literata',size:38,leading:1.2,zoom:1});
});
test('backup positions cannot introduce invalid indexes',()=>{
  assert.deepEqual(safePosition({chapter:-10,block:3.9,page:NaN,fraction:9}),{chapter:0,block:3,page:1,fraction:1});
});
