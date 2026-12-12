import { preferences as prefs, savePreferences, t } from './preferences.js';

export function setupSpeech({pageText,advance,openSettings,read,ready}) {
  const synth = window.speechSynthesis;
  const $ = id=>document.getElementById(id);
  const localVoices = () => synth?.getVoices().filter(v=>v.localService) || [];
  const voice = () => localVoices().find(v=>v.voiceURI===prefs.voice) || localVoices()[0];
  let session = 0, speaking = false, paused = false, startOffset, currentText = '';
  function refresh() {
    const options = localVoices(), available = !!options.length;
    $('voice').replaceChildren(...options.map(v=>new Option(v.name+' · '+v.lang,v.voiceURI)));
    $('voice').value = voice()?.voiceURI || '';
    $('voice').parentElement.hidden = !available;
    $('rate').hidden = $('rate').previousElementSibling.hidden = !available;
    $('voiceError').hidden = available;
    $('voiceError').textContent = available ? '' : t('No local voice. Install a device voice, then retry.');
    $('speakQuote').hidden = !available;
    $('readHere').textContent = available ? t('Read aloud') : t('Retry');
    $('readHere').hidden = !ready() || speaking;
    $('audioAction').hidden = $('audioGroup').hidden = !synth;
    $('pauseSpeech').textContent = t(paused?'Resume':'Pause');
  }
  function stop() {
    if (speaking) { session++; synth.cancel(); }
    speaking=false; paused=false; $('player').hidden=true; startOffset=undefined;
  }
  function error(label) {
    stop(); openSettings(); $('voiceError').hidden=false; $('voiceError').textContent=t(label);
  }
  function chunk(id) {
    if (session !== id || !speaking || paused) return;
    if (!currentText.trim()) {
      advance().then(moved=>{
        if (id!==session) return;
        if (!moved) return stop();
        currentText=pageText();
        if (!currentText.trim()) return error('No readable text on this page.');
        chunk(id);
      }).catch(()=>{ if (id===session) error('No readable text on this page.'); });
      return;
    }
    const match = currentText.match(/^([\s\S]{1,175}(?:\s|$)|[\s\S]{1,175})/);
    const part = match[1], utterance = new SpeechSynthesisUtterance(part);
    const chosen = voice();
    if (!chosen) return error('No local voice. Install a device voice, then retry.');
    utterance.voice=chosen; utterance.lang=chosen.lang; utterance.rate=prefs.rate;
    utterance.onend = () => {
      if (id!==session) return;
      currentText=currentText.slice(part.length); chunk(id);
    };
    utterance.onerror=e=>{ if (id===session) error('Read aloud failed — '+e.error); };
    synth.speak(utterance);
  }
  function start(offset) {
    stop(); refresh();
    if (!voice()) { startOffset=offset; openSettings(); return; }
    currentText=pageText(offset);
    if (!currentText.trim()) return error('No readable text on this page.');
    read(); speaking=true; $('player').hidden=false; refresh(); chunk(++session);
  }
  $('audioAction').onclick=()=>speaking ? openSettings() : start();
  $('readHere').onclick=()=>start(startOffset);
  $('pauseSpeech').onclick=()=>{
    paused=!paused;
    if (paused) { session++; synth.cancel(); } else chunk(++session);
    refresh();
  };
  $('stopSpeech').onclick=()=>{stop();read();};
  $('voice').onchange=e=>{ prefs.voice=e.target.value; savePreferences(); };
  synth?.addEventListener('voiceschanged',refresh);
  window.addEventListener('pagehide',stop);
  refresh();
  return {start,stop,refresh};
}
