'use strict';
Object.assign(paths,{
 keyboard:'M2 5h20v14H2zM5 9h.1m3.4 0h.1m3.4 0h.1m3.4 0h.1m3.4 0h.1M5 12h.1m3.4 0h.1m3.4 0h.1m3.4 0h.1m3.4 0h.1M8 15h8',
 share:'M8 11l8-5m-8 7 8 5M8 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 5a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 19a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
 paste:'M9 5H5v16h14V5h-4M9 3h6v5H9zM9 12h6m-6 4h6'
});
const master=$('master');
master.onclick=()=>{bus=0;openMixer();mixer()};
icon($('keys'),'keyboard');
function settingsTabs(vocal=false){
 dialog('Запись и вокал');
 const r=chainRow();
 btn(r,'Микрофон',()=>settingsTabs(),vocal?'':'on');
 btn(r,'Вокал',()=>settingsTabs(true),vocal?'on':'');
 if(!vocal){
  inputControls(box);
  s.lanes.forEach((l,i)=>{
   if(!l.voice)return;
   const ch=laneBus(l);
   btn(box,l.name+'   ·   '+pad(ch)+' '+channelName(ch),()=>{remember();s.armed=i;bus=ch;modal.close();refresh()},i===s.armed?'on':'')
  });
  btn(box,'＋ Новая вокальная дорожка',()=>addLane(true));return
 }
 for(const [key,name] of [['focus','Фокус вокала'],['compressor','Компрессия вокала'],['protect','Защита от перегрузки']]){
  const b=btn(box,name,()=>{remember();s[key]=!s[key];b.classList.toggle('on',s[key]);syncSound()},s[key]?'on':'')
 }
}
$('input').onclick=()=>settingsTabs();$('vocal').onclick=()=>settingsTabs(true);
function allClips(){
 group=new Set([...s.lanes.flatMap(l=>l.clips),...automationRows().map(r=>r.env)]);
 ctrlGroup=false;$('select').classList.add('on');selectItem(null)
}
function moveCursor(delta){
 if(recorder||pending)return;
 seek(Math.min(endFrame,head+delta));follow()
}
function nudgeItems(ms,items=group.size?[...group]:[selected||autoSel].filter(Boolean)){
 if(!items.length||recorder||pending)return;
 const dt=clamp(ms*48,-Math.min(...items.map(a=>a.start)),limit-Math.max(...items.map(a=>a.start+a.length)));
 if(!dt)return;
 remember();items.forEach(a=>a.start+=dt);refresh()
}
function toggleLane(key){
 const l=owner()||s.lanes[s.armed];if(!l)return;
 remember();l[key]=!l[key];refresh()
}
function escapeStudio(){
 if(recorder||pending||playing)return stop();
 if(on('select'))return $('select').click();
 if(pluginWindows.size||mixWindow){
  const w=[...pluginWindows.values(),mixWindow].filter(Boolean).sort((a,b)=>+b.style.zIndex- +a.style.zIndex)[0];
  return w.close()
 }
 stop()
}
const bindings=[
 ['Транспорт',[
  ['Space','Воспроизведение / пауза','play'],['Escape','Стоп / выход из выделения / закрыть окно',escapeStudio],
  ['KeyR','Запись / завершить дубль','rec'],['Home','В начало','home'],['End','В конец','end'],
  ['ArrowLeft','Назад на долю',()=>moveCursor(-60*SR/s.bpm)],['ArrowRight','Вперёд на долю',()=>moveCursor(60*SR/s.bpm)],
  ['KeyT','Метроном','metro'],['Shift+KeyT','Отсчёт перед записью','count'],['KeyB','Темп и тональность','tempo']
 ]],
 ['Монтаж',[
  ['Mod+KeyZ','Отменить','undo'],['Mod+Shift+KeyZ','Повторить','redo'],['Mod+KeyY','Повторить','redo'],
  ['Mod+KeyA','Выделить все клипы и автоматизацию',allClips],['KeyV','Режим выделения','select'],
  ['Mod+KeyC','Копировать',copyItems],['Mod+KeyX','Вырезать',()=>{if(group.size||selected||autoSel){copyItems();editSelection(false)}}],
  ['Mod+KeyV','Вставить у курсора',pasteItems],['Mod+KeyD','Дублировать','copy'],
  ['KeyX','Разделить у курсора','split'],['Delete','Удалить выделенное','del'],['Backspace','Удалить выделенное','del'],
  ['KeyE','Настройки клипов','clip'],['KeyL','Диапазон / цикл','range'],['KeyG','Магнит','snap'],
  ['Shift+ArrowLeft','Сдвинуть влево на 1 мс',()=>nudgeItems(-1)],['Shift+ArrowRight','Сдвинуть вправо на 1 мс',()=>nudgeItems(1)],
  ['Equal','Приблизить','zoomIn'],['Minus','Отдалить','zoomOut'],['KeyF','Весь проект','fit']
 ]],
 ['Микшер и дорожки',[
  ['KeyM','Микшер','mix'],['Shift+KeyM','Меню текущего канала',()=>{openMixer();channelMenu(bus)}],
  ['Digit0','Мастер','master'],['KeyQ','Последний плагин / микшер',()=>quickTarget?openPlugin(quickTarget.k,quickTarget.f):openMixer()],
  ['KeyA','Добавить дорожку','add'],['KeyI','Микрофон и вокал','input'],
  ['KeyU','Mute выбранной дорожки',()=>toggleLane('mute')],['KeyS','Solo выбранной дорожки',()=>toggleLane('solo')],
  ['Shift+KeyE','Настройки дорожки',()=>laneMenu(owner()||s.lanes[s.armed])]
 ]],
 ['Проект',[
  ['Mod+KeyO','Открыть файл .slap','open'],['Mod+KeyI','Импорт аудио','import'],
  ['Mod+KeyS','Сохранить в браузере',()=>Library.saveNow()],['Mod+Shift+KeyS','Скачать проект .slap',()=>Library.fileSave()],
  ['Mod+KeyE','Экспорт аудио','export'],['Shift+KeyP','Библиотека проектов','projects'],
  ['F1','Горячие клавиши','keys'],['Shift+Slash','Горячие клавиши','keys']
 ]]
];
const keyMap=new Map(bindings.flatMap(([,items])=>items.map(([code,,cmd])=>[code,cmd])));
function keyTitle(combo){
 return combo.split('+').map(k=>({Mod:/Mac|iPhone|iPad/.test(navigator.platform)?'⌘':'Ctrl',Space:'Пробел',Escape:'Esc',ArrowLeft:'←',ArrowRight:'→',Minus:'−',Equal:'=',Slash:'/'}[k]||k.replace(/^(Key|Digit)/,''))).join(' + ')
}
function shortcuts(){
 dialog('Горячие клавиши');
 const field=el('input',box);field.placeholder='Поиск команды или клавиши';field.type='search';
 const body=el('div',box,'','shortcutBody');
 function filter(){
  body.replaceChildren();let count=0;
  for(const [name,items] of [...bindings,['Мышь и касания',[
   ['ПКМ','Меню канала или клипа. В колонке «Дорожки» — добавить дорожку'],['Alt+перетаскивание','Двигать и подрезать клипы без магнита'],['Shift+Alt+колесо','Сдвинуть клип под мышью или группу на 1 мс'],['Удержание','На номере канала — меню. На Mix — автоматизация'],
   ['Mod+клик','Добавить клип к выделению'],['Mod+колесо','Масштаб таймлайна'],['Shift+линейка','Задать диапазон'],['2× клик','На клипе — параметры. На графике EQ — новая полоса']
  ]]]){
   const lines=items.filter(([code,action])=>(name+' '+keyTitle(code)+' '+action).toLowerCase().includes(field.value.trim().toLowerCase()));
   if(!lines.length)continue;
   el('strong',body,name);
   for(const [code,action] of lines){
    const row=el('div',body,'','row');el('span',row,action,'space');el('kbd',row,keyTitle(code));count++
   }
  }
  if(!count)el('small',body,'Команда не найдена')
 }
 field.oninput=filter;filter();field.focus();
 el('small',box,'Буквы указаны по английской раскладке. Клавиши работают и в русской раскладке, пока вы не вводите текст.')
}
$('keys').onclick=shortcuts;
for(const [,items] of bindings)for(const [code,label,cmd] of items){
 if(typeof cmd==='string'&&$(cmd)&&!$(cmd).dataset.keyHint){
  $(cmd).dataset.keyHint=keyTitle(code);$(cmd).title=label+' · '+keyTitle(code)
 }
}
window.onkeydown=e=>{
 if(e.key==='Alt'&&(drag?.items||drag?.trim||view.matches(':hover')&&$('library').hidden&&!modal.open)){
  e.preventDefault();return
 }
 if(e.defaultPrevented||Library.busy||e.isComposing||e.altKey||document.querySelector('dialog[open]')||e.target.closest?.('input,select,textarea,[contenteditable=true]'))return;
 const combo=(e.ctrlKey||e.metaKey?'Mod+':'')+(e.shiftKey?'Shift+':'')+e.code;
 let cmd=keyMap.get(combo);
 if(!$('library').hidden){
  if(!['keys','open'].includes(cmd))return
 }
 if(!cmd||drag)return;
 e.preventDefault();
 if(e.repeat&&!['ArrowLeft','ArrowRight','Minus','Equal'].includes(e.code))return;
 if(typeof cmd==='string')$(cmd).click();else cmd()
};

// ID3v2.3. Keep the original cover bytes, including for imported projects.
function tagMp3(audio,tags,art){
 const frames=[],ascii=s=>new TextEncoder().encode(s);
 function frame(id,parts){
  const payload=new Blob(parts),header=new Uint8Array(10);
  header.set(ascii(id));new DataView(header.buffer).setUint32(4,payload.size);
  frames.push(header,payload)
 }
 function field(id,text){
  if(!text)return;
  const bytes=new Uint8Array(3+text.length*2),view=new DataView(bytes.buffer);
  bytes.set([1,255,254]);for(let i=0;i<text.length;i++)view.setUint16(3+i*2,text.charCodeAt(i),true);
  frame(id,[bytes])
 }
 const {title,artist,feat,album,year}=tags||{};
 field('TIT2',title);field('TPE1',artist&&feat?artist+' feat. '+feat:artist||feat);field('TPE2',artist);
 if(feat)field('TXXX','FEAT\0\ufeff'+feat);
 field('TALB',album);field('TYER',year);
 if(art)frame('APIC',[new Uint8Array([0]),ascii(art.type),new Uint8Array([0,3,0]),art]);
 if(!frames.length)return audio;
 const body=new Blob(frames),n=body.size;
 return new Blob([new Uint8Array([73,68,51,3,0,0,n>>21&127,n>>14&127,n>>7&127,n&127]),body,audio],{type:'audio/mpeg'})
}
function exportPanel(rate=0,checked=true){
 dialog('Экспорт аудио');
 const kind=el('select',box);
 for(const bitrate of [0,128,192,256,320])kind.add(new Option(bitrate?'MP3 · '+bitrate+' кбит/с':'WAV · 48 кГц / 16 бит',bitrate));
 kind.value=rate;
 const row=el('label',box,'','checkLine'),use=el('input',row);
 use.type='checkbox';use.checked=checked;row.append('Использовать теги проекта');
 btn(box,'Изменить теги',()=>Library.projectInfo(()=>exportPanel(+kind.value,use.checked)));
 kind.onchange=()=>row.hidden=!+kind.value;kind.onchange();
 const run=(a,b)=>async()=>{
  if(recorder||pending||captures.size)return;
  if(b<=a){modal.close();return toast('Добавьте аудио для экспорта')}
  stop();dialog('Экспорт');const msg=el('p',box,'Подготовка…'),name=s.name,rate=+kind.value,tags=s.tags,art=Library.art;
  let cancelled=false;modal.addEventListener('close',()=>cancelled=true,{once:true});
  try{
   let blob=await job({job:'export',song:s,start:a,end:b,rate},p=>msg.textContent=p+'%');
   if(cancelled||!msg.isConnected)return;
   if(rate&&use.checked)blob=tagMp3(blob,tags,art);
   const filename=name+(rate?'.mp3':'.wav'),file=new File([blob],filename,{type:blob.type});
   dialog('Файл готов');el('b',box,filename);
   chainButton(box,'Сохранить файл','save',()=>saveDownload(blob,filename),false,'primary');
   if(navigator.canShare?.({files:[file]}))chainButton(box,'Поделиться','share',async()=>{
    try{await navigator.share({files:[file]})}catch(e){if(e.name!=='AbortError')el('small',box,'Не удалось поделиться. Сохраните файл на устройство.')}
   })
  }catch(e){msg.textContent=e.message}
 };
 if(range)btn(box,'Выделение · '+clock(range[1]-range[0]),run(...range),'primary');
 btn(box,'Весь проект · '+clock(renderEnd(s)),run(0,renderEnd(s)),range?'':'primary')
}
$('export').onclick=()=>exportPanel();
