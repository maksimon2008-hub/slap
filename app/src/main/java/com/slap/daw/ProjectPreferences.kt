package com.slap.daw

import android.content.Context
import java.io.File

private val defaultMidiNotes = listOf("2:1", "2:2", "2:3", "5:5", "5:6", "8:10", "8:11", "8:12")
private val defaultMidiVelocities = listOf(92, 82, 105, 72, 96, 88, 76, 110, 64, 92, 80, 104, 70, 90, 78, 100)

data class ProjectMetadata(
    val name: String = "MIDNIGHT DEMO",
    val bpm: Int = 124,
    val meter: String = "4/4",
    val keySignature: String = "F MIN",
    val midiNotes: List<String> = defaultMidiNotes,
    val midiVelocities: List<Int> = defaultMidiVelocities,
    val audioClips: List<String> = emptyList()
)

object ProjectPreferences {
    private const val PREFS_NAME = "slap_project_metadata"

    fun load(context: Context): ProjectMetadata {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val notes = (prefs.getString("midi_notes", null)
            ?.split(",")
            ?.filter { token ->
                val parts = token.split(":")
                parts.size == 2 &&
                    (parts[0].toIntOrNull() ?: -1) in 0..11 &&
                    (parts[1].toIntOrNull() ?: -1) in 0..15
            }
            ?: defaultMidiNotes).distinct()

        val savedVelocities = prefs.getString("midi_velocities", null)
            ?.split(",")
            ?.mapNotNull { it.toIntOrNull()?.coerceIn(1, 127) }
            ?: defaultMidiVelocities
        val velocities = (0 until 16).map { index ->
            savedVelocities.getOrElse(index) { defaultMidiVelocities[index] }
        }

        val audioClips = prefs.getString("audio_clips", null)
            ?.split("\n")
            ?.mapNotNull { AudioClipDescriptor.parse(it) }
            ?.filter { descriptor -> File(descriptor.path).isFile }
            ?.map { descriptor -> descriptor.encode() }
            ?: emptyList()

        return ProjectMetadata(
            name = prefs.getString("project_name", "MIDNIGHT DEMO") ?: "MIDNIGHT DEMO",
            bpm = prefs.getInt("project_bpm", 124).coerceIn(60, 200),
            meter = prefs.getString("project_meter", "4/4") ?: "4/4",
            keySignature = prefs.getString("project_key", "F MIN") ?: "F MIN",
            midiNotes = notes,
            midiVelocities = velocities,
            audioClips = audioClips
        )
    }

    fun save(context: Context, metadata: ProjectMetadata) {
        val validNotes = metadata.midiNotes.filter { token ->
            val parts = token.split(":")
            parts.size == 2 &&
                (parts[0].toIntOrNull() ?: -1) in 0..11 &&
                (parts[1].toIntOrNull() ?: -1) in 0..15
        }.distinct()
        val velocities = (0 until 16).map { index ->
            metadata.midiVelocities.getOrElse(index) { defaultMidiVelocities[index] }.coerceIn(1, 127)
        }

        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("project_name", metadata.name.take(80))
            .putInt("project_bpm", metadata.bpm.coerceIn(60, 200))
            .putString("project_meter", metadata.meter)
            .putString("project_key", metadata.keySignature)
            .putString("midi_notes", validNotes.joinToString(","))
            .putString("midi_velocities", velocities.joinToString(","))
            .putString(
                "audio_clips",
                metadata.audioClips
                    .mapNotNull { AudioClipDescriptor.parse(it) }
                    .filter { descriptor -> File(descriptor.path).isFile }
                    .joinToString("\n") { descriptor -> descriptor.encode() }
            )
            .apply()
    }
}
