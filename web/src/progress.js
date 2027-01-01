import { t } from './preferences.js';

// A chapter starts immediately *after* the final page of the preceding one.
// Rounding to the nearest tenth can put a jump back on the previous page.
export function chapterStart(index,total) {
  if (!index) return 0;
  for (let scale=10;scale<=1e6;scale*=10) {
    const first=Math.floor(index*100*scale/total)+1;
    for (const tick of [first,first+1]) {
      const percent=tick/scale;
      if (Math.ceil(percent/100*total)===index+1) return percent;
    }
  }
  return (index+.5)*100/total;
}

export function progressLabel(book) {
  const {page,total,percent}=book.progress??{};
  if (!book.position) return t('Not started');
  if (Number.isSafeInteger(page) && Number.isSafeInteger(total) && page>0 && page<=total) {
    return t('Page')+' '+page+' '+t('of')+' '+total;
  }
  if (Number.isFinite(percent) && percent>=0 && percent<=100) return '≈'+Math.floor(percent)+'%';
  return book.format==='pdf' ? t('Page')+' '+book.position.page : t('Section')+' '+(book.position.chapter+1);
}
