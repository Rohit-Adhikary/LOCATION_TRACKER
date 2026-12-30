package com.pathtrace.tracker.data

import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.SavedPlaceEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.data.db.TrackingDao
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.tracking.GeoMath
import com.pathtrace.tracker.util.Formatters
import kotlinx.coroutines.flow.Flow

class TrackingRepository(private val dao: TrackingDao) {

    val sessions: Flow<List<TrackingSessionEntity>> = dao.observeAllSessions()
    val allPoints: Flow<List<LocationPointEntity>> = dao.observeAllPoints()
    val places: Flow<List<SavedPlaceEntity>> = dao.observeAllPlaces()
    val stays: Flow<List<StayEpisodeEntity>> = dao.observeAllStays()
    val unsyncedPointCount: Flow<Int> = dao.observeUnsyncedPointCount()

    fun observePoints(sessionId: Long): Flow<List<LocationPointEntity>> =
        dao.observePointsForSession(sessionId)

    suspend fun getPoints(sessionId: Long): List<LocationPointEntity> =
        dao.getPointsForSession(sessionId)

    suspend fun getAllSessions(): List<TrackingSessionEntity> = dao.getAllSessions()
    suspend fun getAllPoints(): List<LocationPointEntity> = dao.getAllPoints()
    suspend fun getAllPlaces(): List<SavedPlaceEntity> = dao.getAllPlaces()
    suspend fun getAllStays(): List<StayEpisodeEntity> = dao.getAllStays()

    suspend fun getSession(sessionId: Long): TrackingSessionEntity? = dao.getSessionById(sessionId)
    suspend fun getSessionByRemoteId(remoteId: String): TrackingSessionEntity? = dao.getSessionByRemoteId(remoteId)
    suspend fun getActiveSession(): TrackingSessionEntity? = dao.getActiveSession()

    suspend fun createSession(nowUtcMs: Long = System.currentTimeMillis()): TrackingSessionEntity {
        dao.finishAllActiveSessions(nowUtcMs)
        val title = "Trip • ${Formatters.formatSessionTitleDate(nowUtcMs)}"
        val entity = TrackingSessionEntity(
            title = title,
            startTimeUtcMs = nowUtcMs,
            isActive = true,
            isSynced = false
        )
        val id = dao.insertSession(entity)
        return entity.copy(id = id)
    }

    suspend fun recordPoint(point: LocationPointEntity): Long =
        dao.insertPointAndUpdateSession(point)

    suspend fun getLastPoint(sessionId: Long): LocationPointEntity? =
        dao.getLastPointForSession(sessionId)

    suspend fun addSessionRuntimeCounters(
        sessionId: Long,
        deltaHits: Int,
        deltaStoppedMs: Long,
        deltaMovingMs: Long
    ) {
        if (deltaHits == 0 && deltaStoppedMs == 0L && deltaMovingMs == 0L) return
        dao.addSessionRuntimeCounters(sessionId, deltaHits, deltaStoppedMs, deltaMovingMs)
    }

    suspend fun finishSession(sessionId: Long, endTimeUtcMs: Long = System.currentTimeMillis()) {
        dao.finishSession(sessionId, endTimeUtcMs)
    }

    suspend fun finishAllActiveSessions(endTimeUtcMs: Long = System.currentTimeMillis()) {
        dao.finishAllActiveSessions(endTimeUtcMs)
    }

    suspend fun renameSession(sessionId: Long, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isNotEmpty()) {
            dao.renameSession(sessionId, trimmed)
        }
    }

    suspend fun deleteSession(sessionId: Long) {
        dao.deleteSession(sessionId)
    }

    // --- Saved Places & Stay Episodes ---
    suspend fun upsertNamedPlace(
        name: String,
        centerLat: Double,
        centerLon: Double,
        radiusMeters: Float = 50f,
        existingId: Long? = null
    ): SavedPlaceEntity {
        val trimmed = name.trim()
        val now = System.currentTimeMillis()
        if (existingId != null) {
            val all = dao.getAllPlaces()
            val found = all.find { it.id == existingId }
            if (found != null) {
                val updated = found.copy(
                    name = trimmed,
                    centerLat = centerLat,
                    centerLon = centerLon,
                    radiusMeters = radiusMeters,
                    updatedAtUtcMs = now,
                    isSynced = false
                )
                dao.updatePlace(updated)
                return updated
            }
        }
        val entity = SavedPlaceEntity(
            name = trimmed,
            centerLat = centerLat,
            centerLon = centerLon,
            radiusMeters = radiusMeters,
            createdAtUtcMs = now,
            updatedAtUtcMs = now,
            isSynced = false
        )
        val id = dao.insertPlace(entity)
        return entity.copy(id = id)
    }

    suspend fun deletePlace(placeId: Long) = dao.deletePlace(placeId)

    suspend fun findMatchingPlaceId(lat: Double, lon: Double): Long? {
        val places = dao.getAllPlaces()
        return places
            .map { it to GeoMath.distanceMeters(it.centerLat, it.centerLon, lat, lon) }
            .filter { (place, dist) -> dist <= place.radiusMeters }
            .minByOrNull { it.second }
            ?.first?.id
    }

    suspend fun createOrUpdateStay(stay: StayEpisodeEntity): Long {
        return if (stay.id == 0L) {
            dao.insertStay(stay.copy(updatedAtUtcMs = System.currentTimeMillis(), isSynced = false))
        } else {
            // Preserve existing remoteId so updates upsert the same cloud row instead of duplicating!
            val existing = dao.getStayById(stay.id)
            val stableRemoteId = existing?.remoteId?.takeIf { it.isNotBlank() } ?: stay.remoteId
            dao.updateStay(
                stay.copy(
                    remoteId = stableRemoteId,
                    updatedAtUtcMs = System.currentTimeMillis(),
                    isSynced = false
                )
            )
            stay.id
        }
    }

    suspend fun getStayById(stayId: Long): StayEpisodeEntity? = dao.getStayById(stayId)

    suspend fun assignPlaceToMatchingStays(place: SavedPlaceEntity) {
        val stays = dao.getAllStays()
        for (stay in stays) {
            val dist = GeoMath.distanceMeters(place.centerLat, place.centerLon, stay.centerLat, stay.centerLon)
            if (dist <= place.radiusMeters + 25f && stay.placeId != place.id) {
                dao.assignPlaceToStay(stay.id, place.id)
            }
        }
    }

    // --- Cloud Sync Helpers ---
    suspend fun getUnsyncedSessions() = dao.getUnsyncedSessions()
    suspend fun getUnsyncedPlaces() = dao.getUnsyncedPlaces()
    suspend fun getUnsyncedPoints(limit: Int = 200) = dao.getUnsyncedPoints(limit)
    suspend fun getUnsyncedStays() = dao.getUnsyncedStays()

    suspend fun markSessionsSynced(ids: List<Long>) { if (ids.isNotEmpty()) dao.markSessionsSynced(ids) }
    suspend fun markPlacesSynced(ids: List<Long>) { if (ids.isNotEmpty()) dao.markPlacesSynced(ids) }
    suspend fun markPointsSynced(ids: List<Long>) { if (ids.isNotEmpty()) dao.markPointsSynced(ids) }
    suspend fun markStaysSynced(ids: List<Long>) { if (ids.isNotEmpty()) dao.markStaysSynced(ids) }

    suspend fun mergeRemoteSession(session: TrackingSessionEntity): Long {
        val existing = dao.getSessionByRemoteId(session.remoteId)
        return if (existing != null) {
            dao.updateSession(session.copy(id = existing.id, isSynced = true))
            existing.id
        } else {
            dao.insertSession(session.copy(id = 0L, isSynced = true))
        }
    }

    suspend fun mergeRemotePlace(place: SavedPlaceEntity): Long {
        val existing = dao.getPlaceByRemoteId(place.remoteId)
        return if (existing != null) {
            dao.updatePlace(place.copy(id = existing.id, isSynced = true))
            existing.id
        } else {
            dao.insertPlace(place.copy(id = 0L, isSynced = true))
        }
    }

    suspend fun mergeRemotePoint(point: LocationPointEntity) {
        val existing = dao.getPointByRemoteId(point.remoteId)
        if (existing == null) {
            dao.insertPoint(point.copy(id = 0L, isSynced = true))
        }
    }

    suspend fun mergeRemoteStay(stay: StayEpisodeEntity) {
        val existing = dao.getStayByRemoteId(stay.remoteId)
        if (existing != null) {
            dao.updateStay(stay.copy(id = existing.id, isSynced = true))
        } else {
            dao.insertStay(stay.copy(id = 0L, isSynced = true))
        }
    }

    suspend fun getPlaceByRemoteId(remoteId: String): SavedPlaceEntity? = dao.getPlaceByRemoteId(remoteId)
}
