package com.pathtrace.tracker

import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.export.RouteExporter
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteExporterTest {

    private val session = TrackingSessionEntity(
        id = 1L,
        title = "Morning Walk & Park",
        startTimeUtcMs = 1_700_000_000_000L,
        totalDistanceMeters = 120.5,
        pointCount = 2,
        isActive = false
    )

    private val points = listOf(
        LocationPointEntity(
            id = 1L,
            sessionId = 1L,
            latitude = 23.8103,
            longitude = 90.4125,
            altitudeMeters = 12.0,
            accuracyMeters = 6f,
            speedMps = 1.2f,
            bearingDegrees = 90f,
            displacementMeters = 0f,
            timestampUtcMs = 1_700_000_000_000L,
            elapsedRealtimeNanos = 100_000_000_000L,
            provider = "fused:gps"
        ),
        LocationPointEntity(
            id = 2L,
            sessionId = 1L,
            latitude = 23.8113,
            longitude = 90.4128,
            altitudeMeters = 12.5,
            accuracyMeters = 5f,
            speedMps = 1.4f,
            bearingDegrees = 15f,
            displacementMeters = 115.2f,
            timestampUtcMs = 1_700_000_060_000L,
            elapsedRealtimeNanos = 160_000_000_000L,
            provider = "fused:gps"
        )
    )

    @Test
    fun exportsValidGpxWithEscapedTitle() {
        val gpx = RouteExporter.toGpx(session, points)
        assertTrue(gpx.contains("<gpx version=\"1.1\""))
        assertTrue(gpx.contains("Morning Walk &amp; Park"))
        assertTrue(gpx.contains("lat=\"23.8103\" lon=\"90.4125\""))
        assertTrue(gpx.contains("<displacement_m>115.2</displacement_m>"))
    }

    @Test
    fun exportsGeoJsonWithLineStringAndPoints() {
        val json = RouteExporter.toGeoJson(session, points)
        assertTrue(json.contains("\"type\": \"FeatureCollection\""))
        assertTrue(json.contains("\"type\": \"LineString\""))
        assertTrue(json.contains("[90.4125, 23.8103, 12.0]"))
        assertTrue(json.contains("\"type\": \"Point\""))
    }

    @Test
    fun exportsCsvWithHeaderAndRows() {
        val csv = RouteExporter.toCsv(points)
        val lines = csv.trim().lines()
        assertTrue(lines.size == 3)
        assertTrue(lines[0].startsWith("id,timestamp_utc_ms,time_utc_iso"))
        assertTrue(lines[2].contains("115.2,fused:gps"))
    }
}
