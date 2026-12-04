const DB = 'readwings-web-v1';
let connection;
export async function database() {
  if (!connection) connection = new Promise((resolve, reject) => {
    const request = indexedDB.open(DB, 1);
    request.onupgradeneeded = () => request.result.createObjectStore('books', { keyPath: 'id' });
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
  return connection;
}
export async function stored(action, value) {
  const db = await database();
  return new Promise((resolve, reject) => {
    const tx = db.transaction('books', action === 'getAll' ? 'readonly' : 'readwrite');
    const request = tx.objectStore('books')[action](value);
    tx.oncomplete = () => resolve(request.result);
    tx.onerror = () => reject(tx.error);
    tx.onabort = () => reject(tx.error || new Error('Storage operation was interrupted.'));
  });
}
export const defaultPrefs = { theme: 'paper', font: 'literata', size: 21, leading: 1.65, zoom: 1 };
export function safePrefs(p = {}) {
  return { theme: ['paper','day','night'].includes(p.theme) ? p.theme : 'paper', font: ['literata','garamond','sans'].includes(p.font) ? p.font : 'literata', size: clamp(p.size, 14, 38, 21), leading: clamp(p.leading, 1.2, 2.2, 1.65), zoom: clamp(p.zoom, 0.6, 3, 1) };
}
export function clamp(n, min, max, fallback = min) { return Number.isFinite(Number(n)) ? Math.max(min, Math.min(max, Number(n))) : fallback; }
export function safePosition(p = {}) { return { chapter: Math.floor(clamp(p.chapter, 0, 100000)), block: Math.floor(clamp(p.block, 0, 1000000)), fraction: clamp(p.fraction, 0, 1), page: Math.floor(clamp(p.page, 1, 100000, 1)) }; }
