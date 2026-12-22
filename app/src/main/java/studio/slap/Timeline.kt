package studio.slap

import android.content.Context
import android.graphics.*
import android.view.*
import androidx.compose.ui.graphics.Color as Tone
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import kotlin.math.*

// This view is constructed by AndroidView with a live session, never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
class Timeline(context:Context,val st:Studio):View(context) {
    private val d=resources.displayMetrics.density
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private val semibold=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val num=Typeface.create("monospace",Typeface.NORMAL)
    private var p=palettes[0]
    private var song=st.song!!
    private val ruler=45*d
    private val left get()=when {width<540*d -> 117*d; width<880*d -> 160*d; else->204*d}
    private val h get()=if(width>=880*d) 138*d else 148*d
    private val scale get()=st.zoom*d/RATE
    private val viewFrames get()=((width-left)/scale).toInt().coerceAtLeast(1)
    private val trackWidth get()=width-left
    private val maxScroll get()=min(LIMIT-viewFrames/2,song.end+max(120*RATE,viewFrames/2)).coerceAtLeast(0)
    private var drawRows=emptyList<Row>()
    private var lastLayout:List<Lane>?=null
    private var heightSum=0f
    private val lineData=FloatArray(65536)
    private val shade=Path()
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private class Row(val idx:Int,val y:Float,val size:Float,val layers:List<List<Clip>>)
    private enum class Drag { NONE, HEADER, MIX, RULER, PAN, MOVE, LEFT, RIGHT, ZOOM, ADD, IMPORT }
    private var drag=Drag.NONE
    private var downX=0f;private var downY=0f
    private var anchor=0;private var top=0f
    private var dragRow=-1
    private var held:Clip?=null
    private var before:Song?=null
    private var moved=false
    private var tapped=0L
    private var tapId=""
    private var pinch=0f
    private var pinchZoom=0f
    private var pinchFrame=0f
    private var head=0
    private var scroll=0
    private var selected:String?=null
    private var offset=0f
    private var mode=Mode.IDLE
    private var meter=0f
    private var zoom=0f
    private var prevWidth=0
    private var prevRecord=-1
    fun refresh(skin:Skin,s:Song,playhead:Int,first:Int,z:Float,id:String?,dy:Float,m:Mode,l:Float) {
        p=skin;song=s;head=playhead;scroll=first;selected=id;mode=m;meter=l;zoom=z
        layoutRows()
        val limit=max(0f,heightSum+76*d+ruler-height)
        offset=dy.coerceIn(0f,limit)
        if(dy!=offset) post{if(st.vertical==dy)st.vertical=offset}
        invalidate()
    }
    private fun layoutRows() {
        val active=if(mode==Mode.RECORD) st.recordLane else -1
        if(lastLayout===song.lanes && prevWidth==width && prevRecord==active) return
        prevWidth=width;prevRecord=active;lastLayout=song.lanes
        var y=0f
        drawRows=song.lanes.mapIndexed { i,lane->
            val stacks=mutableListOf<MutableList<Clip>>(mutableListOf())
            for(c in lane.clips.sortedBy{it.start}) {
                val slot=stacks.firstOrNull{it.isEmpty()||it.last().end<=c.start}
                if(slot!=null) slot.add(c) else stacks.add(mutableListOf(c))
            }
            if(i==active && lane.clips.any{it.end>st.recordStart}) stacks.add(mutableListOf())
            val ht=max(h,stacks.size*84*d)
            val row=Row(i,y,ht,stacks)
            y+=ht;row
        }
        heightSum=y
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        layoutRows()
        post { st.canvasDp=trackWidth/d; if(st.follow)st.reveal();invalidate() }
    }
    private fun x(frame:Int) = left+(frame-scroll)*scale
    private fun frame(x:Float) = scroll+((x-left)/scale).roundToInt()
    private fun rowAt(y:Float)=drawRows.firstOrNull{ y>=ruler+it.y-offset && y<ruler+it.y+it.size-offset }
    private fun Canvas.fill(a:Float,b:Float,c:Float,e:Float,color:Tone,r:Float=0f) {
        brush.color=color.toArgb();brush.style=Paint.Style.FILL
        if(r==0f) drawRect(a,b,c,e,brush) else drawRoundRect(a,b,c,e,r*d,r*d,brush)
    }
    private fun Canvas.label(msg:String,x:Float,y:Float,c:Tone,size:Float=13f,face:Typeface=semibold,align:Paint.Align=Paint.Align.LEFT) {
        brush.color=c.toArgb();brush.textSize=size*d;brush.typeface=face;brush.style=Paint.Style.FILL;brush.textAlign=align
        drawText(msg,x,y,brush)
    }
    private fun Canvas.center(msg:String,x:Float,y:Float,c:Tone,size:Float=13f) = label(msg,x,y,c,size,semibold,Paint.Align.CENTER)
    private fun Canvas.line(x:Float,y:Float,a:Float,b:Float,c:Tone,w:Float=1f) {
        brush.color=c.toArgb();brush.strokeWidth=d*w;drawLine(x,y,a,b,brush)
    }
    override fun onDraw(canvas:Canvas)=with(canvas) {
        val w=width.toFloat(); val bottom=height.toFloat()
        fill(0f,0f,w,bottom,p.bg)
        val rec=mode==Mode.RECORD
        val anySolo=song.lanes.any{it.solo}
        save();clipRect(0f,ruler,w,bottom)
        for(row in drawRows) {
            val y=ruler+row.y-offset
            if(y+row.size<ruler || y>bottom) continue
            val l=song.lanes[row.idx]
            val active=song.armed==row.idx
            if(active) fill(left,y,w,y+row.size,p.accent.copy(alpha=0.034f))
            line(0f,y+row.size,w,y+row.size,p.line)
            drawHeader(row,l,y,active)
        }
        val more=ruler+heightSum-offset
        if(more<bottom) {
            fill(12*d,more+14*d,left-12*d,more+59*d,p.layer,12f)
            center(if(left<135*d) "+ Вокал" else "+  Дорожка",left/2,more+41*d,p.accent)
        }
        restore()
        fill(0f,0f,w,ruler,p.panel)
        label("ДОРОЖКИ",14*d,28*d,p.sub,11f)
        save();clipRect(left,0f,w,bottom)
        val bar=RATE*240.0/song.bpm
        val barPx=bar*scale
        var mult=1
        while(barPx*mult<65*d && mult<65536) mult*=2
        val step=bar*mult
        val first=(scroll/step).toInt()
        for(i in first..first+ceil(trackWidth/(step*scale)).toInt()+1) {
            val frame=(step*i).roundToInt()
            val a=x(frame)
            line(a,0f,a,bottom,p.ink.copy(alpha=0.105f))
            label((i*mult+1).toString(),a+7*d,18*d,p.ink,12f)
            label(clock(frame,true),a+7*d,34*d,p.sub,10f,num)
            val div=if(barPx>110*d) 4 else 2
            for(k in 1 until div) {
                val xx=a+(step*scale*k/div).toFloat()
                line(xx,ruler-6*d,xx,bottom,p.ink.copy(alpha=.046f))
            }
        }
        line(left,ruler,w,ruler,p.line)
        clipRect(left,ruler,w,bottom)
        for(row in drawRows) {
            val y=ruler+row.y-offset
            if(y+row.size<ruler || y>bottom) continue
            val l=song.lanes[row.idx]
            val dim=l.mute || (anySolo && !l.solo)
            val rowH=row.size/row.layers.size
            for((k,layer) in row.layers.withIndex()) for(c in layer) {
                val color=if(l.voice) p.vocal else p.beat
                val source=st.assets[c.file]?:continue
                drawClip(busTag(l.route(c))+"  ·  "+c.name,c.start,c.length,c.offset,c.attack,c.release,c.gain,y+k*rowH,rowH,
                    if(dim) lerp(color,p.bg,0.55f) else color,c.id==selected,source,null)
            }
            if(rec && row.idx==st.recordLane) {
                val t=st.engine?.take
                if(t!=null) drawClip("REC",st.recordStart,max(0,t.captured-max(0,t.skip)),0,0,0,t.previewGain,
                    y+row.size-rowH,rowH,p.rec,false,null,t)
            } else if(l.clips.isEmpty() && left>110*d && trackWidth>210*d) {
                val message=if(l.voice)"Запись вокала" else "+   Импорт бита"
                val mid=left+trackWidth/2
                if(!l.voice) fill(mid-87*d,y+row.size/2-22*d,mid+87*d,y+row.size/2+22*d,p.wash,13f)
                center(message,mid,y+row.size/2+5*d,if(l.voice)p.sub else p.accent,14f)
            }
        }
        restore()
        line(left,0f,left,bottom,p.line)
        val xx=x(head)
        if(xx>=left-1 && xx<=w+1) {
            val color=if(rec)p.rec else p.ink
            line(xx,0f,xx,bottom,p.bg.copy(alpha=.55f),4f)
            line(xx,0f,xx,bottom,color,1.8f)
            fill(xx-6*d,0f,xx+6*d,12*d,color,2f)
            shade.reset();shade.moveTo(xx-6*d,10*d);shade.lineTo(xx+6*d,10*d)
            shade.lineTo(xx,18*d);shade.close();brush.color=color.toArgb();drawPath(shade,brush)
        }
    }
    private fun Canvas.drawHeader(row:Row,l:Lane,y:Float,active:Boolean) {
        val c=if(l.voice) p.vocal else p.beat
        val narrow=left<130*d
        val rec=mode==Mode.RECORD && row.idx==st.recordLane
        fill(0f,y,left,y+row.size-1,if(active)p.wash else p.panel)
        if(active || rec) fill(0f,y,3.5f*d,y+row.size,if(rec)p.rec else c)
        val pad=if(narrow)10*d else 15*d
        save();clipRect(pad,y,left-9*d,y+43*d)
        label(if(narrow && !l.voice && l.name=="Инструментал")"Бит" else l.name,pad,y+28*d,if(rec)p.rec else p.ink,if(narrow)13f else 15f)
        restore()
        val size=36*d
        for(i in 0..1) {
            val on=if(i==0)l.mute else l.solo
            val a=pad+i*46*d
            val tone=if(i==0)p.rec else p.accent
            fill(a,y+44*d,a+size,y+80*d,if(on)tone else p.layer,10f)
            center(if(i==0)"M" else "S",a+size/2,y+67*d,if(on)p.on else p.sub,14f)
        }
        if(!narrow) {
            val label=if(rec)"REC" else "${(l.volume*100).roundToInt()}%"
            label(label,left-pad,y+67*d,if(rec)p.rec else c,12f,semibold,Paint.Align.RIGHT)
        } else center("${(l.volume*100).roundToInt()}%",left/2,y+134*d,p.sub,11f)
        val slider=y+106*d
        val v=pad+(left-pad*2)*l.volume/2f
        fill(pad,slider-2*d,left-pad,slider+2*d,p.layer,2f)
        fill(pad,slider-2*d,v,slider+2*d,c,2f)
        brush.color=c.toArgb();drawCircle(v,slider,6.6f*d,brush)
    }
    private fun Canvas.drawClip(name:String,start:Int,len:Int,at:Int,fi:Int,fo:Int,gain:Float,y:Float,ht:Float,
                                c:Tone,active:Boolean,source:Source?,live:Take?) {
        val a=x(start);val b=max(a+4*d,x(start+len))
        if(b<left || a>width) return
        val top=y+6*d;val end=y+ht-6*d
        val x0=max(left,a);val x1=min(width.toFloat(),b)
        val bg=lerp(p.bg,c,if(active) .26f else .145f)
        fill(a,top,b,end,bg,9f)
        brush.color=c.copy(alpha=if(active)1f else .4f).toArgb()
        brush.strokeWidth=if(active)2*d else d;brush.style=Paint.Style.STROKE
        drawRoundRect(a,top,b,end,9*d,9*d,brush);brush.style=Paint.Style.FILL
        save();clipRect(x0,top,x1,end)
        label(name,x0+11*d,top+18*d,c,12f)
        val mid=(top+end+19*d)/2f
        val amp=(end-top-30*d)*.49f
        val step=max(1f,1.55f*d)
        val frames=max(1,(step/scale).toInt())
        var pos=x0
        var k=0
        while(pos<x1 && k<lineData.size-4) {
            val delta=((pos-a)/scale).toInt().coerceAtLeast(0)
            val v=source?.peak(at+delta,frames)?:live?.preview(delta,frames)?:0f
            val env=min(1f,min(if(fi==0)1f else delta.toFloat()/fi,if(fo==0)1f else (len-delta).toFloat()/fo))
            val height=max(.65f*d,amp*sqrt((v*gain*env).coerceIn(0f,1f)))
            lineData[k++]=pos;lineData[k++]=mid-height;lineData[k++]=pos;lineData[k++]=mid+height
            pos+=step
        }
        brush.color=c.toArgb();brush.strokeWidth=step*.8f; drawLines(lineData,0,k,brush)
        if(fi>0) line(a,end,a+fi*scale,top,c)
        if(fo>0) line(b,end,b-fo*scale,top,c)
        if(active && b-a>12*d) {
            fill(a+2*d,mid-13*d,a+6*d,mid+13*d,p.ink,2f)
            fill(b-6*d,mid-13*d,b-2*d,mid+13*d,p.ink,2f)
        }
        restore()
    }
    private fun adjustVolume(x:Float) {
        val i=dragRow
        if(i<0) return
        val pad=if(left<130*d)10*d else 15*d
        val value=((x-pad)/(left-2*pad)*2).coerceIn(0f,2f)
        st.update(st.song!!.lane(i){it.copy(volume=value)})
    }
    private fun pan(dy:Float) {
        st.vertical=(top-dy).coerceIn(0f,max(0f,heightSum+76*d+ruler-height))
    }
    private fun zoomSpan(e:MotionEvent)=hypot(e.getX(1)-e.x,e.getY(1)-e.y)
    override fun performClick():Boolean {
        super.performClick()
        if(!st.running) st.panel=if(st.song?.find(st.selected)!=null) Panel.CLIP else Panel.LANE
        return true
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        val x=e.x;val y=e.y
        val dx=x-downX;val dy=y-downY
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX=x;downY=y;anchor=scroll;top=offset;moved=false;held=null;before=st.song
                val row=rowAt(y)
                dragRow=row?.idx?:-1
                val ry=if(row!=null) y-ruler-row.y+offset else 0f
                drag=when {
                    y<ruler && x>=left && !st.recording -> Drag.RULER
                    y<ruler -> Drag.NONE
                    x<left && row!=null && ry in (86*d)..(126*d) && !st.recording -> Drag.MIX
                    x<left && row!=null -> Drag.HEADER
                    x<left && y-ruler+offset-heightSum in (10*d)..(64*d) -> Drag.ADD
                    x<left -> Drag.PAN
                    st.running -> Drag.PAN
                    row==null -> Drag.PAN
                    else -> {
                        val j=(ry*row.layers.size/row.size).toInt().coerceIn(0,row.layers.lastIndex)
                        val clips=row.layers[j]
                        val clip=clips.lastOrNull{ x>=this.x(it.start) && x<=max(this.x(it.end),this.x(it.start)+4*d) }
                        held=clip
                        if(clip!=null) {
                            val pad=min(18*d,(this.x(clip.end)-this.x(clip.start))*.24f)
                            when {
                                x-this.x(clip.start)<pad -> Drag.LEFT
                                this.x(clip.end)-x<pad -> Drag.RIGHT
                                else -> Drag.MOVE
                            }
                        } else if(!song.lanes[row.idx].voice && song.lanes[row.idx].clips.isEmpty() &&
                            abs(x-(left+width)/2)<93*d && abs(ry-row.size/2)<25*d) Drag.IMPORT else Drag.PAN
                    }
                }
                if(drag==Drag.RULER) st.seek(frame(x))
            }
            MotionEvent.ACTION_POINTER_DOWN -> if(e.pointerCount==2) {
                if(drag in listOf(Drag.MIX,Drag.MOVE,Drag.LEFT,Drag.RIGHT) && moved) before?.let{st.update(it)}
                drag=Drag.ZOOM;pinch=max(1f,zoomSpan(e));pinchZoom=st.zoom
                pinchFrame=frame((e.x+e.getX(1))/2f).toFloat()
            }
            MotionEvent.ACTION_MOVE -> {
                if(abs(dx)>slop || abs(dy)>slop) moved=true
                if(drag==Drag.ZOOM && e.pointerCount>=2) {
                    val focus=(e.x+e.getX(1))/2
                    st.zoom=(pinchZoom*zoomSpan(e)/pinch).coerceIn(0.08f,1500f)
                    st.scroll=(pinchFrame-(focus-left)/scale).roundToInt().coerceIn(0,maxScroll)
                    st.follow=false
                } else if(moved) when(drag) {
                    Drag.RULER -> st.seek(frame(x.coerceIn(left,width.toFloat())))
                    Drag.PAN,Drag.HEADER,Drag.IMPORT,Drag.ADD -> {
                        if(downX>=left) {
                            st.follow=false
                            st.scroll=(anchor-(dx/scale).toInt()).coerceIn(0,maxScroll)
                        }
                        pan(dy)
                    }
                    Drag.MIX -> adjustVolume(x)
                    Drag.MOVE,Drag.LEFT,Drag.RIGHT -> {
                        val c=held?:return true
                        val s=before?:return true
                        val delta=(dx/scale).roundToInt()
                        val changed=when(drag) {
                            Drag.LEFT -> c.trimLeft(c.start+delta)
                            Drag.RIGHT -> c.trimRight(c.end+delta,st.assets[c.file]?.frames?:c.offset+c.length)
                            else -> c.copy(start=(c.start+delta).coerceIn(0,LIMIT-c.length))
                        }
                        st.selected=c.id
                        val dst=if(drag==Drag.MOVE) rowAt(y)?.idx?:dragRow else dragRow
                        val result=if(dst!=dragRow) s.lane(dragRow){it.copy(clips=it.clips-c)}.lane(dst){it.copy(clips=it.clips+changed)}
                        else s.clip(c.id){changed}
                        st.update(result.copy(armed=dst))
                    }
                    else -> {}
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if(drag in listOf(Drag.MIX,Drag.MOVE,Drag.LEFT,Drag.RIGHT)) before?.let{st.update(it)}
                drag=Drag.NONE
            }
            MotionEvent.ACTION_UP -> {
                when(drag) {
                    Drag.RULER -> st.seek(frame(x.coerceIn(left,width.toFloat())))
                    Drag.PAN -> if(!moved && !st.recording && x>=left) {
                        if(dragRow>=0) st.arm(dragRow)
                        st.selected=null;st.seek(frame(x))
                    }
                    Drag.HEADER -> if(!moved && !st.recording) {
                        val row=drawRows.getOrNull(dragRow)?:return true
                        val relative=y-ruler-row.y+offset
                        val lane=song.lanes[row.idx]
                        val pad=if(left<130*d)10*d else 15*d
                        when {
                            relative in 40*d..84*d && x<pad+41*d -> st.commit(song.lane(row.idx){it.copy(mute=!lane.mute)})
                            relative in 40*d..84*d && x<pad+88*d -> st.commit(song.lane(row.idx){it.copy(solo=!lane.solo)})
                            else -> {
                                val repeat=st.song?.armed==row.idx
                                st.arm(row.idx)
                                if(!st.running && (repeat || e.eventTime-e.downTime>440)) st.panel=Panel.LANE
                            }
                        }
                    }
                    Drag.MIX -> { adjustVolume(x);st.commit(st.song!!,before) }
                    Drag.ADD -> if(!moved) st.add()
                    Drag.IMPORT -> if(!moved) st.pick()
                    Drag.MOVE,Drag.LEFT,Drag.RIGHT -> {
                        val clip=held?:return true
                        if(moved) st.commit(st.song!!,before)
                        else {
                            st.arm(dragRow);st.selected=clip.id
                            if(clip.id==tapId && e.eventTime-tapped<ViewConfiguration.getDoubleTapTimeout()+70) {
                                performClick();tapId=""
                            } else { tapId=clip.id; tapped=e.eventTime }
                        }
                    }
                    Drag.ZOOM -> st.save()
                    else -> {}
                }
                drag=Drag.NONE
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}
