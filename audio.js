'use strict';
const SR=48000,limit=SR*7200,uid=()=>crypto.randomUUID(),clamp=(n,a,b)=>Math.max(a,Math.min(n,b)),lin=d=>d<=-60?0:10**(d/20),TAU=Math.PI*2;
const lane=(name,voice)=>({id:uid(),name,voice,solo:false,mute:false,volume:1,clips:[]});
const clip=(file,name,start,length,bus)=>({id:uid(),name,start,length,bus,file,gain:1,attack:0,release:0,offset:0,cross:true});
function blank(){return {id:uid(),name:"Новый проект",created:Date.now(),opened:Date.now(),worked:0,bpm:120,head:0,scroll:0,zoom:62,armed:1,format:2,protect:true,lanes:[lane("Бит",false),lane("Вокал",true)],mixer:Array.from({length:11},()=>({slots:Array(10).fill(null)}))}}
const route=(l,c)=>c.bus|| (l.voice?2:1),duration=s=>s.lanes.reduce((d,l)=>l.clips.reduce((a,c)=>Math.max(a,c.start+c.length),d),0);
function waveStorage(n,ch){
 const out=new Uint8Array(44+2*n*ch),v=new DataView(out.buffer);
 for(let [pos,str] of [[0,'RIFF'],[8,'WAVEfmt '],[36,'data']])out.set(new TextEncoder().encode(str),pos);
 for(let [i,a] of [[4,out.length-8],[16,16],[24,SR],[28,SR*2*ch],[40,out.length-44]])v.setUint32(i,a,true);
 for(let [i,a] of [[20,1],[22,ch],[32,ch*2],[34,16]])v.setUint16(i,a,true);
 return out
}
function wav(l,r){
 const n=l.length,ch=r?2:1,out=waveStorage(n,ch);
 let pcm=new Int16Array(out.buffer,44);
 for(let i=0;i<n;i++){pcm[i*ch]=clamp(l[i]*32768,-32768,32767);if(r)pcm[i*2+1]=clamp(r[i]*32768,-32768,32767)}
 return out
}
function asset(data){
 let v=new DataView(data.buffer,data.byteOffset,data.byteLength),ch=v.getUint16(22,true);
 if(![1,2].includes(ch)||v.getUint32(24,true)!==SR||v.getUint16(34,true)!==16)throw Error('Требуется WAV 48 кГц PCM16');
 if(data.byteOffset%2)data=data.slice();
 const pcm=new Int16Array(data.buffer,data.byteOffset+44,(data.byteLength-44)/2),n=pcm.length/ch,peaks=new Float32Array(Math.ceil(n/64));
 for(let i=0;i<pcm.length;i++){let k=Math.floor(i/ch/64);peaks[k]=Math.max(peaks[k],Math.abs(pcm[i])/32768)}
 const levels=[peaks];
 while(levels.at(-1).length>256){
  const prev=levels.at(-1),v=new Float32Array(Math.ceil(prev.length/4));
  for(let i=0;i<prev.length;i++)if(prev[i]>v[i>>2])v[i>>2]=prev[i];
  levels.push(v)
 }
 return {data,ch,n,pcm,peaks,levels}
}
async function hash(a){return [...new Uint8Array(await crypto.subtle.digest('SHA-256',a))].map(x=>x.toString(16).padStart(2,'0')).join('')}
const pack=o=>fflate.strToU8(JSON.stringify(o)),parse=a=>JSON.parse(fflate.strFromU8(a));
async function archive(s,files){
 let zip={'project.json':pack(s)},sha256={};
 for(let l of s.lanes)for(let c of l.clips){
  const a=files.get(c.file);zip['Audio/'+c.file]=a.data;
  if(a.original)zip['Audio/'+c.file.slice(0,-4)+'.original']=a.original
 }
 for(let k in zip)sha256[k]=await hash(zip[k]);
 zip['manifest.json']=pack({type:'studio.slap',version:1,rate:SR,sha256});
 return fflate.zipSync(zip,{level:0})
}
async function unpack(input){
 let total=0;
 let zip=fflate.unzipSync(input,{filter:f=>{
  if(!/^(project\.json|manifest\.json|Audio\/[\w-]{1,80}\.(wav|original))$/.test(f.name)||(total+=f.originalSize)>512*1024*1024)throw Error('Некорректный архив или больше 512 МБ');
  return true
 }});
 let m=parse(zip['manifest.json']);if(m.type!=='studio.slap'||m.rate!==SR||m.version!==1)throw Error('Неизвестный формат');
 for(let k of Object.keys(zip))if(k!=='manifest.json'&&await hash(zip[k])!==m.sha256[k])throw Error('Нарушена целостность проекта');
 let s=parse(zip['project.json']),files=new Map();
 if(!Number.isFinite(s.bpm)||![1,2].includes(s.format)||!(s.bpm>=30&&s.bpm<=300)||!s.lanes?.length||s.lanes.length>512)throw Error('Неверные параметры');
 if(!Number.isInteger(s.head)||s.head<0||s.head>limit)s.head=0;
 s.format=2;s.mixer=Array.from({length:11},(_,i)=>{
  let ch=s.mixer?.[i]||{};
  for(let dest of Object.keys(ch.sends||{}))if(!/^(?:[1-9]|10)$/.test(dest))throw Error('Неверный канал');

  if(!ch.slots)ch.slots=['tune','eq','reverb'].filter(t=>ch[t]?.on).map(t=>({...ch[t],type:t}));
  ch.slots=Array.from({length:10},(_,i)=>ch.slots[i]?readFx(ch.slots[i],true):null);
  for(let f of ch.slots)if(f){
   if(f.automationExtra&&(!Array.isArray(f.automationExtra)||f.automationExtra.length>4095))throw Error('Неверные фрагменты');
   for(let a of [f.automation,...(f.automationExtra||[])])if(a){
    if(!Number.isInteger(a.start)||!Number.isInteger(a.length)||a.start<0||a.length<1||a.start+a.length>limit||
      !Array.isArray(a.points)||a.points.length<2||a.points.length>4096||a.points[0][0]!==0||a.points.at(-1)[0]!==1||
      a.points.some(([x,y],j)=>!(x>=0&&x<=1&&y>=0&&y<=1)||j&&x<=a.points[j-1][0]))throw Error('Неверная автоматизация')
   }
  }
  return ch
 });
 for(let l of s.lanes)for(let c of l.clips){
  if(!/^[\w-]{1,80}\.wav$/.test(c.file))throw Error('Некорректное имя аудио');
  if(!files.has(c.file)){let a=asset(zip['Audio/'+c.file]);a.original=zip['Audio/'+c.file.slice(0,-4)+'.original'];files.set(c.file,a)}
  if(!(Number.isInteger(c.start)&&Number.isInteger(c.length)&&Number.isInteger(c.offset)&&(!c.bus||Number.isInteger(c.bus)&&c.bus>=1&&c.bus<=10)&&c.start>=0&&c.length>0&&c.start+c.length<=limit&&c.offset>=0&&c.offset+c.length<=files.get(c.file).n))throw Error('Неверные границы клипа');
 }
 if(!Number.isInteger(s.armed)||!s.lanes[s.armed])s.armed=Math.max(0,s.lanes.findIndex(l=>l.voice));
 if(s.lanes.reduce((sum,l)=>sum+l.clips.length,0)>20000)throw Error('Слишком много клипов');
 for(let l of s.lanes)restoreLayers(l);
 routing(s);return {s,files}
}
const titles={denoise:'AI Denoiser',tune:'Auto-Tune 2.0',eq:'Parametric EQ',comp:'Compressor',limit:'Limiter',reverb:'Реверберация',delay:'Delay',glow:'Glow',double:'Doubler',stereo:'Stereo Control',air:'SLAP AIR',chorus:'Chorus',flanger:'Flanger',dirt:'Dirt',deess:'De-Esser',formant:'Форманта'};
const param={
 denoise:[['Strength',72],['Выход',0,-18,12,null,.1],['Режим',1,0,2]],
 comp:[['Порог',-22,-60,0,null,.1],['Ratio',4,1,20,null,.1],['Атака',8,.1,100,null,.1],['Спад',110,10,800],['Выход',3,-12,24,null,.1]],
 limit:[['Потолок',-1,-24,0,null,.1],['Вход',0,-12,18,null,.1],['Спад',90,5,500]],
 tune:[['Retune Speed',32,0,100,'speed'],['Humanize',18,0,100,'human'],['Сила',90,0,100,'amount'],['Tracking',50,0,100,'tracking'],['Камертон',440,430,450,'ref']],
 eq:[['Срез',0,0,350,'cut']],reverb:[['Эффект',16,0,100,'wet'],['Время',1.65,.2,6,'time',.01],['Отражение',25,0,160,'pre'],['Тон',6300,1000,17000,'tone'],['Ширина',88,0,100,'width'],['Срез',165,30,600,'low']],
 delay:[['Время, мс',375,10,1500,'ms'],['Повтор',35,0,85,'feedback'],['Эффект',28,0,100,'wet'],['Тон',6800,400,20000,'tone']],
 double:[['Сдвиг',19,10,40,'ms'],['Разброс',4,0,8,'depth',.1],['Темп',.42,.1,2,'rate',.01],['Эффект',35,0,100,'wet'],['Ширина',100,0,150,'width']],
 stereo:[['Ширина',125,0,200,'width'],['Панорама',0,-100,100,'pan'],['Моно НЧ',120,30,500,'bass'],['Вход',0,-18,12,'input',.1],['Выход',0,-18,12,'output',.1]],
 glow:[['Насыщение',42,0,100,'amount'],['Профиль',0,0,3,'mode'],['Выход',0,-18,6,'trim']],
 air:[['Присутствие',24],['Воздух',32],['Выход',0,-18,6]],
 chorus:[['Скорость',.7,.1,5,null,.1],['Глубина',60],['Ширина',80]],
 flanger:[['Скорость',.3,.05,4,null,.05],['Глубина',65],['Повтор',40,0,88]],
 dirt:[['Драйв',36],['Искажение',25],['Тон',72],['Выход',-5,-24,6]],
 deess:[['Частота',6800,3000,12000],['Порог',-32,-60,-6],['Сила',68]],
 formant:[['Питч',0,-12,12,null,.1],['Форманта',0,-12,12,null,.1]]
};
function newFx(type){
 let f={type,on:true,mix:1};
 if(type==='eq')f.bands=[110,400,3200,10500].map((v,i)=>bandData([v,0,1],i));
 param[type].forEach(([,v,,,key],i)=>{if(key)f[key]=v;else(f.values??=[])[i]=v});return f
}
function routing(s){
 const pending=new Set(Array.from({length:10},(_,i)=>i+1)),order=[];
 while(pending.size){
  let k=[...pending].find(i=>![...pending].some(j=>s.mixer[j].sends?.[i]!=null));
  if(!k)throw Error('Посылы образуют цикл');
  pending.delete(k);order.push(k)
 }return order.concat(0)
}
function wet(f,t){
 let a=f.automation;
 if(f.automationExtra)for(let k=f.automationExtra.length-1;k>=0;k--){
  let e=f.automationExtra[k];if(t>=e.start&&t<e.start+e.length){a=e;break}
 }
 if(!a||t<a.start||t>=a.start+a.length)return f.mix??1;
 let x=(t-a.start)/a.length,p=a.points,i=1,j=p.length-1;
 while(i<j){let mid=(i+j)>>1;if(p[mid][0]<x)i=mid+1;else j=mid}
 let [u0,y,from=0,to=1]=p[i-1],u=(x-u0)/(p[i][0]-u0);
 if(a.smooth&&from<to){let h=t=>t*t*(3-2*t);u=(h(from+(to-from)*u)-h(from))/(h(to)-h(from))}
 return y+u*(p[i][1]-y)
}
const lowpass=hz=>1-Math.exp(-TAU*hz/SR),soft=x=>x/Math.sqrt(1+x*x);
const shapes={BELL:'Bell',LOW:'Low Cut',HIGH:'High Cut',LS:'Low Shelf',HS:'High Shelf',NOTCH:'Notch'};
function bandData(b,i){
 if(!Array.isArray(b)||b.length<3||!b.slice(0,3).every(Number.isFinite))throw Error('Неверные параметры EQ');
 const shelf=b.length<4&&(i===0||i===3),type=shelf?(i?'HS':'LS'):b[3]??'BELL';
 if(!Object.hasOwn(shapes,type))throw Error('Неизвестный фильтр EQ');
 return [clamp(b[0],20,20000),clamp(b[1],-24,24),shelf?.7071068:clamp(b[2],.1,30),type,clamp(Math.floor((+b[4]||12)/6),1,8)*6]
}
// The same loader runs for Android projects and standalone channel files.
function readFx(raw,project=false){
 if(!raw||!Object.hasOwn(titles,raw.type))throw Error('Неизвестный эффект');
 const f=newFx(raw.type);
 f.on=raw.on!==false;
 if(raw.mix!=null){
  if(!Number.isFinite(raw.mix)||raw.mix<0||raw.mix>1)throw Error('Неверный Mix');
  f.mix=raw.mix
 }
 if(f.type==='eq'){
  if(!Array.isArray(raw.bands)||!raw.bands.length||raw.bands.length>12)throw Error('EQ поддерживает от 1 до 12 полос');
  f.bands=raw.bands.map(bandData)
 }
 for(const [i,[,init,lo=0,hi=100,key]] of param[f.type].entries()){
  const v=key?raw[key]:raw.values?.[i];
  if(v!=null&&!Number.isFinite(v))throw Error('Неверное значение параметра FX');
  const val=clamp(v??init,lo,key==='speed'?200:hi);
  if(key)f[key]=val;else f.values[i]=val
 }
 if(f.type==='glow')f.mode=Math.round(f.mode);
 if(f.type==='denoise')f.values[2]=Math.round(f.values[2]);
 if(f.type==='eq'&&f.bands.length===12)f.cut=0;
 const ints=f.type==='tune'?{root:11,scale:6,range:2,custom:4095}:f.type==='stereo'?{law:2,curve:2,listen:2}:{};
 for(const [key,max] of Object.entries(ints))f[key]=clamp(Math.round(+raw[key]||0),0,max);
 if(f.type==='tune'&&!f.custom)f.custom=4095;
 for(const key of ({tune:['fast'],delay:['ping'],stereo:['flip','bassOn','invL','invR','dual']}[f.type]||[]))f[key]=!!raw[key];
 for(const key of ['automation','automationExtra'])if(raw[key]!=null){
  if(!project)throw Error('Файл канала не должен содержать автоматизацию');
  f[key]=raw[key]
 }
 return f
}
function eqCoeffs(f){
 const out=[],bands=f.bands;
 function normal(x,y,z,p,q,r){out.push([x/p,y/p,z/p,q/p,r/p])}
 for(let i=f.cut>=20?-1:0;i<bands.length;i++){
  const [hz,db,q,shape,slope]=i<0?[f.cut,0,.7071068,'LOW',12]:bands[i][3]?bands[i]:bandData(bands[i],i);
  const a=10**(db/40),w=TAU*hz/SR,c=Math.cos(w),sn=Math.sin(w),h=sn/(2*q),t=2*Math.sqrt(a)*h,l=a+1,m=a-1;
  if(shape==='LOW'||shape==='HIGH'){
   const order=slope/6,hp=shape==='LOW',k=Math.tan(w/2);
   if(order%2)hp?normal(1,-1,0,1+k,k-1,0):normal(k,k,0,1+k,k-1,0);
   for(let j=Math.floor(order/2)-1;j>=0;j--){
    const r=sn*Math.sin(Math.PI*(2*j+1)/(2*order))*(j?1:.70710678/q);
    if(hp)normal((1+c)/2,-1-c,(1+c)/2,1+r,-2*c,1-r);
    else normal((1-c)/2,1-c,(1-c)/2,1+r,-2*c,1-r)
   }
  }else if(shape==='LS')normal(a*(l-m*c+t),2*a*(m-l*c),a*(l-m*c-t),l+m*c+t,-2*(m+l*c),l+m*c-t);
  else if(shape==='HS')normal(a*(l+m*c+t),-2*a*(m+l*c),a*(l+m*c-t),l-m*c+t,2*(m-l*c),l-m*c-t);
  else if(shape==='NOTCH')normal(1,-2*c,1,1+h,-2*c,1-h);
  else normal(1+h*a,-2*c,1-h*a,1+h/a,-2*c,1-h/a)
 }
 return out
}
function prepareEq(z,f){
 if(z.config===f)return;
 z.config=f;
 const target=eqCoeffs(f),count=Math.max(z.coefs?.length||0,target.length);
 z.filters??=[];z.coefs??=target.map(a=>a.slice());
 z.target=target;z.ramp=240;
 while(z.filters.length<count)z.filters.push([0,0,0,0]);
 while(z.coefs.length<count)z.coefs.push([1,0,0,0,0]);
 while(target.length<count)target.push([1,0,0,0,0]);
 z.trace??=new Float32Array(2048);z.cursor??=0
}
function dynamics(f,z){
 const v=f.values,limit=f.type==='limit',ceiling=10**(v[0]/20),pre=limit?lin(v[1]):1,post=limit?1:lin(v[4]);
 const attack=limit?1:1-Math.exp(-1/(48*v[2])),release=1-Math.exp(-1/(48*(limit?v[2]:v[3]))),power=limit?1:1-1/v[1];
 z.gain??=1;z.desired??=1;z.crest??=0;z.counter??=0;
 return (l,r)=>{
  const peak=Math.max(Math.abs(l),Math.abs(r))*pre;
  if(limit)z.desired=peak>ceiling?ceiling/peak:1;
  else{
   z.crest=Math.max(z.crest,peak);
   if(++z.counter===8){z.desired=z.crest>ceiling?(ceiling/z.crest)**power:1;z.counter=z.crest=0}
  }
  z.gain+=(z.desired-z.gain)*(z.desired<z.gain?attack:release);
  const gain=z.gain*pre*post;z.l=l*gain;z.r=r*gain
 }
}
function room(f,z){
 const lengths=[1259,1423,1613,1789,1987,2213,2447,2719];
 z.lines??=lengths.map(n=>new Float32Array(n));z.heads??=new Int32Array(8);z.out??=new Float32Array(8);
 z.early??=[new Float32Array(16384),new Float32Array(16384)];
 const [a,b]=z.early,fb=lengths.map(n=>10**(-3*n/SR/f.time)),tone=lowpass(f.tone??6300),cut=lowpass(f.low??165);
 const depth=(f.width??88)*.005,w=f.wet*.01,delay=Math.round(48*f.pre);
 return (L,R)=>{
  z.low[0]+=cut*(L-z.low[0]);z.low[1]+=cut*(R-z.low[1]);
  a[z.pos]=L-z.low[0];b[z.pos]=R-z.low[1];
  const p=(z.pos-delay)&16383,o=z.out;
  let l=a[p]+.41*b[(p-347)&16383]-.22*a[(p-787)&16383],r=b[p]+.38*a[(p-457)&16383]-.27*b[(p-941)&16383],sum=0;
  for(let k=0;k<8;k++){o[k]+=tone*(z.lines[k][z.heads[k]]-o[k]);sum+=o[k]}
  for(let k=0;k<8;k++){
   z.lines[k][z.heads[k]]=(k&1?r:l)*(k&2?-.31:.31)+(.25*sum-o[k])*fb[k];
   if(++z.heads[k]===lengths[k])z.heads[k]=0
  }
  let x=.42*a[(p-571)&16383]+.24*b[(p-857)&16383]+.56*(o[0]+o[1]-o[4]-o[6]);
  let y=.42*b[(p-673)&16383]+.24*a[(p-1031)&16383]+.56*(o[2]+o[3]-o[5]-o[7]);
  z.l=L*(1-w)+((x+y)*.5+(x-y)*depth)*w;z.r=R*(1-w)+((x+y)*.5-(x-y)*depth)*w;z.pos=(z.pos+1)&16383
 }
}
function formants(z,shift){
 z.bank??=Array.from({length:23},(_,i)=>({k:i===22?1:lowpass(110*2**(i/3)),l:0,r:0,env:0,g:1}));
 z.frames??=0;
 return ()=>{
  let l=0,r=0,a=0,b=0;
  for(let v of z.bank){
   v.l+=v.k*(z.l-v.l);v.r+=v.k*(z.r-v.r);
   let x=v.l-a,y=v.r-b;a=v.l;b=v.r;v.env+=(Math.abs(x)+Math.abs(y)-v.env)*.003;l+=v.g*x;r+=v.g*y
  }
  if(++z.frames%32===0)z.bank.forEach((v,i)=>{
   let p=clamp(i-shift,0,22),k=p|0,e=z.bank[k].env,t=e+(z.bank[Math.min(22,k+1)].env-e)*(p-k);
   v.g+=.25*(clamp((t+.0002)/(v.env+.0002),.18,5)-v.g)
  });
  z.l=l;z.r=r
 }
}
// The same 10 ms control clock and pitch-synchronous insert as Android PitchReader.
// The ring and analysis history belong to a slot, not to an output buffer.
class VocalTuner{
 constructor(){
  this.ring=new Float32Array(8192);this.wave=new Float64Array(350);
  this.diff=new Float64Array(140);this.cost=new Float64Array(140);
  this.pos=this.left=this.phase=this.period=this.wet=this.elapsed=0;
  this.ratio=1;this.held=this.note=-1
 }
 detect(range,fast,tracking){
  const lo=range===1?59:range===2?122:65,hi=range===1?395:range===2?1100:930;
  const max=Math.floor(8000/lo)+1,min=Math.floor(8000/hi),count=fast?Math.max(max,112):range===2?146:194,size=count+max+2;
  if(this.pos<size*6)return 0;
  const {ring,wave,diff,cost}=this;
  let mean=0,power=0,full=0,j=2*(this.pos-size*6);
  for(let i=0;i<size;i++){
   let x=0;
   for(let h=0;h<6;h++,j+=2){const sample=ring[j&8191];x+=sample;full+=sample*sample}
   x/=6;wave[i]=x;power+=x*x;mean+=x
  }
  const ac=power-mean*mean/size,voiced=6*ac/Math.max(1e-12,full);
  if(ac<36/1073741824*size||voiced<.23)return 0;
  let sum=0,best=0,score=1;
  cost[0]=1;
  for(let lag=1;lag<=max+1;lag++){
   const begin=(max+1-lag)>>1;
   let d=0;
   for(let k=begin;k<begin+count;k++){const a=wave[k]-wave[k+lag];d+=a*a}
   diff[lag]=d;sum+=d;cost[lag]=sum?d*lag/sum:1;
   const m=lag-1;
   if(m>=min&&cost[m]<=cost[m-1]&&cost[m]<cost[lag]&&cost[m]<score){
    best=m;score=cost[m];if(score<.145)break
   }
  }
  const threshold=.17+.0024*tracking;if(!best||score>threshold)return 0;
  const slope=diff[best-1]+diff[best+1]-2*diff[best];
  let period=6*(best+(slope>0?clamp(.5*(diff[best-1]-diff[best+1])/slope,-.5,.5):0));
  const mid=Math.round(period),start=2*(this.pos-mid-425);
  for(let d=-1;d<=1;d++){
   let error=0;
   for(let k=start;k<start+840;k+=4){
    const v=ring[k&8191]-ring[(k+2*(mid+d))&8191];error+=v*v
   }
   diff[1+d]=error
  }
  const denom=diff[0]+diff[2]-2*diff[1];
  if(denom>0)period=mid+clamp(.5*(diff[0]-diff[2])/denom,-.9,.9);
  const clean=clamp((threshold-score)/(.52*threshold),0,1);
  this.confidence=clean*clean*(3-2*clean)*clamp((voiced-.23)/.36,0,1);
  return SR/period>=lo&&SR/period<=hi?period:0
 }
 analyze(f){
  const hop=this.left=f.fast?240:480;
  const found=this.detect(f.range||0,f.fast,f.tracking??50);
  const note=found?69+12*Math.log2(SR/found/(f.ref||440)):0;
  // Fade to dry before reacquiring a different period. Never jump a read head
  // with non-zero weight, including at a voiced / unvoiced boundary.
  if(!found||f.amount===0||this.wet>.00001&&Math.abs(note-this.note)>2){
   this.dw=-this.wet/hop;this.dr=(1-this.ratio)/hop;this.dp=0;
   this.held=this.note=-1;this.elapsed=0;return
  }
  const fresh=this.wet<.00001||this.note<0;
  const inertia=f.fast?.43:.32;
  const filtered=this.note=fresh?note:this.note*inertia+note*(1-inertia);
  const root=f.root||0,mask=[4095,0xab5,0x5ad,0x9ad,0x295,0x4a9][f.scale??0]||f.custom||4095;
  let chosen=Math.round(filtered),distance=Infinity;
  for(let i=Math.round(filtered)-7;i<=Math.round(filtered)+7;i++){
   const d=Math.abs(i-filtered);
   if(d<distance&&(mask&(1<<((i-root+120)%12)))){distance=d;chosen=i}
  }
  if(!fresh&&this.held>=0&&Math.abs(filtered-this.held)<distance+.12+.12*(1-this.confidence)&&
   (mask&(1<<((this.held-root+120)%12))))chosen=this.held;
  this.elapsed=chosen===this.held?this.elapsed+hop/48:0;this.held=chosen;
  const amount=(f.amount??90)*.01*(1-.82*Math.min(1,this.elapsed/175)*(f.human??18)*.01);
  const wanted=2**(clamp((chosen-filtered)*amount,-6,6)/12),speed=f.speed??32;
  if(fresh){this.period=found;this.phase=0;this.ratio=speed<.5?wanted:1}
  this.dr=(wanted-this.ratio)*(speed<.5?1:1-Math.exp(-hop/(48*speed)))/hop;
  this.dp=(found-this.period)/hop;this.dw=(this.confidence-this.wet)/hop
 }
 past(x,c){
  const i=Math.floor(x),k=(i*2+c)&8191,a=this.ring[k];
  return a+(this.ring[(k+2)&8191]-a)*(x-i)
 }
 process(f,b,n,at,z){
  for(let i=0;i<n;i++){
   const x=this.pos++,k=(x*2)&8191,j=i*2;
   this.ring[k]=b[j];this.ring[k+1]=b[j+1];
   if(this.left===0)this.analyze(f);
   this.left--;this.wet=clamp(this.wet+this.dw,0,1);
   this.ratio+=this.dr;this.period+=this.dp;
   const mix=wet(f,at+i);
   z.mix=z.mix==null?mix:z.mix+clamp(mix-z.mix,-1/240,1/240);
   if(this.wet<.00001||this.period<=1||x<2*this.period)continue;
   this.phase+=(this.ratio-1)/this.period;this.phase-=Math.floor(this.phase);
   const p=this.phase,u=p*p*(3-2*p),a=x+(p-1)*this.period;
   for(let c=0;c<2;c++){
    const shifted=this.past(a,c)*(1-u)+this.past(a-this.period,c)*u;
    b[j+c]+=z.mix*this.wet*(shifted-b[j+c])
   }
  }
 }
}
function processFX(f,z,b,n,at){
 if(f.type==='tune')return (z.tuner??=new VocalTuner()).process(f,b,n,at,z);
 if(f.type==='denoise')return (z.suppressor??=new NeuralMask()).process(f,b,n,at,z);
 let type=f.type,w=(f.wet??25)/100,v=f.values||[];
 z.low??=[0,0];z.high??=[0,0];z.pos??=0;z.phase??=0;z.env??=0;
 let echo=['delay','double','chorus','flanger','formant'].includes(type);
 if(echo)z.d??=new Float32Array(2*72002);
 const tap=(frames,c)=>{
  let i=Math.floor(frames),j=((z.pos-i+72002)%72002)*2+c,k=j<2?j+144002:j-2;
  return z.d[j]+(z.d[k]-z.d[j])*(frames-i)
 };
 const reverb=type==='reverb'?room(f,z):null;
 if(type==='eq')prepareEq(z,f);
 const compressor=type==='comp'||type==='limit'?dynamics(f,z):null;
 const shift=(v[1]-v[0])/4,vowel=type==='formant'&&shift?formants(z,shift):null;
 const tone=lowpass(f.tone||6800),drive=lin((v[0]||0)*.27),ratio=2**((v[0]||0)/12);
 const cut=lowpass(type==='deess'?v[0]:type==='dirt'?800+190*v[2]:2700),top=lowpass(10000),threshold=10**((v[1]||0)/20);
 const bass=lowpass(f.bass||120),pan=(f.pan||0)*.01,t=Math.abs(pan),curve=f.curve===1?Math.log10(1+9*t):f.curve===2?Math.sin(Math.PI*t*.5):t;
 const level=lin((f.input||0)+(f.output||0)-3*(f.law||0)*(1-t));
 const out=lin(type==='air'?v[2]:type==='dirt'?v[3]:f.trim||0);
 const lo=lowpass(160),hi=lowpass(3400),weights=[[1.6,1.55,1.68],[2.5,1.4,1.1],[1.1,2.1,1.6],[2,1.25,2.85]][f.mode||0];
 z.peaks??=[0,0,0];
 const comp=(k,l,r,a,d)=>{let x=Math.max(Math.abs(l),Math.abs(r))*weights[k],p=z.peaks[k];p+=(x-p)*(x>p?a:d);z.peaks[k]=p;return weights[k]/(1+2.8*Math.max(0,p-.12))};
 for(let i=0;i<n;i++){
  const j=i*2,L=b[j],R=b[j+1],mix=wet(f,at+i),u=z.low,h=z.high;
  if(compressor)compressor(L,R);
  else if(type==='eq'){
   if(z.ramp>0){
    const step=1/z.ramp--;
    for(let k=0;k<z.coefs.length;k++){
     const a=z.coefs[k],t=z.target[k];
     for(let p=0;p<5;p++)a[p]+=(t[p]-a[p])*step
    }
   }
   let l=L,r=R;
   for(let k=0;k<z.coefs.length;k++){
    const h=z.filters[k],a=z.coefs[k],x=l*a[0]+h[0],y=r*a[0]+h[2];
    h[0]=a[1]*l-a[3]*x+h[1];h[1]=a[2]*l-a[4]*x;
    h[2]=a[1]*r-a[3]*y+h[3];h[3]=a[2]*r-a[4]*y;l=x;r=y
   }
   z.l=l;z.r=r;z.trace[z.cursor++&2047]=(l+r)*.5
  }else if(reverb)reverb(L,R);
  else if(type==='delay'){
   u[0]+=tone*(tap(f.ms*48,0)-u[0]);u[1]+=tone*(tap(f.ms*48,1)-u[1]);
   z.d[z.pos*2]=(f.ping?(L+R)*.5:L)+u[f.ping?1:0]*f.feedback*.01;
   z.d[z.pos*2+1]=(f.ping?0:R)+u[f.ping?0:1]*f.feedback*.01;
   z.l=L*(1-w)+u[0]*w;z.r=R*(1-w)+u[1]*w
  }else if(type==='double'){
   let a=tap(48*(f.ms+f.depth*Math.sin(z.phase)),0),d=tap(48*(f.ms*1.21+f.depth*Math.cos(z.phase*.793)),1);
   let m=(a+d)*.5,s=(a-d)*(f.width??100)*.005;
   z.d[z.pos*2]=L;z.d[z.pos*2+1]=R;
   z.l=L*(1-w)+(m+s)*w;z.r=R*(1-w)+(m-s)*w;z.phase+=TAU*f.rate/SR
  }else if(type==='deess'){
   u[0]+=cut*(L-u[0]);u[1]+=cut*(R-u[1]);
   let a=L-u[0],d=R-u[1],p=Math.max(Math.abs(a),Math.abs(d));
   z.env+=(p-z.env)*(p>z.env?.035:.00045);
   let g=v[2]*.01*(1-threshold/Math.max(threshold,z.env));z.l=L-g*a;z.r=R-g*d
  }else if(type==='stereo'){
   const a=(f.flip?R:L)*(f.invL?-1:1),d=(f.flip?L:R)*(f.invR?-1:1),s=(a-d)*.5,m=f.listen===2?0:(a+d)*.5;
   u[0]+=bass*(s-u[0]);let side=f.listen===1?0:(s-(f.bassOn?u[0]:0))*f.width*.01*(f.dual?1-curve:1);
   z.l=(m+side)*level*(pan>0?1-curve:1);z.r=(m-side)*level*(pan<0?1-curve:1)
  }else if(type==='glow'){
   u[0]+=lo*(L-u[0]);u[1]+=lo*(R-u[1]);h[0]+=hi*(L-h[0]);h[1]+=hi*(R-h[1]);
   let a=comp(0,u[0],u[1],.002,.00017),m=comp(1,h[0]-u[0],h[1]-u[1],.006,.00028),d=comp(2,L-h[0],R-h[1],.015,.00043),g=f.amount*.01;
   z.l=(L*(1-g)+soft(u[0]*a+(h[0]-u[0])*m+(L-h[0])*d)*g)*out;
   z.r=(R*(1-g)+soft(u[1]*a+(h[1]-u[1])*m+(R-h[1])*d)*g)*out
  }else for(let c=0;c<2;c++){
   const x=c?R:L;let y=x;
   if(echo){
    let input=x;
    if(type==='formant'){
     let p=z.phase,q=(p+.5)%1,g=.5-.5*Math.cos(TAU*p);
     if(ratio!==1)y=g*tap(2+p*1920,c)+(1-g)*tap(2+q*1920,c);
     if(c)z.phase=(p+(1-ratio)/1920+1)%1
    }else{
     let fl=type==='flanger',k=Math.sin(z.phase+c*(fl?Math.PI/2:Math.PI*v[2]/100));
     let d=tap(fl?16+v[1]*1.6*(1+k):820+v[1]*3.4*k,c);
     if(fl)input+=d*v[2]*.01;
     y=fl?.62*x+.38*d:.65*x+.35*d;
     if(c)z.phase+=TAU*v[0]/SR
    }
    z.d[z.pos*2+c]=input
   }else if(type==='air'){u[c]+=cut*(x-u[c]);h[c]+=top*(x-h[c]);y=(x+soft((h[c]-u[c])*v[0]*.022)+soft((x-h[c])*v[1]*.045))*out}
   else if(type==='dirt'){let a=x*drive;u[c]+=cut*((1-v[1]*.01)*soft(a)+v[1]*.01*clamp(a*2,-1,1)-u[c]);y=u[c]*out}
   if(c)z.r=y;else z.l=y
  }
  if(vowel)vowel();
  z.mix=z.mix==null?mix:z.mix+clamp(mix-z.mix,-1/240,1/240);
  b[j]=L+(z.l-L)*z.mix;b[j+1]=R+(z.r-R)*z.mix;
  if(echo)z.pos=(z.pos+1)%72002
 }
}
// Android keeps takes on subrows within one mixer lane. An explicit
// layer is authoritative, even for an intentional crossfade.
function restoreLayers(l){
 let ends=[];
 for(let c of [...l.clips].sort((a,b)=>a.start-b.start)){
  if(!Number.isInteger(c.layer)||c.layer<0||c.layer>20000){
   let i=c.cross?0:ends.findIndex(t=>(t||0)<=c.start);
   c.layer=i<0?ends.length:i
  }
  ends[c.layer]=Math.max(ends[c.layer]||0,c.start+c.length)
 }
}
function freeLayer(l,start,end){
 const used=new Set(l.clips.filter(c=>c.start<end&&c.start+c.length>start).map(c=>c.layer||0));
 let row=0;while(used.has(row))row++;return row
}
// Repair only isolated high-amplitude impulses and tiny digital dropouts between
// smooth samples. Read the unmodified source across render block boundaries.
function vocalSample(a,k){
 const x=a.pcm,step=a.ch,y=x[k];
 if(y===undefined)return 0;
 const prev=x[k-step],next=x[k+step];
 if(y!==0&&Math.abs(y-prev)<=8500)return y;
 if(y===0){
  if(prev===0&&next===0&&x[k-4*step]===0&&x[k+5*step]===0&&x[k-6*step]===0&&x[k+6*step]===0)return 0;
  let l=1,r=1;
  while(l<=10&&x[k-l*step]===0)l++;
  while(l+r<=11&&x[k+r*step]===0)r++;
  if(l+r>11)return 0;
  const left=x[k-l*step],right=x[k+r*step];
  if(Math.abs(left)>2600&&Math.abs(right-left)<Math.abs(left)*.32&&
     Math.abs(left-x[k-(l+1)*step])+Math.abs(right-x[k+(r+1)*step])<Math.abs(left)*.22)
   return left+(right-left)*l/(l+r);
 }else if(Math.abs(y-prev)>8500&&(y-prev)*(y-next)>0){
  const jump=Math.min(Math.abs(y-prev),Math.abs(y-next));
  const slope=Math.max(Math.abs(prev-x[k-2*step]),Math.abs(next-x[k+2*step]),Math.abs(next-prev));
  if(jump>8500&&jump>8*slope)return (prev+next)*.5
 }
 return y
}
function readSample(a,pos,ch,voice){
 const i=Math.floor(pos),p=i*a.ch+ch;
 const x=voice?vocalSample(a,p):a.pcm[p]||0;
 return x+((voice?vocalSample(a,p+a.ch):a.pcm[p+a.ch]||0)-x)*(pos-i)
}
function fades(l){
 let a=l.clips.slice().sort((x,y)=>(x.layer||0)-(y.layer||0)||x.start-y.start),m=new Map(a.map(c=>[c,[]]));
 for(let i=0;i<a.length;i++){
  let c=a[i],end=c.start+c.length;
  let j=i+1;if(j<a.length&&a[j].start<end){
   let d=a[j];if((c.layer||0)!==(d.layer||0)||!c.cross&&!d.cross)continue;
   let n=Math.min(end-d.start,d.length),inside=d.start+d.length<end;
   let shape=t=>t<0||t>=n?0:inside?Math.min(1,Math.min(t,n-t)/(n/2)):t/n;
   m.get(c).push(t=>1-shape(t-d.start));
   m.get(d).push(t=>t>=d.start+n?1:shape(t-d.start))
  }
 }return m
}
class Mixer{
 constructor(s,files){this.s=s;this.files=files;this.state=new WeakMap();this.indexSong(s);this.env=0;this.duck=0;this.safe=1;
  this.carry=new Float32Array(480);this.faders=new Float32Array(22).fill(-1);
  this.peaks=new Float32Array(22);this.buffers=[];this.voiceBuffers=[]
 }
 indexSong(s){
  this.f=s.lanes.map(fades);
  // Binary search the prefix of end times so playback can skip past clips.
  this.events=s.lanes.map(l=>{
   let end=0;
   return l.clips.map((c,i)=>({c,i})).sort((a,b)=>a.c.start-b.c.start).map(e=>{
    end=Math.max(end,e.c.start+e.c.length);e.maxEnd=end;return e
   })
  });
  this.laneSolo=s.lanes.some(l=>l.solo);this.indexBuses(s)
 }
 indexBuses(s){
  this.order=routing(s);
  this.sends=s.mixer.map(m=>Object.entries({...m.sends,0:0}).map(([d,db])=>[+d,lin(Math.min(0,db))]));
  const mask=s.mixer.reduce((a,m,i)=>i&&m.solo?a|1<<i:a,0),down=s.mixer.map(()=>0);
  let live=mask;
  for(let i=this.order.length-1;i>=0;i--){
   let k=this.order[i];
   for(let j of Object.keys(s.mixer[k].sends||{}))down[k]|=1<<j|down[j];
   if(s.mixer[k].solo)live|=down[k]
  }
  this.main=k=>!k||!mask||!!(live&(1<<k));
  this.direct=k=>!mask||s.mixer[k].solo||!!(down[k]&mask)
 }
 update(next){
  // Carry delay lines, envelopes and smoothing through live parameter changes.
  for(let [i,m] of next.mixer.entries())m.slots.forEach((f,j)=>{
   let prev=this.s.mixer[i].slots[j];
   if(f&&prev?.type===f.type&&this.state.has(prev))this.state.set(f,this.state.get(prev))
  });
  if(this.s.lanes!==next.lanes)this.indexSong(next);else this.indexBuses(next);this.s=next
 }
 // Render 5 ms ahead so a peak can be attenuated before it arrives.
 // Carry the extra PCM across calls. No delay is inserted into the timeline.
 render(at,n){
  const first=this.next!==at,extra=240;
  const raw=this.mix(first?at:at+extra,n+(first?extra:0));
  this.next=at+n;
  const size=2*(n+extra);
  if(this.stage?.length!==size){this.stage=new Float32Array(size);this.ceiling=new Float32Array(size/2)}
  const a=this.stage;
  if(!first)a.set(this.carry);
  a.set(raw,first?0:extra*2);
  this.carry.set(a.subarray(n*2));
  let future=1;
  const ceiling=this.s.protect?.94406:.999;
  for(let i=n+extra-1;i>=0;i--){
   let j=i*2;
   if(!Number.isFinite(a[j])||!Number.isFinite(a[j+1]))a[j]=a[j+1]=0;
   let peak=Math.max(Math.abs(a[j]),Math.abs(a[j+1]));
   future=Math.min(peak>ceiling?ceiling/peak:1,future+1/extra);
   this.ceiling[i]=future
  }
  const recovery=1-Math.exp(-1/(SR*.095));
  for(let j=0;j<n;j++){
   const k=j*2;
   if(this.s.protect){
    this.safe=Math.min(this.ceiling[j],this.safe+recovery*(1-this.safe));
    a[k]*=this.safe;a[k+1]*=this.safe
   }else{
    this.safe=1;
    for(let i=k;i<=k+1;i++)if(Math.abs(a[i])>.94)a[i]=Math.sign(a[i])*(.94+.06*Math.tanh((Math.abs(a[i])-.94)/.06))
   }
  }
  return a.subarray(0,n*2)
 }
 mix(at,n){
  let s=this.s,b=this.buffers;
  if(!b.length||b[0].length!==2*n){this.buffers=b=s.mixer.map(()=>new Float32Array(n*2));this.voiceBuffers=[]}
  else for(let v of b)v.fill(0);
  const solo=this.laneSolo,voices=s.mixer.map(()=>null),{main,direct}=this;
  s.lanes.forEach((l,k)=>{
   if(l.mute||solo&&!l.solo)return;
   const events=this.events[k];
   let lo=0,hi=events.length;
   while(lo<hi){let mid=(lo+hi)>>1;if(events[mid].maxEnd<=at)lo=mid+1;else hi=mid}
   for(let ix=lo;ix<events.length;ix++){
    const {c,i:index}=events[ix];if(c.start>=at+n)break;
    let from=Math.max(c.start,at),to=Math.min(c.start+c.length,at+n);
    if(from>=to)continue;
    let bus=route(l,c);if(!direct(bus))continue;
    let a=this.files.get(c.file),o=l.voice?(voices[bus]??=(this.voiceBuffers[bus]??=new Float32Array(2*n)).fill(0)):b[bus],f=this.f[k].get(c)||[],step=2**((c.pitch||0)/12)-1;
    const voice=l.voice||c.sourceType==='recording';
    const joins=(c,d)=>c&&d&&c.layer===d.layer&&c.file===d.file&&c.start+c.length===d.start&&c.offset+c.length===d.offset&&c.gain===d.gain&&!c.release&&!d.attack&&c.pan===d.pan&&c.pitch===d.pitch&&route(l,c)===route(l,d);
    let joinedL=joins(l.clips[index-1],c),joinedR=joins(c,l.clips[index+1]);
    for(let i=from;i<to;i++){
     let t=i-c.start,x=t+c.offset,g=l.volume*c.gain/32768;
     const edge=voice?Math.max(1,Math.min(192,c.length>>2)):48;
     const fadeIn=joinedL?1:t/Math.max(edge,c.attack||0),fadeOut=joinedR?1:(c.length-t-1)/Math.max(edge,c.release||0);
     const fade=Math.min(1,fadeIn,fadeOut);
     g*=voice&&fade<1&&(fadeIn<=fadeOut?c.attack:c.release)<edge?fade*fade*(3-2*fade):fade;
     for(let q of f)g*=q(i);
     let pan=c.pan||0,power=0,left=0;
     if(c.stereoFade){
      let z=clamp((x-c.stereoFade.offset)/Math.max(1,c.stereoFade.length-1),0,1);
      power=z*z*(3-2*z);pan=2*power-1
     }
     for(let h=0;h<2;h++){
      let ch=h%a.ch,y=voice?vocalSample(a,x*a.ch+ch):a.pcm[x*a.ch+ch];
      if(step){
       let p=t%1920-960,q=(t+960)%1920-960,u=.5+.5*Math.cos(p*Math.PI/960);
       y=readSample(a,x+p*step,ch,voice)*u+readSample(a,x+q*step,ch,voice)*(1-u)
      }
      if(!h)left=y;
      else {
       let side=(left-y)*.5*Math.abs(pan),j=2*(i-at);
       o[j]+=(left-side)*g*(c.stereoFade?Math.sqrt(1-power):Math.min(1,1-pan));
       o[j+1]+=(y+side)*g*(c.stereoFade?Math.sqrt(power):Math.min(1,1+pan))
      }
     }
    }
   }
  });
  let active=voices.map((v,k)=>v?k:0).filter(Boolean);
  if(active.length||this.duck>0){
   const attack=1-Math.exp(-1/(SR*.004)),release=1-Math.exp(-1/(SR*.11)),din=1-Math.exp(-1/(SR*.024)),dout=1-Math.exp(-1/(SR*.29));
   const detect=active.filter(k=>!s.mixer[k].mute&&!(s.mixer[k].db<=-60));
   for(let j=0;j<2*n;j+=2){
    let l=0,r=0;
    for(let k of detect){l+=voices[k][j];r+=voices[k][j+1]}
    let peak=Math.max(Math.abs(l),Math.abs(r));
    this.env+=(peak-this.env)*(peak>this.env?attack:release);
    let over=Math.max(0,this.env-.25),g=s.compressor?1.2589254*(.25+over/3)/(.25+over):1;
    let target=s.focus?clamp((this.env-.012)/.055,0,1):0;
    this.duck+=(target-this.duck)*(target>this.duck?din:dout);
    let bed=1-.43766*this.duck;
    for(let k=1;k<=10;k++){
     b[k][j]=b[k][j]*bed+(voices[k]?.[j]||0)*g;
     b[k][j+1]=b[k][j+1]*bed+(voices[k]?.[j+1]||0)*g
    }
   }
  }
  for(let k of this.order){
   let m=s.mixer[k],o=b[k];
   if(m.mute||!main(k)&&!direct(k)){o.fill(0);this.peaks[k*2]=this.peaks[k*2+1]=0;continue}
   if(!m.bypass)for(let f of m.slots)if(f?.on){
    if(!this.state.has(f))this.state.set(f,{});
    processFX(f,this.state.get(f),o,n,at)
   }
   let gain=lin(m.db||0),p=m.pan||0;
   let gl=gain*Math.min(1,1-p),gr=gain*Math.min(1,1+p),pl=0,pr=0;
   const j=k*2,prevL=this.faders[j]<0?gl:this.faders[j],prevR=this.faders[j+1]<0?gr:this.faders[j+1];
   for(let i=0;i<o.length;i+=2){
    let u=Math.min(1,(i+2)/320);
    pl=Math.max(pl,Math.abs(o[i]*=prevL+(gl-prevL)*u));pr=Math.max(pr,Math.abs(o[i+1]*=prevR+(gr-prevR)*u))
   }
   this.faders[j]=gl;this.faders[j+1]=gr
   this.peaks[k*2]=pl;this.peaks[k*2+1]=pr;
   if(!k)break;
   for(let [d,g] of this.sends[k]){
    if(d===0&&!main(k))continue;for(let i=0;i<o.length;i++)b[d][i]+=g*o[i]
   }
  }
  return b[0]
 }
}
async function bounce(s,files,start,end,rate,progress){
 const mixer=new Mixer(s,files),size=end-start,mp=rate?new lamejs.Mp3Encoder(2,SR,rate):null;
 if(size<=0||size>SR*1200)throw Error('Для веб-экспорта выберите отрезок до 20 минут');
 let out=[],l,r;if(!mp){l=new Float32Array(size);r=new Float32Array(size)}
 for(let i=0;i<end;){
  const n=Math.min(1024,(i<start?start:end)-i),b=mixer.render(i,n);
  if(i>=start){
   if(mp){l=new Int16Array(n);r=new Int16Array(n)}
   for(let j=0;j<n;j++){
    let k=mp?j:i-start+j,g=mp?32767:1;
    l[k]=b[j*2]*g;r[k]=b[j*2+1]*g
   }
   if(mp)out.push(mp.encodeBuffer(l,r))
  }
  i+=n;
  if((i%196608)<4096){progress(Math.round(i/end*100));await new Promise(r=>setTimeout(r,1))}
 }
 return mp?new Blob([...out,mp.flush()],{type:'audio/mpeg'}):new Blob([wav(l,r)],{type:'audio/wav'})
}


function renderEnd(s){
 function tail(f){
  if(!f?.on)return 0;
  if(f.type==='delay')return f.wet?Math.max(1,Math.ceil(-4/Math.log10(f.feedback*.01)))*Math.round(f.ms*48)+480:0;
  if(f.type==='reverb')return f.wet?Math.round((f.time+f.pre/1000+.09)*SR):0;
  return Math.floor(({double:f.wet?SR/16:0,stereo:f.bassOn?SR/16:0,glow:f.amount?SR/40:0,eq:SR/16,flanger:SR/2,chorus:SR/14,formant:SR/14,tune:0})[f.type]??SR/100)
 }
 let tails=s.mixer.map(m=>m.bypass?0:m.slots.reduce((t,f)=>t+tail(f),0));
 for(let k of routing(s).reverse())if(k)tails[k]+=Math.max(tails[0],...Object.keys(s.mixer[k].sends||{}).map(j=>tails[j]));
 return Math.min(limit,s.lanes.reduce((d,l)=>l.clips.reduce((a,c)=>Math.max(a,c.start+c.length+tails[route(l,c)]),d),0))
}

// Rendering runs outside the real-time output callback.
class Stream {
 constructor(report){this.report=report;this.files=new Map();this.cursor=0;this.serial=0;this.playing=false}
 accept(m){
  if(m.kind==='clear'){this.files.clear();this.playing=false;this.mixer=null;this.block=null;return}
  if(m.kind==='file'){this.files.set(m.name,{pcm:m.pcm,ch:m.ch});return}
  if(m.busSettings&&this.song)m.song={...this.song,mixer:m.busSettings};
  if(m.song){
   this.song=m.song;this.end=renderEnd(m.song);this.loop=m.loop;this.click=m.click;this.recording=m.recording;
   if(this.mixer&&!m.reset)this.mixer.update(m.song);
   else this.mixer=new Mixer(m.song,this.files)
  }
  if(m.serial!=null){
   this.serial=m.serial;this.cursor=m.head;this.playing=m.play;this.frame=0;this.block=null;this.reportAt=0;
   if(m.reset&&!m.song&&this.song)this.mixer=new Mixer(this.song,this.files)
  }
 }
 fill(l,r){
  if(!this.playing||!this.mixer)return;
  for(let i=0;i<l.length;){
   const loop=this.loop;
   if(loop&&(this.cursor<loop[0]||this.cursor>=loop[1])){
    this.cursor=loop[0];this.block=null;this.mixer=new Mixer(this.song,this.files)
   }
   let end=loop?loop[1]:this.recording||this.click?limit:this.end;
   if(this.cursor>=end){
    this.playing=false;return i
   }
   if(!this.block){
    let n=Math.min(1024,end-this.cursor);
    this.block=this.mixer.render(this.cursor,n);this.frame=0
   }
   let size=Math.min(l.length-i,this.block.length/2-this.frame,end-this.cursor);
   for(let j=0;j<size;j++){
    const t=this.cursor+j,k=(this.frame+j)*2,fade=loop?Math.min(1,(t-loop[0])/48,(loop[1]-t-1)/48):1;
    let click=0;
    if(this.click){let p=Math.round(t%(SR*60/this.song.bpm));if(p<1440)click=.25*Math.sin(TAU*1350*p/SR)*(1-p/1440)**4}
    l[i+j]=this.block[k]*fade+click;r[i+j]=this.block[k+1]*fade+click
   }
   this.cursor+=size;i+=size;this.frame+=size;
   if(this.frame*2===this.block.length)this.block=null
  }
  return l.length
 }
}
