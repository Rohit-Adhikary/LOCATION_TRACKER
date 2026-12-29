package com.pathtrace.tracker.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {

    fun formatDistance(meters: Double): String {
        return if (meters >= 1000.0) {
            String.format(Locale.US, "%.2f km", meters / 1000.0)
        } else {
            String.format(Locale.US, "%.0f m", meters)
        }
    }

    fun formatSpeed(speedMps: Float): String {
        val kmh = (speedMps * 3.6f).coerceAtLeast(0f)
        return String.format(Locale.US, "%.1f km/h", kmh)
    }

    fun formatAccuracy(accuracyMeters: Float?): String {
        return if (accuracyMeters == null || accuracyMeters <= 0f) {
            "—"
        } else {
            String.format(Locale.US, "±%.0f m", accuracyMeters)
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDateTimeLocal(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.getDefault())
        return sdf.format(Date(epochMs))
    }

    fun formatTimeOnlyLocal(epochMs: Long): String {
        val sdf = SimpleDateFormat("hh:mm:ss a", Locale.getDefault())
        return sdf.format(Date(epochMs))
    }

    fun formatSessionTitleDate(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        return sdf.format(Date(epochMs))
    }

    fun formatCoord(value: Double): String = String.format(Locale.US, "%.6f", value)
}
