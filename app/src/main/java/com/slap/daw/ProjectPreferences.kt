package com.slap.daw

import android.content.Context

data class ProjectMetadata(
    val name: String = "MIDNIGHT DEMO",
    val bpm: Int = 124,
    val meter: String = "4/4",
    val keySignature: String = "F MIN"
)

object ProjectPreferences {
    private const val PREFS_NAME = "slap_project_metadata"

    fun load(context: Context): ProjectMetadata {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return ProjectMetadata(
            name = prefs.getString("project_name", "MIDNIGHT DEMO") ?: "MIDNIGHT DEMO",
            bpm = prefs.getInt("project_bpm", 124).coerceIn(60, 200),
            meter = prefs.getString("project_meter", "4/4") ?: "4/4",
            keySignature = prefs.getString("project_key", "F MIN") ?: "F MIN"
        )
    }

    fun save(context: Context, metadata: ProjectMetadata) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("project_name", metadata.name.take(80))
            .putInt("project_bpm", metadata.bpm.coerceIn(60, 200))
            .putString("project_meter", metadata.meter)
            .putString("project_key", metadata.keySignature)
            .apply()
    }
}
