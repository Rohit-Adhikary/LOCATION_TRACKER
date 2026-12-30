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
        label = "High Accuracy (2s)",
        description = "Live 2-second GPS + cache updates for walking/running",
        minDisplacementMeters = 5f,
        minIntervalMs = 2_000L,
        maxAccuracyMeters = 20f
    ),
    BALANCED(
        label = "Balanced (2s Cache)",
        description = "Checks every 2s using cached position when still; saves battery & DB",
        minDisplacementMeters = 8f,
        minIntervalMs = 2_000L,
        maxAccuracyMeters = 25f
    ),
    BATTERY_SAVER(
        label = "Battery Saver",
        description = "Best for long road trips and all-day logging",
        minDisplacementMeters = 25f,
        minIntervalMs = 10_000L,
        maxAccuracyMeters = 40f
    ),
    CUSTOM(
        label = "Custom",
        description = "Your own displacement, interval, and accuracy thresholds",
        minDisplacementMeters = 8f,
        minIntervalMs = 2_000L,
        maxAccuracyMeters = 25f
    )
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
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
    val minIntervalMs: Long = 2_000L,
    val maxAccuracyMeters: Float = 25f,
    val maxRealisticSpeedMps: Float = 120f,
    val stayRadiusMeters: Float = 40f,
    val minStayDurationMs: Long = 60_000L,
    val enginePreference: EnginePreference = EnginePreference.AUTO
)

/**
 * Remembers the exact coordinate & timestamp where the user last stopped tracking,
 * so the map marker stays stable there and the elapsed paused time is automatically
 * recorded as a stay episode when tracking resumes.
 */
data class StoppedAnchor(
    val latitude: Double,
    val longitude: Double,
    val stoppedAtUtcMs: Long,
    val sessionId: Long? = null
)

data class SupabaseSession(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAtEpochSec: Long = 0L,
    val userId: String = "",
    val email: String = ""
) {
    val isSignedIn: Boolean
        get() = accessToken.isNotBlank() && refreshToken.isNotBlank() && userId.isNotBlank()

    fun isExpired(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        expiresAtEpochSec <= nowEpochSec + 60L
}

class TrackingPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<TrackingConfig> = _config.asStateFlow()

    private val _supabaseSession = MutableStateFlow(loadSupabaseSession())
    val supabaseSession: StateFlow<SupabaseSession> = _supabaseSession.asStateFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _stoppedAnchor = MutableStateFlow(loadStoppedAnchor())
    val stoppedAnchor: StateFlow<StoppedAnchor?> = _stoppedAnchor.asStateFlow()

    private fun loadStoppedAnchor(): StoppedAnchor? {
        val stoppedAt = prefs.getLong(KEY_STOP_AT_MS, 0L)
        if (stoppedAt <= 0L) return null
        val lat = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_STOP_LAT_BITS, 0L))
        val lon = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_STOP_LON_BITS, 0L))
        if (lat == 0.0 && lon == 0.0) return null
        val sid = prefs.getLong(KEY_STOP_SESSION_ID, -1L).takeIf { it > 0L }
        return StoppedAnchor(latitude = lat, longitude = lon, stoppedAtUtcMs = stoppedAt, sessionId = sid)
    }

    fun saveStoppedAnchor(anchor: StoppedAnchor) {
        prefs.edit()
            .putLong(KEY_STOP_LAT_BITS, java.lang.Double.doubleToRawLongBits(anchor.latitude))
            .putLong(KEY_STOP_LON_BITS, java.lang.Double.doubleToRawLongBits(anchor.longitude))
            .putLong(KEY_STOP_AT_MS, anchor.stoppedAtUtcMs)
            .putLong(KEY_STOP_SESSION_ID, anchor.sessionId ?: -1L)
            .apply()
        _stoppedAnchor.value = anchor
    }

    fun clearStoppedAnchor() {
        prefs.edit()
            .remove(KEY_STOP_LAT_BITS)
            .remove(KEY_STOP_LON_BITS)
            .remove(KEY_STOP_AT_MS)
            .remove(KEY_STOP_SESSION_ID)
            .apply()
        _stoppedAnchor.value = null
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return ThemeMode.entries.find { it.name == raw } ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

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

    private fun loadSupabaseSession(): SupabaseSession {
        return SupabaseSession(
            accessToken = prefs.getString(KEY_SB_ACCESS_TOKEN, "").orEmpty(),
            refreshToken = prefs.getString(KEY_SB_REFRESH_TOKEN, "").orEmpty(),
            expiresAtEpochSec = prefs.getLong(KEY_SB_EXPIRES_AT, 0L),
            userId = prefs.getString(KEY_SB_USER_ID, "").orEmpty(),
            email = prefs.getString(KEY_SB_EMAIL, "").orEmpty()
        )
    }

    fun saveSupabaseSession(session: SupabaseSession) {
        prefs.edit()
            .putString(KEY_SB_ACCESS_TOKEN, session.accessToken)
            .putString(KEY_SB_REFRESH_TOKEN, session.refreshToken)
            .putLong(KEY_SB_EXPIRES_AT, session.expiresAtEpochSec)
            .putString(KEY_SB_USER_ID, session.userId)
            .putString(KEY_SB_EMAIL, session.email)
            .apply()
        _supabaseSession.value = session
    }

    fun clearSupabaseSession() {
        prefs.edit()
            .remove(KEY_SB_ACCESS_TOKEN)
            .remove(KEY_SB_REFRESH_TOKEN)
            .remove(KEY_SB_EXPIRES_AT)
            .remove(KEY_SB_USER_ID)
            .remove(KEY_SB_EMAIL)
            .apply()
        _supabaseSession.value = SupabaseSession()
    }

    fun getLastSyncUtcMs(): Long = prefs.getLong(KEY_SB_LAST_SYNC, 0L)

    fun setLastSyncUtcMs(epochMs: Long) {
        prefs.edit().putLong(KEY_SB_LAST_SYNC, epochMs).apply()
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
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_STOP_LAT_BITS = "stop_lat_bits"
        private const val KEY_STOP_LON_BITS = "stop_lon_bits"
        private const val KEY_STOP_AT_MS = "stop_at_ms"
        private const val KEY_STOP_SESSION_ID = "stop_session_id"

        private const val KEY_SB_ACCESS_TOKEN = "sb_access_token"
        private const val KEY_SB_REFRESH_TOKEN = "sb_refresh_token"
        private const val KEY_SB_EXPIRES_AT = "sb_expires_at"
        private const val KEY_SB_USER_ID = "sb_user_id"
        private const val KEY_SB_EMAIL = "sb_email"
        private const val KEY_SB_LAST_SYNC = "sb_last_sync_ms"
    }
}
