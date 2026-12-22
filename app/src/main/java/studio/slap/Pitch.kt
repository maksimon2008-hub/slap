package studio.slap

import kotlin.math.*
import java.nio.ShortBuffer

/** Pitch analysis of already recorded monophonic material. Index in 48 kHz frames.
 * A symmetric read window needs no transport delay or destructive rendering.
 */
class PitchReader {
    private val wave=FloatArray(350)
    private val difference=DoubleArray(139)
    private val cost=DoubleArray(139)
    private val output=FloatArray(8192)
    private var next=-1
    private var remaining=0
    private var phase=0.0
    private var period=0.0
    private var stepPeriod=0.0
    private var ratio=1.0
    private var stepRatio=0.0
    private var wet=0.0
    private var stepWet=0.0
    private var held=-1
    private var previousNote=-1.0
    private var confidence=0.0
    private var elapsed=0
    var pitch=-1f
        private set
    var target=-1
        private set
    fun clear() {
        next=-1;remaining=0;phase=0.0;period=0.0;ratio=1.0;wet=0.0;held=-1
        previousNote=-1.0;elapsed=0;pitch=-1f;target=-1
    }
    private fun detect(src:Source,lo:Int,hi:Int,frame:Int,range:Int):Double {
        val minimum=when(range){1->59;2->122;else->65}
        val maximum=when(range){1->395;2->1100;else->930}
        val step=src.channels
        val b=src.pcm
        val maxLag=8000/minimum+1
        val count=if(range==2) 146 else 194
        val size=count+maxLag+2
        if(hi-lo<size*6) return 0.0
        var pos=(frame-size*3).coerceIn(lo,hi-size*6)*step
        var mean=0.0
        var energy=0.0
        // Box prefilter before decimation. First channel is the reference for stereo.
        for(k in 0 until size) {
            var sum=0
            repeat(6){sum+=b.get(pos).toInt();pos+=step}
            val v=sum/6f
            mean+=v;energy+=v*v;wave[k]=v
        }
        if(energy-mean*mean/size<4.0*size) return 0.0
        var acc=0.0
        val low=max(3,8000/maximum)
        var best=0
        var score=1.0
        cost[0]=1.0
        for(lag in 1..maxLag+1) {
            var sum=0.0
            val begin=(maxLag+1-lag)/2
            for(k in begin until begin+count) {
                val d=wave[k]-wave[k+lag]
                sum+=d*d
            }
            difference[lag]=sum
            acc+=sum
            cost[lag]=if(acc>0)sum*lag/acc else 1.0
            val m=lag-1
            if(m>=low && cost[m]<=cost[m-1] && cost[m]<cost[lag]) {
                if(cost[m]<score){score=cost[m];best=m}
                if(score<.145) break
            }
        }
        if(best==0 || score>.31) return 0.0
        val l=difference[best-1];val m=difference[best];val r=difference[best+1]
        val shift=if(l+r-2*m>0) (.5*(l-r)/(l+r-2*m)).coerceIn(-.5,.5) else 0.0
        var per=(best+shift)*6.0
        // Refine at the original rate for short periods and high notes.
        val center=per.roundToInt()
        val base=(frame-210-center/2).coerceIn(lo,hi-center-425)
        for(j in -1..1) {
            var diff=0.0
            var k=base*step
            val delta=(center+j)*step
            repeat(210){
                val z=b.get(k).toDouble()-b.get(k+delta)
                diff+=z*z;k+=step*2
            }
            difference[j+1]=diff
        }
        val denom=difference[0]+difference[2]-2*difference[1]
        if(denom>0) per=center+(.5*(difference[0]-difference[2])/denom).coerceIn(-.9,.9)
        confidence=((.31-score)/.17).coerceIn(0.0,1.0)
        return if(RATE/per in minimum.toDouble()..maximum.toDouble()) per else 0.0
    }
    private fun analyse(src:Source,lo:Int,hi:Int,index:Int,t:Tuning) {
        remaining=480
        val found=detect(src,lo,hi,index+240,t.range)
        if(found<=0.0) {
            stepWet=-wet/480;stepRatio=(1-ratio)/480;stepPeriod=0.0
            target=-1;pitch=-1f;held=-1;elapsed=0;previousNote=-1.0
            return
        }
        val note=69+12*log2(RATE/found/t.reference)
        val change=previousNote<0 || abs(note-previousNote)>2.0
        val filtered=if(change) note else previousNote*.18+note*.82
        previousNote=filtered
        var chosen=filtered.roundToInt()
        var best=Double.MAX_VALUE
        for(i in chosen-7..chosen+7) {
            if(!t.allowed(i)) continue
            val d=abs(i-filtered)
            if(d<best){best=d;chosen=i}
        }
        if(!change && held>=0 && t.allowed(held) && abs(filtered-held)<best+.16) chosen=held
        if(chosen!=held || change) elapsed=0 else elapsed+=10
        held=chosen
        pitch=filtered.toFloat();target=chosen
        val ease=(elapsed/175.0).coerceIn(0.0,1.0)*t.human/100.0
        val amount=t.amount/100.0*(1.0-.82*ease)
        val delta=((chosen-filtered)*amount).coerceIn(-6.0,6.0)
        val wanted=2.0.pow(delta/12)
        val k=if(t.speed<.5f) 1.0 else 1.0-exp(-10.0/t.speed)
        if(change || period<1.0 || wet<.0001) {
            period=found;phase=0.0;ratio=if(t.speed<.5f) wanted else 1.0
        }
        stepRatio=(wanted-ratio)*k/480
        stepPeriod=(found-period)/480
        stepWet=(confidence-wet)/480
    }
    private fun sample(b:ShortBuffer,x:Double,stride:Int,ch:Int):Float {
        val n=x.toInt()
        val k=n*stride+ch
        val a=b.get(k).toFloat()
        return a+(b.get(k+stride)-a)*(x-n).toFloat()
    }
    /** Two pitch-synchronous grains separated by one measured cycle. Their
     * weights sum to one. Local waveform shapes stay at their native rate. */
    fun read(src:Source,c:Clip,offset:Int,n:Int,t:Tuning):FloatArray {
        if(offset!=next) clear()
        val lo=c.offset; val hi=min(src.frames,c.offset+c.length)
        val step=src.channels;val b=src.pcm
        for(i in 0 until n) {
            val x=offset+i
            if(remaining==0) analyse(src,lo,hi,x,t)
            remaining--
            period+=stepPeriod;ratio+=stepRatio;wet=(wet+stepWet).coerceIn(0.0,1.0)
            val a=b.get(x*step).toFloat()
            val r=if(step==1) a else b.get(x*step+1).toFloat()
            var lOut=a;var rOut=r
            if(wet>.00001 && period>1.0) {
                phase+=(ratio-1.0)/period
                if(phase<0)phase+=1.0 else if(phase>=1.0)phase-=1.0
                val x0=x+phase*period
                val x1=x0-period
                val edge=min(x1-lo,hi-1.0-x0)
                if(edge>0.0) {
                    val blend=(phase*phase*(3.0-2.0*phase)).toFloat()
                    val w=(wet*min(1.0,edge/180)).toFloat()
                    val left=sample(b,x0,step,0)*(1-blend)+sample(b,x1,step,0)*blend
                    lOut=a+w*(left-a)
                    if(step==2) {
                        val right=sample(b,x0,step,1)*(1-blend)+sample(b,x1,step,1)*blend
                        rOut=r+w*(right-r)
                    } else rOut=lOut
                }
            }
            output[2*i]=lOut;output[2*i+1]=rOut
        }
        next=offset+n
        return output
    }
}
