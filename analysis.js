'use strict';
// Onset strength and pitch-class histograms at 12 kHz. Only the original PCM
// of one imported file is accepted by this worker.
importScripts('spectrum.js');
// Track tonal peaks separately from the transient detector. Normalise each
// window so a loud bass note or kick cannot dominate the entire song.
function tonalWindow(mag){
 let peak=0;
 for(let k=11;k<=760;k++)peak=Math.max(peak,mag[k]);
 if(peak<.025)return null;
 const partials=[];
 for(let k=11;k<=760;k++){
  const v=mag[k];
  if(v<peak*.022||v<=mag[k-1]||v<=mag[k+1])continue;
  const noise=(mag[k-3]+mag[k-2]+mag[k+2]+mag[k+3])*.25;
  if(v<noise*2.7)continue;
  const l=Math.log(mag[k-1]+1e-10),r=Math.log(mag[k+1]+1e-10);
  const bin=k+.5*(l-r)/(l-2*Math.log(v)+r);
  const hz=bin*12000/4096,note=69+12*Math.log2(hz/440);
  let weight=Math.pow(v/peak,.6)*Math.min(1,Math.sqrt(1000/hz));
  // The fifth harmonic of a strong fundamental resembles a major third.
  // Downweight overtones before folding the octaves together.
  for(const lower of partials){
   const ratio=hz/lower.hz,h=Math.round(ratio);
   if(h<2)break;
   if(h>8||Math.abs(ratio/h-1)>.014||lower.v<.75*v)continue;
   weight*=h===2||h===4||h===8?.55:h===3?.34:.12;break
  }
  partials.push({hz,note,weight,v})
 }
 return partials.length?partials:null
}
function detectKey(windows){
 const unknown={mode:0,root:-1};
 if(windows.length<5)return unknown;
 let cos=0,sin=0;
 for(const peaks of windows)for(const {note,weight} of peaks){
  cos+=Math.cos(2*Math.PI*note)*weight;sin+=Math.sin(2*Math.PI*note)*weight
 }
 const tuning=Math.atan2(sin,cos)/(2*Math.PI);
 const chroma=new Float64Array(12),bass=new Float64Array(12),chords=new Float64Array(24);
 for(const peaks of windows){
  const notes=new Float64Array(12),low=new Float64Array(12);
  for(const p of peaks){
   const m=p.note-tuning,n=Math.round(m),k=n%12;
   const v=p.weight*Math.exp(-7*(m-n)**2);
   if(p.hz<145)low[k]=Math.max(low[k],v);
   notes[k]=Math.max(notes[k],v*(p.hz<76?.62:1))
  }
  const sum=notes.reduce((a,b)=>a+b,0);
  if(sum<.12)continue;
  for(let k=0;k<12;k++){
   chroma[k]+=notes[k]/sum;bass[k]+=low[k]/sum;
   const root=notes[k]+.35*low[k],fifth=notes[(k+7)%12];
   for(let j=0;j<2;j++){
    const third=notes[(k+4-j)%12],other=notes[(k+3+j)%12];
    chords[12*j+k]+=(.72*Math.min(root,third)+.28*Math.min(root,third,fifth)-.6*Math.min(root,other))/sum
   }
  }
 }
 const max=Math.max(...chroma),total=chroma.reduce((a,b)=>a+b,0);
 if(!total||chroma.filter(v=>v>max*.085).length<3||max/total<.121)return unknown;
 const profiles=[
  [6.35,2.23,3.48,2.33,4.38,4.09,2.52,5.19,2.39,3.66,2.29,2.88],
  [6.33,2.68,3.52,5.38,2.60,3.53,2.54,4.75,3.98,2.69,3.34,3.17]
 ];
 const ranks=[];
 profiles.forEach((profile,j)=>{
  const mean=profile.reduce((a,b)=>a+b,0)/12,scale=j?[0,2,3,5,7,8,10]:[0,2,4,5,7,9,11];
  for(let root=0;root<12;root++){
   const note=i=>chroma[(root+i)%12]/total;
   let xx=0,yy=0,xy=0,coverage=0;
   for(let i=0;i<12;i++){
    const x=note(i)-1/12,y=profile[i]-mean;
    xx+=x*x;yy+=y*y;xy+=x*y;
    if(scale.includes(i))coverage+=note(i)
   }
   const fit=xy/Math.sqrt(xx*yy+1e-12);
   const contrast=note(4-j)-note(3+j);
   const score=.58*fit+.54*coverage+.31*contrast+.42*bass[root]/total+.73*chords[12*j+root]/total;
   ranks.push({root,mode:j+1,score,fit,coverage})
  }
 });
 ranks.sort((a,b)=>b.score-a.score);
 const [best,other]=ranks;
 if(best.fit<.32||best.coverage<.62)return unknown;
 return {root:best.root,mode:best.mode,uncertain:best.score-other.score<.075||best.coverage<.73,
  runnerUp:{root:other.root,mode:other.mode}}
}
function analyze(pcm,ch,progress){
 const n=Math.min(Math.floor(pcm.length/ch/4),1200000);
 if(n<36000)throw Error('Нужен бит длиной от трёх секунд');
 const offset=Math.floor((pcm.length/ch-4*n)/2),samples=new Float64Array(n);
 for(let i=0;i<n;i++){
  let start=(offset+4*i)*ch,v=0;
  for(let k=0;k<4*ch;k++)v+=pcm[start+k];samples[i]=v/(131072*ch)
 }
 const fast=new Spectrum(1024),slow=new Spectrum(4096),prev=new Float64Array(512),windows=[];
 let flux=new Float64Array(Math.floor((n-1024)/120));
 for(let j=0;j<flux.length;j++){
  if(j%96===0)progress(8+75*j/flux.length);
  let mag=fast.run(samples,j*120);
  for(let k=3;k<=480;k++){
   let v=Math.log(1+mag[k]*4);
   if(j)flux[j]+=Math.max(0,v-prev[k])*(k<18?3.5:k<110?1.3:.65);
   prev[k]=v
  }
  if(j%12===0&&j*120+4096<=n){
   const peaks=tonalWindow(slow.run(samples,j*120));if(peaks)windows.push(peaks)
  }
 }
 const onset=flux.map((v,i)=>{
  let sum=0;for(let j=Math.max(0,i-12);j<=Math.min(flux.length-1,i+12);j++)sum+=flux[j];
  return Math.sqrt(Math.max(0,v-sum/25))
 });
 const corr=new Float64Array(505);
 for(let lag=12;lag<=Math.min(504,onset.length/2);lag++){
  if(lag%48===0)progress(84+14*lag/504);
  let xy=0,norm=0;
  for(let i=lag;i<onset.length;i++){let a=onset[i],b=onset[i-lag];xy+=2*a*b;norm+=a*a+b*b}
  corr[lag]=xy/(norm+1e-10)
 }
 const at=t=>{let i=Math.floor(t);return corr[i]+(t-i)*(corr[i+1]-corr[i])};
 let best=0,bpm=0;
 for(let b=55;b<=210;b++){
  let t=6000/b,score=(at(t)+.55*at(2*t)+.28*at(3*t)+.22*at(4*t)-.10*at(t/2))*(1-.18*Math.abs(Math.log2(b/116)));
  if(score>best){best=score;bpm=b}
 }
 const key=detectKey(windows);
 if(best<=.14)bpm=0;
 if(!bpm&&!key.mode)throw Error('Не удалось определить темп и тональность. Выберите другой исходник.');
 return {bpm,alternative:bpm<100?bpm*2:Math.round(bpm/2),...key}
}
onmessage=({data:{pcm,ch}})=>{
 try{postMessage({result:analyze(pcm,ch,percent=>postMessage({percent:Math.round(percent)}))})}
 catch(e){postMessage({error:e.message})}
}
