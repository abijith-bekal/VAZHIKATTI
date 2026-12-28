package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pisight_cam_prefs")

enum class MonitoringMode(
    val title: String,
    val shortLabel: String,
    val instruction: String
) {
    AWARENESS(
        title = "Environmental Awareness",
        shortLabel = "Awareness",
        instruction = "Describe important obstacles, stairs, doorways, people, vehicles, and notable changes ahead. Prioritize physical safety first in 1 to 2 clear sentences."
    ),
    READ_TEXT(
        title = "Read Text & Signs",
        shortLabel = "Read Text",
        instruction = "Read any visible text verbatim: signs, bus destination boards, labels, menus, notices, and documents."
    ),
    OBJECTS(
        title = "Object Identification",
        shortLabel = "Objects",
        instruction = "Identify the main objects visible in front of the camera, their colors, and relative positions (left, center, right)."
    ),
    GENERAL(
        title = "General Help",
        shortLabel = "Help",
        instruction = "Act as a calm, helpful visual companion explaining what the camera sees and guiding the user clearly."
    )
}

data class MonitorSettings(
    val mode: MonitoringMode = MonitoringMode.AWARENESS,
    val intervalSeconds: Int = 5,
    val autoSpeak: Boolean = true,
    val speechRate: Float = 1.0f,
    val skipUnchangedScenes: Boolean = true,
    val hapticOnHazard: Boolean = true,
    val useBackCamera: Boolean = true
)

class AppPreferences(private val context: Context) {

    private object Keys {
        val MODE = stringPreferencesKey("mode")
        val INTERVAL = intPreferencesKey("interval_seconds")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SKIP_UNCHANGED = booleanPreferencesKey("skip_unchanged")
        val HAPTIC_HAZARD = booleanPreferencesKey("haptic_hazard")
        val BACK_CAMERA = booleanPreferencesKey("use_back_camera")
    }

    val settingsFlow: Flow<MonitorSettings> = context.dataStore.data.map { prefs ->
        val mode = MonitoringMode.entries.find { it.name == prefs[Keys.MODE] }
            ?: MonitoringMode.AWARENESS
        MonitorSettings(
            mode = mode,
            intervalSeconds = (prefs[Keys.INTERVAL] ?: 5).coerceIn(3, 20),
            autoSpeak = prefs[Keys.AUTO_SPEAK] ?: true,
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.6f, 1.8f),
            skipUnchangedScenes = prefs[Keys.SKIP_UNCHANGED] ?: true,
            hapticOnHazard = prefs[Keys.HAPTIC_HAZARD] ?: true,
            useBackCamera = prefs[Keys.BACK_CAMERA] ?: true
        )
    }

    suspend fun setMode(mode: MonitoringMode) {
        context.dataStore.edit { it[Keys.MODE] = mode.name }
    }

    suspend fun setIntervalSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.INTERVAL] = seconds.coerceIn(3, 20) }
    }

    suspend fun setAutoSpeak(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.dataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setSkipUnchangedScenes(skip: Boolean) {
        context.dataStore.edit { it[Keys.SKIP_UNCHANGED] = skip }
    }

    suspend fun setHapticOnHazard(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HAPTIC_HAZARD] = enabled }
    }

    suspend fun setUseBackCamera(useBack: Boolean) {
        context.dataStore.edit { it[Keys.BACK_CAMERA] = useBack }
    }
}
