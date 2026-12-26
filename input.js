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
// A measurement is the full round-trip correction. Never add deviceDelay or
// the previous manual shift to it. Only persist identifiable device pairs.
let activeProbe=null,routeRevision=0;
const sessionDelays=new Map();
function routeChanged(){
 routeRevision++;
 sessionDelays.clear();
 document.getElementById('micShift')?.dispatchEvent(new Event('routechange'));
 if(activeProbe?.sounding)activeProbe.stop('Сменилось аудиоустройство. Повторите замер.')
}
navigator.mediaDevices?.addEventListener?.('devicechange',routeChanged);
window.addEventListener('pagehide',()=>activeProbe?.stop());
document.addEventListener('visibilitychange',()=>{if(document.hidden)activeProbe?.stop('Измерение остановлено')});
function delayProfile(id=micId){
 let p=sessionDelays.get(id);
 if(!p)try{p=JSON.parse(localStorage.getItem('slapDelay:'+id))}catch{}
 return Number.isInteger(p?.ms)&&p.ms>=0&&p.ms<=850&&typeof p.key==='string'?p:null
}
function setProfile(p){
 sessionDelays.delete(micId);
 const name='slapDelay:'+micId;
 try{
  localStorage.removeItem(name);
  if(!p)return;
  if(p.persistent){localStorage.setItem(name,JSON.stringify(p));return}
 }catch{}
 if(p)sessionDelays.set(micId,{...p,persistent:false})
}
async function captureRoute(stream){
 const t=stream.getAudioTracks()[0],input=t.getSettings?.().deviceId||micId;
 const mic=t.label||input;
 let devices=[];
 try{devices=await navigator.mediaDevices.enumerateDevices()}catch{}
 const out=devices.find(d=>d.kind==='audiooutput'&&d.deviceId===(ac.sinkId||'default'));
 const speaker=out?.label?.trim()||'';
 const known=!!(mic&&speaker&&!/^(default|system default|по умолчанию)$/i.test(speaker));
 const key=JSON.stringify([input,mic,speaker,ac.sinkId||'',node.bufferSize||0,ac.sampleRate]);
 return {key,persistent:known,output:speaker||'Системный выход',input:t.label||'Микрофон'}
}
function matchDelay(a){
 const profile=delayProfile(a.mic);
 if(!profile?.enabled)return;
 const rev=routeRevision;
 captureRoute(a.stream).then(route=>{
  if(rev===routeRevision&&profile.key===route.key&&captures.has(a.id))a.measured=profile.ms
 }).catch(()=>{})
}
function delaySignal(){
 const rate=SR,starts=[800,1770,2790,3750,4800].map(t=>Math.round(t*rate/1000));
 const signal=new Float32Array(Math.round(rate*.02)),pcm=new Float32Array(6*rate);
 for(let i=0;i<signal.length;i++){
  const x=i/signal.length;
  signal[i]=.18*Math.sin(Math.PI*x)**2*Math.sin(2*Math.PI*.02*(680*x+1500*x*x))
 }
 for(const start of starts)pcm.set(signal,start);
 return {signal,starts,rate,pcm}
}
async function checkDelay(status,progress,done){
 if(activeProbe||playing||pendingPlay||recorder||pending||captures.size){
  done('Сначала остановите воспроизведение и запись.');return
 }
 const id=uid();
 let stream,source,worker,watch,timeout;
 function stop(message='Измерение остановлено',result){
  if(activeProbe?.id!==id)return;
  activeProbe=null;clearTimeout(timeout);clearInterval(watch);
  worker?.terminate();source?.disconnect();stream?.getTracks().forEach(t=>t.stop());
  outputPort?.postMessage({cancelProbe:id});finishCapture();done(message,result)
 }
 const task=activeProbe={id,stop};
 timeout=setTimeout(()=>stop('Нет ответа от аудиоустройства. Повторите замер.'),30000);
 try{
  status('Подключение микрофона…');
  await audio();if(activeProbe!==task)return;
  mediaMode(true);
  stream=await recordSource();
  if(activeProbe!==task){stream.getTracks().forEach(t=>t.stop());finishCapture();return}
  stream.getAudioTracks()[0].onended=()=>stop('Микрофон отключён.');
  await ac.resume();
  if(activeProbe!==task)return;
  const route=await captureRoute(stream);
  if(activeProbe!==task)return;
  const {signal,starts,rate,pcm}=delaySignal();
  worker=new Worker('latency.js');
  worker.onerror=()=>stop('Ошибка анализа. Обновите страницу и повторите замер.');
  worker.onmessage=({data})=>{
   if(data.error){stop(data.error);return}
   stop('Совпало '+data.matched+' из 5  ·  разброс '+data.spread+' мс',{...route,ms:data.ms,enabled:true,revision:routeRevision})
  };
  task.analyze=returned=>{
   clearInterval(watch);progress(1);status('Сравнение сигналов…');
   worker.postMessage({pcm:returned,signal,starts,rate},[returned.buffer])
  };
  source=ac.createMediaStreamSource(stream);source.connect(node);
  task.sounding=true;
  const now=ac.currentTime;
  status('Идёт замер  ·  '+route.output);
  watch=setInterval(()=>progress(Math.min(1,(ac.currentTime-now)/6)),100);
  clearTimeout(timeout);timeout=setTimeout(()=>stop('Аудиопоток прервался. Повторите замер.'),11000);
  outputPort.postMessage({probe:{id,pcm}},[pcm.buffer])
 }catch(e){
  stop(e.name==='NotAllowedError'?'Разрешите сайту доступ к микрофону.':'Проверьте выбранный микрофон и аудиовыход.')
 }
}
function offsetControls(parent){
 const line=el('label',parent,'Поправка, мс'),r=el('input',line),v=el('span',line);
 Object.assign(r,{type:'range',min:-300,max:500,step:1,id:'micShift',disabled:!!(pending||recorder)});
 const note=el('small',parent);
 const reset=btn(parent,'Только автокомпенсация',()=>{
  r.value=0;r.oninput()
 });
 const saved=btn(parent,'',()=>{
  const p=delayProfile();if(!p)return;
  setProfile({...p,enabled:!p.enabled});update()
 });
 const expand=btn(parent,'Проверить задержку Bluetooth',()=>{
  panel.hidden=!panel.hidden;expand.setAttribute('aria-expanded',!panel.hidden);
  if(panel.hidden)activeProbe?.stop();
  else panel.scrollIntoView({block:'nearest'})
 },'on');
 expand.setAttribute('aria-expanded','false');
 const panel=el('div',parent,'','delayPanel');panel.hidden=true;
 el('small',panel,'Выберите Bluetooth-наушники для вывода звука в системе. Снимите их, поднесите один наушник к выбранному микрофону и установите умеренную громкость.');
 const info=el('div',panel);info.setAttribute('aria-live','polite');
 const meter=el('progress',panel);meter.max=1;meter.hidden=true;
 const apply=btn(panel,'',()=>{
  if(!result||result.revision!==routeRevision){
   apply.hidden=true;info.textContent='Устройства изменились. Повторите замер.';return
  }
  setProfile(result);apply.hidden=true;update();
  info.textContent='Применено  ·  '+result.ms+' мс. Компенсация начнёт действовать со следующего дубля.';
 },'primary');
 const run=btn(panel,'Начать замер',()=>{
  if(activeProbe){activeProbe.stop();return}
  result=null;apply.hidden=true;meter.value=0;meter.hidden=false;
  run.textContent='Остановить замер';
  checkDelay(text=>info.textContent=text,t=>meter.value=t,(message,data)=>{
   result=data;run.textContent='Измерить ещё раз';meter.hidden=true;apply.hidden=!data;
   info.textContent=message;
   if(data){
    const value=el('strong',info,data.ms+' мс');info.prepend(value);
    el('small',info,data.output+' → '+data.input);
    el('small',info,data.persistent?'Замер заменит ручную и автоматическую поправку для этой пары устройств.':'Браузер не показал имя выхода. Замер действует в этой вкладке до смены устройства. При переключении наушников повторите его.');
    apply.textContent='Применить  ·  '+data.ms+' мс';panel.scrollIntoView({block:'nearest'})
   }
   update()
  })
 });
 let result;
 function clear(){
  result=null;apply.hidden=true;run.textContent='Начать замер';
  info.textContent='5 сигналов  ·  6 секунд. Тест не добавится в проект.'
 }
 function update(){
  const delta=Number(r.value),auto=latencyHistory.get(micId),profile=delayProfile();
  v.textContent=(delta>0?'+':'')+delta;
  reset.disabled=saved.disabled=expand.disabled=r.disabled;
  saved.hidden=!profile;
  if(profile){
   saved.textContent=(profile.enabled?'✓ Замер включён':'Включить замер')+'  ·  '+profile.ms+' мс';
   saved.classList.toggle('on',profile.enabled);saved.setAttribute('aria-pressed',profile.enabled)
  }
  note.textContent=profile?.enabled?
   profile.output+' → '+profile.input+'  ·  '+profile.ms+' мс. '+(profile.persistent?'Только для этой пары устройств. ':'До смены устройства или закрытия вкладки. ')+'Изменение ползунка выключит замер.':
   (auto==null?'Задержка оценивается при записи.':'Последняя оценка  ·  '+Math.round(auto/48)+' мс.')+
   ' Плюс сдвигает дубль левее, минус уменьшает компенсацию.'
 }
 r.oninput=()=>{
  const p=delayProfile();if(p?.enabled)setProfile({...p,enabled:false});
  try{localStorage.setItem('slapShift:'+micId,r.value)}catch{}update()
 };
 r.addEventListener('routechange',()=>{
  if(result){result=null;apply.hidden=true;info.textContent='Устройства изменились. Повторите замер.'}
  update()
 });
 r.ondblclick=()=>{r.value=0;r.oninput()};
 return ()=>{activeProbe?.stop();clear();r.value=manualShift();update()}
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
 captures.set(id,active);matchDelay(active);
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
 const shift=a.measured!=null?Math.round(a.measured*SR/1000):clamp(a.delay+Math.round(a.shift*48),0,SR);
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
