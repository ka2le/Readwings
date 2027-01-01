// The reader, wheel and panel each own a browser Back step, including after reload.
// Record just the depth so book names and quotations never enter browser history.
export function setupBack({backToBooks, closeEditor, closePanel, focusReader, dismissSelection}) {
  const panel = document.querySelector('#readerPanel'), wheel = document.querySelector('#controls');
  const reader = document.querySelector('#reader'), editor = document.querySelector('#commentEditor');
  const selection=document.querySelector('#selectionActions'), definition=document.querySelector('#definition');
  const current = () => history.state?.readwingsDepth ?? 0;
  const depth = () => reader.hidden ? Number(panel.open) :
    panel.open || definition.open ? 3 : wheel.open || !editor.hidden || !selection.hidden ? 2 : 1;
  let returning = false;
  function sync() {
    if (returning) return;
    const target = depth(), level = current();
    if (level>target) {
      returning = true;
      history.go(target-level);
    } else for(let i=level+1;i<=target;i++) history.pushState({readwingsDepth:i},'');
  }
  window.addEventListener('popstate',()=>{
    if (returning) { returning=false; sync(); return; }
    const target=current();
    if (target>=depth()) {
      // A stale Forward entry cannot reconstruct an editor or selection.
      history.replaceState({readwingsDepth:depth()},'');
      return;
    }
    if (!editor.hidden) closeEditor();
    if (definition.open) definition.close();
    if (target<2 && !selection.hidden) {
      dismissSelection(); focusReader();
    }
    if (panel.open) closePanel(target===2);
    if (wheel.open && target<2) { wheel.close(); focusReader(); }
    if (!reader.hidden && target===0) backToBooks();
  });
  const observer = new MutationObserver(sync);
  for (const element of [reader,editor,wheel,panel,selection,definition]) observer.observe(element,{attributes:true,attributeFilter:['open','hidden']});
  sync();
}
