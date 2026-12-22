package studio.slap

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable private fun Option(title:String,detail:String,on:Boolean,enabled:Boolean=true,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clip(round).clickable(enabled=enabled){change(!on)}
        .padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=14.dp)) {
            T(title,15,if(enabled) skin.ink else skin.sub,medium)
            Spacer(Modifier.height(3.dp))
            T(detail,13,skin.sub,lines=3)
        }
        Switch(on,change,enabled=enabled)
    }
}
@Composable private fun RowScope.Choice(label:String,on:Boolean,enabled:Boolean=true,go:()->Unit) {
    val p=skin
    Box(Modifier.weight(1f).height(43.dp).clip(round).background(if(on)p.wash else p.layer)
        .clickable(enabled=enabled,onClick=go),contentAlignment=Alignment.Center) {
        T(label,13,if(on)p.accent else if(enabled)p.ink else p.sub,medium)
    }
}
@Composable private fun DecibelSlider(name:String,db:Int,min:Int,max:Int,value:String,change:(Int)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        T(name,14,skin.ink,medium,Modifier.weight(1f))
        T(value,14,skin.accent,bold,mono=true)
    }
    Slider(db.toFloat().coerceIn(min.toFloat(),max.toFloat()),{change(it.roundToInt())},
        valueRange=min.toFloat()..max.toFloat(),steps=max-min-1)
}
@Composable fun ClipGain(gain:Float,change:(Float)->Unit) {
    val db=if(gain<=0f) -49 else decibels(gain).roundToInt()
    DecibelSlider("Усиление клипа",db,-49,MAX_CLIP_DB,dbText(gain)){
        change(if(it<=-49) 0f else linear(it.toFloat()))
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Choice("−3 дБ",false){change(linear((db-3).coerceAtLeast(-48).toFloat()))}
        Choice("Сброс",db==0){change(1f)}
        Choice("+3 дБ",false){change(linear((db+3).coerceAtMost(MAX_CLIP_DB).toFloat()))}
        Choice("+6 дБ",false){change(linear((db+6).coerceAtMost(MAX_CLIP_DB).toFloat()))}
    }
    Spacer(Modifier.height(18.dp))
}
@Composable fun CapturePanel(st:Studio) {
    val cfg=st.capture
    Option("Автоуровень","Усиливает тихие дубли после записи до +30 дБ. Исходный WAV сохраняется.",cfg.automatic) {
        st.configure(cfg.copy(automatic=it))
    }
    if(!cfg.automatic) {
        Spacer(Modifier.height(6.dp))
        DecibelSlider("Новые дубли",cfg.trimDb,0,MAX_AUTO_DB,"+${cfg.trimDb} дБ") {
            st.configure(cfg.copy(trimDb=it))
        }
    }
    Spacer(Modifier.height(12.dp))
    DecibelSlider("Бит при записи",cfg.backingDb,-18,0,"${cfg.backingDb} дБ") {
        st.configure(cfg.copy(backingDb=it))
    }
    T("Эта настройка влияет только на то, что вы слышите во время записи.",13,skin.sub,lines=3)
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Choice("Системный",!cfg.raw){st.configure(cfg.copy(raw=false))}
        Choice("Без обработки",cfg.raw){st.configure(cfg.copy(raw=true))}
    }
    Spacer(Modifier.height(7.dp))
    T(if(cfg.raw)"SLAP запросит необработанный вход, если его поддерживает устройство." else
        "Стандартный режим микрофона Android. Рекомендуется для тихого сигнала.",13,skin.sub,lines=3)
    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color=skin.line)
    Spacer(Modifier.height(16.dp))
}
@Composable fun VocalPanel(st:Studio,song:Song) {
    val p=skin
    val current=song.lanes.firstOrNull{l->l.voice && l.clips.any{it.id==st.selected}}
    val lane=current?:song.lanes.getOrNull(song.armed)?.takeIf{it.voice}
        ?:song.lanes.firstOrNull{it.voice && it.clips.isNotEmpty()}?:song.lanes.first{it.voice}
    val single=lane.clips.firstOrNull{it.id==st.selected}
    val clips=if(single==null) lane.clips else listOf(single)
    val mix=song.vocals
    val edit=!st.rawPreview && !st.closing
    Row(Modifier.fillMaxWidth().clip(round).background(p.wash).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=6.dp)) {
            T(single?.name?:lane.name,16,p.ink,bold)
            Spacer(Modifier.height(4.dp))
            T(when {
                single!=null -> "Усиление  "+dbText(single.gain)
                clips.isEmpty() -> if(st.capture.automatic)"Автоуровень включён" else "Усиление  +${st.capture.trimDb} дБ"
                else -> "Вся дорожка · ${lane.clips.size} фрагм."
            },13,p.sub,lines=2)
        }
        if(clips.isNotEmpty()) Btn("","Усилить","Усилить",p.on,p.accent,!st.running) {st.boost(clips)}
        else Btn("mic","Вход","Вход",p.on,p.accent,!st.running) {st.panel=Panel.INPUT}
    }
    Spacer(Modifier.height(9.dp))
    T(st.message.ifBlank { if(clips.isEmpty()) "Кнопка «Вход» открывает настройки новых дублей."
        else "SLAP подберёт усиление для тихих фрагментов. Оригиналы останутся без изменений." },
        13,if(st.message.isBlank())p.sub else p.accent,lines=4)
    Spacer(Modifier.height(12.dp))
    HorizontalDivider(color=p.line)
    Option("Компрессор","Сглаживает разницу между тихими и громкими фразами.",mix.compressor,edit) {
        st.commit(song.copy(vocals=mix.copy(compressor=it,protect=true)))
    }
    Option("Фокус на вокале","Плавно приглушает бит до 5 дБ, когда звучит голос.",mix.focus,edit) {
        st.commit(song.copy(vocals=mix.copy(focus=it)))
    }
    Option("Лимитер","Сдерживает пики микса при прослушивании и экспорте.",mix.protect,edit) {
        st.commit(song.copy(vocals=mix.copy(protect=it)))
    }
    Spacer(Modifier.height(10.dp))
    HorizontalDivider(color=p.line)
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Btn(if(st.running)"stop" else "play",if(st.running)"Остановить" else "Прослушать",color=p.on,bg=p.accent,
            enabled=clips.isNotEmpty() && !st.closing) {
            if(st.running) st.stop() else {
                val at=clips.minOf{it.start}
                st.seek(max(0,at-RATE/4));st.play()
            }
        }
        Choice("Оригинал",st.rawPreview,st.running && !st.closing){st.original(true)}
        Choice("Обработка",!st.rawPreview,st.running && !st.closing){st.original(false)}
    }
    Spacer(Modifier.height(8.dp))
    T(if(st.running) clock(st.head)+"   ·   Сравните два варианта" else "Нажмите ▶ для сравнения вокала до и после обработки.",13,p.sub,lines=2)
    Spacer(Modifier.height(13.dp))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
        if(clips.isNotEmpty()) Btn("mic","Микрофон","Микрофон",p.accent,p.wash,!st.running) { st.panel=Panel.INPUT }
        else Spacer(Modifier.weight(1f))
        Btn("","Готово","Готово",p.ink,p.layer) {
            if(st.running) st.stop()
            st.panel=Panel.NONE
        }
    }
}
