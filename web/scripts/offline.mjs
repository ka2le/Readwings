import { readdir, readFile, writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
async function walk(dir) { const entries = await readdir(dir, { withFileTypes:true }); return (await Promise.all(entries.map(e=>e.isDirectory()?walk(`${dir}/${e.name}`):`${dir}/${e.name}`))).flat(); }
const paths = (await walk('dist')).map(p=>p.slice(5)).filter(p=>p!=='sw.js');
const hash = createHash('sha256'); for(const p of paths) hash.update(await readFile(`dist/${p}`));
const version = hash.digest('hex').slice(0,12);
await writeFile('dist/sw.js', `const CACHE='readwings-web-'+self.registration.scope+'-${version}';const ASSETS=${JSON.stringify(paths)};self.addEventListener('install',event=>event.waitUntil(caches.open(CACHE).then(cache=>cache.addAll(ASSETS.map(p=>new URL(p,self.registration.scope).href)))));self.addEventListener('activate',event=>event.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('readwings-web-'+self.registration.scope+'-')&&k!==CACHE).map(k=>caches.delete(k))))));self.addEventListener('fetch',event=>{const url=new URL(event.request.url);if(event.request.method!=='GET'||url.origin!==self.location.origin||!url.href.startsWith(self.registration.scope))return;event.respondWith(caches.open(CACHE).then(async cache=>(await cache.match(event.request))||fetch(event.request)));});`);
