package com.pathtrace.tracker.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tracking_sessions")
data class TrackingSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val startTimeUtcMs: Long,
    val endTimeUtcMs: Long? = null,
    val totalDistanceMeters: Double = 0.0,
    val pointCount: Int = 0,
    val isActive: Boolean = true
)
