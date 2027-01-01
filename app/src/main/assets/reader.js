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
    #leaf-flow, #leaf-flow * { -webkit-user-select:text; user-select:text; }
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
  let annotations = [], notesVisible = true;
  const noteStyle = document.createElement('style');
  noteStyle.textContent = '::highlight(leaf-notes) { background-color:rgba(211,171,73,.22); } ::selection { background-color:rgba(109,170,184,.42); }';
  document.head.appendChild(noteStyle);
  function pointAt(offset) {
    let total = 0;
    const nodes = textNodes();
    for (const node of nodes) {
      if (total + node.length > offset) return [node, Math.max(0, offset-total)];
      total += node.length;
    }
    return nodes.length ? [nodes[nodes.length-1], nodes[nodes.length-1].length] : null;
  }
  function rangeFor(p) {
    const a=pointAt(p.start), b=pointAt(p.end);
    if (!a || !b || p.end <= p.start) return null;
    const r=document.createRange(); r.setStart(...a); r.setEnd(...b);
    // A changed edition must never highlight unrelated text at an old offset.
    return r.toString() === p.quote ? r : null;
  }
  let noteCanvas=null;
  function paintNotes() {
    const ranges=notesVisible ? annotations.map(n=>rangeFor(n.passage)).filter(Boolean) : [];
    if (window.CSS?.highlights && window.Highlight) {
      CSS.highlights.set('leaf-notes',new Highlight(...ranges));
      if(noteCanvas) noteCanvas.hidden=true;
      return;
    }
    // Older supported WebViews get the same non-mutating highlight in an untouchable overlay.
    if(!noteCanvas) {
      noteCanvas=document.createElement('canvas');
      noteCanvas.style.cssText='position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:9999';
      noteCanvas.setAttribute('aria-hidden','true'); document.body.appendChild(noteCanvas);
    }
    noteCanvas.hidden=false;
    const dpr=window.devicePixelRatio||1;
    noteCanvas.width=innerWidth*dpr; noteCanvas.height=innerHeight*dpr;
    const ctx=noteCanvas.getContext('2d'); ctx.scale(dpr,dpr); ctx.fillStyle='rgba(211,171,73,.22)';
    ranges.forEach(r=>[...r.getClientRects()].forEach(b=>ctx.fillRect(b.left,b.top,b.width,b.height)));
  }
  // Geometry only during handle drags. Build the full passage once, when an action is chosen.
  function reportSelection() {
    const s = window.getSelection();
    const range = s && !s.isCollapsed && s.rangeCount ? s.getRangeAt(0) : null;
    const rects = range && flow.contains(range.commonAncestorContainer) ?
      [...range.getClientRects()].filter(r => r.width > 0 && r.height > 0 &&
        r.right > 0 && r.left < innerWidth && r.bottom > 0 && r.top < innerHeight) : [];
    if (!rects.length) return window.LeafBridge.selecting(false, 0, 0, 0, false);
    let left = innerWidth, right = 0, top = innerHeight, bottom = 0;
    for (const r of rects) {
      left = Math.min(left, r.left); right = Math.max(right, r.right);
      top = Math.min(top, r.top); bottom = Math.max(bottom, r.bottom);
    }
    const length = s.toString().trim().replace(/\s+/g,' ').length;
    window.LeafBridge.selecting(true, (left + right) / (2 * innerWidth), top / innerHeight,
      bottom / innerHeight, length > 0 && length <= 160);
  }
  function selection() {
    const selected=window.getSelection();
    if (!selected || selected.isCollapsed || !selected.rangeCount) return null;
    const r=selected.getRangeAt(0);
    if (!flow.contains(r.startContainer) || !flow.contains(r.endContainer)) return null;
    const before=document.createRange(); before.selectNodeContents(flow); before.setEnd(r.startContainer,r.startOffset);
    const fragment=before.cloneContents();
    fragment.querySelectorAll('script,style,noscript').forEach(n=>n.remove());
    const start=fragment.textContent.length, quote=r.toString();
    return {start,end:start+quote.length,quote,page:page+1,lowerHalf:r.getBoundingClientRect().top>height/2};
  }
  function narration(offset) {
    const nodes=textNodes(), all=nodes.map(n=>n.data).join('');
    let start=Math.max(0,Math.min(all.length,offset));
    while(start<all.length && /\s/.test(all[start])) start++;
    let end=Math.min(all.length,start+220);
    if(end<all.length) {
      const part=all.slice(start,end);
      const matches=[...part.matchAll(/[.!?。！？\n](?:\s|$)/g)].filter(m=>m.index>40);
      const space=part.lastIndexOf(' ');
      if(matches.length) end=start+matches[matches.length-1].index+1;
      else if(space>40) end=start+space+1;
      if(end>start && /[\uD800-\uDBFF]/.test(all[end-1]) && /[\uDC00-\uDFFF]/.test(all[end])) end--;
    }
    let total=0, text='', previous=null;
    for(const node of nodes) {
      const a=Math.max(0,start-total), b=Math.min(node.length,end-total);
      if(b>a) {
        const block=node.parentElement.closest('p,div,h1,h2,h3,h4,li,blockquote,td');
        if(text && block!==previous) text+='\n';
        text+=node.data.slice(a,b); previous=block;
      }
      total+=node.length;
      if(total>=end) break;
    }
    return {start,end,text};
  }
  function hit(x,y) {
    if (!notesVisible) return null;
    for (const note of annotations) {
      const r=rangeFor(note.passage);
      if (r && [...r.getClientRects()].some(b=>x>=b.left-3 && x<=b.right+3 && y>=b.top-3 && y<=b.bottom+3)) return note.id;
    }
    return null;
  }
  // Narration is an untouchable, rounded teal wash with an underline. Notes remain amber rectangles.
  // No spans are inserted into publication text: all note/selection UTF-16 anchors stay unchanged.
  let speech=null, speechWords=[], speechWeight=0, speechKey='', speechCanvas=null, speechFrame=0, speechDark=false;
  let speechReceived=0, speechWord=-1, speechDebug=null, speechPainted=0;
  function narrationWords(start,end) {
    const nodes=textNodes(), ends=[], breaks=[];let total=0,previous=null;
    const text=nodes.map(n=>{
      const block=n.parentElement.closest('p,div,h1,h2,h3,h4,li,blockquote,td');
      if(total>start && total<end && block!==previous)breaks.push(total-start);
      previous=block;total+=n.length;ends.push(total);return n.data;
    }).join('').slice(start,end);
    function at(offset) {
      let lo=0,hi=nodes.length-1;
      while(lo<hi){const mid=(lo+hi)>>1;if(ends[mid]<=offset)lo=mid+1;else hi=mid;}
      return nodes.length ? [nodes[lo],Math.min(nodes[lo].length,Math.max(0,offset-(ends[lo-1]||0)))] : null;
    }
    // Separate paragraphs without inserting characters into the anchored publication text.
    const segmenter=window.Intl?.Segmenter ? new Intl.Segmenter(undefined,{granularity:'word'}) : null;
    const cuts=[0,...breaks,text.length],spans=[];
    for(let i=0;i<cuts.length-1;i++) {
      const offset=cuts[i],part=text.slice(offset,cuts[i+1]);
      const pieces=segmenter ? [...segmenter.segment(part)].filter(s=>s.isWordLike)
        .map(s=>({start:s.index,end:s.index+s.segment.length})) :
        [...part.matchAll(/\S+/gu)].map(m=>({start:m.index,end:m.index+m[0].length}));
      spans.push(...pieces.map(s=>({start:s.start+offset,end:s.end+offset})));
    }
    let sum=0;
    const words=spans.map((s,i)=>{
      const tail=text.slice(s.end,spans[i+1]?.start ?? text.length);
      sum+=Math.sqrt([...text.slice(s.start,s.end)].length)+( /[.!?…]/u.test(tail) ? 1.6 : /[,;:\n]/u.test(tail) ? .7 : 0);
      const a=at(start+s.start),b=at(start+s.end),r=document.createRange();
      if(a&&b) {r.setStart(...a);r.setEnd(...b);}
      return {start:start+s.start,end:start+s.end,until:sum,range:r};
    });
    speechWeight=sum; return words;
  }
  function speechContext() {
    if(!speechCanvas) {
      speechCanvas=document.createElement('canvas'); speechCanvas.id='leaf-narration';
      speechCanvas.style.cssText='position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:9998';
      speechCanvas.setAttribute('aria-hidden','true'); document.body.appendChild(speechCanvas);
    }
    // Canvas backing dimensions are integers. Comparing them with fractional DPR products
    // otherwise reallocates the entire surface every frame (and starves speech generation).
    const dpr=devicePixelRatio||1, w=Math.ceil(innerWidth*dpr),h=Math.ceil(innerHeight*dpr);
    if(speechCanvas.width!==w||speechCanvas.height!==h) {speechCanvas.width=w;speechCanvas.height=h;}
    const ctx=speechCanvas.getContext('2d');ctx.setTransform(dpr,0,0,dpr,0,0);ctx.clearRect(0,0,innerWidth,innerHeight);
    return ctx;
  }
  function speechPosition() {
    const extra=speech.playing ? Math.min(200,performance.now()-speechReceived)*44.1*speech.speed : 0;
    const progress=Math.max(0,Math.min(1,(speech.frame+extra)/Math.max(1,speech.frames)));
    const target=progress*speechWeight;
    let i=speechWords.findIndex(w=>w.until>target);if(i<0)i=speechWords.length-1;
    const before=speechWords[i-1]?.until||0;
    return {progress,i,t:speech.playing ? Math.min(1,(target-before)/Math.max(.01,speechWords[i].until-before)) : 0};
  }
  function paintSpeech() {
    speechFrame=0;
    const now=performance.now();
    if(speech?.playing && now-speechPainted<30) { speechFrame=requestAnimationFrame(paintSpeech); return; }
    speechPainted=now;
    if(!speech && !speechCanvas) return;
    const ctx=speechContext(); speechDebug=null;
    if(busy) { if(speech?.playing)speechFrame=requestAnimationFrame(paintSpeech); return; }
    if(!speech||!speechWords.length) return;
    const {progress,i,t}=speechPosition();
    function rectFor(range) {
      const boxes=[...range.getClientRects()].filter(r=>r.width&&r.height);
      return boxes.find(r=>r.right>0&&r.left<innerWidth&&r.bottom>0&&r.top<innerHeight) || boxes[0] || range.getBoundingClientRect();
    }
    let a=rectFor(speechWords[i].range),b=rectFor(speechWords[Math.min(i+1,speechWords.length-1)].range);
    if(i!==speechWord && (speech.playing||speechWord<0) && a.width && (a.right<=16||a.left>=innerWidth-16)) {
      const destination=Math.max(0,Math.min(pages-1,page+Math.floor((a.left-16)/Math.max(1,width))));
      if(destination!==page) show(destination);
      a=rectFor(speechWords[i].range);b=rectFor(speechWords[Math.min(i+1,speechWords.length-1)].range);
    }
    speechWord=i;
    function band(r,alpha) {
      if(alpha<=0||!r.width||r.right<=0||r.left>=innerWidth||r.bottom<=0||r.top>=innerHeight) return;
      const w=r.width*1.5,h=r.height*.9,x=r.left+(r.width-w)/2,y=r.top+r.height*.12;
      ctx.globalAlpha=alpha;ctx.fillStyle=speechDark?'rgba(112,204,215,.25)':'rgba(47,143,161,.19)';
      ctx.beginPath(); if(ctx.roundRect)ctx.roundRect(x,y,w,h,Math.min(6,h/4));else ctx.rect(x,y,w,h);ctx.fill();
      ctx.fillStyle=speechDark?'rgba(144,222,231,.8)':'rgba(30,115,134,.7)';ctx.fillRect(x+2,y+h-2,Math.max(1,w-4),1.5);ctx.globalAlpha=1;
      speechDebug={word:i,start:speechWords[i].start,end:speechWords[i].end,progress,x,y,width:w,height:h,page};
    }
    if(Math.abs(a.top-b.top)<Math.min(a.height,b.height)*.5) band({left:a.left+(b.left-a.left)*t,top:a.top+(b.top-a.top)*t,
      width:a.width+(b.width-a.width)*t,height:a.height+(b.height-a.height)*t,right:a.right+(b.right-a.right)*t,bottom:a.bottom+(b.bottom-a.bottom)*t},1);
    else {band(a,1-t);band(b,t);}
    if(speech.playing && progress<1) speechFrame=requestAnimationFrame(paintSpeech);
  }
  function followNarration(value) {
    if(speechFrame)cancelAnimationFrame(speechFrame);speechFrame=0;
    speech=value; speechReceived=performance.now();
    const key=value ? value.start+':'+value.end : '';
    if(key!==speechKey) {speechKey=key;speechWord=-1;speechWords=value?narrationWords(value.start,value.end):[];}
    paintSpeech();
    if(value && !value.playing) report();
  }
  // The new page may start before the word that caused us to choose it. Keep that
  // word through successive reflows. Navigation calls show() without an anchor.
  let reflowAnchor = null, reflowEnd = false;
  function readingOffset() {
    const word=speechWords[speechWord];
    if(speech && word) {
      const r=word.range.getBoundingClientRect();
      if(r.right>16 && r.left<width-16 && r.bottom>16 && r.top<height-16) return word.start;
    }
    return reflowAnchor ?? anchor();
  }
  function report() {
    window.LeafBridge.position(JSON.stringify({ offset:readingOffset(), page, pages }));
  }
  function show(value, retainedOffset = null) {
    reflowAnchor = retainedOffset;
    reflowEnd = false;
    page = Math.max(0, Math.min(pages - 1, value));
    flow.style.transform = 'translateX(' + (-page * width) + 'px)';
    requestAnimationFrame(() => { paintNotes(); if(speech&&!speechFrame)paintSpeech(); if(!window.getSelection().isCollapsed) reportSelection(); report(); window.LeafBridge.ready(); });
  }
  function jumpFraction(fraction) {
    show(Math.ceil(Math.max(0, Math.min(1, fraction)) * pages) - 1);
    // The Return strip can add a page after Chapters closes. Keep the end as
    // the destination until navigation, but report a real offset for resuming.
    reflowEnd = fraction === 1;
  }
  async function layout(settings, offset, last, fraction) {
    busy = true;
    speechWord=-1;
    speechDark=!!settings.dark;
    width = window.innerWidth; height = window.innerHeight;
    flow.style.width = (width - 32) + 'px';
    flow.style.height = (height - 32) + 'px';
    flow.style.columnWidth = (width - 32) + 'px';
    flow.style.setProperty('font-size', settings.size + 'px', 'important');
    document.documentElement.style.setProperty('background', settings.paper, 'important');
    document.body.style.setProperty('background', settings.paper, 'important');
    document.body.style.setProperty('color', settings.text, 'important');
    const families={default:'Roboto,"Noto Sans",sans-serif',literata:'ReadwingLiterata,serif',garamond:'ReadwingGaramond,serif'};
    font.textContent = '@font-face{font-family:ReadwingLiterata;src:url("https://leaf.local/__readwing_fonts/literata.ttf")} @font-face{font-family:ReadwingGaramond;src:url("https://leaf.local/__readwing_fonts/garamond.ttf")}' + (settings.publisher ? '' : '#leaf-flow, #leaf-flow *:not(code):not(pre) { font-family:' + (families[settings.font] || families.default) + '!important; }') +
      '#leaf-flow *:not(code):not(pre) {font-size:inherit!important} #leaf-flow h1 {font-size:1.65em!important} #leaf-flow h2 {font-size:1.35em!important} #leaf-flow h3 {font-size:1.15em!important}';
    flow.style.transform = 'none';
    await document.fonts.ready;
    await Promise.all([...flow.querySelectorAll('img')].filter(i => !i.complete).map(i => new Promise(resolve => {
      i.addEventListener('load', resolve, {once:true}); i.addEventListener('error', resolve, {once:true}); setTimeout(resolve, 1500);
    })));
    requestAnimationFrame(() => {
      pages = Math.max(1, Math.ceil((flow.scrollWidth + 32 - 1) / width));
      if (fraction != null) jumpFraction(fraction);
      // Anchor the first repaginated frame to narration, before painting the resized page.
      else if (last) show(pages - 1);
      else if (speech && speechWords.length) show(pageAt(speechWords[speechPosition().i].start));
      else if (reflowEnd) jumpFraction(1);
      else show(pageAt(Math.max(0, offset)), Math.max(0, offset));
      busy = false;
    });
  }
  document.addEventListener('selectionchange', reportSelection);
  window.leaf = {
    layout,
    selection, reportSelection, hit, narration, followNarration,
    narrationSnapshot: () => speechDebug,
    pageIndices: passages => {
      const transform=flow.style.transform;
      try { return passages.map(p=>rangeFor(p) ? pageAt(p.start) : null); }
      finally { flow.style.transform=transform; }
    },
    notes: (rows, visible) => { annotations=rows; notesVisible=visible; paintNotes(); },
    jumpOffset: offset => show(pageAt(offset), offset),
    jumpFraction,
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
