'use strict';
const tints={denoise:'#55dfc2',tune:'#bf9aff',eq:'#62d6ff',reverb:'#81aaff',delay:'#56e7c0',glow:'#ffb85a',stereo:'#89e1ef',double:'#ff90bc',air:'#95ebff',flanger:'#88b4ff',chorus:'#cfa2ff',dirt:'#ff9161',deess:'#96ebac',formant:'#f4aaea'};
let depth=4,mixWindow,pluginWindows=new Map(),vuBars=[],mixMeters=[],windowRects=new Map();
const channelName=k=>s.mixer[k].name||(['Мастер','Бит','Вокал'][k]||'Канал '+pad(k));
function windowRect(win,x,y,w,h){
 const innerWidth=$('windows').clientWidth,innerHeight=$('windows').clientHeight;
 w=clamp(w,Math.min(innerWidth,win.minW),innerWidth);h=clamp(h,Math.min(innerHeight,win.minH),innerHeight);
 x=clamp(x,0,innerWidth-w);y=clamp(y,0,innerHeight-h);
 win.rect={x,y,w,h};
 Object.assign(win.style,{width:w+'px',height:h+'px',transform:'translate3d('+Math.round(x)+'px,'+Math.round(y)+'px,0)'})
}
function floatPanel(key,name,width,height,accent,closed){
 const win=el('div',$('windows'),'',accent?'floating plugin':'floating');
 win.minW=accent?320:370;win.minH=accent?200:330;
 if(accent)win.style.setProperty('--ac',accent);
 win.up=()=>win.style.zIndex=++depth;win.up();win.onpointerdown=win.up;
 let bar=el('div',win,'','bar');el('div',bar,'','grip');
 if(accent)el('strong',bar,'SLAP FX');
 win.heading=el('b',bar,name);if(!accent)el('strong',bar,'SLAP');
 el('span',bar,'','space');
 win.controls=el('div',bar,'','row');
 win.close=()=>{win.remove();closed()};
 btn(bar,'×',win.close,'x plain').title='Закрыть';
 win.work=el('div',win,'','work');win.base=el('div',win,'','base');
 win.info=el('span',win.base,'','space');win.hint=el('em',win.base);
 const corner=el('div',win.base,'','resize');corner.title='Изменить размер';
 let delta=accent?pluginWindows.size*20:0;
 const set=({x,y,w,h})=>windowRect(win,x,y,w,h);
 set(windowRects.get(key)||{x:(innerWidth-width)/2+delta,y:Math.max(4,(innerHeight-height)/2-12)+delta,w:width,h:height});
 for(let part of [corner,bar]){
  part.onpointerdown=e=>{
   if(e.target.closest('button')||e.button!==0)return;
   let {x,y,w,h}=win.rect;part.setPointerCapture(e.pointerId);
   part.onpointermove=p=>{
    if(!part.hasPointerCapture(p.pointerId))return;
    let dx=p.clientX-e.clientX,dy=p.clientY-e.clientY;
    if(part===bar)windowRect(win,x+dx,y+dy,w,h);
    else windowRect(win,x,y,Math.min(innerWidth-x,w+dx),Math.min(innerHeight-y,h+dy))
   }
  };
  part.onlostpointercapture=()=>{part.onpointermove=null;windowRects.set(key,win.rect)}
 }
 bar.ondblclick=e=>{
  if(e.target.closest('button'))return;
  if(win.beforeMax){set(win.beforeMax);win.beforeMax=null}
  else {win.beforeMax=win.rect;windowRect(win,0,0,innerWidth,innerHeight)}
 };
 return win
}
window.addEventListener('resize',()=>{for(let w of $('windows').children){let r=w.rect;windowRect(w,r.x,r.y,r.w,r.h)}});
function adjust(node,read,set,lo,hi,step,reset,compact=false,menu){
 node.tabIndex=0;node.setAttribute('role','slider');node.setAttribute('aria-valuemin',lo);node.setAttribute('aria-valuemax',hi);
 let last=0,startY,startX,initial,moved,timer,menuOpened,wheelTime=0;
 const change=v=>{v=clamp(+(Math.round(v/step)*step).toFixed(5),lo,hi);set(v);syncSound(true);node.setAttribute('aria-valuenow',v)};
 const clear=()=>clearTimeout(timer);
 node.oncontextmenu=e=>{e.preventDefault();if(menu)menu()};
 node.onpointerdown=e=>{
  if(e.button!==0)return;
  node.setPointerCapture(e.pointerId);startY=e.clientY;startX=e.clientX;initial=read();moved=menuOpened=false;
  node.classList.add('drag');clear();
  if(menu)timer=setTimeout(()=>{if(!moved){menuOpened=true;menu()}},500)
 };
 node.onpointermove=e=>{
  if(!node.hasPointerCapture(e.pointerId)||menuOpened)return;
  let dy=startY-e.clientY;
  if(!moved&&Math.abs(dy)<3)return;
  if(!moved){remember();moved=true;clear()}
  change(initial+(hi-lo)*dy/(e.shiftKey||Math.abs(e.clientX-startX)>90?650:compact?130:172))
 };
 node.onpointerup=e=>{
  clear();node.classList.remove('drag');if(e.button!==0||menuOpened)return;
  if(!moved&&performance.now()-last<320&&last){remember();change(reset);last=0}else last=moved?0:performance.now()
 };
 node.onpointercancel=()=>{clear();node.classList.remove('drag')};
 node.onwheel=e=>{
  if(!e.deltaY)return;e.preventDefault();
  let now=performance.now();if(!wheelTime||now-wheelTime>350)remember();wheelTime=now;
  change(read()-Math.sign(e.deltaY)*(e.shiftKey?step:Math.max(step,(hi-lo)/100)))
 };
 node.onkeydown=e=>{
  if(!['ArrowUp','ArrowDown','ArrowRight','ArrowLeft','Home','End','Enter'].includes(e.key))return;
  e.preventDefault();remember();change(e.key==='Home'?lo:e.key==='End'?hi:e.key==='Enter'?reset:read()+step*(['ArrowUp','ArrowRight'].includes(e.key)?1:-1))
 }
}
function dial(parent,name,obj,k,lo,hi,step,reset,unit='',cls='',fn=()=>{},menu){
 const n=el('div',parent,'','dial '+cls);n.title=name+' · вверх и вниз, два нажатия для сброса';n.setAttribute('aria-label',name);
 if(!cls)el('span',n,name);
 let c=el('canvas',n),g=c.getContext('2d');c.width=c.height=cls?100:216;
 g.scale(c.width/100,c.height/100);g.translate(50,50);
 let label=el('output',n);
 function display(value=obj[k]){
  const a=getComputedStyle(n).getPropertyValue('--ac'),v=(value-lo)/(hi-lo),start=2.3562,sweep=4.71239,end=start+v*sweep;
  g.clearRect(-50,-50,100,100);g.lineCap='round';
  function arc(radius,from,to,color,width){g.beginPath();g.strokeStyle=color;g.lineWidth=width;g.arc(0,0,radius,from,to);g.stroke()}
  function stroke(p,r,r2,w,color){g.beginPath();g.moveTo(r*Math.cos(p),r*Math.sin(p));g.lineTo(r2*Math.cos(p),r2*Math.sin(p));g.lineWidth=w;g.strokeStyle=color;g.stroke()}
  const zero=lo<0?-lo/(hi-lo):0;
  if(!cls)for(let i=0;i<=30;i++)stroke(start+sweep*i/30,43.5,i%5?46:49,i%5?1:1.55,i/30>=Math.min(zero,v)&&i/30<=Math.max(zero,v)?a:'#78818d');
  arc(40,start,start+sweep,'#0c1015',cls?7:4);
  arc(40,Math.min(start+sweep*zero,end),Math.max(start+sweep*zero,end),a,cls?5.5:3.4);
  if(cls==='mini'){
   label.textContent=Math.round(value);n.setAttribute('aria-valuenow',value);return
  }
  g.beginPath();g.fillStyle='#0a0e14';g.arc(0,1,35.5,0,TAU);g.fill();
  const grad=g.createRadialGradient(-13,-18,0,0,0,36);grad.addColorStop(0,'#555d6c');grad.addColorStop(.7,'#2d323d');grad.addColorStop(1,'#151921');
  g.beginPath();g.fillStyle=cls?'#121b19':grad;g.arc(0,0,32,0,TAU);g.fill();
  arc(32,0,TAU,'#717a8866',2);if(!cls)arc(26,0,TAU,'#11161ecc',2);
  stroke(end,cls?13:15,30,cls?4.8:3.6,a);
  label.hidden=!!cls;label.textContent=(+value.toFixed(step<.1?2:step<1?1:0))+(unit?' '+unit:'');
  n.setAttribute('aria-valuenow',value)
 }
 adjust(n,()=>obj[k],v=>{obj[k]=v;display();fn(v)},lo,hi,step,reset,!!cls,menu);display();
 return display
}
function showLevels(){
 for(let w of pluginWindows.values())w.traceRequest?.();
 let scale=v=>v<.001?0:clamp(1+20*Math.log10(v)/60,0,1);
 if(!take)$('level').style.transform='scaleX('+scale(Math.max(levels[0],levels[1]))+')';
 if(mixWindow){
  for(let i=0;i<vuBars.length;i++)vuBars[i].style.transform='scaleY('+(1-scale(levels[i]))+')';
  for(let meter of mixMeters)meter()
 }

}
function fader(parent,m,k){
 let wrap=el('div',parent,'','faders');wrap.setAttribute('aria-label','Уровень '+channelName(k));wrap.tabIndex=0;wrap.setAttribute('role','slider');
 for(let i=0;i<2;i++)vuBars.push(el('span',el('div',wrap,'','vu')));
 let cap=el('div',wrap,'','cap'),out=el('output',parent);
 let pos=db=>db>=0?.75+db/48:.75*(1+db/60)**2;
 function update(db){
  m.db=clamp(Math.round(db*10)/10,-60,12);cap.style.bottom=pos(m.db)*100+'%';cap.style.transform='translate(-50%,50%)';
  out.textContent=m.db<=-60?'−∞':m.db.toFixed(1);wrap.setAttribute('aria-valuenow',m.db);wrap.title=out.textContent+' дБ'
 }
 update(m.db||0);
 let last=0;
 wrap.onpointerdown=e=>{
  if(e.button)return;wrap.setPointerCapture(e.pointerId);remember();
  let r=wrap.getBoundingClientRect(),initial=pos(m.db);
  if(last&&performance.now()-last<310){update(0);syncSound(true);last=0;return}
  last=performance.now();
  function set(y){
   let p=clamp(y,0,1);update(p>=.75?(p-.75)*48:(Math.sqrt(p/.75)-1)*60);syncSound(true)
  }
  if(e.target!==cap){initial=(r.bottom-e.clientY)/r.height;set(initial)}
  wrap.onpointermove=p=>{if(wrap.hasPointerCapture(p.pointerId))set(initial+(e.clientY-p.clientY)/r.height)}
 };
 wrap.onkeydown=e=>{if(e.key==='ArrowUp'||e.key==='ArrowDown'){remember();update(m.db+(e.key==='ArrowUp'?.5:-.5));syncSound(true);e.preventDefault()}}
}
function openMixer(){
 if(mixWindow){mixWindow.up();return}
 let w=mixWindow=floatPanel('mixer','Микшер',Math.min(1160,innerWidth-32),Math.min(638,innerHeight-90),null,()=>{
  mixWindow=null;$('mix').classList.remove('on');vuBars=[];mixMeters=[]
 });
 w.id='mixer';$('mix').classList.add('on');
 function link(id){let b=btn(w.controls,'',()=>$(id).click(),'plain '+(['undo','redo','save','home'].includes(id)?'optional':''));b.title=$(id).title;b.dataset.cmd=id;icon(b,id==='play'&&playing?'pause':id);return b}
 link('undo');link('redo');el('output',w.controls,clock(head)).id='mixTime';link('home');link('play').className='primary';link('stop');link('save');
 btn(w.controls,'□',()=>w.querySelector('.bar').dispatchEvent(new MouseEvent('dblclick')),'plain optional').title='Развернуть';
 el('div',w.work).id='buses';el('div',w.work).id='rack';mixer()
}
function closeWindows(){for(let w of [...pluginWindows.values()])w.close();mixWindow?.close()}
function mixer(){
 for(let [fx,w] of pluginWindows)if(!s.mixer[w.bus].slots.includes(fx))w.close();else w.sync()
 if(!mixWindow)return;
 let b=$('buses'),rack=$('rack'),scroll=b.scrollLeft,scrollY=rack.scrollTop;
 b.replaceChildren();rack.replaceChildren();vuBars=[];mixMeters=[];
 s.mixer.forEach((m,k)=>{
  let ch=el('div',b,'','channel'+(k===bus?' chosen':'')),num=m.slots.filter(Boolean).length;
  let color=k===0||k===1?'var(--beat)':k===2||num||s.lanes.some(l=>l.clips.some(c=>route(l,c)===k))?'var(--voice)':'var(--sub)';
  ch.style.setProperty('--tint',color);
  let choose=()=>{bus=k;mixer()};
  btn(ch,k?pad(k):'M',choose,'channelNo');el('b',ch,channelName(k));m.pan??=0;
  dial(ch,'Панорама',m,'pan',-1,1,.01,0,'','mini pan');
  let r=el('div',ch,'','row');
  for(let key of k?['mute','solo']:['mute'])btn(r,k?(key==='mute'?'M':'S'):'Mute',()=>{remember();m[key]=!m[key];mixer();syncSound(true)},m[key]?'active':'');
  fader(ch,m,k);btn(ch,'FX  '+(num||'–'),choose,'fxCount '+(num?'on':''));
  ch.onclick=e=>{if(e.target===ch||e.target.tagName==='B')choose()}
 });
 b.scrollLeft=scroll;
 let chosen=b.children[bus],pos=chosen.offsetLeft-b.offsetLeft;
 if(pos+chosen.offsetWidth>b.scrollLeft+b.clientWidth||bus&&pos<b.scrollLeft+64||bus===0)b.scrollLeft=pos-(b.clientWidth-chosen.offsetWidth)/2;
 const k=bus,m=s.mixer[k],hdr=el('div',rack,'','row');
 let chooser=el('select',hdr,'','space');
 chooser.title='Канал микшера';s.mixer.forEach((v,j)=>chooser.add(new Option((j?pad(j)+'   ':'')+channelName(j),j)));
 chooser.value=k;chooser.onchange=()=>{bus=+chooser.value;mixer()};
 btn(hdr,'✎',()=>{m.name??=channelName(k);edit('Имя канала',m,'name')},'plain').title='Переименовать';
 btn(hdr,m.bypass?'FX выкл':'FX  '+m.slots.filter(Boolean).length,()=>{remember();m.bypass=!m.bypass;mixer();syncSound(true)},m.bypass?'':'on').title='Обход всех эффектов';
 if(k){let send=btn(rack,'Посылы',()=>sends(k),'sends');el('b',send,Object.keys(m.sends||{}).join(', ')||'＋')}
 const slots=el('div',rack);slots.id='slots';
 m.slots.forEach((f,i)=>{
  let r=el('div',slots,'','row'+(f?' full':''));
  if(f){
   let handle=el('div',r,'','handle');el('span',handle,pad(i+1));handle.title='Перетащите для изменения порядка';
   let dest;
   handle.onpointerdown=e=>{handle.setPointerCapture(e.pointerId);dest=i};
   handle.onpointermove=e=>{
    if(!handle.hasPointerCapture(e.pointerId))return;
    let target=document.elementFromPoint(e.clientX,e.clientY)?.closest('#slots .row');
    slots.children[dest]?.classList.remove('drop');dest=[...slots.children].indexOf(target);target?.classList.add('drop')
   };
   handle.onpointerup=()=>{slots.children[dest]?.classList.remove('drop');if(dest>=0&&dest!==i)moveSlot(k,i,dest)};
   icon(btn(r,'',()=>{remember();f.on=!f.on;syncSound(true);mixer();pluginWindows.get(f)?.sync()},'power '+(f.on?'lit':'')),'power');
   let title=btn(r,titles[f.type],()=>openPlugin(k,f),'slot'+(f.on?'':' off'));title.style.setProperty('--color',tints[f.type]);
   const obj={mix:Math.round((f.mix??1)*100)};
   const display=dial(r,'Mix',obj,'mix',0,100,1,100,'%','mini',v=>{f.mix=v/100},()=>slotMenu(k,i));
   if(f.automation){let prev;mixMeters.push(()=>{let now=Math.round(100*wet(f,head));if(now!==prev)display(prev=now)})}
   btn(r,'•••',()=>slotMenu(k,i),'plain').title='Параметры слота'
  }else{
   el('small',r,pad(i+1));btn(r,'Пустой слот',()=>pick(k,i),'slot');btn(r,'＋',()=>pick(k,i),'plain')
  }
 });
 rack.scrollTop=scrollY;mixWindow.info.replaceChildren();
 if(selected&&k)btn(mixWindow.info,'Назначить клипу канал '+pad(k),()=>{remember();selected.bus=k;refresh()},'on');
 else mixWindow.info.textContent='Выберите клип на дорожке, чтобы назначить канал';
 mixWindow.hint.textContent='Клипов на канале   '+s.lanes.reduce((v,l)=>v+l.clips.filter(c=>!k||route(l,c)===k).length,0);
 showLevels()
}


function sends(k){
 dialog('Посылы · '+channelName(k));let m=s.mixer[k];m.sends??={};
 for(let i=1;i<=10;i++)if(i!==k){
  let r=el('div',box,'','row'),active=m.sends[i]!=null;
  btn(r,pad(i)+'  '+channelName(i),()=>{
   remember();if(active)delete m.sends[i];else m.sends[i]=-12;
   try{routing(s)}catch{delete m.sends[i];el('small',r,'Посыл образует цикл');return}
   refresh();sends(k)
  },active?'on':'');
  if(active)slider(r,'дБ',m.sends,i,-60,0)
 }
}
function pick(k,i){
 let slots=s.mixer[k].slots;
 dialog((slots[i]?'Заменить':'Добавить')+' эффект · '+pad(i+1));
 let grid=el('div',box,'','choices');
 for(let [type,name] of Object.entries(titles)){
  if(!k&&type==='tune')continue;
  let used=slots.flatMap((f,j)=>f?.type===type?[pad(j+1)]:[]);
  let b=btn(grid,name,()=>{
   remember();slots[i]=newFx(type);modal.close();refresh();openPlugin(k,slots[i])
  },used.length?'on':'');
  b.style.borderLeft='4px solid '+tints[type];
  if(used.length)el('small',b,used.join(', '))
 }
}
function moveSlot(k,i,j){
 let slots=s.mixer[k].slots;
 remember();[slots[i],slots[j]]=[slots[j],slots[i]];modal.close();refresh()
}
function slotMenu(k,i){
 let m=s.mixer[k],f=m.slots[i];
 dialog('FX '+pad(i+1)+' · '+titles[f.type]);
 btn(box,f.automation?'К автоматизации Mix':'Создать автоматизацию',()=>{
  let v=f.mix??1,start=range?.[0]??0;
  if(!f.automation){remember();f.automation={start,length:Math.max(1,(range?.[1]||duration(s)||8*SR)-start),smooth:false,points:[[0,v],[1,v]]}}
  modal.close();pluginWindows.get(f)?.close();mixWindow?.close();autoSel=f.automation;selected=null;group.clear();point=-1;
  refresh();view.scrollTop=rows.find(r=>r.env===autoSel).y-70;view.scrollLeft=Math.max(0,autoSel.start*zoom/SR-24)
 },'on');
 let r=el('div',box,'','row');
 for(let j of [i-1,i+1])if(j>=0&&j<10)btn(r,j<i?'Выше':'Ниже',()=>moveSlot(k,i,j),'space');
 btn(box,'Заменить эффект',()=>pick(k,i));btn(box,'Удалить эффект',()=>{remember();m.slots[i]=null;modal.close();refresh()}).style.color='#ff7878'
}
function plotFx(canvas,f,col,index){
 const g=canvas.getContext('2d'),v=f.values||[],t=f.type,eq=t==='eq',height=eq?340:152;
 g.clearRect(0,0,880,height);g.lineCap='round';g.lineJoin='round';
 function line(x,y,r,b,ink,w=1){g.strokeStyle=ink;g.lineWidth=w;g.beginPath();g.moveTo(x,y);g.lineTo(r,b);g.stroke()}
 for(let x=0;x<880;x+=55)line(x,0,x,height,'#ffffff0d');
 for(let y=height/2%24;y<height;y+=24)line(0,y,880,y,'#ffffff11');
 function path(trace,opacity=1,fill=false){
  g.beginPath();g.globalAlpha=opacity;
  for(let i=0;i<=880;i+=2)g.lineTo(i,trace(i/880));
  g.lineWidth=3.6;g.strokeStyle=col;g.stroke();
  if(fill){
   let gr=g.createLinearGradient(0,0,0,height);gr.addColorStop(0,col+'99');gr.addColorStop(1,col+'05');
   g.lineTo(880,height);g.lineTo(0,height);g.fillStyle=gr;g.fill()
  }g.globalAlpha=1
 }
 if(t==='denoise'){
  const v=canvas.values;
  g.font='600 18px system-ui';g.fillStyle='#a7afc2';g.fillText('ВХОД',20,27);g.fillStyle=col;
  g.fillText('ПОСЛЕ',110,27);g.fillText('Подавление   '+(v?.[192]||0).toFixed(1)+' дБ',633,27);
  if(v)for(let i=0;i<96;i++)for(let j=0;j<2;j++){
   let amp=Math.min(1,Math.sqrt(v[i*2+j])*1.75)*51;
   line(12+i*9,88-amp,12+i*9,88+amp,j?col:'#748198',5)
  }
  return
 }
 if(eq){
  const coefs=eqCoeffs(f),px=hz=>Math.log10(hz/20)/3*880;
  line(0,170,880,170,'#ffffff47',2);
  g.font='19px system-ui';g.fillStyle='#a5b1c2';g.textAlign='center';
  for(let hz of [50,100,200,500,1000,2000,5000,10000]){
   let x=px(hz);line(x,0,x,310,'#ffffff16');g.fillText(hz<1000?hz:hz/1000+'k',x,330)
  }
  path(x=>{
   let w=TAU*20*1000**x/SR,c=Math.cos(w),d=Math.cos(2*w),sn=Math.sin(w),e=Math.sin(2*w);
   let amp=(a,b,z)=>(a+b*c+z*d)**2+(b*sn+z*e)**2;
   let y=0;for(let [a,b,z,h,j] of coefs)y+=10*Math.log10(amp(a,b,z)/amp(1,h,j));
   return clamp(170-y*10,-10,350)
  },1,true);
  f.bands.forEach(([hz,db],i)=>{
   let x=px(hz),y=170-db*10;
   g.beginPath();g.arc(x,y,18,0,TAU);g.fillStyle=i===index?col:'#101b25';g.fill();g.strokeStyle=col;g.lineWidth=3;g.stroke();
   g.fillStyle=i===index?'#0c1820':col;g.font='bold 21px system-ui';g.fillText(i+1,x,y+7)
  })
 }else if(t==='delay'){
  for(let i=0;i<32;i++){
   let x=15+i*(40+f.ms*.16);if(x>878)break;
   let a=i?54*f.wet*.01*(f.feedback/100)**((i-1)*.52)+2:52,mid=76+(!i||!f.ping?0:i%2?25:-25);
   line(x,mid-a,x,mid+a,i?col:'#eef6ff',5)
  }
 }else if(t==='reverb'){
  for(let i=0;i<145;i++){
   const h=Math.abs(Math.sin(i*17.9))*64*Math.exp(-i*.034/f.time),x=28+1.4*f.pre+i*6;
   line(x,76-h,x,76+h,col+'bb',3)
  }line(14,18,14,134,'#ffffff',5)
 }else if(t==='stereo'){
  for(let i=1;i<=6;i++){
   g.beginPath();g.ellipse(440+f.pan*2,76,15+i*f.width*.22,i*11,0,0,TAU);g.strokeStyle=col+(i===6?'fc':'66');g.lineWidth=2;g.stroke()
  }
 }else if(t==='glow'||t==='dirt'){
  let amt=t==='glow'?f.amount:v[0]+v[1];
  line(20,138,860,14,'#ffffff40',2);path(x=>76-62*Math.tanh((2*x-1)*(1+amt*.05)))
 }else if(t==='air'||t==='deess'){
  const pos=t==='air'?.6:v[0]/16000;
  for(let i=0;i<70;i++){
   const x=i/70,h=60-11*Math.sin(i*73)+14*Math.cos(i*i);
   line(i*12.7,148,i*12.7,148-h,col+'59',6)
  }
  path(x=>t==='air'?92-v[0]*.35*x-v[1]*.45*x**3:42+v[2]*.75*Math.exp(-130*(x-pos)**2),1,true)
 }else if(t==='tune'){
  for(let i=0;i<9;i++)line(i*100,76+Math.round(Math.sin(i)*2)*24,i*100+80,76+Math.round(Math.sin(i)*2)*24,col,6);
  path(x=>76+48*Math.sin(x*9)+12*Math.cos(x*95)*(1-f.amount/100),.48)
 }else{
  let freq=t==='formant'?5*2**(v[0]/12):t==='double'?4+f.rate:2+v[0];
  for(let i=0;i<4;i++)path(x=>76+Math.sin(x*freq*TAU+i*.3+(t==='flanger'?Math.sin(x*TAU*2):0))*(52-i*6)*(t==='formant'?.6+.4*Math.cos(x*TAU*(3+v[1]/8)):1),1-i*.22)
 }
}


function openPlugin(k,f){
 if(pluginWindows.has(f))return pluginWindows.get(f).up();
 let t=f.type,eq=t==='eq',accent=tints[t],index=1,queued=false;
 let w=floatPanel('fx-'+t,titles[t],Math.min(innerWidth-16,560),Math.min(innerHeight-12,t==='denoise'?491:eq?452:t==='delay'||t==='stereo'?456:t==='tune'?410:360),accent,()=>pluginWindows.delete(f));
 w.bus=k;pluginWindows.set(f,w);
 let power=btn(w.controls,'',()=>{remember();f.on=!f.on;w.sync();mixer();syncSound(true)});
 let graph=el('canvas',w.work,'','graph'+(eq?' eq':''));graph.width=880;graph.height=eq?340:152;
 graph.setAttribute('aria-label',titles[t]+(eq?' · перетащите точки для изменения частоты и усиления':''));
 w.hint.textContent='2 касания  ·  сброс';
 function plot(){if(!queued){queued=true;requestAnimationFrame(()=>{queued=false;if(w.isConnected)plotFx(graph,f,accent,index)})}}
 w.sync=()=>{
  w.compare?.();if(!f.on)graph.values=null;
  power.className=f.on?'primary':'';power.textContent=f.on?'Вкл':'Выкл';graph.style.opacity=f.on?'1':'.45';
  w.info.textContent=pad(k)+'  ·  '+channelName(k)+'   /   FX '+pad(s.mixer[k].slots.indexOf(f)+1);
  plot()
 };
 w.sync();
 const knobs=el('div',w.work,'','dials'),displays={};
 let units={cut:'Гц',ref:'Гц',pre:'мс',time:'с',tone:'Гц',bass:'Гц',rate:'Гц',depth:'мс',ms:'мс',trim:'дБ',mode:''};
 for(let j of t==='denoise'?[0,1]:t==='delay'?[0,1,3,2]:param[t].keys()){
  let [name,reset,lo=0,hi=100,key,step=1]=param[t][j];
  let obj=key?f:(f.values??=[]),p=key||j;obj[p]??=reset;
  let unit=units[key]??({'Выход':'дБ','Порог':'дБ','Частота':'Гц','Скорость':'Гц','Питч':'пт','Форманта':'пт'}[name]||'%');
  displays[p]=dial(knobs,name.split(',')[0],obj,p,lo,hi,step,reset,unit,'',plot)
 }
 function push(key,value){
  remember();f[key]=value;displays[key]?.();plot();syncSound(true)
 }
 function toggleFlag(r,label,key){
  let b=btn(r,label,()=>{push(key,!f[key]);b.classList.toggle('on',!!f[key])},f[key]?'on':'')
 }
 if(t==='denoise'){
  w.classList.add('denoiser');
  let last=0;
  w.scope=data=>{graph.values=playing&&f.on?data:null;plot()};
  w.traceRequest=()=>{
   if(!playing||!f.on||s.mixer[k].bypass){if(graph.values)w.scope(null);return}
   if(performance.now()-last<45)return;last=performance.now();
   streamPort?.postMessage({trace:{bus:k,slot:s.mixer[k].slots.indexOf(f)}})
  };
  const modes=el('div',w.work,'','row'),ab=el('div',w.work,'','row');
  ['Natural','Balanced','Extreme'].forEach((label,i)=>btn(modes,label,()=>{
   remember();f.values[2]=i;w.compare();syncSound(true)
  }));
  ['Оригинал','Обработка'].forEach((label,i)=>btn(ab,label,()=>{if(+f.on!==i)power.click()}));
  w.compare=()=>{
   [...modes.children].forEach((b,i)=>b.classList.toggle('on',i===f.values[2]));
   [...ab.children].forEach((b,i)=>b.classList.toggle('on',i===+f.on))
  };w.compare()
 }else if(eq){
  const readout=el('div',knobs,'','bandinfo'),qWrap=el('div',knobs,'','qWrap');
  function select(i){
   index=i;let [hz,db]=f.bands[i];readout.textContent='Полоса '+(i+1)+'   ·   '+Math.round(hz)+' Гц\n'+(db>0?'+':'')+(+db).toFixed(1)+' дБ';
   if(qWrap.band!==i){
    qWrap.replaceChildren();qWrap.band=i;
    if(i===1||i===2)dial(qWrap,'Добротность',f.bands[i],2,.35,6,.01,1,'','',plot)
    else qWrap.textContent=i?'Верхняя полка':'Нижняя полка'
   }
   plot()
  }
  select(1);
  let last=0,id,reset=false;
  graph.onpointerdown=e=>{
   let r=graph.getBoundingClientRect(),dist=Infinity;
   f.bands.forEach(([hz,db],i)=>{
    let d=Math.hypot(r.left+r.width*Math.log10(hz/20)/3-e.clientX,r.top+r.height*(170-10*db)/340-e.clientY);
    if(d<dist){dist=d;id=i}
   });
   if(dist>34)return;
   graph.setPointerCapture(e.pointerId);remember();reset=last&&performance.now()-last<320&&id===index;
   if(reset){f.bands[id]=newFx('eq').bands[id];qWrap.band=null;syncSound(true);last=0}else last=performance.now();
   select(id)
  };
  graph.onpointermove=e=>{
   if(reset||!graph.hasPointerCapture(e.pointerId))return;
   let r=graph.getBoundingClientRect(),band=f.bands[index];last=0;
   band[0]=clamp(Math.round(20*1000**((e.clientX-r.left)/r.width)),30,18000);
   band[1]=clamp(Math.round(170-340*(e.clientY-r.top)/r.height)/10,-15,15);select(index);syncSound(true)
  }
 }else if(t==='delay'){
  let r=el('div',w.work,'','row');
  for(let [label,v] of [['1/16',.25],['1/8',.5],['1/8.',.75],['1/4',1]])btn(r,label,()=>push('ms',clamp(Math.round(60000*v/s.bpm),10,1500)));
  toggleFlag(r,'Ping-pong','ping');
  let fx=btn(el('div',w.work,'','row'),'Только FX  ·  для посыла',()=>push('wet',100));
  fx.title='Установить 100% обработанного сигнала'
 }else if(t==='tune'){
  let r=el('div',w.work,'','row');
  if(s.keyMode&&s.keyRoot>=0)btn(r,'Из проекта',()=>{
   remember();f.root=s.keyRoot;f.scale=s.keyMode;
   const boxes=r.querySelectorAll('select');boxes[0].value=f.root;boxes[1].value=f.scale;syncSound(true)
  });
  for(let [key,options] of [['root','C C♯ D D♯ E F F♯ G G♯ A A♯ B'.split(' ')],['scale',['Хроматическая','Мажор','Минор','Гарм. минор','Мажорная пентатоника','Минорная пентатоника',...(f.scale===6?['Своя']:[])]]]){
   let list=el('select',r,'','space');options.forEach((v,i)=>list.add(new Option(v,i)));list.value=f[key]||0;list.onchange=()=>push(key,+list.value)
  }
 }else if(t==='stereo'){
  let r=el('div',w.work,'','row');
  for(let [name,key] of [['Моно НЧ','bassOn'],['L ⇄ R','flip'],['Ø L','invL'],['Ø R','invR']])toggleFlag(r,name,key);
  let modes=el('div',w.work,'','row');
  ['Stereo','Mid','Side'].forEach((v,i)=>btn(modes,v,()=>{push('listen',i);[...modes.children].forEach((b,j)=>b.classList.toggle('on',i===j))},i===(f.listen||0)?'on':''))
 }
}

