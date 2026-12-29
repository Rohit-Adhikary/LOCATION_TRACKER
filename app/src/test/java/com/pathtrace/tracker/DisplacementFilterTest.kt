package com.pathtrace.tracker

import com.pathtrace.tracker.data.TrackingConfig
import com.pathtrace.tracker.tracking.DisplacementFilter
import com.pathtrace.tracker.tracking.FilterDecision
import com.pathtrace.tracker.tracking.LocationSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplacementFilterTest {

    private val filter = DisplacementFilter(
        TrackingConfig(
            minDisplacementMeters = 10f,
            minIntervalMs = 3_000L,
            maxAccuracyMeters = 25f,
            maxRealisticSpeedMps = 120f
        )
    )

    private fun sample(
        lat: Double,
        lon: Double,
        accuracy: Float = 8f,
        timeMs: Long = 1_700_000_000_000L,
        elapsedSec: Long = 100L
    ) = LocationSample(
        latitude = lat,
        longitude = lon,
        altitudeMeters = 10.0,
        accuracyMeters = accuracy,
        speedMps = 1.5f,
        bearingDegrees = 0f,
        timestampUtcMs = timeMs,
        elapsedRealtimeNanos = elapsedSec * 1_000_000_000L,
        provider = "fused:gps"
    )

    @Test
    fun acceptsFirstValidPointWithZeroDisplacement() {
        val result = filter.evaluate(null, sample(23.8103, 90.4125))
        assertTrue(result is FilterDecision.Accept)
        assertEquals(0f, (result as FilterDecision.Accept).displacementMeters, 0.01f)
    }

    @Test
    fun rejectsLowAccuracyFix() {
        val result = filter.evaluate(null, sample(23.8103, 90.4125, accuracy = 60f))
        assertTrue(result is FilterDecision.Reject)
    }

    @Test
    fun rejectsStationaryJitterBelowThreshold() {
        val p1 = sample(23.810300, 90.412500, elapsedSec = 100L)
        // ~2 meters north
        val p2 = sample(23.810318, 90.412500, elapsedSec = 105L)
        val result = filter.evaluate(p1, p2)
        assertTrue(result is FilterDecision.Reject)
    }

    @Test
    fun acceptsRealDisplacementAboveThreshold() {
        val p1 = sample(23.810300, 90.412500, elapsedSec = 100L)
        // ~55 meters north
        val p2 = sample(23.810800, 90.412500, elapsedSec = 120L)
        val result = filter.evaluate(p1, p2)
        assertTrue(result is FilterDecision.Accept)
        val disp = (result as FilterDecision.Accept).displacementMeters
        assertTrue("Expected ~55m displacement, got $disp", disp in 45f..65f)
    }

    @Test
    fun rejectsUnrealisticTeleportSpike() {
        val p1 = sample(23.810300, 90.412500, elapsedSec = 100L)
        // ~5.5 km jump in 2 seconds
        val p2 = sample(23.860300, 90.412500, elapsedSec = 102L)
        val result = filter.evaluate(p1, p2)
        assertTrue(result is FilterDecision.Reject)
    }
}
