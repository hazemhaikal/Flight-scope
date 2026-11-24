package com.example.engine.gpx

import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrack
import com.example.domain.model.GpxTrackKind
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.GpxWaypoint
import com.example.engine.common.IsoTimestampParser
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming GPX 1.0 & 1.1 parser backed by SAXParser.
 * - Supports multiple <trk> tracks (with <trkseg> preservation), <rte>/<rtept> routes,
 *   and standalone <wpt> waypoints.
 * - Handles 10k-100k+ GPX points in a single-pass O(n) assembly with smart decimation
 *   above [MAX_RENDER_POINTS] while computing exact distance & elevation bounds across all raw points.
 * - Strictly separates MEASURED fields (lat, lon, elevation, timestamp) from CALCULATED fields
 *   (ground speed, track direction), returning null when insufficient timestamped points exist.
 */
class GpxParser {

    fun canParse(fileName: String): Boolean {
        return fileName.lowercase(Locale.US).endsWith(".gpx")
    }

    fun parse(
        inputStream: InputStream,
        fileName: String,
        fileSizeBytes: Long,
        recordingId: String
    ): Result<GpxRecording> = runCatching {
        val buffered = BufferedInputStream(inputStream, 64 * 1024)
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching {
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
        }
        val saxParser = factory.newSAXParser()

        var gpxVersion = "1.1"
        var metadataTitle = ""
        val parsedTracks = mutableListOf<GpxTrack>()
        val parsedWaypoints = mutableListOf<GpxWaypoint>()

        // Current track/route accumulator
        var inMetadata = false
        var inTrack = false
        var currentTrackName = ""
        var currentSegmentIndex = -1
        var rawPointsInTrack = ArrayList<RawGpxPoint>(256)

        var inRoute = false
        var currentRouteName = ""
        var rawPointsInRoute = ArrayList<RawGpxPoint>(64)

        // Current trackpoint/routepoint accumulator
        var inTrackPoint = false
        var inRoutePoint = false
        var ptLat: Double? = null
        var ptLon: Double? = null
        var ptEle: Double? = null
        var ptEpochMs: Long? = null

        // Standalone waypoint accumulator
        var inWaypoint = false
        var wptLat: Double? = null
        var wptLon: Double? = null
        var wptName = ""
        var wptEle: Double? = null
        var wptEpochMs: Long? = null
        var wptDesc = ""

        var activeTextTag: String? = null
        val textBuffer = StringBuilder(128)

        val handler = object : DefaultHandler() {
            private fun tagName(localName: String?, qName: String?): String {
                val raw = if (!localName.isNullOrEmpty()) localName else qName.orEmpty()
                return raw.substringAfter(':').lowercase(Locale.US)
            }

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?
            ) {
                val tag = tagName(localName, qName)
                when (tag) {
                    "gpx" -> {
                        gpxVersion = attributes?.getValue("version")?.trim()
                            ?.takeIf { it.isNotEmpty() } ?: "1.1"
                    }
                    "metadata" -> inMetadata = true
                    "trk" -> {
                        inTrack = true
                        currentTrackName = ""
                        currentSegmentIndex = -1
                        rawPointsInTrack = ArrayList(256)
                    }
                    "trkseg" -> {
                        if (inTrack) {
                            currentSegmentIndex++
                        }
                    }
                    "trkpt" -> {
                        if (inTrack) {
                            inTrackPoint = true
                            ptLat = attributes?.getValue("lat")?.toFiniteDoubleOrNull()
                            ptLon = attributes?.getValue("lon")?.toFiniteDoubleOrNull()
                            ptEle = null
                            ptEpochMs = null
                        }
                    }
                    "rte" -> {
                        inRoute = true
                        currentRouteName = ""
                        rawPointsInRoute = ArrayList(64)
                    }
                    "rtept" -> {
                        if (inRoute) {
                            inRoutePoint = true
                            ptLat = attributes?.getValue("lat")?.toFiniteDoubleOrNull()
                            ptLon = attributes?.getValue("lon")?.toFiniteDoubleOrNull()
                            ptEle = null
                            ptEpochMs = null
                        }
                    }
                    "wpt" -> {
                        if (!inTrack && !inRoute) {
                            inWaypoint = true
                            wptLat = attributes?.getValue("lat")?.toFiniteDoubleOrNull()
                            wptLon = attributes?.getValue("lon")?.toFiniteDoubleOrNull()
                            wptName = ""
                            wptEle = null
                            wptEpochMs = null
                            wptDesc = ""
                        }
                    }
                    "name" -> {
                        textBuffer.setLength(0)
                        activeTextTag = "name"
                    }
                    "ele" -> {
                        if (inTrackPoint || inRoutePoint || inWaypoint) {
                            textBuffer.setLength(0)
                            activeTextTag = "ele"
                        }
                    }
                    "time" -> {
                        if (inTrackPoint || inRoutePoint || inWaypoint) {
                            textBuffer.setLength(0)
                            activeTextTag = "time"
                        }
                    }
                    "desc", "cmt" -> {
                        if (inWaypoint) {
                            textBuffer.setLength(0)
                            activeTextTag = tag
                        }
                    }
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (activeTextTag != null && ch != null && length > 0) {
                    textBuffer.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = tagName(localName, qName)
                if (tag == activeTextTag) {
                    val text = textBuffer.toString().trim()
                    when (tag) {
                        "name" -> {
                            when {
                                inWaypoint -> if (wptName.isBlank()) wptName = text
                                inRoute && !inRoutePoint -> if (currentRouteName.isBlank()) currentRouteName = text
                                inTrack && !inTrackPoint -> if (currentTrackName.isBlank()) currentTrackName = text
                                inMetadata || (!inTrack && !inRoute && !inWaypoint) -> {
                                    if (metadataTitle.isBlank()) metadataTitle = text
                                }
                            }
                        }
                        "ele" -> {
                            when {
                                inTrackPoint || inRoutePoint -> ptEle = text.toFiniteDoubleOrNull()
                                inWaypoint -> wptEle = text.toFiniteDoubleOrNull()
                            }
                        }
                        "time" -> {
                            when {
                                inTrackPoint || inRoutePoint -> ptEpochMs = IsoTimestampParser.parseToEpochMillis(text)
                                inWaypoint -> wptEpochMs = IsoTimestampParser.parseToEpochMillis(text)
                            }
                        }
                        "desc", "cmt" -> {
                            if (inWaypoint && wptDesc.isBlank() && text.isNotBlank()) {
                                wptDesc = text
                            }
                        }
                    }
                    activeTextTag = null
                    textBuffer.setLength(0)
                }

                when (tag) {
                    "metadata" -> inMetadata = false
                    "trkpt" -> {
                        val lat = ptLat
                        val lon = ptLon
                        if (inTrackPoint &&
                            lat != null &&
                            lon != null &&
                            lat in -90.0..90.0 &&
                            lon in -180.0..180.0
                        ) {
                            rawPointsInTrack.add(
                                RawGpxPoint(
                                    latitude = lat,
                                    longitude = lon,
                                    elevationMeters = ptEle,
                                    epochMillis = ptEpochMs,
                                    segmentIndex = currentSegmentIndex.coerceAtLeast(0)
                                )
                            )
                        }
                        inTrackPoint = false
                    }
                    "trk" -> {
                        if (rawPointsInTrack.isNotEmpty()) {
                            parsedTracks.add(
                                assembleTrack(
                                    rawName = currentTrackName,
                                    fallbackIndex = parsedTracks.count { it.kind == GpxTrackKind.TRACK } + 1,
                                    rawPoints = rawPointsInTrack,
                                    segmentCount = (currentSegmentIndex + 1).coerceAtLeast(1),
                                    kind = GpxTrackKind.TRACK
                                )
                            )
                        }
                        rawPointsInTrack = ArrayList(0)
                        inTrack = false
                    }
                    "rtept" -> {
                        val lat = ptLat
                        val lon = ptLon
                        if (inRoutePoint &&
                            lat != null &&
                            lon != null &&
                            lat in -90.0..90.0 &&
                            lon in -180.0..180.0
                        ) {
                            rawPointsInRoute.add(
                                RawGpxPoint(
                                    latitude = lat,
                                    longitude = lon,
                                    elevationMeters = ptEle,
                                    epochMillis = ptEpochMs,
                                    segmentIndex = 0
                                )
                            )
                        }
                        inRoutePoint = false
                    }
                    "rte" -> {
                        if (rawPointsInRoute.isNotEmpty()) {
                            parsedTracks.add(
                                assembleTrack(
                                    rawName = currentRouteName,
                                    fallbackIndex = parsedTracks.count { it.kind == GpxTrackKind.ROUTE } + 1,
                                    rawPoints = rawPointsInRoute,
                                    segmentCount = 1,
                                    kind = GpxTrackKind.ROUTE
                                )
                            )
                        }
                        rawPointsInRoute = ArrayList(0)
                        inRoute = false
                    }
                    "wpt" -> {
                        val lat = wptLat
                        val lon = wptLon
                        if (inWaypoint &&
                            lat != null &&
                            lon != null &&
                            lat in -90.0..90.0 &&
                            lon in -180.0..180.0
                        ) {
                            parsedWaypoints.add(
                                GpxWaypoint(
                                    name = wptName.ifBlank { "WPT ${parsedWaypoints.size + 1}" },
                                    latitude = lat,
                                    longitude = lon,
                                    elevationMeters = wptEle,
                                    epochMillis = wptEpochMs,
                                    description = wptDesc.ifBlank { null }
                                )
                            )
                        }
                        inWaypoint = false
                    }
                }
            }
        }

        saxParser.parse(buffered, handler)

        require(parsedTracks.isNotEmpty() || parsedWaypoints.isNotEmpty()) {
            "No valid GPX track points (<trkpt>), route points (<rtept>), or waypoints (<wpt>) found in file."
        }

        val defaultTitle = fileName
            .removeSuffix(".gpx")
            .removeSuffix(".GPX")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { fileName }

        val title = metadataTitle
            .ifBlank { parsedTracks.firstOrNull()?.name.orEmpty() }
            .ifBlank { parsedWaypoints.firstOrNull()?.name.orEmpty() }
            .ifBlank { defaultTitle }

        var latSum = 0.0
        var lonSum = 0.0
        var coordCount = 0
        for (trk in parsedTracks) {
            for (pt in trk.points) {
                latSum += pt.latitude
                lonSum += pt.longitude
                coordCount++
            }
        }
        for (wpt in parsedWaypoints) {
            latSum += wpt.latitude
            lonSum += wpt.longitude
            coordCount++
        }
        val refLat = latSum / coordCount.coerceAtLeast(1)
        val refLon = lonSum / coordCount.coerceAtLeast(1)

        val trkCount = parsedTracks.count { it.kind == GpxTrackKind.TRACK }
        val rteCount = parsedTracks.count { it.kind == GpxTrackKind.ROUTE }
        val totalRawPts = parsedTracks.sumOf { it.totalRawPointCount }
        val totalRenderedPts = parsedTracks.sumOf { it.points.size }
        val totalDistKm = parsedTracks.sumOf { it.totalDistanceKm }
        val firstTrack = parsedTracks.firstOrNull()

        val headerLines = buildList {
            add("GPX Version: $gpxVersion")
            add("Tracks: $trkCount  |  Routes: $rteCount  |  Waypoints: ${parsedWaypoints.size}")
            if (parsedTracks.isNotEmpty()) {
                add(
                    String.format(
                        Locale.US,
                        "Raw Points: %d (Rendered: %d)  |  Distance: %.2f km",
                        totalRawPts,
                        totalRenderedPts,
                        totalDistKm
                    )
                )
            }
            add(
                "Elevation Data: ${
                    if (parsedTracks.any { it.hasElevation } || parsedWaypoints.any { it.elevationMeters != null }) {
                        "Present"
                    } else {
                        "Not recorded"
                    }
                }"
            )
            add(
                "Timestamps: ${
                    if (parsedTracks.any { it.hasTimestamps } || parsedWaypoints.any { it.epochMillis != null }) {
                        "Present (UTC)"
                    } else {
                        "Not recorded"
                    }
                }"
            )
            firstTrack?.startEpochMillis?.let { add("Start Time: ${IsoTimestampParser.formatUtc(it)}") }
            firstTrack?.endEpochMillis?.let { add("End Time: ${IsoTimestampParser.formatUtc(it)}") }
        }

        GpxRecording(
            id = recordingId,
            title = title,
            gpxVersion = gpxVersion,
            fileName = fileName,
            fileSizeBytes = fileSizeBytes,
            tracks = parsedTracks,
            waypoints = parsedWaypoints,
            referenceLat = refLat,
            referenceLon = refLon,
            rawHeaderPreview = headerLines.joinToString("\n")
        )
    }

    private fun assembleTrack(
        rawName: String,
        fallbackIndex: Int,
        rawPoints: List<RawGpxPoint>,
        segmentCount: Int,
        kind: GpxTrackKind
    ): GpxTrack {
        val rawSize = rawPoints.size
        var validEpochCount = 0
        var firstEpoch: Long? = null
        var lastEpoch: Long? = null
        var hasEle = false
        var minEle = Double.POSITIVE_INFINITY
        var maxEle = Double.NEGATIVE_INFINITY
        var totalDistMeters = 0.0

        // Single pass over all raw points for exact metadata, elevation bounds, and distance (zero extra allocations)
        for (i in 0 until rawSize) {
            val cur = rawPoints[i]
            val ep = cur.epochMillis
            if (ep != null) {
                validEpochCount++
                if (firstEpoch == null) firstEpoch = ep
                lastEpoch = ep
            }
            val ele = cur.elevationMeters
            if (ele != null) {
                hasEle = true
                if (ele < minEle) minEle = ele
                if (ele > maxEle) maxEle = ele
            }
            if (i > 0) {
                val prev = rawPoints[i - 1]
                if (prev.segmentIndex == cur.segmentIndex) {
                    totalDistMeters += haversineMeters(prev.latitude, prev.longitude, cur.latitude, cur.longitude)
                }
            }
        }

        val hasTimestamps = validEpochCount >= 2 && firstEpoch != null && lastEpoch != null && lastEpoch > firstEpoch

        // Smart decimation for large GPX files (> 4,000 pts) while preserving start, end, and segment boundary vertices
        val stride = ((rawSize - 1) / MAX_RENDER_POINTS + 1).coerceAtLeast(1)
        val sampledRaw = if (stride == 1) {
            rawPoints
        } else {
            val sampled = ArrayList<RawGpxPoint>((rawSize / stride) + 32)
            val lastIdx = rawSize - 1
            for (index in 0 until rawSize) {
                val keep = index == 0 ||
                    index == lastIdx ||
                    index % stride == 0 ||
                    rawPoints[index].segmentIndex != rawPoints[index - 1].segmentIndex ||
                    rawPoints[index].segmentIndex != rawPoints[index + 1].segmentIndex
                if (keep) {
                    sampled.add(rawPoints[index])
                }
            }
            sampled
        }

        val outPoints = ArrayList<GpxTrackPoint>(sampledRaw.size)
        var lastRelSec = 0.0
        for (i in sampledRaw.indices) {
            val cur = sampledRaw[i]
            val prev = if (i > 0) sampledRaw[i - 1] else null

            val relSec = if (hasTimestamps) {
                val rawRel = cur.epochMillis?.let { ((it - firstEpoch) / 1000.0).coerceAtLeast(0.0) }
                val monotonic = if (rawRel != null) maxOf(lastRelSec, rawRel) else lastRelSec
                lastRelSec = monotonic
                monotonic
            } else {
                i.toDouble()
            }

            var calcSpeedKnots: Double? = null
            var calcTrackDeg: Double? = null

            if (prev != null && prev.segmentIndex == cur.segmentIndex) {
                val distM = haversineMeters(prev.latitude, prev.longitude, cur.latitude, cur.longitude)
                if (distM >= 0.5) {
                    calcTrackDeg = initialBearingDeg(
                        prev.latitude,
                        prev.longitude,
                        cur.latitude,
                        cur.longitude
                    )
                }
                if (cur.epochMillis != null && prev.epochMillis != null) {
                    val dtSec = (cur.epochMillis - prev.epochMillis) / 1000.0
                    if (dtSec > 0.05) {
                        val mps = if (distM >= 0.5) distM / dtSec else 0.0
                        calcSpeedKnots = (mps * 1.94384).coerceIn(0.0, 2500.0)
                    }
                }
            }

            outPoints.add(
                GpxTrackPoint(
                    latitude = cur.latitude,
                    longitude = cur.longitude,
                    elevationMeters = cur.elevationMeters,
                    epochMillis = cur.epochMillis,
                    relativeSeconds = relSec,
                    segmentIndex = cur.segmentIndex,
                    calculatedGroundSpeedKnots = calcSpeedKnots,
                    calculatedTrackDeg = calcTrackDeg
                )
            )
        }

        val durationSec = if (hasTimestamps) {
            ((lastEpoch - firstEpoch) / 1000.0).coerceAtLeast(1.0)
        } else {
            (outPoints.lastOrNull()?.relativeSeconds ?: 1.0).coerceAtLeast(1.0)
        }

        val defaultPrefix = if (kind == GpxTrackKind.ROUTE) "GPX Route" else "GPX Track"
        return GpxTrack(
            name = rawName.ifBlank { "$defaultPrefix $fallbackIndex" },
            segmentCount = segmentCount,
            totalRawPointCount = rawSize,
            points = outPoints,
            hasTimestamps = hasTimestamps,
            hasElevation = hasEle,
            startEpochMillis = firstEpoch,
            endEpochMillis = lastEpoch,
            durationSeconds = durationSec,
            minElevationMeters = if (hasEle) minEle else null,
            maxElevationMeters = if (hasEle) maxEle else null,
            totalDistanceKm = totalDistMeters / 1000.0,
            kind = kind
        )
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    private fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return ((Math.toDegrees(atan2(y, x)) % 360.0) + 360.0) % 360.0
    }

    private data class RawGpxPoint(
        val latitude: Double,
        val longitude: Double,
        val elevationMeters: Double?,
        val epochMillis: Long?,
        val segmentIndex: Int
    )

    private fun String.toFiniteDoubleOrNull(): Double? =
        trim().toDoubleOrNull()?.takeIf { it.isFinite() }

    companion object {
        const val MAX_RENDER_POINTS = 4000
    }
}
