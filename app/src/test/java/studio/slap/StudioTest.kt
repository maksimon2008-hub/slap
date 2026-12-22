package studio.slap

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import kotlin.math.*

class StudioTest {
    @get:Rule val folder=TemporaryFolder()
    val clip=Clip("a.wav","Один",500,3000,400)
    val vocal=Lane("Голос",true,listOf(clip))
    val beat=Lane("Бит",false,listOf(clip.copy(id=uid())),volume=0.5f)
    val song=Song("Сессия",lanes=listOf(beat,vocal),worked=12345,head=1200)
    private fun src():Source {
        val f=folder.newFile("a.wav")
        WavWriter(f,1).use { it.write(ShortArray(6000){10000},6000) }
        return Source(f)
    }
    @Test fun nondestructive() {
        val parts=clip.split(1700)
        assertEquals(1200,parts[0].length)
        assertEquals(1600,parts[1].offset)
        assertEquals(3500,parts[1].end)
        assertEquals(clip,clip.trimLeft(1300).trimLeft(500))
        assertEquals(clip,clip.trimRight(2300,6000).trimRight(3500,6000))
        assertEquals(100,clip.trimLeft(-100).start)
        assertEquals(5600,clip.trimRight(9000,6000).length)
        assertEquals(1,clip.split(505).size)
    }
    @Test fun session() {
        val lib=Library(folder.root)
        lib.save(song);assertEquals(song,lib.list().single())
        lib.save(song.copy(name="Новая"));assertEquals("Новая",lib.list()[0].name)
        File(lib.dir(song),"project.json").writeText("broken")
        assertEquals(song,lib.list().single())
        lib.delete(song);assertTrue(lib.list().isEmpty())
    }
    @Test fun mix() {
        val source=src()
        val out=ShortArray(4096*2)
        fun sample(s:Song):Int {
            Mixer(mapOf("a.wav" to source)).render(s,0,4096,out)
            assertEquals(0,out[998].toInt());assertEquals(0,out[7000].toInt())
            assertEquals(out[2000],out[2001])
            return out[2000].toInt()
        }
        assertEquals(15000,sample(song))
        assertEquals(5000,sample(song.lane(1){it.copy(mute=true)}))
        assertEquals(10000,sample(song.lane(1){it.copy(solo=true)}))
        assertEquals(10000,sample(song.clip(clip.id){it.copy(attack=1000)}))
        assertEquals(7500,sample(song.clip(clip.id){it.copy(gain=0.25f)}))
        assertEquals(32767,sample(song.clip(clip.id){it.copy(gain=4f)}))
    }
    @Test fun export() {
        val file=folder.newFile("x.wav")
        val src=src()
        file.outputStream().use{ Mixer(mapOf("a.wav" to src)).export(song,it) }
        val s=Source(file)
        assertEquals(3500,s.frames);assertEquals(2,s.channels)
        assertEquals(14044L,file.length());assertEquals(15000,s.pcm.get(2000).toInt())
        assertEquals(15000/32768f,s.peak(700,300),0.0001f)
    }
    @Test fun rates() {
        for(rate in listOf(16000,44100,48000,96000)) {
            val f=folder.newFile("$rate.wav")
            WavWriter(f,2).use { w->
                val cv=Converter(rate,w)
                repeat(rate){ val x=(sin(2*PI*440*it/rate)*12000).toInt();cv.push(x.toShort(),(-x).toShort()) }
                cv.finish()
            }
            val s=Source(f)
            assertEquals(RATE,s.frames)
            for(i in 200 until 47000 step 13) {
                val expected=sin(2*PI*440*i/RATE)*12000
                assertEquals(expected,s.pcm.get(i*2).toDouble(),12.0)
                assertEquals(-expected,s.pcm.get(i*2+1).toDouble(),12.0)
            }
        }
    }
    @Test fun clocks() {
        val t=1_000_000_000_000L
        assertEquals(4800,framesBetween(origin(t+140000000,1920),origin(t+30000000,1440)))
    }
    @Test fun splitKeepsPcm() {
        val audio=mapOf("a.wav" to src())
        val uncut=ShortArray(8192)
        val edited=ShortArray(8192)
        val split=song.lane(1){it.copy(clips=clip.split(1800))}
        Mixer(audio).render(song,0,4096,uncut)
        Mixer(audio).render(split,0,4096,edited)
        assertArrayEquals(uncut,edited)
    }
    @Test fun overlapsAndFades() {
        val audio=mapOf("a.wav" to src())
        val out=ShortArray(8192)
        val overdub=clip.copy(id=uid(),release=1000)
        val edited=song.lane(1){it.copy(clips=it.clips+overdub)}
        Mixer(audio).render(edited,0,4096,out)
        assertEquals(25000,out[3000].toInt())
        assertEquals(20000,out[2999*2].toInt())
        assertEquals(0,out[3500*2].toInt())
    }
}
