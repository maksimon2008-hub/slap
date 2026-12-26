'use strict';
const Library=(()=>{
 const home=$('library'), stores=['cards','songs','media'];
 let db,folder=null,active=null,busy=false,timer,writing,revision=0,lastWork=0,failed=false,requested=false;
 let cards=[],refs=new WeakMap(),urls=[],preview,sort='changed',asc=false,artist='';
 try{
  sort=localStorage.slapOrder||sort;asc=localStorage.slapAsc==='1';
  artist=localStorage.slapArtist||''
 }catch{}
 const events=typeof BroadcastChannel==='function'?new BroadcastChannel('slap.projects.v1'):null;
 if(events)events.onmessage=()=>{if(!home.hidden&&!busy&&!modal.open)reload()};
 const read=q=>new Promise((yes,no)=>{q.onsuccess=()=>yes(q.result);q.onerror=()=>no(q.error)});
 async function connect(){
  const req=indexedDB.open('studio.slap.library',1);
  req.onupgradeneeded=()=>stores.forEach(k=>req.result.createObjectStore(k));
  db=await read(req);db.onversionchange=()=>{db.close();db=null;toast('Обновите страницу для доступа к проектам')};
 }
 // Read and update the catalog under one write lock, including references shared by copies.
 function update(fn){
  if(!db)throw Error('Хранилище недоступно. Разрешите сайту хранить данные.');
  const tx=db.transaction(stores,'readwrite'),[index,songs,media]=stores.map(k=>tx.objectStore(k));
  return new Promise((ok,no)=>{
   let result,reason;
   const q=index.getAll();
   q.onsuccess=()=>{
    try{
     const list=new Map(q.result.map(c=>[c.id,c])),obsolete=new Set();
     const drop=id=>{
      list.get(id)?.refs?.forEach(r=>obsolete.add(r.key));
      list.delete(id);index.delete(id);songs.delete(id)
     };
     const put=c=>{
      list.get(c.id)?.refs?.forEach(r=>obsolete.add(r.key));
      list.set(c.id,c);index.put(c,c.id)
     };
     result=fn({list,drop,put,songs,media});
     if(obsolete.size){
      for(const c of list.values())c.refs?.forEach(r=>obsolete.delete(r.key));
      for(const key of obsolete)media.delete(key)
     }
    }catch(e){reason=e;tx.abort()}
   };
   tx.oncomplete=()=>{events?.postMessage(1);ok(result)};
   tx.onabort=()=>no(reason||tx.error||Error('Не удалось записать проект'))
  })
 }
 function accountTime(){
  const now=Date.now();
  if(active&&lastWork)s.worked=(+s.worked||0)+Math.min(60000,now-lastWork);
  lastWork=document.hidden?0:now
 }
 function changed(){
  if(!active)return;
  revision++;dirty=true;
  if(!failed)$('save').title='Сохраняю изменения…';
  clearTimeout(timer);timer=setTimeout(saveSoon,380)
 }
 function saveSoon(){
  if(!active||!dirty||failed)return;
  if(gestures.size&&!document.hidden){clearTimeout(timer);timer=setTimeout(saveSoon,380);return}
  flush().catch(()=>{})
 }
 async function flush(force=false){
  clearTimeout(timer);
  if(writing){await writing;return flush(force)}
  if(!active||!dirty&&!force)return;
  accountTime();
  const version=revision,prev=active,added=[],entries=[],seen=new Set();
  try{
   for(const l of s.lanes)for(const {file} of l.clips){
    if(seen.has(file))continue;
    seen.add(file);
    const a=files.get(file);if(!a)throw Error('Нет записи '+file);
    let r=refs.get(a);
    if(!r){
     r={name:file,key:uid(),size:a.data.byteLength+(a.original?.byteLength||0)};
     added.push([a,r,{data:new Blob([a.data]),original:a.original?new Blob([a.original]):null}])
    }
    entries.push(r)
   }
   const snapshot=structuredClone({...s,id:prev.id,head:Math.round(head),zoom});
   const bytes=entries.reduce((n,r)=>n+r.size,prev.art?.size||0)+new Blob([JSON.stringify(snapshot)]).size;
   const len=duration(snapshot),x=view.scrollLeft,y=view.scrollTop,edited=dirty;
   writing=update(({list,put,songs,media})=>{
    const current=list.get(prev.id),conflict=prev.rev&&current?.rev!==prev.rev;
    if(conflict&&!edited)return prev;
    const c={...(current||prev),art:prev.art,name:snapshot.name,bytes,len,x,y,refs:entries,worked:snapshot.worked,opened:snapshot.opened,
     changed:edited?Date.now():prev.changed,rev:uid()};
    if(conflict){
     c.id=snapshot.id=uid();c.name=snapshot.name+=' · копия';c.pin=0;c.created=snapshot.created=Date.now()
    }
    if(!list.get(c.folder)?.dir)c.folder=null;
    for(const [,r,data] of added)media.put(data,r.key);
    // Another tab may have removed the last reference while this project was open.
    if(conflict)for(const r of entries){
     const a=files.get(r.name);media.put({data:new Blob([a.data]),original:a.original?new Blob([a.original]):null},r.key)
    }
    songs.put(snapshot,c.id);put(c);return c
   });
   active=await writing;
   if(active.id!==prev.id){
    s.id=active.id;s.name=active.name;s.created=active.created;refresh();
    toast('Проект изменён в другой вкладке. Ваши правки сохранены в копии.')
   }
   refs=new WeakMap();for(const r of entries)refs.set(files.get(r.name),r);
   if(version===revision)dirty=false;
   failed=false;$('save').classList.remove('notSaved');$('save').title='Сохранено в браузере · Файл и резервные копии'
  }catch(e){
   failed=true;dirty=true;$('save').classList.add('notSaved');$('save').title='Не сохранено · Скачать .slap';
   toast((e.name==='QuotaExceededError'?'Не хватает места. ':'Не удалось сохранить в браузере. ')+'Скачайте .slap через кнопку сохранения.');throw e
  }finally{writing=null}
 }
 function ensureIdle(){
  if(recorder||pending||captures.size)throw Error('Сначала завершите запись')
 }
 async function exclusive(run){
  if(busy)return;
  ensureIdle();busy=true;
  const guard=document.createElement('div');guard.id='libraryBusy';guard.textContent='Открываю…';document.body.append(guard);
  try{stopListen();await run()}finally{guard.remove();busy=false}
 }
 function persist(){
  if(requested)return;
  requested=true;navigator.storage?.persist?.().catch(()=>{})
 }
 function visible(show){
  home.hidden=!show;
  for(const node of document.querySelectorAll('body>header,body>nav,body>main,body>footer,#windows'))node.inert=show;
  if(!show){clearGrid();home.replaceChildren();cards=[]}
 }
 async function saveBeforeLeaving(){
  try{await flush(true)}catch(e){
   if(!confirm('Сохранить в браузере не удалось. Выйти без сохранения последних изменений? Для скачивания .slap нажмите «Отмена».'))throw e
  }
 }
 async function leave(){
  if(importing)throw Error('Дождитесь окончания импорта');
  if(!active)return;
  await saveBeforeLeaving();
  folder=active.folder;active=null;refs=new WeakMap();
  change({s:blank(),files:new Map()})
 }
 async function show(){
  return exclusive(async()=>{await leave();visible(true);await reload()})
 }
 async function enter(c,data,fresh=false){
  persist();visible(false);refs=new WeakMap();
  for(const r of c.refs||[])refs.set(data.files.get(r.name),r);
  data.s.opened=Date.now();data.s.id=c.id;
  change(data);
  if(!fresh&&Number.isFinite(s.zoom)){
   zoom=clamp(s.zoom,.08,1500);layout();view.scrollLeft=c.x||0;view.scrollTop=c.y||0;draw()
  }
  active=c;lastWork=Date.now();dirty=fresh;failed=false;revision++;
  await flush(true).catch(()=>{})
 }
 function create(name='Новый проект'){
  return exclusive(async()=>{
   await leave();
   const song=blank();song.name=name;
   if(artist)song.tags={title:'',artist,feat:'',album:'',year:'',cover:''};
   await enter({id:song.id,folder,created:song.created,changed:Date.now()},{s:song,files:new Map()},true)
  })
 }
 async function importProject(data){
  return exclusive(async()=>{
   const song=data.s;let art=null;
   if(song.coverData){
    const type=String(song.tags?.cover||'').split('.').pop().toLowerCase();
    if(!/^(png|jpe?g|webp|gif|bmp|heic|heif|avif)$/.test(type))throw Error('Неверный формат обложки');
    const raw=atob(song.coverData);
    art=new Blob([Uint8Array.from(raw,c=>c.charCodeAt(0))],{type:'image/'+(type==='jpg'?'jpeg':type)});
    delete song.coverData
   }
   if(active){await saveBeforeLeaving();folder=active.folder;active=null}
   song.id=uid();song.name=String(song.name||'Импортированный проект');song.created=+song.created||Date.now();
   await enter({id:song.id,folder,created:song.created,changed:Date.now(),art},data,true)
  })
 }
 async function payload(c,listen=false){
  const tx=db.transaction(stores),m=tx.objectStore('media');
  const [latest,song,...items]=await Promise.all([read(tx.objectStore('cards').get(c.id)),read(tx.objectStore('songs').get(c.id)),
   ...c.refs.map(r=>read(m.get(r.key)))]);
  if(!song||latest?.rev!==c.rev||items.some(x=>!x))throw Error('Проект изменился. Обновите список.');
  return {song,listen,items:items.map((v,i)=>({...v,name:c.refs[i].name}))}
 }
 function open(c){
  if(c.dir){stopListen();folder=c.id;render();return}
  return exclusive(async()=>{
   const data=await payload(c);
   const result=await new Promise((yes,no)=>{
    const w=new Worker('library-worker.js');
    w.onerror=()=>{w.terminate();no(Error('Не удалось открыть проект'))};
    w.onmessage=({data})=>{w.terminate();data.error?no(Error(data.error)):yes(data)};
    w.postMessage(data)
   });
   await enter(c,result)
  })
 }

 function stopListen(){
  const p=preview;if(!p)return;
  preview=null;p.worker?.terminate();p.source?.stop();p.source?.disconnect();p.gain?.disconnect();p.analyser?.disconnect();
  p.button.classList.remove('on','loading');icon(p.button,'play');p.button.title=p.label;p.button.setAttribute('aria-label',p.label);
  p.meter.remove()
 }
 async function listen(c,button,art){
  const was=preview?.button===button;stopListen();if(was)return;
  const p=preview={button,label:button.title,meter:el('canvas',art,'','libMeter')};
  button.classList.add('on','loading');icon(button,'stop');button.title='Остановить';button.setAttribute('aria-label',button.title);
  const fail=m=>{if(preview===p){stopListen();toast(m)}};
  try{
   const [,data]=await Promise.all([audio(),payload(c,true)]);
   if(preview!==p)return;
   const w=p.worker=new Worker('library-worker.js');
   w.onerror=()=>fail('Не удалось воспроизвести проект');
   w.onmessage=({data:{left,right,error}})=>{
    w.terminate();if(preview!==p)return;if(error)return fail(error);
    button.classList.remove('loading');
    const buffer=ac.createBuffer(2,left.length,SR);buffer.copyToChannel(left,0);buffer.copyToChannel(right,1);
    const src=p.source=ac.createBufferSource(),gain=p.gain=ac.createGain(),an=p.analyser=ac.createAnalyser();
    an.fftSize=512;src.buffer=buffer;src.connect(gain);gain.connect(an);an.connect(ac.destination);
    const t=ac.currentTime,d=buffer.duration,f=Math.min(.65,d/3);
    gain.gain.setValueAtTime(0,t);gain.gain.linearRampToValueAtTime(1,t+f);gain.gain.setValueAtTime(1,t+d-f);gain.gain.linearRampToValueAtTime(0,t+d);
    src.onended=()=>{if(preview===p)stopListen()};src.start(t);
    const bars=new Uint8Array(256),ctx=p.meter.getContext('2d');p.meter.width=200;p.meter.height=56;
    function frame(){
     if(preview!==p)return;
     an.getByteFrequencyData(bars);ctx.clearRect(0,0,200,56);ctx.fillStyle=colors.ac;
     for(let i=0;i<25;i++)ctx.fillRect(8*i,56,5,-2-bars[Math.floor(i**1.58)]/5);
     requestAnimationFrame(frame)
    }
    frame()
   };
   w.postMessage(data)
  }catch(e){fail(e.message)}
 }
 Object.assign(paths,{
  pin:'M9 3h6m-5 0-1 7-4 4h14l-4-4-1-7m-2 11v7',dots:'M12 5h.01M12 12h.01M12 19h.01',
  settings:'M10 3h4l.6 2.2 2 .9 2.1-.9 2 3.5-1.6 1.6v3.4l1.6 1.6-2 3.5-2.1-.9-2 .9L14 21h-4l-.6-2.2-2-.9-2.1.9-2-3.5 1.6-1.6v-3.4L3.3 8.7l2-3.5 2.1.9 2-.9zM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  newFolder:'M2 19V5h7l3 3h10v11z M12 11v5m-2.5-2.5h5',sort:'M4 6h11M4 12h8M4 18h5M18 5v14m-3-3 3 3 3-3',
  back:'M20 12H4m7-7-7 7 7 7',check:'M4 12l5 5L20 6'
 });
 function action(parent,key,label,fn,cls='',caption=''){
  const b=btn(parent,caption,fn,cls);b.title=label;b.setAttribute('aria-label',label);
  if(key)icon(b,key);return b
 }
 function choice(key,label,fn,cls=''){
  return action(box,key,label,fn,'libOption '+cls,label)
 }
 const orders={changed:'Последнее изменение',created:'Дата создания',name:'Название',bytes:'Размер',len:'Длительность песни'};
 function sortMenu(){
  dialog('Сортировка');
  function choose(k,a){
   sort=k;asc=a;try{localStorage.slapOrder=k;localStorage.slapAsc=a?'1':'0'}catch{}
   render();sortMenu()
  }
  for(const [k,v] of Object.entries(orders))choice(k===sort?'check':'',v,()=>choose(k,asc),k===sort?'on':'');
  const row=el('div',box,'','row libDirections');
  for(const a of [false,true])btn(row,a?'По возрастанию':'По убыванию',()=>choose(sort,a),asc===a?'on':'');
  btn(box,'Готово',()=>modal.close(),'primary')
 }
 function form(title,value,label,submit,button='Сохранить'){
  dialog(title);const input=el('input',box);input.maxLength=80;input.placeholder=label;input.value=value;input.setAttribute('aria-label',label);
  const extra=el('div',box,'','libFields'),error=el('small',box,'','libDanger');
  const ok=btn(box,button,async()=>{
   if(!input.value.trim())return error.textContent='Укажите название';
   ok.disabled=true;
   try{await submit(input.value.trim());modal.close()}catch(e){error.textContent=e.message}finally{ok.disabled=false}
  },'primary');
  input.onkeydown=e=>{if(e.key==='Enter')ok.click()};input.focus();input.select();return extra
 }
 function newProject(){form('Новый проект','Новый проект','Название проекта',create,'Создать')}
 const get=(list,id)=>{if(!list.has(id))throw Error('Список изменился. Откройте его заново.');return list.get(id)};
 async function modify(fn){
  await update(fn);await reload()
 }
 function editFolder(c){
  let art=c?.art||null,loading=false;
  const area=form(c?'Изменить папку':'Новая папка',c?.name||'','Название папки',async name=>{
   if(loading)throw Error('Подождите, загружается обложка');
   await modify(({list,put})=>put({...(c?get(list,c.id):{id:uid(),dir:true,created:Date.now()}),name,art,changed:Date.now()}))
  },c?'Сохранить':'Создать');
  coverEditor(area,art,(file,pending)=>{loading=pending;art=file})
 }
 function coverEditor(area,art,set){
  const img=el('img',area,'','libThumb'),pick=el('input',area),error=el('small',area,'','libDanger');
  pick.type='file';pick.accept='image/png,image/jpeg,image/webp';pick.hidden=true;
  const choose=btn(area,'Выбрать обложку',()=>pick.click()),remove=btn(area,'Убрать обложку',()=>display(null),'plain');
  let url;
  function display(file){
   if(url)URL.revokeObjectURL(url);
   art=file;remove.hidden=img.hidden=!art;choose.textContent=art?'Заменить обложку':'Выбрать обложку';
   if(file)img.src=url=URL.createObjectURL(file);
   set(file,false)
  }
  display(art);modal.addEventListener('close',()=>{if(url)URL.revokeObjectURL(url)},{once:true});
  pick.onchange=async()=>{
   const f=pick.files[0];if(!f)return;pick.value='';error.textContent='';set(art,true);
   const img=new Image(),src=URL.createObjectURL(f);
   try{
    if(!['image/jpeg','image/webp','image/png'].includes(f.type)||f.size>32*1024*1024)throw Error();
    img.src=src;await img.decode();if(img.width!==img.height)throw Error();display(f)
   }catch{set(art,false);error.textContent='Нужна квадратная обложка JPG, PNG или WebP до 32 МБ.'}
   finally{URL.revokeObjectURL(src)}
  }
 }
 function editProject(c,copy=false){
  const extra=form(copy?'Дублировать проект':'Переименовать',c.name+(copy?' · копия':''),'Название проекта',name=>modify(({list,put,songs})=>{
   const original=get(list,c.id),now=Date.now(),id=copy?uid():c.id;
   const next={...original,id,name,changed:now,rev:uid()};
   if(copy)Object.assign(next,{pin:0,opened:now,created:now,worked:0});
   const q=songs.get(c.id);
   q.onsuccess=()=>{songs.put({...q.result,id,name,created:next.created,worked:next.worked,opened:next.opened},id)};
   put(next)
  }),copy?'Создать копию':'Сохранить');
  if(copy)el('small',extra,'Правки в копии не изменят оригинал.')
 }
 function move(c){
  dialog('Переместить в папку');
  for(const dest of [{id:null,name:'Общий список'},...cards.filter(f=>f.dir)]){
   choice('folder',dest.name,async()=>{
    await modify(({list,put})=>{
     if(dest.id)get(list,dest.id);
     put({...get(list,c.id),folder:dest.id})
    });modal.close()
   },c.folder===dest.id?'on':'')
  }
  if(!cards.some(f=>f.dir))el('small',box,'Создайте папку рядом с кнопкой сортировки.')
 }
 function remove(c){
  dialog('Удалить «'+c.name+'»?');
  el('div',box,c.dir?'Проекты вернутся в общий список.':'Проект и его резервные копии будут удалены из этого браузера.');
  btn(box,'Удалить',async()=>{
   await modify(({list,put,drop})=>{
    get(list,c.id);
    for(const row of list.values()){
     if(row.folder===c.id)put({...row,folder:null});
     if(row.backup===c.id)drop(row.id)
    }
    drop(c.id)
   });modal.close()
  },'libDanger');
  btn(box,'Отмена',()=>modal.close(),'plain')
 }
 function menu(c){
  dialog(c.name);
  if(c.dir)choice('pen','Изменить папку',()=>editFolder(c));
  else{
   choice('copy','Дублировать проект',()=>editProject(c,true));
   choice('pen','Переименовать',()=>editProject(c));
   choice('folder','Переместить в папку',()=>move(c))
  }
  if(c.art)choice('save','Скачать обложку',()=>{modal.close();downloadCover(c)});
  choice('delete','Удалить',()=>remove(c),'libDanger')
 }
 function downloadCover(c){download(c.art,c.name+'.'+c.art.type.split('/').pop().replace('jpeg','jpg'))}

 function settings(){
  dialog('Общие настройки');
  el('b',box,'Артист по умолчанию');
  const field=el('input',box);field.maxLength=80;field.placeholder='Имя для новых проектов';field.value=artist;
  el('b',box,'Задержка записи');offsetControls(box)();
  const usage=el('small',box,'Проекты хранятся в этом браузере.');
  navigator.storage?.estimate?.().then(v=>{usage.textContent='Данные сайта занимают '+size(v.usage)+' из '+size(v.quota)}).catch(()=>{});
  btn(box,'Сохранить',()=>{artist=field.value.trim();localStorage.slapArtist=artist;modal.close()},'primary')
 }
 function projectInfo(done){
  let art=active.art,loading=false;
  const area=form('Сведения о проекте',s.name,'Название проекта',async name=>{
   if(loading)throw Error('Дождитесь загрузки обложки');
   if(fields.get('year').value&&!/^\d{4}$/.test(fields.get('year').value))throw Error('Введите год из четырёх цифр');
   const cover=art?'art-'+await hash(await art.arrayBuffer())+'.'+art.type.slice(6).replace('jpeg','jpg'):'';
   s.name=name;s.tags={...s.tags,cover};for(const [k,v] of fields)s.tags[k]=v.value.trim();
   active.art=art;
   for(const state of [...undo,...redo])state.tags={...s.tags};
   changed();refresh();await flush();if(typeof done==='function')modal.addEventListener('close',done,{once:true})
  });
  const fields=new Map();
  for(const [key,label] of [['title','Название песни'],['artist','Артист'],['feat','Приглашённый артист'],['album','Альбом'],['year','Год']]){
   const field=el('input',area);field.placeholder=label;field.setAttribute('aria-label',label);
   field.maxLength=key==='year'?4:120;field.value=s.tags?.[key]||'';fields.set(key,field)
  }
  coverEditor(area,art,(file,pending)=>{loading=pending;art=file})
 }
 function encode(art){
  return new Promise((ok,no)=>{
   const reader=new FileReader();reader.onload=()=>ok(reader.result.split(',')[1]);reader.onerror=()=>no(reader.error);reader.readAsDataURL(art)
  })
 }
 async function fileSave(){
  ensureIdle();
  const snapshot=structuredClone({...s,id:active.id,head:Math.round(head),zoom}),owner=files;
  if(active.art)snapshot.coverData=await encode(active.art);
  if(owner!==files)return;
  const data=await job({job:'save',song:snapshot.coverData?{coverData:snapshot.coverData,...snapshot}:snapshot});
  download(new Blob([data]),snapshot.name+'.slap')
 }
 async function backup(auto=false){
  if(!active||busy||importing||recorder||pending||captures.size)return;
  await flush(true);
  if(!active)return;
  const id=active.id;
  await update(({list,put,songs,drop})=>{
   const c=get(list,id),all=[...list.values()].filter(b=>b.backup===id&&b.auto).sort((a,b)=>b.when-a.when);
   if(auto&&all[0]?.changed===c.changed)return;
   const key=uid(),q=songs.get(id);
   q.onsuccess=()=>songs.put(q.result,key);
   put({...c,id:key,backup:id,when:Date.now(),auto});
   if(auto)all.slice(4).forEach(b=>drop(b.id))
  });
  if(!auto)toast('Резервная копия создана')
 }
 async function historyMenu(){
  const all=await read(db.transaction('cards').objectStore('cards').getAll());
  const list=all.filter(c=>c.backup===active.id).sort((a,b)=>b.when-a.when);
  dialog('Резервные копии');el('small',box,'Восстановление создаёт отдельный проект. Последние пять автоматических копий хранятся в этом браузере.');
  for(const b of list){
   const line=el('div',box,'','row');
   action(line,'undo','Восстановить как копию',async()=>{
    modal.close();await flush(true);
    const copy=await update(({list,put,songs})=>{
     const src=get(list,b.id),id=uid(),now=Date.now();
     const c={...src,id,backup:null,folder:active.folder,rev:uid(),name:src.name+' · восстановлен',pin:0,opened:now,created:now,changed:now};
     const q=songs.get(src.id);q.onsuccess=()=>songs.put({...q.result,id,name:c.name,created:now},id);
     put(c);return c
    });
    await open(copy)
   },'space',date(b.when,true)+(b.auto?' · Авто':' · Вручную'));
   action(line,'delete','Удалить копию',async()=>{if(confirm('Удалить эту копию?')){await update(({drop})=>drop(b.id));historyMenu()}},'libDanger')
  }
  if(!list.length)el('div',box,'Пока нет копий')
 }
 function saveMenu(){
  ensureIdle();dialog('Сохранение проекта');
  el('small',box,failed?'Автосохранение недоступно. Скачайте проект файлом.':'Изменения автоматически сохраняются в этом браузере. Для переноса или перед очисткой данных скачайте .slap.');
  choice('save','Сохранить в браузере',async()=>{modal.close();await flush(true);toast('Проект сохранён')},'on');
  choice('export','Скачать проект .slap',()=>{modal.close();return fileSave()});
  choice('pen','Сведения и обложка',projectInfo);
  choice('copy','Создать резервную копию',()=>{modal.close();return backup()});
  choice('undo','Резервные копии',historyMenu)
 }
 const two=n=>String(n).padStart(2,'0');
 function date(ms,time=false){
  const d=new Date(ms);
  return [two(d.getDate()),two(d.getMonth()+1),two(d.getFullYear()%100)].join('.')+(time?'  '+two(d.getHours())+':'+two(d.getMinutes()):'')
 }
 function size(n){
  return n>=1073741824?(n/1073741824).toFixed(2)+' ГБ':n>=1048576?(n/1048576).toFixed(1)+' МБ':Math.ceil(n/1024)+' КБ'
 }
 function wave(node,seed){
  const canvas=el('canvas',node,'','libWave');canvas.dataset.seed=seed;observer.observe(canvas)
 }
 function paint(canvas){
  const w=canvas.clientWidth,h=canvas.clientHeight,scale=Math.min(devicePixelRatio,2);
  if(!w||!h)return;
  canvas.width=w*scale;canvas.height=h*scale;
  const pen=canvas.getContext('2d'),seed=+canvas.dataset.seed;
  pen.scale(scale,scale);
  const gradient=pen.createLinearGradient(0,0,w,h);gradient.addColorStop(0,colors.beat);gradient.addColorStop(1,colors.ac);
  pen.strokeStyle=gradient;
  for(let i=0;i<35;i++){
   const f=i/34;pen.beginPath();pen.globalAlpha=.25+.47*f;
   for(let k=0;k<=152;k++){
    const x=k/152,a=.24+.76*Math.sin(Math.PI*x);
    const amp=(Math.sin(8*x+f*3.1+seed*.6)*.22+Math.cos(14*x-f*2.7)*.13+Math.sin(21*x-f)*.07)*a;
    pen.lineTo(x*w,h*(.5+(f-.5)*.26+amp))
   }
   pen.stroke()
  }
 }
 const observer=new ResizeObserver(entries=>entries.forEach(e=>paint(e.target)));
 function clearGrid(){
  stopListen();observer.disconnect();urls.forEach(u=>URL.revokeObjectURL(u));urls=[]
 }
 function drawCard(parent,c,i){
  const tile=el('article',parent,'','libCard'+(c.pin?' pinned':''));
  const showMenu=()=>menu(c);
  tile.oncontextmenu=e=>{
   e.preventDefault();
   if(!modal.open)showMenu()
  };
  const art=el('div',tile,'','libArt');wave(art,i);
  const hit=btn(tile,'',()=>open(c),'libHit');hit.setAttribute('aria-label','Открыть '+c.name);
  if(c.art){
   const image=el('img',art,'','libCover'+(c.dir?' folderArt':''));
   image.src=URL.createObjectURL(c.art);urls.push(image.src);image.loading='lazy';image.alt='Обложка '+c.name;
   image.draggable=false;image.title='Удерживайте для скачивания';
   let press,held=false;
   image.onpointerdown=e=>{if(e.button)return;held=false;press=setTimeout(()=>{held=true;dialog('Обложка');choice('save','Скачать обложку',()=>{modal.close();downloadCover(c)})},550)};
   image.onpointerleave=image.onpointerup=image.onpointercancel=()=>clearTimeout(press);
   image.oncontextmenu=e=>{
    if(e.pointerType==='touch'||held&&modal.open){e.preventDefault();e.stopPropagation()}
    else clearTimeout(press)
   };
   image.onclick=()=>{if(!held)open(c)}
  }else if(c.dir)icon(el('div',art,'','libFolder'),'folder');
  const actions=el('div',art,'','row libCardTools');
  if(!c.dir){
   const b=action(actions,'play','Послушать '+c.name,()=>listen(c,b,art));b.disabled=!c.len;
   el('span',art,clock(c.len).split('.')[0],'libDuration')
  }else el('span',art,'ПАПКА','libFolderLabel');
  const pin=action(actions,'pin',(c.pin?'Открепить ':'Закрепить ')+c.name,async()=>{
   await modify(({list,put})=>{const row=get(list,c.id);put({...row,pin:row.pin?0:Date.now()})})
  },c.pin?'on':'');pin.setAttribute('aria-pressed',!!c.pin);
  const info=el('div',tile,'','libInfo'),row=el('div',info,'','row');
  el('strong',row,c.name,'space').title=c.name;action(row,'dots','Меню '+c.name,showMenu,'plain libDots');
  const sub=el('div',info,'','row');
  el('span',sub,c.dir?'Проектов  '+c.count+'  ·  '+clock(c.len).split('.')[0]:'Последний вход   '+date(c.opened,true),'space');
  el('span',sub,size(c.bytes));
  const minutes=Math.floor((c.worked||0)/60000);
  el('div',info,c.dir?'Изменено   '+date(c.changed,true):'Создан   '+date(c.created)+'    •    В работе   '+(minutes>=60?Math.floor(minutes/60)+' ч ':'')+minutes%60+' мин')
 }
 function render(){
  const scroll=$('libGrid')?.scrollTop||0;
  clearGrid();home.replaceChildren();
  const top=el('div',home,'','libTop row'),logo=el('div',top,'','libBrand space');
  const mark=$('projects').querySelector('svg').cloneNode(true);
  mark.setAttribute('width',48);mark.setAttribute('height',44);logo.append(mark,'SLAP');
  action(top,'import','Открыть проект .slap',()=>$('session').click(),'on libImport','.slap');
  action(top,'help','Подсказки',()=>$('help').click(),'plain');
  action(top,'settings','Общие настройки',settings,'plain');
  const skin=Object.keys(presets).find(k=>presets[k].every((v,i)=>colors[keys[i]]===v))||'Своя';
  action(top,'palette','Оформление',()=>$('theme').click(),'libSkin',skin);
  const dir=cards.find(c=>c.dir&&c.id===folder);if(!dir)folder=null;
  const bar=el('div',home,'','libBar row');
  if(dir)action(bar,'back','Все проекты',()=>{folder=null;render()});
  el('h1',bar,dir?.name||'Проекты','space');
  if(!dir)action(bar,'newFolder','Новая папка',()=>editFolder());
  action(bar,'sort','Сортировка',sortMenu);
  action(bar,'add','Новый проект',newProject,'primary libCreate','Новый проект');
  if(!db)el('div',home,'Хранилище недоступно. Скачивайте проекты в формате .slap.','libWarning');
  const grid=el('div',home);grid.id='libGrid';
  const all=cards.filter(c=>!c.backup);
  const shown=all.filter(c=>c.dir?!dir:c.folder===folder).map(c=>{
   if(!c.dir)return c;
   const items=all.filter(p=>p.folder===c.id);
   return items.reduce((a,p)=>({...a,changed:Math.max(a.changed,p.changed),bytes:a.bytes+p.bytes,len:a.len+p.len}),{...c,count:items.length,bytes:c.art?.size||0,len:0})
  });
  shown.sort((a,b)=>{
   if(a.pin||b.pin)return a.pin&&b.pin?a.pin-b.pin:a.pin?-1:1;
   const order=sort==='name'?a.name.localeCompare(b.name,'ru',{numeric:true}):a[sort]-b[sort];
   return (asc?1:-1)*order
  });
  shown.forEach((c,i)=>drawCard(grid,c,i));
  if(!shown.length){
   const empty=el('div',grid,'','libEmpty');wave(el('div',empty,'','libHero'),0);
   el('strong',empty,dir?'Папка пуста':'Первый проект');
   el('div',empty,dir?'Создайте проект или переместите его сюда через меню ⋮.':'Создайте проект или перетащите сюда файл .slap');
   const buttons=el('div',empty,'','row');
   action(buttons,'add','Новый проект',newProject,'primary','Новый проект');
   if(!dir)action(buttons,'folder','Открыть файл .slap',()=>$('session').click(),'','Открыть .slap');
  }
  grid.scrollTop=scroll
 }
 async function reload(){
  const result=db?await read(db.transaction('cards').objectStore('cards').getAll()):[];
  if(home.hidden)return;
  cards=result;render()
 }
 $('projects').onclick=show;$('new').onclick=newProject;$('save').onclick=saveMenu;
 modal.addEventListener('close',()=>{if(!home.hidden&&!busy)reload()});
 document.addEventListener('visibilitychange',()=>{
  if(document.hidden){stopListen();accountTime();saveSoon()}
  else if(active)lastWork=Date.now();else if(!busy&&!modal.open)reload()
 });
 window.addEventListener('pagehide',saveSoon);
 const gestures=new Set();
 window.addEventListener('pointerdown',e=>{if(active)gestures.add(e.pointerId)},true);
 for(const type of ['pointerup','pointercancel'])window.addEventListener(type,e=>{
  gestures.delete(e.pointerId);if(active&&dirty)changed()
 },true);
 window.addEventListener('blur',()=>gestures.clear());
 window.addEventListener('wheel',e=>{
  if(active&&e.target.closest?.('[role=slider]'))changed()
 },{passive:true,capture:true});
 setInterval(()=>{if(active&&!document.hidden)accountTime()},30000);
 setInterval(()=>{if(active&&!document.hidden&&!failed)backup(true).catch(()=>toast('Не удалось создать резервную копию'))},600000);
 visible(true);
 connect().then(reload).catch(()=>{db=null;render()});
 async function saveNow(){ensureIdle();await flush(true);toast('Проект сохранён в браузере')}
 return {create,importProject,changed,saveNow,fileSave,projectInfo,get art(){return active?.art},get busy(){return busy}}
})();
