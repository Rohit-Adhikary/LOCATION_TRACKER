package com.pathtrace.tracker.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pathtrace.tracker.MainActivity
import com.pathtrace.tracker.PathTraceApp
import com.pathtrace.tracker.R
import com.pathtrace.tracker.data.StoppedAnchor
import com.pathtrace.tracker.data.TrackingConfig
import com.pathtrace.tracker.data.TrackingRepository
import java.util.UUID
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.util.Formatters
import com.pathtrace.tracker.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Battery-optimized event-driven location tracking service:
 * - Zero continuous PARTIAL_WAKE_LOCK (lets CPU deep-sleep between hardware fixes).
 * - Zero 2-second background coroutine loop (duration & cache hits are derived from timestamps).
 * - Adaptive MOVING <-> STATIONARY power modes (switches to Balanced/Network when parked > 2 min,
 *   and snaps back to High Accuracy immediately when displacement resumes).
 * - Radio-friendly dirty-only Supabase batch sync (every 5 min when Wi-Fi connected & unsynced
 *   data exists, plus immediately on Stop Tracking).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var trackingJob: Job? = null
    private var stationaryWatchJob: Job? = null
    private var syncJob: Job? = null

    private val powerModeFlow = MutableStateFlow(PowerMode.MOVING)

    private var activeSessionId: Long = -1L
    private var lastAcceptedSample: LocationSample? = null
    private var lastEventWallMs: Long = 0L
    private var lastNotificationUpdateMs: Long = 0L

    // Live stay tracking anchor
    private var stayAnchorLat: Double = 0.0
    private var stayAnchorLon: Double = 0.0
    private var stayArrivedUtcMs: Long = 0L
    private var staySampleCount: Int = 0
    private var activeStayId: Long = 0L
    private var activeStayRemoteId: String = UUID.randomUUID().toString()

    // Buffered counters flushed only when real data changes or on Stop
    private var totalMovingMs: Long = 0L
    private var totalStoppedMs: Long = 0L
    private var pendingCachedHits: Int = 0
    private var pendingStoppedMs: Long = 0L
    private var pendingMovingMs: Long = 0L
    private var hasUnsyncedChanges: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTrackingAndService()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                if (!PermissionHelper.hasLocationPermission(this)) {
                    TrackingStateHolder.update {
                        it.copy(
                            isTracking = false,
                            lastError = "Location permission is required to start tracking."
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundSafe()
                if (trackingJob?.isActive != true) {
                    startTrackingLoop()
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val state = TrackingStateHolder.state.value
        val notification = buildNotification(
            distanceMeters = state.totalDistanceMeters,
            pointCount = state.pointCount,
            startedAtUtcMs = state.startedAtUtcMs,
            powerMode = state.powerMode
        )
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun startTrackingLoop() {
        val app = application as PathTraceApp
        val repo = app.repository
        val config = app.preferences.config.value
        val filter = DisplacementFilter(config)

        powerModeFlow.value = PowerMode.MOVING

        trackingJob = serviceScope.launch {
            val now = System.currentTimeMillis()
            // Convert any stopped gap time (from last Stop -> this Start) into a stay episode
            // so time spent parked while tracker was off is seamlessly counted at that exact spot!
            val stoppedAnchor = app.preferences.stoppedAnchor.value
            if (stoppedAnchor != null) {
                val gapMs = (now - stoppedAnchor.stoppedAtUtcMs).coerceAtLeast(0L)
                if (gapMs >= 30_000L) {
                    val matchedPlaceId = repo.findMatchingPlaceId(stoppedAnchor.latitude, stoppedAnchor.longitude)
                    repo.createOrUpdateStay(
                        StayEpisodeEntity(
                            sessionId = stoppedAnchor.sessionId,
                            placeId = matchedPlaceId,
                            centerLat = stoppedAnchor.latitude,
                            centerLon = stoppedAnchor.longitude,
                            arrivedAtUtcMs = stoppedAnchor.stoppedAtUtcMs,
                            departedAtUtcMs = now,
                            durationMs = gapMs,
                            sampleCount = 1
                        )
                    )
                    hasUnsyncedChanges = true
                }
                app.preferences.clearStoppedAnchor()
            }

            val existing = repo.getActiveSession()
            val session = existing ?: repo.createSession(now)
            activeSessionId = session.id
            totalMovingMs = session.movingDurationMs
            totalStoppedMs = session.stoppedDurationMs

            lastEventWallMs = now

            val lastEntity = repo.getLastPoint(session.id)
            lastAcceptedSample = lastEntity?.let {
                LocationSample(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    altitudeMeters = it.altitudeMeters,
                    accuracyMeters = it.accuracyMeters,
                    speedMps = it.speedMps,
                    bearingDegrees = it.bearingDegrees,
                    timestampUtcMs = it.timestampUtcMs,
                    elapsedRealtimeNanos = it.elapsedRealtimeNanos,
                    provider = it.provider
                )
            }
            if (lastAcceptedSample != null) {
                stayAnchorLat = lastAcceptedSample!!.latitude
                stayAnchorLon = lastAcceptedSample!!.longitude
                stayArrivedUtcMs = now
                staySampleCount = 1
            } else if (stoppedAnchor != null) {
                // Keep visual position anchored at the last stopped spot until first fresh GPS fix arrives
                stayAnchorLat = stoppedAnchor.latitude
                stayAnchorLon = stoppedAnchor.longitude
                stayArrivedUtcMs = now
                staySampleCount = 1
            }
            activeStayId = 0L
            activeStayRemoteId = UUID.randomUUID().toString()

            val source = LocationSourceFactory.create(this@LocationTrackingService, config.enginePreference)

            TrackingStateHolder.update {
                TrackingRuntimeState(
                    isTracking = true,
                    activeSessionId = session.id,
                    startedAtUtcMs = session.startTimeUtcMs,
                    totalDistanceMeters = session.totalDistanceMeters,
                    movingDurationMs = session.movingDurationMs,
                    stoppedDurationMs = session.stoppedDurationMs,
                    stayArrivedUtcMs = stayArrivedUtcMs,
                    pointCount = session.pointCount,
                    cachedHitCount = session.cachedHitCount,
                    lastAccuracyMeters = lastEntity?.accuracyMeters,
                    lastSpeedMps = lastEntity?.speedMps ?: 0f,
                    lastLatitude = lastEntity?.latitude ?: stoppedAnchor?.latitude,
                    lastLongitude = lastEntity?.longitude ?: stoppedAnchor?.longitude,
                    lastFixUtcMs = lastEntity?.timestampUtcMs,
                    lastUpdateSource = if (lastEntity != null) "Cached" else "Searching GPS",
                    powerMode = PowerMode.MOVING,
                    activeEngine = source.engineName,
                    lastError = null
                )
            }
            updateNotification(force = true)
            startStationaryAutoDowngradeWatcher(repo, config)
            startRadioFriendlyCloudSync(app)

            powerModeFlow
                .flatMapLatest { mode ->
                    source.locationUpdates(config, mode)
                }
                .catch { error ->
                    TrackingStateHolder.update {
                        it.copy(lastError = error.localizedMessage ?: "Location stream error")
                    }
                    if (source !is AndroidLocationManagerSource) {
                        val fallback = AndroidLocationManagerSource(this@LocationTrackingService)
                        TrackingStateHolder.update {
                            it.copy(activeEngine = "${fallback.engineName} (fallback)")
                        }
                        fallback.locationUpdates(config, powerModeFlow.value).collect { sample ->
                            handleIncomingSample(repo, config, filter, sample)
                        }
                    }
                }
                .collect { sample ->
                    handleIncomingSample(repo, config, filter, sample)
                }
        }
    }

    private suspend fun handleIncomingSample(
        repo: TrackingRepository,
        config: TrackingConfig,
        filter: DisplacementFilter,
        sample: LocationSample
    ) {
        val nowWall = System.currentTimeMillis()
        when (val decision = filter.evaluate(lastAcceptedSample, sample)) {
            is FilterDecision.Accept -> {
                val deltaMs = (nowWall - lastEventWallMs).coerceIn(0L, 120_000L)
                lastEventWallMs = nowWall

                // Attribute elapsed time mathematically (no 2s background polling loop!)
                if (deltaMs <= 12_000L || decision.displacementMeters >= config.minDisplacementMeters * 1.5f) {
                    val moveChunk = deltaMs.coerceAtMost(30_000L)
                    pendingMovingMs += moveChunk
                    totalMovingMs += moveChunk
                    if (deltaMs > 30_000L) {
                        val stopChunk = deltaMs - moveChunk
                        pendingStoppedMs += stopChunk
                        totalStoppedMs += stopChunk
                        pendingCachedHits += (stopChunk / 2_000L).toInt()
                    }
                } else {
                    pendingStoppedMs += deltaMs
                    totalStoppedMs += deltaMs
                    pendingCachedHits += (deltaMs / 2_000L).toInt()
                }

                val entity = LocationPointEntity(
                    sessionId = activeSessionId,
                    latitude = sample.latitude,
                    longitude = sample.longitude,
                    altitudeMeters = sample.altitudeMeters,
                    accuracyMeters = sample.accuracyMeters,
                    speedMps = sample.speedMps,
                    bearingDegrees = sample.bearingDegrees,
                    displacementMeters = decision.displacementMeters,
                    timestampUtcMs = sample.timestampUtcMs,
                    elapsedRealtimeNanos = sample.elapsedRealtimeNanos,
                    provider = sample.provider,
                    isSynced = false
                )
                repo.recordPoint(entity)
                lastAcceptedSample = sample
                hasUnsyncedChanges = true

                // If we were in low-power STATIONARY mode and moved, snap back to HIGH ACCURACY instantly!
                val distFromAnchor = if (stayArrivedUtcMs > 0L) {
                    GeoMath.distanceMeters(stayAnchorLat, stayAnchorLon, sample.latitude, sample.longitude)
                } else Double.MAX_VALUE
                if (powerModeFlow.value == PowerMode.STATIONARY && distFromAnchor >= config.minDisplacementMeters * 1.5) {
                    switchPowerMode(PowerMode.MOVING)
                }

                updateStayAnchorOnNewFix(repo, config, sample.latitude, sample.longitude, nowWall)
                flushCounters(repo)

                TrackingStateHolder.update { current ->
                    current.copy(
                        totalDistanceMeters = current.totalDistanceMeters + decision.displacementMeters,
                        movingDurationMs = totalMovingMs,
                        stoppedDurationMs = totalStoppedMs,
                        stayArrivedUtcMs = stayArrivedUtcMs,
                        pointCount = current.pointCount + 1,
                        cachedHitCount = current.cachedHitCount + (if (deltaMs > 30_000L) ((deltaMs - 30_000L) / 2_000L).toInt() else 0),
                        lastAccuracyMeters = sample.accuracyMeters,
                        lastSpeedMps = sample.speedMps,
                        lastLatitude = sample.latitude,
                        lastLongitude = sample.longitude,
                        lastFixUtcMs = sample.timestampUtcMs,
                        lastUpdateSource = "Live GPS (saved)",
                        powerMode = powerModeFlow.value,
                        lastError = null
                    )
                }
                updateNotification(force = false)
            }

            is FilterDecision.Reject -> {
                // Only update lightweight in-memory rejected count; zero DB writes when stationary!
                TrackingStateHolder.update { current ->
                    current.copy(
                        rejectedCount = current.rejectedCount + 1,
                        lastAccuracyMeters = sample.accuracyMeters,
                        lastUpdateSource = if (powerModeFlow.value == PowerMode.STATIONARY) "Low-Power Cache" else "Cached"
                    )
                }
            }
        }
    }

    /**
     * Checks once every 60 seconds (instead of every 2s!) whether the user has been
     * stationary for >= 2 minutes. When so, shifts to ultra-low-power BALANCED/NETWORK mode
     * and persists the active stay episode cleanly without burning CPU or flash.
     */
    private fun startStationaryAutoDowngradeWatcher(repo: TrackingRepository, config: TrackingConfig) {
        stationaryWatchJob?.cancel()
        stationaryWatchJob = serviceScope.launch {
            while (isActive) {
                delay(60_000L)
                val now = System.currentTimeMillis()
                val idleMs = now - lastEventWallMs
                if (lastAcceptedSample != null && idleMs >= STATIONARY_ENTER_MS) {
                    if (powerModeFlow.value != PowerMode.STATIONARY) {
                        switchPowerMode(PowerMode.STATIONARY)
                    }
                    if (stayArrivedUtcMs > 0L && (now - stayArrivedUtcMs) >= config.minStayDurationMs) {
                        persistActiveStay(repo, now)
                        hasUnsyncedChanges = true
                    }
                    updateNotification(force = true)
                }
            }
        }
    }

    private fun switchPowerMode(mode: PowerMode) {
        if (powerModeFlow.value == mode) return
        powerModeFlow.value = mode
        TrackingStateHolder.update {
            it.copy(
                powerMode = mode,
                lastUpdateSource = if (mode == PowerMode.STATIONARY) "Low-Power Cache" else "High-Acc GPS"
            )
        }
    }

    private suspend fun updateStayAnchorOnNewFix(
        repo: TrackingRepository,
        config: TrackingConfig,
        lat: Double,
        lon: Double,
        nowWall: Long
    ) {
        if (stayArrivedUtcMs == 0L) {
            stayAnchorLat = lat
            stayAnchorLon = lon
            stayArrivedUtcMs = nowWall
            staySampleCount = 1
            activeStayId = 0L
            activeStayRemoteId = UUID.randomUUID().toString()
            return
        }

        val distFromAnchor = GeoMath.distanceMeters(stayAnchorLat, stayAnchorLon, lat, lon)
        if (distFromAnchor <= config.stayRadiusMeters) {
            staySampleCount++
            stayAnchorLat = ((stayAnchorLat * (staySampleCount - 1)) + lat) / staySampleCount
            stayAnchorLon = ((stayAnchorLon * (staySampleCount - 1)) + lon) / staySampleCount
            val dur = nowWall - stayArrivedUtcMs
            if (dur >= config.minStayDurationMs) {
                persistActiveStay(repo, nowWall)
                hasUnsyncedChanges = true
            }
        } else {
            if ((nowWall - stayArrivedUtcMs) >= config.minStayDurationMs) {
                persistActiveStay(repo, nowWall)
                hasUnsyncedChanges = true
            }
            stayAnchorLat = lat
            stayAnchorLon = lon
            stayArrivedUtcMs = nowWall
            staySampleCount = 1
            activeStayId = 0L
            activeStayRemoteId = UUID.randomUUID().toString()
        }
    }

    private suspend fun persistActiveStay(repo: TrackingRepository, departedAtUtcMs: Long) {
        if (stayArrivedUtcMs <= 0L || activeSessionId <= 0L) return
        val dur = (departedAtUtcMs - stayArrivedUtcMs).coerceAtLeast(0L)
        val matchedPlaceId = repo.findMatchingPlaceId(stayAnchorLat, stayAnchorLon)
        val entity = StayEpisodeEntity(
            id = activeStayId,
            remoteId = activeStayRemoteId,
            sessionId = activeSessionId,
            placeId = matchedPlaceId,
            centerLat = stayAnchorLat,
            centerLon = stayAnchorLon,
            arrivedAtUtcMs = stayArrivedUtcMs,
            departedAtUtcMs = departedAtUtcMs,
            durationMs = dur,
            sampleCount = staySampleCount.coerceAtLeast(1)
        )
        activeStayId = repo.createOrUpdateStay(entity)
    }

    private suspend fun flushCounters(repo: TrackingRepository) {
        val h = pendingCachedHits
        val st = pendingStoppedMs
        val mv = pendingMovingMs
        if (h == 0 && st == 0L && mv == 0L) return
        pendingCachedHits = 0
        pendingStoppedMs = 0L
        pendingMovingMs = 0L
        repo.addSessionRuntimeCounters(activeSessionId, h, st, mv)
    }

    /**
     * Batches Supabase uploads every 5 minutes (10x fewer cellular radio wakeups than 30s!)
     * and skips completely if nothing changed or if on metered cellular while stationary.
     */
    private fun startRadioFriendlyCloudSync(app: PathTraceApp) {
        syncJob?.cancel()
        syncJob = serviceScope.launch {
            while (isActive) {
                delay(CLOUD_SYNC_INTERVAL_MS)
                if (!app.preferences.supabaseSession.value.isSignedIn) continue
                if (!hasUnsyncedChanges) continue
                if (isWifiConnected() || powerModeFlow.value == PowerMode.MOVING) {
                    val result = app.syncManager.pushAllUnsynced()
                    if (result.isSuccess) hasUnsyncedChanges = false
                }
            }
        }
    }

    private fun isWifiConnected(): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(false)
    }

    private fun stopTrackingAndService() {
        val app = application as PathTraceApp
        val sessionId = activeSessionId
        trackingJob?.cancel()
        stationaryWatchJob?.cancel()
        syncJob?.cancel()
        trackingJob = null
        stationaryWatchJob = null
        syncJob = null

        val finalizeJob = serviceScope.launch {
            val now = System.currentTimeMillis()
            if (sessionId > 0L) {
                val tailMs = (now - lastEventWallMs).coerceAtLeast(0L)
                if (tailMs > 0L) {
                    pendingStoppedMs += tailMs
                    pendingCachedHits += (tailMs / 2_000L).toInt()
                }
                flushCounters(app.repository)
                if (stayArrivedUtcMs > 0L && (now - stayArrivedUtcMs) >= app.preferences.config.value.minStayDurationMs) {
                    persistActiveStay(app.repository, now)
                }
                // Persist exact stop anchor so marker stays stable & gap stay time keeps accumulating!
                val stopLat = lastAcceptedSample?.latitude ?: app.repository.getLastPoint(sessionId)?.latitude
                val stopLon = lastAcceptedSample?.longitude ?: app.repository.getLastPoint(sessionId)?.longitude
                if (stopLat != null && stopLon != null) {
                    app.preferences.saveStoppedAnchor(
                        StoppedAnchor(
                            latitude = stopLat,
                            longitude = stopLon,
                            stoppedAtUtcMs = now,
                            sessionId = sessionId
                        )
                    )
                }
                app.repository.finishSession(sessionId, now)
            } else {
                app.repository.finishAllActiveSessions(now)
            }
            if (app.preferences.supabaseSession.value.isSignedIn) {
                app.syncManager.pushAllUnsynced()
            }
        }

        finalizeJob.invokeOnCompletion {
            TrackingStateHolder.reset()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastNotificationUpdateMs) < 15_000L) return
        lastNotificationUpdateMs = now
        val state = TrackingStateHolder.state.value
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(state.totalDistanceMeters, state.pointCount, state.startedAtUtcMs, state.powerMode)
        )
    }

    private fun buildNotification(
        distanceMeters: Double,
        pointCount: Int,
        startedAtUtcMs: Long,
        powerMode: PowerMode
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LocationTrackingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val elapsedMs = if (startedAtUtcMs > 0L) (System.currentTimeMillis() - startedAtUtcMs).coerceAtLeast(0L) else 0L
        val modeLabel = if (powerMode == PowerMode.STATIONARY) "Eco watch" else "Live GPS"
        val contentText = "${Formatters.formatDistance(distanceMeters)} • ${Formatters.formatDuration(elapsedMs)} • $pointCount pts ($modeLabel)"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_pin)
            .setContentTitle("PathTrace recording")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .addAction(R.drawable.ic_stop, getString(R.string.action_stop), stopPendingIntent)
            .build()
    }

    override fun onDestroy() {
        trackingJob?.cancel()
        stationaryWatchJob?.cancel()
        syncJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "pathtrace_tracking_channel"
        private const val NOTIFICATION_ID = 1001
        private const val STATIONARY_ENTER_MS = 120_000L       // 2 min still -> Balanced/Eco mode
        private const val CLOUD_SYNC_INTERVAL_MS = 300_000L    // 5 min batch sync (radio friendly!)

        const val ACTION_START = "com.pathtrace.tracker.action.START"
        const val ACTION_STOP = "com.pathtrace.tracker.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
