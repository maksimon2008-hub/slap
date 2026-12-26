'use strict';
const $=id=>document.getElementById(id),view=$('view'),canvas=$('wave'),ctx=canvas.getContext('2d'),modal=$('modal'),box=modal.querySelector('section');
const paths={
 newFile:'M5 3h10l4 4v14H5z M14 3v6h5 M9 14h6m-3-3v6',
 help:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M9 9a3 3 0 1 1 5 2l-2 2v1m0 3h.01',
 import:'M12 2v13m-5-5 5 5 5-5M4 13v7h16v-7',count:'M21 14a9 9 0 1 0-18 0 9 9 0 1 0 18 0M12 14V9M9 2h6m-3 0v3m6 2 2-2',
 pen:'M4 16 17 3l4 4L8 20l-5 1zM14 6l4 4',mix:'M5 3v18M12 3v18M19 3v18M2 9h6m1 6h6m1-8h6',
 mic:'M8 6a4 4 0 1 1 8 0v6a4 4 0 0 1-8 0zM5 11a7 7 0 0 0 14 0m-7 7v4',
 select:'M8 4H4v4m0 8v4h4m8 0h4v-4m0-8V4h-4M12 4h.1M4 12h.1M12 20h.1M20 12h.1',power:'M12 2v9M6 5a9 9 0 1 0 12 0',
 add:'M12 5v14M5 12h14',folder:'M2 19V5h7l3 3h10v11z M3 12h18',save:'M4 3h13l4 4v14H4z M8 3v6h8V3M8 21v-8h9v8',export:'M12 16V3M7 8l5-5 5 5M4 14v7h16v-7',palette:'M12 2a10 10 0 1 0 0 20q4-1 1-5t4-3C25 15 23 2 12 2M8 8h1m4-2h1m3 4h1M6 13h1',
 undo:'M9 5l-6 6 6 6M3 11h11q7 0 7 8',redo:'M15 5l6 6-6 6m6-6H10q-7 0-7 8',audio:'M3 10v4m4-8v12m5-15v18m5-15v12m4-8v4',split:'M12 2v20M8 7H3v10h5m8 0h5V7h-5',copy:'M9 9h12v12H9zM5 15H3V3h12v2',edit:'M3 3v18M12 3v18M21 3v18M1 8h4m5 7h4m5-6h4',delete:'M3 6h18M6 6l1 15h10l1-15M10 3h4',snap:'M4 4v10a8 8 0 0 0 16 0V4h-5v10a3 3 0 0 1-6 0V4zM4 9h5m6 0h5',range:'M7 4H4v16h3m10 0h3V4h-3M8 12h8',home:'M5 5v14M19 5L8 12l11 7z',end:'M19 5v14M5 5l11 7-11 7z',play:'M6 3l14 9-14 9z',pause:'M6 5h4v14H6zM14 5h4v14h-4z',stop:'M5 5h14v14H5z',rec:'M12 4a8 8 0 1 0 .1 0z',metro:'M3 21L10 3h4l7 18zM12 17l8-12M6 17h12'};
function icon(el,key){let label=el.textContent;el.innerHTML='<svg width="19" height="19" viewBox="0 0 24 24" fill="'+(['rec','play','stop','pause'].includes(key)?'currentColor':'none')+'" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="'+paths[key]+'"/></svg>';
 // A text node alone still leaves the SVG matching :only-child.
 if(label){const caption=document.createElement('span');caption.textContent=label;el.append(caption)}
}
document.querySelectorAll('[data-icon]').forEach(e=>icon(e,e.dataset.icon));
const el=(tag,parent,label='',cls='')=>{let a=document.createElement(tag);a.textContent=label;a.className=cls;parent.append(a);return a};
const btn=(parent,title,fn,cls='')=>{let e=el('button',parent,title,cls);e.onclick=fn;return e};
function dialog(title){activeProbe?.stop();modal.querySelector('h2').textContent=title;box.replaceChildren();if(!modal.open)modal.showModal()}
$('dismiss').onclick=()=>modal.close();
modal.addEventListener('close',()=>activeProbe?.stop());
function slider(parent,name,obj,k,min,max,step=1,fn=()=>{}){
 let label=el('label',parent,name),r=el('input',label),v=el('span',label);
 Object.assign(r,{type:'range',min,max,step,value:obj[k]});v.textContent=r.value;
 r.onpointerdown=remember;r.oninput=()=>{obj[k]=+r.value;v.textContent=r.value;Library.changed();fn();draw();syncSound()};return r
}
function edit(title,object,key,max=80,number=false){
 dialog(title);let r=el('input',box);r.type=number?'number':'text';r.value=object[key];r.maxLength=max;r.select();
 let ok=btn(box,'Применить',()=>{if(!r.value.trim())return;remember();object[key]=number?clamp(Math.round(+r.value),30,300):r.value.trim();modal.close();refresh()},'primary');
 r.onkeydown=e=>{if(e.key==='Enter')ok.click()}
}
let toastId;
function toast(m){$('toast').hidden=false;$('toast').textContent=m;clearTimeout(toastId);toastId=setTimeout(()=>$('toast').hidden=true,3400)}
window.onunhandledrejection=e=>toast(e.reason.message||String(e.reason));
let s=blank(),files=new Map(),head=0,cue=0,bus=1,selected=null,undo=[],redo=[],zoom=62,range=null,dirty=false,playing=false,engine,ac,node,recorder,pending=0,token=0;
const on=k=>$(k).classList.contains('on'),toggle=k=>$(k).classList.toggle('on');
const clock=f=>[Math.floor(f/SR/60),Math.floor(f/SR)%60,Math.floor(f/SR*100)%100].map(x=>String(x).padStart(2,'0')).join(':').replace(/:(\d\d)$/,'.$1');
function remember(){Library.changed();undo.push(structuredClone(s));if(undo.length>48)undo.shift();redo=[];$('undo').disabled=false;$('redo').disabled=true}
function restore(a,b){if(!a.length||recorder)return;b.push(s);s=a.pop();selected=autoSel=null;group.clear();Library.changed();refresh()}
function refresh(){
 $('project').replaceChildren();el('span',$('project'),s.name);icon(el('span',$('project')),'pen');$('tempo').textContent=s.bpm+' BPM';$('undo').disabled=!undo.length;$('redo').disabled=!redo.length;
 $('status').textContent=range?clock(range[0])+' – '+clock(range[1]):'48 кГц / 16 бит';
 if(autoSel&&!automationRows().some(a=>a.env===autoSel))autoSel=null;layout();actions();mixer();draw();syncSound()
}
function place(l,data,name,at,b){
 let a=asset(data),f=uid()+'.wav';if(at+a.n>limit)throw Error('Максимум 2 часа');
 files.set(f,a);let c=clip(f,name,at,a.n,b);c.layer=0;l.clips.push(c);autoSel=null;group.clear();selected=c;bus=b;return c
}
const appleMobile=/iPhone|iPad|iPod/.test(navigator.userAgent)||navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1;
if(appleMobile)$('session').removeAttribute('accept');
function download(blob,name,done=()=>{}){
 if(!appleMobile){saveDownload(blob,name);done();return}
 const file=new File([blob],name,{type:blob.type||'application/octet-stream'});
 dialog('Файл готов');el('p',box,name);
 btn(box,'Сохранить файл',()=>{saveDownload(blob,name);done();modal.close()},'primary');
 if(navigator.canShare?.({files:[file]}))btn(box,'Поделиться',async()=>{
  try{await navigator.share({files:[file],title:name});done();modal.close()}catch(e){if(e.name!=='AbortError')toast('Выберите «Сохранить файл»')}
 })
}
function saveDownload(blob,name){
 let a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download=name.replace(/[\\/:*?"<>|]/g,'_');a.click();setTimeout(()=>URL.revokeObjectURL(a.href),60000)
}
function change(data){
 drag=null;ctrlGroup=false;clipBoard=null;$('select').classList.remove('on');
 stop();resetAssets();closeWindows();autoSel=null;group.clear();view.scrollTop=0;s=data.s;files=data.files;head=cue=s.head||0;undo=[];redo=[];dirty=false;bus=1;selected=range=null;$('range').classList.remove('on');fit();refresh()
}
$('project').onclick=()=>edit('Название проекта',s,'name');
$('tempo').onclick=()=>tempoDialog();
$('open').onclick=()=>$('session').click();
async function openSession(f){
 if(f.size>536870912)throw Error('Лимит проекта 512 МБ');
 await Library.importProject(await job({job:'open',bytes:await readAudioBytes(f)}))
}
$('session').onchange=e=>{const f=e.target.files[0];e.target.value='';if(f)importFiles([f],true)};
const picker=$('music');
if(appleMobile)picker.removeAttribute('accept');
$('import').onclick=()=>picker.click();
async function readAudioBytes(file){
 if(!file.size)throw Error('Пустой файл');
 if(file.arrayBuffer)return file.arrayBuffer();
 return new Promise((ok,fail)=>{
  const reader=new FileReader();
  reader.onload=()=>ok(reader.result);reader.onerror=()=>fail(reader.error);
  reader.readAsArrayBuffer(file)
 })
}
async function decodeAudio(blob){
 const Offline=window.OfflineAudioContext||window.webkitOfflineAudioContext;
 const Context=window.AudioContext||window.webkitAudioContext;
 const read=(context,bytes)=>new Promise((ok,fail)=>context.decodeAudioData(bytes,ok,fail));
 const bytes=await readAudioBytes(blob);
 if(Offline)try{return await read(new Offline(2,1,SR),bytes)}catch{}
 let context=ac;
 try{
  context=context||new Context({sampleRate:SR});
  const buffer=await read(context,bytes.byteLength?bytes:await readAudioBytes(blob));
  if(buffer.sampleRate===SR)return buffer;
  const resampler=new Offline(Math.min(2,buffer.numberOfChannels),Math.ceil(buffer.duration*SR),SR);
  const source=resampler.createBufferSource();
  source.buffer=buffer;source.connect(resampler.destination);source.start();
  return await resampler.startRendering()
 }catch{throw Error('Не удалось прочитать аудио. Попробуйте WAV или MP3.')}
 finally{if(context&&context!==ac)context.close().catch(()=>{})}
}
function voiceLane(){let l=s.lanes[s.armed];return l?.voice?l:s.lanes.find(l=>l.voice)||lane('Вокал',true)}
async function decode(blob,name,at,voice,origin=s.id,target,dropLayer){
 const originalFiles=files;
 let a=await decodeAudio(blob);
 if(!a.length)throw Error('В файле нет звука');
 if(s.id!==origin||originalFiles!==files)throw Error('Проект уже сменился');
 const data=wav(a.getChannelData(0),a.numberOfChannels>1?a.getChannelData(1):null);
 insertAudio(data,name,at,voice,target,dropLayer)
}
function insertAudio(data,name,at,voice,target,dropLayer,offset=0){
 const frames=(data.length-44)/(2*data[22])-offset;
 let l=voice?s.lanes.find(l=>l.id===target.id)||target:
  (target&&s.lanes.includes(target)?target:s.lanes.find(l=>!l.voice&&!l.clips.length))||lane(name.slice(0,90),false);
 if(!s.lanes.includes(l)&&s.lanes.length>=512||at+frames>limit)throw Error('Превышен размер проекта');
 let layer=dropLayer??freeLayer(l,at,at+frames);
 remember();if(!s.lanes.includes(l))s.lanes.push(l);
 let c=place(l,data,name,at,laneBus(l));c.offset=offset;c.length=frames;
 c.cross=!voice;c.layer=layer;c.sourceType=voice?'recording':'import';if(voice)s.armed=s.lanes.indexOf(l);
 refresh();let part=rows.find(r=>r.l===l).parts.find(p=>p.id===layer);view.scrollTop=Math.max(0,part.y+part.h-H+12)
}
let importing=false,importTarget=null;
async function importFiles(batch,project=false,target=null,at=head,layer){
 if(!batch.length)return;
 if(importing)return toast('Дождитесь окончания импорта');
 if(recorder||pending)return toast('Сначала завершите запись');
 if(batch.some(f=>/\.slapfx$/i.test(f.name))){
  if(!$('library').hidden||batch.length!==1)return toast('Откройте проект и перетащите один файл .slapfx на канал');
  return loadChannelFile(bus,batch[0])
 }
 const session=project||batch.some(f=>/\.slap$/i.test(f.name));
 if(session&&batch.length!==1)return toast('Откройте проект .slap отдельно от аудиофайлов');
 if(Library.busy)return;
 if(!session&&!$('library').hidden){
  await Library.create(batch[0].name.replace(/\.[^.]+$/,'')||'Новый проект');at=0;target=null
 }
 importing=true;
 const origin=s.id,library=files;
 let done=0,errors=[];
 try{
  if(session){
   toast('Открываю проект…');await openSession(batch[0]);return
  }
  for(const file of batch){
   if(origin!==s.id||library!==files)break;
   toast('Импорт  ·  '+file.name);
   try{
    await decode(file,file.name,at,false,origin,target,layer);
    done++;if(layer==null)target=null;else layer=undefined;
    if(!playing&&(atX(at)<left||atX(at)>W-20))view.scrollLeft=Math.max(0,at*zoom/SR-16)
   }catch(e){errors.push(file.name+' — '+e.message)}
  }
  if(errors.length)toast((done?'Добавлено '+done+'. ':'')+errors[0]);
  else if(done)toast(done===1?'Добавлено  ·  '+batch[0].name:'Добавлено дорожек  ·  '+done)
 }catch(e){toast(e.message||'Ошибка импорта')}
 finally{importing=false}
}
picker.onchange=()=>{
 const picked=Array.from(picker.files);picker.value='';
 const target=importTarget;importTarget=null;
 importFiles(picked,false,target)
};
picker.oncancel=()=>{importTarget=null};
picker.onpointerdown=()=>{importTarget=null};
const dropHint=$('dropAudio');
let dragDepth=0;
const placement=el('div',document.body,'','dropPosition');placement.hidden=true;
function dropLocation(e){
 if(!$('library').hidden)return null;
 const bounds=canvas.getBoundingClientRect();
 const p=pointer(e);
 if(e.clientX<bounds.left+left||p.x>=W||p.y<topY||p.y>=H||!p.row?.l)return null;
 return {...p,l:p.row.l,top:bounds.top,left:bounds.left}
}
function hideDrop(){dragDepth=0;dropHint.hidden=placement.hidden=true}
function fileDrag(e){return Array.from(e.dataTransfer?.types||[]).includes('Files')}
window.addEventListener('dragenter',e=>{
 if(!fileDrag(e))return;
 e.preventDefault();dragDepth++;dropHint.hidden=false
});
window.addEventListener('dragover',e=>{
 if(!fileDrag(e))return;
 e.preventDefault();e.dataTransfer.dropEffect='copy';
 const p=dropLocation(e);dropHint.hidden=!!p;placement.hidden=!p;
 if(p){
  let y=Math.max(topY,p.part.y-view.scrollTop),h=Math.min(H,p.part.y+p.part.h-view.scrollTop)-y;
  Object.assign(placement.style,{top:(p.top+y)+'px',left:(p.left+p.x)+'px',height:h+'px'});
  placement.classList.toggle('nearEdge',p.x>W-210);
  placement.dataset.name=p.l.name+'  ·  '+clock(p.f)
 }
});
window.addEventListener('dragleave',e=>{
 if(--dragDepth<=0||!e.relatedTarget&&!e.clientX&&!e.clientY)hideDrop()
});
window.addEventListener('dragend',hideDrop);
window.addEventListener('drop',e=>{
 e.preventDefault();hideDrop();
 const list=Array.from(e.dataTransfer.files);
 if(!list.length)return;
 if(document.querySelector('dialog[open]'))return toast('Закройте окно настроек перед импортом');
 const ch=e.target.closest?.('.channel');
 if(ch&&list.length===1&&/\.slapfx$/i.test(list[0].name))bus=[...ch.parentNode.children].indexOf(ch);
 const p=dropLocation(e);importFiles(list,false,p?.l,p?.f??head,p?.part.id)
});
function addLane(voice){
 if(s.lanes.length>=512)return toast('Достигнут предел дорожек');
 remember();let i=s.lanes.length;
 s.lanes.push(lane((voice?'Вокал ':'Дорожка ')+pad(i+1),voice));if(voice)s.armed=i;
 modal.close();refresh();view.scrollTop=rows[i].y-topY
}
function trackMenu(track){
 dialog('Добавить дорожку');
 const row=chainRow();
 chainButton(row,'Аудио','audio',()=>addLane(false),false,'stack');
 chainButton(row,'Вокал','mic',()=>addLane(true),false,'stack');
 if(track)chainButton(box,'Настройки · '+track.name,'settings',()=>laneMenu(track))
}
$('add').onclick=()=>trackMenu();
window.onbeforeunload=e=>{if(dirty||recorder||captures.size){e.preventDefault();e.returnValue=true}};


function clickAt(t){return t<1440?.25*Math.sin(TAU*1350*t/SR)*(1-t/1440)**4:0}
function countClick(){
 let b=ac.createBuffer(1,1440,SR),a=b.getChannelData(0);
 for(let i=0;i<a.length;i++)a[i]=clickAt(i);
 let sound=ac.createBufferSource();sound.buffer=b;sound.connect(ac.destination);sound.start()
}
const owner=()=>s.lanes.find(l=>l.clips.includes(selected));
function editClip(action){
 return ()=>{let l=owner();if(!l)return toast('Выберите клип на дорожке');action(selected,l)}
}
function selectedClips(){
 return group.size?[...group].filter(c=>c.file):selected?[selected]:[]
}
$('clip').onclick=()=>{
 const c=selectedClips()[0],l=c&&s.lanes.find(l=>l.clips.includes(c));
 if(l)clipSettings(c,l)
};
$('split').onclick=editClip((c,l)=>{
 let n=head-c.start;if(n<480||n>c.length-480)return toast('Поставьте курсор внутри клипа');
 remember();let d={...c,id:uid(),start:head,length:c.length-n,offset:c.offset+n,attack:0,release:Math.min(c.release,c.length-n)};
 c.length=n;c.release=0;c.attack=Math.min(n,c.attack);l.clips.splice(l.clips.indexOf(c)+1,0,d);selected=d;refresh()
});
function nextOffset(tracks,first,last){
 for(const t of tracks){
  t.blocks=[];
  for(const item of [...t.all].sort((a,b)=>a.start-b.start)){
   let end=item.start+item.length,previous=t.blocks.at(-1);
   if(previous&&previous.end>=item.start)previous.end=Math.max(previous.end,end);
   else t.blocks.push({start:item.start,end})
  }
 }
 let dt=last-first;
 while(dt<=limit-last){
  const before=dt;
  for(const {blocks,picked} of tracks)for(const item of picked){
   let lo=0,hi=blocks.length;
   while(lo<hi){
    let i=(lo+hi)>>1;
    if(blocks[i].end<=item.start+dt)lo=i+1;else hi=i
   }
   if(blocks[lo]&&blocks[lo].start<item.start+dt+item.length)dt=blocks[lo].end-item.start;
   if(dt>limit-last)return null
  }
  if(dt===before)return dt
 }
 return null
}
function locateCopy(at){
 seek(at);
 if(atX(at)<left||atX(at)>W-45)view.scrollLeft=Math.max(0,at*zoom/SR-(W-left)*.18);
 draw()
}
function editSelection(copy){
 if(recorder||pending||captures.size)return toast('Завершите запись');
 const multiple=group.size>0,items=multiple?group:new Set([selected||autoSel]);
 let first=limit,last=0,total=0;
 const tracks=[];
 function collect(all,lane,fx){
  const picked=all.filter(x=>items.has(x));
  if(!lane&&copy&&all.length+picked.length>4096)throw Error('Достигнут предел автоматизации');
  if(lane)total+=all.length+picked.length;
  if(!picked.length)return;
  tracks.push({picked,all,lane,fx});
  for(const x of picked){first=Math.min(first,x.start);last=Math.max(last,x.start+x.length)}
 }
 for(const l of s.lanes)collect(l.clips,l);
 try{
  for(const m of s.mixer)for(const fx of m.slots)if(fx?.automation)collect([fx.automation,...(fx.automationExtra||[])],null,fx)
 }catch(e){return toast(e.message)}
 if(!tracks.length)return;
 if(copy&&total>20000)return toast('Достигнут предел клипов');
 const dt=copy?nextOffset(tracks,first,last):0;
 if(dt===null)return toast('Нет свободного места до конца проекта');
 remember();point=-1;selected=autoSel=null;
 const copies=new Set();
 for(const {all,picked,lane,fx} of tracks){
  const result=copy?all.concat(picked.map(original=>{
   const item=structuredClone(original);item.start+=dt;if(lane)item.id=uid();
   copies.add(item);if(!multiple){if(lane)selected=item;else autoSel=item}
   return item
  })):all.filter(x=>!items.has(x));
  if(lane)lane.clips=result;
  else if(result.length){fx.automation=result[0];fx.automationExtra=result.slice(1)}
  else{delete fx.automation;delete fx.automationExtra}
 }
 group=multiple?copies:new Set();
 refresh();if(copy)locateCopy(first+dt)
}
$('del').onclick=()=>editSelection(false);
$('copy').onclick=()=>{
 if(group.size||autoSel)return editSelection(true);
 if(!selected||recorder||pending)return;
 const c=selected,l=owner();if(!l)return;
 dialog('Создать дубль');
 btn(box,'Вниз на той же дорожке',()=>{
  const below=(c.layer||0)+1;
  remember();
  for(const item of l.clips)if((item.layer||0)>=below)item.layer++;
  selected={...structuredClone(c),id:uid(),layer:below,cross:true};
  l.clips.push(selected);modal.close();refresh();locateCopy(c.start);
  const part=rows.find(r=>r.l===l).parts.find(p=>p.id===below);
  if(part.y+part.h>view.scrollTop+H)view.scrollTop=part.y+part.h-H
 });
 btn(box,'Вперёд на той же дорожке',()=>{modal.close();editSelection(true)})
};
$('help').onclick=()=>{
 dialog('SLAP Web 2.3.3');
 btn(box,'Горячие клавиши   ·   F1',shortcuts,'on');
 el('div',box,'Удерживайте номер канала или нажмите правую кнопку мыши для загрузки MAIN, выбора цвета и обмена файлами .slapfx. Нажмите на имя дорожки, чтобы привязать канал для записи.');
 for(let t of ['Откройте .slap с Android или добавьте аудио. Сохраните проект файлом для переноса на другое устройство. Изменения сохраняются в этом браузере автоматически. Нажмите SLAP слева вверху, чтобы вернуться к проектам.','Клик по линейке переносит курсор. Включите «Диапазон» и протяните по линейке для экспорта фрагмента. Ctrl + колесо меняет масштаб.','При перетаскивании держите Alt для движения без магнита. На сенсорном экране сначала удерживайте клип. Двойной клик открывает параметры. M и S на дорожке выключают звук или включают соло.','Пробел — запуск и пауза. Esc — стоп. R — запись нового дубля. Значок таймера включает отсчёт. M открывает микшер. Потяните регулятор вверх или вниз. Двойной щелчок сбрасывает параметр. Ctrl + S сохраняет проект.','У веб-версии собственная обработка звука. Звучание эффектов может отличаться от Android.'])el('div',box,t);let link=el('a',box,'MP3 · LAME / lamejs · LGPL');link.href='https://github.com/zhuker/lamejs';link.target='_blank';link.style.color=colors.ac
};
let clipBoard=null;
function copyItems(){
 const chosen=group.size?group:new Set([selected||autoSel]),entries=[];
 for(const lane of s.lanes)for(const c of lane.clips)if(chosen.has(c))entries.push({lane:lane.id,item:structuredClone(c)});
 for(const {fx,env,k,j} of automationRows())if(chosen.has(env))entries.push({k,j,type:fx.type,item:structuredClone(env)});
 if(!entries.length)return toast('Выберите клипы');
 clipBoard={library:files,entries};toast('Скопировано  ·  '+entries.length)
}
function pasteItems(){
 if(!clipBoard||clipBoard.library!==files)return toast('Скопируйте клипы в этом проекте');
 if(pending||recorder)return toast('Завершите запись');
 const entries=clipBoard.entries;
 const first=entries.reduce((t,e)=>Math.min(t,e.item.start),limit);
 const start=head,shift=start-first;
 const plans=[],counts=new Map();
 let total=s.lanes.reduce((n,l)=>n+l.clips.length,0);
 for(const e of entries){
  let c=structuredClone(e.item);c.start+=shift;
  if(c.start+c.length>limit)return toast('Достигнут предел проекта');
  if(e.lane!=null){
   const lane=s.lanes.find(l=>l.id===e.lane);
   if(!lane||!files.has(c.file))return toast('Исходная дорожка недоступна');
   if(++total>20000)return toast('Достигнут предел клипов');
   c.id=uid();plans.push({lane,c})
  }else{
   const fx=s.mixer[e.k].slots[e.j];
   if(fx?.type!==e.type)return toast('Исходный FX-слот изменился');
   let count=(counts.get(fx)??(fx.automation?1+(fx.automationExtra?.length||0):0))+1;
   if(count>4096)return toast('Достигнут предел автоматизации');
   counts.set(fx,count);plans.push({fx,c})
  }
 }
 remember();group.clear();autoSel=selected=null;point=-1;
 const layers=new Map();
 for(const {lane,c,fx} of plans){
  if(lane){
   const id=lane.id+'/'+c.layer;
   if(!layers.has(id)){
    const parts=plans.filter(p=>p.lane===lane&&p.c.layer===c.layer);
    const used=new Set(lane.clips.filter(o=>parts.some(p=>o.start<p.c.start+p.c.length&&p.c.start<o.start+o.length)).map(o=>o.layer||0));
    let layer=c.layer||0;while(used.has(layer))layer++;
    layers.set(id,layer)
   }
   c.layer=layers.get(id);lane.clips.push(c)
  }else if(!fx.automation)fx.automation=c;
  else (fx.automationExtra??=[]).push(c);
  if(plans.length>1)group.add(c);else if(lane)selected=c;else autoSel=c
 }
 if(plans.length>1&&!on('select'))ctrlGroup=true;
 $('select').classList.toggle('on',plans.length>1);
 refresh();locateCopy(start)
}
$('mix').onclick=()=>mixWindow?mixWindow.close():openMixer();
function splitCurve(a,n){
 let x=n/a.length,pts=a.points,i=pts.findIndex(p=>p[0]>=x);
 let y=wet({automation:a},a.start+n),left=structuredClone(pts.slice(0,i)),right=structuredClone(pts.slice(i)),p=left.at(-1);
 if(pts[i][0]!==x){
  let u=(x-p[0])/(pts[i][0]-p[0]),from=p[2]??0,to=p[3]??1,cut=from+u*(to-from);
  if(a.smooth){p[2]=from;p[3]=cut;right.unshift([x,y,cut,to])}
  else right.unshift([x,y])
 }
 left.push([x,y]);for(let p of left)p[0]/=x;for(let p of right)p[0]=(p[0]-x)/(1-x);
 const b={...a,start:a.start+n,length:a.length-n,points:right};a.length=n;a.points=left;return b
}
const splitAudio=$('split').onclick;
$('split').onclick=()=>{
 if(!autoSel)return splitAudio();
 let r=automationRows().find(a=>a.env===autoSel);if(!r)return;
 let {fx,env:a}=r,all=[fx.automation,...(fx.automationExtra||[])],i=all.indexOf(a),n=head-a.start;
 if(n<480||n>a.length-480)return toast('Поставьте курсор внутри автоматизации');
 if(all.length>=4096)return toast('Достигнут предел автоматизации');
 remember();point=-1;autoSel=splitCurve(a,n);all.splice(i+1,0,autoSel);
 fx.automation=all[0];fx.automationExtra=all.slice(1);refresh()
};
const presets={
 Default:['#0b110f','#111b18','#1c2924','#f0f7f1','#9aaba1','#b2f781','#72ddc3','#b2f781','#13200e'],
 Moon:['#101119','#181b25','#252b38','#f7f8ff','#adb5c6','#dee5f9','#99c2e9','#c6b3fc','#151925'],
 Neptune:['#06101f','#0c1b30','#152d46','#eff8ff','#8daec7','#42e8ee','#7baaff','#3fe0d2','#032434'],
 Breeze:['#e9f5f2','#f8fffc','#daede9','#132f32','#516b70','#00776b','#2671ad','#078470','#ffffff'],
 Solar:['#19100c','#241a14','#36281f','#fff6ee','#c6ad9d','#ffb556','#fb865b','#ffcb63','#2a160a'],
 Tokyo:['#180f22','#241a32','#382746','#fff0ff','#c3abc9','#ff74c9','#b49aff','#ff91c8','#230f1b']
};
const keys=['bg','panel','key','fg','sub','ac','beat','voice','on'];
function theme(p,save=true){
 if(p.length===6)p=[...p.slice(0,3),'#f0f7f1','#9aaba1',...p.slice(3),'#13200e'];
 if(p.length!==9||p.some(x=>!/^#[0-9a-f]{6}$/i.test(x)))p=presets.Default;
 keys.forEach((k,i)=>document.documentElement.style.setProperty('--'+k,colors[k]=p[i]));
 document.documentElement.style.colorScheme=p[3]===presets.Breeze[3]?'light':'dark';
 document.querySelector('meta[name=theme-color]').content=p[1];
 draw();if(save){try{localStorage.slapTheme=JSON.stringify(p)}catch{}mixer()}
}
$('theme').onclick=()=>{
 dialog('Оформление');
 let grid=el('div',box,'','choices');
 for(let [name,p] of Object.entries(presets)){
  let b=btn(grid,name,()=>{theme(p);$('theme').click()});b.style.background=p[1];b.style.color=p[5];b.style.border='1px solid '+p[6]+'66'
 }
 let previous=keys.map(k=>colors[k]);
 let preview=el('div',box,'','preview');
 for(let [name,key] of [['Бит','beat'],['Вокал','voice'],['Микшер','ac']]){
  let r=el('div',preview);el('b',r,name);r.style.color='var(--'+key+')';
  for(let i=0;i<32;i++)el('i',r).style.height=(key==='ac'?4+i*0.52:4+16*Math.sin(i*i+key.length)**2)+'px'
 }
 const custom=el('div',box,'','custom');
 const wheel=el('div',custom,'','wheel'),marker=el('i',wheel),options=el('div',custom,'','opts');
 wheel.title='Оттенок и насыщенность';
 const list=el('select',options);list.title='Элемент интерфейса';
 ['Фон','Микшер','Кнопки','Текст','Подписи','Акцент','Бит','Вокал','Текст акцента'].forEach((label,i)=>list.add(new Option(label,i)));
 list.value='5';
 let brightness=el('input',options);Object.assign(brightness,{type:'range',min:0,max:100,step:.1,title:'Яркость'});
 let row=el('div',options,'','row'),input=el('input',row),hex=el('b',row);input.type='color';input.title='Цвет RGB';
 let hue=0,sat=0;
 function render(){
  let c=colors[keys[list.value]];input.value=hex.textContent=c;
  let a=hue*Math.PI/180;
  marker.style.left=50+sat*50*Math.sin(a)+'%';marker.style.top=50-sat*50*Math.cos(a)+'%';marker.style.background=c;
  wheel.style.setProperty('--value',1-brightness.value/100)
 }
 function load(){
  let [r,g,b]=colors[keys[list.value]].slice(1).match(/../g).map(x=>parseInt(x,16)/255);
  let mx=Math.max(r,g,b),d=mx-Math.min(r,g,b);
  hue=d?((mx===r?(g-b)/d:mx===g?2+(b-r)/d:4+(r-g)/d)*60+360)%360:0;sat=mx?d/mx:0;
  brightness.value=100*mx;render()
 }
 function paint(value,save=true){let p=keys.map(k=>colors[k]);p[list.value]=value;theme(p,save)}
 function update(save){
  let toHex=n=>{let k=(n+hue/60)%6;return Math.round(2.55*brightness.value*(1-sat*Math.max(0,Math.min(k,4-k,1)))).toString(16).padStart(2,'0')};
  paint('#'+toHex(5)+toHex(3)+toHex(1),save);render()
 }
 wheel.onpointerdown=e=>{wheel.setPointerCapture(e.pointerId);wheel.onpointermove(e)};
 wheel.onpointermove=e=>{
  if(!wheel.hasPointerCapture(e.pointerId))return;let r=wheel.getBoundingClientRect();
  let x=(e.clientX-r.left)/r.width-.5,y=(e.clientY-r.top)/r.height-.5;
  hue=(Math.atan2(x,-y)*180/Math.PI+360)%360;sat=Math.min(1,Math.hypot(x,y)*2);update(false)
 };
 wheel.onlostpointercapture=()=>update(true);brightness.oninput=()=>update(false);brightness.onchange=()=>update(true);
 input.oninput=()=>{paint(input.value);load()};list.onchange=load;load();
 btn(box,'Отменить правки цвета',()=>{theme(previous);load()});
 btn(box,'Сбросить до Default',()=>{theme(presets.Default);$('theme').click()})
};
bindTransport();bindTimeline();
try{theme(JSON.parse(localStorage.slapTheme)||presets.Default)}catch{theme(presets.Default)}
fit();refresh();

if('serviceWorker' in navigator)navigator.serviceWorker.register('./sw.js',{updateViaCache:'none'}).catch(()=>console.warn('Автономный режим недоступен'));

const pitchLabels='C C♯ D D♯ E F F♯ G G♯ A A♯ B'.split(' ');
function keyLabel(root,mode){
 return root>=0&&root<12&&(mode===1||mode===2)?pitchLabels[root]+(mode===1?' Major':' Minor'):''
}
function tempoDialog(targetFx=null){
 dialog('Темп и тональность');
 let worker,alt=s.altBpm||0;
 const imported=new Set(),candidates=new Map(),targets=[];
 for(const l of s.lanes)for(const c of l.clips){
  if(c.sourceType==='import')imported.add(c.file);
  if(c.sourceType==='import'||(c.sourceType!=='recording'&&!l.voice&&!c.name.startsWith('Дубль ')))candidates.set(c.file,c.name)
 }
 const source=el('select',box);source.title='Исходник бита';
 for(const [id,name] of [...candidates].sort((a,b)=>imported.has(b[0])-imported.has(a[0])||files.get(b[0]).n-files.get(a[0]).n))source.add(new Option(name,id));
 if(selected&&candidates.has(selected.file))source.value=selected.file;
 if(!candidates.size){source.add(new Option('Импортируйте бит',''));source.disabled=true}
 const start=btn(box,'✦   AI Analyze',run,'on');start.disabled=!candidates.size;
 const output=el('div',box,'','analysisResult');output.setAttribute('aria-live','polite');
 const row=el('label',box,'BPM'),tempo=el('input',row);
 Object.assign(tempo,{type:'number',min:30,max:300,value:s.bpm,id:'tempoValue'});
 const change=btn(box,'',()=>{let x=+tempo.value;tempo.value=alt;alt=x;update()});
 tempo.oninput=()=>{alt=0;update()};
 const key=el('select',box);key.id='projectKey';key.title='Тональность';
 key.add(new Option('Без тональности','-1'));
 for(let j=0;j<2;j++)pitchLabels.forEach((v,i)=>key.add(new Option(keyLabel(i,j+1),i+j*12)));
 const modes=chainRow(),switches=[0,1].map(j=>btn(modes,'',()=>{key.value=+key.value%12+j*12;update()}));
 key.onchange=update;
 const destination=el('select',box);destination.title='Канал и слот Auto-Tune';
 s.mixer.forEach((m,k)=>m.slots.forEach((fx,i)=>{
  if(fx?.type!=='tune')return;
  destination.add(new Option((k?pad(k):'M')+' · '+channelName(k)+'  /  Auto-Tune '+pad(i+1),targets.length));
  targets.push({fx,k,i})
 }));
 destination.hidden=targets.length<2;
 const preferred=targets.findIndex(t=>t.fx===(targetFx||quickTarget?.f));
 destination.selectedIndex=preferred>=0?preferred:Math.max(0,targets.findIndex(t=>t.k===bus));
 const tune=btn(box,'Применить к Auto-Tune',()=>{
  const t=targets[destination.selectedIndex];
  if(+key.value<0||!t||s.mixer[t.k]?.slots[t.i]!==t.fx)return;
  remember();saveKey();t.fx.root=s.keyRoot;t.fx.scale=s.keyMode;
  modal.close();mixer();syncSound(true);draw();
  toast('Auto-Tune  ·  '+channelName(t.k)+'  ·  '+keyLabel(s.keyRoot,s.keyMode))
 },'primary');
 tune.hidden=!targets.length;
 const apply=btn(box,'Применить к проекту',()=>{
  const bpm=+tempo.value;
  if(!Number.isInteger(bpm)||bpm<30||bpm>300){tempo.focus();tempo.reportValidity();return}
  remember();s.bpm=bpm;s.altBpm=alt;saveKey();
  modal.close();refresh()
 },targets.length?'':'primary');
 el('small',box,targets.length?'Auto-Tune сохранит тональность в проекте и применит её к выбранному слоту. Темп останется прежним. Кнопка проекта меняет тональность и темп без изменения эффектов.':'Сохраните темп и тональность проекта. Тональность можно применить в окне Auto-Tune.');
 function saveKey(){
  const k=+key.value;s.keyRoot=k<0?-1:k%12;s.keyMode=k<0?0:1+Math.floor(k/12)
 }
 function update(){
  const k=+key.value;
  change.hidden=!alt;change.textContent='Альтернативный темп   ·   '+alt+' BPM';
  modes.hidden=k<0;tune.disabled=!!worker||k<0;
  switches.forEach((b,j)=>{
   b.textContent=keyLabel(k%12,j+1);b.disabled=!!worker;b.classList.toggle('on',Math.floor(k/12)===j)
  })
 }
 function reset(){
  output.textContent='';tempo.value=s.bpm;alt=s.altBpm||0;
  key.value=keyLabel(s.keyRoot,s.keyMode)?s.keyRoot+(s.keyMode-1)*12:-1;update()
 }
 function busy(){
  source.disabled=!!worker||!candidates.size;
  apply.disabled=tempo.disabled=key.disabled=change.disabled=destination.disabled=!!worker;
  start.textContent=worker?'Отменить анализ':'✦   AI Analyze';update()
 }
 function finish(){worker?.terminate();worker=null;busy()}
 modal.addEventListener('close',finish,{once:true});
 source.onchange=reset;reset();
 function run(){
  if(worker){finish();output.textContent='Анализ отменён';return}
  const a=files.get(source.value);
  if(!a?.pcm)return;
  reset();
  try{
   worker=new Worker('analysis.js');busy();output.textContent='Анализ   ·   0%';
   worker.onerror=()=>{finish();output.textContent='Не удалось запустить анализ'};
   worker.onmessage=({data:m})=>{
    if(m.percent!=null){output.textContent='Анализ   ·   '+m.percent+'%';return}
    finish();if(m.error){output.textContent=m.error;return}
    const r=m.result;
    if(r.bpm)tempo.value=r.bpm;
    alt=r.alternative||0;key.value=r.mode?r.root+(r.mode-1)*12:-1;update();
    const text=[r.bpm?r.bpm+' / '+alt+' BPM':'Темп не определён',keyLabel(r.root,r.mode)||'Тональность не определена'];
    output.textContent=text.join('   ·   ');
    if(r.uncertain)el('small',output,'Возможна также '+keyLabel(r.runnerUp.root,r.runnerUp.mode))
   };
   const n=Math.min(a.pcm.length,SR*100*a.ch),offset=Math.floor((a.pcm.length-n)/a.ch/2)*a.ch;
   const pcm=a.pcm.slice(offset,offset+n);worker.postMessage({pcm,ch:a.ch},[pcm.buffer])
  }catch{finish();output.textContent='Не удалось запустить анализ'}
 }
 if(targetFx&&candidates.size)run()
}
