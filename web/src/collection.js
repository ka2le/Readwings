// The portable collection contains bibliographic details only. Backups also include book files and reading data.
const fields = ['id','filename','sourceFolder','title','authors','genres','seriesPath','bookNumber'];
const check = ok => { if (!ok) throw Error('Invalid collection'); };
function text(value,limit=300) {
  check(typeof value==='string' && value.trim() && value.length<=limit);
  return value.trim();
}
function number(value) {
  check(value===null || (Number.isFinite(value) && value>=0 && value<1e6));
  return value;
}
function names(values) {
  check(Array.isArray(values) && values.length<=50);
  return [...new Set(values.map(value=>text(value)))];
}
export function info(book) {
  return book.organization ?? {title:book.title,authors:book.author?[book.author]:[],genres:[],seriesPath:[],bookNumber:null};
}
export function metadata(books) {
  return JSON.stringify({schema:'leaf.collection',version:1,
    instructions:'Keep book IDs and filenames unchanged. Edit the titles, authors, genres and series. List each series from outermost to innermost. Use null for unknown numbers.',
    books:books.map(book=>({id:book.id,filename:book.name,sourceFolder:'',...info(book)}))
  },null,2);
}
export function readInfo(value) {
  check(value && Array.isArray(value.seriesPath) && value.seriesPath.length<=8);
  const seriesPath=value.seriesPath.map(part=>{
    check(part && Object.keys(part).every(key=>['name','number'].includes(key)));
    return {name:text(part.name),number:number(part.number??null)};
  });
  check(new Set(seriesPath.map(p=>p.name.toLowerCase())).size===seriesPath.length);
  check(seriesPath.length || value.bookNumber==null);
  return {title:text(value.title,1000),authors:names(value.authors),genres:names(value.genres),seriesPath,bookNumber:number(value.bookNumber??null)};
}
export function preview(raw,books) {
  check(raw.length<=4000000);
  const data=JSON.parse(raw);
  check(data.schema==='leaf.collection' && data.version===1 && Array.isArray(data.books) && data.books.length>0);
  const library=new Map(books.map(b=>[b.id,b])), seen=new Set(), actions=[], orders=new Map();
  for (const item of data.books) {
    const book=library.get(item.id);
    check(book && !seen.has(item.id) && Object.keys(item).every(k=>fields.includes(k)));
    check(!Object.hasOwn(item,'filename') || item.filename===book.name);
    seen.add(item.id);
    const before=info(book), after=readInfo({...before,...item});
    if (JSON.stringify(before)!==JSON.stringify(after)) actions.push({book,before,after});
  }
  const replacements=new Map(actions.map(a=>[a.book.id,a.after]));
  for(const book of books) {
    const path=[];
    for(const part of (replacements.get(book.id)??info(book)).seriesPath) {
      path.push(part.name.toLowerCase());
      if(part.number==null) continue;
      const key=JSON.stringify(path);
      check(!orders.has(key) || orders.get(key)===part.number);
      orders.set(key,part.number);
    }
  }
  return actions;
}

export function assignInfo(book,details) {
  book.organization=details;
  book.title=details.title;
  book.author=details.authors.join(', ');
}

// Read current records and update only the organization fields in a single transaction.
export async function applyChanges(db,actions) {
  await new Promise((resolve,reject)=>{
    const tx=db.transaction('books','readwrite'), store=tx.objectStore('books');
    tx.oncomplete=resolve;
    tx.onabort=()=>reject(tx.error??Error('Library changed'));
    for (const {book,before,after} of actions) {
      const request=store.get(book.id);
      request.onsuccess=()=>{
        const record=request.result;
        if(!record || JSON.stringify(info(record))!==JSON.stringify(before)) { tx.abort(); return; }
        assignInfo(record,after);
        store.put(record);
      };
    }
  });
  for (const {book,after} of actions) assignInfo(book,after);
}
