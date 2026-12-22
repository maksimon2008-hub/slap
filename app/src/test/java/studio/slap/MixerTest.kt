package studio.slap

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import java.nio.*
import kotlin.math.*

class MixerTest {
    @get:Rule val folder=TemporaryFolder()
    private var names=0
    private val sample=Clip("a","lead",0,RATE)
    private val voice=Song("mix",lanes=listOf(Lane("v",true,listOf(sample))))
    private val hard=Tuning(true,amount=100f,speed=0f,human=0f)
    private fun source(gen:(Int)->Double):Source {
        val path=folder.newFile("tone"+ ++names)
        WavWriter(path,1).use { w->
            for(i in 0 until RATE step 2400) w.write(ShortArray(2400){gen(i+it).roundToInt().toShort()},2400)
        }
        return Source(path)
    }
    private fun tone(hz:Double,harmonics:Boolean=false)=source{
        val x=2*PI*hz*it/RATE
        5000*(sin(x)+if(harmonics) .5*sin(2*x)+.22*sin(3*x)+.17*sin(5*x) else 0.0)
    }
    private fun export(song:Song,src:Source):ShortArray {
        val out=ByteArrayOutputStream()
        Mixer(mapOf("a" to src)).export(song,out)
        val a=out.toByteArray()
        assertEquals(44+song.renderEnd()*4,a.size)
        val data=ShortArray((a.size-44)/2)
        ByteBuffer.wrap(a,44,a.size-44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(data)
        return data
    }
    private fun freq(a:ShortArray,start:Int=10000,end:Int=45000):Double{
        var first=0.0;var last=0.0;var count=0
        for(i in start until end){
            val x=a[i*2].toInt();val y=a[2*i+2].toInt()
            if(x<0 && y>=0) {
                last=i-x.toDouble()/(y-x)
                if(count++==0) first=last
            }
        }
        return RATE*(count-1)/(last-first)
    }
    private fun rms(a:ShortArray,st:Int=12000,end:Int=36000,ch:Int=0)=sqrt((st until end).sumOf{a[2*it+ch].toDouble().pow(2)}/(end-st))
    @Test fun correctionAndReference() {
        fun check(f:Double,t:Tuning,expected:Double) {
            val src=tone(f,true)
            val a=export(voice.strip(2,Strip(tune=t)),src)
            val measured=freq(a)
            println("Hz $f -> $measured, goal $expected")
            assertEquals(expected,measured,.12)
            assertTrue(rms(a)>2900)
        }
        check(449.0,hard,440.0)
        check(457.0,hard.copy(scale=1),440.0)
        check(106.5,hard.copy(range=1,scale=1),110.0)
        check(674.0,hard.copy(range=2),659.255)
        check(441.0,hard.copy(reference=432f),432.0)
        check(282.0,hard.copy(scale=6,root=2,custom=1),293.665)
        check(449.0,hard.copy(amount=50f),sqrt(449.0*440))
    }
    @Test fun dryAndUnvoiced() {
        val rng=java.util.Random(1)
        val src=source{ if(it<RATE/2)0.0 else rng.nextGaussian()*930 }
        val dry=export(voice,src)
        assertArrayEquals(dry,export(voice.strip(2,Strip(tune=hard)),src))
        assertArrayEquals(dry,export(voice.strip(2,Strip(tune=hard,eq=Equalizer(true,150f),space=Space(true),bypass=true)),src))
    }
    @Test fun splitCanTuneJustOnePiece() {
        val parts=sample.copy(bus=2).split(RATE/2)
        assertEquals(listOf(2,2),parts.map{it.bus})
        val song=voice.lane(0){it.copy(clips=parts)}.assign(parts.last().id,10).strip(10,Strip(tune=hard))
        val src=tone(449.0)
        val a=export(song,src)
        assertEquals(449.0,freq(a,2000,23500),.05)
        assertEquals(440.0,freq(a,29500,47000),.05)
        assertEquals(RATE,song.renderEnd())
        assertEquals(1,song.countOn(2));assertEquals(1,song.countOn(10))
    }
    @Test fun isolationFadersPanAndMaster() {
        val src=tone(250.0)
        val song=voice.strip(2,Strip(pan=1f,db=-6f)).strip(0,Strip(db=-4f))
        val a=export(song,src)
        assertEquals(0.0,rms(a),0.0)
        assertEquals(-10.0,20*log10(rms(a,ch=1)/rms(export(voice,src))),.01)
        assertEquals(0.0,rms(export(voice.strip(1,Strip(solo=true)),src)),0.0)
        assertEquals(0.0,rms(export(voice.strip(2,Strip(mute=true)),src)),0.0)
        assertEquals(0.0,rms(export(voice.strip(0,Strip(mute=true)),src)),0.0)
        val m=Mixer(mapOf("a" to src))
        val buf=ShortArray(480)
        m.render(voice,0,240,buf)
        assertTrue(m.peaks[0]>.1f && m.peaks[4]>.1f && m.peaks[2]==0f)
        m.render(song,240,240,buf)
        assertEquals(0,buf[476].toInt())
    }
    @Test fun eqMatchesGraph() {
        val eq=Equalizer(true,95f,listOf(Band(140f,-4f),Band(500f,8f,1.3f),Band(2400f,-9f,.65f),Band(9100f,5f)))
        for(hz in listOf(50.0,140.0,500.0,2400.0,12000.0)){
            val src=tone(hz)
            val gain=20*log10(rms(export(voice.strip(2,Strip(eq=eq)),src))/rms(export(voice,src)))
            val graph=(0..4).sumOf{eq.curve(it).response(hz)}
            assertEquals(graph,gain,.02)
        }
    }
    @Test fun reverbPreDelayAndTail() {
        val src=source{if(it==100)20000.0 else 0.0}
        val s=voice.clip(sample.id){it.copy(length=2400)}.strip(2,Strip(space=Space(true,wet=100f,predelay=80f)))
        val out=export(s,src)
        assertEquals(100+3840+571,out.indexOfFirst{it.toInt()!=0}/2)
        assertTrue(rms(out,6000,13000)>rms(out,25000,32000))
        assertTrue(rms(out,25000,32000)>1)
        assertTrue((5000..13000).any{out[it*2]!=out[it*2+1]})
    }
    @Test fun realtimeAndWavMatch() {
        val src=tone(449.0,true)
        val ch=Strip(db=2f,pan=.25f,tune=hard,eq=Equalizer(true,80f),space=Space(true))
        val s=voice.strip(2,ch).strip(0,Strip(db=-4f,space=Space(true,time=.4f)))
        val expected=export(s,src)
        val actual=ShortArray(expected.size)
        val m=Mixer(mapOf("a" to src))
        val buf=ShortArray(480)
        for(i in 0 until s.renderEnd() step 240) {
            val n=min(240,s.renderEnd()-i)
            m.render(s,i,n,buf)
            if(i==12000)assertEquals(69,m.aimed[2])
            buf.copyInto(actual,i*2,0,n*2)
        }
        assertArrayEquals(expected,actual)
    }
    @Test fun persistenceAndMigration(){
        val legacy=voice.json().apply {
            remove("mixer");put("format",1)
            getJSONArray("lanes").getJSONObject(0).getJSONArray("clips").getJSONObject(0).remove("bus")
        }
        val s=Song.read(legacy)
        assertEquals(11,s.console.size)
        assertEquals(2,s.routeOf(sample.id))
        val change=s.assign(sample.id,9).strip(9,Strip("Lead",1f,.2f,solo=true,tune=hard.copy(scale=6,custom=123),
            eq=Equalizer(true,130f),space=Space(true,30f,time=2.3f)))
        assertEquals(change,Song.read(org.json.JSONObject(change.json().toString())))
    }
    @Test fun vibratoAndHumanize(){
        var phase=0.0
        val s=source{i->
            val t=i.toDouble()/RATE
            phase+=2*PI*(224+2.8*sin(10*PI*t))/RATE
            (5100+1400*sin(7*PI*t))*(sin(phase)+.36*sin(phase*2)+.12*sin(phase*3))
        }
        val forced=export(voice.strip(2,Strip(tune=hard.copy(scale=1))),s)
        val human=export(voice.strip(2,Strip(tune=hard.copy(scale=1,human=100f))),s)
        val raw=export(voice,s)
        fun deviation(a:ShortArray)=(0..12).map{
            abs(freq(a,13200+it*2400,15600+it*2400)-220.0)
        }.average()
        println("Mean deviation / 50ms blocks, Hz. Uncorrected "+deviation(raw)+", corrected "+deviation(forced)+", humanized "+deviation(human))
        assertTrue(deviation(forced)<1.3)
        assertTrue(deviation(human)>deviation(forced)*2.0)
    }
    @Test fun allTenAndMasterTogether(){
        val x=tone(440.0)
        val clips=List(10){sample.copy(id="v$it",bus=it+1,gain=.05f)}
        val s=voice.lane(0){it.copy(clips=clips)}
        val m=Mixer(mapOf("a" to x));val buf=ShortArray(480)
        m.render(s,960,240,buf)
        for(i in 1..10)assertTrue(m.peaks[i*2] in .007f.. .008f)
        assertEquals(m.peaks[0],10*m.peaks[2],.0001f)
        assertEquals(.5,rms(export(s,x))/rms(export(voice,x)),.001)
        val two=s.strip(3,Strip(solo=true)).strip(7,Strip(solo=true))
        assertEquals(.1,rms(export(two,x))/rms(export(voice,x)),.001)
    }
    @Test fun smallFragmentsAndSeek(){
        val src=tone(452.0)
        val pool=mapOf("a" to src)
        val short=voice.clip(sample.id){it.copy(offset=RATE-MIN_CLIP,length=MIN_CLIP)}
        assertArrayEquals(export(short,src),export(short.strip(2,Strip(tune=hard)),src))
        val s=voice.strip(2,Strip(tune=hard,space=Space(true),eq=Equalizer(true,210f)))
        val mixer=Mixer(pool)
        val a=ShortArray(480);val b=ShortArray(480)
        for(i in 0..60)mixer.render(s,240*i,240,a)
        mixer.reset()
        mixer.render(s,24200,240,a)
        Mixer(pool).render(s,24200,240,b)
        assertArrayEquals(a,b)
    }
}
