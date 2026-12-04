import http from 'node:http';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
const root=path.resolve('dist');
const types={'.html':'text/html','.js':'text/javascript','.mjs':'text/javascript','.css':'text/css','.ttf':'font/ttf','.wasm':'application/wasm','.bcmap':'application/octet-stream'};
http.createServer(async(req,res)=>{try{const pathname=decodeURIComponent(new URL(req.url,'http://localhost').pathname);if(!pathname.startsWith('/Readwings/')){res.writeHead(404);res.end();return;}const target=path.resolve(root,pathname.slice('/Readwings/'.length)||'index.html');if(!target.startsWith(root+path.sep)&&target!==root)throw Error();const bytes=await readFile(target);res.writeHead(200,{'Content-Type':types[path.extname(target)]||'application/octet-stream'});res.end(bytes);}catch{res.writeHead(404);res.end('Not found');}}).listen(4197,'127.0.0.1',()=>console.log('Readwings QA: http://127.0.0.1:4197/Readwings/'));
