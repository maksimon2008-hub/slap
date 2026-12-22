package studio.slap

import android.annotation.SuppressLint
import android.media.*
import android.os.Process
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.*

private const val BLOCK=240
internal fun framesBetween(later:Long,earlier:Long)=((later-earlier)*RATE/1_000_000_000L).toInt()
internal fun origin(stampNs:Long,frames:Long) = stampNs-frames*1_000_000_000L/RATE

/** Single producer and single consumer. Keep input separate from the output callback. */
class Take(private val file:File, private val device: AudioDeviceInfo?, @Volatile var listen:Boolean,
           val settings:CaptureSettings) {
    val recordBed=linear(settings.backingDb.toFloat())
    val monitorGain=settings.monitorGain
    val previewGain=if(settings.automatic) 1f else linear(settings.trimDb.toFloat())
    @Volatile var clippedAt=0L
    @Volatile var reading:Reading?=null
    private val peaks=ShortArray(LIMIT/BLOCK+2)
    private val ring=ShortArray(16384)
    @Volatile var captured=0
    @Volatile var alive=true
    @Volatile var firstNs=0L
    @Volatile var hardwareNs=0L
    @Volatile var problem:Throwable?=null
    @Volatile var meter=0f
    @Volatile var micName=""
    @Volatile var skip=-1
    @Volatile var synced=false
    private var read=0
    private var mic:AudioRecord?=null
    private var worker:Thread?=null
    private val monitorBlock=ShortArray(BLOCK)
    fun preview(from:Int,count:Int):Float {
        if(skip<0) return 0f
        val i=(skip+from)/BLOCK
        val length=min(peaks.size,(captured+BLOCK-1)/BLOCK)
        var v=0
        for(k in i until min(length,i+count/BLOCK+1)) v=max(v,peaks[k].toInt())
        return v/32768f
    }
    fun monitor():ShortArray? {
        if(!listen) return null
        val head=captured
        if(head-read>BLOCK*6) read=head-BLOCK*2
        if(head-read<BLOCK) return null
        for(i in 0 until BLOCK) monitorBlock[i]=ring[(read+i) and 16383]
        read+=BLOCK
        return monitorBlock
    }
    @SuppressLint("MissingPermission")
    fun start() {
        val format=AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val size=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        fun create(src:Int) = AudioRecord.Builder().setAudioSource(src).setAudioFormat(format)
            .setBufferSizeInBytes(max(size*2,8192)).build()
        val r=if(settings.raw) runCatching { create(MediaRecorder.AudioSource.UNPROCESSED) }
            .getOrElse { create(MediaRecorder.AudioSource.MIC) } else create(MediaRecorder.AudioSource.MIC)
        mic=r
        if(device!=null) check(r.setPreferredDevice(device)) { "Микрофон недоступен" }
        r.startRecording()
        check(r.recordingState==AudioRecord.RECORDSTATE_RECORDING) { "Не удалось включить микрофон" }
        worker=thread(name="SLAP input") {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val data=ShortArray(BLOCK)
                val ts=AudioTimestamp()
                WavWriter(file,1).use { writer ->
                    while(alive) {
                        val n=r.read(data,0,BLOCK,AudioRecord.READ_BLOCKING)
                        if(n<=0) {
                            if(!alive) break
                            error("Прерван сигнал микрофона ($n)")
                        }
                        val begin=captured
                        if(begin==0) {
                            firstNs=origin(System.nanoTime(),n.toLong())
                            micName=r.routedDevice?.productName?.toString()?:"Микрофон"
                        }
                        if(skip<0 && (begin/BLOCK)%6==0 && r.getTimestamp(ts,AudioTimestamp.TIMEBASE_MONOTONIC)==AudioRecord.SUCCESS
                            && ts.framePosition>0 && abs(ts.nanoTime-System.nanoTime())<1_000_000_000L) {
                            hardwareNs=origin(ts.nanoTime,ts.framePosition)
                        }
                        var top=0
                        for(i in 0 until n) {
                            ring[(begin+i) and 16383]=data[i]
                            top=max(top,abs(data[i].toInt()))
                        }
                        writer.write(data,n)
                        peaks[begin/BLOCK]=min(top,32767).toShort()
                        if(top>=32703) clippedAt=System.nanoTime()
                        meter=max(meter*0.965f,top/32768f)
                        captured=begin+n
                    }
                }
            } catch(t:Throwable) { problem=t }
            finally { alive=false }
        }
    }
    fun finish() {
        alive=false
        runCatching { mic?.stop() }
        worker?.join()
        runCatching { mic?.release() }
    }
    fun result(start:Int):Pair<Clip,Source>? {
        if(captured<=0 || !file.exists()) return null
        val source=Source(file)
        val off=skip.coerceIn(0,max(0,source.frames-MIN_CLIP))
        val length=min(LIMIT-start,source.frames-off)
        if(length<=0) return null
        val raw=Clip(file.name,"Дубль",start,length,off)
        val info=analyseVoice(source,raw)
        reading=info
        return raw.copy(gain=info.gain(settings)) to source
    }
}
data class Finished(val position:Int,val recording:Pair<Clip,Source>?,val error:Throwable?,val underruns:Int)

class Transport(
    @Volatile var song:Song,
    assets:Map<String,Source>,
    val start:Int,
    val take:Take?,
    private val finish:(Finished)->Unit
) {
    private val mix=Mixer(assets)
    fun levels()=mix.peaks
    fun note(i:Int)=mix.detected[i]
    fun aim(i:Int)=mix.aimed[i]
    @Volatile private var stop=false
    @Volatile private var rendered=0
    @Volatile private var readAt=0L
    @Volatile private var played=0
    @Volatile private var seekTo=-1
    @Volatile var meter=0f
    val position:Int get() {
        val input=take
        if(input!=null && input.skip>=0) return (start+max(0,input.captured-input.skip)).coerceAtMost(LIMIT-1)
        val time=readAt
        val extra=if(time!=0L) framesBetween(System.nanoTime(),time).coerceIn(0,960) else 0
        return if(seekTo>=0) seekTo else min(rendered,played+extra).coerceAtLeast(0)
    }
    fun stop(){ stop=true }
    fun seek(frame:Int){ if(take==null) seekTo=frame }
    fun run() {
        rendered=start; played=start
        thread(name="SLAP output") {
            var output:AudioTrack?=null
            var failure:Throwable?=null
            var result:Pair<Clip,Source>?=null
            var under=0
            var end=start
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                val format=AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
                val minBytes=AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT)
                val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(format).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setBufferSizeInBytes(max(8192,minBytes*2)).setTransferMode(AudioTrack.MODE_STREAM).build()
                output=track
                track.setBufferSizeInFrames(max(720,minBytes/4))
                val samples=ShortArray(BLOCK*2)
                val ts=AudioTimestamp()
                val rec=take
                rec?.start()
                val deadline=System.nanoTime()+3_000_000_000L
                while(rec!=null && rec.captured<BLOCK && rec.alive && !stop) {
                    check(System.nanoTime()<deadline){"Нет сигнала с микрофона"}
                    Thread.sleep(2)
                }
                var base=start
                var at=start
                var started=false
                var outNs=0L
                var fallback=0L
                var lastStamp=-1L
                var nextCheck=0
                var endSong=song
                var endFrame=if(rec!=null) LIMIT else endSong.renderEnd()
                var lastUnder=0
                var tailNs=0L
                while(!stop && at<LIMIT) {
                    if(rec!=null && !rec.alive) {
                        rec.problem?.let{throw it}
                        break
                    }
                    val latest=song
                    if(rec==null && latest!==endSong) { endSong=latest;endFrame=latest.renderEnd() }
                    val seek=seekTo
                    if(seek>=0) {
                        track.pause(); track.flush(); mix.reset()
                        tailNs=0L; started=false; base=seek; at=seek; played=seek; rendered=seek; readAt=0; seekTo=-1
                    }
                    if(at>=endFrame) {
                        if(!started || base+track.playbackHeadPosition>=endFrame) {end=endFrame; break}
                        if(tailNs==0L) {
                            tailNs=System.nanoTime()
                            val pad=ShortArray(track.bufferSizeInFrames*2)
                            track.write(pad,0,pad.size,AudioTrack.WRITE_NON_BLOCKING)
                        }
                        if(System.nanoTime()-tailNs>2_000_000_000L){end=endFrame; break}
                        played=base+track.playbackHeadPosition; readAt=System.nanoTime()
                        Thread.sleep(3)
                        continue
                    }
                    val n=min(BLOCK,endFrame-at)
                    meter=max(meter*0.93f,mix.render(song,at,n,samples,rec?.monitor(),rec?.monitorGain?:0f,rec?.recordBed))
                    if(at==base) for(k in 0 until min(n*2,192)) samples[k]=(samples[k]*k/192).toShort()
                    var done=0
                    while(done<n*2 && !stop) {
                        val w=track.write(samples,done,n*2-done,AudioTrack.WRITE_BLOCKING)
                        check(w>0) { "Ошибка вывода звука ($w)" }
                        done+=w
                    }
                    at+=done/2
                    rendered=at
                    if(!started) {
                        track.play()
                        started=true
                        fallback=System.nanoTime()
                    }
                    val head=track.playbackHeadPosition
                    val now=System.nanoTime()
                    played=base+head; readAt=now; end=played
                    if(rec!=null && rec.skip<0 && head>nextCheck) {
                        if(nextCheck==0) fallback=origin(now,head.toLong())
                        nextCheck=head+1440
                        if(track.getTimestamp(ts) && ts.framePosition>0 && abs(ts.nanoTime-now)<1_000_000_000L) {
                            if(lastStamp>0 && ts.framePosition>lastStamp) outNs=origin(ts.nanoTime,ts.framePosition)
                            lastStamp=ts.framePosition
                        }
                        val inputNs=rec.hardwareNs
                        if((outNs!=0L && inputNs!=0L) || head>RATE/3) {
                            val diff=framesBetween(if(outNs!=0L) outNs else fallback,if(inputNs!=0L) inputNs else rec.firstNs)
                            rec.synced=outNs!=0L && inputNs!=0L && diff in 0..RATE
                            // The time anchor is set exactly once, during capture. Never move a clip after stop.
                            val warmup=if(diff in 0..RATE) diff else framesBetween(fallback,rec.firstNs).coerceIn(0,RATE)
                            rec.skip=warmup.coerceIn(0,max(0,rec.captured-BLOCK))
                        }
                    }
                    if((at-base)%(BLOCK*40)==0 && track.underrunCount>lastUnder) {
                        lastUnder=track.underrunCount
                        track.setBufferSizeInFrames(track.bufferSizeInFrames+BLOCK)
                    }
                }
                under=track.underrunCount
            } catch(t:Throwable) { failure=t }
            finally {
                runCatching{output?.pause();output?.flush()}
                runCatching{output?.release()}
                take?.let { take ->
                    runCatching { take.finish(); result=take.result(start) }.onFailure { failure=it }
                    if(failure==null) failure=take.problem
                }
                finish(Finished(result?.first?.end?:end,result,failure,under))
            }
        }
    }
}
