package com.pathtrace.tracker

import com.pathtrace.tracker.analytics.TravelAnalytics
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.SavedPlaceEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class TravelAnalyticsTest {

    private val tz = TimeZone.getTimeZone("Asia/Dhaka")

    @Test
    fun derivesStayEpisodesAndMatchesNamedPlace() {
        val base = 1_767_000_000_000L
        val points = listOf(
            LocationPointEntity(id = 1, sessionId = 1, latitude = 23.8103, longitude = 90.4125, altitudeMeters = 10.0, accuracyMeters = 6f, speedMps = 0f, bearingDegrees = 0f, displacementMeters = 0f, timestampUtcMs = base, elapsedRealtimeNanos = 1L, provider = "fused:gps"),
            LocationPointEntity(id = 2, sessionId = 1, latitude = 23.81035, longitude = 90.41252, altitudeMeters = 10.0, accuracyMeters = 6f, speedMps = 0f, bearingDegrees = 0f, displacementMeters = 6f, timestampUtcMs = base + 180_000L, elapsedRealtimeNanos = 2L, provider = "fused:gps"),
            LocationPointEntity(id = 3, sessionId = 1, latitude = 23.8150, longitude = 90.4200, altitudeMeters = 12.0, accuracyMeters = 6f, speedMps = 5f, bearingDegrees = 45f, displacementMeters = 900f, timestampUtcMs = base + 360_000L, elapsedRealtimeNanos = 3L, provider = "fused:gps")
        )
        val home = SavedPlaceEntity(id = 10, name = "Home", centerLat = 23.8103, centerLon = 90.4125, radiusMeters = 50f)

        val stays = TravelAnalytics.deriveStaysFromPoints(points, stayRadiusMeters = 45f, minStayDurationMs = 120_000L)
        assertEquals(1, stays.size)
        assertEquals(180_000L, stays[0].durationMs)

        val dayKey = TravelAnalytics.dateKeyOf(base, tz)
        val agg = TravelAnalytics.aggregatePlaceVisits(stays, listOf(home), dayKey, timeZone = tz)
        assertEquals(1, agg.size)
        assertEquals("Home", agg[0].name)
        assertTrue(agg[0].isNamed)
        assertEquals(1, agg[0].visitCount)
    }

    @Test
    fun computesDailySummaryAndTimelineCorrectly() {
        val base = 1_767_000_000_000L
        val session = TrackingSessionEntity(
            id = 1L,
            title = "Morning Commute",
            startTimeUtcMs = base,
            endTimeUtcMs = base + 600_000L,
            totalDistanceMeters = 1_500.0,
            movingDurationMs = 300_000L,
            stoppedDurationMs = 300_000L,
            maxSpeedMps = 8f,
            pointCount = 2,
            cachedHitCount = 12,
            isActive = false
        )
        val points = listOf(
            LocationPointEntity(id = 1, sessionId = 1, latitude = 23.8103, longitude = 90.4125, altitudeMeters = 10.0, accuracyMeters = 5f, speedMps = 0f, bearingDegrees = 0f, displacementMeters = 0f, timestampUtcMs = base, elapsedRealtimeNanos = 1L, provider = "fused:gps"),
            LocationPointEntity(id = 2, sessionId = 1, latitude = 23.8203, longitude = 90.4225, altitudeMeters = 15.0, accuracyMeters = 7f, speedMps = 5f, bearingDegrees = 30f, displacementMeters = 1500f, timestampUtcMs = base + 300_000L, elapsedRealtimeNanos = 2L, provider = "fused:gps")
        )
        val dayKey = TravelAnalytics.dateKeyOf(base, tz)
        val summaries = TravelAnalytics.buildDailySummaries(listOf(session), points, emptyList(), dayKey, daysCount = 7, timeZone = tz)
        assertEquals(7, summaries.size)
        val today = summaries.last()
        assertEquals(1_500.0, today.totalDistanceMeters, 0.01)
        assertEquals(12, today.cachedHitCount)
        assertEquals(1, today.sessionCount)
    }

    @Test
    fun deduplicatesRepeatedStaySnapshotsKeepingLongest() {
        val arrived = 1_798_632_186_843L
        val s1 = StayEpisodeEntity(id = 1, sessionId = 2L, centerLat = 23.0, centerLon = 89.8, arrivedAtUtcMs = arrived, departedAtUtcMs = arrived + 180_000L, durationMs = 180_000L)
        val s2 = StayEpisodeEntity(id = 2, sessionId = 2L, centerLat = 23.0, centerLon = 89.8, arrivedAtUtcMs = arrived, departedAtUtcMs = arrived + 900_000L, durationMs = 900_000L)
        val combined = TravelAnalytics.combineStays(listOf(s1, s2), emptyList())
        assertEquals(1, combined.size)
        assertEquals(900_000L, combined[0].durationMs)
    }

    @Test
    fun splitsOvernightStayDurationAcrossBothDays() {
        // 2026-12-30 23:30:00 Asia/Dhaka (UTC+6) -> 2026-12-31 08:00:00 Asia/Dhaka
        val (day1Start, day1End) = TravelAnalytics.dayBoundsUtcMs("2026-12-30", tz)
        val stayStart = day1End - (30 * 60_000L)
        val stayEnd = day1End + (8 * 3_600_000L)
        assertTrue(stayStart > day1Start)
        assertEquals(30 * 60_000L, TravelAnalytics.overlapDurationForDay(stayStart, stayEnd, "2026-12-30", tz))
        assertEquals(8 * 3_600_000L, TravelAnalytics.overlapDurationForDay(stayStart, stayEnd, "2026-12-31", tz))
    }

    @Test
    fun dayColorHexIsStableHex() {
        val c1 = TravelAnalytics.dayColorHex("2026-12-30")
        val c2 = TravelAnalytics.dayColorHex("2026-12-30")
        assertEquals(c1, c2)
        assertTrue(c1.startsWith("#") && c1.length == 7)
    }
}
