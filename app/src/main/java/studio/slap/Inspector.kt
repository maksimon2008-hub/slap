package studio.slap

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlin.math.*

@Composable fun Inspector(e:ChannelEdit,section:Int,pick:(Int)->Unit,modifier:Modifier) {
    val p=skin;val ch=e.current;val i=e.index
    var rename by remember(i){mutableStateOf(false)}
    if(rename)Dialog(onDismissRequest={rename=false}){
        var name by remember{mutableStateOf(ch.label(i))}
        Column(Modifier.clip(round).background(p.panel).padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            T("Название канала",18,p.ink,bold)
            OutlinedTextField(name,{name=it.take(22)},singleLine=true,shape=round)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                Btn("","Отмена","Отмена",p.sub){rename=false}
                Btn("","Готово","Готово",p.on,p.accent){e.set(ch.copy(name=name.trim()));rename=false}
            }
        }
    }
    Column(modifier.clip(round).background(p.panel).padding(horizontal=12.dp)){
        Row(Modifier.fillMaxWidth().height(54.dp),verticalAlignment=Alignment.CenterVertically){
            T(busTag(i),15,p.accent,bold,Modifier.padding(end=9.dp),mono=true)
            T(ch.label(i),18,p.ink,bold,Modifier.weight(1f))
            if(i!=0)Btn("edit","Название",color=p.sub,height=38,sz=17){rename=true}
            if(ch.hasFx)Pad(if(ch.bypass)"FX выкл" else "FX вкл",!ch.bypass,Modifier.width(68.dp),height=34,font=12){
                e.set(ch.copy(bypass=!ch.bypass))
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            val names=listOf("Канал","Автотюн","EQ","Реверб")
            for(k in names.indices) if(i!=0 || k!=1)
                Pad(names[k],k==section,Modifier.weight(when(k){1->1.29f;2->.70f;else->1f}),font=13){pick(k)}
        }
        key(i,section) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=12.dp,bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if(ch.hasFx && ch.bypass)Hint("Эффекты временно отключены. Нажмите «FX выкл», чтобы вернуть обработку.")
                when(section){
                    0->ChannelOverview(e,pick)
                    1->TunePanel(e)
                    2->EqPanel(e)
                    3->ReverbPanel(e)
                }
            }
        }
    }
}
@Composable private fun Hint(text:String) {
    T(text,13,skin.sub,lines=6)
}
@Composable private fun Param(e:ChannelEdit,label:String,detail:String,value:Float,lo:Float,hi:Float,
    logarithmic:Boolean=false,set:(Strip,Float)->Strip) {
    val p=skin
    Column {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            T(label,14,p.ink,medium,Modifier.weight(1f))
            T(detail,13,p.accent,medium,mono=true)
        }
        val state=if(logarithmic)ln(value/lo)/ln(hi/lo) else (value-lo)/(hi-lo)
        Slider(state.coerceIn(0f,1f),{ k->
            val v=if(logarithmic)lo*(hi/lo).pow(k) else lo+k*(hi-lo)
            e.move(set(e.current,v.coerceIn(lo,hi)))
        },Modifier.height(38.dp).fillMaxWidth(),onValueChangeFinished={e.end()})
    }
}
@Composable private fun SwitchLine(name:String,active:Boolean,toggle:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().height(42.dp),verticalAlignment=Alignment.CenterVertically){
        T(name,16,skin.ink,bold,Modifier.weight(1f))
        Switch(checked=active,onCheckedChange=toggle)
    }
}
@Composable private fun Options(labels:List<String>,selected:Int=-1,choose:(Int)->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed{i,title->Pad(title,i==selected,Modifier.weight(1f),font=13){choose(i)}}
    }
}
@Composable private fun ChannelOverview(e:ChannelEdit,pick:(Int)->Unit) {
    val p=skin;val s=e.st.song!!;val i=e.index;val ch=e.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        T(if(i==0)"Общий выход" else "Выход  →  Мастер",13,p.sub,medium,Modifier.weight(1f))
        T("Клипов  "+s.countOn(i),13,p.accent,medium)
    }
    Param(e,"Уровень",signedDb(ch.db)+" дБ",ch.db,-60f,12f){a,v->a.copy(db=(v*10).roundToInt()/10f)}
    val pan=(ch.pan*100).roundToInt()
    Param(e,"Панорама",if(pan==0)"Центр" else (if(pan<0)"Л " else "П ")+abs(pan)+"%",ch.pan,-1f,1f){a,v->
        a.copy(pan=if(abs(v)<.04f)0f else (v*100).roundToInt()/100f)
    }
    Options(listOf("0 дБ","По центру")){v->e.set(if(v==0)ch.copy(db=0f) else ch.copy(pan=0f))}
    HorizontalDivider(color=p.line)
    T("ЭФФЕКТЫ",11,p.sub,bold,spacing=1.1)
    @Composable fun slot(n:Int,title:String,detail:String,on:Boolean,toggle:()->Unit){
        Row(Modifier.fillMaxWidth().height(61.dp).clip(keyShape).background(p.layer).clickable{pick(n)}
            .padding(start=4.dp,end=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(keyShape).clickable{toggle()},contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(12.dp)) {
                    drawCircle(if(on && !ch.bypass)p.accent else p.sub,style=if(on && !ch.bypass)androidx.compose.ui.graphics.drawscope.Fill else Stroke(1.5.dp.toPx()))
                }
            }
            Column(Modifier.weight(1f)){
                T(title,15,p.ink,bold)
                T(detail,12,p.sub)
            }
            T("›",24,p.sub)
        }
    }
    if(i!=0)slot(1,"Автотюн",keyName(ch.tune)+"   ·   "+ch.tune.speed.roundToInt()+" мс",ch.tune.on){
        e.set(ch.copy(bypass=false,tune=ch.tune.copy(on=!ch.tune.on)))
    }
    slot(2,"Эквалайзер","4 полосы   ·   Срез низа",ch.eq.on){
        e.set(ch.copy(bypass=false,eq=ch.eq.copy(on=!ch.eq.on)))
    }
    slot(3,"Реверберация",seconds(ch.space.time)+"   ·   "+pct(ch.space.wet),ch.space.on){
        e.set(ch.copy(bypass=false,space=ch.space.copy(on=!ch.space.on)))
    }
    if(i==0){
        SwitchLine("Лимитер",s.vocals.protect){e.st.commit(s.copy(vocals=s.vocals.copy(protect=it)))}
        Hint("Лимитер сдерживает пики после суммирования каналов. Автотюн доступен на каналах 01–10.")
    } else Hint("Коснитесь названия эффекта для настройки. Кружок слева включает его. Кнопка FX на фейдере отключает всю цепочку для сравнения.")
}
private fun pct(v:Float)=v.roundToInt().toString()+" %"
private fun seconds(v:Float)=java.lang.String.format(java.util.Locale.US,"%.2f с",v)
private fun hz(v:Float)=v.roundToInt().toString()+" Гц"
private fun keyName(t:Tuning)=if(t.scale==0)scales[0] else noteNames[t.root]+"  "+scales[t.scale]
@Composable private fun Notes(e:ChannelEdit) {
    val p=skin
    val tick=e.st.head
    val run=if(tick>=0)e.st.engine else null
    val midi=run?.note(e.index)?:-1f
    val aim=run?.aim(e.index)?:-1
    val diff=((midi-midi.roundToInt())*100).roundToInt()
    Row(Modifier.fillMaxWidth().height(62.dp).clip(keyShape).background(p.bg).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            T("ВХОД",10,p.sub,bold,spacing=1.0)
            T(if(midi<0)"—" else noteName(midi.roundToInt())+" "+(if(diff>0)"+" else "")+diff+"¢",17,p.ink,bold,mono=true)
        }
        T("→",20,p.sub,medium)
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.End){
            T("ЦЕЛЬ",10,p.sub,bold,spacing=1.0)
            T(noteName(aim),19,p.accent,bold,mono=true)
        }
    }
}
@Composable private fun TunePanel(e:ChannelEdit) {
    val ch=e.current;val t=ch.tune;val p=skin
    fun apply(v:Tuning){e.set(ch.copy(bypass=false,tune=v))}
    SwitchLine("Коррекция высоты",t.on){apply(t.copy(on=it))}
    Notes(e)
    Options(listOf("Мягко","Поп","Робот")){i->
        apply(when(i){
            0->t.copy(on=true,amount=75f,speed=66f,human=55f)
            1->t.copy(on=true,amount=96f,speed=21f,human=15f)
            else->t.copy(on=true,amount=100f,speed=0f,human=0f)
        })
    }
    var menu by remember{mutableStateOf(false)}
    Box {
        Row(Modifier.fillMaxWidth().height(44.dp).clip(keyShape).background(p.wash).clickable{menu=true}.padding(horizontal=11.dp),
            verticalAlignment=Alignment.CenterVertically) {
            T("Лад",14,p.sub,medium,Modifier.weight(1f))
            T(scales[t.scale]+"   ▾",14,p.accent,bold)
        }
        DropdownMenu(menu,{menu=false}) {
            scales.forEachIndexed{k,title->
                DropdownMenuItem(text={T(title,15,if(k==t.scale)p.accent else p.ink)},onClick={
                    menu=false;apply(t.copy(on=true,scale=k))
                })
            }
        }
    }
    if(t.scale!=0){
        T(if(t.scale==6)"Разрешённые ноты" else "Тоника   ·   "+keyName(t),14,p.ink,medium)
        for(row in 0..1) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            for(n in row*6 until row*6+6) {
                val custom=t.scale==6
                Pad(noteNames[n],if(custom)t.allowed(n) else t.root==n,Modifier.weight(1f),height=38){ 
                    if(custom) {
                        val mask=t.custom xor (1 shl ((n-t.root+12)%12))
                        if(mask!=0)apply(t.copy(on=true,custom=mask))
                    } else apply(t.copy(on=true,root=n))
                }
            }
        }
    }
    Param(e,"Сила",pct(t.amount),t.amount,0f,100f){a,v->a.copy(tune=a.tune.copy(amount=v.roundToInt().toFloat()))}
    Param(e,"Скорость коррекции",t.speed.roundToInt().toString()+" мс",t.speed,0f,200f){a,v->a.copy(tune=a.tune.copy(speed=v.roundToInt().toFloat()))}
    Param(e,"Естественность",pct(t.human),t.human,0f,100f){a,v->a.copy(tune=a.tune.copy(human=v.roundToInt().toFloat()))}
    T("Диапазон голоса",14,p.ink,medium)
    Options(listOf("Общий","Низкий","Высокий"),t.range){apply(t.copy(range=it))}
    Param(e,"Камертон A4",hz(t.reference),t.reference,430f,450f){a,v->a.copy(tune=a.tune.copy(reference=v.roundToInt().toFloat()))}
    Hint("Для сольного голоса. Задайте лад и тонику бита или оставьте хроматику для всех 12 нот. При 0 мс ноты меняются резко. Естественность сохраняет вибрато на длинных нотах. Эффект слышен при прослушивании и в WAV.")
}

private val curvePresets=listOf(
    Equalizer(true,80f,listOf(Band(130f,-1.2f),Band(330f,-2.8f,1.05f),Band(3400f,2.4f,.9f),Band(10400f,2.6f))),
    Equalizer(true,65f,listOf(Band(180f,2f),Band(520f,-1.5f,.8f),Band(2900f,1.4f,1.1f),Band(8800f,-1f))),
    Equalizer(true,100f,listOf(Band(155f,-1f),Band(290f,-2f),Band(4400f,1.6f),Band(9000f,4f))),
    Equalizer(true)
)
@Composable private fun CurveGraph(eq:Equalizer,band:Int) {
    val p=skin
    val settings=remember(eq){eq.copy(on=true)}
    val points=remember(settings){
        val filters=List(5){settings.curve(it)}
        FloatArray(181){i->filters.sumOf{it.response(20.0*1000.0.pow(i/180.0))}.toFloat()}
    }
    Column(Modifier.fillMaxWidth().clip(keyShape).background(p.bg).padding(horizontal=8.dp,vertical=7.dp)){
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            val w=size.width;val h=size.height
            fun x(hz:Float)=w*log10(hz/20f)/3
            fun y(db:Float)=h*(.5f-db.coerceIn(-18f,18f)/36f)
            for(hz in listOf(50,100,200,500,1000,2000,5000,10000)){
                val a=x(hz.toFloat())
                drawLine(p.line,Offset(a,0f),Offset(a,h))
            }
            for(i in -2..2)drawLine(if(i==0)p.sub.copy(.55f) else p.line,Offset(0f,y(i*6f)),Offset(w,y(i*6f)))
            val path=Path()
            path.moveTo(0f,y(points[0]))
            for(i in 1..180)path.lineTo(w*i/180,y(points[i]))
            val color=if(eq.on)p.accent else p.sub
            drawPath(path,color,style=Stroke(2.dp.toPx()))
            path.lineTo(w,h);path.lineTo(0f,h);path.close()
            drawPath(path,Brush.verticalGradient(listOf(color.copy(alpha=.30f),color.copy(alpha=.02f))))
            for(i in 0..3){
                val a=x(eq.bands[i].hz)
                val center=Offset(a,y(points[(a*180/w).roundToInt().coerceIn(0,180)]))
                drawCircle(if(i==band)p.beat else color,if(i==band)6.dp.toPx() else 3.dp.toPx(),center)
                if(i==band)drawCircle(p.bg,2.dp.toPx(),center)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()){
            for(f in listOf(20,100,500,2000,10000,20000)){
                val label=if(f>=1000)"${f/1000}k" else f.toString()
                val left=maxWidth*(log10(f/20f)/3)
                val width=(label.length*6.2f).dp
                T(label,10,p.sub,mod=Modifier.offset(x=(left-width/2).coerceIn(0.dp,maxOf(0.dp,maxWidth-width))),mono=true)
            }
        }
    }
}
@Composable private fun EqPanel(e:ChannelEdit) {
    val ch=e.current;val eq=ch.eq
    var i by remember{mutableIntStateOf(1)}
    val b=eq.bands[i]
    fun apply(v:Equalizer){e.set(ch.copy(bypass=false,eq=v))}
    fun change(a:Strip,f:(Band)->Band)=a.copy(eq=a.eq.copy(bands=a.eq.bands.mapIndexed{j,v->if(i==j)f(v) else v}))
    SwitchLine("Эквалайзер",eq.on){apply(eq.copy(on=it))}
    CurveGraph(eq,i)
    Options(listOf("Вокал","Тепло","Воздух","Сброс")){apply(curvePresets[it])}
    HorizontalDivider(color=skin.line)
    Options(listOf("Низ","Серед.","Атака","Верх"),i){i=it}
    Param(e,"Частота",hz(b.hz),b.hz,30f,18000f,true){a,v->change(a){it.copy(hz=v.roundToInt().toFloat())}}
    Param(e,"Усиление",signedDb(b.db)+" дБ",b.db,-15f,15f){a,v->change(a){it.copy(db=(v*10).roundToInt()/10f)}}
    if(i in 1..2)Param(e,"Добротность Q",java.lang.String.format(java.util.Locale.US,"%.2f",b.q),b.q,.35f,6f,true){a,v->
        change(a){it.copy(q=(v*100).roundToInt()/100f)}
    }
    Param(e,"Срез низа",if(eq.cut<20f)"Выкл" else hz(eq.cut),eq.cut,0f,350f){a,v->
        a.copy(eq=a.eq.copy(cut=if(v<20f)0f else v.roundToInt().toFloat()))
    }
    Hint("Крайние полосы меняют низ и верх полкой. В двух средних полосах больший Q сужает область обработки. Шаг сетки по вертикали 6 дБ.")
}
private val rooms=listOf(
    Space(true,13f,.61f,11f,5600f,70f,150f),
    Space(true,19f,1.85f,32f,9200f,95f,195f),
    Space(true,27f,3.35f,54f,5600f,100f,210f)
)
@Composable private fun ReverbPanel(e:ChannelEdit) {
    val ch=e.current;val r=ch.space
    fun apply(v:Space){e.set(ch.copy(bypass=false,space=v))}
    SwitchLine("Реверберация",r.on){apply(r.copy(on=it))}
    Options(listOf("Комната","Пластина","Зал")){apply(rooms[it])}
    Param(e,"Доля эффекта",pct(r.wet),r.wet,0f,100f){a,v->a.copy(space=a.space.copy(wet=v.roundToInt().toFloat()))}
    Param(e,"Затухание",seconds(r.time),r.time,.2f,6f){a,v->a.copy(space=a.space.copy(time=(v*100).roundToInt()/100f))}
    Param(e,"Предзадержка",r.predelay.roundToInt().toString()+" мс",r.predelay,0f,160f){a,v->a.copy(space=a.space.copy(predelay=v.roundToInt().toFloat()))}
    Param(e,"Срез низа",hz(r.low),r.low,30f,600f,true){a,v->a.copy(space=a.space.copy(low=v.roundToInt().toFloat()))}
    Param(e,"Затухание верха",hz(r.tone),r.tone,1000f,17000f,true){a,v->a.copy(space=a.space.copy(tone=v.roundToInt().toFloat()))}
    Param(e,"Стереоширина",pct(r.width),r.width,0f,100f){a,v->a.copy(space=a.space.copy(width=v.roundToInt().toFloat()))}
    Hint("Для разборчивого вокала попробуйте 12–18% эффекта и предзадержку 25–45 мс. Затухание после конца клипа попадёт в WAV.")
}
