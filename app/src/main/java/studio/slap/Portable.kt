package studio.slap

import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.zip.*

class ProjectError(message:String):IOException(message)
internal fun ensure(ok:Boolean, reason:String="Файл проекта повреждён или неполный") {
    if(!ok) throw ProjectError(reason)
}
internal fun room(dir:File, bytes:Long, available:Long=dir.usableSpace) {
    ensure(available>=bytes+8L*1024*1024,"Не хватает места. Освободите память и повторите попытку")
}
private const val MAX_BYTES=4L*1024*1024*1024
private const val META=4*1024*1024
private val safeAudio=Regex("[a-zA-Z0-9_-]{1,80}\\.wav")
private fun hash()=MessageDigest.getInstance("SHA-256")
private fun MessageDigest.hex()=digest().joinToString(""){"%02x".format(it)}
private fun parse(bytes:ByteArray):JSONObject {
    val text=bytes.toString(Charsets.UTF_8)
    var depth=0
    var quoted=false
    var escaped=false
    for(c in text) {
        if(escaped) { escaped=false; continue }
        if(quoted && c=='\\') { escaped=true;continue }
        if(c=='"') quoted=!quoted
        if(!quoted) when(c) {
            '[','{' -> ensure(++depth<=32)
            ']','}' -> ensure(--depth>=0)
            '\'','/','#' -> throw ProjectError("Неверный JSON проекта")
        }
    }
    ensure(depth==0 && !quoted)
    return JSONObject(text)
}
private fun Song.wavNames():Set<String> {
    ensure(console.all { it.name.length<=256 })
    ensure(name.isNotBlank() && name.length<=256 && id.length in 1..128)
    ensure(lanes.size in 1..512 && armed in lanes.indices && lanes.any{it.voice})
    ensure(bpm in 30..300 && head in 0..LIMIT && scroll in 0..LIMIT && zoom in .08f..1500f)
    ensure(lanes.sumOf{it.clips.size}<=20000,"Слишком много клипов")
    val ids=hashSetOf<String>()
    val files=linkedSetOf<String>()
    for(l in lanes) {
        ensure(l.name.length<=256 && l.volume in 0f..8f && ids.add(l.id))
        for(c in l.clips) {
            ensure(safeAudio.matches(c.file) && ids.add(c.id) && c.name.length<=2048)
            ensure(c.length in 1..LIMIT && c.start in 0..LIMIT-c.length && c.offset in 0..LIMIT-c.length)
            ensure(c.attack in 0..c.length && c.release in 0..c.length && c.gain in 0f..1024f)
            files.add(c.file)
        }
    }
    ensure(files.size<=2048,"В проекте слишком много файлов")
    return files
}
private fun original(name:String)=name.removeSuffix(".wav")+".original"
internal fun verifyAudio(song:Song,dir:File) {
    val ends=song.lanes.flatMap{it.clips}.groupBy{it.file}
    for((name,clips) in ends) {
        val file=File(dir,name)
        ensure(file.isFile && file.length()>44,"Нет аудио для «${clips.first().name.take(48)}»")
        val h=ByteArray(44)
        DataInputStream(file.inputStream()).use{it.readFully(h)}
        val ch=h[22].toInt()
        ensure(ch in 1..2)
        val frames=((file.length()-44)/(2*ch)).toInt()
        ensure(frames in 1..LIMIT && file.length()==44L+frames*2L*ch &&
            h.contentEquals(header(frames,ch)) && clips.all{it.offset+it.length<=frames},
            "Повреждён WAV или границы клипа")
    }
}

data class Staged(val song:Song,val dir:File)
object Portable {
    const val MIME="application/vnd.slap.project"
    fun receive(input:InputStream,target:File) {
        val buf=ByteArray(131072)
        target.outputStream().use { out ->
            var total=0L
            while(true) {
                val n=input.read(buf)
                if(n<0) break
                total+=n
                ensure(total<=MAX_BYTES+16L*META,"Размер архива превышает лимит")
                if(total%META<n) room(target.parentFile!!,n.toLong())
                out.write(buf,0,n)
            }
        }
    }
    fun write(song:Song,dir:File,target:File) {
        val names=song.wavNames().flatMap { name ->
            listOfNotNull(name,original(name).takeIf{File(dir,it).isFile})
        }
        verifyAudio(song,dir)
        val meta=song.json().toString().toByteArray()
        val total=names.sumOf{File(dir,it).length()}+meta.size
        ensure(total<=MAX_BYTES && meta.size<=META,"Проект превышает лимит 4 ГиБ")
        val dest=target.parentFile!!
        dest.mkdirs()
        room(dest,total)
        val temp=File(dest,".${uid()}.part")
        try {
            val sums=JSONObject()
            FileOutputStream(temp).use { raw ->
                val zip=ZipOutputStream(raw.buffered(131072))
                zip.setLevel(1)
                fun entry(path:String,input:InputStream) {
                    input.use {
                        zip.putNextEntry(ZipEntry(path))
                        val digest=hash()
                        java.security.DigestInputStream(it,digest).copyTo(zip,131072)
                        zip.closeEntry()
                        sums.put(path,digest.hex())
                    }
                }
                zip.use {
                    entry("project.json",meta.inputStream())
                    for(n in names) entry("Audio/$n",File(dir,n).inputStream())
                    val manifest=JSONObject().put("type","studio.slap").put("version",1)
                        .put("rate",RATE).put("sha256",sums)
                    zip.putNextEntry(ZipEntry("manifest.json"))
                    zip.write(manifest.toString().toByteArray())
                    zip.closeEntry()
                    zip.finish();zip.flush();raw.fd.sync()
                }
            }
            ensure(!target.exists() && temp.renameTo(target),"Не удалось завершить сохранение")
        } finally { temp.delete() }
    }

    fun unpack(file:File,work:File):Staged {
        val stage=File(work,uid())
        ensure(stage.mkdirs(),"Не удалось подготовить папку импорта")
        try {
            return ZipFile(file).use { zip ->
                val entries=linkedMapOf<String,ZipEntry>()
                val cursor=zip.entries()
                var total=0L
                while(cursor.hasMoreElements()) {
                    val e=cursor.nextElement()
                    ensure(entries.size<4098 && e.size in 0..MAX_BYTES && !e.isDirectory)
                    ensure(e.name.length<=100 && entries.put(e.name,e)==null)
                    total+=e.size
                    ensure(total<=MAX_BYTES+META,"Проект слишком большой")
                }
                fun read(path:String,out:OutputStream,max:Long,expected:String?) {
                    val e=entries[path]?:throw ProjectError("Не найден $path. Проверьте файл .slap")
                    ensure(e.size in 1..max)
                    val digest=hash()
                    val crc=CRC32()
                    var size=0L
                    val bytes=ByteArray(131072)
                    zip.getInputStream(e).use { input ->
                        while(true) {
                            val n=input.read(bytes)
                            if(n<0) break
                            size+=n;ensure(size<=e.size)
                            digest.update(bytes,0,n);crc.update(bytes,0,n)
                            out.write(bytes,0,n)
                        }
                    }
                    ensure(size==e.size && crc.value==e.crc && (expected==null || expected==digest.hex()),
                        "Ошибка целостности файла $path")
                }
                fun json(path:String,sum:String?):JSONObject {
                    val out=ByteArrayOutputStream()
                    read(path,out,META.toLong(),sum)
                    return parse(out.toByteArray())
                }
                val manifest=json("manifest.json",null)
                ensure(manifest.getString("type")=="studio.slap","Это не проект SLAP")
                ensure(manifest.getInt("version")==1 && manifest.getInt("rate")==RATE,
                    "Версия .slap не поддерживается. Проверьте обновления SLAP")
                val sums=manifest.getJSONObject("sha256")
                val meta=json("project.json",sums.getString("project.json"))
                ensure(meta.getInt("format") in 1..2,"Обновите SLAP для этого проекта")
                if(meta.getInt("format")==2) ensure(meta.getJSONArray("mixer").length()==BUS_COUNT+1)
                val lanes=meta.getJSONArray("lanes")
                ensure(lanes.length() in 1..512)
                var count=0
                for(i in 0 until lanes.length()) {
                    count+=lanes.getJSONObject(i).getJSONArray("clips").length()
                    ensure(count<=20000,"Слишком много клипов")
                }
                val song=Song.read(meta)
                val names=song.wavNames().flatMap{n->
                    listOfNotNull(n,original(n).takeIf{"Audio/$it" in entries})
                }
                ensure(entries.size==names.size+2 && sums.length()==names.size+1)
                room(stage,total)
                for(n in names) {
                    val path="Audio/$n"
                    FileOutputStream(File(stage,n)).use {
                        read(path,it,MAX_BYTES,sums.getString(path));it.fd.sync()
                    }
                }
                verifyAudio(song,stage)
                song.json()
                Staged(song,stage)
            }
        } catch(t:Throwable) {
            stage.deleteRecursively()
            if(t is ProjectError) throw t
            if(t.message?.contains("ENOSPC")==true) throw ProjectError("Недостаточно места для распаковки")
            throw ProjectError("Не удаётся прочитать .slap. Файл повреждён или скачан не полностью")
        }
    }
}

fun Library.install(staged:Staged):Song {
    val names=list().map{it.name}.toSet()
    val base=staged.song.name.take(200)
    var name=base
    var i=1
    while(name in names) name="$base (копия ${i++})"
    val s=staged.song.copy(id=uid(),name=name,opened=System.currentTimeMillis())
    val dest=dir(s)
    try {
        for(f in staged.dir.listFiles()!!) ensure(f.renameTo(File(dest,f.name)))
        verifyAudio(s,dest)
        save(s)
        return s
    } catch(t:Throwable) { dest.deleteRecursively();throw t }
    finally { staged.dir.deleteRecursively() }
}
