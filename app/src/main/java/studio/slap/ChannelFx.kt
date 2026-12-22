package studio.slap

import kotlin.math.*

/** Normalized biquad. The editor plots the same response as the DSP. */
class Coeff(val b0:Double=1.0,val b1:Double=0.0,val b2:Double=0.0,val a1:Double=0.0,val a2:Double=0.0) {
    fun response(hz:Double):Double {
        val w=2*PI*hz/RATE
        val c=cos(w);val d=cos(2*w)
        fun energy(a:Double,b:Double,z:Double)=a*a+b*b+z*z+2*((a*b+b*z)*c+a*z*d)
        return 10*log10(max(1e-20,energy(b0,b1,b2))/max(1e-20,energy(1.0,a1,a2)))
    }
}
fun Equalizer.curve(i:Int):Coeff {
    if(!on) return Coeff()
    if(i==0 && cut<20f) return Coeff()
    val band=if(i==0) Band(cut,0f,.7071068f) else bands[i-1]
    if(i>0 && abs(band.db)<.001f) return Coeff()
    val w=2*PI*band.hz/RATE
    val c=cos(w); val s=sin(w)
    val a=10.0.pow(band.db/40.0)
    val alpha=s/(2*band.q)
    fun coeff(x:Double,y:Double,z:Double,p:Double,q:Double,r:Double)=Coeff(x/p,y/p,z/p,q/p,r/p)
    if(i==0) return coeff((1+c)/2,-1-c,(1+c)/2,1+alpha,-2*c,1-alpha)
    val t=sqrt(2*a)*s
    val plus=a+1;val minus=a-1
    return when(i) {
        1 -> coeff(a*(plus-minus*c+t),2*a*(minus-plus*c),a*(plus-minus*c-t),
            plus+minus*c+t,-2*(minus+plus*c),plus+minus*c-t)
        4 -> coeff(a*(plus+minus*c+t),-2*a*(minus+plus*c),a*(plus+minus*c-t),
            plus-minus*c+t,2*(minus-plus*c),plus-minus*c-t)
        else -> coeff(1+alpha*a,-2*c,1-alpha*a,1+alpha/a,-2*c,1-alpha/a)
    }
}
private class Biquad {
    private var l1=0.0;private var l2=0.0;private var r1=0.0;private var r2=0.0
    private var b0=1.0;private var b1=0.0;private var b2=0.0;private var a1=0.0;private var a2=0.0
    private var target=Coeff()
    private var fade=0
    fun set(c:Coeff,initial:Boolean) {
        target=c
        fade=if(initial)0 else 240
        if(initial) {b0=c.b0;b1=c.b1;b2=c.b2;a1=c.a1;a2=c.a2}
    }
    fun clear(){l1=0.0;l2=0.0;r1=0.0;r2=0.0}
    fun process(b:FloatArray,n:Int) {
        if(fade==0 && b0==1.0 && b1==0.0 && b2==0.0 && a1==0.0 && a2==0.0){clear();return}
        for(i in 0 until n) {
            if(fade>0) {
                val k=1.0/fade--
                b0+=(target.b0-b0)*k;b1+=(target.b1-b1)*k;b2+=(target.b2-b2)*k
                a1+=(target.a1-a1)*k;a2+=(target.a2-a2)*k
            }
            val j=2*i
            val l=b[j].toDouble();val r=b[j+1].toDouble()
            val u=l*b0+l1;val v=r*b0+r1
            l1=l*b1-u*a1+l2;l2=l*b2-u*a2
            r1=r*b1-v*a1+r2;r2=r*b2-v*a2
            b[j]=u.toFloat();b[j+1]=v.toFloat()
        }
        if(abs(l1)+abs(l2)+abs(r1)+abs(r2)<1e-24)clear()
    }
}

/** Stereo early reflections and an eight-line, damped, orthogonal feedback network. */
class Room {
    private val lengths=intArrayOf(1259,1423,1613,1789,1987,2213,2447,2719)
    private val line=Array(8){FloatArray(lengths[it])}
    private val pos=IntArray(8)
    private val out=FloatArray(8)
    private val feedback=FloatArray(8)
    private val earlyL=FloatArray(16384)
    private val earlyR=FloatArray(16384)
    private var cursor=0
    private var roll=0f
    private var cut=0f
    private var delay=0f
    private var lowL=0f;private var lowR=0f
    private var prior:Space?=null
    private var amount=0f
    private var width=1f
    private var smooth=0
    fun clear() {
        for(a in line) a.fill(0f)
        out.fill(0f);pos.fill(0);earlyL.fill(0f);earlyR.fill(0f)
        lowL=0f;lowR=0f;cursor=0;prior=null;amount=0f;smooth=0
    }
    fun process(b:FloatArray,n:Int,s:Space) {
        val mix=if(s.on)s.wet*.01f else 0f
        val target=s.predelay*48f
        if(s!=prior) {
            for(k in 0..7) feedback[k]=10.0.pow(-3.0*lengths[k]/(RATE*s.time)).toFloat()
            roll=(1-exp(-2*PI*s.tone/RATE)).toFloat()
            cut=(1-exp(-2*PI*s.low/RATE)).toFloat()
            if(prior==null){amount=mix;delay=target;width=s.width*.01f}
            else smooth=960
            prior=s
        }
        for(i in 0 until n) {
            if(smooth>0) {
                val q=1f/smooth--
                amount+=(mix-amount)*q;delay+=(target-delay)*q;width+=(s.width*.01f-width)*q
            }
            val j=i*2
            val l=b[j];val r=b[j+1]
            lowL+=cut*(l-lowL);lowR+=cut*(r-lowR)
            earlyL[cursor]=l-lowL;earlyR[cursor]=r-lowR
            val p=(cursor-delay.roundToInt()) and 16383
            val left=earlyL[p]+.41f*earlyR[(p-347) and 16383]-.22f*earlyL[(p-787) and 16383]
            val right=earlyR[p]+.38f*earlyL[(p-457) and 16383]-.27f*earlyR[(p-941) and 16383]
            var sum=0f
            for(k in 0..7) {
                val v=out[k]+roll*(line[k][pos[k]]-out[k])
                out[k]=if(abs(v)<1e-20f)0f else v
                sum+=out[k]
            }
            val mean=.25f*sum
            for(k in 0..7) {
                val src=if(k and 1==0)left else right
                val polarity=if(k and 2==0).31f else -.31f
                val at=pos[k]
                line[k][at]=src*polarity+(mean-out[k])*feedback[k]
                pos[k]=if(at+1==lengths[k])0 else at+1
            }
            val early1=.42f*earlyL[(p-571) and 16383]+.24f*earlyR[(p-857) and 16383]
            val early2=.42f*earlyR[(p-673) and 16383]+.24f*earlyL[(p-1031) and 16383]
            val a=early1+.56f*(out[0]+out[1]-out[4]-out[6])
            val d=early2+.56f*(out[2]+out[3]-out[5]-out[7])
            val mid=(a+d)*.5f
            val side=(a-d)*.5f*width
            b[j]=l*(1-amount)+(mid+side)*amount
            b[j+1]=r*(1-amount)+(mid-side)*amount
            cursor=(cursor+1) and 16383
        }
    }
}

class ChannelDsp {
    private val filters=Array(5){Biquad()}
    private val room=Room()
    private var lastEq:Equalizer?=null
    private var lastRoom:Space?=null
    private var remaining=0
    private var previousLeft=-1f
    private var previousRight=-1f
    private var prevBypass=false
    private var wasSilent=true
    var peakL=0f;var peakR=0f
    private val dryEq=Equalizer()
    private val dryRoom=Space()
    fun clear() {
        filters.forEach{it.clear()};room.clear();lastEq=null;lastRoom=null
        previousLeft=-1f;previousRight=-1f;remaining=0;peakL=0f;peakR=0f;wasSilent=true
    }
    fun active()=remaining>0
    fun run(b:FloatArray,n:Int,ch:Strip,audible:Boolean,input:Boolean) {
        val eq=if(ch.bypass) dryEq else ch.eq
        val rev=if(ch.bypass) dryRoom else ch.space
        if(input)remaining=rev.tail+if(eq.on)RATE/16 else 0
        else remaining=max(0,remaining-n)
        if(eq!=lastEq) {
            for(i in 0..4) filters[i].set(eq.curve(i),lastEq==null || wasSilent)
            lastEq=eq
        }
        if(rev!=lastRoom && lastRoom?.on==true && !rev.on)room.clear()
        if(wasSilent && input && lastRoom?.on==true)room.clear()
        lastRoom=rev
        if(ch.bypass!=prevBypass) { filters.forEach{it.clear()};prevBypass=ch.bypass }
        if(!input && wasSilent && remaining==0) {peakL=0f;peakR=0f;return}
        for(f in filters)f.process(b,n)
        if(rev.on)room.process(b,n,rev)
        val g=if(!audible || ch.mute)0f else ch.gain
        val left=g*min(1f,1f-ch.pan);val right=g*min(1f,1f+ch.pan)
        if(previousLeft<0 || wasSilent){previousLeft=left;previousRight=right}
        var lPeak=0f;var rPeak=0f
        for(i in 0 until n) {
            val t=min(1f,(i+1)/min(n,160).toFloat())
            val j=i*2
            b[j]*=previousLeft+t*(left-previousLeft)
            b[j+1]*=previousRight+t*(right-previousRight)
            lPeak=max(lPeak,abs(b[j]));rPeak=max(rPeak,abs(b[j+1]))
        }
        previousLeft=left;previousRight=right
        peakL=lPeak;peakR=rPeak
        wasSilent=!input && remaining==0
        if(wasSilent)filters.forEach{it.clear()}
    }
}
