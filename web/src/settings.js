import { collectionTools, setupCollection } from './collection-ui.js';
import { preferences as prefs, savePreferences, turns, millis, feedback, paintRange, bindLanguage, decimal, t } from './preferences.js';

const $ = s => document.querySelector(s);
const toggle = (id,label) => `<label class="toggle"><span>${label}</span><input id="${id}" type="checkbox" role="switch"></label>`;
const range = (id,label,min,max,step) => `<label class="range-label" for="${id}"><span>${label}</span><output id="${id}Value"></output></label>
<input id="${id}" type="range" min="${min}" max="${max}" step="${step}" aria-label="${label}">`;
const group = (id,label,icon,body) => `<details class="group" id="${id}" name="settingsGroup"><summary>${icon}<span>${label}</span></summary><div>${body}</div></details>`;

export function settingsHtml(icons) {
  return `<section id="settingsPanel" hidden>
    <p class="setting-help" id="preferenceError" role="alert" hidden></p>
    <div id="defaultStyle">${toggle('night','Night mode')}${range('defaultInk','Text brightness',30,100,1)}</div>
    ${group('readingGroup','Reading',icons.book,`
      <button class="fullscreen settings-row" role="switch"><span>Fullscreen</span></button>
      <p id="fullscreenHelp" class="setting-help" hidden></p>
      ${toggle('vibration','Vibration')}
      <label class="select-row"><span>Page turn</span><select id="turn">${turns.map(turn=>`<option value="${turn}">${turn}</option>`).join('')}</select></label>
      <div id="turnTime">${range('speed','Turn duration',0,100,1)}</div>
      <details id="language"><summary><span>App language</span><small></small></summary>
        <div class="languages" role="radiogroup" aria-label="App language">
          ${[['en','English'],['sv','Svenska']].map(([value,label])=>`<label class="font-option"><input type="radio" name="language" value="${value}">${label}</label>`).join('')}
        </div>
      </details>
      <div id="bookSettings">
        <button id="markRead"></button>
        <details id="readingSettings"><summary>More page options</summary>
          ${range('leading','Line spacing',1.2,2.2,.05)}
          <label class="select-row"><span>Page</span><select id="theme"><option value="day">Day</option><option value="night">Night</option><option value="paper">Oat paper</option></select></label>
        </details>
      </div>`)}
    ${group('audioGroup','Audiobook',icons.audio,`
      <label class="select-row"><span>Voice</span><select id="voice"></select></label>
      <p id="voiceError" role="status" hidden></p>
      ${range('rate','Playback speed',.5,2,.1)}
      <button id="readHere">Read aloud</button>`)}
    <div id="librarySettings">
      ${group('collectionGroup','Collection',icons.shelf,`${toggle('shelfView','Books on shelves')}<button id="favourites">Favourites</button><button id="duplicates">Possible copies</button>${collectionTools}`)}
      ${group('filesGroup','Files & backups',icons.files,`
        <button id="addMore">Open books</button><button id="addFolder">Add a folder</button>
        <button id="exportBackup">Export backup</button><button id="importBackup">Import backup</button>
        <details><summary>Storage & book support</summary>
          <p>Books, places and comments stay in this browser. Export a backup before clearing storage.</p>
          <p>Open unencrypted, reflowable EPUBs and PDFs up to 100 MB. Scripts, remote content and publisher styling are blocked.</p>
          <p><a href="https://github.com/ka2le/Readwings/tree/main/web">Source & notices</a></p>
        </details>`)}
      ${group('wishesGroup','Books to get',icons.checks,`
        <div id="wishes"></div><button id="addWish">Add book</button><button id="undoWish" hidden>Undo delete</button>`)}
    </div>
  </section>`;
}

export function setupSettings({state,drawLibrary,persist,closePanel,fullScreen,refreshReader}) {
  const localize = bindLanguage($('#app'));
  const resetCollection = setupCollection(state,drawLibrary);
  const settings = $('#readerPanel');
  const paint = () => {
    $('#night').checked = prefs.style.theme === 'night';
    $('#defaultInk').value = Math.round(prefs.style.ink*100);
    $('#defaultInkValue').textContent = $('#defaultInk').value+'%';
    $('#shelfView').checked = prefs.shelves;
    $('#vibration').closest('label').hidden = !navigator.vibrate;
    $('#vibration').checked = prefs.vibration;
    $('#turn').value = prefs.turn;
    $('#speed').value = prefs.speed;
    $('#turnTime').hidden = prefs.turn === 'Instant';
    $('#speedValue').textContent = millis()+' ms';
    $('#speed').setAttribute('aria-valuetext', $('#speedValue').textContent);
    $('#rate').value = prefs.rate;
    $('#rateValue').textContent = decimal(prefs.rate.toFixed(1))+'×';
    $('#language small').textContent = prefs.language === 'sv' ? 'Svenska' : 'English';
    for (const radio of document.querySelectorAll('[name=language]')) radio.checked = radio.value === prefs.language;
    $('#favourites').textContent = t(state.favourites ? 'All books':'Favourites');
    $('#markRead').textContent = t(state.current?.read ? 'Mark as unread':'Mark as read');
    for (const slider of settings.querySelectorAll('input[type=range]')) paintRange(slider);
    if (!state.current) document.body.dataset.readingTheme = $('#night').checked ? 'night':'day';
    fullScreen();
  };
  let removed;
  function showWishes(focus) {
    const list = $('#wishes');
    list.replaceChildren();
    prefs.wishes.forEach((wish,index) => {
      const row = document.createElement('div');
      row.className = 'wish';
      const done = document.createElement('input');
      done.type = 'checkbox'; done.checked = !!wish.done;
      done.onchange = () => { wish.done = done.checked; savePreferences(); };
      const title = document.createElement('input');
      title.type = 'text'; title.value = wish.title; title.placeholder = t('Book title');
      title.setAttribute('aria-label', title.placeholder);
      done.setAttribute('aria-label', wish.title || title.placeholder);
      title.oninput = () => { wish.title = title.value; done.setAttribute('aria-label',wish.title || title.placeholder); savePreferences(); };
      title.onkeydown = e => { if (e.key === 'Enter' && !e.isComposing) $('#addWish').click(); };
      row.append(done,title);
      const actions = document.createElement('details');
      actions.innerHTML = '<summary>'+t('More')+'</summary>';
      const add = (name, action) => {
        const button = document.createElement('button');
        button.textContent = t(name); button.onclick = action; actions.append(button);
      };
      const move = to => {
        prefs.wishes.splice(index,1); prefs.wishes.splice(to,0,wish); savePreferences(); showWishes(to);
      };
      if (index>0) add('Move up',()=>move(index-1));
      if (index+1<prefs.wishes.length) add('Move down',()=>move(index+1));
      add('Delete',()=>{
        removed = {wish,index}; prefs.wishes.splice(index,1); savePreferences(); showWishes();
        $('#undoWish').hidden = false; $('#undoWish').focus();
      });
      row.append(actions); list.append(row);
      if (focus === index) title.focus();
    });
  }
  $('#addWish').onclick = () => { prefs.wishes.push({title:'',done:false}); savePreferences(); showWishes(prefs.wishes.length-1); };
  $('#undoWish').onclick = () => {
    prefs.wishes.splice(removed.index,0,removed.wish); savePreferences(); showWishes(removed.index);
    $('#undoWish').hidden = true; removed = null;
  };
  function localizeSettings() {
    localize(); paint(); showWishes(); resetCollection(); drawLibrary(); refreshReader();
    if (settings.dataset.panel === 'settingsPanel') {
      $('#panelTitle').textContent = t('Settings');
      $('#closePanel').setAttribute('aria-label',t(state.current?'Back to reading controls':'Back to books'));
    }
  }
  for (const radio of document.querySelectorAll('[name=language]')) radio.onchange = () => {
    prefs.language = radio.value; savePreferences(); localizeSettings();
  };
  for (const [id,change] of Object.entries({
    night:el=>{prefs.style.theme = el.checked?'night':'day';},
    defaultInk:el=>{prefs.style.ink = Number(el.value)/100;},
    shelfView:el=>{prefs.shelves = el.checked; drawLibrary();},
    turn:el=>{prefs.turn = el.value;}, speed:el=>{prefs.speed = el.valueAsNumber;},
    vibration:el=>{prefs.vibration = el.checked;}, rate:el=>{prefs.rate = el.valueAsNumber;},
  })) $('#'+id).oninput = e => {
    change(e.target); savePreferences(); paint(); if(e.target.type !== 'range') feedback();
  };
  $('#markRead').onclick = () => { state.current.read = !state.current.read; persist(state.current); paint(); };
  $('#favourites').onclick = () => { state.copies=false; state.favourites = !state.favourites; drawLibrary(); closePanel(); };
  $('#addMore').onclick = () => $('#bookFiles').click();
  for (const group of document.querySelectorAll('.group,#language')) group.addEventListener('toggle',()=>{
    if(group.open && settings.open) group.scrollIntoView({block:'nearest'});
  });
  localizeSettings();
  return function openSettings(audio=false) {
    const reader = !!state.current;
    settings.classList.toggle('collection-settings', !reader);
    $('#defaultStyle').hidden = reader;
    $('#bookSettings').hidden = !reader;
    $('#librarySettings').hidden = reader;
    resetCollection();
    if(reader) $('#readingGroup').removeAttribute('name');
    else $('#readingGroup').name='settingsGroup';
    $('#readingGroup').open = true;
    $('#audioGroup').open = audio;
    $('#readHere').hidden = !reader;
    $('#readingSettings').hidden = state.current?.format==='pdf';
    paint();
  };
}
