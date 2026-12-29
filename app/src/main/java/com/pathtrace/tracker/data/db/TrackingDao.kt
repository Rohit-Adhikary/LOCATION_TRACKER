package com.pathtrace.tracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackingDao {

    // --- Sessions ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: TrackingSessionEntity): Long

    @Update
    suspend fun updateSession(session: TrackingSessionEntity)

    @Query("SELECT * FROM tracking_sessions ORDER BY startTimeUtcMs DESC")
    fun observeAllSessions(): Flow<List<TrackingSessionEntity>>

    @Query("SELECT * FROM tracking_sessions ORDER BY startTimeUtcMs DESC")
    suspend fun getAllSessions(): List<TrackingSessionEntity>

    @Query("SELECT * FROM tracking_sessions WHERE isActive = 1 ORDER BY startTimeUtcMs DESC LIMIT 1")
    suspend fun getActiveSession(): TrackingSessionEntity?

    @Query("SELECT * FROM tracking_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: Long): TrackingSessionEntity?

    @Query("SELECT * FROM tracking_sessions WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getSessionByRemoteId(remoteId: String): TrackingSessionEntity?

    @Query("SELECT * FROM tracking_sessions WHERE isSynced = 0 ORDER BY startTimeUtcMs ASC")
    suspend fun getUnsyncedSessions(): List<TrackingSessionEntity>

    @Query("UPDATE tracking_sessions SET isSynced = 1 WHERE id IN (:ids)")
    suspend fun markSessionsSynced(ids: List<Long>)

    @Query("UPDATE tracking_sessions SET title = :title, isSynced = 0 WHERE id = :sessionId")
    suspend fun renameSession(sessionId: Long, title: String)

    @Query(
        """
        UPDATE tracking_sessions
        SET cachedHitCount = cachedHitCount + :deltaHits,
            stoppedDurationMs = stoppedDurationMs + :deltaStoppedMs,
            movingDurationMs = movingDurationMs + :deltaMovingMs,
            isSynced = 0
        WHERE id = :sessionId
        """
    )
    suspend fun addSessionRuntimeCounters(
        sessionId: Long,
        deltaHits: Int,
        deltaStoppedMs: Long,
        deltaMovingMs: Long
    )

    @Query("UPDATE tracking_sessions SET isActive = 0, endTimeUtcMs = :endTimeUtcMs, isSynced = 0 WHERE id = :sessionId")
    suspend fun finishSession(sessionId: Long, endTimeUtcMs: Long)

    @Query("UPDATE tracking_sessions SET isActive = 0, endTimeUtcMs = :endTimeUtcMs, isSynced = 0 WHERE isActive = 1")
    suspend fun finishAllActiveSessions(endTimeUtcMs: Long)

    @Query("DELETE FROM tracking_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    // --- Points ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPoint(point: LocationPointEntity): Long

    @Query(
        """
        UPDATE tracking_sessions
        SET totalDistanceMeters = totalDistanceMeters + :displacementMeters,
            pointCount = pointCount + 1,
            maxSpeedMps = CASE WHEN :speedMps > maxSpeedMps THEN :speedMps ELSE maxSpeedMps END,
            isSynced = 0
        WHERE id = :sessionId
        """
    )
    suspend fun incrementSessionStats(sessionId: Long, displacementMeters: Double, speedMps: Float)

    @Transaction
    suspend fun insertPointAndUpdateSession(point: LocationPointEntity): Long {
        val pointId = insertPoint(point)
        if (pointId > 0L) {
            incrementSessionStats(point.sessionId, point.displacementMeters.toDouble(), point.speedMps)
        }
        return pointId
    }

    @Query(
        """
        SELECT * FROM location_points
        WHERE sessionId = :sessionId
        ORDER BY elapsedRealtimeNanos ASC, timestampUtcMs ASC, id ASC
        """
    )
    fun observePointsForSession(sessionId: Long): Flow<List<LocationPointEntity>>

    @Query("SELECT * FROM location_points ORDER BY timestampUtcMs ASC, id ASC")
    fun observeAllPoints(): Flow<List<LocationPointEntity>>

    @Query("SELECT * FROM location_points ORDER BY timestampUtcMs ASC, id ASC")
    suspend fun getAllPoints(): List<LocationPointEntity>

    @Query(
        """
        SELECT * FROM location_points
        WHERE sessionId = :sessionId
        ORDER BY elapsedRealtimeNanos ASC, timestampUtcMs ASC, id ASC
        """
    )
    suspend fun getPointsForSession(sessionId: Long): List<LocationPointEntity>

    @Query(
        """
        SELECT * FROM location_points
        WHERE sessionId = :sessionId
        ORDER BY elapsedRealtimeNanos DESC, timestampUtcMs DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getLastPointForSession(sessionId: Long): LocationPointEntity?

    @Query("SELECT * FROM location_points WHERE isSynced = 0 ORDER BY timestampUtcMs ASC LIMIT :limit")
    suspend fun getUnsyncedPoints(limit: Int = 200): List<LocationPointEntity>

    @Query("SELECT * FROM location_points WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getPointByRemoteId(remoteId: String): LocationPointEntity?

    @Query("UPDATE location_points SET isSynced = 1 WHERE id IN (:ids)")
    suspend fun markPointsSynced(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM location_points WHERE isSynced = 0")
    fun observeUnsyncedPointCount(): Flow<Int>

    // --- Saved Places ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlace(place: SavedPlaceEntity): Long

    @Update
    suspend fun updatePlace(place: SavedPlaceEntity)

    @Query("SELECT * FROM saved_places ORDER BY name ASC")
    fun observeAllPlaces(): Flow<List<SavedPlaceEntity>>

    @Query("SELECT * FROM saved_places ORDER BY name ASC")
    suspend fun getAllPlaces(): List<SavedPlaceEntity>

    @Query("SELECT * FROM saved_places WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getPlaceByRemoteId(remoteId: String): SavedPlaceEntity?

    @Query("SELECT * FROM saved_places WHERE isSynced = 0")
    suspend fun getUnsyncedPlaces(): List<SavedPlaceEntity>

    @Query("UPDATE saved_places SET isSynced = 1 WHERE id IN (:ids)")
    suspend fun markPlacesSynced(ids: List<Long>)

    @Query("DELETE FROM saved_places WHERE id = :placeId")
    suspend fun deletePlace(placeId: Long)

    // --- Stay Episodes ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStay(stay: StayEpisodeEntity): Long

    @Update
    suspend fun updateStay(stay: StayEpisodeEntity)

    @Query("SELECT * FROM stay_episodes ORDER BY arrivedAtUtcMs DESC")
    fun observeAllStays(): Flow<List<StayEpisodeEntity>>

    @Query("SELECT * FROM stay_episodes ORDER BY arrivedAtUtcMs DESC")
    suspend fun getAllStays(): List<StayEpisodeEntity>

    @Query("SELECT * FROM stay_episodes WHERE id = :stayId LIMIT 1")
    suspend fun getStayById(stayId: Long): StayEpisodeEntity?

    @Query("SELECT * FROM stay_episodes WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getStayByRemoteId(remoteId: String): StayEpisodeEntity?

    @Query("SELECT * FROM stay_episodes WHERE isSynced = 0 ORDER BY arrivedAtUtcMs ASC")
    suspend fun getUnsyncedStays(): List<StayEpisodeEntity>

    @Query("UPDATE stay_episodes SET isSynced = 1 WHERE id IN (:ids)")
    suspend fun markStaysSynced(ids: List<Long>)

    @Query("UPDATE stay_episodes SET placeId = :placeId, isSynced = 0 WHERE id = :stayId")
    suspend fun assignPlaceToStay(stayId: Long, placeId: Long?)

    @Query("DELETE FROM stay_episodes WHERE id = :stayId")
    suspend fun deleteStay(stayId: Long)
}
