package com.pathtrace.tracker.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pathtrace.tracker.PathTraceApp
import com.pathtrace.tracker.data.EnginePreference
import com.pathtrace.tracker.data.TrackingConfig
import com.pathtrace.tracker.data.TrackingPreset
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.export.ExportFormat
import com.pathtrace.tracker.export.RouteExporter
import com.pathtrace.tracker.tracking.TrackingRuntimeState
import com.pathtrace.tracker.tracking.LocationSourceFactory
import com.pathtrace.tracker.tracking.LocationTrackingService
import com.pathtrace.tracker.tracking.TrackingStateHolder
import com.pathtrace.tracker.updater.AppUpdater
import com.pathtrace.tracker.updater.DownloadResult
import com.pathtrace.tracker.updater.UpdateCheckResult
import com.pathtrace.tracker.updater.UpdateInfo
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String) {
    MAP("Map"),
    HISTORY("History"),
    SETTINGS("Settings")
}

data class UpdaterUiState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val availableUpdate: UpdateInfo? = null,
    val pendingInstallApk: File? = null,
    val statusText: String? = null,
    val errorText: String? = null,
    val githubToken: String = "",
    val needsInstallPermission: Boolean = false,
    val bannerDismissed: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PathTraceApp
    private val repository = app.repository
    private val preferences = app.preferences

    val playServicesAvailable: Boolean = LocationSourceFactory.isPlayServicesAvailable(application)

    val trackingState: StateFlow<TrackingRuntimeState> = TrackingStateHolder.state

    val config: StateFlow<TrackingConfig> = preferences.config

    val sessions: StateFlow<List<TrackingSessionEntity>> = repository.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedTab = MutableStateFlow(AppTab.MAP)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _viewedSessionId = MutableStateFlow<Long?>(null)
    val viewedSessionId: StateFlow<Long?> = _viewedSessionId.asStateFlow()

    /**
     * When the user explicitly selects a session from History, show that route.
     * Otherwise show the currently active tracking session, or the latest saved session.
     */
    val effectiveSessionId: StateFlow<Long?> = combine(
        _viewedSessionId,
        trackingState,
        sessions
    ) { viewed, runtime, allSessions ->
        viewed ?: runtime.activeSessionId ?: allSessions.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val effectiveSession: StateFlow<TrackingSessionEntity?> = combine(
        effectiveSessionId,
        sessions
    ) { id, allSessions ->
        if (id == null) null else allSessions.find { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val effectivePoints: StateFlow<List<LocationPointEntity>> = effectiveSessionId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observePoints(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _timelineSession = MutableStateFlow<TrackingSessionEntity?>(null)
    val timelineSession: StateFlow<TrackingSessionEntity?> = _timelineSession.asStateFlow()

    val timelinePoints: StateFlow<List<LocationPointEntity>> = _timelineSession
        .flatMapLatest { session ->
            if (session == null) flowOf(emptyList()) else repository.observePoints(session.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _updaterState = MutableStateFlow(
        UpdaterUiState(githubToken = preferences.getGitHubToken())
    )
    val updaterState: StateFlow<UpdaterUiState> = _updaterState.asStateFlow()

    init {
        checkForUpdate(silent = true)
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun startTracking() {
        _viewedSessionId.value = null
        LocationTrackingService.start(app)
    }

    fun stopTracking() {
        LocationTrackingService.stop(app)
    }

    fun viewSessionOnMap(sessionId: Long) {
        _viewedSessionId.value = sessionId
        _selectedTab.value = AppTab.MAP
    }

    fun clearManualSessionSelection() {
        _viewedSessionId.value = null
    }

    fun openTimeline(session: TrackingSessionEntity) {
        _timelineSession.value = session
    }

    fun closeTimeline() {
        _timelineSession.value = null
    }

    fun renameSession(sessionId: Long, newTitle: String) {
        viewModelScope.launch {
            repository.renameSession(sessionId, newTitle)
            _statusMessage.value = "Session renamed"
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            if (trackingState.value.activeSessionId == sessionId) {
                LocationTrackingService.stop(app)
            }
            if (_viewedSessionId.value == sessionId) {
                _viewedSessionId.value = null
            }
            if (_timelineSession.value?.id == sessionId) {
                _timelineSession.value = null
            }
            repository.deleteSession(sessionId)
            _statusMessage.value = "Session deleted"
        }
    }

    fun exportSession(context: Context, session: TrackingSessionEntity, format: ExportFormat) {
        viewModelScope.launch {
            val points = withContext(Dispatchers.IO) { repository.getPoints(session.id) }
            if (points.isEmpty()) {
                _statusMessage.value = "No recorded points to export yet"
                return@launch
            }
            runCatching {
                RouteExporter.shareSession(context, session, points, format)
            }.onFailure { err ->
                _statusMessage.value = "Export failed: ${err.localizedMessage ?: "unknown error"}"
            }
        }
    }

    fun applyPreset(preset: TrackingPreset) {
        preferences.applyPreset(preset)
    }

    fun updateCustomConfig(
        minDisplacementMeters: Float = config.value.minDisplacementMeters,
        minIntervalMs: Long = config.value.minIntervalMs,
        maxAccuracyMeters: Float = config.value.maxAccuracyMeters
    ) {
        preferences.updateCustom(
            minDisplacementMeters = minDisplacementMeters,
            minIntervalMs = minIntervalMs,
            maxAccuracyMeters = maxAccuracyMeters
        )
    }

    fun updateEngine(engine: EnginePreference) {
        preferences.updateEngine(engine)
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun checkForUpdate(silent: Boolean = false) {
        if (_updaterState.value.isChecking || _updaterState.value.isDownloading) return
        viewModelScope.launch {
            _updaterState.value = _updaterState.value.copy(
                isChecking = true,
                errorText = if (silent) _updaterState.value.errorText else null,
                statusText = if (silent) _updaterState.value.statusText else "Checking GitHub releases..."
            )
            when (val result = AppUpdater.checkForUpdate(githubToken = _updaterState.value.githubToken)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _updaterState.value = _updaterState.value.copy(
                        isChecking = false,
                        availableUpdate = result.info,
                        bannerDismissed = false,
                        statusText = "New version ${result.info.tagName} available",
                        errorText = null
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _updaterState.value = _updaterState.value.copy(
                        isChecking = false,
                        availableUpdate = null,
                        statusText = if (silent) null else "You're up to date (${result.currentVersion})",
                        errorText = null
                    )
                }
                is UpdateCheckResult.Error -> {
                    _updaterState.value = _updaterState.value.copy(
                        isChecking = false,
                        statusText = null,
                        errorText = if (silent) null else result.message
                    )
                }
            }
        }
    }

    fun dismissUpdateBanner() {
        _updaterState.value = _updaterState.value.copy(bannerDismissed = true)
    }

    fun saveGitHubToken(token: String) {
        preferences.setGitHubToken(token)
        _updaterState.value = _updaterState.value.copy(
            githubToken = token.trim(),
            errorText = null,
            statusText = if (token.isBlank()) "Token cleared (using public repo mode)" else "Token saved locally on device"
        )
    }

    fun startUpdateDownload(context: Context) {
        val release = _updaterState.value.availableUpdate ?: return
        if (_updaterState.value.isDownloading) return

        val existing = _updaterState.value.pendingInstallApk
        if (existing != null && existing.exists() && existing.name.contains(release.versionName)) {
            installApkOrRequestPermission(context, existing)
            return
        }

        viewModelScope.launch {
            _updaterState.value = _updaterState.value.copy(
                isDownloading = true,
                downloadProgress = 0f,
                errorText = null,
                needsInstallPermission = false,
                statusText = "Downloading ${release.asset.name}..."
            )
            when (
                val result = AppUpdater.downloadApk(
                    context = app,
                    release = release,
                    githubToken = _updaterState.value.githubToken,
                    onProgress = { progress ->
                        _updaterState.value = _updaterState.value.copy(downloadProgress = progress)
                    }
                )
            ) {
                is DownloadResult.ReadyToInstall -> {
                    _updaterState.value = _updaterState.value.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        pendingInstallApk = result.apkFile,
                        statusText = "Downloaded! Opening installer..."
                    )
                    installApkOrRequestPermission(context, result.apkFile)
                }
                is DownloadResult.Error -> {
                    _updaterState.value = _updaterState.value.copy(
                        isDownloading = false,
                        downloadProgress = 0f,
                        statusText = null,
                        errorText = result.message
                    )
                }
            }
        }
    }

    fun retryPendingInstall(context: Context) {
        val apk = _updaterState.value.pendingInstallApk ?: return
        if (!apk.exists()) {
            _updaterState.value = _updaterState.value.copy(pendingInstallApk = null, needsInstallPermission = false)
            startUpdateDownload(context)
            return
        }
        installApkOrRequestPermission(context, apk)
    }

    private fun installApkOrRequestPermission(context: Context, apkFile: File) {
        if (!AppUpdater.canInstallPackages(context)) {
            _updaterState.value = _updaterState.value.copy(
                needsInstallPermission = true,
                statusText = "Allow 'Install unknown apps' for PathTrace, then tap Install Update."
            )
            runCatching { AppUpdater.openInstallUnknownAppsSettings(context) }
            return
        }
        _updaterState.value = _updaterState.value.copy(
            needsInstallPermission = false,
            statusText = "Installer opened — confirm Update on your phone."
        )
        runCatching {
            AppUpdater.launchInstaller(context, apkFile)
        }.onFailure { err ->
            _updaterState.value = _updaterState.value.copy(
                errorText = "Could not open installer: ${err.localizedMessage ?: "unknown error"}"
            )
        }
    }
}
