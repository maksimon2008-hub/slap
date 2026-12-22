package studio.slap

import java.io.*
import java.security.MessageDigest

enum class Reason(val title:String) { AUTO("Авто"), MANUAL("Вручную"), SAFETY("До восстановления") }
data class Revision(val owner:String,val title:String,val time:Long,val reason:Reason,
                    val signature:String,val file:File,val bytes:Long)

internal fun Song.signature():String {
    // Audio sources are immutable. Only transport and session counters change during playback.
    val state=copy(opened=0,worked=0,head=0,scroll=0).json().toString()
    return MessageDigest.getInstance("SHA-256").digest(state.toByteArray()).joinToString(""){"%02x".format(it)}
}

class History(private val root:File,private val library:Library) {
    fun clean() {
        root.listFiles()?.forEach{dir->dir.listFiles()?.filter{it.name.endsWith(".part")}?.forEach{it.delete()}}
    }
    fun list(owner:String?=null):List<Revision> {
        val folders=if(owner==null) root.listFiles().orEmpty().toList() else listOf(File(root,owner))
        return folders.flatMap { dir->
            val title=runCatching { File(dir,"title").readText() }.getOrNull()?:"Проект"
            dir.listFiles().orEmpty().filter{it.extension=="slap"}.mapNotNull { f->
                runCatching {
                    val parts=f.nameWithoutExtension.split('_')
                    Revision(dir.name,title,parts[0].toLong(),Reason.valueOf(parts[1]),parts[2],f,f.length())
                }.getOrNull()
            }
        }.sortedByDescending{it.time}
    }

    @Synchronized fun snapshot(s:Song,why:Reason,limit:Int=0):Boolean {
        val signature=s.signature()
        val prior=list(s.id)
        if(why==Reason.AUTO && prior.firstOrNull()?.signature==signature) return false
        val folder=File(root,s.id).apply{mkdirs()}
        val time=maxOf(System.currentTimeMillis(),(prior.firstOrNull()?.time?:0)+1)
        val file=File(folder,"${time}_${why.name}_${signature}_${uid()}.slap")
        File(folder,"title").writeText(s.name)
        Portable.write(s,library.dir(s),file)
        // Only an explicitly selected automatic retention policy can prune automatic snapshots.
        if(why==Reason.AUTO && limit>0)
            prior.filter{it.reason==Reason.AUTO}.drop(limit-1).forEach{it.file.delete()}
        return true
    }
    fun remove(row:Revision) {
        ensure(row.file.delete(),"Не удалось удалить копию")
        if(list(row.owner).isEmpty()) row.file.parentFile?.deleteRecursively()
    }
    fun copy(row:Revision,work:File)=library.install(Portable.unpack(row.file,work))

    // Old metadata remains usable until the new project.json is committed.
    @Synchronized fun restore(current:Song,row:Revision,work:File):Song {
        ensure(current.id==row.owner)
        val staged=Portable.unpack(row.file,work)
        val added=mutableListOf<File>()
        try {
            ensure(staged.song.id==current.id)
            snapshot(current,Reason.SAFETY)
            val dir=library.dir(current)
            val mapping=mutableMapOf<String,String>()
            for(src in staged.dir.listFiles().orEmpty().filter{it.extension=="wav"}) {
                val orig=File(staged.dir,src.nameWithoutExtension+".original")
                val old=File(dir,src.name)
                val oldOrig=File(dir,orig.name)
                if(equalBytes(src,old) && ((!orig.exists() && !oldOrig.exists()) || equalBytes(orig,oldOrig))) continue
                val key=uid()
                mapping[src.name]="$key.wav"
                for(f in listOf(src,orig).filter{it.exists()}) {
                    val target=File(dir,"$key.${f.extension}")
                    ensure(!target.exists() && f.renameTo(target),"Ошибка восстановления аудио")
                    added.add(target)
                }
            }
            val restored=staged.song.copy(opened=System.currentTimeMillis(),lanes=staged.song.lanes.map{lane->
                lane.copy(clips=lane.clips.map{clip->mapping[clip.file]?.let{clip.copy(file=it)}?:clip})
            })
            verifyAudio(restored,dir)
            library.save(restored)
            return restored
        } catch(t:Throwable) {
            added.forEach{it.delete()}
            throw t
        } finally {staged.dir.deleteRecursively()}
    }
    private fun equalBytes(a:File,b:File):Boolean {
        if(!a.isFile || !b.isFile || a.length()!=b.length()) return false
        val x=ByteArray(65536)
        val y=ByteArray(65536)
        DataInputStream(a.inputStream()).use { left->
            DataInputStream(b.inputStream()).use { right->
                var remaining=a.length()
                while(remaining>0) {
                    val size=minOf(remaining,x.size.toLong()).toInt()
                    left.readFully(x,0,size);right.readFully(y,0,size)
                    if(!x.contentEquals(y)) return false
                    remaining-=size
                }
            }
        }
        return true
    }
}
