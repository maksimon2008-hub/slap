package com.slap.daw

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class AudioAnalysisResult(
    val durationMs: Long,
    val bpm: Int,
    val musicalKey: String,
    val confidence: Float,
    val waveform: String
)

/**
 * Lightweight on-device analysis of a short decoded section of the imported
 * beat. Uses Android's installed MediaCodec audio decoders, so MP3/M4A/AAC/OGG
 * support follows the codecs available on the device.
 */
object AudioAnalyzer {
    private const val ANALYSIS_SECONDS = 75
    private const val TARGET_RATE = 11_025
    private const val WAVEFORM_BARS = 112

    fun analyze(file: File): AudioAnalysisResult? {
        val decoded = decodeForAnalysis(file) ?: return null
        if (decoded.samples.size < decoded.sampleRate * 8) return null

        val bpm = estimateBpm(decoded.samples, decoded.sampleRate)
        val (key, confidence) = estimateKey(decoded.samples, decoded.sampleRate)
        val waveform = buildWaveform(decoded.samples, WAVEFORM_BARS)
        val analysedDuration = (decoded.samples.size.toDouble() / decoded.sampleRate * 1000.0).toLong()
        val duration = mediaDurationMs(file) ?: analysedDuration

        return AudioAnalysisResult(
            durationMs = duration,
            bpm = bpm,
            musicalKey = key,
            confidence = confidence,
            waveform = waveform
        )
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

    private fun estimateBpm(samples: FloatArray, sampleRate: Int): Int {
        val window = 1024
        val hop = 512
        val frameCount = (samples.size - window).coerceAtLeast(0) / hop
        if (frameCount < 80) return 0

        val energy = FloatArray(frameCount)
        for (frame in 0 until frameCount) {
            val start = frame * hop
            var sum = 0.0
            for (i in 0 until window) {
                val value = samples[start + i].toDouble()
                sum += value * value
            }
            energy[frame] = sqrt(sum / window).toFloat()
        }

        val onset = FloatArray(frameCount)
        for (i in 1 until frameCount) {
            onset[i] = max(0f, energy[i] - energy[i - 1])
        }
        val mean = onset.average().toFloat()
        for (i in onset.indices) onset[i] = max(0f, onset[i] - mean * 0.35f)
        if (onset.none { it > 0.00001f }) return 0

        val secondsPerHop = hop.toDouble() / sampleRate
        val minLag = (60.0 / 190.0 / secondsPerHop).roundToInt().coerceAtLeast(1)
        val maxLag = (60.0 / 65.0 / secondsPerHop).roundToInt().coerceAtMost(frameCount / 2)
        var bestLag = 0
        var bestScore = Double.NEGATIVE_INFINITY

        for (lag in minLag..maxLag) {
            var correlation = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in lag until frameCount) {
                val a = onset[i].toDouble()
                val b = onset[i - lag].toDouble()
                correlation += a * b
                normA += a * a
                normB += b * b
            }
            val score = correlation / sqrt(max(1e-12, normA * normB))
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        if (bestLag == 0) return 0
        var bpm = (60.0 / (bestLag * secondsPerHop)).roundToInt()
        while (bpm < 75) bpm *= 2
        while (bpm > 180) bpm = (bpm / 2.0).roundToInt()
        return bpm.coerceIn(60, 200)
    }

    private fun estimateKey(samples: FloatArray, sampleRate: Int): Pair<String, Float> {
        val size = 8192
        if (samples.size < size) return "—" to 0f
        val chroma = DoubleArray(12)
        val real = DoubleArray(size)
        val imag = DoubleArray(size)
        var segments = 0

        val hop = size / 2
        var start = 0
        while (start + size <= samples.size) {
            for (i in 0 until size) {
                val window = 0.5 - 0.5 * cos(2.0 * PI * i / (size - 1))
                real[i] = samples[start + i].toDouble() * window
                imag[i] = 0.0
            }
            fft(real, imag)
            for (bin in 3 until size / 2) {
                val frequency = bin.toDouble() * sampleRate / size
                if (frequency !in 55.0..2100.0) continue
                val magnitude = kotlin.math.hypot(real[bin], imag[bin])
                val midi = (69.0 + 12.0 * log2(frequency / 440.0)).roundToInt()
                val pitchClass = ((midi % 12) + 12) % 12
                chroma[pitchClass] += magnitude
            }
            segments += 1
            start += hop
            if (segments >= 22) break
        }

        val chromaTotal = chroma.sum()
        if (chromaTotal < 0.0001) return "—" to 0f
        val chromaMean = chroma.average()
        for (i in chroma.indices) chroma[i] = max(0.0, chroma[i] - chromaMean * 0.25)

        val major = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
        val minor = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
        val names = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

        var best = Double.NEGATIVE_INFINITY
        var second = Double.NEGATIVE_INFINITY
        var bestName = "—"
        for (root in 0 until 12) {
            for ((profile, mode) in listOf(major to "major", minor to "minor")) {
                var score = 0.0
                var templateMean = profile.average()
                for (pitch in 0 until 12) {
                    score += (chroma[(pitch + root) % 12] - chromaMean) * (profile[pitch] - templateMean)
                }
                if (score > best) {
                    second = best
                    best = score
                    bestName = names[root] + " " + if (mode == "major") "мажор" else "минор"
                } else if (score > second) {
                    second = score
                }
            }
        }
        val confidence = if (best <= 0.0) 0f else ((best - second) / abs(best)).toFloat().coerceIn(0f, 1f)
        return bestName to confidence
    }

    private fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tempReal = real[i]
                real[i] = real[j]
                real[j] = tempReal
                val tempImag = imag[i]
                imag[i] = imag[j]
                imag[j] = tempImag
            }
        }

        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wLengthReal = cos(angle)
            val wLengthImag = kotlin.math.sin(angle)
            var start = 0
            while (start < n) {
                var wReal = 1.0
                var wImag = 0.0
                for (offset in 0 until length / 2) {
                    val even = start + offset
                    val odd = even + length / 2
                    val oddReal = real[odd] * wReal - imag[odd] * wImag
                    val oddImag = real[odd] * wImag + imag[odd] * wReal
                    real[odd] = real[even] - oddReal
                    imag[odd] = imag[even] - oddImag
                    real[even] += oddReal
                    imag[even] += oddImag
                    val nextWReal = wReal * wLengthReal - wImag * wLengthImag
                    wImag = wReal * wLengthImag + wImag * wLengthReal
                    wReal = nextWReal
                }
                start += length
            }
            length = length shl 1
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
