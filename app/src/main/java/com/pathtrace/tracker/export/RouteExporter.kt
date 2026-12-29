package com.pathtrace.tracker.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    GPX("gpx", "application/gpx+xml", "GPX"),
    GEOJSON("geojson", "application/geo+json", "GeoJSON"),
    CSV("csv", "text/csv", "CSV")
}

object RouteExporter {

    private fun isoUtc(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMs))
    }

    private fun escapeXml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun escapeJson(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")

    fun toGpx(session: TrackingSessionEntity, points: List<LocationPointEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<gpx version="1.1" creator="PathTrace Android" xmlns="http://www.topografix.com/GPX/1/1">""")
        sb.appendLine("  <metadata>")
        sb.appendLine("    <name>${escapeXml(session.title)}</name>")
        sb.appendLine("    <time>${isoUtc(session.startTimeUtcMs)}</time>")
        sb.appendLine("  </metadata>")
        sb.appendLine("  <trk>")
        sb.appendLine("    <name>${escapeXml(session.title)}</name>")
        sb.appendLine("    <trkseg>")
        for (p in points) {
            sb.appendLine("""      <trkpt lat="${p.latitude}" lon="${p.longitude}">""")
            p.altitudeMeters?.let { sb.appendLine("        <ele>$it</ele>") }
            sb.appendLine("        <time>${isoUtc(p.timestampUtcMs)}</time>")
            sb.appendLine("        <extensions>")
            sb.appendLine("          <accuracy_m>${p.accuracyMeters}</accuracy_m>")
            sb.appendLine("          <speed_mps>${p.speedMps}</speed_mps>")
            sb.appendLine("          <displacement_m>${p.displacementMeters}</displacement_m>")
            sb.appendLine("          <provider>${escapeXml(p.provider)}</provider>")
            sb.appendLine("        </extensions>")
            sb.appendLine("      </trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    fun toGeoJson(session: TrackingSessionEntity, points: List<LocationPointEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("{")
        sb.appendLine("""  "type": "FeatureCollection",""")
        sb.appendLine("""  "name": "${escapeJson(session.title)}",""")
        sb.appendLine("""  "features": [""")

        // Route LineString feature
        sb.appendLine("    {")
        sb.appendLine("""      "type": "Feature",""")
        sb.appendLine("""      "properties": {""")
        sb.appendLine("""        "sessionId": ${session.id},""")
        sb.appendLine("""        "title": "${escapeJson(session.title)}",""")
        sb.appendLine("""        "startTimeUtc": "${isoUtc(session.startTimeUtcMs)}",""")
        sb.appendLine("""        "totalDistanceMeters": ${session.totalDistanceMeters},""")
        sb.appendLine("""        "pointCount": ${points.size}""")
        sb.appendLine("      },")
        sb.appendLine("""      "geometry": {""")
        sb.appendLine("""        "type": "LineString",""")
        sb.append("""        "coordinates": [""")
        points.forEachIndexed { idx, p ->
            if (idx > 0) sb.append(", ")
            if (p.altitudeMeters != null) {
                sb.append("[${p.longitude}, ${p.latitude}, ${p.altitudeMeters}]")
            } else {
                sb.append("[${p.longitude}, ${p.latitude}]")
            }
        }
        sb.appendLine("]")
        sb.appendLine("      }")
        sb.append("    }")

        // Individual timestamped point features
        for (p in points) {
            sb.appendLine(",")
            sb.appendLine("    {")
            sb.appendLine("""      "type": "Feature",""")
            sb.appendLine("""      "properties": {""")
            sb.appendLine("""        "timestampUtcMs": ${p.timestampUtcMs},""")
            sb.appendLine("""        "timeUtc": "${isoUtc(p.timestampUtcMs)}",""")
            sb.appendLine("""        "accuracyMeters": ${p.accuracyMeters},""")
            sb.appendLine("""        "speedMps": ${p.speedMps},""")
            sb.appendLine("""        "bearingDegrees": ${p.bearingDegrees},""")
            sb.appendLine("""        "displacementMeters": ${p.displacementMeters},""")
            sb.appendLine("""        "provider": "${escapeJson(p.provider)}"""")
            sb.appendLine("      },")
            sb.appendLine("""      "geometry": {""")
            sb.appendLine("""        "type": "Point",""")
            sb.appendLine("""        "coordinates": [${p.longitude}, ${p.latitude}]""")
            sb.appendLine("      }")
            sb.append("    }")
        }

        sb.appendLine()
        sb.appendLine("  ]")
        sb.appendLine("}")
        return sb.toString()
    }

    fun toCsv(points: List<LocationPointEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("id,timestamp_utc_ms,time_utc_iso,elapsed_realtime_ns,latitude,longitude,altitude_m,accuracy_m,speed_mps,bearing_deg,displacement_m,provider")
        for (p in points) {
            val alt = p.altitudeMeters?.toString() ?: ""
            val safeProvider = p.provider.replace(",", ";")
            sb.appendLine(
                "${p.id},${p.timestampUtcMs},${isoUtc(p.timestampUtcMs)},${p.elapsedRealtimeNanos}," +
                    "${p.latitude},${p.longitude},$alt,${p.accuracyMeters},${p.speedMps}," +
                    "${p.bearingDegrees},${p.displacementMeters},$safeProvider"
            )
        }
        return sb.toString()
    }

    fun shareSession(
        context: Context,
        session: TrackingSessionEntity,
        points: List<LocationPointEntity>,
        format: ExportFormat
    ) {
        val content = when (format) {
            ExportFormat.GPX -> toGpx(session, points)
            ExportFormat.GEOJSON -> toGeoJson(session, points)
            ExportFormat.CSV -> toCsv(points)
        }

        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = session.title
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
            .ifEmpty { "session_${session.id}" }

        val file = File(exportDir, "${safeName}_${session.id}.${format.extension}")
        file.writeText(content, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${session.title} (${format.label})")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Export route as ${format.label}"))
    }
}
