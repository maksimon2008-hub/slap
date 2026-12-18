package com.slap.daw

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.max

/**
 * App-private microphone recorder.
 * Captures mono PCM at 48 kHz and wraps each take in a standard WAV container.
 */
object AudioRecorder {
    const val SAMPLE_RATE = 48_000
    private const val CHANNELS = 1
    private const val BITS_PER_SAMPLE = 16

    private val lock = Any()

    @Volatile private var recording = false
    val isRecording: Boolean
        get() = recording
    @Volatile var isFinalizing: Boolean = false
        private set

    @Volatile private var activeRecord: AudioRecord? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var mostRecentFile: File? = null
    private val meterLock = Any()
    private val livePeakValues = ArrayList<Float>()
    @Volatile private var currentInputPeak = 0f
    fun liveWaveform(): List<Float> = synchronized(meterLock) { livePeakValues.toList() }
    fun inputPeak(): Float = currentInputPeak

    fun start(context: Context, preferredInputId: Int? = null): Boolean {
        synchronized(lock) {
            if (recording || isFinalizing) return false

            val directory = File(context.applicationContext.filesDir, "recordings")
            if (!directory.exists() && !directory.mkdirs()) return false

            val stamp = System.currentTimeMillis().toString()
            val rawFile = File(directory, "SLAP_TAKE_$stamp.pcm")
            val waveFile = File(directory, "SLAP_TAKE_$stamp.wav")

            val minimumBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minimumBuffer <= 0) return false

            val bufferBytes = max(minimumBuffer * 2, 8192)
            val audioRecord = try {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
            } catch (_: IllegalArgumentException) {
                return false
            } catch (_: SecurityException) {
                return false
            }

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                return false
            }

            if (preferredInputId != null) {
                val preferred = AudioRouteManager.inputDevices(context).firstOrNull { it.id == preferredInputId }
                if (preferred != null) {
                    try { audioRecord.setPreferredDevice(preferred) } catch (_: Exception) { }
                }
            }

            try {
                audioRecord.startRecording()
            } catch (_: IllegalStateException) {
                audioRecord.release()
                return false
            } catch (_: SecurityException) {
                audioRecord.release()
                return false
            }

            synchronized(meterLock) { livePeakValues.clear() }
            currentInputPeak = 0f
            recording = true
            isFinalizing = true
            activeRecord = audioRecord

            val thread = Thread({
                var capturedBytes = 0L
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                    FileOutputStream(rawFile).use { output ->
                        val samples = ShortArray(max(bufferBytes / 2, 1024))
                        val bytes = ByteArray(samples.size * 2)
                        while (recording) {
                            val count = audioRecord.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
                            if (count > 0) {
                                for (index in 0 until count) {
                                    val value = samples[index].toInt()
                                    bytes[index * 2] = (value and 0xFF).toByte()
                                    bytes[index * 2 + 1] = ((value shr 8) and 0xFF).toByte()
                                }
                                output.write(bytes, 0, count * 2)
                                var peak = 0
                                for (index in 0 until count) peak = max(peak, kotlin.math.abs(samples[index].toInt()))
                                currentInputPeak = (peak / 32768f).coerceIn(0f, 1f)
                                synchronized(meterLock) {
                                    livePeakValues.add((peak / 32768f).coerceIn(0f, 1f))
                                    if (livePeakValues.size > 3600) livePeakValues.removeAt(0)
                                }
                                capturedBytes += count * 2L
                            } else if (count == AudioRecord.ERROR_DEAD_OBJECT ||
                                count == AudioRecord.ERROR_INVALID_OPERATION
                            ) {
                                break
                            }
                        }
                    }
                } catch (_: Exception) {
                    // A partial take is still finalized when possible.
                } finally {
                    try {
                        if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            audioRecord.stop()
                        }
                    } catch (_: IllegalStateException) {
                    }
                    audioRecord.release()
                    activeRecord = null
                    recording = false

                    val saved = try {
                        if (capturedBytes > 0L) {
                            writeWaveFile(rawFile, waveFile, capturedBytes)
                            rawFile.delete()
                            waveFile
                        } else {
                            rawFile.delete()
                            null
                        }
                    } catch (_: Exception) {
                        rawFile.delete()
                        waveFile.delete()
                        null
                    }
                    if (saved != null) mostRecentFile = saved
                    isFinalizing = false
                    currentInputPeak = 0f
                    worker = null
                }
            }, "SLAP-MicrophoneRecorder").apply {
                isDaemon = true
                start()
            }
            worker = thread
            return true
        }
    }

    fun stop() {
        recording = false
        try {
            activeRecord?.stop()
        } catch (_: IllegalStateException) {
        } catch (_: SecurityException) {
        }
    }

    fun listRecordings(context: Context): List<File> {
        val directory = File(context.applicationContext.filesDir, "recordings")
        return directory.listFiles()
            ?.filter { it.isFile && it.extension.equals("wav", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun latestRecording(context: Context): File? {
        val cached = mostRecentFile
        return if (cached?.exists() == true) cached else listRecordings(context).firstOrNull()
    }

    private fun writeWaveFile(rawFile: File, waveFile: File, dataSize: Long) {
        require(dataSize in 1..(Int.MAX_VALUE.toLong() - 36L))
        val dataBytes = dataSize.toInt()
        FileOutputStream(waveFile).use { output ->
            output.writeAscii("RIFF")
            output.writeIntLe(36 + dataBytes)
            output.writeAscii("WAVE")
            output.writeAscii("fmt ")
            output.writeIntLe(16)
            output.writeShortLe(1)
            output.writeShortLe(CHANNELS)
            output.writeIntLe(SAMPLE_RATE)
            val byteRate = SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8
            output.writeIntLe(byteRate)
            output.writeShortLe(CHANNELS * BITS_PER_SAMPLE / 8)
            output.writeShortLe(BITS_PER_SAMPLE)
            output.writeAscii("data")
            output.writeIntLe(dataBytes)

            FileInputStream(rawFile).use { input ->
                val buffer = ByteArray(16 * 1024)
                var remaining = dataSize
                while (remaining > 0L) {
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    remaining -= read.toLong()
                }
            }
        }
    }

    private fun FileOutputStream.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun FileOutputStream.writeIntLe(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }

    private fun FileOutputStream.writeShortLe(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }
}
