package studio.slap

import kotlin.math.*
import org.json.JSONArray
import org.json.JSONObject

const val BUS_COUNT=10
fun busTag(i:Int)=if(i==0) "M" else i.toString().padStart(2,'0')
fun defaultName(i:Int)=when(i){0->"Мастер";1->"Бит";2->"Вокал";else->"Канал "+busTag(i)}
fun Lane.route(clip:Clip)=if(clip.bus in 1..BUS_COUNT) clip.bus else if(voice) 2 else 1
val noteNames=listOf("C","C♯","D","D♯","E","F","F♯","G","G♯","A","A♯","B")
fun noteName(midi:Int)=if(midi<0) "—" else noteNames[midi%12]+(midi/12-1)
val scales=listOf("Хроматика","Мажор","Минор","Гарм. минор","Маж. пентатоника","Мин. пентатоника","Свои ноты")
val masks=listOf(4095,0xab5,0x5ad,0x9ad,0x295,0x4a9)
private fun JSONObject.f(key:String,alt:Float,lo:Float,hi:Float)=optDouble(key,alt.toDouble()).toFloat().coerceIn(lo,hi)
private fun JSONObject.child(name:String)=optJSONObject(name)?:JSONObject()

data class Tuning(val on:Boolean=false,val root:Int=0,val scale:Int=0,val amount:Float=90f,
                  val speed:Float=32f,val human:Float=18f,val reference:Float=440f,
                  val range:Int=0,val custom:Int=4095) {
    val mask:Int get()=masks.getOrNull(scale)?:custom
    fun allowed(n:Int)=(mask and (1 shl ((n-root+120)%12)))!=0
    fun json()=JSONObject().put("on",on).put("root",root).put("scale",scale).put("amount",amount.toDouble())
        .put("speed",speed.toDouble()).put("human",human.toDouble()).put("ref",reference.toDouble())
        .put("range",range).put("custom",custom)
    companion object {
        fun read(o:JSONObject)=Tuning(o.optBoolean("on"),o.optInt("root",0).coerceIn(0,11),
            o.optInt("scale",0).coerceIn(0,scales.lastIndex),o.f("amount",90f,0f,100f),
            o.f("speed",32f,0f,200f),o.f("human",18f,0f,100f),o.f("ref",440f,430f,450f),
            o.optInt("range",0).coerceIn(0,2),o.optInt("custom",4095).coerceIn(1,4095))
    }
}
data class Band(val hz:Float,val db:Float=0f,val q:Float=1f) {
    fun json()=JSONArray().put(hz.toDouble()).put(db.toDouble()).put(q.toDouble())
}
val neutralBands=listOf(Band(110f),Band(400f),Band(3200f),Band(10500f))
data class Equalizer(val on:Boolean=false,val cut:Float=0f,val bands:List<Band> = neutralBands) {
    fun json()=JSONObject().put("on",on).put("cut",cut.toDouble()).put("bands",JSONArray(bands.map{it.json()}))
    companion object {
        fun read(o:JSONObject):Equalizer {
            val b=o.optJSONArray("bands")
            return Equalizer(o.optBoolean("on"),o.f("cut",0f,0f,350f),List(4){i->
                val a=b?.optJSONArray(i)
                if(a==null)neutralBands[i] else Band(a.getDouble(0).toFloat().coerceIn(30f,18000f),
                    a.getDouble(1).toFloat().coerceIn(-15f,15f),a.getDouble(2).toFloat().coerceIn(.35f,6f))
            })
        }
    }
}
data class Space(val on:Boolean=false,val wet:Float=16f,val time:Float=1.65f,
                 val predelay:Float=25f,val tone:Float=6300f,val width:Float=88f,val low:Float=165f) {
    val tail get()=if(on && wet>0f) ((time+predelay/1000f+.09f)*RATE).roundToInt() else 0
    fun json()=JSONObject().put("on",on).put("wet",wet.toDouble()).put("time",time.toDouble())
        .put("pre",predelay.toDouble()).put("tone",tone.toDouble()).put("width",width.toDouble()).put("low",low.toDouble())
    companion object {
        fun read(o:JSONObject)=Space(o.optBoolean("on"),o.f("wet",16f,0f,100f),o.f("time",1.65f,.2f,6f),
            o.f("pre",25f,0f,160f),o.f("tone",6300f,1000f,17000f),o.f("width",88f,0f,100f),o.f("low",165f,30f,600f))
    }
}
data class Strip(val name:String="",val db:Float=0f,val pan:Float=0f,val mute:Boolean=false,
                 val solo:Boolean=false,val bypass:Boolean=false,val tune:Tuning=Tuning(),
                 val eq:Equalizer=Equalizer(),val space:Space=Space()) {
    val gain get()=if(db<=-60f) 0f else linear(db)
    val hasFx get()=tune.on || eq.on || space.on
    fun label(index:Int)=name.ifBlank{defaultName(index)}
    fun json()=JSONObject().put("name",name).put("db",db.toDouble()).put("pan",pan.toDouble())
        .put("mute",mute).put("solo",solo).put("bypass",bypass)
        .put("tune",tune.json()).put("eq",eq.json()).put("reverb",space.json())
    companion object {
        fun read(o:JSONObject)=Strip(o.optString("name",""),o.f("db",0f,-60f,12f),o.f("pan",0f,-1f,1f),
            o.optBoolean("mute"),o.optBoolean("solo"),o.optBoolean("bypass"),
            Tuning.read(o.child("tune")),Equalizer.read(o.child("eq")),Space.read(o.child("reverb")))
    }
}
fun readStrips(a:JSONArray?)=List(BUS_COUNT+1){i->a?.optJSONObject(i)?.let{Strip.read(it)}?:Strip()}
fun Song.strip(i:Int,v:Strip)=copy(console=console.mapIndexed{j,s->if(j==i)v else s})
fun Song.routeOf(id:String?):Int?=lanes.firstNotNullOfOrNull{l->l.clips.find{it.id==id}?.let{l.route(it)}}
fun Song.assign(id:String,bus:Int)=clip(id){it.copy(bus=bus.coerceIn(1,BUS_COUNT))}
fun Song.countOn(i:Int)=lanes.sumOf{l->l.clips.count{i==0 || l.route(it)==i}}
fun Song.renderEnd():Int {
    var end=0
    for(l in lanes) for(c in l.clips) {
        val ch=console[l.route(c)]
        val tail=if(ch.bypass)0 else ch.space.tail
        end=max(end,c.end+tail+if(ch.eq.on && !ch.bypass) RATE/16 else 0)
    }
    val master=console[0]
    if(end>0 && !master.bypass) end+=master.space.tail+if(master.eq.on) RATE/16 else 0
    return min(end,LIMIT)
}
