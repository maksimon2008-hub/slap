package studio.slap

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.zip.*

class PortableTest {
    @get:Rule val tmp=TemporaryFolder()
    private val root get()=tmp.root
    private val lib get()=Library(File(root,"local"))
    private val archive get()=File(root,"Track.slap")
    private fun example():Song {
        val a=Clip("beat.wav","Бит",10,1200,40,0.8f,42,73,bus=3)
        val b=Clip("take.wav","Вокал",40,800,bus=4)
        val s=Song("Трек",bpm=167,head=321,lanes=listOf(Lane("Бит",false,a.split(610)),
            Lane("Дубль",true,listOf(b),.75f,solo=true)),vocals=VocalMix.studio)
            .strip(3,Strip("Шина",pan=-.4f,tune=Tuning(on=true),eq=Equalizer(on=true),space=Space(on=true)))
        val d=lib.dir(s)
        for((name,ch) in listOf("beat.wav" to 2,"take.wav" to 1))
            WavWriter(File(d,name),ch).use { it.write(ShortArray(1600*ch){i->i.toShort()},1600*ch) }
        File(d,"beat.original").writeBytes(byteArrayOf(5,6,7))
        File(d,"unused.tmp").writeText("ignored")
        lib.save(s)
        Portable.write(s,d,archive)
        return s
    }
    @Test fun transfer() {
        val s=example()
        val other=Library(File(root,"other"))
        val c=other.install(Portable.unpack(archive,root))
        assertEquals(s,c.copy(id=s.id,opened=s.opened))
        for(name in listOf("beat.wav","take.wav","beat.original"))
            assertArrayEquals(File(lib.dir(s),name).readBytes(),File(other.dir(c),name).readBytes())
        assertEquals(1600,Source(File(other.dir(c),"beat.wav")).frames)
        assertFalse(File(other.dir(c),"unused.tmp").exists())
        assertNotEquals(c.name,other.install(Portable.unpack(archive,root)).name)
        assertEquals(2,other.list().size)
    }
    @Test fun corrupted() {
        val s=example()
        for(mode in 0..2) {
            val bad=File(root,"bad$mode")
            ZipOutputStream(bad.outputStream()).use { out ->
                ZipFile(archive).use { z->for(e in z.entries()) {
                    val bytes=z.getInputStream(e).readBytes()
                    if(mode==0 && e.name.endsWith("take.wav")) bytes[99]=42
                    out.putNextEntry(ZipEntry(if(mode==1 && e.name.endsWith("take.wav")) "../outside" else e.name))
                    if(mode==2 && e.name=="manifest.json") out.write(org.json.JSONObject(String(bytes)).put("version",88).toString().toByteArray())
                    else out.write(bytes)
                    out.closeEntry()
                }}
            }
            assertThrows(ProjectError::class.java){Portable.unpack(bad,root)}
        }
        RandomAccessFile(archive,"rw").use{it.setLength(100)}
        assertThrows(ProjectError::class.java){Portable.unpack(archive,root)}
        assertEquals(s,lib.list().single())
    }
    @Test fun spaceAndRecovery() {
        assertThrows(ProjectError::class.java){room(root,1000,32)}
        val s=example()
        val d=lib.dir(s)
        File(d,"project.json").renameTo(File(d,"backup.json"))
        File(d,"project.tmp").writeText("{")
        assertEquals(s,lib.list().single())
    }
    @Test fun versions() {
        val s=example()
        val h=History(File(root,"backups"),lib)
        assertTrue(h.snapshot(s,Reason.AUTO))
        assertFalse(h.snapshot(s.copy(head=400,opened=1,worked=99),Reason.AUTO))
        val old=h.list().single()
        val changed=s.copy(bpm=123)
        lib.save(changed)
        assertTrue(h.snapshot(changed,Reason.MANUAL))
        val restored=h.restore(changed,old,root)
        assertEquals(s,restored.copy(opened=s.opened))
        assertEquals(restored,lib.list().single())
        assertEquals(123,h.copy(h.list().first{it.reason==Reason.SAFETY},root).bpm)
        assertFalse(h.snapshot(changed,Reason.AUTO,1))
        assertTrue(h.snapshot(changed.copy(bpm=124),Reason.AUTO,1))
        assertFalse(old.file.exists())
        assertEquals(1,h.list().count{it.reason==Reason.AUTO})
        assertEquals(3,h.list().size)
        val corrupt=h.list().single{it.reason==Reason.AUTO}
        corrupt.file.writeText("broken")
        assertThrows(ProjectError::class.java){h.restore(restored,corrupt,root)}
        assertEquals(restored,lib.list().single{it.id==s.id})
        h.remove(corrupt)
        assertEquals(2,h.list().size)
        lib.delete(restored)
        assertEquals(2,h.list().size)
        assertEquals(123,h.copy(h.list().single{it.reason==Reason.MANUAL},root).bpm)
    }
    @Test fun interruptedSnapshot() {
        val s=example()
        val folder=File(root,"backups")
        val h=History(folder,lib)
        h.snapshot(s,Reason.MANUAL)
        val part=File(File(folder,s.id),".unfinished.part")
        part.writeText("cut off")
        h.clean()
        assertFalse(part.exists())
        assertEquals(1,h.list().size)
        assertEquals(s,lib.list().single())
    }
}
