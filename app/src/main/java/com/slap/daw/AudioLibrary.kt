package com.slap.daw

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

object AudioLibrary {
    private const val MAX_IMPORT_BYTES = 512L * 1024L * 1024L
    private val supportedExtensions = setOf("wav", "mp3", "m4a", "aac", "ogg", "flac")

    fun listUserAudio(context: Context): List<File> {
        val imported = File(context.applicationContext.filesDir, "imports")
            .listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in supportedExtensions }
            .orEmpty()
        return (AudioRecorder.listRecordings(context) + imported)
            .sortedByDescending { it.lastModified() }
    }

    fun typeLabel(file: File): String =
        if (file.parentFile?.name == "recordings") "RECORDED TAKE" else "IMPORTED AUDIO"

    fun importAudio(context: Context, uri: Uri): File? {
        val resolver = context.applicationContext.contentResolver
        val directory = File(context.applicationContext.filesDir, "imports")
        if (!directory.exists() && !directory.mkdirs()) return null

        val originalName = queryDisplayName(context, uri)
            ?: uri.lastPathSegment?.substringAfterLast("/")
            ?: "SLAP_AUDIO"
        val extension = originalName.substringAfterLast('.', "").lowercase()
        if (extension !in supportedExtensions) return null

        val safeName = originalName
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .takeLast(96)
            .ifBlank { "SLAP_AUDIO.$extension" }
        val destination = File(directory, System.currentTimeMillis().toString() + "_" + safeName)

        return try {
            val input = resolver.openInputStream(uri) ?: return null
            input.use { source ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var copied = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_IMPORT_BYTES) { "Audio file exceeds 512 MB" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (destination.length() > 0L) destination else {
                destination.delete()
                null
            }
        } catch (_: Exception) {
            destination.delete()
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
