package com.pathtrace.tracker.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "tracking_sessions",
    indices = [Index(value = ["remoteId"], unique = true)]
)
data class TrackingSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val remoteId: String = UUID.randomUUID().toString(),
    val title: String,
    val startTimeUtcMs: Long,
    val endTimeUtcMs: Long? = null,
    val totalDistanceMeters: Double = 0.0,
    val movingDurationMs: Long = 0L,
    val stoppedDurationMs: Long = 0L,
    val maxSpeedMps: Float = 0f,
    val pointCount: Int = 0,
    val cachedHitCount: Int = 0,
    val isActive: Boolean = true,
    val isSynced: Boolean = false
)
