'use strict';
let micId='',take=null;
try{micId=localStorage.getItem('slapMic')||''}catch{}
function chooseMic(id){
 micId=id;
 try{if(id)localStorage.setItem('slapMic',id);else localStorage.removeItem('slapMic')}catch{}
}
function inputControls(parent){
 const devices=navigator.mediaDevices;
 el('b',parent,'Микрофон');const list=el('select',parent);
 list.id='micSource';list.setAttribute('aria-label','Микрофон');
 const info=el('small',parent);
 const permit=btn(parent,'Разрешить доступ к микрофонам',async()=>{
  permit.disabled=true;
  let probe;
  try{
   probe=await devices.getUserMedia({audio:true});
   await reload()
  }catch{info.textContent='Разрешите доступ к микрофону в настройках сайта.'}
  finally{probe?.getTracks().forEach(t=>t.stop());permit.disabled=false}
 });
 permit.hidden=true;
 async function reload(){
  list.replaceChildren(new Option('Системный по умолчанию',''));
  list.disabled=!!(recorder||pending);
  try{
   const inputs=(await devices.enumerateDevices()).filter(x=>x.kind==='audioinput'&&x.deviceId&&x.deviceId!=='default');
   inputs.forEach((v,i)=>list.add(new Option(v.label||'Микрофон '+(i+1),v.deviceId)));
   const known=inputs.some(x=>x.deviceId===micId);
   if(micId&&!known)list.add(new Option('Сохранённый микрофон',micId));
   list.value=micId;
   permit.hidden=list.disabled||inputs.some(x=>x.label);
   info.textContent=list.disabled?'Чтобы сменить вход, остановите запись.':!permit.hidden?'Разрешите доступ, чтобы увидеть названия устройств.':micId&&!known?'Микрофон не найден. Проверьте подключение.':'Выбор сохранится на этом устройстве.'
  }catch{info.textContent='Список микрофонов недоступен. Проверьте разрешения браузера.'}
 }
 const updateOffset=offsetControls(parent);updateOffset();
 list.onchange=()=>{chooseMic(list.value);updateOffset();reload()};
 devices?.addEventListener?.('devicechange',reload);
 modal.addEventListener('close',()=>devices?.removeEventListener?.('devicechange',reload),{once:true});
 reload();el('b',parent,'Дорожка для записи').style.marginTop='9px'
}
function recordSource(){
 const audio={autoGainControl:false,noiseSuppression:false,echoCancellation:false,latency:{ideal:.01}};
 if(micId)audio.deviceId={exact:micId};
 return navigator.mediaDevices.getUserMedia({audio})
}
function showTake(){
 layout();
 const row=rows.find(r=>r.l===take.lane),part=row?.parts.find(p=>p.id===take.layer);
 if(part&&(part.y<view.scrollTop+topY||part.y+part.h>view.scrollTop+H))
  view.scrollTop=Math.max(0,part.y+part.h-H+10);
 draw()
}
function startPreview(stream,lane,start){
 const source=ac.createMediaStreamSource(stream),meter=ac.createAnalyser();
 meter.fftSize=2048;source.connect(meter);
 take={source,meter,lane,start,end:start,layer:freeLayer(lane,start,start+1),peaks:[],samples:new Float32Array(meter.fftSize),last:0};
 showTake()
}
function preview(){
 const t=take,now=performance.now();
 if(!t||now-t.last<32)return;
 t.last=now;t.meter.getFloatTimeDomainData(t.samples);
 const end=Math.min(limit,head+Math.round(lastReport?clamp((now-lastReport)*SR/1000,0,1024):0));
 if(end<=t.start)return;
 t.end=end;
 // Store a peak every 5 ms, independent of the current timeline zoom.
 let peak=0;
 for(let i=0;i<t.samples.length;i++){
  const v=Math.abs(t.samples[i]);peak=Math.max(v,peak);
  const j=Math.floor((end-t.start-t.samples.length+i)/240);
  if(j>=0)t.peaks[j]=Math.max(t.peaks[j]||0,v)
 }
 $('level').style.transform='scaleX('+clamp(1+Math.log10(Math.max(.001,peak))/3,0,1)+')';
 if(t.lane.clips.some(c=>(c.layer||0)===t.layer&&c.start<end&&c.start+c.length>t.start)){
  t.layer=freeLayer(t.lane,t.start,end);showTake()
 }else if(endFrame-end<10*SR&&endFrame<limit)layout();
 draw()
}
function stopPreview(){
 if(!take)return;
 take.source.disconnect();take.meter.disconnect();take=null;layout();draw()
}

// Times are in seconds at the Web Audio boundary and in 48 kHz frames in SLAP.
// Rendering ahead in the worker is NOT part of the delay: capture begins in fill().
const captures=new Map(),latencyHistory=new Map();
function manualShift(){
 try{return clamp(Number(localStorage.getItem('slapShift:'+micId))||0,-300,500)}catch{return 0}
}
function deviceDelay(stream){
 const seconds=x=>Number.isFinite(x)&&x>=0&&x<=1?x:0;
 const input=seconds(stream.getAudioTracks()[0].getSettings?.().latency)||.010;
 const base=seconds(ac.baseLatency),out=seconds(ac.outputLatency);
 // ScriptProcessorNode queues its input and output on the main thread.
 const fallback=node.bufferSize?2*node.bufferSize/SR:0;
 return Math.round(SR*Math.min(1,input+base+out+fallback))
}
function offsetControls(parent){
 const line=el('label',parent,'Поправка, мс'),r=el('input',line),v=el('span',line);
 Object.assign(r,{type:'range',min:-300,max:500,step:1,id:'micShift',disabled:!!(pending||recorder)});
 const note=el('small',parent);
 const update=()=>{
  const delta=Number(r.value),auto=latencyHistory.get(micId);
  v.textContent=(delta>0?'+':'')+delta;
  note.textContent=(auto==null?'Задержка оценивается при записи.':'Последняя оценка  ·  '+Math.round(auto/48)+' мс.')+
   ' Плюс сдвигает дубль левее, минус уменьшает компенсацию.'
 };
 r.oninput=()=>{try{localStorage.setItem('slapShift:'+micId,r.value)}catch{}update()};
 r.ondblclick=()=>{r.value=0;r.oninput()};
 const reset=btn(parent,'Только автокомпенсация',r.ondblclick);reset.disabled=r.disabled;
 return ()=>{r.value=manualShift();update()}
}
function beginRecording(stream,target,start){
 const id=uid(),track=stream.getAudioTracks()[0];
 const channels=track.getSettings?.().channelCount>=2&&!node.bufferSize?2:1;
 const active={id,stream,target,origin:files,chunks:[],peak:0,frames:0,channels,start,shift:manualShift(),mic:micId,
  stop(){
   this.stopped=token;
   outputPort?.postMessage({finish:id});
   stream.getTracks().forEach(t=>t.stop());finishCapture();
   this.timeout=setTimeout(()=>finishRecording(this),1200)
  }
 };
 startPreview(stream,target,start);
 take.source.connect(node);
 captures.set(id,active);
 active.delay=deviceDelay(stream);
 outputPort.postMessage({capture:{id,channels}});
 track.onended=()=>{if(recorder===active)stop()};
 return active
}
function recorded(m){
 const a=captures.get(m.captureId);
 if(!a)return;
 if(m.frames){
  if(!a.frames){
   a.start=m.start;
   if(!a.stopped)a.delay=deviceDelay(a.stream);
   if(recorder===a&&take)take.start=a.start
  }
  const chunk=m.pcm.subarray(0,m.frames*a.channels);
  for(let i=0;i<chunk.length;i++)a.peak=Math.max(a.peak,Math.abs(chunk[i]));
  a.chunks.push(chunk);a.frames+=m.frames
 }
 if(m.done)finishRecording(a)
}
function finishRecording(a){
 if(!captures.delete(a.id))return;
 clearTimeout(a.timeout);
 if(!a.frames||a.origin!==files)return;
 const {target,channels}=a;
 latencyHistory.set(a.mic,a.delay);
 const shift=clamp(a.delay+Math.round(a.shift*48),0,SR);
 // At project zero preserve the full take in the WAV and use a non-destructive trim.
 const start=Math.max(0,a.start-shift),offset=a.frames>shift-a.start+480?Math.max(0,shift-a.start):0;
 try{
  const data=waveStorage(a.frames,channels),pcm=new Int16Array(data.buffer,44);
  // Some browser resamplers overshoot unity. Use one scale for the entire take,
  // never per-buffer normalization or hard clipping of individual peaks.
  const scale=32767/Math.max(1,a.peak);
  let i=0;
  for(const block of a.chunks)for(let j=0;j<block.length;j++)pcm[i++]=Math.round(block[j]*scale);
  insertAudio(data,'Дубль '+pad(target.clips.length+1),start,true,target,null,offset);
  if(a.stopped===token&&!playing&&!recorder&&a.stopAt===head){
   seek(start+a.frames-offset);follow()
  }
 }catch(e){toast('Не удалось сохранить дубль. '+e.message)}
}
