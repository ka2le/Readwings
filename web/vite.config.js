import { defineConfig } from 'vite';
import { buildDictionary } from './scripts/dictionary.mjs';
import { cpSync, mkdirSync } from 'node:fs';
export default defineConfig({ base: './', plugins: [{ name: 'local-pdf-assets', buildStart() {
  mkdirSync('public/pdf', { recursive: true });
  buildDictionary();
  for (const dir of ['cmaps', 'standard_fonts', 'wasm']) cpSync(`node_modules/pdfjs-dist/${dir}`, `public/pdf/${dir}`, { recursive: true });
  for (const [source, target] of [['pdfjs-dist/LICENSE','PDFjs-Apache-2.0.txt'],['jszip/LICENSE.markdown','JSZip-LICENSE.txt'],['dompurify/LICENSE','DOMPurify-LICENSE.txt']]) cpSync(`node_modules/${source}`, `public/licenses/${target}`);
} }] });
