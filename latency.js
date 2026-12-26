'use strict';
// Same swept pulse and agreement test as SLAP Android's LatencyProbe.
// Search the recorded microphone signal off the rendering and UI threads.
function measureDelay(pcm,signal,starts,rate){
 const ms=rate/1000;
 function energy(step){
  let sum=0;
  for(let i=0;i<signal.length;i+=step)sum+=signal[i]*signal[i];
  return sum
 }
 const coarse=energy(4),full=energy(1);
 function score(pos,step,ref){
  let dot=0,power=0;
  for(let i=0;i<signal.length;i+=step){
   const x=pcm[pos+i];dot+=x*signal[i];power+=x*x
  }
  if(power<1.5e-8*signal.length/step)return 0;
  return Math.abs(dot)/Math.sqrt(power*ref)
 }
 const offsets=[];
 for(const start of starts){
  const limit=Math.min(pcm.length-signal.length,start+Math.round(850*ms));
  let pos=start,peak=0;
  for(let i=start;i<=limit;i+=4){
   const v=score(i,4,coarse);
   if(v>peak){pos=i;peak=v}
  }
  let match=pos;peak=0;
  for(let i=Math.max(start,pos-16);i<=Math.min(limit,pos+16);i++){
   const v=score(i,1,full);
   if(v>peak){match=i;peak=v}
  }
  if(peak>=.31)offsets.push((match-start)/ms)
 }
 offsets.sort((a,b)=>a-b);
 if(offsets.length<3)return {error:'Сигнал слишком слабый. Поднесите наушник ближе к микрофону и повторите замер.'};
 const median=offsets[Math.floor(offsets.length/2)],stable=offsets.filter(t=>Math.abs(t-median)<=9);
 if(stable.length<3||stable.length*4<offsets.length*3)
  return {error:'Задержка нестабильна. Проверьте подключение и повторите замер в тишине.'};
 return {ms:Math.round(stable.reduce((a,b)=>a+b,0)/stable.length),matched:stable.length,
  spread:Math.round(stable.at(-1)-stable[0])}
}
onmessage=({data:{pcm,signal,starts,rate}})=>postMessage(measureDelay(pcm,signal,starts,rate));
