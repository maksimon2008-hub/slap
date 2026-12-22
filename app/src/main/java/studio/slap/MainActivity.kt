package studio.slap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.net.Uri
import android.os.*
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity: ComponentActivity() {
    lateinit var studio:Studio
    val projectPicker=registerForActivityResult(OpenDocument()) { it?.let(studio::receiveProject) }
    val projectWriter=registerForActivityResult(CreateDocument(Portable.MIME)) { it?.let(studio::writeProject) }
    val chooser=registerForActivityResult(OpenDocument()) { it?.let(studio::import) }
    val exporter=registerForActivityResult(CreateDocument("audio/wav")) { it?.let(studio::export) }
    val permission=registerForActivityResult(RequestPermission()) { allowed->
        if(allowed) studio.play(true) else studio.tell("Для записи разрешите доступ к микрофону")
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        studio=Studio(this)
        studio.start(state?.getString("project"),if(state==null) incoming(intent) else null)
        setContent { App(studio) }
    }
    private fun incoming(i:android.content.Intent)=runCatching{i.projectUri()}.getOrNull()
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        incoming(intent)?.let(studio::receiveProject)
    }
    override fun onStart() { super.onStart(); studio.resume() }
    override fun onStop() { studio.suspendWork(); super.onStop() }
    override fun onDestroy() {
        studio.dispose()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState:Bundle) {
        studio.song?.let { outState.putString("project",it.id) }
        super.onSaveInstanceState(outState)
    }
}
enum class Panel { NONE, NEW, NAME, REMOVE, CLIP, LANE, TEMPO, INPUT, VOCAL, HELP, FILES, IMPORT_PROJECT, BACKUPS, HISTORY, VERSION, DELETE_COPY, REPLACE }
enum class Mode { IDLE, PLAY, RECORD, PAUSED }

@Stable
class Studio(val activity:MainActivity) {
    private val prefs=activity.getSharedPreferences("ui",Context.MODE_PRIVATE)
    private val library=Library(File(activity.filesDir,"sessions"))
    private val io=Executors.newSingleThreadExecutor()
    private val main=Handler(Looper.getMainLooper())
    private val audio=activity.getSystemService(AudioManager::class.java)
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setOnAudioFocusChangeListener { if(it<0) stop() }.build()
    var theme by mutableIntStateOf(prefs.getInt("palette",0).coerceIn(0,4))
    var themes by mutableStateOf(false)
    var panel by mutableStateOf(Panel.NONE)
    var projects by mutableStateOf(listOf<Song>())
    var pending by mutableStateOf<Song?>(null)
    var busy by mutableStateOf<String?>(null)
    var song by mutableStateOf<Song?>(null)
    var mixing by mutableStateOf(false)
    var selected by mutableStateOf<String?>(null)
    var mode by mutableStateOf(Mode.IDLE)
    var closing by mutableStateOf(false)
    var head by mutableIntStateOf(0)
    var zoom by mutableFloatStateOf(88f)
    var scroll by mutableIntStateOf(0)
    var vertical by mutableFloatStateOf(0f)
    var canvasDp by mutableFloatStateOf(600f)
    var follow=true
    var level by mutableFloatStateOf(0f)
    var device by mutableStateOf<AudioDeviceInfo?>(null)
    var monitor by mutableStateOf(false)
    var capture by mutableStateOf(CaptureSettings(
        prefs.getBoolean("autoVoice",true),prefs.getInt("voiceTrim",12),
        prefs.getInt("recordBed",-6),prefs.getBoolean("rawAudio",false)))
        private set
    var overload by mutableStateOf(false)
    var rawPreview by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    fun configure(value:CaptureSettings) {
        capture=value
        prefs.edit().putBoolean("autoVoice",value.automatic).putInt("voiceTrim",value.trimDb)
            .putInt("recordBed",value.backingDb).putBoolean("rawAudio",value.raw).apply()
    }
    fun original(enabled:Boolean) {
        val s=song?:return
        val e=engine?:return
        if(recording) return
        rawPreview=enabled
        e.song=if(enabled) s.copy(vocals=VocalMix(protect=true),console=s.console.map{it.copy(bypass=true)},lanes=s.lanes.map { l->
            if(!l.voice) l else l.copy(clips=l.clips.map{ it.copy(gain=1f) })
        }) else s
    }
    fun boost(clips:List<Clip>) {
        if(running || clips.isEmpty()) return
        val map=assets
        task("Измеряем громкость",{
            clips.associate { c-> c.id to analyseVoice(map.getValue(c.file),c) }
        }) { advice ->
            val current=song?:return@task
            var count=0
            val change=current.copy(lanes=current.lanes.map{l->
                if(!l.voice) l else l.copy(clips=l.clips.map{c->
                    val info=advice[c.id]
                    if(info!=null && info.suggested>c.gain && !info.weak) {
                        count++
                        c.copy(gain=info.suggested)
                    } else c
                })
            })
            if(count>0) commit(change.copy(vocals=current.vocals.copy(protect=true)))
            message=when {
                advice.values.all{it.weak} -> "Вход почти без сигнала. Проверьте микрофон или задайте усиление вручную."
                count==0 -> "Громкость уже достаточная. Для ручной настройки откройте клип."
                clips.size==1 -> "Применено усиление "+dbText(advice.getValue(clips.first().id).suggested)
                else -> "Усилено фрагментов · $count из ${clips.size}"
            }
        }
    }
    var assets=mapOf<String,Source>()
    var engine by mutableStateOf<Transport?>(null)
    var recordLane by mutableIntStateOf(1)
    var recordStart by mutableIntStateOf(0)
    var lastSave by mutableLongStateOf(0L)
    val recording get()= mode==Mode.RECORD
    val running get()= engine!=null
    private var mark=0L
    private var active=false
    private var pauseRequested=false
    private var leave=false
    private val past=mutableStateListOf<Song>()
    private val future=mutableStateListOf<Song>()
    val undoable get()=past.isNotEmpty()
    val redoable get()=future.isNotEmpty()
    private val autosave=object:Runnable {
        override fun run() { if(active) { save(); main.postDelayed(this,20000L) } }
    }
    fun choose(i:Int) { theme=i; prefs.edit().putInt("palette",i).apply() }
    fun tell(s:String) { Toast.makeText(activity,s,Toast.LENGTH_LONG).show() }
    fun inputs() = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).filter{
        it.type in listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC,AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_LINE_ANALOG)
    }
    fun canMonitor()=audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_DEVICE,AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_LINE_ANALOG) || (Build.VERSION.SDK_INT>=31 && it.type==AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
    private val devices=object:AudioDeviceCallback(){
        override fun onAudioDevicesRemoved(removed:Array<out AudioDeviceInfo>) {
            if(removed.any{it.isSink}) {
                monitor=false
                engine?.take?.listen=false
            }
            if(removed.any{it.id==device?.id}) device=null
        }
    }
    fun resume() { audio.registerAudioDeviceCallback(devices,main);active=true; mark=SystemClock.elapsedRealtime(); main.removeCallbacks(autosave); main.postDelayed(autosave,20000);scheduleCopies() }
    fun suspendWork() { audio.unregisterAudioDeviceCallback(devices); stop(); save(); active=false; main.removeCallbacks(autosave);main.removeCallbacks(reminder) }
    private var disposed=false
    fun dispose() {
        disposed=true
        if(engine==null && busy==null) io.shutdown()
    }
    fun frame() {
        val e=engine?:return
        if(!closing) head=e.position
        level=e.take?.meter?:e.meter
        val stamp=e.take?.clippedAt?:0L
        overload=if(stamp>0L) System.nanoTime()-stamp<1_500_000_000L else !recording && level>1f
        if(follow) reveal()
    }
    fun reveal() {
        val width=(canvasDp*RATE/zoom).roundToInt()
        if(head<scroll || head>scroll+width*0.89f) scroll=max(0,head-(width*0.2f).toInt())
    }
    fun fit() {
        val duration=song?.end?:return
        if(duration<=0) return
        zoom=(canvasDp*0.95f*RATE/duration).coerceIn(0.08f,1500f)
        scroll=0;follow=false
        save()
    }
    fun locate() {
        val c=song?.find(selected)?:return
        seek(c.start)
        scroll=max(0,head-(canvasDp*.12f*RATE/zoom).toInt())
    }
    fun seek(frame:Int) {
        if(recording || closing) return
        val s=song?:return
        head=frame.coerceIn(0,min(LIMIT-1,s.end+600*RATE))
        engine?.seek(head)
        follow=true
    }
    fun save(show:Boolean=false) {
        if(swapping) return
        val s=song?:return
        val now=SystemClock.elapsedRealtime()
        val delta=if(active && mark!=0L) now-mark else 0
        mark=now
        val snap=s.copy(head=head,zoom=zoom,scroll=scroll,worked=s.worked+delta)
        song=snap
        io.execute {
            runCatching { library.save(snap) }.onSuccess {
                main.post { lastSave=SystemClock.elapsedRealtime(); if(show) tell("Проект сохранён") }
            }.onFailure { main.post { tell("Не удалось сохранить проект. Проверьте свободное место") } }
        }
    }
    private fun <T> task(label:String,work:()->T,ok:(T)->Unit) {
        if(busy!=null) return
        busy=label
        io.execute {
            val result=runCatching { work() }
            main.post {
                busy=null
                swapping=false
                result.onSuccess(ok).onFailure {
                    android.util.Log.e("SLAP",label,it)
                    tell(when {
                        it is ProjectError -> it.message?:"Проверьте файл"
                        it is SecurityException -> "Нет доступа. Сохраните файл в Загрузки и откройте через SLAP"
                        it.message?.contains("ENOSPC")==true -> "Не хватает места на устройстве"
                        it is java.io.IOException -> "Не удалось прочитать или записать файл. Проверьте доступ и место"
                        else -> "Ошибка · "+(it.message?:"Проверьте файл и свободное место").take(110)
                    })
                }
                if(disposed && busy==null && !running) io.shutdown()
            }
        }
    }
    private val history=History(File(activity.filesDir,"history"),library)
    var autoCopies by mutableStateOf(prefs.getBoolean("backupOn",true))
        private set
    var interval by mutableIntStateOf(prefs.getInt("backupMinutes",10))
        private set
    var keep by mutableIntStateOf(prefs.getInt("backupLimit",0))
        private set
    var revisions by mutableStateOf(emptyList<Revision>())
    var choice by mutableStateOf<Revision?>(null)
    private var copying=false
    private var swapping=false
    private val reminder=object:Runnable {
        override fun run() {
            val current=song
            if(!active || !autoCopies || current==null) return
            if(recording || closing || copying || busy!=null || swapping) {
                main.postDelayed(this,15000L)
                return
            }
            val snap=current.copy(head=head,zoom=zoom,scroll=scroll)
            val limit=keep
            copying=true
            io.execute {
                val result=runCatching {
                    if(prefs.getBoolean("backupOn",true)) history.snapshot(snap,Reason.AUTO,limit)
                    else false
                }
                main.post {
                    copying=false
                    if(!disposed) {
                        result.onFailure{tell("Автокопия не создана. "+(if(it is ProjectError)it.message else "Проверьте свободное место"))}
                        if(result.getOrNull()==true && panel in listOf(Panel.HISTORY,Panel.BACKUPS)) refreshHistory()
                    }
                }
            }
            scheduleCopies()
        }
    }
    private fun scheduleCopies() {
        main.removeCallbacks(reminder)
        if(active && song!=null && autoCopies && !disposed) main.postDelayed(reminder,interval*60000L)
    }
    fun settings(enabled:Boolean=autoCopies,minutes:Int=interval,count:Int=keep) {
        autoCopies=enabled;interval=minutes;keep=count
        prefs.edit().putBoolean("backupOn",enabled).putInt("backupMinutes",minutes)
            .putInt("backupLimit",count).apply()
        scheduleCopies()
    }
    fun refreshHistory(target:Panel=panel) {
        val owner=song?.id
        task("Загружаем историю",{history.list(owner)}) {
            revisions=it;panel=target
        }
    }
    fun manual() {
        if(running) return
        save()
        val s=song?:return
        task("Сохраняем резервную копию",{
            history.snapshot(s,Reason.MANUAL)
            history.list(s.id)
        }) { revisions=it;panel=Panel.HISTORY;tell("Копия создана") }
    }
    fun forgetCopy() {
        val row=choice?:return
        val owner=song?.id
        task("Удаляем копию",{history.remove(row);history.list(owner)}) {
            revisions=it;choice=null;panel=Panel.HISTORY
        }
    }
    fun restoreCopy(separate:Boolean) {
        val row=choice?:return
        if(running || busy!=null) return
        save()
        val current=song
        panel=Panel.NONE
        swapping=true
        task("Восстанавливаем дорожки",{
            if(separate || current==null) history.copy(row,files.work)
            else history.restore(current,row,files.work)
        }) { restored->
            choice=null
            song=null;assets=emptyMap();selected=null;mixing=false
            projects=listOf(restored)+projects.filterNot{it.id==restored.id}
            open(restored)
        }
    }
    private val files=ProjectFiles(activity)
    var staged by mutableStateOf<Staged?>(null)
        private set
    fun start(id:String?,uri:Uri?) {
        task("Открываем библиотеку",{files.clean();history.clean();library.list()}) { all->
            projects=all
            if(uri!=null) receiveProject(uri) else all.find{it.id==id}?.let{open(it)}
        }
    }
    fun dismissImport() {
        val old=staged
        staged=null
        if(old!=null) io.execute { old.dir.deleteRecursively() }
    }
    fun receiveProject(uri:Uri) {
        if(busy!=null || running || closing || panel!=Panel.NONE) {
            tell("Завершите текущее действие и откройте .slap ещё раз")
            return
        }
        save()
        task("Проверяем .slap",{files.read(uri)}) {
            staged=it
            panel=Panel.IMPORT_PROJECT
        }
    }
    fun acceptProject() {
        val ready=staged?:return
        staged=null
        panel=Panel.NONE
        save()
        task("Добавляем проект",{library.install(ready)}) {
            projects=listOf(it)+projects
            themes=false;mixing=false
            open(it)
        }
    }
    fun writeProject(uri:Uri) {
        save()
        val s=song?:return
        task("Сохраняем .slap",{files.export(s,library.dir(s),uri)}) {tell("Проект .slap сохранён")}
    }
    fun sendProject() {
        save()
        val s=song?:return
        task("Упаковываем проект",{files.share(s,library.dir(s))}) { intent->
            runCatching { activity.startActivity(intent) }.onFailure { tell("Нет приложения для отправки") }
        }
    }
    fun reload(id:String?=null) {
        task("Открываем библиотеку",{library.list()}) { all->
            projects=all
            all.find{it.id==id}?.let{open(it)}
        }
    }
    fun remove() {
        val s=pending?:return
        task("Удаляем проект",{library.delete(s);library.list()}) { projects=it }
        pending=null
    }
    fun open(s:Song) {
        task("Готовим дорожки",{
            val d=library.dir(s)
            s.lanes.flatMap{it.clips}.map{it.file}.distinct().associateWith{Source(File(d,it))}
        }) {
            assets=it
            past.clear();future.clear()
            head=s.head; scroll=s.scroll; zoom=s.zoom; vertical=0f
            mark=SystemClock.elapsedRealtime(); mode=Mode.IDLE; selected=null; follow=true
            song=s.copy(opened=System.currentTimeMillis())
            scheduleCopies()
            save()
        }
    }
    fun back() {
        when {
            busy!=null -> return
            panel==Panel.IMPORT_PROJECT -> {dismissImport();panel=Panel.NONE}
            panel!=Panel.NONE -> panel=Panel.NONE
            themes -> themes=false
            mixing -> {mixing=false;save()}
            running -> {leave=true; stop()}
            song!=null -> {
                save(); song=null; scheduleCopies(); assets=emptyMap(); mode=Mode.IDLE; selected=null
                past.clear(); future.clear()
                reload()
            }
            else -> activity.finish()
        }
    }
    fun commit(next:Song, initial:Song?=song) {
        if(initial==null || next==initial || closing || recording) return
        past.add(initial)
        if(past.size>50) past.removeAt(0)
        future.clear()
        update(next); save()
    }
    fun update(next:Song) { song=next; engine?.song=next }
    fun undo(redo:Boolean=false) {
        if(running) return
        val from=if(redo) future else past
        val to=if(redo) past else future
        val s=song?:return
        if(from.isEmpty()) return
        to.add(s)
        val change=from.removeAt(from.lastIndex)
        song=change.copy(worked=s.worked,opened=s.opened)
        if(!mixing || change.find(selected)==null)selected=null;save()
    }
    fun arm(i:Int) { val s=song?:return; if(!recording) { song=s.copy(armed=i); selected=null } }
    fun add() {
        val s=song?:return
        if(running) return
        val count=s.lanes.count{it.voice}+1
        val n=Lane("Вокал "+count.toString().padStart(2,'0'),true)
        commit(s.copy(lanes=s.lanes+n,armed=s.lanes.size)); selected=null
        vertical=Float.MAX_VALUE
    }
    fun pick() {
        if(!running) { save(); activity.chooser.launch(arrayOf("audio/*","application/ogg")) }
    }
    fun import(uri:Uri) {
        val s=song?:return
        task("Импортируем аудио",{ Decoder(activity.contentResolver).import(uri,library.dir(s)) }) { (c,source)->
            val old=song?:return@task
            val i=old.lanes.indexOfFirst{!it.voice && it.clips.isEmpty()}
            val frame=if(i==0 && old.end==0) 0 else min(head,LIMIT-c.length)
            val clip=c.copy(start=frame)
            assets=assets+(c.file to source)
            val new=if(i>=0) old.lane(i){it.copy(clips=listOf(clip))} else
                old.copy(lanes=old.lanes+Lane("Аудио "+(old.lanes.count{!it.voice}+1),false,listOf(clip)))
            if(old.end==0) zoom=(canvasDp*RATE/c.length*1.6f).coerceIn(7f,92f)
            if(i<0) vertical=Float.MAX_VALUE
            commit(new)
            selected=clip.id
            seek(frame); reveal(); save()
        }
    }
    fun export(uri:Uri) {
        val s=song?:return
        val pool=assets
        task("Сводим WAV · 48 кГц",{
            val out=activity.contentResolver.openOutputStream(uri,"wt")?:error("Файл недоступен")
            out.buffered(131072).use { Mixer(pool).export(s,it) }
        }) { tell("Стереомикс сохранён") }
    }
    fun split() {
        val s=song?:return
        val clip=s.find(selected)?:return
        val parts=clip.split(head)
        if(parts.size<2) { tell("Переместите курсор внутрь клипа"); return }
        commit(s.copy(lanes=s.lanes.map{l->l.copy(clips=l.clips.flatMap{if(it.id==clip.id) parts else listOf(it)})}))
        selected=parts.last().id
    }
    fun duplicate() {
        val s=song?:return
        val c=s.find(selected)?:return
        if(c.end+c.length>LIMIT) { tell("Достигнут предел проекта"); return }
        val copy=c.copy(start=c.end,id=uid())
        commit(s.copy(lanes=s.lanes.map{if(c in it.clips) it.copy(clips=it.clips+copy) else it}))
        selected=copy.id; seek(copy.start); reveal()
    }
    fun erase() {
        val s=song?:return
        commit(s.copy(lanes=s.lanes.map{it.copy(clips=it.clips.filterNot{it.id==selected})}));selected=null
    }
    fun play(record:Boolean=false) {
        val s=song?:return
        if(running || closing || busy!=null) return
        if(record && activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            activity.permission.launch(Manifest.permission.RECORD_AUDIO);return
        }
        if(!record && s.end==0) { tell("Импортируйте бит или запишите вокал"); return }
        if(!record && head>=s.end) head=0
        if(head>=LIMIT-MIN_CLIP) {tell("Достигнут предел проекта");return}
        if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {tell("Звук занят другим приложением");return}
        follow=true;reveal()
        recordStart=head
        recordLane=if(s.lanes[s.armed].voice) s.armed else s.lanes.indexOfFirst{it.voice}
        if(monitor && !canMonitor()) monitor=false
        val rec=if(record) Take(File(library.dir(s),uid()+".wav"),device,monitor,capture) else null
        rawPreview=false;overload=false
        mode=if(record) Mode.RECORD else Mode.PLAY
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pauseRequested=false
        val e=Transport(s,assets,head,rec) { result -> main.post { finished(result) } }
        engine=e
        e.run()
    }
    fun stop(pause:Boolean=false) {
        if(engine==null) { mode=Mode.IDLE;return }
        if(closing) return
        closing=true
        pauseRequested=pause && recording
        engine?.stop()
    }
    private fun finished(r:Finished) {
        val rec=engine?.take
        audio.abandonAudioFocusRequest(focus)
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        engine=null;closing=false; level=0f;rawPreview=false;overload=false
        mode=if(pauseRequested) Mode.PAUSED else Mode.IDLE
        head=r.position.coerceIn(0,LIMIT-1)
        if(follow && rec!=null) {
            val width=(canvasDp*RATE/zoom).toInt()
            if(head<scroll+width*0.32f || head>scroll+width*0.96f) scroll=max(0,head-(width*.76f).toInt())
        }
        val s=song?:return
        r.recording?.let{(raw,src)->
            val num=s.lanes.filter{it.voice}.flatMap{it.clips}.map{it.file}.distinct().size+1
            val clip=raw.copy(name="Дубль "+num.toString().padStart(2,'0'))
            assets=assets+(clip.file to src)
            val new=s.lane(recordLane){it.copy(clips=it.clips+clip)}.copy(armed=recordLane)
            selected=clip.id
            commit(new.copy(vocals=s.vocals.copy(protect=true)))
            val info=rec?.reading
            val note=when {
                info?.overload==true -> "Перегруз входа. Отодвиньтесь от микрофона."
                info?.weak==true -> "Очень слабый сигнал. Проверьте выбранный микрофон."
                clip.gain>1.01f -> "Вокал  "+dbText(clip.gain)
                else -> ""
            }
            val sync=if(rec?.synced==false) "Нет точных меток времени, проверьте синхронность." else ""
            val caution=if(r.underruns>1) "Возможны пропуски воспроизведения." else sync
            if(r.error==null && (note.isNotEmpty() || caution.isNotEmpty()))
                tell(listOf(note,caution).filter{it.isNotBlank()}.joinToString("\n"))
        }
        if(r.error!=null) {
            android.util.Log.e("SLAP","Transport",r.error)
            tell("Звук · "+(r.error.message?:"проверьте аудиоустройство").take(90))
        } else if(r.underruns>1 && r.recording==null) tell("Были пропуски воспроизведения. Проверьте дубль")
        save()
        if(disposed) io.shutdown() else if(leave) {leave=false;back()}
    }
}
