package com.pathtrace.tracker.tracking

import com.pathtrace.tracker.data.TrackingConfig

sealed class FilterDecision {
    data class Accept(val displacementMeters: Float) : FilterDecision()
    data class Reject(val reason: String) : FilterDecision()
}

/**
 * Filters raw GPS/network samples to reduce indoor jitter, low-accuracy fixes,
 * and impossible teleport spikes while tracking real displacement accurately.
 */
class DisplacementFilter(private val config: TrackingConfig) {

    fun evaluate(previous: LocationSample?, candidate: LocationSample): FilterDecision {
        // Basic coordinate sanity check
        if (candidate.latitude !in -90.0..90.0 || candidate.longitude !in -180.0..180.0) {
            return FilterDecision.Reject("invalid_coords")
        }
        if (candidate.latitude == 0.0 && candidate.longitude == 0.0) {
            return FilterDecision.Reject("null_island")
        }

        // Reject noisy fixes beyond accuracy threshold
        if (candidate.accuracyMeters <= 0f || candidate.accuracyMeters > config.maxAccuracyMeters) {
            return FilterDecision.Reject("low_accuracy_${candidate.accuracyMeters.toInt()}m")
        }

        // Always accept the first valid point of a session
        if (previous == null) {
            return FilterDecision.Accept(displacementMeters = 0f)
        }

        // Ignore duplicate/out-of-order timestamps when monotonic clock is valid
        if (candidate.elapsedRealtimeNanos > 0L &&
            previous.elapsedRealtimeNanos > 0L &&
            candidate.elapsedRealtimeNanos <= previous.elapsedRealtimeNanos
        ) {
            return FilterDecision.Reject("stale_fix")
        }

        val distance = GeoMath.distanceMeters(
            previous.latitude,
            previous.longitude,
            candidate.latitude,
            candidate.longitude
        )

        // Ignore micro-jitter smaller than minimum displacement threshold
        if (distance < config.minDisplacementMeters) {
            return FilterDecision.Reject("below_displacement_${distance.toInt()}m")
        }

        // Compute elapsed seconds between previous accepted fix and candidate
        val elapsedSec = if (candidate.elapsedRealtimeNanos > previous.elapsedRealtimeNanos &&
            previous.elapsedRealtimeNanos > 0L
        ) {
            (candidate.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000.0
        } else {
            ((candidate.timestampUtcMs - previous.timestampUtcMs) / 1000.0).coerceAtLeast(0.0)
        }

        // Reject unrealistic teleport spikes (short gap with extreme implied speed)
        if (elapsedSec in 0.5..120.0) {
            val impliedSpeedMps = distance / elapsedSec
            if (impliedSpeedMps > config.maxRealisticSpeedMps) {
                return FilterDecision.Reject("spike_${impliedSpeedMps.toInt()}mps")
            }
        }

        return FilterDecision.Accept(displacementMeters = distance.toFloat())
    }
}
