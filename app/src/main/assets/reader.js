(function () {
  'use strict';
  if (window.leaf) return;
  const css = document.createElement('style');
  css.textContent = `
    html, body { margin:0!important; padding:0!important; width:100%!important; height:100%!important;
      overflow:hidden!important; min-width:0!important; max-width:none!important; }
    html { -webkit-text-size-adjust:100%; }
    body { position:relative!important; }
    #leaf-flow { position:absolute!important; left:16px!important; top:16px!important;
      margin:0!important; padding:0!important; border:0!important; box-sizing:content-box!important;
      column-fill:auto!important; column-gap:32px!important; overflow:visible!important;
      line-height:1.55!important; text-align:start; overflow-wrap:break-word; }
    #leaf-flow p { line-height:inherit!important; }
    #leaf-flow img, #leaf-flow svg { max-width:100%!important; max-height:90vh!important; object-fit:contain; }
    #leaf-flow table { max-width:100%!important; }
    #leaf-flow pre { white-space:pre-wrap!important; overflow-wrap:anywhere; }
    #leaf-flow h1, #leaf-flow h2, #leaf-flow h3 { break-after:avoid; }
    #leaf-flow * { color:inherit!important; background-color:transparent!important; }
    #leaf-flow a { color:inherit!important; text-decoration:none!important; }
    #leaf-flow, #leaf-flow * { -webkit-user-select:none; }
  `;
  document.head.appendChild(css);
  const font = document.createElement('style'); document.head.appendChild(font);
  const flow = document.createElement('main'); flow.id = 'leaf-flow';
  [...document.body.childNodes].forEach(n => flow.appendChild(n));
  document.body.appendChild(flow);
  let page = 0, pages = 1, width = 1, height = 1, busy = false;
  function textNodes() {
    const result = [], walker = document.createTreeWalker(flow, NodeFilter.SHOW_TEXT, {
      acceptNode: n => /^(SCRIPT|STYLE|NOSCRIPT)$/.test(n.parentElement?.tagName) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT
    });
    while (walker.nextNode()) result.push(walker.currentNode);
    return result;
  }
  function rectAt(node, offset) {
    const r = document.createRange(); r.setStart(node, offset); r.setEnd(node, Math.min(node.length, offset + 1));
    return r.getBoundingClientRect();
  }
  function anchor() {
    let total = 0;
    for (const node of textNodes()) {
      const range = document.createRange(); range.selectNodeContents(node);
      const rects = [...range.getClientRects()];
      if (rects.some(r => r.right > 16 && r.left < width - 16 && r.bottom > 16 && r.top < height - 16)) {
        let lo = 0, hi = node.length;
        while (lo < hi) {
          const mid = (lo + hi) >> 1, rect = rectAt(node, mid);
          if (rect.right <= 16 || rect.bottom <= 16) lo = mid + 1; else hi = mid;
        }
        return total + lo;
      }
      total += node.length;
    }
    return total;
  }
  function pageAt(offset) {
    let total = 0;
    flow.style.transform = 'none';
    for (const node of textNodes()) {
      if (total + node.length > offset) {
        const rect = rectAt(node, Math.max(0, offset - total));
        return Math.floor(Math.max(0, rect.left - 16) / width);
      }
      total += node.length;
    }
    return 0;
  }
  function report() {
    window.LeafBridge.position(JSON.stringify({ offset:anchor(), page, pages }));
  }
  function show(value) {
    page = Math.max(0, Math.min(pages - 1, value));
    flow.style.transform = 'translateX(' + (-page * width) + 'px)';
    requestAnimationFrame(() => { report(); window.LeafBridge.ready(); });
  }
  async function layout(settings, offset, last) {
    busy = true;
    width = window.innerWidth; height = window.innerHeight;
    flow.style.width = (width - 32) + 'px';
    flow.style.height = (height - 32) + 'px';
    flow.style.columnWidth = (width - 32) + 'px';
    flow.style.setProperty('font-size', settings.size + 'px', 'important');
    document.body.style.setProperty('background', settings.dark ? '#000' : '#fff', 'important');
    const ink = Math.round(settings.dark ? settings.ink * 255 : (1 - settings.ink) * 255);
    document.body.style.setProperty('color', 'rgb('+ink+','+ink+','+ink+')', 'important');
    font.textContent = (settings.publisher ? '' : '#leaf-flow, #leaf-flow *:not(code):not(pre) { font-family:Roboto,"Noto Sans",sans-serif!important; }') +
      '#leaf-flow *:not(code):not(pre) {font-size:inherit!important} #leaf-flow h1 {font-size:1.65em!important} #leaf-flow h2 {font-size:1.35em!important} #leaf-flow h3 {font-size:1.15em!important}';
    flow.style.transform = 'none';
    await document.fonts.ready;
    await Promise.all([...flow.querySelectorAll('img')].filter(i => !i.complete).map(i => new Promise(resolve => {
      i.addEventListener('load', resolve, {once:true}); i.addEventListener('error', resolve, {once:true}); setTimeout(resolve, 1500);
    })));
    requestAnimationFrame(() => {
      pages = Math.max(1, Math.ceil((flow.scrollWidth + 32 - 1) / width));
      show(last ? pages - 1 : pageAt(Math.max(0, offset)));
      busy = false;
    });
  }
  window.leaf = {
    layout,
    turn: delta => {
      if (busy) return;
      const next = page + delta;
      if (next < 0 || next >= pages) window.LeafBridge.boundary(delta);
      else show(next);
    },
    snapshot: () => ({offset:anchor(), page, pages}),
    jump: value => show(value)
  };
})();
