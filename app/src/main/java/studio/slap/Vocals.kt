package studio.slap

import kotlin.math.*

const val MAX_AUTO_DB = 30
const val MAX_CLIP_DB = 36
fun linear(db:Float) = 10.0.pow(db/20.0).toFloat()
fun decibels(gain:Float) = 20f*log10(gain.coerceAtLeast(.000001f))
fun dbText(gain:Float):String {
    if(gain<=0f) return "−∞ дБ"
    val n=decibels(gain).roundToInt()
    return (if(n>0) "+" else "")+n+" дБ"
}

/** Digital trim never alters the recorded file. The monitor has a separate, conservative ceiling. */
data class CaptureSettings(val automatic:Boolean=true,val trimDb:Int=12,
                           val backingDb:Int=-6,val raw:Boolean=false) {
    val monitorGain get()=linear(if(automatic) 9f else trimDb.coerceAtMost(12).toFloat())
}
data class VocalMix(val compressor:Boolean=false,val focus:Boolean=false,val protect:Boolean=false) {
    companion object { val studio=VocalMix(true,true,true) }
}
data class Reading(val peak:Float,val activeDb:Int,val suggested:Float,val weak:Boolean) {
    val overload get()=peak>=.998f
    fun gain(settings:CaptureSettings) = if(settings.automatic) suggested else linear(settings.trimDb.coerceIn(0,MAX_AUTO_DB).toFloat())
}

/**
 * Measure only the audible source range, ignoring DC and pauses. A percentile of
 * 40 ms windows prevents a short plosive from setting the whole take's level.
 * No processing is performed on the audio thread or written back to source PCM.
 */
fun analyseVoice(source:Source,clip:Clip):Reading {
    val pcm=source.pcm
    val channels=source.channels
    val end=min(source.frames,clip.offset+clip.length)
    val counts=IntArray(101)
    var at=clip.offset
    var top=0
    var maximum=-100
    while(at<end) {
        val n=min(1920,end-at)
        var power=0.0
        for(ch in 0 until channels) {
            var sum=0L
            var squares=0L
            var pos=at*channels+ch
            for(i in 0 until n) {
                val v=pcm.get(pos).toInt()
                top=max(top,abs(v))
                sum+=v
                squares+=v*v
                pos+=channels
            }
            val avg=sum.toDouble()/n
            power=max(power,squares.toDouble()/n-avg*avg)
        }
        val rms=(sqrt(power)/32768.0).toFloat()
        val db=decibels(rms).roundToInt().coerceIn(-100,0)
        if(n>=240 || clip.length<240) {
            counts[db+100]++
            maximum=max(maximum,db)
        }
        at+=n
    }
    val start=max(-57,maximum-32)
    var active=0
    for(i in start..0) active+=counts[i+100]
    var tail=0
    var reference=maximum
    for(db in 0 downTo start) {
        tail+=counts[db+100]
        if(tail>active/10) {reference=db;break}
    }
    val peak=top/32768f
    val weak=active==0 || peak<0.002f || (active<2 && clip.length>3840)
    // Boost low takes only. Headroom for typical peaks is handled by the mix limiter.
    val gain=if(weak) 1f else linear((-17-reference).coerceIn(0,MAX_AUTO_DB).toFloat())
    return Reading(peak,reference,gain,weak)
}

/** The detector state crosses buffer boundaries, so export and playback agree.
 * Linked channels preserve the stereo image. No lookahead or change in clip timing.
 */
class VocalProcessor {
    private var envelope=0f
    private var duck=0f
    private var safety=1f
    private val attack=(1.0-exp(-1.0/(RATE*.004))).toFloat()
    private val release=(1.0-exp(-1.0/(RATE*.11))).toFloat()
    private val duckIn=(1.0-exp(-1.0/(RATE*.024))).toFloat()
    private val duckOut=(1.0-exp(-1.0/(RATE*.29))).toFloat()
    private val recovery=(1.0-exp(-1.0/(RATE*.085))).toFloat()
    fun reset(){envelope=0f;duck=0f;safety=1f}
    fun sum(stereo:FloatArray,voice:FloatArray,n:Int,settings:VocalMix,recording:Boolean, coeffs:Boolean=false) {
        for(i in 0 until n) {
            val j=i*2
            val l=voice[j]
            val r=voice[j+1]
            val peak=max(abs(l),abs(r))
            envelope+=(peak-envelope)*(if(peak>envelope)attack else release)
            var gain=1f
            if(settings.compressor) {
                // Approximate 3:1 above -12 dBFS with a 2 dB makeup gain.
                val over=max(0f,envelope-.25f)
                gain=1.2589254f*(.25f+over/3f)/(.25f+over)
            }
            val target=if(settings.focus && !recording) ((envelope-.012f)/.055f).coerceIn(0f,1f) else 0f
            duck+=(target-duck)*(if(target>duck)duckIn else duckOut)
            val bed=1f-.43766f*duck
            if(coeffs) {stereo[j]=bed;stereo[j+1]=gain}
            else {
                stereo[j]=stereo[j]*bed+l*gain
                stereo[j+1]=stereo[j+1]*bed+r*gain
            }
        }
    }
    fun output(buf:FloatArray,n:Int,dest:ShortArray,protect:Boolean):Float {
        var peak=0f
        for(i in 0 until n) {
            val j=2*i
            val top=max(abs(buf[j]),abs(buf[j+1]))
            peak=max(peak,top)
            if(protect) {
                safety+=recovery*(1f-safety)
                if(top*safety>.94406f) safety=.94406f/top
            } else safety=1f
            dest[j]=(buf[j]*safety*32768f).toInt().coerceIn(-32768,32767).toShort()
            dest[j+1]=(buf[j+1]*safety*32768f).toInt().coerceIn(-32768,32767).toShort()
        }
        return peak
    }
}
