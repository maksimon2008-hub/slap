package studio.slap

import java.io.*
import java.nio.*
import java.nio.channels.FileChannel
import kotlin.math.*

fun header(frames:Int, channels:Int):ByteArray {
    val size=frames*channels*2
    return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36+size); put("WAVEfmt ".toByteArray()); putInt(16)
        putShort(1); putShort(channels.toShort()); putInt(RATE); putInt(RATE*channels*2)
        putShort((channels*2).toShort()); putShort(16); put("data".toByteArray()); putInt(size)
    }.array()
}

/** One canonical PCM format for capture, decoded cache and mixdown. */
class WavWriter(val file:File, val channels:Int):Closeable {
    private val raw=FileOutputStream(file)
    private val out=BufferedOutputStream(raw,65536)
    private val bytes=ByteArray(32768)
    var frames=0
        private set
    init { out.write(header(0,channels)) }
    fun write(data:ShortArray, n:Int) {
        require(n%channels==0 && n<=bytes.size/2)
        require(frames+n/channels<=LIMIT) { "Файл длиннее двух часов" }
        var k=0
        for(i in 0 until n) {
            val x=data[i].toInt()
            bytes[k++]=x.toByte(); bytes[k++]=(x shr 8).toByte()
        }
        out.write(bytes,0,k)
        frames+=n/channels
    }
    override fun close() {
        out.use {
            out.flush()
            raw.channel.position(0)
            raw.write(header(frames,channels))
            raw.fd.sync()
        }
    }
}

class Source(file:File) {
    val channels:Int
    val pcm:ShortBuffer
    val frames:Int
    private val levels=ArrayList<ShortArray>()
    init {
        RandomAccessFile(file,"r").use { r ->
            r.seek(22); channels = r.readUnsignedByte()
            require(channels in 1..2 && r.length()>44)
            pcm=r.channel.map(FileChannel.MapMode.READ_ONLY,44,r.length()-44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        }
        frames=pcm.limit()/channels
        val peaks=ShortArray((frames+127)/128)
        var j=0
        for(i in peaks.indices) {
            val end=min(pcm.limit(), j+128*channels)
            var v=0
            while(j<end) v=max(v,abs(pcm.get(j++).toInt()))
            peaks[i]=min(v,32767).toShort()
        }
        levels.add(peaks)
        while(levels.last().size>1) {
            val a=levels.last()
            levels.add(ShortArray((a.size+1)/2) { max(a[it*2].toInt(),a[min(it*2+1,a.lastIndex)].toInt()).toShort() })
        }
    }
    fun peak(start:Int,width:Int):Float {
        if(start !in 0 until frames) return 0f
        var v=0
        val end=min(frames,start+width)
        if(width<100) {
            for(i in start*channels until end*channels) v=max(v,abs(pcm.get(i).toInt()))
        } else {
            var l=0
            while(l<levels.lastIndex && (128 shl l)*3<=width) l++
            val a=levels[l]
            for(i in (start shr (7+l))..((end-1) shr (7+l))) v=max(v,a[i].toInt())
        }
        return v/32768f
    }
}

/** Streaming, phase-continuous windowed sinc converter, including a low pass when downsampling. */
class Converter(private val rate:Int,private val output:WavWriter) {
    private val ch=output.channels
    private val ring=ShortArray(128)
    private val block=ShortArray(8192)
    private var count=0
    private var pos=0L
    private var used=0
    private val bank = if(rate==RATE) emptyArray() else Array(512) { i ->
        val cut=min(1.0,RATE.toDouble()/rate)*0.95
        val a=FloatArray(32) { j ->
            val t=j-15-i/512.0
            val v=if(t==0.0) cut else sin(PI*cut*t)/(PI*t)
            (v*(0.42+0.5*cos(PI*t/16)+0.08*cos(PI*t/8))).toFloat()
        }
        val sum=a.sum()
        for(j in a.indices) a[j]/=sum
        a
    }
    private fun emit(value:Short) {
        block[used++]=value
        if(used==block.size) { output.write(block,used); used=0 }
    }
    fun push(left:Short,right:Short) {
        if(rate==RATE) {
            emit(left)
            if(ch==2) emit(right)
            return
        }
        val index=(count and 63)*2
        ring[index]=left; ring[index+1]=right
        count++
        while(pos/RATE+16 < count) {
            val n=(pos/RATE).toInt()
            val f=bank[((pos%RATE)*512/RATE).toInt()]
            var l=0f; var r=0f
            for(k in 0..31) {
                val a=((n+k-15) and 63)*2
                l+=f[k]*ring[a]; r+=f[k]*ring[a+1]
            }
            emit(l.roundToInt().coerceIn(-32768,32767).toShort())
            if(ch==2) emit(r.roundToInt().coerceIn(-32768,32767).toShort())
            pos+=rate
        }
    }
    fun finish() {
        if(rate!=RATE) repeat(16){push(0,0)}
        if(used>0) output.write(block,used)
    }
}

fun interface AudioEffect { fun process(stereo:FloatArray,frames:Int) }
class Mixer(private val assets: Map<String,Source>,private val effects:List<AudioEffect> = emptyList()) {
    private val buf=FloatArray(8192)
    private val voice=FloatArray(8192)
    private val processor=VocalProcessor()
    private val paths=Array(BUS_COUNT+1){ChannelDsp()}
    private val music=Array(BUS_COUNT+1){FloatArray(8192)}
    private val vocals=Array(BUS_COUNT+1){FloatArray(8192)}
    private val used=BooleanArray(BUS_COUNT+1)
    private val tuning=HashMap<String,PitchReader>()
    private val coefficients=FloatArray(8192)
    val peaks=FloatArray((BUS_COUNT+1)*2)
    val detected=FloatArray(BUS_COUNT+1){-1f}
    val aimed=IntArray(BUS_COUNT+1){-1}
    fun reset(){
        processor.reset();previous.clear();used.fill(false);peaks.fill(0f)
        for(p in paths)p.clear()
        for(p in tuning.values)p.clear()
        detected.fill(-1f);aimed.fill(-1)
    }
    private val previous=HashMap<String,Float>()
    // Values are per lane. Set changes happen only at block boundaries.
    fun render(song:Song, at:Int, n:Int, dest:ShortArray, monitor:ShortArray?=null, level:Float=0f,recordBed:Float?=null):Float {
        require(n in 1..4096)
        buf.fill(0f,0,n*2);voice.fill(0f,0,n*2)
        for(i in 1..BUS_COUNT) {
            if(used[i] || paths[i].active()) {
                music[i].fill(0f,0,n*2);vocals[i].fill(0f,0,n*2)
            }
            used[i]=false;detected[i]=-1f;aimed[i]=-1
        }
        val rack=song.console
        var soloBus=false
        for(i in 1..BUS_COUNT) if(rack[i].solo)soloBus=true
        val solo=song.lanes.any{it.solo}
        for(li in song.lanes.indices) {
            val lane=song.lanes[li]
            val target=if(lane.mute || (solo && !lane.solo)) 0f else
                if(!lane.voice && recordBed!=null) lane.volume*recordBed else lane.volume
            val old=previous[lane.id]?:target
            if(old!=target || !previous.containsKey(lane.id)) previous[lane.id]=target
            if(old==0f && target==0f) continue
            for(ci in lane.clips.indices) {
                val c=lane.clips[ci]
                val from=max(at,c.start); val until=min(at+n,c.end)
                if(from>=until) continue
                val src=assets[c.file]?:continue
                val bus=lane.route(c)
                if(!used[bus] && !paths[bus].active()) {
                    music[bus].fill(0f,0,n*2);vocals[bus].fill(0f,0,n*2)
                }
                used[bus]=true
                val channel=if(lane.voice) vocals[bus] else music[bus]
                val ch=rack[bus]
                val shifter=if(ch.tune.on && !ch.bypass && ch.tune.amount>0f) {
                    val reader=tuning.getOrPut(c.id){PitchReader()}
                    val block=reader.read(src,c,c.offset+from-c.start,until-from,ch.tune)
                    detected[bus]=reader.pitch;aimed[bus]=reader.target
                    block
                } else null
                val pcm=src.pcm
                val step=src.channels
                var p=(c.offset+from-c.start)*step
                var out=(from-at)*2
                // A cut inside a continuous source is transparent. Smooth only exposed edges.
                val prev=lane.clips.getOrNull(ci-1)
                val next=lane.clips.getOrNull(ci+1)
                val joinLeft=prev!=null && prev.end==c.start && prev.file==c.file && lane.route(prev)==bus &&
                    prev.offset+prev.length==c.offset && prev.gain==c.gain && c.attack==0 && prev.release==0
                val joinRight=next!=null && c.end==next.start && c.file==next.file && lane.route(next)==bus &&
                    c.offset+c.length==next.offset && next.gain==c.gain && c.release==0 && next.attack==0
                val a=max(48,c.attack).toFloat()
                val b=max(48,c.release).toFloat()
                for(x in from until until) {
                    if(p+step>pcm.limit()) break
                    val g=if(target==old) target else old+(target-old)*min(1f,(x-at)/128f)
                    val env=min(1f,min(if(joinLeft)1f else (x-c.start)/a,if(joinRight)1f else (c.end-1-x)/b))
                    val scale=(g*c.gain*env)/32768f
                    val left:Float
                    val right:Float
                    if(shifter!=null) {
                        val j=(x-from)*2
                        left=shifter[j]*scale;right=shifter[j+1]*scale;p+=step
                    } else {
                        left=pcm.get(p++)*scale
                        right=if(step==2) pcm.get(p++)*scale else left
                    }
                    channel[out++]+=left; channel[out++]+=right
                }
            }
        }
        // Detect dynamics across the vocal lanes without feeding the beat into the compressor.
        for(bus in 1..BUS_COUNT) {
            val ch=rack[bus]
            if(!used[bus] || ch.mute || (soloBus && !ch.solo) || ch.db<=-60f)continue
            val v=vocals[bus]
            for(k in 0 until n*2)voice[k]+=v[k]
        }
        processor.sum(coefficients,voice,n,song.vocals,recordBed!=null,true)
        var sounded=false
        for(bus in 1..BUS_COUNT) {
            val path=paths[bus]
            val strip=rack[bus]
            if(used[bus] || path.active()) {
                sounded=true
                val b=music[bus];val v=vocals[bus]
                for(i in 0 until n) {
                    val j=2*i;val a=coefficients[j];val g=coefficients[j+1]
                    b[j]=b[j]*a+v[j]*g;b[j+1]=b[j+1]*a+v[j+1]*g
                }
                path.run(b,n,strip,!soloBus || strip.solo,used[bus])
                for(k in 0 until n*2)buf[k]+=b[k]
            }
            peaks[bus*2]=max(peaks[bus*2]*.94f,if(used[bus]||path.active())path.peakL else 0f)
            peaks[bus*2+1]=max(peaks[bus*2+1]*.94f,if(used[bus]||path.active())path.peakR else 0f)
        }
        // The headphone monitor stays dry and bypasses recorded-clip pitch analysis.
        if(monitor!=null) for(i in 0 until n) {
            val v=monitor[i]*level/32768f
            buf[i*2]+=v;buf[i*2+1]+=v
        }
        for(i in effects.indices) effects[i].process(buf,n)
        paths[0].run(buf,n,rack[0],true,sounded || monitor!=null)
        val top=processor.output(buf,n,dest,song.vocals.protect || recordBed!=null)
        var l=0;var r=0
        for(i in 0 until n){l=max(l,abs(dest[2*i].toInt()));r=max(r,abs(dest[2*i+1].toInt()))}
        peaks[0]=max(peaks[0]*.94f,l/32768f);peaks[1]=max(peaks[1]*.94f,r/32768f)
        return top
    }
    fun export(song:Song,stream:OutputStream) {
        reset()
        val n=song.renderEnd()
        require(n>0)
        val data=ShortArray(8192)
        val bytes=ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
        val block=bytes.asShortBuffer()
        stream.write(header(n,2))
        var i=0
        while(i<n) {
            val size=min(n-i,240)
            render(song,i,size,data)
            block.clear(); block.put(data,0,size*2)
            stream.write(bytes.array(),0,size*4)
            i+=size
        }
        stream.flush()
    }
}
