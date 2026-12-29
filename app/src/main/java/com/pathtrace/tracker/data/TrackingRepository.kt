package com.pathtrace.tracker.data

import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.TrackingDao
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.util.Formatters
import kotlinx.coroutines.flow.Flow

class TrackingRepository(private val dao: TrackingDao) {

    val sessions: Flow<List<TrackingSessionEntity>> = dao.observeAllSessions()

    fun observePoints(sessionId: Long): Flow<List<LocationPointEntity>> =
        dao.observePointsForSession(sessionId)

    suspend fun getPoints(sessionId: Long): List<LocationPointEntity> =
        dao.getPointsForSession(sessionId)

    suspend fun getSession(sessionId: Long): TrackingSessionEntity? =
        dao.getSessionById(sessionId)

    suspend fun getActiveSession(): TrackingSessionEntity? =
        dao.getActiveSession()

    suspend fun createSession(nowUtcMs: Long = System.currentTimeMillis()): TrackingSessionEntity {
        dao.finishAllActiveSessions(nowUtcMs)
        val title = "Trip • ${Formatters.formatSessionTitleDate(nowUtcMs)}"
        val entity = TrackingSessionEntity(
            title = title,
            startTimeUtcMs = nowUtcMs,
            isActive = true
        )
        val id = dao.insertSession(entity)
        return entity.copy(id = id)
    }

    suspend fun recordPoint(point: LocationPointEntity): Long =
        dao.insertPointAndUpdateSession(point)

    suspend fun getLastPoint(sessionId: Long): LocationPointEntity? =
        dao.getLastPointForSession(sessionId)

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
}
