package studio.slap

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import java.nio.*
import kotlin.math.*

class VocalTest {
    @get:Rule val folder=TemporaryFolder()
    fun source(name:String,frames:Int,gen:(Int)->Int):Source {
        val path=folder.newFile(name)
        WavWriter(path,1).use { writer ->
            var start=0
            while(start<frames){
                val block=ShortArray(min(4096,frames-start)) { gen(start+it).coerceIn(-32768,32767).toShort() }
                writer.write(block,block.size)
                start+=block.size
            }
        }
        return Source(path)
    }
    fun tone(i:Int,peak:Int)=(sin(2*PI*440*i/RATE)*peak).roundToInt()
    fun data(song:Song,pool:Map<String,Source>):ShortArray {
        val out=ByteArrayOutputStream()
        Mixer(pool).export(song,out)
        val pcm=ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        pcm.position(44)
        val samples=ShortArray(song.end*2)
        pcm.asShortBuffer().get(samples)
        return samples
    }
    fun rms(a:ShortArray,start:Int,frames:Int)=sqrt((start until start+frames).sumOf{(a[it*2].toDouble()/32768).pow(2)}/frames).toFloat()
    @Test fun quietWithPause() {
        val s=source("soft",RATE*3){if(it in RATE until RATE*2) tone(it,464) else 0}
        val c=Clip("soft","тихо",0,s.frames)
        val info=analyseVoice(s,c)
        assertFalse(info.weak)
        assertEquals(23f,decibels(info.suggested),.1f)
        val enhanced=c.copy(gain=info.gain(CaptureSettings()))
        val song=Song("voice",lanes=listOf(Lane("голос",true,listOf(enhanced))),vocals=VocalMix.studio)
        val a=data(song,mapOf("soft" to s))
        val before=decibels(rms(data(song.copy(vocals=VocalMix()).clip(c.id){c},mapOf("soft" to s)),RATE,RATE))
        val after=decibels(rms(a,RATE,RATE))
        println("input $before dBFS, trim "+dbText(info.suggested)+", rendered $after dBFS")
        assertTrue(after-before>22f)
        assertEquals(0f,rms(a,0,RATE),0f)
        assertEquals(tone(RATE+13,464),s.pcm.get(RATE+13).toInt())
        assertEquals(c.start,enhanced.start)
        assertEquals(c.length,enhanced.length)
        assertEquals(info.suggested,analyseVoice(s,enhanced).suggested,0f)
    }
    @Test fun quietLimitAndNoiseFloor() {
        val s=source("floor",RATE*3){tone(it,when(it/RATE){0->5;1->170;else->31000})}
        val c=Clip("floor","",0,RATE)
        assertTrue(analyseVoice(s,c).weak)
        assertEquals(1f,analyseVoice(s,c).suggested,0f)
        assertEquals(30f,decibels(analyseVoice(s,c.copy(offset=RATE)).suggested),.01f)
        assertEquals(1f,analyseVoice(s,c.copy(offset=RATE*2)).suggested,0f)
        assertEquals(12f,decibels(analyseVoice(s,c).gain(CaptureSettings(false,12))),.01f)
    }
    @Test fun singleSpikeDoesNotSilenceVoice() {
        val s=source("spike",RATE){if(it==RATE/2)32767 else tone(it,464)}
        val c=Clip("spike","",0,RATE)
        val info=analyseVoice(s,c)
        assertTrue(info.overload);assertTrue(info.suggested>10f)
        val song=Song("voice",lanes=listOf(Lane("v",true,listOf(c.copy(gain=info.suggested)))),vocals=VocalMix.studio)
        val out=data(song,mapOf("spike" to s))
        assertTrue(out.maxOf{abs(it.toInt())}<=30936)
        assertTrue(out.max()>30000)
    }
    @Test fun focusAndRecovery() {
        val v=VocalProcessor()
        val p=VocalMix(focus=true)
        val stereo=FloatArray(2*RATE*3){0.25f}
        val voice=FloatArray(stereo.size)
        for(i in 0 until RATE) voice[i*2]=0.23f
        v.sum(stereo,voice,3*RATE,p,false)
        assertEquals(.25f,stereo[1],.001f)
        assertEquals(-5f,decibels(stereo[RATE*2-1]/.25f),.02f)
        assertEquals(.25f,stereo.last(),.002f)
    }
    @Test fun compressorReducesContrast() {
        fun ratio(on:Boolean):Float{
            val p=VocalProcessor()
            val out=FloatArray(4*RATE)
            val voice=FloatArray(out.size){if(it<2*RATE).08f else .8f}
            p.sum(out,voice,2*RATE,VocalMix(compressor=on),false)
            return out.last()/out[RATE]
        }
        assertEquals(10f,ratio(false),.01f)
        assertTrue(ratio(true) in 4f..6.5f)
    }
    @Test fun recordBedSeparateFromMix() {
        val s=source("beat",RATE){10000}
        val song=Song("v",lanes=listOf(Lane("Beat",false,listOf(Clip("beat","",0,RATE)))))
        val out=ShortArray(480)
        val m=Mixer(mapOf("beat" to s))
        m.render(song,1000,240,out,recordBed=linear(-6f))
        assertEquals(5011,out[240].toInt())
        m.render(song,1240,240,out)
        assertEquals(10000,out[478].toInt())
    }
    @Test fun playbackMatchesMixdown() {
        val s=source("voice",RATE){tone(it,2500)}
        val c=Clip("voice","",1200,RATE-1200,gain=linear(24f))
        val song=Song("voice",lanes=listOf(Lane("a",false,listOf(c.copy(gain=1f))),Lane("b",true,listOf(c))),vocals=VocalMix.studio)
        val pool=mapOf("voice" to s)
        val out=ShortArray(RATE*2);val buf=ShortArray(480)
        val m=Mixer(pool)
        for(i in 0 until RATE step 240) {m.render(song,i,240,buf);buf.copyInto(out,i*2)}
        assertArrayEquals(data(song,pool),out)
    }
    @Test fun oldProjectsAreDryAndNewOptionsSurvive() {
        val song=Song("old")
        val old=song.json().apply{remove("compressor");remove("focus");remove("protect")}
        assertEquals(song,Song.read(old))
        val next=song.copy(vocals=VocalMix.studio)
        assertEquals(next,Song.read(next.json()))
    }
}
