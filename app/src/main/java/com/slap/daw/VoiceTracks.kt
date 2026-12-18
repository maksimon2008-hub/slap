package com.slap.daw

import android.media.MediaPlayer
import android.os.SystemClock
import java.io.File
import java.util.Base64

data class VoiceTrack(
    val id: String,
    val title: String,
    val path: String,
    val role: String,
    val durationMs: Long = 0L,
    val waveform: String = "",
    val volume: Float = 1f,
    val muted: Boolean = false
) {
    fun peaks(): List<Float> = waveform.split(",")
        .mapNotNull { it.toFloatOrNull() }
        .map { it.coerceIn(0f, 1f) }

    companion object {
        fun create(file: File, role: String, title: String = file.name): VoiceTrack =
            VoiceTrack(
                id = System.currentTimeMillis().toString() + "_" + file.name.hashCode().toString(),
                title = title,
                path = file.absolutePath,
                role = role
            )
    }
}

object VoiceProjectStore {
    private const val PREFS = "slap_voice_project"
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun load(context: android.content.Context): List<VoiceTrack> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        return prefs.getString("tracks", null)
            ?.split("\n")
            ?.mapNotNull(::decode)
            ?.filter { File(it.path).isFile }
            ?: emptyList()
    }

    fun save(context: android.content.Context, tracks: List<VoiceTrack>, bpm: Int, key: String, confidence: Float) {
        val encoded = tracks.joinToString("\n") { track ->
            listOf(
                track.id,
                track.title,
                track.path,
                track.role,
                track.durationMs.toString(),
                track.volume.coerceIn(0f, 1.5f).toString(),
                if (track.muted) "1" else "0",
                track.waveform
            ).joinToString("|") { value ->
                encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
            }
        }
        context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("tracks", encoded)
            .putInt("bpm", bpm.coerceIn(40, 240))
            .putString("musical_key", key)
            .putFloat("key_confidence", confidence.coerceIn(0f, 1f))
            .apply()
    }

    fun loadAnalysis(context: android.content.Context): Triple<Int, String, Float> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        return Triple(
            prefs.getInt("bpm", 0).coerceIn(0, 240),
            prefs.getString("musical_key", "—") ?: "—",
            prefs.getFloat("key_confidence", 0f).coerceIn(0f, 1f)
        )
    }

    private fun decode(line: String): VoiceTrack? {
        return try {
            val parts = line.split("|")
            if (parts.size != 8) return null
            val values = parts.map { String(decoder.decode(it), Charsets.UTF_8) }
            val duration = values[4].toLongOrNull() ?: 0L
            val volume = values[5].toFloatOrNull() ?: 1f
            VoiceTrack(
                id = values[0],
                title = values[1],
                path = values[2],
                role = values[3],
                durationMs = duration.coerceAtLeast(0L),
                volume = volume.coerceIn(0f, 1.5f),
                muted = values[6] == "1",
                waveform = values[7]
            )
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Starts all tracks as one multitrack session. MediaPlayer is used here so
 * imported AAC/MP3/OGG and device-supported formats can play without a PCM
 * copy of the complete song in memory.
 */
object VoiceSessionPlayer {
    private val lock = Any()
    private val players = linkedMapOf<String, MediaPlayer>()
    private var generation = 0
    @Volatile private var playing = false
    @Volatile private var startedAtMs = 0L

    fun isPlaying(): Boolean = playing

    fun positionMs(): Long {
        if (!playing) return 0L
        return (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
    }

    fun play(tracks: List<VoiceTrack>, onStarted: (Boolean) -> Unit) {
        stop()
        val active = tracks.filter { !it.muted && File(it.path).isFile }
        if (active.isEmpty()) {
            synchronized(lock) {
                playing = true
                startedAtMs = SystemClock.elapsedRealtime()
            }
            onStarted(true)
            return
        }

        val token: Int
        synchronized(lock) {
            generation += 1
            token = generation
        }

        var preparedCount = 0
        var failed = false
        var delivered = false
        val newPlayers = linkedMapOf<String, MediaPlayer>()

        fun finishPreparation() {
            val shouldStart = synchronized(lock) {
                if (token != generation || delivered) return
                delivered = true
                if (failed || preparedCount != active.size) {
                    playing = false
                    false
                } else {
                    players.clear()
                    players.putAll(newPlayers)
                    startedAtMs = SystemClock.elapsedRealtime()
                    playing = true
                    true
                }
            }
            if (shouldStart) {
                try {
                    // Players are prepared before any of them starts, keeping
                    // the backing beat and vocal lanes close to sample-aligned.
                    newPlayers.values.forEach { it.start() }
                    onStarted(true)
                } catch (_: Exception) {
                    stop()
                    onStarted(false)
                }
            } else {
                newPlayers.values.forEach { safeRelease(it) }
                onStarted(false)
            }
        }

        active.forEach { track ->
            val player = MediaPlayer()
            newPlayers[track.id] = player
            try {
                player.setVolume(track.volume.coerceIn(0f, 1.5f), track.volume.coerceIn(0f, 1.5f))
                player.setOnPreparedListener {
                    preparedCount += 1
                    if (preparedCount == active.size) finishPreparation()
                }
                player.setOnErrorListener { _, _, _ ->
                    failed = true
                    preparedCount += 1
                    if (preparedCount == active.size) finishPreparation()
                    true
                }
                player.setDataSource(track.path)
                player.prepareAsync()
            } catch (_: Exception) {
                failed = true
                preparedCount += 1
                if (preparedCount == active.size) finishPreparation()
            }
        }
    }

    fun setTrackVolume(id: String, volume: Float, muted: Boolean) {
        synchronized(lock) {
            players[id]?.setVolume(
                if (muted) 0f else volume.coerceIn(0f, 1.5f),
                if (muted) 0f else volume.coerceIn(0f, 1.5f)
            )
        }
    }

    fun stop() {
        val old = synchronized(lock) {
            generation += 1
            playing = false
            startedAtMs = 0L
            val copy = players.values.toList()
            players.clear()
            copy
        }
        old.forEach(::safeRelease)
    }

    private fun safeRelease(player: MediaPlayer) {
        try {
            player.setOnPreparedListener(null)
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
            if (player.isPlaying) player.stop()
        } catch (_: Exception) {
        }
        try {
            player.release()
        } catch (_: Exception) {
        }
    }
}
