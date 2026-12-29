package com.pathtrace.tracker.tracking

import android.location.Location
import android.os.Build

data class LocationSample(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val speedMps: Float,
    val bearingDegrees: Float,
    val timestampUtcMs: Long,
    val elapsedRealtimeNanos: Long,
    val provider: String
) {
    companion object {
        fun fromAndroidLocation(location: Location, sourceLabel: String): LocationSample {
            val accuracy = if (location.hasAccuracy()) location.accuracy else 999f
            val speed = if (location.hasSpeed()) location.speed else 0f
            val bearing = if (location.hasBearing()) location.bearing else 0f
            val altitude = if (location.hasAltitude()) location.altitude else null
            val providerName = location.provider?.takeIf { it.isNotBlank() } ?: sourceLabel
            val timeMs = if (location.time > 0L) location.time else System.currentTimeMillis()
            val elapsedNanos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && location.elapsedRealtimeNanos > 0L) {
                location.elapsedRealtimeNanos
            } else {
                android.os.SystemClock.elapsedRealtimeNanos()
            }
            return LocationSample(
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMeters = altitude,
                accuracyMeters = accuracy,
                speedMps = speed,
                bearingDegrees = bearing,
                timestampUtcMs = timeMs,
                elapsedRealtimeNanos = elapsedNanos,
                provider = "$sourceLabel:$providerName"
            )
        }
    }
}
