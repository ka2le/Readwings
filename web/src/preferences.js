import { safePrefs } from './storage.js';

export const turns = ['Instant', 'Slide', 'Hinge', 'Side fold', 'Corner curl'];
const key = 'readwings-web-settings';
export function readPreferences() {
  let saved;
  try { saved = JSON.parse(localStorage.getItem(key)); } catch {}
  return {
    style: safePrefs(saved?.style || {}), language: saved?.language === 'sv' ? 'sv' : 'en',
    view: ['series','authors'].includes(saved?.view) ? saved.view : 'all',
    turn: turns.includes(saved?.turn) ? saved.turn : 'Corner curl',
    speed: Number.isInteger(saved?.speed) && saved.speed >= 0 && saved.speed <= 100 ? saved.speed : 50,
    vibration: saved?.vibration !== false, shelves: saved?.shelves !== false,
    voice: typeof saved?.voice === 'string' ? saved.voice : '',
    rate: Number.isFinite(saved?.rate) && saved.rate >= .5 && saved.rate <= 2 ? saved.rate : 1,
    wishes: Array.isArray(saved?.wishes) ? saved.wishes.filter(x => typeof x?.title === 'string') : []
  };
}
export const preferences = readPreferences();
export function savePreferences() {
  try { localStorage.setItem(key, JSON.stringify(preferences)); }
  catch {
    const warning = document.querySelector('#preferenceError');
    warning.hidden = false;
    warning.textContent = t('Settings could not be saved. Free browser storage and try again.');
  }
}
export const millis = () => Math.round(900 * (170/900) ** (preferences.speed/100));
export function feedback() {
  if (preferences.vibration && navigator.vibrate && navigator.userActivation?.hasBeenActive) navigator.vibrate(12);
}
export function paintRange(input) {
  const ratio = (input.valueAsNumber - Number(input.min)) / (Number(input.max)-Number(input.min));
  input.style.setProperty('--filled', (ratio * 100)+'%');
}
export function pageTurn(direction, move) {
  const style = preferences.turn;
  feedback();
  if (style === 'Instant' || matchMedia('(prefers-reduced-motion: reduce)').matches) return move();
  const area = document.querySelector('#readingArea');
  area.style.setProperty('--duration', millis() + 'ms');
  area.style.setProperty('--sign', direction);
  area.style.setProperty('--edge', direction > 0 ? 'left' : 'right');
  area.style.setProperty('--flip', direction > 0 ? 'right' : 'left');
  const animation = ['','slide','hinge','fold','curl'][turns.indexOf(style)];
  // Animate the incoming page only. A second key press or tap always sees the new page immediately.
  return Promise.resolve(move()).then(() => {
    area.style.animation = 'none';
    void area.offsetWidth;
    area.style.animation = animation + ' var(--duration) cubic-bezier(.15,.55,.3,1)';
  });
}

const sv = {
  'Book page count unavailable. Chapters and percentage remain available.':'Antalet sidor är inte tillgängligt. Du kan fortfarande välja kapitel och procent.',
  'Sleep':'Somna','Sleep timer':'Sovtimer','Sleep timer in minutes':'Sovtimer i minuter','Off':'Av',
  'Read with a sleep timer':'Läs upp med sovtimer',
  'Pinned':'Fastnålad','Pin':'Fäst','Unpin':'Lossa','Hide everywhere':'Dölj överallt','Show everywhere':'Visa överallt',
  'Move to a shelf':'Flytta till hylla','New shelf':'Ny hylla','Hidden books':'Dolda böcker','Other':'Övrigt',
  'Unknown author':'Okänd författare','No series':'Ingen serie','Copy title':'Kopiera titel','Reset progress':'Nollställ läsläge',
  'Add a folder':'Lägg till en mapp','No EPUBs or PDFs in this folder.':'Inga EPUB- eller PDF-filer i den här mappen.',
  'Books opened':'Öppnade böcker','Could not open':'Kunde inte öppna','Copied':'Kopierad',
  'Possible copies':'Möjliga kopior','Shelf name':'Hyllans namn','Close shelf selection':'Stäng val av hylla',
  'of':'av', 'Comment':'Kommentera','Define':'Förklara','Search':'Sök','Search the web':'Sök på webben',
  'Looking up…':'Slår upp…','WordNet 3.1 · English':'WordNet 3.1 · Engelska',
  'noun':'substantiv','verb':'verb','adj':'adjektiv','adv':'adverb',
  'No entry in the English dictionary. Try a shorter phrase or use Search.':'Saknas i den engelska ordboken. Prova en kortare fras eller välj Sök.',
  'The English dictionary could not load. Reconnect and retry.':'Kunde inte läsa in den engelska ordboken. Anslut till internet och försök igen.',
  'Select text in the book, then choose Comment.':'Markera text i boken och välj Kommentera.',
  'Settings':'Inställningar','App language':'Appens språk','Books':'Böcker','Day':'Dag','Night':'Natt',
  'Night mode':'Nattläge','Brightness':'Ljusstyrka','Text brightness':'Textens ljusstyrka',
  'Reading':'Läsning','Fullscreen':'Helskärm','Exit fullscreen':'Avsluta helskärm','Vibration':'Vibration',
  'Page turn':'Sidvändning','Turn duration':'Tid för sidvändning','Instant':'Direkt','Slide':'Glidning',
  'Hinge':'Gångjärn','Side fold':'Böjd kant','Corner curl':'Böjt hörn','Audiobook':'Ljudbok',
  'Playback speed':'Uppspelningshastighet','Voice':'Röst','Read aloud':'Läs upp','Pause':'Pausa','Resume':'Fortsätt','Stop':'Stoppa',
  'No local voice. Install a device voice, then retry.':'Lokal röst saknas. Installera en röst på enheten och försök igen.',
  'No readable text on this page.':'Ingen läsbar text på sidan.','Retry':'Försök igen',
  'Read aloud from here':'Läs upp härifrån','Reading controls':'Läskontroller','Close reading controls':'Stäng läskontroller',
  'Collection':'Samling','Books on shelves':'Böcker på hyllor','Favourites':'Favoriter','All books':'Alla böcker',
  'Files & backups':'Filer och säkerhetskopior','Books to get':'Böcker att skaffa','Book title':'Boktitel',
  'Add book':'Lägg till bok','Move up':'Flytta upp','Move down':'Flytta ned','Delete':'Ta bort','Undo delete':'Ångra borttagning',
  'More page options':'Fler sidalternativ','Line spacing':'Radavstånd','Page':'Sida','Oat paper':'Havrepapper',
  'Mark as read':'Markera som läst','Mark as unread':'Markera som oläst','Read':'Läs','Finished':'Läst',
  'Favourite':'Favorit','Notes':'Anteckningar','Show comments':'Visa kommentarer','Chapters':'Kapitel',
  'Font':'Typsnitt','Reader default':'Läsarens standard','Text size':'Textstorlek','Page zoom':'Sidzoom',
  'Fit page':'Anpassa sidan','Close':'Stäng','Back to books':'Tillbaka till böcker','Books & files':'Böcker och filer',
  'Back to reading controls':'Tillbaka till läskontroller','Back to reading':'Tillbaka till läsning',
  'Return to previous passage':'Återgå till föregående stycke','Dismiss reading return point':'Ta bort återgångspunkten',
  'Book position':'Plats i boken','Book position slider':'Reglage för plats i boken','Book percentage':'Procent av boken',
  'Book page':'Boksida','Book page number':'Sidnummer i boken','Page number':'Sidnummer','Go':'Gå',
  'Go to percentage':'Gå till procent','Go to page':'Gå till sida','Counting book pages':'Räknar boksidor',
  'Open books':'Öppna böcker','Open your first book':'Öppna din första bok',
  'Choose an unencrypted EPUB or PDF.':'Välj en okrypterad EPUB eller PDF.',
  'Find a book…':'Sök efter en bok…','Find a book by title or author':'Sök efter titel eller författare',
  'Export backup':'Exportera säkerhetskopia','Import backup':'Importera säkerhetskopia',
  'Export collection':'Exportera samling','Import organization':'Importera ordning','Cancel':'Avbryt',
  'JSON includes book details and filenames. Book files, progress and comments stay private.':'JSON innehåller bokuppgifter och filnamn. Bokfiler, läsläge och kommentarer följer inte med.',
  'Copy JSON':'Kopiera JSON','Save JSON':'Spara JSON','Collection JSON copied':'Samlingen kopierades som JSON',
  'Use Save JSON for this large collection.':'Använd Spara JSON för den här stora samlingen.',
  'Could not copy. Try Save JSON.':'Kunde inte kopiera. Prova Spara JSON.',
  'Could not save. Try again or copy the JSON.':'Kunde inte spara. Försök igen eller kopiera JSON.',
  'Download requested':'Nedladdning begärd','Review changes before saving':'Granska ändringarna innan du sparar',
  'Apply changes':'Tillämpa ändringar','Undo last organization import':'Ångra senaste importen av ordning',
  'Choose a JSON file smaller than 4 MB.':'Välj en JSON-fil mindre än 4 MB.','No changes':'Inga ändringar',
  'Check the file and use IDs and filenames from this library.':'Kontrollera filen och använd id:n och filnamn från det här biblioteket.',
  'Previous organization restored':'Tidigare ordning återställd','Collection updated':'Samlingen har uppdaterats',
  'Could not update the library. Reopen it and try again.':'Kunde inte uppdatera biblioteket. Öppna det igen och försök på nytt.',
  'Title':'Titel','Genres':'Genrer','Authors':'Författare','Series':'Serie','Book number':'Boknummer',
  'Export book backup':'Exportera säkerhetskopia av boken','Storage & book support':'Lagring och bokformat',
  'Source & notices':'Källkod och licenser','More':'Mer','Remove from browser':'Ta bort från webbläsaren',
  'No matching books.':'Inga matchande böcker.','Section':'Avsnitt','Not started':'Ej påbörjad','read':'läst',
  'Your thought…':'Din tanke…','Read this passage':'Läs det här stycket','Add note':'Lägg till anteckning',
  'Book comment':'Bokkommentar','Delete comment':'Ta bort kommentar','Comment deleted':'Kommentaren togs bort',
  'Select text in the book, then choose Add note.':'Markera text i boken och välj Lägg till anteckning.',
  'Copy':'Kopiera','Dismiss':'Stäng','Undo':'Ångra','Redo':'Gör om',
  'Settings could not be saved. Free browser storage and try again.':'Inställningarna kunde inte sparas. Frigör lagringsutrymme och försök igen.',
  'Books, places and comments stay in this browser. Export a backup before clearing storage.':'Böcker, läspositioner och kommentarer sparas i webbläsaren. Exportera en säkerhetskopia innan du rensar lagringen.',
  'Open unencrypted, reflowable EPUBs and PDFs up to 100 MB. Scripts, remote content and publisher styling are blocked.':'Öppna okrypterade EPUB-filer med flödande text och PDF-filer på upp till 100 MB. Skript, fjärrinnehåll och förlagets stilar blockeras.',
};
export const t = label => preferences.language === 'sv' ? (sv[label] ?? label) : label;
export const decimal = value => String(value).replace('.', preferences.language === 'sv' ? ',' : '.');

// Bind only the app shell, before any titles, filenames or user text are loaded.
export function bindLanguage(root) {
  const updates = [];
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
  while (walker.nextNode()) {
    const node = walker.currentNode;
    if (node.nodeType === Node.TEXT_NODE) {
      const label = node.data;
      if (Object.hasOwn(sv,label)) updates.push(() => node.data = t(label));
    } else for (const attr of ['aria-label','placeholder']) {
      const label = node.getAttribute(attr);
      if (Object.hasOwn(sv,label)) updates.push(() => node.setAttribute(attr,t(label)));
    }
  }
  return () => {
    document.documentElement.lang = preferences.language;
    updates.forEach(update => update());
  };
}
