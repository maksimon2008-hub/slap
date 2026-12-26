'use strict';
let W=0,H=0,left=180,topY=45,drag,rows=[],endFrame=0,paintQueued=false,group=new Set(),autoSel=null,point=-1;
const pad=n=>String(n).padStart(2,'0');
const atX=t=>left+t*zoom/SR-view.scrollLeft,frame=x=>Math.round(clamp((x-left+view.scrollLeft)*SR/zoom,0,endFrame));
function automationRows(){
 const list=[];
 s.mixer.forEach((m,k)=>m.slots.forEach((fx,j)=>{
  if(fx?.automation)for(let env of [fx.automation,...(fx.automationExtra||[])])list.push({env,fx,k,j})
 }));
 return list
}
function layout(){
 W=view.clientWidth;H=view.clientHeight;left=W<570?116:W<900?154:196;
 let scale=Math.min(2,devicePixelRatio);
 if(canvas.width!==Math.round(W*scale)||canvas.height!==Math.round(H*scale)){
  canvas.style.width=W+'px';canvas.style.height=H+'px';canvas.width=Math.round(W*scale);canvas.height=Math.round(H*scale);ctx.setTransform(scale,0,0,scale,0,0)
 }
 let y=topY;rows=[];endFrame=Math.max(duration(s),take?.end||0);
 const visible=take&&!s.lanes.includes(take.lane)?[...s.lanes,take.lane]:s.lanes;
 visible.forEach((l,k)=>{
  const layers=new Map();
  for(let c of l.clips){let id=c.layer||0;if(!layers.has(id))layers.set(id,[]);layers.get(id).push(c)}
  // Keep the drop targets stable until the pointer is released.
  if(drag?.items)for(let p of drag.oldRows[k].parts)if(!layers.has(p.id))layers.set(p.id,[]);
  if(take?.lane===l&&!layers.has(take.layer))layers.set(take.layer,[]);
  if(!layers.size)layers.set(0,[]);
  let h=Math.max(118,Math.min(138,Math.floor((H-topY-2)/Math.min(5,s.lanes.length)))),pct=clamp(l.heightPct??100,0,200)/100;
  const normal=Math.max(h,88*layers.size),height=pct<=1?86+(normal-86)*pct:normal*pct,step=height/layers.size;

  let parts=[...layers.keys()].sort((a,b)=>a-b).map((id,i)=>({id,y:y+i*step,h:step,clips:layers.get(id).sort((a,b)=>a.start-b.start)}));
  rows.push({k,l,y,h:height,parts});y+=height
 });
 for(let a of automationRows()){rows.push({...a,y,h:168});y+=168;endFrame=Math.max(endFrame,a.env.start+a.env.length)}
 endFrame=Math.min(limit,endFrame+60*SR);
 boardWidth();$('board').style.height=Math.max(H,y+60)+'px'
}
function boardWidth(){
 zoom=clamp(zoom,Math.max(.08,(W-left)*SR/endFrame),1500);
 $('board').style.width=Math.max(W,Math.ceil(left+zoom*endFrame/SR))+'px'
}
let wheelZoom=null,lastScrollX=-1,lastScrollY=-1;
function fit(){
 wheelZoom=null;layout();zoom=(W-left-22)*SR/Math.max(duration(s),8*SR);
 boardWidth();view.scrollLeft=0;draw()
}
// Collect trackpad deltas before moving the viewport. One paint sees one scale
// and its matching scroll position, including at the limits of the timeline.
function scaleBy(a,x=(W+left)/2){
 const current=wheelZoom?.zoom??zoom,scroll=wheelZoom?.scroll??view.scrollLeft;
 const pivot=clamp(x-left,0,W-left);
 const next=clamp(current*a,Math.max(.08,(W-left)*SR/endFrame),1500);
 if(next===current)return;
 const target=(scroll+pivot)*next/current-pivot;
 wheelZoom={zoom:next,scroll:clamp(target,0,Math.max(0,left+next*endFrame/SR-W))};
 draw()
}
function flushZoom(){
 if(!wheelZoom)return;
 zoom=wheelZoom.zoom;boardWidth();view.scrollLeft=wheelZoom.scroll;wheelZoom=null
}
function needle(){
 let f=head;
 if(playing&&lastReport)f+=Math.min(1024,(performance.now()-lastReport)*SR/1000);
 if(loopRegion()&&f>=range[1]&&playing)f=range[0]+(f-range[1])%(range[1]-range[0]);
 const time=clock(f);
 if($('time').textContent!==time){$('time').textContent=time;let m=$('mixTime');if(m)m.textContent=time}
 const x=atX(f);
 $('needle').hidden=x<left||x>W-1;$('needle').style.transform='translate3d('+x+'px,0,0)';
 $('needle').style.background=recorder?'#ff696d':'var(--fg)'
}
let suspendFollow=0,autoLabels=[];
function updateLabels(){
 if(!autoLabels.length)return;
 for(let label of autoLabels){
  let {a,fx,y}=label;
  let v=Math.round(100*(autoSel===a&&a.points[point]?a.points[point][1]:wet(fx,head)));
  if(v===label.v)continue;
  label.v=v;ctx.fillStyle=colors.panel;ctx.fillRect(4,y+50,left-8,25);
  ctx.fillStyle=label.color;ctx.font='550 15px Roboto, system-ui, sans-serif';ctx.fillText('Mix   '+v+'%',12,y+68)
 }
}
function follow(){if(atX(head)<left||atX(head)>W-10)view.scrollLeft=head*zoom/SR-16}
let ticking=false;
function tick(){
 if(ticking||!playing)return;
 ticking=true;
 requestAnimationFrame(()=>{
  ticking=false;if(!playing)return;
  if(!drag&&performance.now()>suspendFollow)follow();needle();showLevels();updateLabels();if(take)preview();tick()
 })
}
let colors={};
function draw(){if(paintQueued)return;paintQueued=true;requestAnimationFrame(()=>{paintQueued=false;paint()})}
function paint(){
 if(!W||!H)return;
 flushZoom();lastScrollX=view.scrollLeft;lastScrollY=view.scrollTop;
 const {bg,panel,ac,voice,beat,fg,sub,key}=colors,sy=view.scrollTop;
 function rect(x,y,w,h,color,r=0){ctx.fillStyle=color;if(r){ctx.beginPath();ctx.roundRect(x,y,w,h,r);ctx.fill()}else ctx.fillRect(x,y,w,h)}
 function line(x,y,r,b,color,width=1){ctx.beginPath();ctx.moveTo(x,y);ctx.lineTo(r,b);ctx.strokeStyle=color;ctx.lineWidth=width;ctx.stroke()}
 function text(str,x,y,color=fg,size=13,width=300,weight=550){
  if(width<4)return;ctx.fillStyle=color;ctx.font=weight+' '+size+'px Roboto, system-ui, sans-serif';ctx.fillText(String(str),x,y,width)
 }
 function dot(x,y,r,color){ctx.fillStyle=color;ctx.beginPath();ctx.arc(x,y,r,0,TAU);ctx.fill()}
 autoLabels=[];rect(0,0,W,H,bg);rect(0,0,W,topY,panel);
 const bar=240*SR/s.bpm,unit=bar*zoom/SR;
 let mult=1;while(unit*mult<65)mult*=2;
 let step=unit*mult;
 for(let i=Math.floor(view.scrollLeft/step);i*step-view.scrollLeft<W-left;i++){
  const x=left+i*step-view.scrollLeft;
  if(x>=left){text(i*mult+1,x+7,17,fg,12);text(clock(Math.round(bar*i*mult)).slice(0,5),x+7,34,sub,11,100,450)}
  for(let j=0;j<4;j++){let px=x+j*step/4;if(px>=left)rect(Math.floor(px),j?topY:0,1,H,fg+(j?'0c':'1b'))}
 }
 ctx.save();ctx.beginPath();ctx.rect(0,topY,W,H-topY);ctx.clip();
 const anySolo=s.lanes.some(l=>l.solo);
 for(let row of rows){
  const y=row.y-sy,{l,k,h}=row;
  if(y+h<=topY||y>=H)continue;
  let color=l?(isRGB(l.rgb)?asColor(l.rgb):l.voice?voice:beat):colors.fg===presets.Breeze[3]?ac:tints[row.fx.type];
  ctx.save();ctx.beginPath();ctx.rect(left,y,W-left,h);ctx.clip();
  if(l){
   for(let part of row.parts){
    let py=part.y-sy,height=part.h-11;
    if(py+part.h<=topY||py>H)continue;
    if(part.h<28){
     for(const c of part.clips){
      const x=atX(c.start),w=Math.max(2,c.length*zoom/SR);
      if(x+w>left&&x<W)rect(x,py,w,Math.max(.5,part.h-1),color+(group.has(c)||c===selected?'ff':'88'),1)
     }
     continue
    }
    ctx.globalAlpha=l.mute||anySolo&&!l.solo?.44:1;
    let prev=null;
    for(let c of part.clips){
     let x=atX(c.start),w=Math.max(4,c.length*zoom/SR),end=x+w;
     if(end<left||x>W)continue;
     let chosen=c===selected||group.has(c);
     rect(x+1,py+5,w-2,height,bg,9);rect(x+1,py+5,w-2,height,color+(chosen?'44':'26'),9);
     ctx.lineWidth=chosen?2:1;ctx.strokeStyle=color+(chosen?'ff':'77');ctx.stroke();
     const x0=Math.max(left,x),x1=Math.min(end,W);
     ctx.save();ctx.beginPath();ctx.rect(x0,py+6,x1-x0,height-2);ctx.clip();
     if(height>=40)text(pad(route(l,c))+'  ·  '+c.name,x0+11,py+24,color,12);
     const a=files.get(c.file),dx=SR/zoom,frac=Math.round(x)-x;
     let level=0,factor=64;
     while(level+1<a.levels.length&&factor*8<=dx){factor*=4;level++}
     const peaks=a.levels[level],mid=py+5+(height+(height<40?0:19))/2,amp=(height-(height<40?4:30))*.49;
     const pcm=a.pcm,channels=a.ch;
     ctx.fillStyle=color;
     // Keep the amplitude envelope aligned to the clip. Fill whole columns
     // without partially overlapping translucent edges between adjacent bars.
     for(let px=Math.floor(x0);px<x1;px++){
      const offset=Math.max(0,(px-x-frac)*dx),start=c.offset+offset,stop=Math.min(c.offset+c.length,start+dx);
      let v=0;
      if(dx<128){
       const end=Math.min(pcm.length,Math.ceil(stop)*channels);
       for(let j=Math.floor(start)*channels;j<end;j++)v=Math.max(v,Math.abs(pcm[j]));
       v/=32768
      }else{
       const end=Math.min(peaks.length,Math.ceil(stop/factor));
       for(let j=Math.floor(start/factor);j<end;j++)v=Math.max(v,peaks[j])
      }
      const env=Math.min(1,c.attack?offset/c.attack:1,c.release?(c.length-offset)/c.release:1);
      const ah=Math.max(.65,amp*Math.sqrt(clamp(v*c.gain*env,0,1)));
      ctx.fillRect(px,mid-ah,1,ah*2)
     }
     if(c.attack)line(x,py+height+5,x+c.attack*zoom/SR,py+5,color);
     if(c.release)line(end-c.release*zoom/SR,py+5,end,py+height+5,color);
     if(chosen){
      if(on('select')){rect(x,py+5,w,3,ac);dot(end-14,py+19,7,ac)}
      else for(let j of [x+3,end-7])rect(j,mid-13,4,26,fg,2)
     }
     if(prev&&(prev.cross||c.cross)&&prev.start+prev.length>c.start){
      let hi=Math.min(end,atX(prev.start+prev.length));
      line(x,py+7,hi,py+height+3,fg+'bb');line(x,py+height+3,hi,py+7,fg+'bb')
     }
     ctx.restore();prev=c
    }
    ctx.globalAlpha=1;
    if(take?.lane===l&&part.id===take.layer){
     const x=atX(take.start),end=atX(take.end),red='#ff696d';
     const x0=Math.max(left,x),x1=Math.min(W,end),mid=py+5+(height+14)/2;
     if(x1>x0){
      rect(x,py+5,end-x,height,red+'30',8);
      ctx.strokeStyle=red;ctx.lineWidth=1.5;ctx.stroke();
      ctx.fillStyle=red;
      const frameWidth=zoom*240/SR;
      for(let j=x0;j<x1;j+=2){
       const from=Math.floor((j-x)/frameWidth),to=Math.ceil((j+2-x)/frameWidth);
       let peak=0;
       for(let i=from;i<to;i++)peak=Math.max(peak,take.peaks[i]||0);
       let amp=Math.max(1,Math.sqrt(Math.min(1,peak))*(height-22)*.48);
       ctx.fillRect(j,mid-amp,1.8,2*amp)
      }
     }
     let tag=clamp(x0+6,left+6,W-86);
     rect(tag,py+10,76,20,bg,6);dot(tag+10,py+20,4,red);text('ЗАПИСЬ',tag+19,py+24,red,11);
    }else if(!part.clips.length)text(l.voice?'Запись вокала':'+  Импорт бита',left+(W-left)/2-52,py+height/2+9,sub,14);
   }
  }else{
   let {env:a,fx}=row,x=atX(a.start),w=a.length*zoom/SR,chosen=autoSel===a||group.has(a);
   rect(x,y+5,w,158,color+'20',8);rect(x,y+5,w,30,color+(chosen?'77':'38'),7);
   ctx.save();ctx.beginPath();ctx.rect(x,y+5,w,158);ctx.clip();
   text('↔    MIX    /    '+titles[fx.type],Math.max(left,x)+10,y+25,color,12);
   rect(x+w-6,y+11,3,17,color);let last;
   for(let i=0;i<5;i++)rect(x,y+48+i*25,w,1,color+'23');
   for(let j=Math.max(left,x);j<=Math.min(W,x+w)+2;j+=2){
    let v=y+148-100*wet({mix:a.points.at(-1)[1],automation:a},Math.min(a.start+a.length-.001,a.start+(j-x)*SR/zoom));
    if(last!=null)line(j-2,last,j,v,color,2);last=v;rect(j,v,2,y+148-v,color+'25')
   }
   ctx.restore();
   a.points.forEach(([u,v],i)=>{dot(x+u*w,y+148-100*v,8,bg);dot(x+u*w,y+148-100*v,chosen&&point===i?7:4.7,color)})
  }
  ctx.restore();
  rect(0,y,left,h,panel);rect(0,y+h-1,W,1,fg+'17');
  if(l){
   if(s.armed===k&&l.voice){rect(0,y,left,h,color+'18');rect(0,y,3,h,color)}
   text(l.name,13,y+19,fg,14,left-45,650);
   for(const dy of [15,19,23])rect(left-25,y+dy,13,1.5,sub,1);
   const input=laneBus(l);text(pad(input)+' · '+channelName(input),13,y+34,sub,10,left-23,500);
   if(isRGB(l.rgb))rect(0,y,3,h,color);
   ['mute','solo'].forEach((m,i)=>{
    rect(13+i*42,y+42,36,36,l[m]?ac:key,10);text(i?'S':'M',25+i*42,y+65,l[m]?colors.on:sub,13)
   });
   if(left>135)text(Math.round(l.volume*100)+'%',left-48,y+65,color,12,43);
   if(h>=114){rect(14,y+102,left-30,4,key,2);let z=clamp(l.volume/2,0,1)*(left-30);
   rect(14,y+102,z,4,color,2);dot(14+z,y+104,6,color)}
  }else{
   let {env:a,j,fx}=row;
   text(pad(k)+'   /   FX '+pad(j+1),12,y+23,color,12);text(titles[fx.type],12,y+44,fg,14,left-21);
   let v=Math.round(100*(autoSel===a&&a.points[point]?a.points[point][1]:wet(fx,head)));
   if(y+50>=topY&&y+75<=H&&!range)autoLabels.push({a,fx,y,v,color});
   text('Mix   '+v+'%',12,y+68,color,15);
   rect(8,y+78,left-16,36,key,8);text(a.smooth?'Плавно':'Линии',20,y+101,fg,13);
   if(a===autoSel&&point>0&&point<a.points.length-1){rect(8,y+121,left-16,36,key,8);text('− Точка',20,y+144,'#ff746f')}
  }
 }
 ctx.restore();rect(0,0,left,topY,panel);text('ДОРОЖКИ',14,28,sub,11);rect(left-1,0,1,H,fg+'1c');
 if(range){let x=Math.max(left,atX(range[0])),w=atX(range[1])-x;if(w>0){rect(x,0,w,H,ac+'18');rect(x,0,w,3,ac)}}
 if(drag?.box&&drag.moved){let r=drag.box;rect(r.x,r.y,r.w,r.h,ac+'22');ctx.strokeStyle=ac;ctx.strokeRect(r.x,r.y,r.w,r.h)}
 if(drag?.alt&&drag.moved&&(drag.items||drag.trim)){
  const delta=drag.applied||0,ms=delta*1000/SR;
  const label='Alt   ·   '+(ms>0?'+':'')+ms.toFixed(2)+' мс';
  const x=clamp(drag.lastX-80,left,W-174);
  rect(x,7,168,30,panel,9);text(label,x+10,27,ac,12,148)
 }
 needle()
}


function snap(f,skip=new Set(),length=0){
 let step=SR*60/s.bpm,best=f,d=10*SR/zoom;
 if(on('snap')){
  for(let offset of length?[0,length]:[0]){
   function check(t){let gap=Math.abs(t-offset-f);if(gap<d){best=t-offset;d=gap}}
   check(Math.round((f+offset)/step)*step);check(head);
   for(let l of s.lanes)for(let c of l.clips)if(!skip.has(c)){check(c.start);check(c.start+c.length)}
  }
 }
 return Math.round(clamp(best,0,limit-length))
}
function pointer(e){
 let r=canvas.getBoundingClientRect(),x=e.clientX-r.left,y=e.clientY-r.top,v=y+view.scrollTop;
 let row=rows.find(a=>v>=a.y&&v<a.y+a.h),part=row?.parts?.find(a=>v>=a.y&&v<a.y+a.h);
 return {x,y,v,row,part,f:frame(x),alt:!!e.altKey}
}
function actions(){
 let chosen=!!(selected||autoSel);
 $('split').disabled=!chosen||group.size>0;
 for(let id of ['del','copy'])$(id).disabled=!chosen&&!group.size;
 $('del').title=group.size?'Удалить выделенное · '+group.size:'Удалить клип';
 $('copy').title=group.size?'Дублировать вперёд · '+group.size:'Дубль';
 $('clip').disabled=!selected&&!selectedClips().length;let label=on('select')?'Выбрано · '+group.size:'Выделение';
 if($('select').textContent!==label){$('select').textContent=label;icon($('select'),'select')}
 let laneName=voiceLane()?.name||'Вокал';
 if($('armed').textContent!==laneName)$('armed').textContent=laneName
}
function selectItem(c,a=null){
 selected=c;autoSel=a;point=-1;
 if(c){let l=owner();if(l){bus=route(l,c);s.armed=s.lanes.indexOf(l)}}
 actions();mixer();draw()
}
function itemsIn(r){
 let hits=new Set();
 function test(c,y,h){if(atX(c.start)<=r.x+r.w&&atX(c.start+c.length)>=r.x&&y+h-6>=r.y&&y+6<=r.y+r.h)hits.add(c)}
 for(let row of rows){
  if(row.env)test(row.env,row.y-view.scrollTop,row.h);
  else for(let p of row.parts)for(let c of p.clips)test(c,p.y-view.scrollTop,p.h)
 }
 return hits
}
function startMove(d,items){
 d.items=new Set(items);d.starts=[...items].map(c=>({c,t:c.start,k:s.lanes.findIndex(l=>l.clips.includes(c)),layer:c.layer||0,cross:c.cross}));
 d.lo=Math.min(...d.starts.map(a=>a.t));d.hi=Math.max(...d.starts.map(a=>a.t+a.c.length));
 d.audio=d.starts.filter(a=>a.k>=0);d.oldRows=rows;d.oldLanes=s.lanes.map(l=>l.clips.slice())
}
// Keep the initial grab point under the pointer. Alt only bypasses snapping.
function dragFrames(d,p){
 d.alt=p.alt;d.lastX=p.x;
 return (p.x-d.x+view.scrollLeft-d.x0)*SR/zoom
}
function clipAt(p){
 const hits=p.part?.clips.filter(c=>atX(c.start)<=p.x&&Math.max(atX(c.start+c.length),atX(c.start)+4)>=p.x);
 return p.part&&p.v-p.part.y<p.part.h*.45?hits[0]:hits?.at(-1)
}
function moveItems(d,p){
 const delta=dragFrames(d,p);let dy=0;
 if(d.audio.length&&d.row?.l&&Math.abs(p.y-d.y)>22){
  let target=d.oldRows.find(r=>r.l&&p.v>=r.y&&p.v<r.y+r.h);
  if(target)dy=clamp(target.k-d.row.k,-Math.min(...d.audio.map(a=>a.k)),s.lanes.length-1-Math.max(...d.audio.map(a=>a.k)))
 }
 let vertical=dy||d.audio.length===1&&p.part&&Math.abs(p.y-d.y)>22&&p.part.id!==d.audio[0].layer;
 let dt=p.alt?Math.round(clamp(delta,-d.lo,limit-d.hi)):
  vertical&&Math.abs(p.x-d.x)<15?0:snap(d.lo+delta,d.items,d.hi-d.lo)-d.lo;
 d.applied=dt;
 if(d.lastDy!==dy){
  s.lanes.forEach((l,i)=>l.clips=dy?d.oldLanes[i].filter(c=>!d.items.has(c)):d.oldLanes[i].slice());
  if(dy)for(let a of d.audio)s.lanes[a.k+dy].clips.push(a.c);d.lastDy=dy
 }
 for(let a of d.starts){
  const c=a.c;c.start=a.t+dt;
  if(a.k<0)continue;
  c.layer=d.audio.length===1&&Math.abs(p.y-d.y)>22&&p.part?p.part.id:a.layer;
  c.cross=!!a.cross||s.lanes[a.k+dy].clips.some(o=>!d.items.has(o)&&o.layer===c.layer&&o.start<c.start+c.length&&o.start+o.length>c.start)
 }
 if(selected&&d.audio.length)s.armed=d.audio[0].k+dy;
 layout();syncSound();draw()
}
let ctrlGroup=false;
function bindTimeline(){
 $('fit').onclick=fit;$('zoomIn').onclick=()=>scaleBy(1.45);$('zoomOut').onclick=()=>scaleBy(.69);
 $('select').onclick=()=>{ctrlGroup=false;group.clear();selectItem(null);if(toggle('select'))toast('Касайтесь клипов или обведите их рамкой. Тяните выбранное для переноса.');actions()};
 const fingers=new Map();let lastTap;
 // Safari may synthesize a click on the new dialog under the finger.
 canvas.addEventListener('touchend',e=>{if(e.cancelable)e.preventDefault()},{passive:false});
 canvas.onpointerdown=e=>{
  if(e.button>1)return;
  if(wheelZoom)paint();
  let p=pointer(e),{x,y,f,v,row:r,part}=p,l=r?.l,a=r?.env;
  canvas.setPointerCapture(e.pointerId);fingers.set(e.pointerId,p);
  if(fingers.size>1){
   if(drag?.saved)restore(undo,redo);
   let [u,b]=fingers.values(),center=(u.x+b.x)/2;
   drag={pinch:true,distance:Math.max(1,Math.hypot(u.x-b.x,u.y-b.y)),z:zoom,frame:frame(center)};return
  }
  let d=drag={...p,id:e.pointerId,x0:view.scrollLeft,y0:view.scrollTop,t:performance.now()};
  if(e.button===1)return;
  if(y<topY){
   if(x<left)return;
   if(on('range')||e.shiftKey){d.range=true;d.f=p.alt?f:snap(f)}else{seek(f);d.seek=true}
   return
  }
  let ry=v-r?.y;
  if(x<left){
   if(l){
    if(ry<36&&x>=left-35){d.resize=l;d.pct=l.heightPct??100;return}
    if(ry>=37&&ry<=83&&x<=94){let m=x<53?'mute':'solo';remember();l[m]=!l[m];refresh();drag=null}
    else if(r.h>=114&&ry>=86&&ry<120){d.gain=l;remember();l.volume=clamp((x-14)/(left-30)*2,0,2);draw();syncSound()}
    else d.header=l
   }else if(a){
    if(ry>78&&ry<117){remember();a.smooth=!a.smooth;refresh()}
    else if(ry>=120&&a===autoSel&&point>0&&point<a.points.length-1){remember();a.points.splice(point,1);point=-1;refresh()}
    else selectItem(null,a)
   }
   return
  }
  let c=clipAt(p),item=c||(a&&f>=a.start&&f<=a.start+a.length?a:null);
  if((e.ctrlKey||e.metaKey)&&!e.altKey){
   if(!on('select')){
    ctrlGroup=true;$('select').classList.add('on');
    if(selected||autoSel)group.add(selected||autoSel);
    selectItem(null)
   }
  }else if(ctrlGroup&&!group.has(item)){
   ctrlGroup=false;group.clear();$('select').classList.remove('on')
  }
  if(on('select')){
   d.initial=new Set(group);d.hit=item;
   if(group.has(item))startMove(d,group);
   else d.box={};return
  }
  if(a&&item){
   autoSel=a;selected=null;actions();d.a=a;
   if(ry<36){
    if(atX(a.start+a.length)-x<18){d.right=true;d.length=a.length}
    else startMove(d,[a])
   }else{
    point=a.points.findIndex(([u,g])=>Math.hypot(atX(a.start+u*a.length)-x,148-g*100-ry)<16);
    d.dot=true
   }
   draw();return
  }
  selectItem(c||null);
  if(!c){d.blank=true;return}
  let pad=Math.min(14,(c.length*zoom/SR)*.22);
  if(x-atX(c.start)<pad||atX(c.start+c.length)-x<pad){
   d.trim={...c};d.c=c;d.left=x-atX(c.start)<pad
  }else startMove(d,[c])
 };
 canvas.onpointermove=e=>{
  let d=drag,p=pointer(e),{x,y,f}=p;
  if(!d)return;
  fingers.set(e.pointerId,p);
  if(d.pinch){
   if(fingers.size===2){
    let [u,b]=fingers.values();zoom=d.z*Math.hypot(u.x-b.x,u.y-b.y)/d.distance;
    layout();view.scrollLeft=d.frame*zoom/SR-(u.x+b.x)/2+left;draw()
   }return
  }
  if(d.id!==e.pointerId)return;
  if(d.resize){
   const delta=y-d.y;
   if(!d.moved&&Math.abs(delta)<4)return;
   if(!d.moved){remember();d.moved=d.saved=true}
   d.resize.heightPct=clamp(Math.round(d.pct+delta/1.3),0,200);
   layout();draw();return
  }
  if(d.range){d.rangeMoved=true;const t=p.alt?f:snap(f);range=t===d.f?null:[Math.min(t,d.f),Math.max(t,d.f)];draw();return}
  if(d.seek)return seek(f);
  if(d.gain){d.gain.volume=clamp((x-14)/(left-30)*2,0,2);syncSound();draw();return}
  if(!d.moved&&Math.hypot(x-d.x,y-d.y)<(p.alt&&(d.items||d.trim)?1:5))return;
  if(!d.moved){
   d.moved=true;
   if(e.pointerType==='touch'&&!on('select')&&!d.a&&performance.now()-d.t<285){d.items=d.trim=null}
   if(d.items||d.trim||d.right||d.dot&&point>=0){remember();d.saved=true}
  }
  if(d.box){
   let a=Math.max(x,left),b=Math.max(y,topY);
   d.box={x:Math.min(d.x,a),y:Math.min(d.y,b),w:Math.abs(d.x-a),h:Math.abs(d.y-b)};
   group=new Set([...d.initial,...itemsIn(d.box)]);actions();draw();return
  }
  if(d.items)return moveItems(d,p);
  if(d.trim){
   const {c,trim:o}=d,delta=Math.round(dragFrames(d,p)),end=o.start+o.length;
   const trimTo=f=>p.alt?f:snap(f,new Set([c]));
   if(d.left){c.start=clamp(trimTo(o.start+delta),Math.max(0,o.start-o.offset),end-Math.min(o.length,480));c.length=end-c.start;c.offset=o.offset+c.start-o.start}
   else c.length=clamp(trimTo(end+delta)-o.start,Math.min(o.length,480),Math.min(limit-o.start,files.get(c.file).n-o.offset));
   d.applied=d.left?c.start-o.start:c.length-o.length;
   c.attack=Math.min(o.attack,c.length);c.release=Math.min(o.release,c.length);c.cross=true
  }else if(d.right)d.a.length=clamp(f-d.a.start,480,limit-d.a.start);
  else if(d.dot&&point>=0){
   let pts=d.a.points,z=pts[point];
   if(point&&point<pts.length-1)z[0]=clamp((f-d.a.start)/d.a.length,pts[point-1][0]+1e-6,pts[point+1][0]-1e-6);
   z[1]=clamp((148+d.row.y-p.v)/100,0,1)
  }else{
   view.scrollLeft=d.x0+d.x-x;view.scrollTop=d.y0+d.y-y;suspendFollow=performance.now()+2200;return
  }
  draw();syncSound()
 };
 canvas.onpointercancel=canvas.onpointerup=e=>{
  fingers.delete(e.pointerId);
  let d=drag;if(!d)return;
  if(d.pinch){if(!fingers.size)drag=null;return}
  drag=null;
  if(e.type==='pointercancel'){
   if(d.saved||d.gain)restore(undo,redo);
   if(d.initial)group=d.initial;actions();draw();return
  }
  if(!d.moved){
   if(d.resize){remember();d.resize.heightPct=d.pct?0:100;refresh();return}
   if(d.initial){
    if(d.hit?.file&&lastTap?.item===d.hit&&performance.now()-lastTap.time<380&&lastTap.initial?.has(d.hit)){
     group=lastTap.initial;lastTap=null;clipSettings(d.hit,d.row.l)
    }else{
     lastTap=d.hit?{item:d.hit,time:performance.now(),initial:d.initial}:null;
     if(!d.hit)group.clear();else if(group.has(d.hit))group.delete(d.hit);else group.add(d.hit)
    }
   }
   else if(d.header)laneMenu(d.header)
   else if(d.dot&&point<0){
    let pts=d.a.points,t=(d.f-d.a.start)/d.a.length;
    if(pts.length<4096&&t>0&&t<1&&!pts.some(z=>Math.abs(z[0]-t)<1e-5)){
     remember();point=pts.findIndex(z=>z[0]>t);pts.splice(point,0,[t,clamp((148+d.row.y-d.v)/100,0,1)])
    }
   }else if(d.blank){
    if(d.row?.l)s.armed=d.row.k;
    if(d.row?.l&&!d.row.l.voice&&!d.row.l.clips.length&&Math.abs(d.x-(left+W)/2)<82&&Math.abs(d.v-d.row.y-d.row.h/2)<25){
     importTarget=d.row.l;picker.click()
    }else seek(d.f)
   }
  }
  if(d.range){if(!range||!d.rangeMoved)range=null;else seek(range[0])}
  if(e.pointerType==='touch'&&!on('select')){
   let item=!on('select')&&!d.moved&&d.y>topY&&d.x>left&&(d.items?.has(selected)||d.c===selected)&&selected;
   if(item&&lastTap?.item===item&&performance.now()-lastTap.time<380&&Math.hypot(d.x-lastTap.x,d.y-lastTap.y)<32){
    lastTap=null;$('clip').click()
   }else lastTap=item?{item,time:performance.now(),x:d.x,y:d.y}:null
  }
  if(d.saved||d.range||d.dot||d.gain)refresh();else{actions();draw()}
 };
 canvas.oncontextmenu=e=>{
  const p=pointer(e);
  if(p.x<left){
   e.preventDefault();trackMenu(p.y>=topY?p.row?.l:null);return
  }
  if(p.y<topY||!p.row?.l)return;
  e.preventDefault();
  const c=clipAt(p);
  if(c){if(!group.has(c)){group.clear();selectItem(c)}clipSettings(c,p.row.l)}
 };
 canvas.ondblclick=e=>{if(!document.querySelector('dialog[open]')&&!on('select')&&selected&&pointer(e).x>left&&pointer(e).y>topY)$('clip').click()};
 view.addEventListener('wheel',e=>{
  suspendFollow=performance.now()+2000;
  if(e.altKey&&e.shiftKey&&!e.ctrlKey&&!e.metaKey){
   if(drag||recorder||pending||!(e.deltaY||e.deltaX))return;
   const p=pointer(e);
   if(p.x<left||p.y<topY)return;
   const env=p.row?.env,hit=clipAt(p)||(env&&p.f>=env.start&&p.f<env.start+env.length?env:null);
   if(!hit)return;
   e.preventDefault();
   nudgeItems(-Math.sign(e.deltaY||e.deltaX),group.has(hit)?[...group]:[hit]);return
  }
  if(!e.ctrlKey&&!e.metaKey)return;
  e.preventDefault();
  if(drag||!e.deltaY)return;
  const unit=e.deltaMode===1?16:e.deltaMode===2?H:1;
  scaleBy(Math.exp(-clamp(e.deltaY*unit,-200,200)*.002),e.clientX-view.getBoundingClientRect().left)
 },{passive:false});
 view.onscroll=()=>{if(view.scrollLeft!==lastScrollX||view.scrollTop!==lastScrollY)draw()};
 new ResizeObserver(()=>{
  let fitting=W&&view.scrollLeft===0&&Math.abs(zoom-(W-left-22)*SR/Math.max(duration(s),8*SR))<.001;
  if(fitting)fit();else layout();
  // Resizing the backing canvas clears it. Refill it within this resize frame.
  paint()
 }).observe(view)
}

