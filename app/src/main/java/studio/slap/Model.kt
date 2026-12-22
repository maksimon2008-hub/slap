package studio.slap

import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.*

const val RATE = 48000
const val MIN_CLIP = 480
const val LIMIT = 48000 * 3600 * 2
fun uid() = UUID.randomUUID().toString()
data class Clip(
    val file: String, val name: String, val start: Int, val length: Int,
    val offset: Int = 0, val gain: Float = 1f, val attack: Int = 0, val release: Int = 0,
    val id: String = uid(), val bus:Int=0
) {
    val end get() = start + length
    fun trimLeft(frame: Int): Clip {
        val n = frame.coerceIn(max(0,start-offset),end-min(length,MIN_CLIP))
        return copy(offset=offset+n-start,start=n,length=end-n,attack=min(attack,end-n),release=min(release,end-n))
    }
    fun trimRight(frame: Int, total: Int): Clip {
        val n=(frame-start).coerceIn(min(length,MIN_CLIP),min(LIMIT-start,total-offset))
        return copy(length=n,attack=min(attack,n),release=min(release,n))
    }
    fun split(frame: Int): List<Clip> {
        val n = frame-start
        if(n < MIN_CLIP || length-n < MIN_CLIP) return listOf(this)
        return listOf(copy(length=n,attack=min(attack,n),release=0),
            copy(start=frame,offset=offset+n,length=length-n,attack=0,release=min(release,length-n),id=uid()))
    }
    fun json() = JSONObject().put("file",file).put("name",name).put("id",id)
        .put("start",start).put("length",length).put("offset",offset).put("gain",gain.toDouble())
        .put("attack",attack).put("release",release).put("bus",bus)
    companion object {
        fun read(o:JSONObject) = Clip(o.getString("file"),o.getString("name"),o.getInt("start"),
            o.getInt("length"),o.getInt("offset"),o.getDouble("gain").toFloat(),o.getInt("attack"),
            o.getInt("release"),o.getString("id"),o.optInt("bus",0).coerceIn(0,BUS_COUNT))
    }
}
data class Lane(
    val name: String, val voice: Boolean, val clips: List<Clip> = emptyList(),
    val volume:Float = 1f, val mute:Boolean = false, val solo:Boolean = false, val id:String = uid()
) {
    fun json() = JSONObject().put("name",name).put("voice",voice).put("volume",volume.toDouble())
        .put("mute",mute).put("solo",solo).put("id",id).put("clips",JSONArray(clips.map{it.json()}))
    companion object {
        fun read(o:JSONObject) = Lane(o.getString("name"),o.getBoolean("voice"),
            o.getJSONArray("clips").items(Clip::read),o.getDouble("volume").toFloat(),
            o.getBoolean("mute"),o.getBoolean("solo"),o.getString("id"))
    }
}
fun <T> JSONArray.items(f:(JSONObject)->T) = List(length()) { f(getJSONObject(it)) }

data class Song(
    val name:String, val id:String=uid(), val created:Long=System.currentTimeMillis(),
    val opened:Long=created, val worked:Long=0, val bpm:Int=100, val head:Int=0,
    val zoom:Float=88f, val scroll:Int=0, val armed:Int=1,
    val lanes:List<Lane> = listOf(Lane("Инструментал",false),Lane("Вокал 01",true)),
    val vocals:VocalMix=VocalMix(),
    val console:List<Strip> = readStrips(null)
) {
    val end get() = lanes.maxOfOrNull { l->l.clips.maxOfOrNull{it.end}?:0 }?:0
    fun lane(i:Int, f:(Lane)->Lane) = copy(lanes=lanes.mapIndexed{j,t -> if(i==j) f(t) else t})
    fun clip(id:String?,f:(Clip)->Clip) = copy(lanes=lanes.map{l->l.copy(clips=l.clips.map{if(it.id==id) f(it) else it})})
    fun find(id:String?) = lanes.firstNotNullOfOrNull{l->l.clips.find{it.id==id}}
    fun json() = JSONObject().put("format",2).put("mixer",JSONArray(console.map{it.json()})).put("id",id).put("name",name).put("created",created)
        .put("opened",opened).put("worked",worked).put("bpm",bpm).put("head",head)
        .put("zoom",zoom.toDouble()).put("scroll",scroll).put("armed",armed)
        .put("lanes",JSONArray(lanes.map{it.json()}))
        .put("compressor",vocals.compressor).put("focus",vocals.focus).put("protect",vocals.protect)
    companion object {
        fun read(o:JSONObject) = Song(o.getString("name"),o.getString("id"),o.getLong("created"),
            o.getLong("opened"),o.getLong("worked"),o.getInt("bpm"),o.getInt("head"),
            o.getDouble("zoom").toFloat(),o.getInt("scroll"),o.getInt("armed"),
            o.getJSONArray("lanes").items(Lane::read),
            VocalMix(o.optBoolean("compressor"),o.optBoolean("focus"),o.optBoolean("protect")),readStrips(o.optJSONArray("mixer")))
    }
}

class Library(private val root:File) {
    init { root.mkdirs() }
    fun dir(song:Song) = File(root,song.id).apply{ mkdirs() }
    fun list():List<Song> = root.listFiles().orEmpty().filter{it.isDirectory}.mapNotNull{d->
        listOf("project.json","backup.json").firstNotNullOfOrNull{n->
            runCatching { Song.read(JSONObject(File(d,n).readText())).also { require(it.id==d.name) } }.getOrNull()
        }
    }.sortedByDescending{it.opened}
    fun save(song:Song) {
        val d = dir(song)
        val current = File(d,"project.json")
        val tmp = File(d,"project.tmp")
        FileOutputStream(tmp).use { it.write(song.json().toString().toByteArray()); it.fd.sync() }
        if(current.exists()) check(current.renameTo(File(d,"backup.json"))) { "Проверьте память устройства" }
        check(tmp.renameTo(current)) { "Не удалось записать проект" }
    }
    fun delete(song:Song) { check(File(root,song.id).deleteRecursively()) }
}
