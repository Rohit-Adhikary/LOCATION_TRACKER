package com.pathtrace.tracker.data.supabase

import com.pathtrace.tracker.data.SupabaseSession
import com.pathtrace.tracker.data.TrackingPreferences
import com.pathtrace.tracker.data.TrackingRepository
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.SavedPlaceEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

data class SyncStatusState(
    val isSyncing: Boolean = false,
    val lastSyncUtcMs: Long = 0L,
    val lastMessage: String? = null,
    val lastError: String? = null
)

class SupabaseSyncManager(
    val client: SupabaseClient,
    private val repository: TrackingRepository,
    private val preferences: TrackingPreferences
) {
    private val syncMutex = Mutex()
    private val _status = MutableStateFlow(
        SyncStatusState(lastSyncUtcMs = preferences.getLastSyncUtcMs())
    )
    val status: StateFlow<SyncStatusState> = _status.asStateFlow()

    private suspend fun getValidSession(): Result<SupabaseSession> {
        val current = preferences.supabaseSession.value
        if (!current.isSignedIn) {
            return Result.failure(IllegalStateException("Not signed in to Supabase"))
        }
        if (!current.isExpired()) return Result.success(current)

        return when (val refreshed = client.refreshSession(current.refreshToken)) {
            is SupabaseAuthResult.Authenticated -> {
                preferences.saveSupabaseSession(refreshed.session)
                Result.success(refreshed.session)
            }
            is SupabaseAuthResult.Error -> Result.failure(IllegalStateException(refreshed.message))
            is SupabaseAuthResult.EmailConfirmationRequired -> Result.failure(IllegalStateException("Email confirmation required"))
        }
    }

    suspend fun pushAllUnsynced(): Result<Int> = syncMutex.withLock {
        val session = getValidSession().getOrElse { err ->
            _status.value = _status.value.copy(isSyncing = false, lastError = err.message)
            return@withLock Result.failure(err)
        }

        _status.value = _status.value.copy(isSyncing = true, lastError = null, lastMessage = "Syncing to Supabase...")

        try {
            var uploadedCount = 0

            // 1. Saved places
            val unsyncedPlaces = repository.getUnsyncedPlaces()
            if (unsyncedPlaces.isNotEmpty()) {
                val arr = JSONArray()
                unsyncedPlaces.forEach { p ->
                    arr.put(
                        JSONObject()
                            .put("id", p.remoteId)
                            .put("user_id", session.userId)
                            .put("name", p.name)
                            .put("center_lat", p.centerLat)
                            .put("center_lon", p.centerLon)
                            .put("radius_meters", p.radiusMeters)
                    )
                }
                client.upsertRows("saved_places", session.accessToken, arr).getOrThrow()
                repository.markPlacesSynced(unsyncedPlaces.map { it.id })
                uploadedCount += unsyncedPlaces.size
            }

            // 2. Tracking sessions
            val unsyncedSessions = repository.getUnsyncedSessions()
            if (unsyncedSessions.isNotEmpty()) {
                val arr = JSONArray()
                unsyncedSessions.forEach { s ->
                    arr.put(
                        JSONObject()
                            .put("id", s.remoteId)
                            .put("user_id", session.userId)
                            .put("title", s.title)
                            .put("start_time_utc_ms", s.startTimeUtcMs)
                            .put("end_time_utc_ms", s.endTimeUtcMs ?: JSONObject.NULL)
                            .put("total_distance_meters", s.totalDistanceMeters)
                            .put("moving_duration_ms", s.movingDurationMs)
                            .put("stopped_duration_ms", s.stoppedDurationMs)
                            .put("max_speed_mps", s.maxSpeedMps)
                            .put("point_count", s.pointCount)
                            .put("cached_hit_count", s.cachedHitCount)
                            .put("is_active", s.isActive)
                    )
                }
                client.upsertRows("tracking_sessions", session.accessToken, arr).getOrThrow()
                repository.markSessionsSynced(unsyncedSessions.map { it.id })
                uploadedCount += unsyncedSessions.size
            }

            val allSessionsById = repository.getAllSessions().associateBy { it.id }
            val allPlacesById = repository.getAllPlaces().associateBy { it.id }

            // 3. Location points in batches of 200
            while (true) {
                val batch = repository.getUnsyncedPoints(limit = 200)
                if (batch.isEmpty()) break
                val arr = JSONArray()
                val validIds = mutableListOf<Long>()
                for (pt in batch) {
                    val sessionRemote = allSessionsById[pt.sessionId]?.remoteId ?: continue
                    arr.put(
                        JSONObject()
                            .put("id", pt.remoteId)
                            .put("user_id", session.userId)
                            .put("session_id", sessionRemote)
                            .put("latitude", pt.latitude)
                            .put("longitude", pt.longitude)
                            .put("altitude_meters", pt.altitudeMeters ?: JSONObject.NULL)
                            .put("accuracy_meters", pt.accuracyMeters)
                            .put("speed_mps", pt.speedMps)
                            .put("bearing_degrees", pt.bearingDegrees)
                            .put("displacement_meters", pt.displacementMeters)
                            .put("timestamp_utc_ms", pt.timestampUtcMs)
                            .put("elapsed_realtime_nanos", pt.elapsedRealtimeNanos)
                            .put("provider", pt.provider)
                    )
                    validIds.add(pt.id)
                }
                if (arr.length() == 0) break
                client.upsertRows("location_points", session.accessToken, arr).getOrThrow()
                repository.markPointsSynced(validIds)
                uploadedCount += validIds.size
                if (batch.size < 200) break
            }

            // 4. Stay episodes
            val unsyncedStays = repository.getUnsyncedStays()
            if (unsyncedStays.isNotEmpty()) {
                val arr = JSONArray()
                unsyncedStays.forEach { st ->
                    val sRemote = st.sessionId?.let { allSessionsById[it]?.remoteId }
                    val pRemote = st.placeId?.let { allPlacesById[it]?.remoteId }
                    arr.put(
                        JSONObject()
                            .put("id", st.remoteId)
                            .put("user_id", session.userId)
                            .put("session_id", sRemote ?: JSONObject.NULL)
                            .put("place_id", pRemote ?: JSONObject.NULL)
                            .put("center_lat", st.centerLat)
                            .put("center_lon", st.centerLon)
                            .put("arrived_at_utc_ms", st.arrivedAtUtcMs)
                            .put("departed_at_utc_ms", st.departedAtUtcMs)
                            .put("duration_ms", st.durationMs)
                            .put("sample_count", st.sampleCount)
                    )
                }
                client.upsertRows("stay_episodes", session.accessToken, arr).getOrThrow()
                repository.markStaysSynced(unsyncedStays.map { it.id })
                uploadedCount += unsyncedStays.size
            }

            val now = System.currentTimeMillis()
            preferences.setLastSyncUtcMs(now)
            _status.value = SyncStatusState(
                isSyncing = false,
                lastSyncUtcMs = now,
                lastMessage = if (uploadedCount > 0) "Synced $uploadedCount items to Supabase" else "Cloud is already up to date",
                lastError = null
            )
            Result.success(uploadedCount)
        } catch (e: Exception) {
            _status.value = _status.value.copy(
                isSyncing = false,
                lastError = e.localizedMessage ?: "Sync failed"
            )
            Result.failure(e)
        }
    }

    suspend fun pullFromCloud(): Result<Int> = syncMutex.withLock {
        val session = getValidSession().getOrElse { err ->
            _status.value = _status.value.copy(isSyncing = false, lastError = err.message)
            return@withLock Result.failure(err)
        }

        _status.value = _status.value.copy(isSyncing = true, lastError = null, lastMessage = "Restoring saved data from Supabase...")
        try {
            var restoredCount = 0

            val placesJson = client.fetchRows("saved_places", session.accessToken, "created_at.asc").getOrThrow()
            for (i in 0 until placesJson.length()) {
                val obj = placesJson.getJSONObject(i)
                repository.mergeRemotePlace(
                    SavedPlaceEntity(
                        remoteId = obj.getString("id"),
                        name = obj.getString("name"),
                        centerLat = obj.getDouble("center_lat"),
                        centerLon = obj.getDouble("center_lon"),
                        radiusMeters = obj.optDouble("radius_meters", 50.0).toFloat(),
                        isSynced = true
                    )
                )
                restoredCount++
            }

            val sessionsJson = client.fetchRows("tracking_sessions", session.accessToken, "start_time_utc_ms.asc").getOrThrow()
            val remoteToLocalSession = mutableMapOf<String, Long>()
            for (i in 0 until sessionsJson.length()) {
                val obj = sessionsJson.getJSONObject(i)
                val remoteId = obj.getString("id")
                val localId = repository.mergeRemoteSession(
                    TrackingSessionEntity(
                        remoteId = remoteId,
                        title = obj.getString("title"),
                        startTimeUtcMs = obj.getLong("start_time_utc_ms"),
                        endTimeUtcMs = if (obj.isNull("end_time_utc_ms")) null else obj.getLong("end_time_utc_ms"),
                        totalDistanceMeters = obj.optDouble("total_distance_meters", 0.0),
                        movingDurationMs = obj.optLong("moving_duration_ms", 0L),
                        stoppedDurationMs = obj.optLong("stopped_duration_ms", 0L),
                        maxSpeedMps = obj.optDouble("max_speed_mps", 0.0).toFloat(),
                        pointCount = obj.optInt("point_count", 0),
                        cachedHitCount = obj.optInt("cached_hit_count", 0),
                        isActive = obj.optBoolean("is_active", false),
                        isSynced = true
                    )
                )
                remoteToLocalSession[remoteId] = localId
                restoredCount++
            }

            var offset = 0
            val pageSize = 1000
            while (true) {
                val pointsJson = client.fetchRows(
                    "location_points",
                    session.accessToken,
                    "timestamp_utc_ms.asc",
                    limit = pageSize,
                    offset = offset
                ).getOrThrow()
                if (pointsJson.length() == 0) break
                for (i in 0 until pointsJson.length()) {
                    val obj = pointsJson.getJSONObject(i)
                    val sRemote = obj.getString("session_id")
                    val localSessionId = remoteToLocalSession[sRemote]
                        ?: repository.getSessionByRemoteId(sRemote)?.id
                        ?: continue
                    repository.mergeRemotePoint(
                        LocationPointEntity(
                            remoteId = obj.getString("id"),
                            sessionId = localSessionId,
                            latitude = obj.getDouble("latitude"),
                            longitude = obj.getDouble("longitude"),
                            altitudeMeters = if (obj.isNull("altitude_meters")) null else obj.getDouble("altitude_meters"),
                            accuracyMeters = obj.optDouble("accuracy_meters", 0.0).toFloat(),
                            speedMps = obj.optDouble("speed_mps", 0.0).toFloat(),
                            bearingDegrees = obj.optDouble("bearing_degrees", 0.0).toFloat(),
                            displacementMeters = obj.optDouble("displacement_meters", 0.0).toFloat(),
                            timestampUtcMs = obj.getLong("timestamp_utc_ms"),
                            elapsedRealtimeNanos = obj.optLong("elapsed_realtime_nanos", 0L),
                            provider = obj.optString("provider", "cloud"),
                            isSynced = true
                        )
                    )
                    restoredCount++
                }
                if (pointsJson.length() < pageSize) break
                offset += pageSize
            }

            val staysJson = client.fetchRows("stay_episodes", session.accessToken, "arrived_at_utc_ms.asc").getOrThrow()
            for (i in 0 until staysJson.length()) {
                val obj = staysJson.getJSONObject(i)
                val sId = if (obj.isNull("session_id")) null else {
                    val sr = obj.getString("session_id")
                    remoteToLocalSession[sr] ?: repository.getSessionByRemoteId(sr)?.id
                }
                val pId = if (obj.isNull("place_id")) null else {
                    repository.getPlaceByRemoteId(obj.getString("place_id"))?.id
                }
                repository.mergeRemoteStay(
                    StayEpisodeEntity(
                        remoteId = obj.getString("id"),
                        sessionId = sId,
                        placeId = pId,
                        centerLat = obj.getDouble("center_lat"),
                        centerLon = obj.getDouble("center_lon"),
                        arrivedAtUtcMs = obj.getLong("arrived_at_utc_ms"),
                        departedAtUtcMs = obj.getLong("departed_at_utc_ms"),
                        durationMs = obj.optLong("duration_ms", 0L),
                        sampleCount = obj.optInt("sample_count", 1),
                        isSynced = true
                    )
                )
                restoredCount++
            }

            val now = System.currentTimeMillis()
            preferences.setLastSyncUtcMs(now)
            _status.value = SyncStatusState(
                isSyncing = false,
                lastSyncUtcMs = now,
                lastMessage = "Restored/merged $restoredCount records from Supabase",
                lastError = null
            )
            Result.success(restoredCount)
        } catch (e: Exception) {
            _status.value = _status.value.copy(
                isSyncing = false,
                lastError = e.localizedMessage ?: "Cloud restore failed"
            )
            Result.failure(e)
        }
    }
}
