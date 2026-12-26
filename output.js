'use strict';
// A block is 1024 stereo frames at 48 kHz. Keep the output thread independent
// of clip count, DSP cost and main-thread scheduling.
class BufferedOutput{
 constructor(report){
  this.report=report;this.queue=[];this.serial=-1;this.active=false;
  this.tailL=this.tailR=this.release=0;this.underruns=0
 }
 // Record on the output clock. Never feed the microphone into the speakers.
 flushInput(done){
  const t=this.take;
  if(!t)return;
  const pcm=t.pcm;
  this.report({captureId:t.id,pcm,frames:t.used,start:t.start,channels:t.channels,done},[pcm.buffer]);
  if(done)this.take=null;
  else{t.used=0;t.pcm=new Float32Array(4096*t.channels)}
 }
 control(m){
  if(m.probe){
   this.probe={...m.probe,pos:0};
   return
  }
  if(m.cancelProbe){
   if(m.cancelProbe===this.probe?.id)this.probe=null;
   return
  }
  if(m.capture||m.play)this.probe=null;
  if(m.capture){
   const {id,channels}=m.capture;
   this.take={id,channels,pcm:new Float32Array(4096*channels),used:0,start:null};
   return
  }
  if(m.finish){
   if(m.finish===this.take?.id)this.flushInput(true);
   return
  }
  if(m.input){
   this.source=m.input;
   this.source.onmessage=({data:b})=>{
    if(b.serial>this.serial)this.control({serial:b.serial,play:true});
    if(b.serial===this.serial&&this.active)this.queue.push(b)
   };
   return
  }
  if(m.serial<=this.serial)return;
  if(this.active&&!this.pending)this.release=96;
  this.queue.length=0;this.serial=m.serial;this.active=m.play;
  this.pending=true;this.offset=0;this.depth=m.depth||5;this.grow=0;
  this.gain=0
 }
 fill(l,r,input){
  // The probe and the mic share the same sample clock as a real take.
  // Reuse the outgoing buffer for the return signal, never monitor the mic.
  const test=this.probe;
  if(test){
   const {pcm,id}=test;
   for(let i=0;i<l.length;i++){
    const j=test.pos++;
    l[i]=r[i]=j<pcm.length?pcm[j]:0;
    if(j<pcm.length)pcm[j]=input?.[0]?.[i]||0
   }
   if(test.pos>=pcm.length){
    this.probe=null;this.report({probeId:id,pcm},[pcm.buffer])
   }
   return
  }
  for(let i=0;i<l.length;i++){
   let b=this.queue[0];
   if(this.pending&&this.active&&b&&(this.queue.length>=Math.min(5,this.depth-1)||this.queue[this.queue.length-1].end))this.pending=false;
   if(this.active&&!this.pending&&!b){
    this.underruns++;this.pending=true;this.release=96;this.gain=0;
    this.grow=Math.min(2,14-this.depth);this.depth+=this.grow
   }
   if(!this.active||this.pending||!b||!b.n){
    if(b?.end&&!b.n&&this.active){this.active=false;this.report({end:true,serial:this.serial})}
    let g=this.release/96;if(this.release)this.release--;
    l[i]=this.tailL*g;r[i]=this.tailR*g;continue
   }
   const k=this.offset++;
   if(this.take&&this.take.start==null)this.take.start=b.head-b.n+k;
   this.gain=Math.min(1,this.gain+1/96);
   const g=b.end?Math.min(this.gain,(b.n-k-1)/96):this.gain;
   this.tailL=l[i]=b.data[k]*g;this.tailR=r[i]=b.data[k+1024]*g;
   if(this.offset===b.n){
    this.offset=0;this.queue.shift();
    this.report({serial:this.serial,head:b.head,peaks:b.peaks,end:b.end,underruns:this.underruns,depth:this.depth});
    if(b.end){this.active=false;this.release=0}
    else{
     const data=b.data;this.source.postMessage({serial:this.serial,data,grow:this.grow},[data.buffer]);this.grow=0
    }
   }
  }
  const t=this.take;
  if(t&&t.start!=null){
   for(let i=0;i<l.length;i++){
    for(let c=0;c<t.channels;c++){
     const x=(input?.[c]||input?.[0])?.[i]||0;
     t.pcm[t.used*t.channels+c]=Number.isFinite(x)?x:0
    }
    if(++t.used===4096)this.flushInput(false)
   }
  }
 }
}
if(typeof registerProcessor==='function'){
 registerProcessor('slap-output',class extends AudioWorkletProcessor{
  constructor(){
   super();this.out=new BufferedOutput((m,buffers)=>this.port.postMessage(m,buffers||[]));
   this.port.onmessage=e=>this.out.control(e.data)
  }
  process(inputs,outputs){this.out.fill(outputs[0][0],outputs[0][1],inputs[0]);return true}
 })
}
