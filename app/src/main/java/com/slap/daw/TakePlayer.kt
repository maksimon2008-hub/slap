package com.slap.daw

import android.media.MediaPlayer
import java.io.File

/**
 * Lightweight playback for WAV takes created by AudioRecorder.
 * Arrangement clip playback will use a separate scheduler later.
 */
object TakePlayer {
    private val lock = Any()

    @Volatile private var player: MediaPlayer? = null
    @Volatile private var activePath: String? = null
    @Volatile private var preparing = false

    fun isActive(file: File): Boolean =
        activePath == file.absolutePath && (preparing || player != null)

    fun play(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        stop()

        val candidate = MediaPlayer()
        synchronized(lock) {
            player = candidate
            activePath = file.absolutePath
            preparing = true
        }

        candidate.setOnPreparedListener { mediaPlayer ->
            synchronized(lock) {
                if (player !== candidate) {
                    mediaPlayer.release()
                    return@setOnPreparedListener
                }
                preparing = false
                try {
                    mediaPlayer.start()
                } catch (_: IllegalStateException) {
                    releaseCurrent(candidate)
                }
            }
        }
        candidate.setOnCompletionListener {
            releaseCurrent(candidate)
        }
        candidate.setOnErrorListener { _, _, _ ->
            releaseCurrent(candidate)
            true
        }

        return try {
            candidate.setDataSource(file.absolutePath)
            candidate.prepareAsync()
            true
        } catch (_: Exception) {
            releaseCurrent(candidate)
            false
        }
    }

    fun stop() {
        val current = synchronized(lock) {
            val value = player
            player = null
            activePath = null
            preparing = false
            value
        }
        if (current != null) {
            try {
                if (current.isPlaying) current.stop()
            } catch (_: IllegalStateException) {
            }
            try {
                current.release()
            } catch (_: IllegalStateException) {
            }
        }
    }

    private fun releaseCurrent(candidate: MediaPlayer) {
        val shouldRelease = synchronized(lock) {
            if (player === candidate) {
                player = null
                activePath = null
                preparing = false
                true
            } else false
        }
        if (shouldRelease) {
            try {
                candidate.release()
            } catch (_: IllegalStateException) {
            }
        }
    }
}
