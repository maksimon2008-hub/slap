package com.slap.daw

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Reversible peak normalization for SLAP mono PCM16 WAV vocal takes. */
object AudioNormalizer {
    private const val TARGET_PEAK = 0.8912509f // -1 dBFS
    private const val HEADER_SIZE = 44L

    fun normalize(file: File): Boolean {
        if (!file.isFile || !file.name.endsWith(".wav", true)) return false
        val backup = backupFile(file)
        val temp = File(file.parentFile, file.name + ".normalizing")
        return try {
            RandomAccessFile(file, "r").use { input ->
                val header = ByteArray(44)
                input.readFully(header)
                if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(header, 8, 4, Charsets.US_ASCII) != "WAVE" ||
                    String(header, 12, 4, Charsets.US_ASCII) != "fmt " ||
                    littleShort(header, 20) != 1 || littleShort(header, 22) != 1 ||
                    littleShort(header, 34) != 16 || String(header, 36, 4, Charsets.US_ASCII) != "data"
                ) return false
                val dataSize = littleInt(header, 40).coerceAtLeast(0)
                if (dataSize <= 0 || dataSize % 2 != 0 || file.length() < HEADER_SIZE + dataSize) return false
                var peak = 0
                val buffer = ByteArray(32 * 1024)
                var remaining = dataSize.toLong()
                input.seek(HEADER_SIZE)
                while (remaining > 0) {
                    val count = input.read(buffer, 0, min(buffer.size.toLong(), remaining).toInt())
                    if (count <= 0) break
                    var i = 0
                    while (i + 1 < count) {
                        val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)).toShort().toInt()
                        peak = maxOf(peak, abs(sample))
                        i += 2
                    }
                    remaining -= count
                }
                if (peak == 0) return false
                val gain = TARGET_PEAK * 32767f / peak.toFloat()
                if (gain <= 1.001f) return true
                RandomAccessFile(temp, "rw").use { output ->
                    output.setLength(0)
                    output.write(header)
                    input.seek(HEADER_SIZE)
                    remaining = dataSize.toLong()
                    while (remaining > 0) {
                        val count = input.read(buffer, 0, min(buffer.size.toLong(), remaining).toInt())
                        if (count <= 0) break
                        var i = 0
                        while (i + 1 < count) {
                            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)).toShort().toInt()
                            val value = (sample * gain).roundToInt().coerceIn(-32768, 32767)
                            buffer[i] = value.toByte()
                            buffer[i + 1] = (value shr 8).toByte()
                            i += 2
                        }
                        output.write(buffer, 0, count)
                        remaining -= count
                    }
                }
            }
            if (!backup.exists()) file.copyTo(backup, overwrite = false)
            temp.copyTo(file, overwrite = true)
            temp.delete()
            true
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    fun undo(file: File): Boolean {
        val backup = backupFile(file)
        if (!backup.isFile) return false
        return try {
            backup.copyTo(file, overwrite = true)
            backup.delete()
            true
        } catch (_: Exception) { false }
    }

    fun canUndo(file: File): Boolean = backupFile(file).isFile
    private fun backupFile(file: File) = File(file.parentFile, file.name + ".pre-normalize")
    private fun littleShort(bytes: ByteArray, offset: Int) =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
    private fun littleInt(bytes: ByteArray, offset: Int) =
        littleShort(bytes, offset) or (littleShort(bytes, offset + 2) shl 16)
}
