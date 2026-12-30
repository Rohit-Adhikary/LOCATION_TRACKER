package com.pathtrace.tracker.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pathtrace.tracker.PathTraceApp
import com.pathtrace.tracker.analytics.DailyTravelSummary
import com.pathtrace.tracker.analytics.PlaceVisitAggregate
import com.pathtrace.tracker.analytics.SessionDetailStats
import com.pathtrace.tracker.analytics.TimelineEntry
import com.pathtrace.tracker.analytics.TravelAnalytics
import com.pathtrace.tracker.data.EnginePreference
import com.pathtrace.tracker.data.StoppedAnchor
import com.pathtrace.tracker.data.SupabaseSession
import com.pathtrace.tracker.data.ThemeMode
import com.pathtrace.tracker.data.TrackingConfig
import com.pathtrace.tracker.data.TrackingPreset
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.SavedPlaceEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.data.supabase.CloudRollupSummary
import com.pathtrace.tracker.data.supabase.SupabaseAuthResult
import com.pathtrace.tracker.data.supabase.SyncStatusState
import com.pathtrace.tracker.export.ExportFormat
import com.pathtrace.tracker.export.RouteExporter
import com.pathtrace.tracker.tracking.LocationSourceFactory
import com.pathtrace.tracker.tracking.LocationTrackingService
import com.pathtrace.tracker.tracking.TrackingRuntimeState
import com.pathtrace.tracker.tracking.TrackingStateHolder
import com.pathtrace.tracker.updater.AppUpdater
import com.pathtrace.tracker.updater.DownloadResult
import com.pathtrace.tracker.updater.UpdateCheckResult
import com.pathtrace.tracker.updater.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AppTab(val label: String) {
    MAP("Map"),
    INSIGHTS("Insights"),
    HISTORY("History"),
    SETTINGS("Settings")
}

sealed class MapDisplayMode {
    data object AllPaths : MapDisplayMode()
    data class Day(val dateKey: String) : MapDisplayMode()
    data class SingleSession(val sessionId: Long) : MapDisplayMode()
}

data class MapRouteSignature(
    val sessionId: Long,
    val title: String,
    val dayKey: String,
    val colorHex: String,
    val distanceMeters: Double,
    val durationMs: Long,
    val isActive: Boolean,
    val points: List<LocationPointEntity>
)

data class FocusPoint(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val token: Long = System.currentTimeMillis()
)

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

data class CloudAuthUiState(
    val isBusy: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

data class CloudRollupUiState(
    val isLoading: Boolean = false,
    val summary: CloudRollupSummary? = null,
    val error: String? = null
)

data class InsightsUiState(
    val selectedDateKey: String = TravelAnalytics.dateKeyOf(System.currentTimeMillis()),
    val recordedDateKeys: List<String> = emptyList(),
    val selectedSummary: DailyTravelSummary? = null,
    val weeklySummaries: List<DailyTravelSummary> = emptyList(),
    val placeVisits: List<PlaceVisitAggregate> = emptyList(),
    val dayTimeline: List<TimelineEntry> = emptyList(),
    val totalAllTimeDistanceMeters: Double = 0.0,
    val totalAllTimeMovingMs: Long = 0L,
    val totalAllTimeStoppedMs: Long = 0L,
    val totalAllTimeTrips: Int = 0
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PathTraceApp
    private val repository = app.repository
    private val preferences = app.preferences
    private val supabaseClient = app.supabaseClient
    private val syncManager = app.syncManager

    val playServicesAvailable: Boolean = LocationSourceFactory.isPlayServicesAvailable(application)
    val isSupabaseConfigured: Boolean = supabaseClient.isConfigured

    val trackingState: StateFlow<TrackingRuntimeState> = TrackingStateHolder.state
    val config: StateFlow<TrackingConfig> = preferences.config
    val themeMode: StateFlow<ThemeMode> = preferences.themeMode
    val stoppedAnchor: StateFlow<StoppedAnchor?> = preferences.stoppedAnchor
    val supabaseSession: StateFlow<SupabaseSession> = preferences.supabaseSession
    val syncStatus: StateFlow<SyncStatusState> = syncManager.status
    val unsyncedPointCount: StateFlow<Int> = repository.unsyncedPointCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val sessions: StateFlow<List<TrackingSessionEntity>> = repository.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val allPoints: StateFlow<List<LocationPointEntity>> = repository.allPoints
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val savedPlaces: StateFlow<List<SavedPlaceEntity>> = repository.places
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val stayEpisodes: StateFlow<List<StayEpisodeEntity>> = repository.stays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedTab = MutableStateFlow(AppTab.MAP)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _selectedDateKey = MutableStateFlow(TravelAnalytics.dateKeyOf(System.currentTimeMillis()))
    val selectedDateKey: StateFlow<String> = _selectedDateKey.asStateFlow()

    // Default to AllPaths so every day's path signature always remains visible on the Map!
    private val _mapDisplayMode = MutableStateFlow<MapDisplayMode>(MapDisplayMode.AllPaths)
    val mapDisplayMode: StateFlow<MapDisplayMode> = _mapDisplayMode.asStateFlow()

    private val _cameraFitTrigger = MutableStateFlow(0L)
    val cameraFitTrigger: StateFlow<Long> = _cameraFitTrigger.asStateFlow()

    private val _focusPoint = MutableStateFlow<FocusPoint?>(null)
    val focusPoint: StateFlow<FocusPoint?> = _focusPoint.asStateFlow()

    val availableDayKeys: StateFlow<List<String>> = combine(
        sessions,
        stayEpisodes,
        allPoints
    ) { allSessions, stays, pts ->
        val combined = TravelAnalytics.combineStays(stays, pts)
        TravelAnalytics.listAllRecordedDateKeys(allSessions, combined)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val mapRouteSignatures: StateFlow<List<MapRouteSignature>> = combine(
        _mapDisplayMode,
        sessions,
        allPoints
    ) { mode, allSessions, pts ->
        val pointsBySession = pts.groupBy { it.sessionId }
        val filteredSessions = when (mode) {
            is MapDisplayMode.AllPaths -> allSessions
            is MapDisplayMode.Day -> allSessions.filter {
                TravelAnalytics.dateKeyOf(it.startTimeUtcMs) == mode.dateKey
            }
            is MapDisplayMode.SingleSession -> allSessions.filter { it.id == mode.sessionId }
        }
        filteredSessions.mapNotNull { s ->
            val sessionPts = pointsBySession[s.id].orEmpty()
                .sortedWith(compareBy({ it.elapsedRealtimeNanos }, { it.timestampUtcMs }, { it.id }))
            if (sessionPts.isEmpty()) return@mapNotNull null
            val dayKey = TravelAnalytics.dateKeyOf(s.startTimeUtcMs)
            val endMs = s.endTimeUtcMs ?: sessionPts.lastOrNull()?.timestampUtcMs ?: s.startTimeUtcMs
            MapRouteSignature(
                sessionId = s.id,
                title = s.title,
                dayKey = dayKey,
                colorHex = TravelAnalytics.dayColorHex(dayKey),
                distanceMeters = s.totalDistanceMeters,
                durationMs = (endMs - s.startTimeUtcMs).coerceAtLeast(0L),
                isActive = s.isActive,
                points = sessionPts
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _timelineSession = MutableStateFlow<TrackingSessionEntity?>(null)
    val timelineSession: StateFlow<TrackingSessionEntity?> = _timelineSession.asStateFlow()

    val timelinePoints: StateFlow<List<LocationPointEntity>> = _timelineSession
        .flatMapLatest { session ->
            if (session == null) flowOf(emptyList()) else repository.observePoints(session.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val timelineSessionDetail: StateFlow<SessionDetailStats?> = combine(
        _timelineSession,
        timelinePoints
    ) { session, pts ->
        session?.let { TravelAnalytics.computeSessionDetail(it, pts) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val insightsState: StateFlow<InsightsUiState> = combine(
        _selectedDateKey,
        sessions,
        allPoints,
        stayEpisodes,
        savedPlaces
    ) { dateKey, allSessions, pts, stays, places ->
        val combinedStays = TravelAnalytics.combineStays(stays, pts)
        val recordedKeys = TravelAnalytics.listAllRecordedDateKeys(allSessions, combinedStays)
        val weekly = TravelAnalytics.buildDailySummaries(allSessions, pts, combinedStays, dateKey, daysCount = 7)
        val selectedSummary = weekly.lastOrNull()
        val placeAgg = TravelAnalytics.aggregatePlaceVisits(combinedStays, places, dateKey)
        val dayTimeline = TravelAnalytics.buildDayTimeline(dateKey, allSessions, pts, combinedStays, places, placeAgg)

        val pointsBySession = pts.groupBy { it.sessionId }
        var totalMoving = 0L
        var totalStopped = 0L
        for (s in allSessions) {
            val detail = TravelAnalytics.computeSessionDetail(s, pointsBySession[s.id].orEmpty())
            totalMoving += detail.movingDurationMs
            totalStopped += detail.stoppedDurationMs
        }

        InsightsUiState(
            selectedDateKey = dateKey,
            recordedDateKeys = recordedKeys,
            selectedSummary = selectedSummary,
            weeklySummaries = weekly,
            placeVisits = placeAgg,
            dayTimeline = dayTimeline,
            totalAllTimeDistanceMeters = allSessions.sumOf { it.totalDistanceMeters },
            totalAllTimeMovingMs = totalMoving,
            totalAllTimeStoppedMs = maxOf(totalStopped, combinedStays.sumOf { it.durationMs }),
            totalAllTimeTrips = allSessions.size
        )
    }
        .debounce(600L)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsUiState())

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _updaterState = MutableStateFlow(
        UpdaterUiState(githubToken = preferences.getGitHubToken())
    )
    val updaterState: StateFlow<UpdaterUiState> = _updaterState.asStateFlow()

    private val _cloudAuthState = MutableStateFlow(CloudAuthUiState())
    val cloudAuthState: StateFlow<CloudAuthUiState> = _cloudAuthState.asStateFlow()

    private val _cloudRollupState = MutableStateFlow(CloudRollupUiState())
    val cloudRollupState: StateFlow<CloudRollupUiState> = _cloudRollupState.asStateFlow()

    init {
        checkForUpdate(silent = true)
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun shiftInsightsDate(deltaDays: Int) {
        _selectedDateKey.value = TravelAnalytics.shiftDateKey(_selectedDateKey.value, deltaDays)
    }

    fun setInsightsDate(dateKey: String) {
        _selectedDateKey.value = dateKey
    }

    fun resetInsightsToToday() {
        _selectedDateKey.value = TravelAnalytics.dateKeyOf(System.currentTimeMillis())
    }

    fun showAllPathsOnMap() {
        _mapDisplayMode.value = MapDisplayMode.AllPaths
        _cameraFitTrigger.value = System.currentTimeMillis()
    }

    fun viewDayOnMap(dateKey: String) {
        _selectedDateKey.value = dateKey
        _mapDisplayMode.value = MapDisplayMode.Day(dateKey)
        _cameraFitTrigger.value = System.currentTimeMillis()
        _selectedTab.value = AppTab.MAP
    }

    fun viewSessionOnMap(sessionId: Long) {
        _mapDisplayMode.value = MapDisplayMode.SingleSession(sessionId)
        _cameraFitTrigger.value = System.currentTimeMillis()
        _selectedTab.value = AppTab.MAP
    }

    fun focusLocationOnMap(lat: Double, lon: Double, label: String) {
        _focusPoint.value = FocusPoint(lat, lon, label)
        _selectedTab.value = AppTab.MAP
    }

    fun consumeFocusPoint() {
        _focusPoint.value = null
    }

    fun savePlaceName(
        name: String,
        centerLat: Double,
        centerLon: Double,
        existingPlaceId: Long?,
        radiusMeters: Float = 50f
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val saved = repository.upsertNamedPlace(
                name = name,
                centerLat = centerLat,
                centerLon = centerLon,
                radiusMeters = radiusMeters,
                existingId = existingPlaceId
            )
            repository.assignPlaceToMatchingStays(saved)
            _statusMessage.value = "Saved place \"${saved.name}\""
            if (supabaseSession.value.isSignedIn) {
                syncManager.pushAllUnsynced()
            }
        }
    }

    fun deleteSavedPlace(placeId: Long) {
        viewModelScope.launch {
            repository.deletePlace(placeId)
            _statusMessage.value = "Saved place removed"
        }
    }

    fun startTracking() {
        _mapDisplayMode.value = MapDisplayMode.AllPaths
        LocationTrackingService.start(app)
    }

    fun stopTracking() {
        LocationTrackingService.stop(app)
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
            val curMode = _mapDisplayMode.value
            if (curMode is MapDisplayMode.SingleSession && curMode.sessionId == sessionId) {
                _mapDisplayMode.value = MapDisplayMode.AllPaths
            }
            if (_timelineSession.value?.id == sessionId) _timelineSession.value = null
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

    // --- Supabase Auth & Sync ---
    fun signUpSupabase(email: String, password: String) {
        if (email.isBlank() || password.length < 6) {
            _cloudAuthState.value = CloudAuthUiState(error = "Enter a valid email and password (6+ chars).")
            return
        }
        viewModelScope.launch {
            _cloudAuthState.value = CloudAuthUiState(isBusy = true)
            when (val res = supabaseClient.signUp(email, password)) {
                is SupabaseAuthResult.Authenticated -> {
                    preferences.saveSupabaseSession(res.session)
                    _cloudAuthState.value = CloudAuthUiState(message = "Signed in as ${res.session.email}")
                    syncManager.pushAllUnsynced()
                }
                is SupabaseAuthResult.EmailConfirmationRequired -> {
                    _cloudAuthState.value = CloudAuthUiState(
                        message = "Account created for ${res.email}. Confirm the email link from Supabase, then tap Sign In."
                    )
                }
                is SupabaseAuthResult.Error -> {
                    _cloudAuthState.value = CloudAuthUiState(error = res.message)
                }
            }
        }
    }

    fun signInSupabase(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _cloudAuthState.value = CloudAuthUiState(error = "Enter your email and password.")
            return
        }
        viewModelScope.launch {
            _cloudAuthState.value = CloudAuthUiState(isBusy = true)
            when (val res = supabaseClient.signIn(email, password)) {
                is SupabaseAuthResult.Authenticated -> {
                    preferences.saveSupabaseSession(res.session)
                    _cloudAuthState.value = CloudAuthUiState(message = "Connected to Supabase as ${res.session.email}")
                    syncManager.pushAllUnsynced()
                }
                is SupabaseAuthResult.EmailConfirmationRequired -> {
                    _cloudAuthState.value = CloudAuthUiState(error = "Please confirm your email first.")
                }
                is SupabaseAuthResult.Error -> {
                    _cloudAuthState.value = CloudAuthUiState(error = res.message)
                }
            }
        }
    }

    fun signOutSupabase() {
        viewModelScope.launch {
            val token = preferences.supabaseSession.value.accessToken
            supabaseClient.signOut(token)
            preferences.clearSupabaseSession()
            _cloudAuthState.value = CloudAuthUiState(message = "Signed out of Supabase (local data kept safe).")
        }
    }

    fun syncNowToSupabase() {
        viewModelScope.launch { syncManager.pushAllUnsynced() }
    }

    fun restoreFromSupabase() {
        viewModelScope.launch {
            syncManager.pullFromCloud()
                .onSuccess { count -> _statusMessage.value = "Restored/merged $count items from Supabase" }
                .onFailure { err -> _statusMessage.value = err.localizedMessage ?: "Restore failed" }
        }
    }

    fun refreshCloudRollup() {
        viewModelScope.launch {
            var session = preferences.supabaseSession.value
            if (!session.isSignedIn) {
                _cloudRollupState.value = CloudRollupUiState(error = "Sign in to Supabase first.")
                return@launch
            }
            _cloudRollupState.value = _cloudRollupState.value.copy(isLoading = true, error = null)
            if (session.isExpired()) {
                when (val ref = supabaseClient.refreshSession(session.refreshToken)) {
                    is SupabaseAuthResult.Authenticated -> {
                        preferences.saveSupabaseSession(ref.session)
                        session = ref.session
                    }
                    is SupabaseAuthResult.Error -> {
                        _cloudRollupState.value = CloudRollupUiState(error = ref.message)
                        return@launch
                    }
                    is SupabaseAuthResult.EmailConfirmationRequired -> {
                        _cloudRollupState.value = CloudRollupUiState(error = "Confirm email first.")
                        return@launch
                    }
                }
            }
            supabaseClient.fetchCloudAnalytics(session.accessToken, days = 30)
                .onSuccess { summary -> _cloudRollupState.value = CloudRollupUiState(summary = summary) }
                .onFailure { err -> _cloudRollupState.value = CloudRollupUiState(error = err.localizedMessage ?: "Cloud rollup failed") }
        }
    }

    // --- Settings ---
    fun applyPreset(preset: TrackingPreset) = preferences.applyPreset(preset)

    fun updateCustomConfig(
        minDisplacementMeters: Float = config.value.minDisplacementMeters,
        minIntervalMs: Long = config.value.minIntervalMs,
        maxAccuracyMeters: Float = config.value.maxAccuracyMeters
    ) = preferences.updateCustom(minDisplacementMeters, minIntervalMs, maxAccuracyMeters)

    fun updateEngine(engine: EnginePreference) = preferences.updateEngine(engine)

    fun setThemeMode(mode: ThemeMode) = preferences.setThemeMode(mode)

    fun clearStatusMessage() { _statusMessage.value = null }

    // --- In-app GitHub Releases Updater ---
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
