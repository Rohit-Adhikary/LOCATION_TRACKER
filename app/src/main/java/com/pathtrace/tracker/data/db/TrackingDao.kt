package com.pathtrace.tracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackingDao {

    @Insert
    suspend fun insertSession(session: TrackingSessionEntity): Long

    @Query("SELECT * FROM tracking_sessions ORDER BY startTimeUtcMs DESC")
    fun observeAllSessions(): Flow<List<TrackingSessionEntity>>

    @Query("SELECT * FROM tracking_sessions WHERE isActive = 1 ORDER BY startTimeUtcMs DESC LIMIT 1")
    suspend fun getActiveSession(): TrackingSessionEntity?

    @Query("SELECT * FROM tracking_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: Long): TrackingSessionEntity?

    @Query("UPDATE tracking_sessions SET title = :title WHERE id = :sessionId")
    suspend fun renameSession(sessionId: Long, title: String)

    @Query("UPDATE tracking_sessions SET isActive = 0, endTimeUtcMs = :endTimeUtcMs WHERE id = :sessionId")
    suspend fun finishSession(sessionId: Long, endTimeUtcMs: Long)

    @Query("UPDATE tracking_sessions SET isActive = 0, endTimeUtcMs = :endTimeUtcMs WHERE isActive = 1")
    suspend fun finishAllActiveSessions(endTimeUtcMs: Long)

    @Query("DELETE FROM tracking_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    @Insert
    suspend fun insertPoint(point: LocationPointEntity): Long

    @Query(
        """
        UPDATE tracking_sessions
        SET totalDistanceMeters = totalDistanceMeters + :displacementMeters,
            pointCount = pointCount + 1
        WHERE id = :sessionId
        """
    )
    suspend fun incrementSessionStats(sessionId: Long, displacementMeters: Double)

    @Transaction
    suspend fun insertPointAndUpdateSession(point: LocationPointEntity): Long {
        val pointId = insertPoint(point)
        incrementSessionStats(point.sessionId, point.displacementMeters.toDouble())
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
}
