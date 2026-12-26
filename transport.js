'use strict';
let ready,streamPort,serial=0,audioQueued=false,lastReport=0,levels=new Float32Array(22),knownFiles=new Set(),pendingPlay=false;
function reportSound(m){
 if(m.probeId){if(activeProbe?.id===m.probeId)activeProbe.analyze(m.pcm);return}
 if(m.captureId){recorded(m);return}
 if(!playing||m.serial!==serial)return;
 if(m.end){stop();return}
 playbackStats.underruns=m.underruns;playbackStats.depth=m.depth;
 head=m.head;lastReport=performance.now();
 for(let i=0;i<22;i++)levels[i]=Math.max(m.peaks[i],levels[i]*.87)
}
const playbackStats={underruns:0,depth:5};
let outputPort;
function audioError(reason){
 activeProbe?.stop('Сбой аудио. Повторите замер.');
 stop();console.error('SLAP audio',reason);
 node?.disconnect();streamPort?.terminate();streamPort=outputPort=node=ready=null;knownFiles.clear();
 toast('Ошибка воспроизведения. Запустите ещё раз.')
}
// Request media volume on iOS before constructing or resuming Web Audio.
// Older Safari builds classify Web Audio alone as ambient sound.
let mediaAnchor;
function mediaMode(capture=false){
 if(!appleMobile)return;
 const kind=capture?'play-and-record':'playback';
 try{
  if(navigator.audioSession){
   if(navigator.audioSession.type!==kind)navigator.audioSession.type=kind;
   if(navigator.audioSession.type===kind)return
  }
 }catch{}
 if(capture)return;
 if(!mediaAnchor){
  mediaAnchor=new Audio();
  mediaAnchor.loop=true;
  mediaAnchor.setAttribute('playsinline','');
  mediaAnchor.src=URL.createObjectURL(new Blob([wav(new Float32Array(SR))],{type:'audio/wav'}))
 }
 if(mediaAnchor.paused)mediaAnchor.play().catch(()=>{})
}
function finishCapture(){
 if(!appleMobile||recorder||pending||activeProbe)return;
 if(navigator.audioSession)mediaMode();
 if(!playing)mediaAnchor?.pause()
}
function audio(){
 mediaMode();
 const AudioAPI=window.AudioContext||window.webkitAudioContext;
 if(!AudioAPI)throw Error('Браузер без Web Audio. Откройте SLAP в Safari или Chrome.');
 if(!ac){
  ac=new AudioAPI({sampleRate:SR,latencyHint:'interactive'});
  ac.addEventListener?.('sinkchange',routeChanged);
  ac.onstatechange=()=>{if(ac.state==='interrupted')resumeAudio()}
 }
 const resumed=ac.resume();
 ready??=(async()=>{
  if(ac.audioWorklet)try{
   await ac.audioWorklet.addModule('output.js');
   node=new AudioWorkletNode(ac,'slap-output',{numberOfInputs:1,numberOfOutputs:1,outputChannelCount:[2]});
   outputPort=node.port;outputPort.onmessage=e=>reportSound(e.data);
   node.onprocessorerror=audioError;
  }catch(e){console.warn('Резервный вывод',e)}
  if(!outputPort){
   let render=new BufferedOutput(reportSound);
   node=ac.createScriptProcessor(2048,1,2);
   node.onaudioprocess=e=>render.fill(e.outputBuffer.getChannelData(0),e.outputBuffer.getChannelData(1),[e.inputBuffer.getChannelData(0)]);
   outputPort={postMessage:m=>render.control(m)}
  }
  streamPort=new Worker('render.js');
  streamPort.onerror=audioError;
  streamPort.onmessage=({data:m})=>{
   if(m.error)audioError(m.error);
   else if(m.trace)pluginWindows.get(s.mixer[m.bus]?.slots[m.slot])?.scope?.(m.values)
  };
  const link=new MessageChannel();
  outputPort.postMessage({input:link.port1},[link.port1]);
  streamPort.postMessage({output:link.port2},[link.port2]);
  node.connect(ac.destination)
 })();
 return Promise.all([resumed,ready])
}
function resumeAudio(){
 if(playing&&ac&&!document.hidden){
  if(appleMobile&&!recorder&&!pending&&(!navigator.audioSession?mediaAnchor?.paused:navigator.audioSession.type!=='playback'))mediaMode();
  if(ac.state!=='running')ac.resume().catch(()=>{})
 }
}
document.addEventListener('visibilitychange',resumeAudio);
window.addEventListener('pageshow',resumeAudio);
window.addEventListener('pointerdown',resumeAudio,{passive:true});
function resetAssets(){knownFiles.clear();streamPort?.postMessage({kind:'clear'})}
function loopRegion(){return !recorder&&!pending&&range&&range[1]-range[0]>=480?range:null}
function sendSong(reset=false,mixerOnly=false){
 if(!streamPort)return;
 if(!mixerOnly)for(let l of s.lanes)for(let c of l.clips)if(!knownFiles.has(c.file)){
  const a=files.get(c.file),pcm=a.pcm.slice();
  streamPort.postMessage({kind:'file',name:c.file,pcm,ch:a.ch},[pcm.buffer]);knownFiles.add(c.file)
 }
 streamPort.postMessage({song:mixerOnly?null:s,busSettings:mixerOnly?s.mixer:null,reset,click:on('metro'),loop:loopRegion(),recording:!!recorder||!!pending})
}
let dirtySong=false;
function syncSound(mixerOnly=false){
 if(!playing)return;
 if(!mixerOnly)dirtySong=true;
 if(audioQueued)return;
 audioQueued=true;requestAnimationFrame(()=>{audioQueued=false;if(playing)sendSong(false,!dirtySong);dirtySong=false})
}
function command(reset){
 lastReport=0;
 const message={serial:++serial,head,play:playing,reset,depth:recorder?5:Math.min(14,7+2*playbackStats.underruns)};
 outputPort?.postMessage(message);
 streamPort?.postMessage(message)
}
function transport(value,reset=false){
 if(value)activeProbe?.stop();
 playing=value;
 if(playing){sendSong(reset);tick()}
 command(false);
 if(!value){levels.fill(0);mediaAnchor?.pause()}
 for(let e of document.querySelectorAll('#play,[data-cmd="play"]')){icon(e,value?'pause':'play');e.title=value?'Пауза':'Воспроизведение'}
 needle();showLevels();updateLabels()
}
function seek(f){
 if(recorder||pending)return;
 head=cue=Math.round(clamp(f,0,limit-1));
 if(playing)command(true)
 needle();updateLabels();showLevels()
}
function stop(){
 token++;pending=0;pendingPlay=false;
 if(recorder){
  head=cue=Math.min(limit-1,Math.max(head,take?.end||0));
  const active=recorder;active.stopAt=head;recorder=null;stopPreview();
  active.stop()
 }
 $('rec').classList.remove('on');$('toast').hidden=true;$('toast').classList.remove('counting');
 head=cue;transport(false);follow()
}
function bindTransport(){
 $('play').onclick=async()=>{
  if(recorder||pending)return stop();
  if(playing){transport(false);return}
  if(pendingPlay)return;
  pendingPlay=true;
  let t=++token;
  try{
   await audio();if(t!==token)return;
   let r=loopRegion();
   if(r&&(head<r[0]||head>=r[1]))head=cue=r[0];
   if(!r&&head>=renderEnd(s))head=cue=0;
   transport(true,true)
  }catch(err){mediaAnchor?.pause();toast(err.message)}finally{pendingPlay=false}
 };
 $('stop').onclick=stop;$('home').onclick=()=>{seek(0);follow()};$('end').onclick=()=>{seek(duration(s));follow()};
 $('rec').onclick=async()=>{
  activeProbe?.stop();
  if(recorder||pending)return stop();
  let current=++token;pending=1;$('rec').classList.add('on');
  let stream;
  try{
   if(on('count')){transport(false);cue=head}
   await audio();if(token!==current)return;
   if(on('count'))for(let i=3;i>0;i--){
    countClick();$('toast').classList.add('counting');
    toast('До записи   ·   '+i);await new Promise(r=>setTimeout(r,1000));if(token!==current)return
   }
   $('toast').hidden=true;$('toast').classList.remove('counting');
   mediaMode(true);
   stream=await recordSource();
   if(token!==current){stream.getTracks().forEach(t=>t.stop());finishCapture();return}
   recorder=beginRecording(stream,voiceLane(),head);
   pending=0;
   if(playing&&!range){sendSong(false,true)}else transport(true,true)
  }catch(e){stream?.getTracks().forEach(t=>t.stop());stop();stopPreview();finishCapture();toast(micId?'Микрофон недоступен. Выберите другой вход кнопкой микрофона.':'Микрофон недоступен. Проверьте разрешение.')}
 };
 for(let id of ['count','metro','snap'])$(id).onclick=()=>{toggle(id);syncSound()};
 $('range').onclick=()=>{if(!toggle('range'))range=null;else toast('Проведите по линейке сверху');refresh()};
 $('undo').onclick=()=>restore(undo,redo);$('redo').onclick=()=>restore(redo,undo)
}
function job(data,progress=()=>{}){
 return new Promise((resolve,reject)=>{
  const w=new Worker('jobs.js');
  const fail=m=>{w.terminate();reject(Error(m))};
  w.onerror=e=>fail(e.message||'Ошибка фоновой обработки');
  w.onmessage=({data:r})=>{
   if(r.error)return fail(r.error);
   if(r.percent!=null)return progress(r.percent);
   w.terminate();resolve(r.result)
  };
  if(data.job!=='open'){
   data.files=new Map();
   for(let l of data.song.lanes)for(let c of l.clips){
    let {pcm,ch,original,data:bytes}=files.get(c.file);
    data.files.set(c.file,data.job==='save'?{data:bytes,original}:{pcm,ch})
   }
  }
  w.postMessage(data,data.bytes?[data.bytes]:[])
 })
}

