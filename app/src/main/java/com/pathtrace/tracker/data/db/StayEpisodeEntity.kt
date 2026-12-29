package com.pathtrace.tracker.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "stay_episodes",
    foreignKeys = [
        ForeignKey(
            entity = TrackingSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = SavedPlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["placeId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["arrivedAtUtcMs"]),
        Index(value = ["sessionId"]),
        Index(value = ["placeId"]),
        Index(value = ["isSynced"])
    ]
)
data class StayEpisodeEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val remoteId: String = UUID.randomUUID().toString(),
    val sessionId: Long? = null,
    val placeId: Long? = null,
    val centerLat: Double,
    val centerLon: Double,
    val arrivedAtUtcMs: Long,
    val departedAtUtcMs: Long,
    val durationMs: Long = 0L,
    val sampleCount: Int = 1,
    val updatedAtUtcMs: Long = System.currentTimeMillis(),
    val isSynced: Boolean = false
)
