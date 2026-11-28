package com.example.engine.convert

import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxRecording
import com.example.engine.common.IsoTimestampParser
import java.util.Locale

/**
 * Text exporters for loaded recordings. Missing values are written as empty cells, never as 0.
 * Note: GPX recordings keep decimated render points above a size limit, so exports contain the
 * points held in memory (see GpxTrack.totalRawPointCount for the original count).
 */
object TrackExporter {

    const val FLIGHT_CSV_HEADER =
        "track,callsign,aircraft_type,time_s,time_utc,latitude,longitude,altitude_m_msl," +
            "ground_speed_kt_calc,track_deg_calc,vertical_speed_fpm,recorded_tas_kt,recorded_ias_kt,recorded_mach,recorded_heading_deg"

    const val GPX_CSV_HEADER =
        "track,segment,time_s,time_utc,latitude,longitude,elevation_m,ground_speed_kt_calc,track_deg_calc"

    fun flightToCsv(flight: FlightRecording): String = StringBuilder().also { flightToCsv(flight, it) }.toString()

    fun flightToCsv(flight: FlightRecording, sb: Appendable) {
        sb.append(FLIGHT_CSV_HEADER).append('\n')
        for (t in flight.tracks) {
            for (s in t.samples) {
                val utc = flight.referenceTimeEpochMs?.let { IsoTimestampParser.formatUtc(it + (s.timestampSeconds * 1000.0).toLong()) }
                sb.append(csv(t.id)).append(',').append(csv(t.callsign)).append(',').append(csv(t.aircraftType)).append(',')
                    .append(f(s.timestampSeconds, 3)).append(',').append(utc.orEmpty()).append(',')
                    .append(f(s.latitude, 8)).append(',').append(f(s.longitude, 8)).append(',')
                    .append(f(s.altitudeMeters, 2)).append(',')
                    .append(f(s.groundSpeedKnots, 2)).append(',').append(f(s.calculatedTrackDeg, 2)).append(',')
                    .append(f(s.verticalSpeedFpm, 1)).append(',')
                    .append(f(s.recordedTasKnots, 2)).append(',').append(f(s.recordedIasKnots, 2)).append(',')
                    .append(f(s.recordedMach, 4)).append(',').append(f(s.recordedHeadingDeg, 2)).append('\n')
            }
        }
    }

    fun gpxToCsv(gpx: GpxRecording): String = StringBuilder().also { gpxToCsv(gpx, it) }.toString()

    fun gpxToCsv(gpx: GpxRecording, sb: Appendable) {
        sb.append(GPX_CSV_HEADER).append('\n')
        for (t in gpx.tracks) {
            for (p in t.points) {
                sb.append(csv(t.name)).append(',').append(p.segmentIndex.toString()).append(',')
                    .append(f(p.relativeSeconds, 3)).append(',')
                    .append(p.epochMillis?.let { IsoTimestampParser.formatUtc(it) }.orEmpty()).append(',')
                    .append(f(p.latitude, 8)).append(',').append(f(p.longitude, 8)).append(',')
                    .append(f(p.elevationMeters, 2)).append(',')
                    .append(f(p.calculatedGroundSpeedKnots, 2)).append(',').append(f(p.calculatedTrackDeg, 2)).append('\n')
            }
        }
    }

    fun gpxToGpx(gpx: GpxRecording): String = StringBuilder().also { gpxToGpx(gpx, it) }.toString()

    fun gpxToGpx(gpx: GpxRecording, sb: Appendable) {
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"FlightScope\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("<metadata><name>").append(xml(gpx.title)).append("</name></metadata>\n")
        for (w in gpx.waypoints) {
            sb.append("<wpt lat=\"").append(f(w.latitude, 8)).append("\" lon=\"").append(f(w.longitude, 8)).append("\">")
            w.elevationMeters?.let { sb.append("<ele>").append(f(it, 2)).append("</ele>") }
            w.epochMillis?.let { sb.append("<time>").append(IsoTimestampParser.formatUtc(it)).append("</time>") }
            sb.append("<name>").append(xml(w.name)).append("</name></wpt>\n")
        }
        for (t in gpx.tracks) {
            val isRoute = t.kind == com.example.domain.model.GpxTrackKind.ROUTE
            val outer = if (isRoute) "rte" else "trk"
            val pt = if (isRoute) "rtept" else "trkpt"
            sb.append('<').append(outer).append("><name>").append(xml(t.name)).append("</name>")
            var seg = Int.MIN_VALUE
            for (p in t.points) {
                if (!isRoute && p.segmentIndex != seg) {
                    if (seg != Int.MIN_VALUE) sb.append("</trkseg>")
                    sb.append("<trkseg>")
                    seg = p.segmentIndex
                }
                sb.append('<').append(pt).append(" lat=\"").append(f(p.latitude, 8)).append("\" lon=\"").append(f(p.longitude, 8)).append("\">")
                p.elevationMeters?.let { sb.append("<ele>").append(f(it, 2)).append("</ele>") }
                p.epochMillis?.let { sb.append("<time>").append(IsoTimestampParser.formatUtc(it)).append("</time>") }
                sb.append("</").append(pt).append(">\n")
            }
            if (!isRoute && seg != Int.MIN_VALUE) sb.append("</trkseg>")
            sb.append("</").append(outer).append(">\n")
        }
        sb.append("</gpx>\n")
    }

    private fun f(v: Double?, digits: Int): String =
        if (v == null || !v.isFinite()) "" else String.format(Locale.US, "%.${digits}f", v)

    /** Quotes CSV cells and neutralizes spreadsheet formula injection from untrusted names. */
    private fun csv(raw: String): String {
        val s = if (raw.isNotEmpty() && raw[0] in "=+-@\t\r") "'$raw" else raw
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
