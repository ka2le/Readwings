// Same column geometry and text-anchor contract as Android assets/reader.js.
export function paginate(frame, position = {}) {
  position ||= {};
  const doc = frame.contentDocument, flow = doc.querySelector('main'), win = frame.contentWindow;
  if (!flow) return null;
  const width = win.innerWidth, height = win.innerHeight;
  flow.style.cssText = `position:absolute;left:16px;top:16px;width:${Math.max(1,width-32)}px;height:${Math.max(1,height-32)}px;column-width:${Math.max(1,width-32)}px;column-gap:32px;column-fill:auto;transform:none`;
  const count = Math.max(1, Math.ceil((flow.scrollWidth + 32) / width));
  const nodes = () => { const out=[], walker=doc.createTreeWalker(flow,4); while(walker.nextNode()) out.push(walker.currentNode); return out; };
  const rect = (node,index) => {const r=doc.createRange();r.setStart(node,index);r.setEnd(node,Math.min(node.length,index+1));return r.getBoundingClientRect();};
  let page=0;
  const setPage = value => { page=Math.max(0,Math.min(count-1,value));flow.style.transform=`translateX(${-page*width}px)`; };
  const offset = () => {
    let total=0;
    for (const n of nodes()) {
      const range=doc.createRange();range.selectNodeContents(n);
      if([...range.getClientRects()].some(r=>r.right>16&&r.left<width-16&&r.bottom>16&&r.top<height-16)) {
        let lo=0,hi=n.length;
        while(lo<hi) {const mid=(lo+hi)>>1,r=rect(n,mid);if(r.right<=16||r.bottom<=16) lo=mid+1;else hi=mid;}
        return total+lo;
      }
      total+=n.length;
    }
    return total;
  };
  const jumpOffset = value => {
    flow.style.transform='none';let total=0,target=0;
    for(const n of nodes()) {if(total+n.length>value){target=Math.floor(Math.max(0,rect(n,Math.max(0,value-total)).left-16+1)/width);break;}total+=n.length;}
    setPage(target);
  };
  if (Number.isFinite(position.offset)) jumpOffset(position.offset);
  else if (position.block != null) {
    const list=[...doc.querySelectorAll('main p, main h1, main h2, main h3, main h4, main li, main img, main blockquote, main pre')];
    const el=list[position.block]; if(el){const range=doc.createRange();range.selectNodeContents(flow);range.setEndBefore(el);jumpOffset(range.toString().length+Math.floor(el.textContent.length*(position.fraction||0)));}
  }
  const endOffset = () => {
    if (page+1>=count) return flow.textContent.length;
    const saved=page;
    setPage(page+1);
    const end=offset();
    setPage(saved);
    return end;
  };
  return {flow,endOffset,get page(){return page;},count,offset,setPage,jumpOffset,jumpAnchor(id){const el=doc.getElementById(id);if(el){flow.style.transform='none';setPage(Math.floor(Math.max(0,el.getBoundingClientRect().left-16)/width));}}};
}
