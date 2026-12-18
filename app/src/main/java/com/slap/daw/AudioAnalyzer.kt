package com.slap.daw

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class AudioWaveformResult(
    val durationMs: Long,
    val waveform: String
)

/**
 * Lightweight on-device analysis of a short decoded section of the imported
 * beat. Uses Android's installed MediaCodec audio decoders, so MP3/M4A/AAC/OGG
 * support follows the codecs available on the device.
 */
object AudioWaveformAnalyzer {
    private const val ANALYSIS_SECONDS = 180
    private const val TARGET_RATE = 11_025
    private const val WAVEFORM_BARS = 256

    fun analyze(file: File): AudioWaveformResult? {
        val decoded = decodeForAnalysis(file) ?: return null
        if (decoded.samples.size < decoded.sampleRate) return null

        val waveform = buildWaveform(decoded.samples, WAVEFORM_BARS)
        val decodedDuration = (decoded.samples.size.toDouble() / decoded.sampleRate * 1000.0).toLong()
        val duration = mediaDurationMs(file) ?: decodedDuration
        return AudioWaveformResult(durationMs = duration, waveform = waveform)
    }

    private data class DecodedAudio(val samples: FloatArray, val sampleRate: Int)

    private fun decodeForAnalysis(file: File): DecodedAudio? {
        if (!file.isFile) return null
        if (file.extension.equals("wav", ignoreCase = true)) {
            val wave = AudioClipWave.decode(file, 0, 0)
            if (wave != null) {
                val decimation = 4
                val outputCount = min(ANALYSIS_SECONDS * 12_000, wave.frameCount / decimation)
                val samples = FloatArray(outputCount)
                for (index in 0 until outputCount) {
                    val frame = index * decimation
                    val left = wave.pcmStereo[frame * 2].toFloat() / Short.MAX_VALUE
                    val right = wave.pcmStereo[frame * 2 + 1].toFloat() / Short.MAX_VALUE
                    samples[index] = (left + right) * 0.5f
                }
                return DecodedAudio(samples, 12_000)
            }
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = index
                    inputFormat = format
                    break
                }
            }
            if (audioTrack < 0 || inputFormat == null) return null

            extractor.selectTrack(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else TARGET_RATE
            var channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            val decimation = max(1, sampleRate / TARGET_RATE)
            val analysisRate = max(1, sampleRate / decimation)
            val capacity = analysisRate * ANALYSIS_SECONDS
            val samples = FloatArray(capacity)
            var written = 0
            var sourceFrame = 0L
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()

            while (!outputDone && written < capacity) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex) ?: return null
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val presentationTime = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inputIndex, 0, size, presentationTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = codec.outputFormat
                        if (outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && info.size > 0) {
                            val buffer = outputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val channelCount = channels.coerceIn(1, 8)
                            when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT -> {
                                    while (buffer.remaining() >= 4 * channelCount && written < capacity) {
                                        var mono = 0.0
                                        repeat(channelCount) { mono += buffer.float.toDouble() }
                                        if (sourceFrame % decimation == 0L) {
                                            samples[written++] = (mono / channelCount).toFloat().coerceIn(-1f, 1f)
                                        }
                                        sourceFrame += 1L
                                    }
                                }
                                else -> {
                                    while (buffer.remaining() >= 2 * channelCount && written < capacity) {
                                        var mono = 0.0
                                        repeat(channelCount) { mono += buffer.short.toDouble() / Short.MAX_VALUE }
                                        if (sourceFrame % decimation == 0L) {
                                            samples[written++] = (mono / channelCount).toFloat().coerceIn(-1f, 1f)
                                        }
                                        sourceFrame += 1L
                                    }
                                }
                            }
                        }
                        outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }

            if (written < 1) null else DecodedAudio(samples.copyOf(written), analysisRate)
        } catch (_: Exception) {
            null
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    fun durationMs(file: File): Long? = mediaDurationMs(file)

    private fun mediaDurationMs(file: File): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        } catch (_: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun buildWaveform(samples: FloatArray, bars: Int): String {
        if (samples.isEmpty()) return ""
        val peaks = (0 until bars).map { bar ->
            val start = bar * samples.size / bars
            val end = ((bar + 1) * samples.size / bars).coerceAtMost(samples.size)
            var peak = 0f
            for (index in start until end) peak = max(peak, abs(samples[index]))
            (peak.coerceIn(0f, 1f) * 1000f).roundToInt() / 1000f
        }
        return peaks.joinToString(",")
    }
}
