package com.slap.daw

import android.content.Context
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

    fun load(context: Context): List<VoiceTrack> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString("tracks", null)
            ?.split("\n")
            ?.mapNotNull(::decode)
            ?.filter { File(it.path).isFile }
            ?: emptyList()
    }

    fun save(context: Context, tracks: List<VoiceTrack>, bpm: Int, key: String, confidence: Float) {
        val encoded = tracks.joinToString("\n") { track ->
            listOf(
                track.id,
                track.title,
                track.path,
                track.role,
                track.durationMs.toString(),
                track.volume.coerceIn(0f, 1f).toString(),
                if (track.muted) "1" else "0",
                track.waveform
            ).joinToString("|") { value ->
                encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
            }
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("tracks", encoded)
            .putInt("bpm", bpm.coerceIn(0, 240))
            .putString("musical_key", key)
            .putFloat("key_confidence", confidence.coerceIn(0f, 1f))
            .apply()
    }

    fun loadAnalysis(context: Context): Triple<Int, String, Float> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
            VoiceTrack(
                id = values[0],
                title = values[1],
                path = values[2],
                role = values[3],
                durationMs = (values[4].toLongOrNull() ?: 0L).coerceAtLeast(0L),
                volume = (values[5].toFloatOrNull() ?: 1f).coerceIn(0f, 1f),
                muted = values[6] == "1",
                waveform = values[7]
            )
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Schedules all prepared tracks to start together. Playback is best-effort
 * synchronized by Android MediaPlayer, not sample-accurate.
 */
object VoiceSessionPlayer {
    private val lock = Any()
    private val players = linkedMapOf<String, MediaPlayer>()
    private val pendingPlayers = mutableListOf<MediaPlayer>()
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

        val token = synchronized(lock) { ++generation }
        val candidates = active.associate { it.id to MediaPlayer() }
        synchronized(lock) { pendingPlayers.addAll(candidates.values) }

        var preparedCount = 0
        var completionCount = 0
        var failed = false
        var preparationFinished = false

        fun finishPreparation() {
            val outcome = synchronized(lock) {
                when {
                    token != generation || preparationFinished -> 0
                    preparedCount < active.size -> 0
                    else -> {
                        preparationFinished = true
                        pendingPlayers.removeAll(candidates.values.toSet())
                        if (failed) {
                            -1
                        } else {
                            players.clear()
                            players.putAll(candidates)
                            startedAtMs = SystemClock.elapsedRealtime()
                            playing = true
                            1
                        }
                    }
                }
            }

            when (outcome) {
                1 -> {
                    try {
                        candidates.values.forEach { it.start() }
                        onStarted(true)
                    } catch (_: Exception) {
                        stop()
                        onStarted(false)
                    }
                }
                -1 -> {
                    candidates.values.forEach(::safeRelease)
                    onStarted(false)
                }
                else -> Unit
            }
        }

        active.forEach { track ->
            val player = candidates.getValue(track.id)
            try {
                val gain = track.volume.coerceIn(0f, 1f)
                player.setVolume(gain, gain)
                player.setOnPreparedListener {
                    preparedCount += 1
                    finishPreparation()
                }
                player.setOnCompletionListener {
                    val allFinished = synchronized(lock) {
                        if (token != generation) {
                            false
                        } else {
                            completionCount += 1
                            completionCount >= active.size
                        }
                    }
                    if (allFinished) playing = false
                }
                player.setOnErrorListener { _, _, _ ->
                    failed = true
                    preparedCount += 1
                    finishPreparation()
                    true
                }
                player.setDataSource(track.path)
                player.prepareAsync()
            } catch (_: Exception) {
                failed = true
                preparedCount += 1
                finishPreparation()
            }
        }
    }

    fun setTrackVolume(id: String, volume: Float, muted: Boolean) {
        synchronized(lock) {
            val gain = if (muted) 0f else volume.coerceIn(0f, 1f)
            try {
                players[id]?.setVolume(gain, gain)
            } catch (_: IllegalStateException) {
            }
        }
    }

    fun stop() {
        val old = synchronized(lock) {
            generation += 1
            playing = false
            startedAtMs = 0L
            val copy = (players.values + pendingPlayers).distinct()
            players.clear()
            pendingPlayers.clear()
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
