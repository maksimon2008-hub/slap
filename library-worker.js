'use strict';
importScripts('denoise.js','audio.js');
onmessage=async({data:{song,items,listen}})=>{
 try{
  const files=new Map(),buffers=[];
  const total=duration(song),length=Math.min(total,15*SR),start=Math.floor((total-length)/2),warm=Math.max(0,start-SR);
  const needed=new Set();
  if(listen)for(const l of song.lanes)for(const c of l.clips)
   if(c.start<start+length&&c.start+c.length>warm)needed.add(c.file);
  for(const item of items){
   if(listen&&!needed.has(item.name))continue;
   const data=await item.data.arrayBuffer();
   if(listen)files.set(item.name,{ch:new DataView(data).getUint16(22,true),pcm:new Int16Array(data,44)});
   else{
    const a=asset(new Uint8Array(data));
    buffers.push(data,...a.levels.map(l=>l.buffer));
    if(item.original){a.original=new Uint8Array(await item.original.arrayBuffer());buffers.push(a.original.buffer)}
    files.set(item.name,a)
   }
  }
  if(!listen)return postMessage({s:song,files},[...new Set(buffers)]);
  const mix=new Mixer(song,files),left=new Float32Array(length),right=new Float32Array(length);
  for(let i=warm;i<start+length;){
   const n=Math.min(1024,(i<start?start:start+length)-i),b=mix.render(i,n);
   if(i>=start)for(let j=0;j<n;j++){left[i-start+j]=b[2*j];right[i-start+j]=b[2*j+1]}
   i+=n
  }
  postMessage({left,right},[left.buffer,right.buffer])
 }catch(e){postMessage({error:e.message})}
};
