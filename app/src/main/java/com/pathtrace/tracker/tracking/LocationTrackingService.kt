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
import com.pathtrace.tracker.data.db.LocationPointEntity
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
    private var tickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var activeSessionId: Long = -1L
    private var lastAcceptedSample: LocationSample? = null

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
        val notification = buildNotification(
            distanceMeters = TrackingStateHolder.state.value.totalDistanceMeters,
            pointCount = TrackingStateHolder.state.value.pointCount,
            startedAtUtcMs = TrackingStateHolder.state.value.startedAtUtcMs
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
            // Reuse active session if process was restarted, otherwise start a fresh one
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

            val source = LocationSourceFactory.create(this@LocationTrackingService, config.enginePreference)

            TrackingStateHolder.update {
                TrackingRuntimeState(
                    isTracking = true,
                    activeSessionId = session.id,
                    startedAtUtcMs = session.startTimeUtcMs,
                    totalDistanceMeters = session.totalDistanceMeters,
                    pointCount = session.pointCount,
                    lastAccuracyMeters = lastEntity?.accuracyMeters,
                    lastSpeedMps = lastEntity?.speedMps ?: 0f,
                    lastLatitude = lastEntity?.latitude,
                    lastLongitude = lastEntity?.longitude,
                    lastFixUtcMs = lastEntity?.timestampUtcMs,
                    activeEngine = source.engineName,
                    lastError = null
                )
            }
            updateNotification()
            startNotificationTicker()

            source.locationUpdates(config)
                .catch { error ->
                    TrackingStateHolder.update {
                        it.copy(lastError = error.localizedMessage ?: "Location stream error")
                    }
                    // If Play Services fails mid-stream, retry once with Android LocationManager
                    if (source !is AndroidLocationManagerSource) {
                        val fallback = AndroidLocationManagerSource(this@LocationTrackingService)
                        TrackingStateHolder.update {
                            it.copy(activeEngine = "${fallback.engineName} (fallback)")
                        }
                        fallback.locationUpdates(config).collect { sample ->
                            handleIncomingSample(repo, filter, sample)
                        }
                    }
                }
                .collect { sample ->
                    handleIncomingSample(repo, filter, sample)
                }
        }
    }

    private suspend fun handleIncomingSample(
        repo: com.pathtrace.tracker.data.TrackingRepository,
        filter: DisplacementFilter,
        sample: LocationSample
    ) {
        when (val decision = filter.evaluate(lastAcceptedSample, sample)) {
            is FilterDecision.Accept -> {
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

                TrackingStateHolder.update { current ->
                    current.copy(
                        totalDistanceMeters = current.totalDistanceMeters + decision.displacementMeters,
                        pointCount = current.pointCount + 1,
                        lastAccuracyMeters = sample.accuracyMeters,
                        lastSpeedMps = sample.speedMps,
                        lastLatitude = sample.latitude,
                        lastLongitude = sample.longitude,
                        lastFixUtcMs = sample.timestampUtcMs,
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

    private fun startNotificationTicker() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            while (isActive) {
                delay(15_000L)
                updateNotification()
            }
        }
    }

    private fun stopTrackingAndService() {
        val app = application as PathTraceApp
        val sessionId = activeSessionId
        trackingJob?.cancel()
        tickerJob?.cancel()
        trackingJob = null
        tickerJob = null

        val finalizeJob = serviceScope.launch {
            if (sessionId > 0L) {
                app.repository.finishSession(sessionId)
            } else {
                app.repository.finishAllActiveSessions()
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
                acquire(12 * 60 * 60 * 1000L) // safety cap: 12 hours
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
            .setContentTitle("PathTrace recording location")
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
        tickerJob?.cancel()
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
