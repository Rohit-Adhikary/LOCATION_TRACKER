package com.pathtrace.tracker.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "saved_places",
    indices = [Index(value = ["remoteId"], unique = true)]
)
data class SavedPlaceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val remoteId: String = UUID.randomUUID().toString(),
    val name: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusMeters: Float = 50f,
    val createdAtUtcMs: Long = System.currentTimeMillis(),
    val updatedAtUtcMs: Long = System.currentTimeMillis(),
    val isSynced: Boolean = false
)
