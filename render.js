'use strict';
importScripts('denoise.js','audio.js');
// Only the output consumer returns buffers. No timer or UI callback drives this clock.
const stream=new Stream();
let sink,edited=false,previous=null,prime;
function produce(data){
 if(!stream.playing||!stream.mixer)return;
 const left=data.subarray(0,1024),right=data.subarray(1024);
 const n=stream.fill(left,right);
 if(edited&&previous&&n){
  const count=Math.min(128,n);
  for(let ch=0;ch<2;ch++){
   let x=ch?right:left,offset=previous[ch]-x[0];if(Math.abs(offset)<.25)continue;
   for(let j=0;j<count;j++)x[j]=clamp(x[j]+offset*(1-j/count),-1,1)
  }
 }
 edited=false;
 if(n)previous=[left[n-1],right[n-1]];
 sink.postMessage({serial:stream.serial,data,n,head:stream.cursor,peaks:stream.mixer.peaks,end:!stream.playing},[data.buffer])
}
function render(fn){
 try{fn()}catch(err){stream.playing=false;postMessage({error:err.message})}
}
onmessage=({data:m})=>render(()=>{
 if(m.trace){
  const {bus,slot}=m.trace,fx=stream.song?.mixer[bus]?.slots[slot];
  const state=fx?.on&&stream.mixer?.state.get(fx);
  let values=state?.suppressor?.trace;
  if(fx?.type==='eq'&&state?.trace){
   values=new Float32Array(2048);
   const p=state.cursor&2047;
   values.set(state.trace.subarray(p));values.set(state.trace.subarray(0,p),2048-p)
  }
  postMessage({bus,slot,values:values||null,trace:true});return
 }
 if(m.output){
  sink=m.output;
  sink.onmessage=({data:reply})=>render(()=>{
   if(reply.serial!==stream.serial||!stream.playing)return;
   produce(reply.data);
   if(reply.grow)for(let i=0;i<reply.grow;i++)produce(new Float32Array(2048))
  });
  return
 }
 if(m.song||m.busSettings)edited=true;
 if(m.serial==null){stream.accept(m);return}
 clearTimeout(prime);
 previous=null;stream.playing=false;
 const start=()=>{
  stream.accept(m);
  if(m.play)for(let i=0;i<(m.depth||5)&&stream.playing;i++)produce(new Float32Array(2048))
 };
 // Discard superseded seeks before building the graph and its delay lines.
 if(m.play&&m.reset)prime=setTimeout(()=>render(start),12);
 else start()
});

