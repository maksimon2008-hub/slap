'use strict';
// Onset strength and pitch-class histograms at 12 kHz. Only the original PCM
// of one imported file is accepted by this worker.
class Spectrum {
 constructor(n){
  this.n=n;this.re=new Float64Array(n);this.im=new Float64Array(n);
  this.c=Float64Array.from(this.re,(_,i)=>Math.cos(2*Math.PI*i/n));
  this.s=Float64Array.from(this.re,(_,i)=>Math.sin(2*Math.PI*i/n));
  this.rev=Int32Array.from(this.re,(_,i)=>{
   let r=0;for(let j=1;j<n;j*=2){r=2*r+(i&1);i>>=1}return r
  })
 }
 run(a,pos){
  const {n,re,im,c,s,rev}=this;im.fill(0);
  for(let i=0;i<n;i++)re[rev[i]]=a[pos+i]*(.5-.5*c[i]);
  for(let m=1;m<n;m*=2)for(let j=0;j<n;j+=2*m)for(let k=0;k<m;k++){
   let x=j+k,y=x+m,p=k*n/(2*m),u=re[y]*c[p]+im[y]*s[p],v=im[y]*c[p]-re[y]*s[p];
   re[y]=re[x]-u;im[y]=im[x]-v;re[x]+=u;im[x]+=v
  }
  for(let i=0;i<n/2;i++)re[i]=Math.sqrt(re[i]*re[i]+im[i]*im[i]);
  return re
 }
}
function analyze(pcm,ch,progress){
 const n=Math.min(Math.floor(pcm.length/ch/4),1200000);
 if(n<36000)throw Error('Нужен бит длиной от трёх секунд');
 const offset=Math.floor((pcm.length/ch-4*n)/2),samples=new Float64Array(n);
 for(let i=0;i<n;i++){
  let start=(offset+4*i)*ch,v=0;
  for(let k=0;k<4*ch;k++)v+=pcm[start+k];samples[i]=v/(131072*ch)
 }
 const fast=new Spectrum(1024),slow=new Spectrum(4096),prev=new Float64Array(512),chroma=new Float64Array(12);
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
   mag=slow.run(samples,j*120);let high=0;
   for(let k=15;k<=850;k++)high=Math.max(high,mag[k]);
   for(let k=15;k<=850;k++){
    let v=mag[k];if(v<high*.08||v<.01||v<=mag[k-1]||v<=mag[k+1])continue;
    let d=.5*(mag[k-1]-mag[k+1])/(mag[k-1]-2*v+mag[k+1]);
    let note=69+12*Math.log2((k+d)*12000/(4096*440)),m=Math.round(note);
    chroma[m%12]+=Math.sqrt(v)*(1-Math.abs(note-m))*(k<100?1.3:1)
   }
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
 if(best<=.14)throw Error('Недостаточно выраженный ритм. Укажите темп вручную.');
 const profiles=[[6.35,2.23,3.48,2.33,4.38,4.09,2.52,5.19,2.39,3.66,2.29,2.88],[6.33,2.68,3.52,5.38,2.60,3.53,2.54,4.75,3.98,2.69,3.34,3.17]];
 const mean=v=>v.reduce((a,b)=>a+b)/12,avg=mean(chroma);
 let quality=.23,root=-1,mode=0;
 profiles.forEach((p,m)=>{
  for(let r=0;r<12;r++){
   let xy=0,xx=0,yy=0,mid=mean(p);
   for(let k=0;k<12;k++){
    let x=chroma[(r+k)%12]-avg,y=p[k]-mid;xy+=x*y;xx+=x*x;yy+=y*y
   }
   let q=xy/Math.sqrt(xx*yy+1e-12);if(q>quality){quality=q;root=r;mode=m+1}
  }
 });
 return {bpm,alternative:bpm<100?bpm*2:Math.round(bpm/2),root,mode}
}
onmessage=({data:{pcm,ch}})=>{
 try{postMessage({result:analyze(pcm,ch,percent=>postMessage({percent:Math.round(percent)}))})}
 catch(e){postMessage({error:e.message})}
}
