'use strict';
function clipSettings(c,l){
 const targets=group.has(c)?selectedClips():[c];
 const d={...c,bus:route(l,c),pitch:c.pitch||0,pan:c.pan||0},initial={...d};
 const win=el('dialog',document.body,'','clipSettings');
 win.setAttribute('aria-label','Настройки клипа');
 const top=el('div',win,'','row clipTop'),heading=el('div',top,'','space');
 el('h2',heading,targets.length>1?'Выбрано клипов · '+targets.length:'Настройки клипа');
 let title=el('small',heading,c.name+'  ·  '+clock(c.length));
 const pen=btn(top,'',()=>{
  let input=el('input',heading);input.type='text';input.value=d.name;input.maxLength=80;
  title.hidden=pen.hidden=true;
  input.onblur=()=>{d.name=input.value.trim()||d.name;title.textContent=d.name+'  ·  '+clock(c.length);input.remove();title.hidden=pen.hidden=false};
  input.onkeydown=e=>{if(e.key==='Enter')input.blur()};
  input.focus();input.select()
 },'plain');
 icon(pen,'pen');pen.title='Переименовать';
 btn(top,'×',()=>win.close(),'plain closeClip').title='Закрыть';
 const body=el('div',win,'','clipBody'),sound=el('div',body),timing=el('div',body);
 const signed=n=>n>0?'+'+n:String(n);
 const watchers=[];
 function watch(fn){watchers.push(fn)}
 function update(){for(let fn of watchers)fn()}
 function control(parent,name,lo,hi,get,set,format,mode){
  const header=el('div',parent,'','row clipLabel');
  el('b',header,name,'space');const out=el('output',header);
  let reset,minus,plus;
  const change=v=>{set(clamp(v,lo,hi));update()};
  if(mode){
   reset=btn(header,'',()=>change(0),'plain');icon(reset,'undo');reset.title='Сбросить · '+name
  }
  const row=el('div',parent,'','row trackControl');
  if(mode==='pitch')minus=btn(row,'−',()=>change(get()-1));
  if(mode==='pan')el('small',row,'Л');
  const bar=el('input',row,'','space');Object.assign(bar,{type:'range',min:lo,max:hi,step:1});
  bar.setAttribute('aria-label',name);bar.oninput=()=>change(+bar.value);
  if(mode==='pan')el('small',row,'П');
  if(mode==='pitch')plus=btn(row,'+',()=>change(get()+1));
  watch(()=>{
   const v=get(),lock=mode==='pan'&&!!d.stereoFade;
   bar.disabled=lock;bar.value=v;out.textContent=format(v);bar.setAttribute('aria-valuetext',out.textContent);
   const p=(clamp(v,lo,hi)-lo)/(hi-lo)*100;
   bar.style.setProperty('--pos',p+'%');
   if(reset)reset.disabled=lock||!v;
   if(minus){minus.disabled=v<=lo;plus.disabled=v>=hi}
  })
 }
 control(sound,'Питч',-12,12,()=>d.pitch,v=>d.pitch=v,v=>signed(v)+' полут.','pitch');
 control(sound,'Панорама',-100,100,()=>Math.round(d.pan*100),v=>d.pan=Math.abs(v)<4?0:v/100,
  v=>d.stereoFade?'Авто':!v?'Центр':(v<0?'Л ':'П ')+Math.abs(v)+' %','pan');
 const sweep=btn(sound,'',()=>{
  if(d.stereoFade)delete d.stereoFade;else d.stereoFade={offset:d.offset,length:d.length};update()
 },'sweep');
 el('b',sweep,'Фейд стерео','space');el('b',sweep,'Л  →  П');let status=el('span',sweep);
 watch(()=>{sweep.classList.toggle('primary',!!d.stereoFade);sweep.setAttribute('aria-pressed',!!d.stereoFade);status.textContent=d.stereoFade?'✓':'Выкл'});
 const db=()=>d.gain>0?Math.round(20*Math.log10(d.gain)):-49;
 control(sound,'Усиление клипа',-49,36,db,v=>d.gain=v<=-49?0:lin(v),v=>!d.gain?'−∞ дБ':signed(v)+' дБ');
 const preset=el('div',sound,'','row pads');
 for(let n of [-3,0,3,6]){
  let button=btn(preset,n?signed(n)+' дБ':'Сброс',()=>{d.gain=n?lin(clamp(db()+n,-48,36)):1;update()});
  if(!n)watch(()=>button.classList.toggle('on',db()===0))
 }
 const channel=el('b',timing);watch(()=>channel.textContent='Канал микшера   ·   '+channelName(d.bus));
 const chooser=el('div',timing,'','busPads');
 for(let k=1;k<=10;k++){
  const b=btn(chooser,pad(k),()=>{d.bus=k;update()});b.title=channelName(k);
  watch(()=>{b.classList.toggle('primary',k===d.bus);b.setAttribute('aria-pressed',k===d.bus)})
 }
 for(let [key,name] of [['attack','Плавное начало'],['release','Плавный конец']]){
  control(timing,name,0,c.length,()=>d[key]||0,v=>d[key]=v,v=>Math.floor(v/48)+' мс')
 }
 const pos=el('b',timing,'','clipPos');
 watch(()=>{pos.textContent='Положение  ·  '+clock(d.start).slice(0,5)+'.'+String(Math.floor(d.start/48)%1000).padStart(3,'0')});
 const nudge=el('div',timing,'','row pads');
 for(let n of [-10,-1,1,10]){
  const b=btn(nudge,signed(n),()=>{d.start=clamp(d.start+48*n,0,limit-d.length);update()});
  b.title='Сдвиг на '+signed(n)+' мс';watch(()=>b.disabled=n<0?!d.start:d.start===limit-d.length)
 }
 el('small',timing,'Шаг сдвига в миллисекундах');
 const bottom=el('div',win,'','row clipBottom');
 btn(bottom,'Отмена',()=>win.close(),'plain');
 const apply=btn(bottom,'Применить',()=>{
  heading.querySelector('input')?.blur();
  if(!s.lanes.includes(l)||!l.clips.includes(c)){win.close();return}
  const keys=['name','gain','pitch','pan','bus','attack','release'].filter(key=>d[key]!==initial[key]);
  const delta=clamp(d.start-c.start,-Math.min(...targets.map(a=>a.start)),limit-Math.max(...targets.map(a=>a.start+a.length)));
  const sweepChanged=!!c.stereoFade!==!!d.stereoFade;
  remember();
  for(const item of targets){
   if(keys.includes('gain')&&d.gain>item.gain)s.protect=true;
   for(const key of keys)item[key]=['attack','release'].includes(key)?Math.min(d[key],item.length):d[key];
   if(sweepChanged){
    if(d.stereoFade)item.stereoFade={offset:item.offset,length:item.length};
    else delete item.stereoFade
   }
   item.start+=delta
  }
  bus=d.bus;win.close();refresh()
 },'primary');
 apply.insertAdjacentHTML('afterbegin','<svg width="20" height="20" viewBox="0 0 24 24"><path d="M4 12l5 5 11-11" stroke="currentColor" fill="none" stroke-width="2.4" stroke-linecap="round"/></svg>');
 win.onclose=()=>win.remove();win.onclick=e=>{if(e.target===win){let r=win.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)win.close()}};
 update();win.showModal();win.tabIndex=-1;win.focus({preventScroll:true})
}
