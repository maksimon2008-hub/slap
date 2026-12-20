package com.slap.daw

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlin.math.roundToInt

data class VoiceTrack(
    val id: String,
    val title: String,
    val path: String,
    val role: String,
    val durationMs: Long = 0L,
    val waveform: String = "",
    val volume: Float = 1f,
    val muted: Boolean = false,
    val startMs: Long = 0L,
    val laneId: String = id,
    val sourceOffsetMs: Long = 0L,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val gainPointDb: Float = 0f,
    val mixerChannel: Int = 0,
    val sourceDurationMs: Long = durationMs
) {
    fun peaks(): List<Float> = waveform.split(",")
        .mapNotNull { it.toFloatOrNull() }
        .map { it.coerceIn(0f, 1f) }

    /** Waveform section corresponding to the visible source range, not a rescaled full file. */
    fun visiblePeaks(): List<Float> {
        val all = peaks()
        if (all.isEmpty()) return all
        val sourceLength = sourceDurationMs.coerceAtLeast(durationMs + sourceOffsetMs).coerceAtLeast(1L)
        val from = ((sourceOffsetMs.toDouble() / sourceLength) * all.size).toInt().coerceIn(0, all.size)
        val to = (((sourceOffsetMs + durationMs).toDouble() / sourceLength) * all.size)
            .toInt().coerceIn(from, all.size)
        return all.subList(from, to.coerceAtLeast((from + 1).coerceAtMost(all.size)))
    }

    companion object {
        fun create(file: File, role: String, title: String = file.name): VoiceTrack {
            val id = UUID.randomUUID().toString()
            return VoiceTrack(id = id, title = title, path = file.absolutePath, role = role, laneId = id)
        }
    }
}

object VoiceProjectStore {
    private const val PREFS_PREFIX = "slap_voice_project_"
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun load(context: Context, projectId: String): List<VoiceTrack> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_PREFIX + projectId, Context.MODE_PRIVATE)
        return prefs.getString("tracks", null)
            ?.split("\n")
            ?.mapNotNull(::decode)
            ?.filter { File(it.path).isFile }
            ?: emptyList()
    }

    fun save(context: Context, projectId: String, tracks: List<VoiceTrack>, tempo: Int) {
        val encoded = tracks.joinToString("\n") { track ->
            listOf(
                track.id,
                track.title,
                track.path,
                track.role,
                track.durationMs.toString(),
                track.volume.coerceIn(0f, 1f).toString(),
                if (track.muted) "1" else "0",
                track.waveform,
                track.startMs.coerceAtLeast(0L).toString(),
                track.laneId,
                track.sourceOffsetMs.coerceAtLeast(0L).toString(),
                track.fadeInMs.coerceAtLeast(0L).toString(),
                track.fadeOutMs.coerceAtLeast(0L).toString(),
                track.gainPointDb.coerceIn(-12f, 6f).toString(),
                track.mixerChannel.coerceIn(0, 9).toString(),
                track.sourceDurationMs.coerceAtLeast(track.durationMs + track.sourceOffsetMs).toString()
            ).joinToString("|") { value ->
                encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
            }
        }
        context.applicationContext.getSharedPreferences(PREFS_PREFIX + projectId, Context.MODE_PRIVATE)
            .edit()
            .putString("tracks", encoded)
            .putInt("tempo", tempo.coerceIn(40, 240))
            .apply()
    }

    fun loadTempo(context: Context, projectId: String): Int {
        return context.applicationContext.getSharedPreferences(PREFS_PREFIX + projectId, Context.MODE_PRIVATE)
            .getInt("tempo", 120).coerceIn(40, 240)
    }

    private fun decode(line: String): VoiceTrack? {
        return try {
            val parts = line.split("|")
            if (parts.size != 8 && parts.size != 10 && parts.size != 11 && parts.size != 15 && parts.size != 16) return null
            val values = parts.map { String(decoder.decode(it), Charsets.UTF_8) }
            val id = values[0]
            VoiceTrack(
                id = id,
                title = values[1],
                path = values[2],
                role = values[3],
                durationMs = (values[4].toLongOrNull() ?: 0L).coerceAtLeast(0L),
                volume = (values[5].toFloatOrNull() ?: 1f).coerceIn(0f, 1f),
                muted = values[6] == "1",
                waveform = values[7],
                startMs = if (values.size >= 10) (values[8].toLongOrNull() ?: 0L).coerceAtLeast(0L) else 0L,
                laneId = if (values.size >= 10) values[9] else id,
                sourceOffsetMs = if (values.size >= 11) (values[10].toLongOrNull() ?: 0L).coerceAtLeast(0L) else 0L,
                fadeInMs = if (values.size >= 15) (values[11].toLongOrNull() ?: 0L).coerceAtLeast(0L) else 0L,
                fadeOutMs = if (values.size >= 15) (values[12].toLongOrNull() ?: 0L).coerceAtLeast(0L) else 0L,
                gainPointDb = if (values.size >= 15) (values[13].toFloatOrNull() ?: 0f).coerceIn(-12f, 6f) else 0f,
                mixerChannel = if (values.size >= 15) (values[14].toIntOrNull() ?: 0).coerceIn(0, 9) else 0,
                sourceDurationMs = if (values.size >= 16) (values[15].toLongOrNull() ?: 0L).coerceAtLeast(0L) else ((values[4].toLongOrNull() ?: 0L) + (if (values.size >= 11) values[10].toLongOrNull() ?: 0L else 0L))
            )
        } catch (_: Exception) {
            null
        }
    }
}


data class MixerChannel(
    val index: Int,
    val name: String = "INSERT ${index + 1}",
    val volume: Float = 1f,
    val pan: Float = 0f,
    val muted: Boolean = false,
    val solo: Boolean = false
)

data class MixerSettings(
    val channels: List<MixerChannel> = (0 until 10).map { MixerChannel(it) },
    val masterVolume: Float = 1f,
    val masterMuted: Boolean = false
) {
    companion object {
        fun defaults() = MixerSettings()
    }
}

object MixerStore {
    private fun prefs(context: Context, projectId: String) =
        context.getSharedPreferences("slap_voice_project_" + projectId, Context.MODE_PRIVATE)

    fun load(context: Context, projectId: String): MixerSettings {
        val p = prefs(context, projectId)
        val channels = (0 until 10).map { index ->
            MixerChannel(
                index = index,
                name = p.getString("mixer_name_$index", "INSERT ${index + 1}") ?: "INSERT ${index + 1}",
                volume = p.getFloat("mixer_volume_$index", 1f).coerceIn(0f, 1.5f),
                pan = p.getFloat("mixer_pan_$index", 0f).coerceIn(-1f, 1f),
                muted = p.getBoolean("mixer_mute_$index", false),
                solo = p.getBoolean("mixer_solo_$index", false)
            )
        }
        return MixerSettings(
            channels = channels,
            masterVolume = p.getFloat("mixer_master_volume", 1f).coerceIn(0f, 1.5f),
            masterMuted = p.getBoolean("mixer_master_mute", false)
        )
    }

    fun save(context: Context, projectId: String, mixer: MixerSettings) {
        val edit = prefs(context, projectId).edit()
            .putFloat("mixer_master_volume", mixer.masterVolume.coerceIn(0f, 1.5f))
            .putBoolean("mixer_master_mute", mixer.masterMuted)
        mixer.channels.take(10).forEach { channel ->
            val i = channel.index.coerceIn(0, 9)
            edit.putString("mixer_name_$i", channel.name.take(18))
                .putFloat("mixer_volume_$i", channel.volume.coerceIn(0f, 1.5f))
                .putFloat("mixer_pan_$i", channel.pan.coerceIn(-1f, 1f))
                .putBoolean("mixer_mute_$i", channel.muted)
                .putBoolean("mixer_solo_$i", channel.solo)
        }
        edit.apply()
    }
}


data class SlapProject(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val totalWorkMs: Long,
    val trackCount: Int,
    val tempo: Int,
    val audioDurationMs: Long
)

object ProjectLibrary {
    private const val DIRECTORY = "slap_projects"
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private fun root(context: Context) = File(context.filesDir, DIRECTORY).apply { mkdirs() }
    private fun dir(context: Context, id: String) = File(root(context), id)
    private fun metaFile(context: Context, id: String) = File(dir(context, id), "project.meta")

    fun list(context: Context): List<SlapProject> {
        migrateLegacyProject(context)
        return root(context).listFiles()?.filter { it.isDirectory }?.mapNotNull { folder ->
            try {
                val lines = File(folder, "project.meta").readLines(Charsets.UTF_8)
                if (lines.size < 3) return@mapNotNull null
                val updated = lines.getOrNull(1)?.toLongOrNull() ?: folder.lastModified()
                SlapProject(
                    id = folder.name,
                    name = String(decoder.decode(lines[0]), Charsets.UTF_8),
                    createdAt = lines.getOrNull(4)?.toLongOrNull() ?: updated,
                    updatedAt = updated,
                    totalWorkMs = lines.getOrNull(5)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                    trackCount = lines[2].toIntOrNull() ?: 0,
                    tempo = lines.getOrNull(3)?.toIntOrNull()?.coerceIn(40, 240) ?: 120,
                    audioDurationMs = lines.getOrNull(6)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                )
            } catch (_: Exception) { null }
        }?.sortedByDescending { it.updatedAt } ?: emptyList()
    }

    fun get(context: Context, id: String): SlapProject? = list(context).firstOrNull { it.id == id }

    private fun migrateLegacyProject(context: Context) {
        if (root(context).listFiles()?.any { it.isDirectory } == true) return
        val legacy = context.getSharedPreferences("slap_voice_project", Context.MODE_PRIVATE)
        val oldTracks = legacy.getString("tracks", null) ?: return
        val id = UUID.randomUUID().toString()
        if (!dir(context, id).mkdirs()) return
        val tempo = legacy.getInt("tempo", 120).coerceIn(40, 240)
        val now = System.currentTimeMillis()
        val count = oldTracks.split("\n").count { it.isNotBlank() }
        writeMeta(context, SlapProject(id, "Мой первый проект", now, now, 0L, count, tempo, 0L))
        context.getSharedPreferences("slap_voice_project_" + id, Context.MODE_PRIVATE).edit()
            .putString("tracks", oldTracks).putInt("tempo", tempo).commit()
    }

    fun create(context: Context, name: String): SlapProject? {
        val clean = name.trim().take(48)
        if (clean.isBlank()) return null
        val id = UUID.randomUUID().toString()
        if (!dir(context, id).mkdirs()) return null
        val now = System.currentTimeMillis()
        val project = SlapProject(id, clean, now, now, 0L, 0, 120, 0L)
        writeMeta(context, project)
        VoiceProjectStore.save(context, id, emptyList(), 120)
        return project
    }

    fun addWorkTime(context: Context, id: String, deltaMs: Long) {
        if (deltaMs <= 0L) return
        val old = get(context, id) ?: return
        writeMeta(context, old.copy(totalWorkMs = old.totalWorkMs + deltaMs, updatedAt = System.currentTimeMillis()))
    }

    fun delete(context: Context, id: String): Boolean {
        if (id.isBlank() || !dir(context, id).isDirectory) return false
        val ownedTracks = VoiceProjectStore.load(context, id)
        val otherPaths = list(context).filter { it.id != id }
            .flatMap { VoiceProjectStore.load(context, it.id) }.map { it.path }.toSet()
        ownedTracks.map { it.path }.filter { it !in otherPaths }.forEach { path ->
            try { File(path).delete(); File(path + ".pre-normalize").delete() } catch (_: Exception) { }
        }
        context.getSharedPreferences("slap_voice_project_" + id, Context.MODE_PRIVATE).edit().clear().commit()
        return dir(context, id).deleteRecursively()
    }

    fun update(context: Context, id: String, tracks: List<VoiceTrack>, tempo: Int) {
        if (!dir(context, id).isDirectory) return
        val old = get(context, id)
        val now = System.currentTimeMillis()
        writeMeta(context, SlapProject(
            id, old?.name ?: "Без названия", old?.createdAt ?: now, now,
            old?.totalWorkMs ?: 0L, tracks.size, tempo.coerceIn(40, 240),
            tracks.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
        ))
    }

    private fun writeMeta(context: Context, p: SlapProject) {
        val file = metaFile(context, p.id)
        file.parentFile?.mkdirs()
        file.writeText(
            encoder.encodeToString(p.name.toByteArray(Charsets.UTF_8)) + "\n" +
                p.updatedAt + "\n" + p.trackCount + "\n" + p.tempo + "\n" +
                p.createdAt + "\n" + p.totalWorkMs + "\n" + p.audioDurationMs,
            Charsets.UTF_8
        )
    }
}

/** Connected Android audio input/output devices. A null device ID restores Android automatic routing. */
object AudioRouteManager {
    private const val PREFS = "slap_audio_routes"
    private const val INPUT_ID = "input_device_id"
    private const val OUTPUT_ID = "output_device_id"

    fun inputDevices(context: Context): List<AudioDeviceInfo> {
        val manager = context.getSystemService(AudioManager::class.java)
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.isSource }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun outputDevices(context: Context): List<AudioDeviceInfo> {
        val manager = context.getSystemService(AudioManager::class.java)
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun selectedInputId(context: Context): Int? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(INPUT_ID)) prefs.getInt(INPUT_ID, -1).takeIf { it > 0 } else null
    }

    fun selectedOutputId(context: Context): Int? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(OUTPUT_ID)) prefs.getInt(OUTPUT_ID, -1).takeIf { it > 0 } else null
    }

    fun saveInput(context: Context, id: Int?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (id == null) remove(INPUT_ID) else putInt(INPUT_ID, id)
        }.apply()
    }

    fun saveOutput(context: Context, id: Int?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (id == null) remove(OUTPUT_ID) else putInt(OUTPUT_ID, id)
        }.apply()
    }

    fun selectedInput(context: Context): AudioDeviceInfo? {
        val id = selectedInputId(context) ?: return null
        return inputDevices(context).firstOrNull { it.id == id }
    }

    fun selectedOutput(context: Context): AudioDeviceInfo? {
        val id = selectedOutputId(context) ?: return null
        return outputDevices(context).firstOrNull { it.id == id }
    }

    fun deviceName(device: AudioDeviceInfo): String {
        val name = try { device.productName?.toString()?.takeIf { it.isNotBlank() } } catch (_: Exception) { null }
        val kind = when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Встроенный микрофон"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Динамик планшета"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Проводная гарнитура"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Проводные наушники"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth-гарнитура"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth-аудио"
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB-аудиоустройство"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-гарнитура"
            AudioDeviceInfo.TYPE_HDMI -> "HDMI-аудио"
            AudioDeviceInfo.TYPE_LINE_ANALOG -> "Аналоговый линейный выход"
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Цифровой линейный выход"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Разговорный динамик"
            else -> "Аудиоустройство"
        }
        return if (name != null && !name.equals(kind, ignoreCase = true)) "$kind · $name" else kind
    }
}

/**
 * MediaPlayer still uses Android's platform decoder and clock. This supports seeking and
 * timeline offsets, but does not promise sample-accurate inter-track synchronization.
 */
/**
 * A looped, pre-rendered 4/4 click track. AudioTrack's static playback clock keeps
 * the beat spacing in the audio domain instead of relying on coroutine delays.
 */
object SlapMetronome {
    private const val SAMPLE_RATE = 48_000
    private const val BEATS_PER_BAR = 4
    private val lock = Any()
    private var track: AudioTrack? = null

    fun start(context: Context, bpm: Int, timelinePositionMs: Long) {
        stop()
        val safeBpm = bpm.coerceIn(40, 240)
        val framesPerBeat = (SAMPLE_RATE * 60.0 / safeBpm).roundToInt().coerceAtLeast(1)
        val totalFrames = framesPerBeat * BEATS_PER_BAR
        val samples = ShortArray(totalFrames)
        val clickFrames = (SAMPLE_RATE * 0.035).roundToInt().coerceAtLeast(1)

        for (beat in 0 until BEATS_PER_BAR) {
            val start = beat * framesPerBeat
            val frequency = if (beat == 0) 1760.0 else 1180.0
            val amplitude = if (beat == 0) 0.82 else 0.58
            val length = minOf(clickFrames, framesPerBeat)
            for (i in 0 until length) {
                val envelope = kotlin.math.exp(-i.toDouble() / (SAMPLE_RATE * 0.009))
                val wave = kotlin.math.sin(2.0 * Math.PI * frequency * i / SAMPLE_RATE)
                val value = (wave * envelope * amplitude * Short.MAX_VALUE)
                    .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                samples[start + i] = value.toShort()
            }
        }

        val audioTrack = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
        } catch (_: Exception) {
            return
        }

        try {
            val written = audioTrack.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            if (written != samples.size) {
                audioTrack.release()
                return
            }
            audioTrack.setLoopPoints(0, totalFrames - 1, -1)
            val barDurationMs = 240_000.0 / safeBpm
            val positionInBarMs = timelinePositionMs.coerceAtLeast(0L) % barDurationMs.toLong().coerceAtLeast(1L)
            val startFrame = ((positionInBarMs / barDurationMs) * totalFrames)
                .toInt().coerceIn(0, totalFrames - 1)
            audioTrack.setPlaybackHeadPosition(startFrame)
            AudioRouteManager.selectedOutput(context)?.let { audioTrack.setPreferredDevice(it) }
            audioTrack.setVolume(0.72f)
            synchronized(lock) {
                track = audioTrack
                audioTrack.play()
            }
        } catch (_: Exception) {
            try { audioTrack.release() } catch (_: Exception) { }
        }
    }

    fun stop() {
        val old = synchronized(lock) {
            val value = track
            track = null
            value
        }
        if (old != null) {
            try { if (old.playState == AudioTrack.PLAYSTATE_PLAYING) old.pause() } catch (_: Exception) { }
            try { old.flush() } catch (_: Exception) { }
            try { old.release() } catch (_: Exception) { }
        }
    }
}

object VoiceSessionPlayer {
    private val lock = Any()
    private val handler = Handler(Looper.getMainLooper())
    private val players = linkedMapOf<String, MediaPlayer>()
    private val pendingPlayers = mutableListOf<MediaPlayer>()
    private val scheduledStarts = mutableListOf<Runnable>()
    private val trackStartPositions = mutableMapOf<String, Long>()
    private val trackSourceOffsets = mutableMapOf<String, Long>()
    // A MediaPlayer seek is asynchronous. Keep each track paused until its seek has
    // completed and its timeline start position has actually been reached.
    private val seekReady = mutableMapOf<String, Boolean>()
    private val startNotBeforeMs = mutableMapOf<String, Long>()
    private var currentTracks: List<VoiceTrack> = emptyList()
    private var currentMixer: MixerSettings = MixerSettings.defaults()
    private var generation = 0
    @Volatile private var playing = false
    @Volatile private var startedAtMs = 0L
    @Volatile private var sessionStartPositionMs = 0L

    fun isPlaying(): Boolean = playing

    fun positionMs(): Long {
        if (!playing) return sessionStartPositionMs
        return (sessionStartPositionMs + SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
    }

    fun play(context: Context, tracks: List<VoiceTrack>, startPositionMs: Long, onStarted: (Boolean) -> Unit, mixer: MixerSettings = MixerSettings.defaults()) {
        stop()
        val active = tracks.filter { track ->
            File(track.path).isFile &&
                (track.durationMs <= 0L || startPositionMs < track.startMs + track.durationMs)
        }
        val token = synchronized(lock) {
            ++generation
            sessionStartPositionMs = startPositionMs.coerceAtLeast(0L)
            tokenValue()
        }
        if (active.isEmpty()) {
            synchronized(lock) {
                startedAtMs = SystemClock.elapsedRealtime()
                playing = true
            }
            onStarted(true)
            return
        }

        val candidates = active.associate { it.id to MediaPlayer() }
        synchronized(lock) {
            pendingPlayers.addAll(candidates.values)
            currentTracks = active
            currentMixer = mixer
            trackStartPositions.clear()
            active.forEach {
                trackStartPositions[it.id] = it.startMs
                trackSourceOffsets[it.id] = it.sourceOffsetMs
            }
        }
        var preparedCount = 0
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
                        if (failed) -1 else {
                            players.clear()
                            players.putAll(candidates)
                            seekReady.clear()
                            startNotBeforeMs.clear()
                            active.forEach { track ->
                                seekReady[track.id] = true
                                startNotBeforeMs[track.id] = maxOf(startPositionMs, track.startMs)
                            }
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
                        val outputDevice = AudioRouteManager.selectedOutput(context)
                        applyMixForPosition(startPositionMs)
                        active.forEach { track ->
                            val player = candidates.getValue(track.id)
                            val localPosition = (startPositionMs - track.startMs).coerceAtLeast(0L) + track.sourceOffsetMs
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                player.setPreferredDevice(outputDevice)
                            }
                            val requiredTimelinePosition = maxOf(startPositionMs, track.startMs)
                            synchronized(lock) {
                                seekReady[track.id] = localPosition <= 0L
                                startNotBeforeMs[track.id] = requiredTimelinePosition
                            }
                            if (localPosition > 0L) {
                                player.setOnSeekCompleteListener {
                                    synchronized(lock) {
                                        if (token == generation && players[track.id] === player) {
                                            seekReady[track.id] = true
                                            startIfReadyLocked(track.id, player)
                                        }
                                    }
                                }
                                player.seekTo(
                                    localPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                                    MediaPlayer.SEEK_CLOSEST_SYNC
                                )
                            }
                            val delayMs = (track.startMs - startPositionMs).coerceAtLeast(0L)
                            if (delayMs == 0L) {
                                if (localPosition <= 0L) player.start()
                            } else {
                                val task = Runnable {
                                    synchronized(lock) {
                                        if (token == generation) startIfReadyLocked(track.id, player)
                                    }
                                }
                                synchronized(lock) { scheduledStarts.add(task) }
                                handler.postDelayed(task, delayMs)
                            }
                        }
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
                player.setVolume(0f, 0f)
                player.setOnPreparedListener {
                    preparedCount += 1
                    finishPreparation()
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

    private fun tokenValue(): Int = generation

    /** Must be called while holding [lock]. */
    private fun startIfReadyLocked(id: String, player: MediaPlayer) {
        if (!playing || players[id] !== player || seekReady[id] != true) return
        val requiredPosition = startNotBeforeMs[id] ?: trackStartPositions[id] ?: 0L
        if (positionMs() < requiredPosition) return
        try {
            if (!player.isPlaying) player.start()
        } catch (_: IllegalStateException) {
            // The player may still be transitioning internally; the next seek/start
            // callback will retry without tearing down the whole session.
        } catch (_: Exception) {
        }
    }

    fun seekToPosition(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        synchronized(lock) {
            if (!playing) { sessionStartPositionMs = target; return }
            scheduledStarts.forEach(handler::removeCallbacks)
            scheduledStarts.clear()
            sessionStartPositionMs = target
            startedAtMs = SystemClock.elapsedRealtime()
            players.forEach { (id, player) ->
                val trackStart = trackStartPositions[id] ?: 0L
                val sourceOffset = trackSourceOffsets[id] ?: 0L
                val local = (target - trackStart).coerceAtLeast(0L) + sourceOffset
                startNotBeforeMs[id] = maxOf(target, trackStart)
                seekReady[id] = false
                try {
                    if (target < trackStart && player.isPlaying) player.pause()
                    player.setOnSeekCompleteListener {
                        synchronized(lock) {
                            if (players[id] === player) {
                                seekReady[id] = true
                                startIfReadyLocked(id, player)
                            }
                        }
                    }
                    player.seekTo(
                        local.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        MediaPlayer.SEEK_CLOSEST_SYNC
                    )
                    if (target < trackStart) {
                        val task = Runnable {
                            synchronized(lock) { startIfReadyLocked(id, player) }
                        }
                        scheduledStarts.add(task)
                        handler.postDelayed(task, trackStart - target)
                    }
                } catch (_: Exception) {
                    // Preserve the session if one decoder rejects a seek. Mark it ready
                    // so its scheduled timeline start can still recover independently.
                    seekReady[id] = true
                    startIfReadyLocked(id, player)
                }
            }
        }
    }

    fun updateMix(positionMs: Long, tracks: List<VoiceTrack>, mixer: MixerSettings) {
        synchronized(lock) {
            currentTracks = tracks
            currentMixer = mixer
            applyMixForPosition(positionMs)
        }
    }

    private fun applyMixForPosition(positionMs: Long) {
        val allChannels = currentMixer.channels
        val soloActive = allChannels.any { it.solo }
        val masterGain = if (currentMixer.masterMuted) 0f else currentMixer.masterVolume.coerceIn(0f, 1.5f)
        players.forEach { (id, player) ->
            val track = currentTracks.firstOrNull { it.id == id } ?: return@forEach
            val channel = allChannels.getOrNull(track.mixerChannel.coerceIn(0, 9)) ?: MixerChannel(0)
            val elapsed = (positionMs - track.startMs).coerceAtLeast(0L)
            val duration = track.durationMs.coerceAtLeast(1L)
            val progress = (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            val fadeInProgress = if (track.fadeInMs > 0L) (elapsed.toFloat() / track.fadeInMs).coerceIn(0f, 1f) else 1f
            val remaining = (duration - elapsed).coerceAtLeast(0L)
            val fadeOutProgress = if (track.fadeOutMs > 0L) (remaining.toFloat() / track.fadeOutMs).coerceIn(0f, 1f) else 1f
            // Equal-power style curves are smoother and easier to hear than a linear volume ramp.
            val fadeIn = kotlin.math.sin(fadeInProgress * (Math.PI.toFloat() / 2f))
            val fadeOut = kotlin.math.sin(fadeOutProgress * (Math.PI.toFloat() / 2f))
            val middleGain = Math.pow(10.0, track.gainPointDb.coerceIn(-12f, 6f).toDouble() / 20.0).toFloat()
            val pointGain = if (progress <= .5f) 1f + (middleGain - 1f) * (progress * 2f)
                else middleGain + (1f - middleGain) * ((progress - .5f) * 2f)
            val soloMuted = soloActive && !channel.solo
            val muted = track.muted || channel.muted || soloMuted || currentMixer.masterMuted
            val gain = if (muted) 0f else (track.volume * channel.volume * masterGain * fadeIn * fadeOut * pointGain).coerceIn(0f, 1f)
            val pan = channel.pan.coerceIn(-1f, 1f)
            val left = gain * if (pan > 0f) 1f - pan else 1f
            val right = gain * if (pan < 0f) 1f + pan else 1f
            try { player.setVolume(left.coerceIn(0f, 1f), right.coerceIn(0f, 1f)) } catch (_: IllegalStateException) { }
        }
    }

    fun setTrackVolume(id: String, volume: Float, muted: Boolean) {
        synchronized(lock) {
            val gain = if (muted) 0f else volume.coerceIn(0f, 1f)
            try { players[id]?.setVolume(gain, gain) } catch (_: IllegalStateException) { }
        }
    }

    fun setOutputDevice(context: Context, id: Int?) {
        val device = if (id == null) null else AudioRouteManager.outputDevices(context).firstOrNull { it.id == id }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            synchronized(lock) {
                players.values.forEach { player ->
                    try { player.setPreferredDevice(device) } catch (_: Exception) { }
                }
            }
        }
    }

    fun stop() {
        val old = synchronized(lock) {
            generation += 1
            playing = false
            startedAtMs = 0L
            scheduledStarts.forEach(handler::removeCallbacks)
            scheduledStarts.clear()
            val copy = (players.values + pendingPlayers).distinct()
            trackStartPositions.clear()
            trackSourceOffsets.clear()
            seekReady.clear()
            startNotBeforeMs.clear()
            currentTracks = emptyList()
            currentMixer = MixerSettings.defaults()
            players.clear()
            pendingPlayers.clear()
            copy
        }
        old.forEach(::safeRelease)
    }

    private fun safeRelease(player: MediaPlayer) {
        try {
            player.setOnPreparedListener(null)
            player.setOnErrorListener(null)
            if (player.isPlaying) player.stop()
        } catch (_: Exception) { }
        try { player.release() } catch (_: Exception) { }
    }
}
