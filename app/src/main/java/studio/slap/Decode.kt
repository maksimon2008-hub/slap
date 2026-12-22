package studio.slap

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.media.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class Decoder(private val resolver: ContentResolver) {
    fun import(uri:Uri,dir:File):Pair<Clip,Source> {
        val name = runCatching { resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) else null
        } }.getOrNull() ?: "Аудио"
        val id=uid()
        val original=File(dir,id+".original")
        val audio=File(dir,"$id.wav")
        try {
            resolver.openInputStream(uri)!!.use { src->original.outputStream().use{src.copyTo(it,131072)} }
            decode(original,audio)
            val s=Source(audio)
            return Clip(audio.name,name,0,s.frames) to s
        } catch(e:Exception) {
            original.delete(); audio.delete()
            throw e
        }
    }

    private fun decode(input:File,target:File) {
        val extractor=MediaExtractor()
        var decoder:MediaCodec?=null
        var wav:WavWriter?=null
        var converter:Converter?=null
        var channels=0
        var rate=0
        var enc=AudioFormat.ENCODING_PCM_16BIT
        fun setup(f:MediaFormat) {
            val r=f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val c=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            require(r in 4000..384000 && c in 1..2) { "Поддерживается моно или стерео" }
            if(f.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc=f.getInteger(MediaFormat.KEY_PCM_ENCODING)
            if(converter!=null) {
                require(c==channels && r==rate) { "Изменение формата внутри файла" }
                return
            }
            channels=c; rate=r
            val writer=WavWriter(target,channels)
            wav=writer; converter=Converter(rate,writer)
        }
        fun consume(bytes:ByteBuffer) {
            bytes.order(ByteOrder.LITTLE_ENDIAN)
            val conv=converter!!
            while(bytes.hasRemaining()) {
                val l=sample(bytes,enc)
                val r=if(channels==2) sample(bytes,enc) else l
                conv.push(l,r)
            }
        }
        try {
            extractor.setDataSource(input.path)
            val index=(0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
            } ?: error("В файле нет доступной аудиодорожки")
            extractor.selectTrack(index)
            val fmt=extractor.getTrackFormat(index)
            val mime=fmt.getString(MediaFormat.KEY_MIME)!!
            if(mime=="audio/raw") {
                setup(fmt)
                val block=ByteBuffer.allocateDirect(1024*1024)
                while(true) {
                    block.clear()
                    val n=extractor.readSampleData(block,0)
                    if(n<0) break
                    block.position(0); block.limit(n)
                    consume(block)
                    if(!extractor.advance()) break
                }
            } else {
                val codec=MediaCodec.createDecoderByType(mime)
                decoder=codec
                codec.configure(fmt,null,null,0)
                codec.start()
                var sent=false
                val info=MediaCodec.BufferInfo()
                var stalled=0
                while(true) {
                    if(!sent) {
                        val j=codec.dequeueInputBuffer(5000)
                        if(j>=0) {
                            val b=codec.getInputBuffer(j)!!
                            b.clear()
                            val n=extractor.readSampleData(b,0)
                            if(n<0) {
                                codec.queueInputBuffer(j,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sent=true
                            } else {
                                codec.queueInputBuffer(j,0,n,max(0L,extractor.sampleTime),0)
                                extractor.advance()
                            }
                            stalled=0
                        }
                    }
                    val k=codec.dequeueOutputBuffer(info,5000)
                    if(k==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) setup(codec.outputFormat)
                    if(k>=0) {
                        stalled=0
                        if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                            if(converter==null) setup(codec.outputFormat)
                            val buf=codec.getOutputBuffer(k)!!
                            buf.position(info.offset); buf.limit(info.offset+info.size)
                            consume(buf)
                        }
                        codec.releaseOutputBuffer(k,false)
                        if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) break
                    }
                    check(stalled++<2000) { "Декодер не отвечает" }
                }
            }
            converter?.finish()
            check((wav?.frames?:0)>0) { "Пустая аудиодорожка" }
        } finally {
            runCatching { decoder?.release() }
            extractor.release()
            wav?.close()
        }
    }
    private fun sample(b:ByteBuffer,enc:Int):Short = when(enc) {
        AudioFormat.ENCODING_PCM_16BIT -> b.short
        AudioFormat.ENCODING_PCM_FLOAT -> (b.float*32768).roundToInt().coerceIn(-32768,32767).toShort()
        AudioFormat.ENCODING_PCM_8BIT -> (((b.get().toInt() and 255)-128) shl 8).toShort()
        21 -> { b.get(); b.short }
        22 -> (b.int shr 16).toShort()
        else -> error("Неизвестный PCM-формат")
    }
}
