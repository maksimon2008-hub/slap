package studio.slap

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.material3.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlin.math.*


class Skin(val name:String, val bg:Color,val panel:Color,val layer:Color,val ink:Color,
           val sub:Color,val accent:Color,val beat:Color,val vocal:Color,val rec:Color,
           val on:Color,val light:Boolean=false) {
    val line=ink.copy(alpha=0.095f)
    val wash=accent.copy(alpha=0.11f).compositeOver(panel)
}
val palettes=listOf(
    Skin("Default",Color(0xff0B110F),Color(0xff111B18),Color(0xff1C2924),Color(0xffF0F7F1),Color(0xff9AABA1),
        Color(0xffB2F781),Color(0xff72DDC3),Color(0xffB2F781),Color(0xffFF6D69),Color(0xff13200E)),
    Skin("Moon",Color(0xff101119),Color(0xff181B25),Color(0xff252B38),Color(0xffF7F8FF),Color(0xffADB5C6),
        Color(0xffDEE5F9),Color(0xff99C2E9),Color(0xffC6B3FC),Color(0xffFF83AB),Color(0xff151925)),
    Skin("Neptune",Color(0xff06101F),Color(0xff0C1B30),Color(0xff152D46),Color(0xffEFF8FF),Color(0xff8DAEC7),
        Color(0xff42E8EE),Color(0xff7BAAFF),Color(0xff3FE0D2),Color(0xffFF758E),Color(0xff032434)),
    Skin("Breeze",Color(0xffE9F5F2),Color(0xffF8FFFC),Color(0xffDAEDE9),Color(0xff132F32),Color(0xff516B70),
        Color(0xff00776B),Color(0xff2671AD),Color(0xff078470),Color(0xffCE3046),Color(0xffFFFFFF),true),
    Skin("Solar",Color(0xff19100C),Color(0xff241A14),Color(0xff36281F),Color(0xffFFF6EE),Color(0xffC6AD9D),
        Color(0xffFFB556),Color(0xffFB865B),Color(0xffFFCB63),Color(0xffFF6156),Color(0xff2A160A))
)
val LocalSkin=staticCompositionLocalOf { palettes[0] }
val skin:Skin @Composable @ReadOnlyComposable get()=LocalSkin.current
fun clock(frames:Int,short:Boolean=false):String {
    val seconds=frames/RATE
    val cent=(frames%RATE)*100/RATE
    fun pair(n:Int)=if(n<10) "0$n" else n.toString()
    val stamp=pair(seconds/60)+":"+pair(seconds%60)
    return if(short) stamp else stamp+"."+pair(cent)
}
@Composable fun T(label:String,size:Int=14,color:Color=skin.ink,weight:FontWeight=FontWeight.Normal,
                 mod:Modifier=Modifier,mono:Boolean=false,lines:Int=1,spacing:Double=0.0) {
    Text(label,mod,color=color,fontSize=size.sp,fontWeight=weight,fontFamily=if(mono) FontFamily.Monospace else FontFamily.SansSerif,
        lineHeight=(size*1.28).sp,maxLines=lines,overflow=TextOverflow.Ellipsis,letterSpacing=spacing.sp)
}
val bold=FontWeight.Bold
val medium=FontWeight.Medium
val round=RoundedCornerShape(14.dp)
@Composable fun Sign(icon:String,color:Color=skin.ink,dp:Int=22) {
    Canvas(Modifier.size(dp.dp)) {
        val u=size.width/24
        val w=1.85f*u
        fun p(x:Int,y:Int)=Offset(x*u,y*u)
        fun l(a:Int,b:Int,c:Int,d:Int,s:Float=1.85f) = drawLine(color,p(a,b),p(c,d),s*u,StrokeCap.Round)
        fun ring(x:Int,y:Int,r:Float) = drawCircle(color,r*u,p(x,y),style=androidx.compose.ui.graphics.drawscope.Stroke(w))
        fun box(x:Int,y:Int,a:Int,b:Int,fill:Boolean=false)=drawRoundRect(color,p(x,y),Size(a*u,b*u),CornerRadius(1.7f*u),style=if(fill) androidx.compose.ui.graphics.drawscope.Fill else androidx.compose.ui.graphics.drawscope.Stroke(w))
        fun tri(x:Int,y:Int,r:Int)=drawPath(Path().apply{moveTo(x*u,y*u);lineTo((x+r*1.55f)*u,(y+r)*u);lineTo(x*u,(y+r*2)*u);close()},color)
        when(icon) {
            "logo"->{l(2,14,3,10,2.4f);l(6,18,10,6,2.5f);l(10,21,16,3,2.5f);l(15,18,19,6,2.5f);l(21,14,22,10,2.4f)}
            "back"->{l(15,5,8,12);l(8,12,15,19)}
            "add"->{l(5,12,19,12);l(12,5,12,19)}
            "theme"->{ring(12,12,9f);drawArc(color,90f,180f,true,p(5,5),Size(14*u,14*u))}
            "mic"->{box(9,3,6,12);drawArc(color,0f,180f,false,p(5,5),Size(14*u,14*u),style=androidx.compose.ui.graphics.drawscope.Stroke(w)); l(12,19,12,22)}
            "play"->tri(6,3,9)
            "pause"->{box(5,4,5,16,true);box(14,4,5,16,true)}
            "stop"->box(5,5,14,14,true)
            "record"->drawCircle(color,7.5f*u)
            "start"->{l(5,5,5,19,2.6f);drawPath(Path().apply{moveTo(19*u,4*u);lineTo(8*u,12*u);lineTo(19*u,20*u);close()},color)}
            "end"->{tri(5,5,7);l(19,5,19,19,2.6f)}
            "import","export"->{l(4,15,4,20);l(4,20,20,20);l(20,20,20,15);l(12,3,12,15)
                val y=if(icon=="export") 3 else 15;l(7,9,12,y);l(17,9,12,y)}
            "undo","redo"->{val a=if(icon=="undo") 1 else -1
                val x=12-9*a;l(x,10,x+5*a,5);l(x,10,x+5*a,15);l(x,10,12,10)
                drawPath(Path().apply {moveTo(12*u,10*u);quadraticTo((12+8*a)*u,10*u,(12+9*a)*u,19*u)},color,style=androidx.compose.ui.graphics.drawscope.Stroke(w))}
            "copy"->{box(8,8,13,13);l(4,16,4,4);l(4,4,16,4)}
            "split"->{ring(6,6,3f);ring(6,18,3f);l(8,8,20,20);l(8,16,20,4)}
            "delete"->{l(4,6,20,6);l(9,3,15,3);l(6,6,7,21);l(7,21,17,21);l(17,21,18,6);l(10,10,10,17);l(14,10,14,17)}
            "save"->{box(4,3,16,18);box(8,12,8,9);l(9,7,15,7)}
            "more"->for(i in 0..2) drawCircle(color,1.65f*u,p(5+7*i,12))
            "check"->{l(4,12,10,18);l(10,18,20,6)}
            "close"->{l(6,6,18,18);l(6,18,18,6)}
            "edit"->{l(4,16,17,3);l(17,3,21,7);l(21,7,8,20);l(8,20,3,21);l(3,21,4,16);l(14,6,18,10)}
            "help"->{ring(12,12,9f);drawArc(color,180f,260f,false,p(9,6),Size(6*u,6*u),style=androidx.compose.ui.graphics.drawscope.Stroke(w));l(12,12,12,13);drawCircle(color,1.2f*u,p(12,17))}
            "mix"->{l(4,7,7,7);ring(10,7,2.5f);l(13,7,20,7);l(4,17,12,17);ring(15,17,2.5f);l(18,17,20,17)}
            "wave"->{l(3,10,3,14);l(8,5,8,19);l(13,2,13,22);l(18,7,18,17);l(22,10,22,14)}
        }
    }
}
@Composable fun Btn(icon:String,desc:String,text:String="",color:Color=skin.ink,bg:Color=Color.Transparent,
                    enabled:Boolean=true,height:Int=46,sz:Int=21,onClick:()->Unit) {
    val fg=if(enabled) color else color.copy(alpha=0.3f)
    Row(Modifier.height(height.dp).widthIn(min=height.dp).clip(RoundedCornerShape((height*0.31).dp))
        .background(if(enabled) bg else bg.copy(alpha=bg.alpha*0.35f)).semantics{contentDescription=desc}
        .clickable(enabled=enabled,onClick=onClick).padding(horizontal=if(text=="") 0.dp else 15.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        if(icon!="") Sign(icon,fg,sz)
        if(text!="") { if(icon!="") Spacer(Modifier.width(8.dp)); T(text,14,fg,FontWeight.SemiBold) }
    }
}
@Composable fun Brand() {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Sign("logo",skin.accent,34); Spacer(Modifier.width(9.dp))
        T("SLAP",23,skin.ink,FontWeight.Black,spacing=1.2)
    }
}
@Composable fun RulerArt(modifier:Modifier,style:Skin=skin,seed:Int=1) {
    Canvas(modifier) {
        val w=size.width; val h=size.height
        for(i in 0..34) {
            val p=Path()
            val f=i/34f
            for(k in 0..152) {
                val x=k/152f
                val a=(0.24+0.76*sin(PI*x)).toFloat()
                val amp=(sin(8*x+f*3.1+seed*0.6)*0.22+cos(14*x-f*2.7)*0.13+sin(21*x-f*1.0)*0.07)*a
                val y=h*(0.5+(f-0.5)*0.26+amp)
                if(k==0)p.moveTo(0f,y.toFloat()) else p.lineTo(x*w,y.toFloat())
            }
            drawPath(p,lerp(style.beat,style.accent,f).copy(alpha=0.25f+0.47f*f),
                style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
    }
}
