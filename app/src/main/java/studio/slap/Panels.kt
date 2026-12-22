package studio.slap

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlin.math.*

@Composable private fun Labelled(label:String,value:String,progress:Float,max:Float=2f,set:(Float)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        T(label,14,skin.ink,medium,Modifier.weight(1f))
        T(value,13,skin.accent,medium,mono=true)
    }
    Slider(value=progress.coerceIn(0f,max),onValueChange=set,valueRange=0f..max)
}
@Composable private fun Note(text:String) { T(text,14,skin.sub,lines=10); Spacer(Modifier.height(14.dp)) }
@Composable private fun Action(label:String,ready:Boolean=true,danger:Boolean=false,go:()->Unit) {
    val p=skin
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.End){
        Btn("",label,label,if(danger) p.bg else p.on,if(danger) p.rec else p.accent,ready,height=49,onClick=go)
    }
}
@Composable fun Panels(st:Studio) {
    val p=skin; val panel=st.panel
    val song=st.song
    val clip=song?.find(st.selected)
    val lane=song?.lanes?.getOrNull(song.armed)
    fun close(){
        if(panel==Panel.IMPORT_PROJECT) st.dismissImport()
        if(panel==Panel.VOCAL && st.running) st.stop()
        st.panel=Panel.NONE
    }
    val title=when(panel) {
        Panel.FILES -> if(song==null) "Файлы SLAP" else "Проект"
        Panel.IMPORT_PROJECT -> "Открыть проект?"
        Panel.NEW -> "Новый проект"
        Panel.NAME -> "Название проекта"
        Panel.REMOVE -> "Удалить проект?"
        Panel.CLIP -> "Настройки клипа"
        Panel.LANE -> "Дорожка"
        Panel.INPUT -> "Микрофон"
        Panel.VOCAL -> "Вокал"
        Panel.TEMPO -> "Темп проекта"
        Panel.HELP -> "Как работать в SLAP"
        else -> ""
    }
    Dialog(onDismissRequest={close()}) {
        Column(Modifier.widthIn(max=460.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(p.panel).border(1.dp,p.line,RoundedCornerShape(24.dp)).padding(horizontal=22.dp,vertical=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                T(title,21,p.ink,bold,Modifier.weight(1f))
                Btn("close","Закрыть",color=p.sub){close()}
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=10.dp)) {
                when(panel) {
                    Panel.FILES -> {
                        if(song!=null) {
                            T(song.name,18,p.ink,bold)
                            Btn("save","Сохранить","Сохранить на устройстве",p.ink){close();st.save(true)}
                            HorizontalDivider(color=p.line)
                            Spacer(Modifier.height(12.dp))
                            Note("В .slap войдут целые исходники, включая звук за границами обрезки, дорожки и эффекты.")
                            Btn("export","Экспорт проекта","Сохранить как .slap",p.on,p.accent){
                                close();st.save();st.activity.projectWriter.launch(projectName(song.name))
                            }
                            Btn("export","Поделиться проектом","Поделиться проектом",p.accent){close();st.sendProject()}
                        } else {
                            Note("Откройте проект из Загрузок или файла, который вам прислали. Все дорожки и эффекты останутся доступны для редактирования.")
                        }
                        Btn("import","Открыть .slap","Открыть .slap",p.accent,p.wash) {
                            close();st.save();st.activity.projectPicker.launch(arrayOf("*/*"))
                        }
                    }
                    Panel.IMPORT_PROJECT -> st.staged?.song?.let { incoming->
                        T(incoming.name,19,p.ink,bold,lines=2)
                        Spacer(Modifier.height(10.dp))
                        Note("${incoming.bpm} BPM  ·  ${incoming.lanes.size} дор.  ·  ${clock(incoming.end)}")
                        if(st.projects.any{it.id==incoming.id || it.name==incoming.name})
                            Note("Похожий проект уже есть. Создадим отдельную копию.")
                        else Note("Проект будет добавлен в библиотеку. Существующие записи останутся на месте.")
                        Action("Добавить и открыть"){st.acceptProject()}
                    }
                    Panel.NEW,Panel.NAME,Panel.TEMPO -> {
                        val bpm=panel==Panel.TEMPO
                        val new=panel==Panel.NEW
                        var value by remember{mutableStateOf(if(new) "" else if(bpm) song!!.bpm.toString() else song!!.name)}
                        val auto="Проект "+(st.projects.size+1).toString().padStart(2,'0')
                        OutlinedTextField(value,{ s->value=if(bpm)s.filter{it.isDigit()}.take(3) else s.take(64)},
                            Modifier.fillMaxWidth(),singleLine=true,shape=round,placeholder={T(auto,color=p.sub)},
                            label={T(if(bpm) "BPM" else "Название",13,p.sub)},
                            keyboardOptions=KeyboardOptions(keyboardType=if(bpm) KeyboardType.Number else KeyboardType.Text))
                        Spacer(Modifier.height(15.dp))
                        if(new) Note("В проекте будут две дорожки для бита и вокала. Изменения сохраняются на устройстве.")
                        if(bpm) Note("Сетка 4/4 · от 30 до 300 BPM. Скорость аудио останется прежней.")
                        Action(if(new)"Создать" else "Применить",if(bpm)(value.toIntOrNull()?:0) in 30..300 else new || value.isNotBlank()) {
                            close()
                            if(new) st.open(Song(value.trim().ifEmpty{auto},vocals=VocalMix.studio))
                            else if(bpm) st.commit(song!!.copy(bpm=value.toInt()))
                            else st.commit(song!!.copy(name=value.trim()))
                        }
                    }
                    Panel.REMOVE -> {
                        Note("«${st.pending?.name}» и все его локальные записи будут удалены без возможности восстановления. Исходный файл в памяти устройства останется.")
                        Action("Удалить",danger=true) { close();st.remove() }
                    }
                    Panel.CLIP -> if(clip!=null) {
                        var gain by remember{mutableFloatStateOf(clip.gain)}
                        var a by remember{mutableIntStateOf(clip.attack)}
                        var b by remember{mutableIntStateOf(clip.release)}
                        var start by remember{mutableIntStateOf(clip.start)}
                        Note(clip.name+"   ·   "+clock(clip.length))
                        var bus by remember{mutableIntStateOf(song.routeOf(clip.id)?:2)}
                        BusChooser(song,bus){bus=it}
                        ClipGain(gain){gain=it}
                        val cap=clip.length.toFloat()
                        Labelled("Плавное начало","${a/48} мс",a.toFloat(),cap){a=it.toInt()}
                        Labelled("Плавный конец","${b/48} мс",b.toFloat(),cap){b=it.toInt()}
                        T("Положение  ·  "+clock(start),14,p.ink,medium)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            for(ms in listOf(-10,-1,1,10)) {
                                Btn("","Сдвиг $ms мс",if(ms>0) "+$ms" else ms.toString(),p.ink,p.layer,height=42){
                                    start=(start+ms*48).coerceIn(0,LIMIT-clip.length)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp));Note("Шаг сдвига в миллисекундах")
                        Action("Применить") {
                            close()
                            val next=song.clip(clip.id){it.copy(gain=gain,attack=a,release=b,start=start,bus=bus)}
                            st.commit(if(gain>clip.gain) next.copy(vocals=next.vocals.copy(protect=true)) else next)
                        }
                    }
                    Panel.LANE -> if(lane!=null) {
                        var name by remember{mutableStateOf(lane.name)}
                        var volume by remember{mutableFloatStateOf(lane.volume)}
                        OutlinedTextField(name,{name=it.take(32)},Modifier.fillMaxWidth(),singleLine=true,shape=round,label={T("Название",13,p.sub)})
                        Spacer(Modifier.height(18.dp))
                        Labelled("Громкость","${(volume*100).roundToInt()} %",volume){volume=it}
                        if(lane.voice) Note("Кнопка записи добавит новый дубль на эту дорожку. Пересекающиеся фрагменты звучат вместе.")
                        Action("Применить",name.isNotBlank()){
                            close()
                            st.commit(song.lane(song.armed){it.copy(name=name.trim(),volume=volume)})
                        }
                        if(lane.voice && song.lanes.count{it.voice}>1 || !lane.voice && song.lanes.count{!it.voice}>1) {
                            Action("Убрать дорожку",danger=true){
                                close()
                                val list=song.lanes-lane
                                st.commit(song.copy(lanes=list,armed=list.indexOfFirst{it.voice}))
                                st.selected=null
                            }
                        }
                    }
                    Panel.VOCAL -> if(song!=null) VocalPanel(st,song)
                    Panel.INPUT -> {
                        CapturePanel(st)
                        T("Источник звука",15,p.ink,bold)
                        Spacer(Modifier.height(6.dp))
                        val devices=remember{st.inputs().distinctBy{it.id}}
                        val routes=listOf(null)+devices
                        for(d in routes) {
                            val chosen=d?.id==st.device?.id
                            val text=if(d==null) "Как в системе" else when(d.type) {
                                android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Встроенный микрофон"
                                else -> d.productName.toString()
                            }
                            Row(Modifier.fillMaxWidth().height(51.dp).clip(round)
                                .background(if(chosen)p.wash else p.panel).clickable{st.device=d;st.monitor=false}.padding(horizontal=14.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                T(text,15,if(chosen)p.accent else p.ink,medium,Modifier.weight(1f))
                                if(chosen) Sign("check",p.accent)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            T("Слышать свой голос",15,p.ink,medium,Modifier.weight(1f))
                            Switch(st.monitor,{
                                if(!it || st.canMonitor()) st.monitor=it
                                else st.tell("Сначала подключите наушники")
                            })
                        }
                        Note("Включайте мониторинг только в наушниках на малой громкости. Задержка зависит от устройства.")
                        Action("Готово"){close()}
                    }
                    Panel.HELP -> {
                        val tips=listOf(
                            "01   Импорт" to "Выберите бит в памяти устройства. Первый бит встанет в начало проекта. Следующие файлы добавляются на отдельные дорожки у курсора.",
                            "02   Запись" to "Выберите вокальную дорожку и коснитесь линейки. Наденьте наушники, нажмите красную кнопку. Значок микрофона открывает выбор входа.",
                            "Вокал и громкость" to "Новые дубли усиливаются после остановки. Чтобы поднять громкость старого дубля, выделите его и нажмите «Вокал» → «Усилить». Для всей дорожки коснитесь её заголовка один раз. Двойное касание клипа открывает ручное усиление.",
                            "03   Дубли" to "Пауза сохранит фрагмент. Нажмите запись ещё раз для продолжения. Стоп завершает дубль. Для сравнения дублей используйте разные дорожки и Solo.",
                            "04   Монтаж" to "Сдвигайте фон одним пальцем. Два пальца меняют масштаб. Тяните клип за середину или обрезайте за края. Двойное касание откроет громкость, сдвиг и фейды.",
                            "05   Сведение" to "M отключает дорожку, S оставляет выбранные дорожки. Коснитесь названия выбранной дорожки для подробных настроек. Снижайте громкость, если индикатор доходит до красного.",
                            "06   Микшер" to "Выделите фразу, откройте «Микшер», выберите канал и нажмите «На канал». Номер появится на клипе. По умолчанию бит попадает на 01, голос на 02. Каналы сходятся на мастере.",
                            "07   Эффекты" to "Автотюн работает на записанном сольном голосе. Выберите тональность бита. EQ и реверб обрабатывают весь канал. Кнопка FX позволяет сравнить звучание с эффектами и без. В наушники при записи голос идёт без автотюна.",
                            "08   Сохранение" to "Проект хранится в приложении и удалится при его удалении. Нажмите стрелку вверх для экспорта стереомикса в WAV."
                        )
                        for((a,b) in tips){ T(a,15,p.accent,bold);Spacer(Modifier.height(6.dp));Note(b) }
                        Action("Понятно"){close()}
                    }
                    else -> {}
                }
            }
        }
    }
}
