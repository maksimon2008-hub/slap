package studio.slap

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import java.text.SimpleDateFormat
import java.util.*

@Composable fun App(st:Studio) {
    val p=palettes[st.theme]
    SideEffect {
        val win=st.activity.window
        val ctrl=androidx.core.view.WindowCompat.getInsetsController(win,win.decorView)
        ctrl.isAppearanceLightStatusBars=p.light
        ctrl.isAppearanceLightNavigationBars=p.light
    }
    val system=if(p.light) lightColorScheme() else darkColorScheme()
    CompositionLocalProvider(LocalSkin provides p) {
        MaterialTheme(colorScheme=system.copy(primary=p.accent,onPrimary=p.on,background=p.bg,surface=p.panel,
            onBackground=p.ink,onSurface=p.ink,onSurfaceVariant=p.sub,surfaceVariant=p.layer,outline=p.sub,
            primaryContainer=p.wash,secondaryContainer=p.layer,error=p.rec)) {
            BackHandler { st.back() }
            Box(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding()) {
                when {
                    st.themes -> Themes(st)
                    st.song!=null -> Editor(st)
                    else -> Browser(st)
                }
                if(st.panel!=Panel.NONE) Panels(st)
                st.busy?.let { label ->
                    Dialog(onDismissRequest={}) {
                        Row(Modifier.clip(round).background(p.panel).padding(28.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
                            T(label,16)
                        }
                    }
                }
            }
        }
    }
}
private fun date(time:Long,full:Boolean=false):String =
    SimpleDateFormat(if(full) "dd.MM.yy  HH:mm" else "dd.MM.yy",Locale("ru")).format(Date(time))
private fun worked(ms:Long):String {
    val m=ms/60000
    return if(m==0L) "< 1 мин" else if(m<60) "$m мин" else "${m/60} ч ${m%60} мин"
}
@Composable fun Browser(st:Studio) {
    val p=skin
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=maxWidth>880.dp
        val tiny=maxWidth<540.dp
        val margin=if(wide) 48.dp else if(tiny) 18.dp else 30.dp
        Column(Modifier.fillMaxSize().padding(horizontal=margin)) {
            Row(Modifier.fillMaxWidth().height(if(tiny) 70.dp else 88.dp),verticalAlignment=Alignment.CenterVertically) {
                Brand()
                Spacer(Modifier.weight(1f))
                Btn("import","Проекты .slap",if(tiny) "" else ".slap",p.accent,p.wash){st.panel=Panel.FILES}
                Btn("help","Подсказки",color=p.sub){st.panel=Panel.HELP}
                Btn("theme","Оформление",if(tiny) "" else p.name,p.ink,p.layer){st.themes=true}
            }
            HorizontalDivider(color=p.line)
            val empty=st.projects.isEmpty()
            if(empty) {
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth().padding(vertical=28.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        RulerArt(Modifier.widthIn(max=530.dp).fillMaxWidth(0.9f).height(if(wide) 175.dp else 145.dp))
                        Spacer(Modifier.height(20.dp))
                        T("Первый проект",if(tiny) 30 else 38,p.ink,bold,spacing=-1.1)
                        Spacer(Modifier.height(10.dp))
                        T("Добавьте бит и запишите вокал",if(tiny) 15 else 18,p.sub)
                        Spacer(Modifier.height(30.dp))
                        Btn("add","Новый проект","Новый проект",p.on,p.accent,height=56){st.panel=Panel.NEW}
                    }
                }
            } else {
                Row(Modifier.height(if(wide) 118.dp else 96.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    T("Проекты",if(tiny) 26 else 34,p.ink,bold,Modifier.weight(1f),spacing=-0.9)
                    Btn("add","Новый проект",if(tiny) "" else "Новый проект",p.on,p.accent,height=50){st.panel=Panel.NEW}
                }
                LazyVerticalGrid(columns=GridCells.Adaptive(if(wide) 306.dp else 290.dp),
                    horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp),
                    contentPadding=PaddingValues(bottom=32.dp)) {
                    items(st.projects,key={it.id}) { s ->
                        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(p.panel)
                            .border(1.dp,p.line,RoundedCornerShape(20.dp)).clickable{st.open(s)}) {
                            Box(Modifier.fillMaxWidth().height(116.dp).background(Brush.linearGradient(listOf(p.wash,p.layer)))) {
                                RulerArt(Modifier.matchParentSize(),p,s.id.hashCode()%12)
                                T(clock(s.end,true),12,p.ink,medium,Modifier.align(Alignment.BottomStart).padding(12.dp)
                                    .clip(RoundedCornerShape(6.dp)).background(p.bg.copy(alpha=0.86f)).padding(horizontal=9.dp,vertical=5.dp),mono=true)
                            }
                            Column(Modifier.padding(start=18.dp,end=12.dp,top=8.dp,bottom=20.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    T(s.name,20,p.ink,bold,Modifier.weight(1f))
                                    Btn("delete","Удалить "+s.name,color=p.sub,sz=18) { st.pending=s; st.panel=Panel.REMOVE }
                                }
                                T("Последний вход   "+date(s.opened,true),13,p.sub)
                                Spacer(Modifier.height(7.dp))
                                T("Создан   "+date(s.created)+"     •     В работе   "+worked(s.worked),12,p.sub)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable fun Themes(st:Studio) {
    val s=skin
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tiny=maxWidth<510.dp
        Column(Modifier.fillMaxSize().padding(horizontal=if(tiny) 16.dp else 34.dp)) {
            Row(Modifier.height(88.dp),verticalAlignment=Alignment.CenterVertically) {
                Btn("back","Назад",bg=s.layer){st.themes=false}
                Spacer(Modifier.width(18.dp))
                T("Оформление",if(tiny) 22 else 30,s.ink,bold,Modifier.weight(1f),spacing=-0.6)
                Btn("check","Готово",if(tiny) "" else "Готово",s.on,s.accent){st.themes=false}
            }
            LazyVerticalGrid(GridCells.Adaptive(295.dp),verticalArrangement=Arrangement.spacedBy(18.dp),
                horizontalArrangement=Arrangement.spacedBy(18.dp),contentPadding=PaddingValues(top=16.dp,bottom=30.dp)) {
                itemsIndexed(palettes) { i,p ->
                    val chosen=i==st.theme
                    Column(Modifier.clip(RoundedCornerShape(20.dp)).background(p.panel)
                        .border(if(chosen) 2.dp else 1.dp,if(chosen) s.accent else s.line,RoundedCornerShape(20.dp))
                        .clickable{st.choose(i)}.padding(16.dp)) {
                        Column(Modifier.fillMaxWidth().clip(round).background(p.bg).padding(12.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Sign("logo",p.accent,21)
                                Spacer(Modifier.weight(1f))
                                T("00:12.48",12,p.ink,mono=true)
                                Spacer(Modifier.width(14.dp)); Sign("record",p.rec,18);Sign("play",p.accent,18)
                            }
                            Spacer(Modifier.height(12.dp))
                            Canvas(Modifier.fillMaxWidth().height(94.dp)) {
                                val w=size.width; val h=size.height
                                for(k in 0..8) drawLine(p.line,androidx.compose.ui.geometry.Offset(k*w/8,0f),androidx.compose.ui.geometry.Offset(k*w/8,h))
                                for(k in 0..1) {
                                    val c=if(k==0)p.beat else p.vocal
                                    val a=if(k==0)0f else w*0.22f
                                    val b=if(k==0)w else w*0.89f
                                    val y=(k*0.52f+0.236f)*h
                                    drawRoundRect(c.copy(alpha=.18f),androidx.compose.ui.geometry.Offset(a,y-.23f*h),androidx.compose.ui.geometry.Size(b-a,.46f*h),androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
                                    val r=Random(72L+k)
                                    var x=a+3.dp.toPx()
                                    while(x<b-2.dp.toPx()) {
                                        val v=(.025f+.16f*r.nextFloat()*kotlin.math.abs(kotlin.math.sin(x/w*20+k)))*h
                                        drawLine(c,androidx.compose.ui.geometry.Offset(x,y-v),androidx.compose.ui.geometry.Offset(x,y+v),1.25.dp.toPx())
                                        x+=2.2.dp.toPx()
                                    }
                                }
                                drawLine(p.ink,androidx.compose.ui.geometry.Offset(.42f*w,0f),androidx.compose.ui.geometry.Offset(.42f*w,h),1.6.dp.toPx())
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            T(p.name,19,p.ink,bold,Modifier.weight(1f))
                            if(chosen) Sign("check",p.accent,24)
                        }
                    }
                }
            }
        }
    }
}
