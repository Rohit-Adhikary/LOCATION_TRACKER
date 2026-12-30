package com.pathtrace.tracker.analytics

import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.SavedPlaceEntity
import com.pathtrace.tracker.data.db.StayEpisodeEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.tracking.GeoMath
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SessionDetailStats(
    val sessionId: Long,
    val totalDistanceMeters: Double,
    val totalDurationMs: Long,
    val movingDurationMs: Long,
    val stoppedDurationMs: Long,
    val avgMovingSpeedMps: Float,
    val maxSpeedMps: Float,
    val elevationGainMeters: Double,
    val avgAccuracyMeters: Float,
    val bestAccuracyMeters: Float,
    val pointCount: Int,
    val cachedHitCount: Int
)

data class DailyTravelSummary(
    val dateKey: String,          // yyyy-MM-dd in local timezone
    val label: String,            // e.g. "Mon" / "30"
    val fullLabel: String,        // e.g. "30 Dec 2026"
    val totalDistanceMeters: Double,
    val movingDurationMs: Long,
    val stoppedDurationMs: Long,
    val sessionCount: Int,
    val stayCount: Int,
    val maxSpeedMps: Float,
    val pointCount: Int,
    val cachedHitCount: Int
) {
    val avgSpeedMps: Float
        get() = if (movingDurationMs >= 1_000L) {
            (totalDistanceMeters / (movingDurationMs / 1000.0)).toFloat()
        } else 0f
}

data class PlaceVisitAggregate(
    val key: String,
    val name: String,
    val isNamed: Boolean,
    val savedPlaceId: Long?,
    val centerLat: Double,
    val centerLon: Double,
    val visitCount: Int,
    val totalDurationMs: Long,
    val selectedDayDurationMs: Long,
    val lastVisitedUtcMs: Long
)

data class DerivedStay(
    val sessionId: Long?,
    val centerLat: Double,
    val centerLon: Double,
    val arrivedAtUtcMs: Long,
    val departedAtUtcMs: Long,
    val durationMs: Long,
    val sampleCount: Int
)

sealed class TimelineEntry(val sortTimeMs: Long) {
    data class Stay(
        val placeName: String,
        val isNamed: Boolean,
        val savedPlaceId: Long?,
        val centerLat: Double,
        val centerLon: Double,
        val arrivedAtUtcMs: Long,
        val departedAtUtcMs: Long,
        val durationMs: Long
    ) : TimelineEntry(arrivedAtUtcMs)

    data class Travel(
        val sessionId: Long,
        val title: String,
        val startTimeUtcMs: Long,
        val endTimeUtcMs: Long,
        val durationMs: Long,
        val distanceMeters: Double,
        val avgSpeedMps: Float,
        val maxSpeedMps: Float,
        val pointCount: Int
    ) : TimelineEntry(startTimeUtcMs)
}

object TravelAnalytics {

    private val dayPalette = listOf(
        "#0D9488", // Teal
        "#8B5CF6", // Violet
        "#F97316", // Orange
        "#0284C7", // Sky Blue
        "#10B981", // Emerald
        "#E11D48", // Rose
        "#EAB308", // Amber Gold
        "#6366F1"  // Indigo
    )

    /**
     * Returns a stable vibrant hex color for a given yyyy-MM-dd day key so each day's
     * path signature stands out on the map.
     */
    fun dayColorHex(dateKey: String): String {
        val hash = dateKey.hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) }
        return dayPalette[hash % dayPalette.size]
    }

    fun dayBoundsUtcMs(dateKey: String, timeZone: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        val cal = Calendar.getInstance(timeZone)
        cal.time = sdf.parse(dateKey) ?: Date()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return start to cal.timeInMillis
    }

    fun overlapDurationForDay(
        startMs: Long,
        endMs: Long,
        dateKey: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        if (endMs <= startMs) return 0L
        val (dayStart, dayEnd) = dayBoundsUtcMs(dateKey, timeZone)
        val clampedStart = maxOf(startMs, dayStart)
        val clampedEnd = minOf(endMs, dayEnd)
        return (clampedEnd - clampedStart).coerceAtLeast(0L)
    }

    fun listAllRecordedDateKeys(
        sessions: List<TrackingSessionEntity>,
        stays: List<DerivedStay>,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<String> {
        val keys = linkedSetOf<String>()
        keys.add(dateKeyOf(System.currentTimeMillis(), timeZone))
        sessions.forEach { keys.add(dateKeyOf(it.startTimeUtcMs, timeZone)) }
        stays.forEach {
            keys.add(dateKeyOf(it.arrivedAtUtcMs, timeZone))
            keys.add(dateKeyOf(it.departedAtUtcMs, timeZone))
        }
        return keys.sortedDescending()
    }

    fun dateKeyOf(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = timeZone
        return sdf.format(Date(epochMs))
    }

    fun shiftDateKey(dateKey: String, deltaDays: Int, timeZone: TimeZone = TimeZone.getDefault()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = timeZone
        val cal = Calendar.getInstance(timeZone)
        cal.time = sdf.parse(dateKey) ?: Date()
        cal.add(Calendar.DAY_OF_YEAR, deltaDays)
        return sdf.format(cal.time)
    }

    fun prettyDateLabel(dateKey: String, timeZone: TimeZone = TimeZone.getDefault()): String {
        val today = dateKeyOf(System.currentTimeMillis(), timeZone)
        val yesterday = shiftDateKey(today, -1, timeZone)
        if (dateKey == today) return "Today"
        if (dateKey == yesterday) return "Yesterday"
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        val fmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).apply { this.timeZone = timeZone }
        return fmt.format(parser.parse(dateKey) ?: Date())
    }

    /**
     * Computes rich per-session stats even for older sessions recorded before v2 counters existed.
     */
    fun computeSessionDetail(
        session: TrackingSessionEntity,
        points: List<LocationPointEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): SessionDetailStats {
        val endMs = if (session.isActive) nowMs else (session.endTimeUtcMs ?: points.lastOrNull()?.timestampUtcMs ?: session.startTimeUtcMs)
        val totalDurationMs = (endMs - session.startTimeUtcMs).coerceAtLeast(0L)

        var derivedMovingMs = 0L
        var derivedStoppedMs = 0L
        var elevationGain = 0.0
        var maxSpeed = session.maxSpeedMps
        var accSum = 0.0
        var bestAcc = Float.MAX_VALUE

        for (i in points.indices) {
            val p = points[i]
            if (p.speedMps > maxSpeed) maxSpeed = p.speedMps
            accSum += p.accuracyMeters
            if (p.accuracyMeters in 0.1f..bestAcc) bestAcc = p.accuracyMeters

            if (i > 0) {
                val prev = points[i - 1]
                val dtMs = (p.timestampUtcMs - prev.timestampUtcMs).coerceAtLeast(0L)
                // If user jumped more than 12m or speed >= 0.4 m/s, classify interval as moving
                val effectiveSpeed = if (dtMs > 0L) p.displacementMeters / (dtMs / 1000.0) else 0.0
                if (dtMs in 1L..300_000L) {
                    if (effectiveSpeed >= 0.4 || p.speedMps >= 0.4f) {
                        derivedMovingMs += dtMs
                    } else {
                        derivedStoppedMs += dtMs
                    }
                }
                val prevAlt = prev.altitudeMeters
                val curAlt = p.altitudeMeters
                if (prevAlt != null && curAlt != null && curAlt - prevAlt > 2.0) {
                    elevationGain += (curAlt - prevAlt)
                }
            }
        }

        val movingMs = maxOf(session.movingDurationMs, derivedMovingMs)
        val stoppedMs = maxOf(session.stoppedDurationMs, derivedStoppedMs)
            .coerceAtMost(totalDurationMs)
        val avgMovingSpeed = if (movingMs >= 1_000L) {
            (session.totalDistanceMeters / (movingMs / 1000.0)).toFloat()
        } else if (totalDurationMs >= 1_000L) {
            (session.totalDistanceMeters / (totalDurationMs / 1000.0)).toFloat()
        } else 0f

        return SessionDetailStats(
            sessionId = session.id,
            totalDistanceMeters = session.totalDistanceMeters,
            totalDurationMs = totalDurationMs,
            movingDurationMs = movingMs,
            stoppedDurationMs = stoppedMs,
            avgMovingSpeedMps = avgMovingSpeed,
            maxSpeedMps = maxSpeed,
            elevationGainMeters = elevationGain,
            avgAccuracyMeters = if (points.isNotEmpty()) (accSum / points.size).toFloat() else 0f,
            bestAccuracyMeters = if (bestAcc == Float.MAX_VALUE) 0f else bestAcc,
            pointCount = points.size,
            cachedHitCount = session.cachedHitCount
        )
    }

    /**
     * Retroactively detects stay episodes from recorded points (handy for imported or pre-v2 sessions).
     */
    fun deriveStaysFromPoints(
        points: List<LocationPointEntity>,
        stayRadiusMeters: Float = 45f,
        minStayDurationMs: Long = 120_000L
    ): List<DerivedStay> {
        if (points.size < 2) return emptyList()
        val sorted = points.sortedBy { it.timestampUtcMs }
        val result = mutableListOf<DerivedStay>()

        var clusterStart = 0
        var anchorLat = sorted[0].latitude
        var anchorLon = sorted[0].longitude

        fun flushCluster(endIdxExclusive: Int) {
            val count = endIdxExclusive - clusterStart
            if (count < 2) return
            val arrived = sorted[clusterStart].timestampUtcMs
            val departed = sorted[endIdxExclusive - 1].timestampUtcMs
            val dur = departed - arrived
            if (dur >= minStayDurationMs) {
                var sumLat = 0.0
                var sumLon = 0.0
                for (k in clusterStart until endIdxExclusive) {
                    sumLat += sorted[k].latitude
                    sumLon += sorted[k].longitude
                }
                result.add(
                    DerivedStay(
                        sessionId = sorted[clusterStart].sessionId,
                        centerLat = sumLat / count,
                        centerLon = sumLon / count,
                        arrivedAtUtcMs = arrived,
                        departedAtUtcMs = departed,
                        durationMs = dur,
                        sampleCount = count
                    )
                )
            }
        }

        for (i in 1 until sorted.size) {
            val p = sorted[i]
            val sameSession = p.sessionId == sorted[clusterStart].sessionId
            val dist = GeoMath.distanceMeters(anchorLat, anchorLon, p.latitude, p.longitude)
            if (sameSession && dist <= stayRadiusMeters) {
                // Keep growing cluster
            } else {
                flushCluster(i)
                clusterStart = i
                anchorLat = p.latitude
                anchorLon = p.longitude
            }
        }
        flushCluster(sorted.size)
        return result
    }

    /**
     * Combines persisted live stay episodes (deduplicating repeated snapshots that share
     * the same sessionId + arrivedAtUtcMs by keeping the longest duration) with retroactive
     * stays for older sessions that lack stay rows.
     */
    fun combineStays(
        persistedStays: List<StayEpisodeEntity>,
        allPoints: List<LocationPointEntity>
    ): List<DerivedStay> {
        val dedupedPersisted = persistedStays
            .groupBy { "${it.sessionId ?: "gap"}-${it.arrivedAtUtcMs}" }
            .values
            .mapNotNull { group -> group.maxByOrNull { maxOf(it.durationMs, (it.departedAtUtcMs - it.arrivedAtUtcMs).coerceAtLeast(0L)) } }

        val persistedSessionIds = dedupedPersisted.mapNotNull { it.sessionId }.toSet()
        val combined = dedupedPersisted.map {
            DerivedStay(
                sessionId = it.sessionId,
                centerLat = it.centerLat,
                centerLon = it.centerLon,
                arrivedAtUtcMs = it.arrivedAtUtcMs,
                departedAtUtcMs = it.departedAtUtcMs,
                durationMs = it.durationMs.coerceAtLeast((it.departedAtUtcMs - it.arrivedAtUtcMs).coerceAtLeast(0L)),
                sampleCount = it.sampleCount
            )
        }.toMutableList()

        val legacyPoints = allPoints.filter { it.sessionId !in persistedSessionIds }
        if (legacyPoints.isNotEmpty()) {
            combined.addAll(deriveStaysFromPoints(legacyPoints))
        }
        return combined.sortedByDescending { it.arrivedAtUtcMs }
    }

    fun matchPlace(
        lat: Double,
        lon: Double,
        savedPlaces: List<SavedPlaceEntity>
    ): SavedPlaceEntity? {
        return savedPlaces
            .map { it to GeoMath.distanceMeters(it.centerLat, it.centerLon, lat, lon) }
            .filter { (place, dist) -> dist <= place.radiusMeters + 25f }
            .minByOrNull { it.second }
            ?.first
    }

    fun aggregatePlaceVisits(
        stays: List<DerivedStay>,
        savedPlaces: List<SavedPlaceEntity>,
        selectedDateKey: String,
        clusterRadiusMeters: Float = 65f,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<PlaceVisitAggregate> {
        data class Bucket(
            val savedPlace: SavedPlaceEntity?,
            var latSum: Double,
            var lonSum: Double,
            var count: Int,
            var totalMs: Long,
            var selectedDayMs: Long,
            var lastUtcMs: Long
        ) {
            val lat get() = savedPlace?.centerLat ?: (latSum / count)
            val lon get() = savedPlace?.centerLon ?: (lonSum / count)
        }

        val buckets = mutableListOf<Bucket>()

        for (stay in stays.sortedBy { it.arrivedAtUtcMs }) {
            val matchedPlace = matchPlace(stay.centerLat, stay.centerLon, savedPlaces)
            val dayMs = overlapDurationForDay(stay.arrivedAtUtcMs, stay.departedAtUtcMs, selectedDateKey, timeZone)

            val bucket = if (matchedPlace != null) {
                buckets.find { it.savedPlace?.id == matchedPlace.id }
            } else {
                buckets.find {
                    it.savedPlace == null &&
                        GeoMath.distanceMeters(it.lat, it.lon, stay.centerLat, stay.centerLon) <= clusterRadiusMeters
                }
            }

            if (bucket != null) {
                bucket.latSum += stay.centerLat
                bucket.lonSum += stay.centerLon
                bucket.count += 1
                bucket.totalMs += stay.durationMs
                bucket.selectedDayMs += dayMs
                bucket.lastUtcMs = maxOf(bucket.lastUtcMs, stay.departedAtUtcMs)
            } else {
                buckets.add(
                    Bucket(
                        savedPlace = matchedPlace,
                        latSum = stay.centerLat,
                        lonSum = stay.centerLon,
                        count = 1,
                        totalMs = stay.durationMs,
                        selectedDayMs = dayMs,
                        lastUtcMs = stay.departedAtUtcMs
                    )
                )
            }
        }

        var unnamedIndex = 1
        return buckets
            .sortedByDescending { it.totalMs }
            .map { b ->
                val isNamed = b.savedPlace != null
                val name = b.savedPlace?.name ?: "Place #${unnamedIndex++}"
                PlaceVisitAggregate(
                    key = b.savedPlace?.remoteId ?: "${"%.4f".format(Locale.US, b.lat)},${"%.4f".format(Locale.US, b.lon)}",
                    name = name,
                    isNamed = isNamed,
                    savedPlaceId = b.savedPlace?.id,
                    centerLat = b.lat,
                    centerLon = b.lon,
                    visitCount = b.count,
                    totalDurationMs = b.totalMs,
                    selectedDayDurationMs = b.selectedDayMs,
                    lastVisitedUtcMs = b.lastUtcMs
                )
            }
    }

    fun buildDailySummaries(
        sessions: List<TrackingSessionEntity>,
        allPoints: List<LocationPointEntity>,
        stays: List<DerivedStay>,
        endDateKey: String,
        daysCount: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<DailyTravelSummary> {
        val pointsBySession = allPoints.groupBy { it.sessionId }
        val dayParser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        val shortDayFmt = SimpleDateFormat("EEE", Locale.getDefault()).apply { this.timeZone = timeZone }
        val fullFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).apply { this.timeZone = timeZone }

        val sessionsByDate = sessions.groupBy { dateKeyOf(it.startTimeUtcMs, timeZone) }

        return ((daysCount - 1) downTo 0).map { offset ->
            val key = shiftDateKey(endDateKey, -offset, timeZone)
            val parsedDate = dayParser.parse(key) ?: Date()
            val daySessions = sessionsByDate[key].orEmpty()
            val overlappingStays = stays.mapNotNull { st ->
                val ov = overlapDurationForDay(st.arrivedAtUtcMs, st.departedAtUtcMs, key, timeZone)
                if (ov > 0L) ov else null
            }

            var distance = 0.0
            var movingMs = 0L
            val stoppedMsFromStays = overlappingStays.sum()
            var stoppedMsFromSessions = 0L
            var maxSpeed = 0f
            var pointCount = 0
            var cachedHits = 0

            for (s in daySessions) {
                val stats = computeSessionDetail(s, pointsBySession[s.id].orEmpty())
                distance += stats.totalDistanceMeters
                movingMs += stats.movingDurationMs
                stoppedMsFromSessions += stats.stoppedDurationMs
                maxSpeed = maxOf(maxSpeed, stats.maxSpeedMps)
                pointCount += stats.pointCount
                cachedHits += stats.cachedHitCount
            }

            DailyTravelSummary(
                dateKey = key,
                label = shortDayFmt.format(parsedDate),
                fullLabel = fullFmt.format(parsedDate),
                totalDistanceMeters = distance,
                movingDurationMs = movingMs,
                stoppedDurationMs = maxOf(stoppedMsFromStays, stoppedMsFromSessions),
                sessionCount = daySessions.size,
                stayCount = overlappingStays.size,
                maxSpeedMps = maxSpeed,
                pointCount = pointCount,
                cachedHitCount = cachedHits
            )
        }
    }

    fun buildDayTimeline(
        dateKey: String,
        sessions: List<TrackingSessionEntity>,
        allPoints: List<LocationPointEntity>,
        stays: List<DerivedStay>,
        savedPlaces: List<SavedPlaceEntity>,
        placeAggregates: List<PlaceVisitAggregate>,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<TimelineEntry> {
        val pointsBySession = allPoints.groupBy { it.sessionId }
        val entries = mutableListOf<TimelineEntry>()

        for (s in sessions) {
            if (dateKeyOf(s.startTimeUtcMs, timeZone) == dateKey) {
                val pts = pointsBySession[s.id].orEmpty()
                val detail = computeSessionDetail(s, pts)
                entries.add(
                    TimelineEntry.Travel(
                        sessionId = s.id,
                        title = s.title,
                        startTimeUtcMs = s.startTimeUtcMs,
                        endTimeUtcMs = s.endTimeUtcMs ?: pts.lastOrNull()?.timestampUtcMs ?: s.startTimeUtcMs,
                        durationMs = detail.totalDurationMs,
                        distanceMeters = detail.totalDistanceMeters,
                        avgSpeedMps = detail.avgMovingSpeedMps,
                        maxSpeedMps = detail.maxSpeedMps,
                        pointCount = detail.pointCount
                    )
                )
            }
        }

        val (dayStart, dayEnd) = dayBoundsUtcMs(dateKey, timeZone)
        for (stay in stays) {
            val overlapMs = overlapDurationForDay(stay.arrivedAtUtcMs, stay.departedAtUtcMs, dateKey, timeZone)
            if (overlapMs > 0L) {
                val saved = matchPlace(stay.centerLat, stay.centerLon, savedPlaces)
                val fallbackAgg = placeAggregates.minByOrNull {
                    GeoMath.distanceMeters(it.centerLat, it.centerLon, stay.centerLat, stay.centerLon)
                }
                val label = saved?.name ?: fallbackAgg?.name ?: "Stopped Location"
                entries.add(
                    TimelineEntry.Stay(
                        placeName = label,
                        isNamed = saved != null,
                        savedPlaceId = saved?.id,
                        centerLat = stay.centerLat,
                        centerLon = stay.centerLon,
                        arrivedAtUtcMs = maxOf(stay.arrivedAtUtcMs, dayStart),
                        departedAtUtcMs = minOf(stay.departedAtUtcMs, dayEnd),
                        durationMs = overlapMs
                    )
                )
            }
        }

        return entries.sortedBy { it.sortTimeMs }
    }
}
