'use strict';
// A version is activated only after the open sessions of the old one close.
const cacheName='slap-ui-2.3.3';
const assets=['./','index.html','style.css','channels.js','spectrum.js','desktop.js','desktop.css','library.css','library.js','library-worker.js','clip.js','denoise.js','analysis.js','audio.js','jobs.js','render.js','output.js','input.js','latency.js','transport.js','timeline.js','rack.js','studio.js','fflate.js','lamejs.js','manifest.webmanifest','slap-180.png','slap-192.png','slap-512.png'];
const shell=new Set(assets.map(path=>new URL(path,self.registration.scope).href));
self.oninstall=e=>e.waitUntil(caches.open(cacheName).then(cache=>cache.addAll(assets.map(path=>new Request(path,{cache:'reload'})))));
self.onactivate=e=>e.waitUntil((async()=>{
 for(let name of await caches.keys())if(name.startsWith('slap-ui-')&&name!==cacheName)await caches.delete(name);
 await self.clients.claim()
})());
self.onfetch=e=>{
 if(e.request.method!=='GET'||!shell.has(e.request.url))return;
 e.respondWith(caches.open(cacheName).then(cache=>cache.match(e.request)).then(r=>r||fetch(e.request)))
};
