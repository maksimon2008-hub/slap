package com.slap.daw

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Persistent description of an audio clip placed on the Arrangement timeline.
 * startStep uses sixteenth-note steps (64 steps = four bars).
 */
data class AudioClipDescriptor(
    val path: String,
    val name: String,
    val trackIndex: Int,
    val startStep: Int,
    val gain: Float = 0.82f
) {
    fun encode(): String = listOf(
        path,
        name.replace("|", "_").replace("\n", "_"),
        trackIndex.toString(),
        startStep.toString(),
        gain.coerceIn(0f, 1.5f).toString()
    ).joinToString("|")

    companion object {
        fun parse(value: String): AudioClipDescriptor? {
            val parts = value.split("|")
            if (parts.size != 5) return null
            val track = parts[2].toIntOrNull() ?: return null
            val step = parts[3].toIntOrNull() ?: return null
            val gain = parts[4].toFloatOrNull() ?: return null
            if (parts[0].isBlank() || parts[1].isBlank()) return null
            if (track !in 0..31 || step !in 0..4095) return null
            return AudioClipDescriptor(
                path = parts[0],
                name = parts[1],
                trackIndex = track,
                startStep = step,
                gain = gain.coerceIn(0f, 1.5f)
            )
        }
    }
}

/** Interleaved stereo PCM16 audio ready for the AudioTrack render thread. */
data class LoadedAudioClip(
    val descriptor: AudioClipDescriptor,
    val pcmStereo: ShortArray
) {
    val frameCount: Int
        get() = pcmStereo.size / 2
}

/**
 * Initial Arrangement audio engine decoder.
 *
 * Supports uncompressed PCM16 WAV at mono/stereo and resamples it to 48 kHz.
 * Compressed formats are deliberately rejected here; Browser preview can still
 * use Android MediaPlayer for those formats.
 */
object AudioClipWave {
    private const val OUTPUT_RATE = 48_000
    private const val MAX_OUTPUT_FRAMES = OUTPUT_RATE * 166
    private const val MAX_SOURCE_BYTES = 64L * 1024L * 1024L

    fun decode(
        file: File,
        trackIndex: Int,
        startStep: Int,
        gain: Float = 0.82f
    ): LoadedAudioClip? {
        if (!file.isFile || !file.extension.equals("wav", ignoreCase = true)) return null
        if (trackIndex !in 0..31 || startStep !in 0..4095) return null

        return try {
            RandomAccessFile(file, "r").use { input ->
                if (input.length() < 44L) return null
                if (input.readAscii(4) != "RIFF") return null
                input.readIntLe()
                if (input.readAscii(4) != "WAVE") return null

                var formatCode = 0
                var channels = 0
                var sampleRate = 0
                var blockAlign = 0
                var bitsPerSample = 0
                var dataOffset = -1L
                var dataSize = 0L

                while (input.filePointer + 8L <= input.length()) {
                    val chunkId = input.readAscii(4)
                    val chunkSize = input.readIntLe().toLong() and 0xFFFF_FFFFL
                    val chunkStart = input.filePointer
                    val chunkEnd = chunkStart + chunkSize
                    if (chunkEnd > input.length()) return null

                    when (chunkId) {
                        "fmt " -> {
                            if (chunkSize < 16L) return null
                            formatCode = input.readUnsignedShortLe()
                            channels = input.readUnsignedShortLe()
                            sampleRate = input.readIntLe()
                            input.readIntLe() // byte rate
                            blockAlign = input.readUnsignedShortLe()
                            bitsPerSample = input.readUnsignedShortLe()
                        }
                        "data" -> {
                            dataOffset = chunkStart
                            dataSize = chunkSize
                        }
                    }

                    input.seek(chunkEnd + (chunkSize and 1L))
                    if (formatCode != 0 && dataOffset >= 0L) break
                }

                if (formatCode != 1 || bitsPerSample != 16) return null
                if (channels !in 1..2 || sampleRate !in 8_000..96_000) return null
                if (blockAlign != channels * 2 || dataOffset < 0L) return null
                if (dataSize <= 0L || dataSize > MAX_SOURCE_BYTES || dataSize > Int.MAX_VALUE) return null

                val sourceFrames = dataSize / blockAlign
                if (sourceFrames <= 0L) return null
                val outputFrames = (sourceFrames.toDouble() * OUTPUT_RATE / sampleRate)
                    .roundToInt()
                if (outputFrames !in 1..MAX_OUTPUT_FRAMES) return null

                val sourceBytes = ByteArray(dataSize.toInt())
                input.seek(dataOffset)
                input.readFully(sourceBytes)

                val output = ShortArray(outputFrames * 2)
                val sourceStep = sampleRate.toDouble() / OUTPUT_RATE.toDouble()

                for (frame in 0 until outputFrames) {
                    val sourcePosition = frame * sourceStep
                    val firstFrame = floor(sourcePosition).toLong().coerceIn(0L, sourceFrames - 1L)
                    val secondFrame = (firstFrame + 1L).coerceAtMost(sourceFrames - 1L)
                    val fraction = sourcePosition - firstFrame.toDouble()

                    val leftFirst = sourceSample(sourceBytes, firstFrame, 0, channels).toDouble()
                    val leftSecond = sourceSample(sourceBytes, secondFrame, 0, channels).toDouble()
                    val rightChannel = if (channels == 2) 1 else 0
                    val rightFirst = sourceSample(sourceBytes, firstFrame, rightChannel, channels).toDouble()
                    val rightSecond = sourceSample(sourceBytes, secondFrame, rightChannel, channels).toDouble()

                    output[frame * 2] = interpolate(leftFirst, leftSecond, fraction)
                    output[frame * 2 + 1] = interpolate(rightFirst, rightSecond, fraction)
                }

                val descriptor = AudioClipDescriptor(
                    path = file.absolutePath,
                    name = file.name,
                    trackIndex = trackIndex,
                    startStep = startStep,
                    gain = gain.coerceIn(0f, 1.5f)
                )
                LoadedAudioClip(descriptor, output)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sourceSample(bytes: ByteArray, frame: Long, channel: Int, channels: Int): Short {
        val offset = (frame.toInt() * channels + channel) * 2
        val value = (bytes[offset].toInt() and 0xFF) or (bytes[offset + 1].toInt() shl 8)
        return value.toShort()
    }

    private fun interpolate(first: Double, second: Double, fraction: Double): Short {
        return (first + (second - first) * fraction)
            .roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }

    private fun RandomAccessFile.readAscii(count: Int): String {
        val bytes = ByteArray(count)
        readFully(bytes)
        return String(bytes, Charsets.US_ASCII)
    }

    private fun RandomAccessFile.readIntLe(): Int {
        val b0 = readUnsignedByte()
        val b1 = readUnsignedByte()
        val b2 = readUnsignedByte()
        val b3 = readUnsignedByte()
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private fun RandomAccessFile.readUnsignedShortLe(): Int {
        val b0 = readUnsignedByte()
        val b1 = readUnsignedByte()
        return b0 or (b1 shl 8)
    }
}
