package studio.slap

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.*

@Composable fun Editor(st:Studio) {
    val p=skin
    val song=st.song?:return
    val engine=st.engine
    LaunchedEffect(engine) {
        while(engine!=null && st.engine===engine) withFrameNanos{st.frame()}
    }
    if(st.mixing) { MixerScreen(st);return }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape=maxWidth>maxHeight && maxWidth>=880.dp
        val tiny=maxWidth<595.dp
        val short=maxHeight<500.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(p.panel).height(if(short) 52.dp else 68.dp).padding(horizontal=if(tiny) 4.dp else 14.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Btn("back","К проектам",enabled=!st.closing){st.back()}
                if(landscape) {
                    Sign("logo",p.accent,26)
                    Spacer(Modifier.width(20.dp))
                }
                Row(Modifier.weight(1f).clip(round).clickable(enabled=!st.running){st.panel=Panel.NAME}
                    .padding(vertical=10.dp,horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
                    T(song.name,if(tiny) 17 else 20,p.ink,bold,Modifier.weight(1f,fill=false))
                    if(!tiny) { Spacer(Modifier.width(10.dp)); Sign("edit",p.sub,16) }
                }
                if(landscape) {
                    Btn("import","Импортировать аудио","Импорт",p.accent,p.wash,!st.running){st.pick()}
                    Spacer(Modifier.width(9.dp))
                    Btn("add","Добавить дорожку","Дорожка",p.ink,p.layer,!st.running){st.add()}
                    Spacer(Modifier.width(20.dp))
                }
                Btn("save","Меню проекта и сохранение",color=p.accent,enabled=!st.recording){if(st.running) st.save(true) else st.panel=Panel.FILES}
                Btn("export","Экспорт WAV",if(landscape) "WAV" else "",p.ink,enabled=song.end>0 && !st.running) {
                    st.activity.exporter.launch(song.name.replace('/','_')+".wav")
                }
                if(!tiny) Btn("help","Подсказки",color=p.sub,enabled=!st.recording){st.panel=Panel.HELP}
                Btn("theme","Оформление",color=p.ink,enabled=!st.running){st.themes=true}
            }
            HorizontalDivider(color=p.line)
            if(!landscape && !short) Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Btn("import","Импорт","Импорт",p.accent,p.wash,!st.running){st.pick()}
                Btn("add","Добавить дорожку",if(tiny) "" else "Дорожка",p.ink,p.layer,!st.running){st.add()}
                Spacer(Modifier.weight(1f))
                if(tiny) Btn("help","Подсказки",color=p.sub,enabled=!st.recording){st.panel=Panel.HELP}
                Btn("undo","Отменить",enabled=st.undoable && !st.running){st.undo()}
                Btn("redo","Повторить",enabled=st.redoable && !st.running){st.undo(true)}
            }
            Row(Modifier.fillMaxWidth().height(if(short) 48.dp else 58.dp)
                .padding(horizontal=if(tiny) 4.dp else 14.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment=Alignment.CenterVertically) {
                if(landscape || short) {
                    Btn("undo","Отменить",enabled=st.undoable && !st.running){st.undo()}
                    Btn("redo","Повторить",enabled=st.redoable && !st.running){st.undo(true)}
                    Box(Modifier.padding(horizontal=12.dp).width(1.dp).height(22.dp).background(p.line))
                    if(short && !landscape) {
                        Btn("import","Импорт",color=p.accent,enabled=!st.running){st.pick()}
                        Btn("add","Добавить дорожку",enabled=!st.running){st.add()}
                    }
                }
                val has=song.find(st.selected)!=null && !st.running
                Btn("mix","Микшер","Микшер",p.accent,p.wash,!st.recording && !st.closing,height=42){st.mixing=true}
                Spacer(Modifier.width(6.dp))
                Btn("mic","Вокал","Вокал",p.accent,p.wash,!st.running,height=42) {
                    st.message="";st.panel=Panel.VOCAL
                }
                Spacer(Modifier.width(6.dp))
                Btn("split","Разделить",if(tiny) "" else "Разделить",enabled=has){st.split()}
                Btn("copy","Дублировать",if(tiny) "" else "Дубль",enabled=has){st.duplicate()}
                Btn("edit","Свойства клипа",if(tiny) "" else "Клип",enabled=has){st.panel=Panel.CLIP}
                Btn("delete","Удалить клип",color=if(has) p.rec else p.sub,enabled=has){st.erase()}
                Spacer(Modifier.width(10.dp))
                Btn("","Темп","${song.bpm} BPM",p.sub,p.layer,!st.running,height=40){st.panel=Panel.TEMPO}
                Spacer(Modifier.width(10.dp))
                Btn("wave","Весь проект",if(tiny) "" else "Весь проект",p.sub,enabled=song.end>0 && !st.running){st.fit()}
                if(has) Btn("start","К началу клипа",if(tiny) "" else "К клипу",p.accent){st.locate()}
            }
            HorizontalDivider(color=p.line)
            AndroidView(factory={Timeline(it,st)},modifier=Modifier.fillMaxWidth().weight(1f).clipToBounds().semantics{
                contentDescription="Дорожки и шкала времени"
            },update={
                it.refresh(p,song,st.head,st.scroll,st.zoom,st.selected,st.vertical,st.mode,st.level)
            })
            HorizontalDivider(color=p.line)
            if(!landscape && !short) Row(Modifier.fillMaxWidth().background(p.panel)
                .padding(start=18.dp,end=12.dp).height(65.dp),verticalAlignment=Alignment.CenterVertically) {
                Clock(st,p)
                Spacer(Modifier.weight(1f))
                Sound(st,p,!tiny)
            }
            Row(Modifier.fillMaxWidth().background(p.panel).height(if(short) 62.dp else 88.dp)
                .padding(horizontal=if(tiny) 4.dp else 22.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                if(landscape || short) Box(Modifier.weight(1f)){Clock(st,p)}
                Controls(st,p,tiny||short)
                if(landscape || short) Row(Modifier.weight(1f),horizontalArrangement=Arrangement.End,
                    verticalAlignment=Alignment.CenterVertically) { Sound(st,p,!short) }
            }
        }
    }
}
@Composable private fun Clock(st:Studio,p:Skin) {
    Column {
        T(clock(st.head),23,if(st.recording) p.rec else p.ink,bold,mono=true)
        val label=when {
            st.closing -> "Сохраняем…"
            st.recording -> if(st.capture.automatic) "Запись · автоуровень" else "Запись · +${st.capture.trimDb} дБ"
            st.mode==Mode.PAUSED -> "Пауза · ● продолжить"
            st.running -> "Воспроизведение"
            else -> "48 кГц  /  16 бит"
        }
        T(label,12,if(st.recording) p.rec else p.sub,medium)
    }
}
@Composable private fun Sound(st:Studio,p:Skin,large:Boolean) {
    val song=st.song?:return
    Column(Modifier.width(if(large) 142.dp else 74.dp),horizontalAlignment=Alignment.End) {
        val lane=song.lanes.getOrNull(if(st.recording) st.recordLane else song.armed)
        val label=if(st.recording) st.engine?.take?.micName.orEmpty() else if(lane?.voice==true) lane.name else song.lanes.first{it.voice}.name
        val readout=if(st.level<0.0001f) "−∞ дБ" else dbText(st.level)
        val state=when {
            st.overload && st.recording -> "Перегруз входа"
            st.overload && song.vocals.protect -> "Лимитер"
            st.overload -> "Перегруз"
            st.recording -> "Вход  ·  "+readout
            st.running -> "Микс  ·  "+readout
            else -> label
        }
        if(large || st.running) T(state,12,if(st.overload)p.rec else p.sub)
        Spacer(Modifier.height(6.dp))
        val level=st.level
        Canvas(Modifier.fillMaxWidth().height(9.dp)){
            val n=24
            val v=if(level<0.001f) 0f else (1+20*log10(level)/54f).coerceIn(0f,1f)
            for(i in 0 until n) {
                val c=if(i>=v*n) p.layer else if(i>=22)p.rec else p.accent
                drawRoundRect(c,androidx.compose.ui.geometry.Offset(size.width*i/n,0f),androidx.compose.ui.geometry.Size(size.width/n*.72f,size.height))
            }
        }
    }
    Spacer(Modifier.width(10.dp))
    Btn("mic","Микрофон",color=if(st.recording)p.rec else p.accent,bg=p.wash,enabled=!st.running){st.panel=Panel.INPUT}
}
@Composable private fun Controls(st:Studio,p:Skin,compact:Boolean) {
    val gap=if(compact) 3.dp else 10.dp
    val r=if(compact) 50 else 60
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(gap)) {
        Btn("start","В начало",enabled=!st.recording){st.seek(0);st.scroll=0}
        Btn("stop","Стоп",bg=p.layer,enabled=!st.closing){if(st.running||st.mode==Mode.PAUSED)st.stop() else {st.seek(0);st.scroll=0}}
        Btn(if(st.running)"pause" else "play",if(st.running)"Пауза" else "Играть",color=p.on,bg=p.accent,enabled=!st.closing,height=r,sz=29){
            if(st.running) st.stop(true) else st.play()
        }
        val state=if(st.recording) p.rec else p.rec.copy(alpha=0.13f)
        val bg by animateColorAsState(state,tween(180),label="record")
        Btn(if(st.recording) "stop" else "record",if(st.recording)"Завершить запись" else "Запись",
            color=if(st.recording) p.bg else p.rec,bg=bg,enabled=!st.closing && st.mode!=Mode.PLAY,height=r,sz=30) {
            if(st.recording) st.stop() else st.play(true)
        }
        Btn("end","В конец",enabled=!st.recording) {st.seek(st.song?.end?:0);st.reveal()}
    }
}
