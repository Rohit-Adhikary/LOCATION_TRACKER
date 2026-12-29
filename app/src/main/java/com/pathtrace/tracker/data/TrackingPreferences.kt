package com.pathtrace.tracker.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TrackingPreset(
    val label: String,
    val description: String,
    val minDisplacementMeters: Float,
    val minIntervalMs: Long,
    val maxAccuracyMeters: Float
) {
    HIGH_ACCURACY(
        label = "High Accuracy",
        description = "Best for walking, running, or tight routes",
        minDisplacementMeters = 5f,
        minIntervalMs = 3_000L,
        maxAccuracyMeters = 20f
    ),
    BALANCED(
        label = "Balanced",
        description = "Great for daily commuting and city travel",
        minDisplacementMeters = 10f,
        minIntervalMs = 5_000L,
        maxAccuracyMeters = 25f
    ),
    BATTERY_SAVER(
        label = "Battery Saver",
        description = "Best for long road trips and all-day logging",
        minDisplacementMeters = 25f,
        minIntervalMs = 15_000L,
        maxAccuracyMeters = 40f
    ),
    CUSTOM(
        label = "Custom",
        description = "Your own displacement, interval, and accuracy thresholds",
        minDisplacementMeters = 8f,
        minIntervalMs = 4_000L,
        maxAccuracyMeters = 25f
    )
}

enum class EnginePreference(val label: String, val subtitle: String) {
    AUTO(
        label = "Auto (Play Services → LocationManager)",
        subtitle = "Uses FusedLocationProviderClient when available, falls back automatically"
    ),
    LOCATION_MANAGER(
        label = "Android LocationManager Only",
        subtitle = "No Google Play Services dependency (direct GPS + Network)"
    )
}

data class TrackingConfig(
    val preset: TrackingPreset = TrackingPreset.BALANCED,
    val minDisplacementMeters: Float = 8f,
    val minIntervalMs: Long = 4_000L,
    val maxAccuracyMeters: Float = 25f,
    val maxRealisticSpeedMps: Float = 120f,
    val enginePreference: EnginePreference = EnginePreference.AUTO
)

class TrackingPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<TrackingConfig> = _config.asStateFlow()

    private fun loadConfig(): TrackingConfig {
        val presetName = prefs.getString(KEY_PRESET, TrackingPreset.BALANCED.name)
        val preset = TrackingPreset.entries.find { it.name == presetName } ?: TrackingPreset.BALANCED
        val engineName = prefs.getString(KEY_ENGINE, EnginePreference.AUTO.name)
        val engine = EnginePreference.entries.find { it.name == engineName } ?: EnginePreference.AUTO
        return TrackingConfig(
            preset = preset,
            minDisplacementMeters = prefs.getFloat(KEY_MIN_DISP, preset.minDisplacementMeters),
            minIntervalMs = prefs.getLong(KEY_MIN_INTERVAL, preset.minIntervalMs),
            maxAccuracyMeters = prefs.getFloat(KEY_MAX_ACC, preset.maxAccuracyMeters),
            enginePreference = engine
        )
    }

    fun applyPreset(preset: TrackingPreset) {
        if (preset == TrackingPreset.CUSTOM) {
            updateConfig(_config.value.copy(preset = TrackingPreset.CUSTOM))
        } else {
            updateConfig(
                _config.value.copy(
                    preset = preset,
                    minDisplacementMeters = preset.minDisplacementMeters,
                    minIntervalMs = preset.minIntervalMs,
                    maxAccuracyMeters = preset.maxAccuracyMeters
                )
            )
        }
    }

    fun updateCustom(
        minDisplacementMeters: Float = _config.value.minDisplacementMeters,
        minIntervalMs: Long = _config.value.minIntervalMs,
        maxAccuracyMeters: Float = _config.value.maxAccuracyMeters
    ) {
        updateConfig(
            _config.value.copy(
                preset = TrackingPreset.CUSTOM,
                minDisplacementMeters = minDisplacementMeters.coerceIn(2f, 100f),
                minIntervalMs = minIntervalMs.coerceIn(1_000L, 60_000L),
                maxAccuracyMeters = maxAccuracyMeters.coerceIn(10f, 100f)
            )
        )
    }

    fun updateEngine(engine: EnginePreference) {
        updateConfig(_config.value.copy(enginePreference = engine))
    }

    fun getGitHubToken(): String = prefs.getString(KEY_GITHUB_TOKEN, "")?.trim().orEmpty()

    fun setGitHubToken(token: String) {
        prefs.edit().putString(KEY_GITHUB_TOKEN, token.trim()).apply()
    }

    private fun updateConfig(config: TrackingConfig) {
        prefs.edit()
            .putString(KEY_PRESET, config.preset.name)
            .putFloat(KEY_MIN_DISP, config.minDisplacementMeters)
            .putLong(KEY_MIN_INTERVAL, config.minIntervalMs)
            .putFloat(KEY_MAX_ACC, config.maxAccuracyMeters)
            .putString(KEY_ENGINE, config.enginePreference.name)
            .apply()
        _config.value = config
    }

    companion object {
        private const val PREFS_NAME = "pathtrace_prefs"
        private const val KEY_PRESET = "preset"
        private const val KEY_MIN_DISP = "min_displacement_m"
        private const val KEY_MIN_INTERVAL = "min_interval_ms"
        private const val KEY_MAX_ACC = "max_accuracy_m"
        private const val KEY_ENGINE = "engine_pref"
        private const val KEY_GITHUB_TOKEN = "github_token"
    }
}
