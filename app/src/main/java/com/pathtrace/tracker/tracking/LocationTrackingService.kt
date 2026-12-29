package com.pathtrace.tracker.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pathtrace.tracker.MainActivity
import com.pathtrace.tracker.PathTraceApp
import com.pathtrace.tracker.R
import com.pathtrace.tracker.data.TrackingConfig
import com.pathtrace.tracker.data.TrackingRepository
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.util.Formatters
import com.pathtrace.tracker.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var trackingJob: Job? = null
    private var cacheTickerJob: Job? = null
    private var syncJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var activeSessionId: Long = -1L
    private var lastAcceptedSample: LocationSample? = null
    private var lastNewFixWallMs: Long = 0L

    // Live stay tracking state
    private var stayAnchorLat: Double = 0.0
    private var stayAnchorLon: Double = 0.0
    private var stayArrivedUtcMs: Long = 0L
    private var staySampleCount: Int = 0
    private var activeStayId: Long = 0L

    // Buffered counter deltas flushed to Room periodically to minimize flash writes
    private var pendingCachedHits: Int = 0
    private var pendingStoppedMs: Long = 0L
    private var pendingMovingMs: Long = 0L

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
            startedAtUtcMs = state.startedAtUtcMs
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

        acquireWakeLock()

        trackingJob = serviceScope.launch {
            val existing = repo.getActiveSession()
            val session = existing ?: repo.createSession()
            activeSessionId = session.id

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
            lastAcceptedSample?.let {
                stayAnchorLat = it.latitude
                stayAnchorLon = it.longitude
                stayArrivedUtcMs = System.currentTimeMillis()
                staySampleCount = 1
                lastNewFixWallMs = System.currentTimeMillis()
            }

            val source = LocationSourceFactory.create(this@LocationTrackingService, config.enginePreference)

            TrackingStateHolder.update {
                TrackingRuntimeState(
                    isTracking = true,
                    activeSessionId = session.id,
                    startedAtUtcMs = session.startTimeUtcMs,
                    totalDistanceMeters = session.totalDistanceMeters,
                    movingDurationMs = session.movingDurationMs,
                    stoppedDurationMs = session.stoppedDurationMs,
                    pointCount = session.pointCount,
                    cachedHitCount = session.cachedHitCount,
                    lastAccuracyMeters = lastEntity?.accuracyMeters,
                    lastSpeedMps = lastEntity?.speedMps ?: 0f,
                    lastLatitude = lastEntity?.latitude,
                    lastLongitude = lastEntity?.longitude,
                    lastFixUtcMs = lastEntity?.timestampUtcMs,
                    lastCacheTickUtcMs = System.currentTimeMillis(),
                    lastUpdateSource = if (lastEntity != null) "Cached" else "Waiting for GPS",
                    activeEngine = source.engineName,
                    lastError = null
                )
            }
            updateNotification()
            startTwoSecondCacheLoop(repo, config)
            startPeriodicCloudSync(app)

            source.locationUpdates(config)
                .catch { error ->
                    TrackingStateHolder.update {
                        it.copy(lastError = error.localizedMessage ?: "Location stream error")
                    }
                    if (source !is AndroidLocationManagerSource) {
                        val fallback = AndroidLocationManagerSource(this@LocationTrackingService)
                        TrackingStateHolder.update {
                            it.copy(activeEngine = "${fallback.engineName} (fallback)")
                        }
                        fallback.locationUpdates(config).collect { sample ->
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
        when (val decision = filter.evaluate(lastAcceptedSample, sample)) {
            is FilterDecision.Accept -> {
                val nowWall = System.currentTimeMillis()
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
                lastNewFixWallMs = nowWall

                // Update live stay anchor
                updateStayAnchorOnNewFix(repo, config, sample.latitude, sample.longitude, nowWall)

                TrackingStateHolder.update { current ->
                    current.copy(
                        totalDistanceMeters = current.totalDistanceMeters + decision.displacementMeters,
                        pointCount = current.pointCount + 1,
                        lastAccuracyMeters = sample.accuracyMeters,
                        lastSpeedMps = sample.speedMps,
                        lastLatitude = sample.latitude,
                        lastLongitude = sample.longitude,
                        lastFixUtcMs = sample.timestampUtcMs,
                        lastCacheTickUtcMs = nowWall,
                        lastUpdateSource = "Live GPS (saved)",
                        lastError = null
                    )
                }
                updateNotification()
            }

            is FilterDecision.Reject -> {
                TrackingStateHolder.update { current ->
                    current.copy(
                        rejectedCount = current.rejectedCount + 1,
                        lastAccuracyMeters = sample.accuracyMeters
                    )
                }
            }
        }
    }

    /**
     * Runs every 2 seconds.
     * - When a new moved fix arrived within the last 2.5s, counts it as moving time.
     * - Otherwise reuses the last cached/saved coordinate so live UI, stay duration,
     *   and Supabase analytics stay responsive without writing duplicate GPS rows.
     */
    private fun startTwoSecondCacheLoop(repo: TrackingRepository, config: TrackingConfig) {
        cacheTickerJob?.cancel()
        cacheTickerJob = serviceScope.launch {
            var ticks = 0
            while (isActive) {
                delay(2_000L)
                ticks++
                val now = System.currentTimeMillis()
                val cachedSample = lastAcceptedSample ?: continue

                val recentlyMoved = (now - lastNewFixWallMs) <= 2_500L
                if (recentlyMoved) {
                    pendingMovingMs += 2_000L
                    TrackingStateHolder.update { current ->
                        current.copy(
                            movingDurationMs = current.movingDurationMs + 2_000L,
                            lastCacheTickUtcMs = now,
                            lastUpdateSource = "Live GPS (saved)"
                        )
                    }
                } else {
                    pendingCachedHits += 1
                    pendingStoppedMs += 2_000L
                    val stayDur = if (stayArrivedUtcMs > 0L) (now - stayArrivedUtcMs).coerceAtLeast(0L) else 0L
                    TrackingStateHolder.update { current ->
                        current.copy(
                            stoppedDurationMs = current.stoppedDurationMs + 2_000L,
                            currentStayDurationMs = stayDur,
                            cachedHitCount = current.cachedHitCount + 1,
                            lastCacheTickUtcMs = now,
                            lastUpdateSource = "Cached (2s tick)"
                        )
                    }
                    // Persist/update stay episode once user has remained within stayRadius for minStayDuration
                    if (stayDur >= config.minStayDurationMs && ticks % 5 == 0) {
                        persistActiveStay(repo, now)
                    }
                }

                // Flush runtime counters & notification every 10 seconds
                if (ticks % 5 == 0 && activeSessionId > 0L) {
                    flushCounters(repo)
                    updateNotification()
                }
                // Guard against unused var warning
                cachedSample.latitude
            }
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
            return
        }

        val distFromAnchor = GeoMath.distanceMeters(stayAnchorLat, stayAnchorLon, lat, lon)
        if (distFromAnchor <= config.stayRadiusMeters) {
            staySampleCount++
            // Running average centroid
            stayAnchorLat = ((stayAnchorLat * (staySampleCount - 1)) + lat) / staySampleCount
            stayAnchorLon = ((stayAnchorLon * (staySampleCount - 1)) + lon) / staySampleCount
            val dur = nowWall - stayArrivedUtcMs
            if (dur >= config.minStayDurationMs) {
                persistActiveStay(repo, nowWall)
            }
        } else {
            // Left previous stay zone — finalize it if long enough, then reset anchor
            if ((nowWall - stayArrivedUtcMs) >= config.minStayDurationMs) {
                persistActiveStay(repo, nowWall)
            }
            stayAnchorLat = lat
            stayAnchorLon = lon
            stayArrivedUtcMs = nowWall
            staySampleCount = 1
            activeStayId = 0L
            TrackingStateHolder.update { it.copy(currentStayDurationMs = 0L) }
        }
    }

    private suspend fun persistActiveStay(repo: TrackingRepository, departedAtUtcMs: Long) {
        if (stayArrivedUtcMs <= 0L || activeSessionId <= 0L) return
        val dur = (departedAtUtcMs - stayArrivedUtcMs).coerceAtLeast(0L)
        val matchedPlaceId = repo.findMatchingPlaceId(stayAnchorLat, stayAnchorLon)
        val entity = StayEpisodeEntity(
            id = activeStayId,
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
        pendingCachedHits = 0
        pendingStoppedMs = 0L
        pendingMovingMs = 0L
        repo.addSessionRuntimeCounters(activeSessionId, h, st, mv)
    }

    private fun startPeriodicCloudSync(app: PathTraceApp) {
        syncJob?.cancel()
        syncJob = serviceScope.launch {
            while (isActive) {
                delay(30_000L)
                if (app.preferences.supabaseSession.value.isSignedIn) {
                    app.syncManager.pushAllUnsynced()
                }
            }
        }
    }

    private fun stopTrackingAndService() {
        val app = application as PathTraceApp
        val sessionId = activeSessionId
        trackingJob?.cancel()
        cacheTickerJob?.cancel()
        syncJob?.cancel()
        trackingJob = null
        cacheTickerJob = null
        syncJob = null

        val finalizeJob = serviceScope.launch {
            val now = System.currentTimeMillis()
            if (sessionId > 0L) {
                flushCounters(app.repository)
                if (stayArrivedUtcMs > 0L && (now - stayArrivedUtcMs) >= app.preferences.config.value.minStayDurationMs) {
                    persistActiveStay(app.repository, now)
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
            releaseWakeLock()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PathTrace::TrackingWakeLock").apply {
                setReferenceCounted(false)
                acquire(12 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
            wakeLock = null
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

    private fun updateNotification() {
        val state = TrackingStateHolder.state.value
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(state.totalDistanceMeters, state.pointCount, state.startedAtUtcMs)
        )
    }

    private fun buildNotification(
        distanceMeters: Double,
        pointCount: Int,
        startedAtUtcMs: Long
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
        val contentText = "${Formatters.formatDistance(distanceMeters)} • ${Formatters.formatDuration(elapsedMs)} • $pointCount pts"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_pin)
            .setContentTitle("PathTrace recording (2s cache active)")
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
        cacheTickerJob?.cancel()
        syncJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "pathtrace_tracking_channel"
        private const val NOTIFICATION_ID = 1001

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
