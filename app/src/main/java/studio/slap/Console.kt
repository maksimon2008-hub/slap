package studio.slap

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.*

val keyShape=RoundedCornerShape(9.dp)
fun signedDb(db:Float):String {
    if(db<=-60f)return "−∞"
    val n=(db*10).roundToInt()
    return (if(n>0)"+" else if(n<0)"−" else "")+abs(n)/10+"."+abs(n)%10
}

@Composable fun Pad(label:String,lit:Boolean,mod:Modifier=Modifier,color:Color=skin.accent,
                    height:Int=38,font:Int=13,desc:String=label,onTap:()->Unit) {
    val p=skin
    Box(mod.height(height.dp).clip(keyShape).background(if(lit)color else p.layer)
        .semantics{contentDescription=desc;selected=lit}.clickable(onClick=onTap).padding(horizontal=2.dp),
        contentAlignment=Alignment.Center) {
        T(label,font,if(lit)p.on else p.ink,if(lit)bold else medium)
    }
}
@Composable fun BusChooser(song:Song,bus:Int,choose:(Int)->Unit) {
    T("Канал микшера   ·   "+song.console[bus].label(bus),14,skin.ink,medium)
    for(row in 0..1) Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        for(i in 1+row*5..5+row*5) Pad(busTag(i),bus==i,Modifier.weight(1f),desc="Канал $i"){choose(i)}
    }
    Spacer(Modifier.height(14.dp))
}

/** Coalesce a whole touch gesture into one undo step. */
class ChannelEdit(val st:Studio,val index:Int) {
    private var start:Strip?=null
    val current get()=st.song!!.console[index]
    fun set(ch:Strip) {
        val s=st.song?:return
        st.commit(s.strip(index,ch))
    }
    fun move(ch:Strip) {
        val s=st.song?:return
        if(start==null)start=s.console[index]
        st.update(s.strip(index,ch))
    }
    fun end() {
        val initial=start?:return
        start=null
        val s=st.song?:return
        if(s.console[index]!=initial) st.commit(s,s.strip(index,initial))
    }
}
@Composable fun MixerScreen(st:Studio) {
    val s=st.song?:return
    val p=skin
    val clip=s.find(st.selected)
    val from=s.routeOf(st.selected)
    var active by remember{mutableIntStateOf(from?:2)}
    var section by remember{mutableIntStateOf(0)}
    val changes=remember(st){List(BUS_COUNT+1){ChannelEdit(st,it)}}
    val pick:(Int)->Unit={i->
        if(i==0 && section==1)section=0
        active=i
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side=maxWidth>=910.dp || (maxHeight<570.dp && maxWidth>maxHeight)
        val small=maxWidth<600.dp
        val short=maxHeight<525.dp
        val inspector=(maxWidth*.30f).coerceIn(322.dp,435.dp)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(if(short)50.dp else 62.dp).background(p.panel).padding(horizontal=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                
                if(!small){ Sign("mix",p.accent,24);Spacer(Modifier.width(10.dp)) }
                T("Микшер",if(small)17 else 21,p.ink,bold,Modifier.weight(1f))
                if(!small){
                    Btn("undo","Отменить",enabled=st.undoable && !st.running){st.undo()}
                    Btn("redo","Повторить",enabled=st.redoable && !st.running){st.undo(true)}
                    Spacer(Modifier.width(15.dp))
                }
                Btn("start","В начало",color=p.sub){st.seek(0)}
                Btn(if(st.running)"pause" else "play","Воспроизведение",color=p.on,bg=p.accent,enabled=!st.closing,
                    height=42){if(st.running)st.stop() else st.play()}
                Btn("stop","Остановить",color=p.ink,enabled=!st.closing){if(st.running)st.stop() else st.seek(0)}
                if(!small) {
                    MixerTime(st)
                    Spacer(Modifier.width(15.dp))
                    Btn("save","Сохранить проект",color=p.sub){st.save(true)}
                }
            }
            HorizontalDivider(color=p.line)
            if(!short || clip!=null) Row(Modifier.fillMaxWidth().height(if(short)44.dp else 56.dp).padding(horizontal=14.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(clip!=null && from!=null) {
                    if(!small) Sign("wave",p.vocal,22)
                    T(clip.name+"   →   "+busTag(from),14,p.ink,medium,Modifier.weight(1f))
                    if(!small) Btn("start","К началу фрагмента","К клипу",p.sub,height=38){st.locate()}
                    if(active!=0 && from!=active)
                        Btn("","Назначить канал","На канал "+busTag(active),p.on,p.accent,height=38){st.commit(s.assign(clip.id,active))}
                    else if(active==0) T("Общий выход",14,p.sub,medium)
                    else Btn("check","Текущий канал","Канал "+busTag(from),p.accent,p.wash,height=38){st.panel=Panel.CLIP}
                } else {
                    T("Для назначения канала выделите клип на дорожке",13,p.sub,medium,Modifier.weight(1f),lines=2)
                    
                }
            }
            if(side) Row(Modifier.fillMaxWidth().weight(1f).padding(start=8.dp,end=10.dp,bottom=10.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Faders(changes,active,Modifier.weight(1f).fillMaxHeight(),pick)
                Inspector(changes[active],section,{section=it},Modifier.width(inspector).fillMaxHeight())
            } else Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal=8.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Faders(changes,active,Modifier.weight(.46f).fillMaxWidth(),pick)
                Inspector(changes[active],section,{section=it},Modifier.weight(.54f).fillMaxWidth())
            }
        }
    }
}

@Composable private fun MixerTime(st:Studio) {
    T(clock(st.head),18,skin.ink,bold,Modifier.padding(horizontal=10.dp),mono=true)
}
@Composable private fun Faders(changes:List<ChannelEdit>,active:Int,modifier:Modifier,pick:(Int)->Unit) {
    BoxWithConstraints(modifier) {
        val width=maxOf(64.dp,(maxWidth-55.dp)/11)
        val scroll=rememberScrollState()
        val compact=maxHeight<365.dp
        val tiny=maxHeight<240.dp
        val density=androidx.compose.ui.platform.LocalDensity.current
        LaunchedEffect(width){
            if(active>0) scroll.scrollTo(with(density){((width+4.dp)*(active-1)-maxWidth*.35f).roundToPx()}.coerceAtLeast(0))
        }
        Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            StripUI(changes[0],active==0,width+8.dp,compact,tiny,pick)
            Row(Modifier.fillMaxHeight().weight(1f).horizontalScroll(scroll),
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                for(i in 1..BUS_COUNT) StripUI(changes[i],active==i,width,compact,tiny,pick)
            }
        }
    }
}
@Composable private fun StripUI(e:ChannelEdit,selected:Boolean,width:Dp,compact:Boolean,tiny:Boolean,pick:(Int)->Unit) {
    val p=skin;val ch=e.current;val i=e.index
    val master=i==0
    val accent=when(i){0->p.beat;1->p.beat;2->p.vocal;else->p.accent}
    val bg=if(selected)p.wash else if(master)p.layer else p.panel
    val on=if(selected)p.accent else if(master || e.st.song!!.countOn(i)>0)accent else p.sub
    Column(Modifier.width(width).fillMaxHeight().clip(round).background(bg)
        .border(1.dp,if(selected)p.accent.copy(.8f) else p.line,round).clickable{pick(i)}.padding(4.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(28.dp).height(3.dp).background(on,keyShape))
        Box(Modifier.height(if(compact)30.dp else 38.dp),contentAlignment=Alignment.Center){
            T(busTag(i),if(compact)15 else 19,on,bold,mono=true)
        }
        if(!tiny) {
            T(if(i>2 && ch.name.isEmpty())"Канал" else ch.label(i),12,if(selected)p.ink else p.sub,medium)
            Spacer(Modifier.height(7.dp))
        }
        if(!compact){
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val y=center.y
                val dx=(size.width-14.dp.toPx())*.5f
                drawLine(p.line,Offset(center.x-dx,y),Offset(center.x+dx,y),3.dp.toPx(),StrokeCap.Round)
                drawLine(on,center,Offset(center.x+dx*ch.pan,y),3.dp.toPx())
                drawCircle(on,3.8.dp.toPx(),Offset(center.x+dx*ch.pan,y))
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            Pad(if(master)"Mute" else "M",ch.mute,Modifier.weight(1f),p.rec,if(compact)30 else 36,12,"Отключить "+ch.label(i)){
                pick(i);e.set(ch.copy(mute=!ch.mute))
            }
            if(!master) Pad("S",ch.solo,Modifier.weight(1f),p.beat,if(compact)30 else 36,12,"Соло "+ch.label(i)){
                pick(i);e.set(ch.copy(solo=!ch.solo))
            }
        }
        Fader(e,on,Modifier.fillMaxWidth().weight(1f),pick)
        Box(Modifier.fillMaxWidth().height(if(compact)27.dp else 36.dp).clip(keyShape).clickable{
            pick(i);e.set(ch.copy(db=0f))
        }.semantics{contentDescription="Сбросить уровень"},contentAlignment=Alignment.Center){
            T(signedDb(ch.db),13,if(selected)p.accent else p.ink,bold,mono=true)
        }
        if(!tiny) {
            Box(Modifier.fillMaxWidth().height(if(compact)30.dp else 39.dp).clip(keyShape)
                .background(if(ch.hasFx && !ch.bypass)p.accent.copy(alpha=.15f) else p.bg)
                .clickable{pick(i);if(ch.hasFx)e.set(ch.copy(bypass=!ch.bypass))},contentAlignment=Alignment.Center) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    T("FX",11,if(ch.hasFx && !ch.bypass)p.accent else p.sub,bold)
                    for(f in listOf(ch.tune.on,ch.eq.on,ch.space.on))
                        Box(Modifier.size(4.dp,10.dp).background(if(f && !ch.bypass)p.accent else p.line,keyShape))
                }
            }
        }
    }
}
private fun faderPos(db:Float)=if(db>=-12f) (12f-db)/48f else .5f+(-12f-db)/96f
private fun dbAt(y:Float):Float {
    val db=if(y<=.5f)12f-y*48f else -12f-(y-.5f)*96f
    return if(abs(db)<.4f)0f else (db*10).roundToInt()/10f
}
@Composable private fun Fader(e:ChannelEdit,on:Color,mod:Modifier,pick:(Int)->Unit) {
    val p=skin;val ch=e.current;val i=e.index
    Canvas(mod.semantics {
        contentDescription="Уровень "+ch.label(i)
        progressBarRangeInfo=ProgressBarRangeInfo(ch.db,-60f..12f)
        setProgress{e.set(e.current.copy(db=it.coerceIn(-60f,12f)));true}
    }.pointerInput(e) {
        var y=0f
        detectVerticalDragGestures(onDragStart={pick(i);y=faderPos(e.current.db)},
            onDragEnd={e.end()},onDragCancel={e.end()}) { change,dy->
            change.consume()
            y=(y+dy/max(1f,size.height-32.dp.toPx())).coerceIn(0f,1f)
            e.move(e.current.copy(db=dbAt(y)))
        }
    }) {
        if(size.height<12.dp.toPx())return@Canvas
        val top=min(16.dp.toPx(),size.height*.25f)
        val h=size.height-top*2
        val x=size.width*.32f
        val y=top+faderPos(ch.db)*h
        val w=min(17.dp.toPx(),size.width*.29f)
        val radius=CornerRadius(3.dp.toPx())
        drawLine(p.bg,Offset(x,top),Offset(x,h+top),6.dp.toPx(),StrokeCap.Round)
        for(j in 0..16){
            val pos=top+h*j/16f
            val zero=j==4
            drawLine(if(zero)on else p.sub.copy(alpha=.38f),Offset(x+w*.53f,pos),Offset(x+w*(if(j%4==0)1.1f else .86f),pos),if(zero)2.dp.toPx() else 1.dp.toPx())
        }
        val tick=e.st.head
        val levels=if(tick>=0)e.st.engine?.levels() else null
        for(k in 0..1) {
            val a=levels?.get(2*i+k)?:0f
            val height=h*(1-faderPos(decibels(a).coerceIn(-60f,12f)))
            val mx=size.width*.72f+k*7.dp.toPx()
            val bar=Size(5.dp.toPx(),h)
            drawRoundRect(p.bg,Offset(mx,top),bar,radius)
            if(height>0) drawRoundRect(Brush.verticalGradient(0f to p.rec,.23f to p.rec,.255f to p.beat,.42f to p.accent,1f to p.vocal,
                startY=top,endY=top+h),Offset(mx,top+h-height),Size(bar.width,height),radius)
        }
        val t=min(top*.69f,11.dp.toPx())
        drawRoundRect(p.bg,Offset(x-w,y-t+2.dp.toPx()),Size(w*2,t*2),radius)
        drawRoundRect(if(ch.mute)p.sub else on,Offset(x-w,y-t),Size(w*2,t*2),radius)
        drawLine(p.on,Offset(x-w+3.dp.toPx(),y),Offset(x+w-3.dp.toPx(),y),2.dp.toPx())
    }
}

@Composable fun FloatingMixer(st:Studio) {
    val p=skin
    val prefs=remember(st){st.activity.getSharedPreferences("mixer_window",0)}
    var x by rememberSaveable{mutableFloatStateOf(prefs.getFloat("x",24f))}
    var y by rememberSaveable{mutableFloatStateOf(prefs.getFloat("y",80f))}
    var w by rememberSaveable{mutableFloatStateOf(prefs.getFloat("w",760f))}
    var h by rememberSaveable{mutableFloatStateOf(prefs.getFloat("h",460f))}
    var full by rememberSaveable{mutableStateOf(false)}
    var minimized by rememberSaveable{mutableStateOf(false)}
    fun save(){prefs.edit().putFloat("x",x).putFloat("y",y).putFloat("w",w).putFloat("h",h).apply()}
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val aw=maxWidth.value
        val ah=maxHeight.value
        val ww=if(full)aw else w.coerceIn(minOf(340f,aw),aw)
        val hh=if(full)ah else if(minimized)minOf(44f,ah) else h.coerceIn(minOf(330f,ah),ah)
        val xx=if(full)0f else x.coerceIn(0f,(aw-ww).coerceAtLeast(0f))
        val yy=if(full)0f else y.coerceIn(0f,(ah-hh).coerceAtLeast(0f))
        Column(Modifier.offset(xx.dp,yy.dp).size(ww.dp,hh.dp).shadow(16.dp,round).clip(round)
            .background(p.bg).border(1.dp,p.line,round).clipToBounds()
            .pointerInput(Unit){awaitPointerEventScope{while(true){awaitPointerEvent()}}}) {
            Row(Modifier.fillMaxWidth().height(44.dp).background(p.layer),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight().pointerInput(full,aw,ah,ww,hh){
                    if(!full) detectDragGestures(onDragStart={x=x.coerceIn(0f,(aw-ww).coerceAtLeast(0f));y=y.coerceIn(0f,(ah-hh).coerceAtLeast(0f))},onDragEnd={save()},onDragCancel={save()}){change,d->
                        change.consume()
                        x=(x+d.x.toDp().value).coerceIn(0f,(aw-ww).coerceAtLeast(0f))
                        y=(y+d.y.toDp().value).coerceIn(0f,(ah-hh).coerceAtLeast(0f))
                    }
                }.padding(horizontal=12.dp),contentAlignment=Alignment.CenterStart){T("SLAP / MIXER",13,p.accent,bold)}
                TextButton(onClick={if(full)full=false else minimized=!minimized}){Text(if(minimized)"▣" else "−",color=p.ink)}
                TextButton(onClick={minimized=false;full=!full},modifier=Modifier.semantics{contentDescription=if(full)"Восстановить размер" else "Развернуть микшер"}){Text(if(full)"❐" else "□",color=p.ink)}
                TextButton(onClick={save();st.mixing=false},modifier=Modifier.semantics{contentDescription="Закрыть микшер"}){Text("×",color=p.ink)}
            }
            if(!minimized) Box(Modifier.weight(1f).fillMaxWidth()){MixerScreen(st)}
            if(!full && !minimized) Row(Modifier.fillMaxWidth().height(28.dp).background(p.layer),horizontalArrangement=Arrangement.End){
                Box(Modifier.size(48.dp,28.dp).pointerInput(aw,ah){
                    detectDragGestures(onDragStart={w=w.coerceIn(minOf(340f,aw),aw);h=h.coerceIn(minOf(330f,ah),ah)},onDragEnd={save()},onDragCancel={save()}){change,d->
                        change.consume()
                        w=(w+d.x.toDp().value).coerceIn(minOf(340f,aw-x.coerceIn(0f,(aw-w).coerceAtLeast(0f))),aw-xx)
                        h=(h+d.y.toDp().value).coerceIn(minOf(330f,ah-y.coerceIn(0f,(ah-h).coerceAtLeast(0f))),ah-yy)
                    }
                },contentAlignment=Alignment.Center){T("◢",18,p.sub,bold)}
            }
        }
    }
}
