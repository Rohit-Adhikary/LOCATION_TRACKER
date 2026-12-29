package com.pathtrace.tracker.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "location_points",
    foreignKeys = [
        ForeignKey(
            entity = TrackingSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["sessionId", "timestampUtcMs"]),
        Index(value = ["sessionId", "elapsedRealtimeNanos"]),
        Index(value = ["isSynced"])
    ]
)
data class LocationPointEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val remoteId: String = UUID.randomUUID().toString(),
    val sessionId: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val speedMps: Float,
    val bearingDegrees: Float,
    val displacementMeters: Float,
    val timestampUtcMs: Long,
    val elapsedRealtimeNanos: Long,
    val provider: String,
    val isSynced: Boolean = false
)
