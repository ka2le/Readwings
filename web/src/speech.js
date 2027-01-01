import { preferences as prefs, savePreferences, t } from './preferences.js';

export function setupSpeech({pageText,pageOffset,mark,advance,openSettings,read,ready}) {
  const synth = window.speechSynthesis;
  const $ = id=>document.getElementById(id);
  const localVoices = () => synth?.getVoices().filter(v=>v.localService) || [];
  const voice = () => localVoices().find(v=>v.voiceURI===prefs.voice) || localVoices()[0];
  let session = 0, speaking = false, paused = false, startOffset, currentText = '';
  let base=0, stopAt=0, alarm, pendingSleep=false;
  const minutes=$('sleepTime').querySelector('input');
  function timer(value) {
    clearTimeout(alarm);
    stopAt=value ? Date.now()+60000*value : 0;
    $('setSleep').hidden=!!stopAt;
    $('sleepTime').hidden=$('clearSleep').hidden=!stopAt;
    if (stopAt) {
      minutes.value=value;
      alarm=setTimeout(()=>stop(true),value*60000);
    }
  }
  $('setSleep').onclick=()=>{timer(15); minutes.focus(); minutes.select();};
  $('clearSleep').onclick=()=>timer(0);
  minutes.onchange=()=>{
    if (minutes.value && minutes.checkValidity()) timer(minutes.valueAsNumber);
    else { minutes.reportValidity(); minutes.value=Math.max(1,Math.ceil((stopAt-Date.now())/60000)); }
  };
  function refresh() {
    const options = localVoices(), available = !!options.length;
    $('voice').replaceChildren(...options.map(v=>new Option(v.name+' · '+v.lang,v.voiceURI)));
    $('voice').value = voice()?.voiceURI || '';
    $('voice').parentElement.hidden = !available;
    $('rate').hidden = $('rate').previousElementSibling.hidden = !available;
    $('voiceError').hidden = available;
    $('voiceError').textContent = available ? '' : t('No local voice. Install a device voice, then retry.');
    $('speakQuote').hidden = $('sleepQuote').hidden = !available;
    $('readHere').textContent = available ? t('Read aloud') : t('Retry');
    $('readHere').hidden = !ready() || speaking;
    $('audioAction').hidden = $('audioGroup').hidden = !synth;
    $('pauseSpeech').textContent = t(paused?'Resume':'Pause');
  }
  function stop(keepPlace=false) {
    if (speaking) { session++; synth.cancel(); }
    if (!keepPlace) mark(null);
    timer(0); pendingSleep=false;
    speaking=false; paused=false; $('player').hidden=true; startOffset=undefined;
  }
  function error(label) {
    stop(); openSettings(); $('voiceError').hidden=false; $('voiceError').textContent=t(label);
  }
  function chunk(id) {
    if (session !== id || !speaking || paused) return;
    if (stopAt && Date.now()>=stopAt) return stop(true);
    if (!currentText.trim()) {
      advance().then(moved=>{
        if (id!==session) return;
        if (!moved) return stop(true);
        base=pageOffset(); currentText=pageText();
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
    const highlight=index=>{
      if (id!==session) return;
      const word=/\S+/.exec(part.slice(index));
      if (word) mark(base+index+word.index,word[0].length);
    };
    utterance.onstart=()=>highlight(0);
    utterance.onboundary=e=>{ if (e.name==='word') highlight(e.charIndex); };
    utterance.onend = () => {
      if (id!==session) return;
      base+=part.length; currentText=currentText.slice(part.length); chunk(id);
    };
    utterance.onerror=e=>{ if (id===session) error('Read aloud failed — '+e.error); };
    synth.speak(utterance);
  }
  function start(offset,sleep=false) {
    stop(); refresh();
    if (!voice()) { startOffset=offset; pendingSleep=sleep; openSettings(); return; }
    base=offset??pageOffset();
    currentText=pageText(offset);
    if (!currentText.trim()) return error('No readable text on this page.');
    if (sleep) timer(15);
    read(); speaking=true; $('player').hidden=false; refresh(); chunk(++session);
  }
  $('audioAction').onclick=()=>speaking ? openSettings() : start();
  $('readHere').onclick=()=>start(startOffset,pendingSleep);
  $('pauseSpeech').onclick=()=>{
    paused=!paused;
    if (paused) { session++; synth.cancel(); } else chunk(++session);
    refresh();
  };
  $('stopSpeech').onclick=()=>{stop(true);read();};
  $('voice').onchange=e=>{ prefs.voice=e.target.value; savePreferences(); };
  synth?.addEventListener('voiceschanged',refresh);
  window.addEventListener('pagehide',stop);
  refresh();
  return {start,stop,refresh};
}
