importScripts('fflate.js','denoise.js','audio.js');
onmessage=async({data:d})=>{
 try{
  if(d.job==='open'){
   let project=await unpack(new Uint8Array(d.bytes)),buffers=new Set();
   for(let a of project.files.values()){
    buffers.add(a.data.buffer);if(a.original)buffers.add(a.original.buffer);
    for(let v of a.levels)buffers.add(v.buffer)
   }
   postMessage({result:project},[...buffers])
  }else if(d.job==='save'){
   let out=await archive(d.song,d.files);postMessage({result:out},[out.buffer])
  }else{
   if(d.rate)importScripts('lamejs.js');
   let blob=await bounce(d.song,d.files,d.start,d.end,d.rate,percent=>postMessage({percent}));
   postMessage({result:blob})
  }
 }catch(e){postMessage({error:e.message})}
};
