import { defineConfig } from 'vite';
import { cpSync, mkdirSync } from 'node:fs';
export default defineConfig({ base: './', plugins: [{ name: 'local-pdf-assets', buildStart() {
  mkdirSync('public/pdf', { recursive: true });
  for (const dir of ['cmaps', 'standard_fonts', 'wasm']) cpSync(`node_modules/pdfjs-dist/${dir}`, `public/pdf/${dir}`, { recursive: true });
} }] });
