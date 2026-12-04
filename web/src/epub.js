import JSZip from 'jszip';
import DOMPurify from 'dompurify';
export function resolvePath(base, relative) {
  if (!relative || /^(?:[a-z][a-z\d+.-]*:|\/\/|\/)/i.test(relative)) return null;
  let decoded;
  try { decoded = decodeURIComponent(relative.split(/[?#]/)[0]); } catch { return null; }
  const parts = base.split('/').slice(0, -1);
  for (const part of decoded.split('/')) { if (part === '..') { if (!parts.length) return null; parts.pop(); } else if (part && part !== '.') parts.push(part); }
  return parts.join('/');
}
export async function loadZip(data) {
  const zip = await JSZip.loadAsync(data);
  const files = Object.values(zip.files);
  if (files.length > 12000 || files.reduce((n, f) => n + (f._data?.uncompressedSize || 0), 0) > 400 * 1024 * 1024) throw Error('This archive is too large to safely unpack here (400 MB or 12,000 entries).');
  return zip;
}
const parse = text => { const doc = new DOMParser().parseFromString(text, 'application/xml'); if (doc.querySelector('parsererror')) throw Error('The EPUB contains invalid XML.'); return doc; };
const nodes = (doc, name) => [...doc.getElementsByTagNameNS('*', name)];
export async function openEpub(data) {
  const zip = await loadZip(data);
  const read = async path => { const file = zip.file(path); if (!file) throw Error(`Missing EPUB file: ${path}`); return file.async('string'); };
  if (zip.file('META-INF/encryption.xml')) {
    const encryption = parse(await read('META-INF/encryption.xml'));
    if (nodes(encryption, 'EncryptedData').length) throw Error('This EPUB has encrypted content. Choose an unencrypted EPUB.');
  }
  const container = parse(await read('META-INF/container.xml'));
  const root = nodes(container, 'rootfile')[0]?.getAttribute('full-path');
  if (!root || !zip.file(root)) throw Error('This EPUB has no readable package.');
  const opf = parse(await read(root));
  const items = new Map(nodes(opf, 'item').map(n => [n.getAttribute('id'), { path: resolvePath(root, n.getAttribute('href')), type: n.getAttribute('media-type'), properties: n.getAttribute('properties') || '' }]));
  const chapters = nodes(opf, 'itemref').filter(n => n.getAttribute('linear') !== 'no').map(n => items.get(n.getAttribute('idref'))).filter(i => i && /html/.test(i.type));
  if (!chapters.length) throw Error('This EPUB has no readable chapters.');
  if (nodes(opf, 'meta').some(n => n.getAttribute('property') === 'rendition:layout' && n.textContent.trim() === 'pre-paginated')) throw Error('Fixed-layout EPUBs are not supported. Use a reflowable EPUB or PDF.');
  const labels = new Map();
  const nav = [...items.values()].find(i => i.properties.split(/\s/).includes('nav'));
  if (nav && zip.file(nav.path)) {
    const doc = parse(await read(nav.path));
    for (const a of nodes(doc, 'a')) { const path = resolvePath(nav.path, a.getAttribute('href')); if (path && !labels.has(path)) labels.set(path, a.textContent.trim()); }
  } else {
    const ncx = [...items.values()].find(i => /ncx/.test(i.type));
    if (ncx && zip.file(ncx.path)) for (const point of nodes(parse(await read(ncx.path)), 'navPoint')) {
      const path = resolvePath(ncx.path, nodes(point, 'content')[0]?.getAttribute('src'));
      if (path && !labels.has(path)) labels.set(path, nodes(point, 'text')[0]?.textContent.trim());
    }
  }
  const urls = [];
  for (let i = 0; i < chapters.length; i++) chapters[i].label = labels.get(chapters[i].path) || `Section ${i + 1}`;
  return { title: nodes(opf, 'title')[0]?.textContent.trim(), author: nodes(opf, 'creator').map(n => n.textContent.trim()).join(', '), chapters,
    async content(index) {
      const chapter = chapters[index];
      const fragment = DOMPurify.sanitize(await read(chapter.path), { RETURN_DOM_FRAGMENT: true,
        ALLOWED_TAGS: ['p','div','span','section','article','h1','h2','h3','h4','h5','h6','blockquote','em','strong','i','b','u','s','small','sup','sub','br','hr','ul','ol','li','dl','dt','dd','table','thead','tbody','tr','th','td','caption','figure','figcaption','img','a','pre','code','ruby','rt','rp'],
        ALLOWED_ATTR: ['id','href','src','alt','title','lang','dir','colspan','rowspan'], ALLOW_DATA_ATTR: false, FORBID_TAGS: ['script','style','iframe','object','form','input','video','audio','svg','math','link','meta','base'] });
      for (const img of fragment.querySelectorAll('img')) {
        const path = resolvePath(chapter.path, img.getAttribute('src'));
        const item = [...items.values()].find(i => i.path === path && /^image\/(png|jpeg|gif|webp|avif)$/.test(i.type));
        img.removeAttribute('src');
        if (item && zip.file(path)) { const url = URL.createObjectURL(new Blob([await zip.file(path).async('uint8array')], { type: item.type })); urls.push(url); img.src = url; }
        else { img.replaceWith(document.createTextNode(img.alt || '[Image unavailable]')); }
      }
      for (const a of fragment.querySelectorAll('a')) {
        const href = a.getAttribute('href') || '';
        const path = href.startsWith('#') ? chapter.path : resolvePath(chapter.path, href);
        const target = chapters.findIndex(c => c.path === path);
        a.removeAttribute('href');
        if (target >= 0) { a.dataset.chapter = target; try { a.dataset.anchor = decodeURIComponent(href.split('#')[1] || ''); } catch { a.dataset.anchor = ''; } a.href = '#'; }
      }
      const wrapper = document.createElement('main'); wrapper.append(fragment); return wrapper.outerHTML;
    }, release() { urls.forEach(URL.revokeObjectURL); } };
}
