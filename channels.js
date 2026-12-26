'use strict';
let chainClipboard,quickTarget,foldQuick=innerWidth<950;
const asColor=n=>'#'+n.toString(16).padStart(6,'0');
const isRGB=n=>Number.isInteger(n)&&n>=0&&n<=0xffffff;
function baseTint(k){
 return k<=1?colors.beat:k===2?colors.voice:s.lanes.some(l=>l.clips.some(c=>route(l,c)===k))?colors.ac:colors.sub
}
function channelTint(k){return isRGB(s.mixer[k].rgb)?asColor(s.mixer[k].rgb):baseTint(k)}
function ink(hex){
 const [r,g,b]=hex.slice(1).match(/../g).map(x=>parseInt(x,16));
 return r*.299+g*.587+b*.114>142?'#0c1110':'#fff'
}
function mainChain(){
 const keyed=s.keyRoot>=0&&s.keyRoot<12&&[1,2].includes(s.keyMode);
 const levels=[12800,12800,12800,11850,11850,12800,12544,12087,807,12800];
 const slots=[
  {type:'tune',root:keyed?s.keyRoot:2,scale:keyed?s.keyMode:2,amount:100,speed:0,human:23,tracking:50,fast:true},
  {type:'eq',bands:[[138.546585,-3.3641052,1.1341926,'BELL'],[18383.7265625,0,12,'HS'],[380.898773,1.3948727,.7,'BELL'],[2316.15894,-1.6000004,.7,'BELL'],[9743.5039,1.2717953,.7,'BELL']]},
  {type:'eq',bands:[[102.75,-18,.76,'LS'],[137.13,-3.67,1.35,'BELL'],[340.7,-3.35,1.35,'BELL'],[680.38,-2.13,1.35,'BELL'],[1932.92,-3.62,1.35,'BELL'],[7318.38,-.24,1.35,'BELL'],[13296.52,.09,.65,'HS']]},
  {type:'comp',values:[-22,4,8,110,3]},{type:'glow',amount:54.1,mode:2,trim:-2},
  {type:'limit',values:[-1.5,0,90]},{type:'air',values:[18,22,0]},{type:'deess',values:[6100,-31,72]},
  {type:'reverb',wet:100,time:1.3,pre:19,tone:7200,width:90,low:180},
  {type:'stereo',width:145,pan:1,input:0,output:.5,invL:true,invR:true}
 ];
 return {bypass:false,slots:slots.map((f,i)=>readFx({...f,mix:levels[i]/12800}))}
}
function chainOf(k){
 const m=s.mixer[k];
 return {bypass:!!m.bypass,slots:m.slots.map(f=>{
  if(!f)return null;
  const {automation,automationExtra,...plain}=f;return readFx(plain)
 })}
}
function channelFile(k){
 const name=channelName(k),rgb=parseInt(channelTint(k).slice(1),16);
 const data={format:'SLAPFX',version:1,name,rgb,...chainOf(k)};
 return new File([JSON.stringify(data)],name.replace(/[\\/:*?"<>|]/g,'_')+'.slapfx',{type:'application/octet-stream'})
}
function sectionLine(label,detail=''){
 const r=el('div',box,label,'chainSection');el('span',r,'','space');el('small',r,detail)
}
function chainButton(parent,label,key,fn,disabled=false,cls=''){
 const b=btn(parent,label,fn,'chainButton '+cls);if(key)icon(b,key);b.disabled=disabled;return b
}
function chainRow(){return el('div',box,'','chainRow')}
function channelPress(ch,k){
 let timer,held=false;
 const cancel=()=>clearTimeout(timer);
 ch.addEventListener('pointerdown',e=>{
  if(e.button||!e.target.closest('.channelNo,.fxCount,.channel>b')&&e.target!==ch)return;
  held=false;cancel();timer=setTimeout(()=>{held=true;channelMenu(k)},480);
  ch.onpointermove=p=>{if(Math.hypot(p.clientX-e.clientX,p.clientY-e.clientY)>9)cancel()}
 });
 for(const evt of ['pointerup','pointercancel','pointerleave'])ch.addEventListener(evt,cancel);
 ch.addEventListener('click',e=>{if(held){e.stopImmediatePropagation();held=false}},true);
 ch.oncontextmenu=e=>{e.preventDefault();cancel();if(!modal.open)channelMenu(k)};
 ch.querySelector('.channelNo').title=channelName(k)+' · удержание или ПКМ — меню канала'
}
function replaceChain(k,chain,style=false){
 const m=s.mixer[k];
 function apply(){
  if(recorder||pending||s.mixer[k]!==m)return;
  remember();
  for(const f of m.slots)if(f){
   for(const a of [f.automation,...(f.automationExtra||[])])if(a){group.delete(a);if(autoSel===a)autoSel=null}
  }
  m.slots=structuredClone(chain.slots);m.bypass=chain.bypass;
  if(style){m.name=chain.name;m.rgb=chain.rgb}
  bus=k;modal.close();refresh()
 }
 if(!style&&!m.slots.some(Boolean))return apply();
 dialog(style?'Пресет канала':chain.slots.some(Boolean)?'Заменить эффекты?':'Сбросить эффекты?');
 if(style){
  const title=el('div',box,'','row');el('span',title,'','swatch').style.background=asColor(chain.rgb);
  el('b',title,chain.name,'space');el('small',title,chain.bypass?'Обход':'Включено')
 }
 chain.slots.forEach((f,i)=>{
  if(!f)return;
  const line=el('div',box,pad(i+1),'row fxSummary');el('b',line,titles[f.type],'space');
  el('span',line,(f.on?'':'Выкл · ')+ +(f.mix*100).toFixed(2)+'%')
 });
 el('small',box,'Будут заменены '+(style?'имя, цвет, ':'')+'цепочка и автоматизация Mix канала «'+channelName(k)+'». Громкость, панорама и посылы сохранятся.');
 const row=chainRow();btn(row,'Отмена',()=>modal.close());btn(row,'Применить',apply,'primary')
}
async function loadChannelFile(k,file){
 const target=s.mixer[k];
 try{
  if(file.size>131072)throw Error();
  const data=JSON.parse(await file.text());
  if(data.format!=='SLAPFX'||data.version!==1||typeof data.name!=='string'||!data.name.trim()||data.name.length>96||/[\x00-\x1f\x7f]/.test(data.name)||!isRGB(data.rgb)||!Array.isArray(data.slots)||data.slots.length!==10)throw Error();
  const slots=data.slots.map(f=>f===null?null:readFx(f));
  if(target!==s.mixer[k]||recorder||pending)return;
  replaceChain(k,{name:data.name,rgb:data.rgb,slots,bypass:!!data.bypass},true)
 }catch{dialog('Ошибка пресета');el('div',box,'Не удалось прочитать файл. Выберите пресет канала SLAP в формате .slapfx.')}
}
function presetsMenu(k,save){
 let all;
 try{all=JSON.parse(localStorage.slapChains||'[]')}catch{dialog('Пресеты FX');el('div',box,'Хранилище браузера недоступно');return}
 if(save){
  dialog('Новый пресет');const field=el('input',box);field.placeholder='Название';field.maxLength=48;
  el('small',box,'Сохраняются слоты, настройки и Mix. Автоматизация остаётся в проекте.');
  const msg=el('small',box,'','libDanger');
  const ok=btn(box,'Сохранить',()=>{
   const name=field.value.trim();
   if(!name||name.toLowerCase()==='main'||all.some(p=>p.name.toLowerCase()===name.toLowerCase()))return msg.textContent='Укажите уникальное название';
   try{localStorage.slapChains=JSON.stringify([...all,{name,...chainOf(k)}]);modal.close();toast('Пресет сохранён')}
   catch{msg.textContent='Не хватает места. Сохраните цепочку файлом .slapfx.'}
  },'primary');
  field.onkeydown=e=>{if(e.key==='Enter')ok.click()};field.focus();return
 }
 dialog('Пресеты FX');sectionLine('ЗАВОДСКИЕ');
 chainButton(box,'MAIN   ·   Vocal   /   10 FX','mix',()=>replaceChain(k,mainChain()),false,'on');
 sectionLine('МОИ ПРЕСЕТЫ',String(all.length));
 if(!all.length)el('small',box,'Здесь появятся сохранённые цепочки');
 for(const p of all.sort((a,b)=>a.name.localeCompare(b.name))){
  const row=el('div',box,'','row');
  btn(row,p.name,()=>replaceChain(k,p),'space');
  chainButton(row,'','delete',()=>{
   if(!confirm('Удалить пресет «'+p.name+'»?'))return;
   localStorage.slapChains=JSON.stringify(all.filter(x=>x!==p));presetsMenu(k,false)
  },false,'plain').title='Удалить пресет'
 }
}
function channelMenu(k){
 if(recorder||pending)return toast('Сначала завершите запись');
 bus=k;
 const m=s.mixer[k],n=m.slots.filter(Boolean).length;
 dialog((k?pad(k):'M')+' · '+channelName(k));let r=chainRow();
 chainButton(r,'Название','pen',()=>{
  const item={name:channelName(k)};
  dialog('Название канала');const name=el('input',box);name.value=item.name;name.maxLength=22;
  const apply=btn(box,'Применить',()=>{if(!name.value.trim())return;remember();m.name=name.value.trim();modal.close();refresh()},'primary');
  name.onkeydown=e=>{if(e.key==='Enter')apply.click()};name.select()
 });
 const color=chainButton(r,'Цвет канала','',()=>rolePicker(m.rgb,baseTint(k),rgb=>{remember();m.rgb=rgb;modal.close();refresh()}));
 color.prepend(el('span',color,'','swatch'));color.firstChild.style.background=channelTint(k);
 sectionLine('Пресеты SLAP');r=chainRow();
 chainButton(r,'Загрузить','folder',()=>presetsMenu(k,false));
 chainButton(r,'Сохранить','save',()=>presetsMenu(k,true),!n);
 sectionLine('Файл канала','.slapfx');r=chainRow();
 const picker=el('input',box);picker.hidden=true;picker.type='file';if(!appleMobile)picker.accept='.slapfx';
 picker.onchange=()=>{if(picker.files[0])loadChannelFile(k,picker.files[0])};
 chainButton(r,'Открыть','import',()=>picker.click(),false,'stack');
 const file=channelFile(k);
 chainButton(r,'Сохранить','save',()=>{modal.close();download(file,file.name)},false,'stack');
 if(navigator.canShare?.({files:[file]}))chainButton(r,'Поделиться','share',async()=>{
  try{await navigator.share({files:[file]});modal.close()}catch(e){if(e.name!=='AbortError'){modal.close();download(file,file.name)}}
 },false,'stack');
 sectionLine('Цепочка FX',n+' / 10');r=chainRow();
 chainButton(r,'Копировать','copy',()=>{chainClipboard=chainOf(k);modal.close();toast('Цепочка скопирована')},!n);
 chainButton(r,'Вставить','paste',()=>replaceChain(k,chainClipboard),!chainClipboard);
 chainButton(box,'Сбросить эффекты','delete',()=>replaceChain(k,{slots:Array(10).fill(null),bypass:false}),!n,'danger');
 modal.addEventListener('close',()=>mixer(),{once:true})
}
function rolePicker(rgb,base,apply){
 dialog('Цвет · RGB');
 const panel=el('div',box,'','custom roleWheel'),wheel=el('div',panel,'','wheel'),marker=el('i',wheel),opts=el('div',panel,'','opts');
 const value=el('input',opts);Object.assign(value,{type:'range',min:0,max:100,step:.1});value.setAttribute('aria-label','Яркость');
 const sample=el('div',opts,'','row'),native=el('input',sample),hex=el('input',sample,'','space');
 native.type='color';hex.maxLength=7;hex.setAttribute('aria-label','HEX');
 let hue=0,sat=0;
 function render(){
  const c=isRGB(rgb)?asColor(rgb):base;
  native.value=hex.value=c;marker.style.background=c;
  const a=hue*Math.PI/180;
  marker.style.left=50+sat*50*Math.sin(a)+'%';marker.style.top=50-sat*50*Math.cos(a)+'%';wheel.style.setProperty('--value',1-value.value/100)
 }
 function read(c){
  rgb=c?parseInt(c.slice(1),16):null;
  let [r,g,b]=(c||base).slice(1).match(/../g).map(x=>parseInt(x,16)/255);
  const mx=Math.max(r,g,b),d=mx-Math.min(r,g,b);
  hue=d?((mx===r?(g-b)/d:mx===g?2+(b-r)/d:4+(r-g)/d)*60+360)%360:0;sat=mx?d/mx:0;value.value=100*mx;render()
 }
 function paint(){
  function part(n){const k=(n+hue/60)%6;return Math.round(2.55*value.value*(1-sat*Math.max(0,Math.min(k,4-k,1))))}
  rgb=part(5)*65536+part(3)*256+part(1);render()
 }
 wheel.onpointerdown=e=>{wheel.setPointerCapture(e.pointerId);wheel.onpointermove(e)};
 wheel.onpointermove=e=>{
  if(!wheel.hasPointerCapture(e.pointerId))return;
  const r=wheel.getBoundingClientRect(),x=(e.clientX-r.left)/r.width-.5,y=(e.clientY-r.top)/r.height-.5;
  hue=(Math.atan2(x,-y)*180/Math.PI+360)%360;sat=Math.min(1,Math.hypot(x,y)*2);paint()
 };
 value.oninput=paint;native.oninput=()=>read(native.value);
 hex.oninput=()=>{if(/^#?[0-9a-f]{6}$/i.test(hex.value))read('#'+hex.value.slice(-6))};
 btn(opts,'По теме',()=>read(null));read(isRGB(rgb)?asColor(rgb):null);
 btn(box,'Применить',()=>{if(!/^#[0-9a-f]{6}$/i.test(hex.value))return hex.focus();apply(rgb)},'primary')
}
const laneBus=l=>l.inputBus>=1&&l.inputBus<=10?l.inputBus:l.voice?2:1;
function laneMenu(l,draft={}){
 const index=s.lanes.indexOf(l);if(index<0)return;
 dialog('Настройки дорожки');
 const field=el('input',box);field.maxLength=80;field.placeholder='Название дорожки';field.value=draft.name??l.name;
 const row=chainRow();
 const color=chainButton(row,'Цвет','palette',()=>rolePicker(Object.hasOwn(draft,'rgb')?draft.rgb:l.rgb,l.voice?colors.voice:colors.beat,rgb=>{
  laneMenu(l,{rgb,name:field.value,height:+height.value,input:+list.value,apply:also.checked,volume:+volume.value})
 }));
 const tint=Object.hasOwn(draft,'rgb')?draft.rgb:l.rgb;
 color.style.borderBottom='3px solid '+(isRGB(tint)?asColor(tint):l.voice?colors.voice:colors.beat);
 if(l.voice)chainButton(row,'Для записи','mic',()=>ok.click(),false,index===s.armed?'on':'');
 sectionLine('Высота дорожки');
 const size=el('div',box,'','row'),height=el('input',size,'','space'),out=el('output',size);
 Object.assign(height,{type:'range',min:0,max:200,value:draft.height??l.heightPct??100});height.setAttribute('aria-label','Высота дорожки');
 height.oninput=()=>out.textContent=height.value+'%';height.oninput();
 btn(size,'100%',()=>{height.value=100;height.oninput()},'plain');
 sectionLine(l.voice?'Канал новых записей':'Канал новых клипов');
 const list=el('select',box);for(let i=1;i<=10;i++)list.add(new Option(pad(i)+'  ·  '+channelName(i),i));list.value=draft.input??laneBus(l);
 sectionLine('Громкость');
 const volumeLine=el('div',box,'','row'),volume=el('input',volumeLine,'','space'),percent=el('output',volumeLine);
 Object.assign(volume,{type:'range',min:0,max:200,value:draft.volume??Math.round(l.volume*100)});volume.setAttribute('aria-label','Громкость дорожки');
 volume.oninput=()=>percent.textContent=volume.value+'%';volume.oninput();
 const toggle=el('label',box,'','checkLine'),also=el('input',toggle);also.type='checkbox';also.checked=!!draft.apply;toggle.append('Применить и к существующим клипам');toggle.hidden=!l.clips.length;
 const ok=btn(box,'Применить',()=>{
  remember();l.rgb=tint;l.volume=+volume.value/100;l.name=field.value.trim()||l.name;l.heightPct=+height.value;l.inputBus=+list.value;
  if(also.checked)for(const c of l.clips)c.bus=l.inputBus;
  if(l.voice)s.armed=index;
  bus=l.inputBus;modal.close();refresh()
 },'primary');
 field.onkeydown=e=>{if(e.key==='Enter')ok.click()};
 if(!l.clips.length&&s.lanes.length>1)btn(box,'Удалить пустую дорожку',()=>{
  if(l.clips.length||recorder||pending||captures.size)return;
  remember();s.lanes.splice(index,1);if(s.armed>=index)s.armed=Math.max(0,s.armed-1);modal.close();refresh()
 },'libDanger plain')
}
function quickRefresh(){
 const host=$('quick');if(!host)return;
 host.replaceChildren();
 if(!quickTarget||!s.mixer[quickTarget.k].slots.includes(quickTarget.f)){
  quickTarget=null;btn(host,'Quick FX',openMixer,'on').title='Откройте плагин в микшере';return
 }
 const {k,f}=quickTarget;host.style.setProperty('--fx',f.on&&!s.mixer[k].bypass?tints[f.type]:colors.sub);
 const open=btn(host,'',()=>openPlugin(k,f),'quickLabel');
 el('b',open,titles[f.type]+' ↗');el('small',open,'FX · '+channelName(k));open.title='Открыть окно эффекта';
 const links=[];
 if(!foldQuick){
  const controls=el('div',host,'','quickDials');
  const list=f.type==='eq'?[['Частота',1000,20,20000,0,1],['Усиление',0,-24,24,1,.1],['Q',1,.1,30,2,.1]]:param[f.type].slice(0,f.type==='denoise'?2:3);
  list.forEach(([label,reset,lo=0,hi=100,key,step=1],i)=>{
   const obj=f.type==='eq'?f.bands[quickTarget.band||0]:key?f:f.values,p=key??i;
   if(f.type==='eq'&&i===2&&['HIGH','LOW'].includes(obj[3])&&obj[4]===6)return;
   if(f.type==='eq'&&i===1&&['HIGH','LOW','NOTCH'].includes(obj[3]))return;
   const cell=el('div',controls);
   const update=dial(cell,label,obj,p,lo,hi,step,reset,'','mini',()=>{
    pluginWindows.get(f)?.updateDials?.()
   });
   el('small',cell,label);links.push(()=>update(obj[p]))
  })
 }
 quickTarget.sync=()=>links.forEach(fn=>fn());
 btn(host,foldQuick?'‹':'›',()=>{foldQuick=!foldQuick;quickRefresh()},'plain').title=foldQuick?'Развернуть Quick FX':'Свернуть Quick FX'
}
function quickSelect(k,f,band=0){
 quickTarget={k,f,band};quickRefresh()
}
function eqEditor(w,graph,f,k,plot,choose){
 let current=0,last=0,held=false,selectedButton;
 const panel=el('div',w.work,'','eqPanel');
 const bands=el('div',panel,'','row eqBands');
 const row=el('div',panel,'','row');
 const type=el('select',row,'','space'),slope=el('select',row,'','space');
 type.title='Форма фильтра';slope.title='Крутизна среза';
 for(const [key,name] of Object.entries(shapes))type.add(new Option(name,key));
 for(let i=6;i<=48;i+=6)slope.add(new Option(i+' дБ/окт',i));
 const add=btn(row,'＋',()=>{if(f.bands.length>=12)return;remember();f.bands.push([1000,0,1,'BELL',12]);select(f.bands.length-1);syncSound(true)});
 add.title='Добавить полосу';
 const del=btn(row,'−',()=>{if(f.bands.length<2)return;remember();f.bands.splice(current,1);select(Math.min(current,f.bands.length-1));syncSound(true)});
 del.title='Удалить полосу';
 const cells=el('div',panel,'','eqCells'),fields=[];
 const specs=[['Частота',20,20000,.01,'Гц'],['Усиление',-24,24,.01,'дБ'],['Q',.1,30,.001,'']];
 function update(){
  const band=f.bands[current];
  fields.forEach((v,i)=>{if(v!==document.activeElement)v.value=+band[i].toFixed(i===2?5:3)});
  plot();if(quickTarget?.f===f)quickTarget.sync()
 }
 function select(i){
  choose(current=i);w.band=i;
  const a=f.bands[i];type.value=a[3];slope.value=a[4];
  slope.hidden=!['LOW','HIGH'].includes(a[3]);
  fields[1].disabled=!slope.hidden||a[3]==='NOTCH';
  fields[2].disabled=!slope.hidden&&a[4]===6;
  add.disabled=f.bands.length>=12;del.disabled=f.bands.length<=1;
  bands.replaceChildren();
  f.bands.forEach((_,j)=>{const b=btn(bands,String(j+1),()=>select(j),j===i?'on':'');if(j===i)selectedButton=b});
  selectedButton.scrollIntoView({block:'nearest',inline:'nearest'});
  if(quickTarget?.f===f)quickSelect(k,f,i);
  update()
 }
 specs.forEach(([name,min,max,step,unit],i)=>{
  const label=el('label',cells,name+' '+unit),field=el('input',label);
  Object.assign(field,{type:'number',step,min,max});fields.push(field);
  field.ondblclick=()=>field.select();
  field.onchange=()=>{
   if(!Number.isFinite(field.valueAsNumber)){field.value=f.bands[current][i];return}
   remember();const v=clamp(field.valueAsNumber,min,max);field.value=v;f.bands[current][i]=v;update();syncSound(true)
  };
  field.onkeydown=e=>{if(e.key==='Enter')field.blur()}
 });
 type.onchange=()=>{remember();const b=f.bands[current];b[3]=type.value;if(['LOW','HIGH','NOTCH'].includes(b[3]))b[1]=0;select(current);syncSound(true)};
 slope.onchange=()=>{remember();f.bands[current][4]=+slope.value;select(current);syncSound(true)};
 graph.onpointerdown=e=>{
  if(e.button)return;
  const r=graph.getBoundingClientRect();
  let best=Infinity,index=0;
  f.bands.forEach(([hz,db],i)=>{
   const d=Math.hypot(r.left+r.width*Math.log10(hz/20)/3-e.clientX,r.top+r.height*(170-6*db)/340-e.clientY);
   if(d<best){best=d;index=i}
  });
  const double=performance.now()-last<330&&last;last=performance.now();
  if(best>30){
   if(double&&f.bands.length<12){
    remember();f.bands.push([clamp(Math.round(20*1000**((e.clientX-r.left)/r.width)),20,20000),clamp(Math.round((170-340*(e.clientY-r.top)/r.height)*10/6)/10,-24,24),1,'BELL',12]);
    select(f.bands.length-1);syncSound(true);last=0
   }
   return
  }
  if(double&&index===current){fields[0].focus();fields[0].select();last=0;return}
  select(index);graph.setPointerCapture(e.pointerId);held=false
 };
 graph.onpointermove=e=>{
  if(!graph.hasPointerCapture(e.pointerId))return;
  if(!held){remember();held=true}last=0;
  const r=graph.getBoundingClientRect(),b=f.bands[current];
  b[0]=clamp(Math.round(20*1000**((e.clientX-r.left)/r.width)),20,20000);
  if(!fields[1].disabled)b[1]=clamp(Math.round((170-340*(e.clientY-r.top)/r.height)*10/6)/10,-24,24);
  update();syncSound(true)
 };
 graph.onwheel=e=>{
  if(fields[2].disabled)return;
  e.preventDefault();remember();const b=f.bands[current];b[2]=clamp(b[2]*Math.exp(-Math.sign(e.deltaY)*.08),.1,30);
  update();syncSound(true)
 };
 w.hint.textContent='Колесо · Q   /   2 касания · ввод';
 w.updateDials=update;select(0)
}
function analyzer(w,graph,k,f,plot){
 const fft=f.type==='eq'?new Spectrum(2048):null;
 let last=0;
 w.scope=values=>{
  if(!playing||!f.on||!values)graph.values=null;
  else if(fft){
   const bins=fft.run(values,0),out=graph.values??=new Float32Array(220);
   for(let i=0;i<220;i++){
    const hz=20*1000**(i/219),j=Math.max(1,Math.round(hz*2048/SR));
    const level=clamp(1+20*Math.log10((bins[j]+1e-8)/512)/84,0,1);
    out[i]=Math.max(out[i]*.87,level)
   }
  }else graph.values=values;
  plot()
 };
 w.traceRequest=()=>{
  if(!playing||!f.on||s.mixer[k].bypass){if(graph.values)w.scope(null);return}
  if(performance.now()-last<50)return;last=performance.now();
  streamPort?.postMessage({trace:{bus:k,slot:s.mixer[k].slots.indexOf(f)}})
 }
}
