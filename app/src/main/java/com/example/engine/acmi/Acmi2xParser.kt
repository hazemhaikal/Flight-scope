package com.example.engine.acmi

import com.example.domain.model.AircraftTrack
import com.example.domain.model.Coalition
import com.example.domain.model.EventCategory
import com.example.domain.model.FlightEvent
import com.example.domain.model.FlightRecording
import com.example.domain.model.FlightSourceType
import com.example.domain.model.TelemetrySample
import com.example.domain.model.TrackColorRole
import com.example.engine.common.IsoTimestampParser
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Modular Tacview ACMI 2.x parser separated into:
 * 1. Stream extraction (plain .acmi / .txt.acmi or .zip archives via O(1) BufferedReader)
 * 2. Record decoding -> AcmiRecord (timestamps, object IDs, metadata, transforms, removals)
 * 3. Telemetry assembly -> FlightRecording with real/derived kinematics (zero fabricated defaults)
 */
class Acmi2xParser : AcmiParser {

    override fun canParse(fileName: String): Boolean {
        val lower = fileName.lowercase(Locale.US)
        return lower.endsWith(".acmi") ||
            lower.endsWith(".txt.acmi") ||
            lower.endsWith(".txt") ||
            lower.endsWith(".zip")
    }

    override fun decodeRecords(
        inputStream: InputStream,
        fileName: String
    ): Result<List<AcmiRecord>> = runCatching {
        val records = mutableListOf<AcmiRecord>()
        streamRecords(inputStream, fileName, headerLinesOut = null) { record ->
            records.add(record)
        }
        records
    }

    override fun parse(
        inputStream: InputStream,
        fileName: String,
        fileSizeBytes: Long,
        recordingId: String
    ): Result<FlightRecording> = runCatching {
        var refLon = 0.0
        var refLat = 0.0
        var hasRefLon = false
        var hasRefLat = false
        var refTime = ""
        var title = fileName
            .removeSuffix(".zip")
            .removeSuffix(".acmi")
            .removeSuffix(".txt")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { fileName }

        var hasValidHeaderOrFrames = false
        val objectStates = linkedMapOf<String, MutableAcmiObject>()
        val headerPreviewLines = ArrayList<String>(14)

        streamRecords(inputStream, fileName, headerLinesOut = headerPreviewLines) { record ->
            when (record) {
                is AcmiRecord.Header -> {
                    if (record.fileType.contains("acmi", ignoreCase = true) ||
                        record.fileType.contains("tacview", ignoreCase = true)
                    ) {
                        hasValidHeaderOrFrames = true
                    }
                }
                is AcmiRecord.TimeFrame -> {
                    hasValidHeaderOrFrames = true
                }
                is AcmiRecord.GlobalProperty -> {
                    when (record.key) {
                        "ReferenceLongitude" -> record.value.toFiniteDoubleOrNull()
                            ?.takeIf { it in -180.0..180.0 }
                            ?.let {
                                refLon = it
                                hasRefLon = true
                            }
                        "ReferenceLatitude" -> record.value.toFiniteDoubleOrNull()
                            ?.takeIf { it in -90.0..90.0 }
                            ?.let {
                                refLat = it
                                hasRefLat = true
                            }
                        "ReferenceTime" -> refTime = record.value
                        "Title" -> if (record.value.isNotBlank()) title = record.value
                    }
                }
                is AcmiRecord.ObjectRemove -> {
                    objectStates[record.objectId]?.removedAt = record.timestampSeconds
                }
                is AcmiRecord.ObjectUpdate -> {
                    val obj = objectStates.getOrPut(record.objectId) { MutableAcmiObject(record.objectId) }
                    record.metadata.name?.let { obj.aircraftType = it }
                    record.metadata.callsign?.let { obj.callsign = it }
                    record.metadata.pilot?.let { obj.pilotName = it }
                    record.metadata.objectType?.let { obj.objectCategory = it }
                    record.metadata.coalition?.let { obj.coalition = it }
                    record.metadata.aglMeters?.let { obj.aglMeters = it }
                    record.metadata.fuelPercent?.let { obj.fuelPercent = it }
                    record.metadata.recordedTasMps?.let { obj.recordedTasMps = it }
                    record.metadata.recordedIasMps?.let { obj.recordedIasMps = it }
                    record.metadata.recordedMach?.let { obj.recordedMach = it }
                    record.metadata.recordedGsMps?.let { obj.recordedGsMps = it }
                    record.metadata.recordedHeadingDeg?.let {
                        obj.heading = ((it % 360.0) + 360.0) % 360.0
                        obj.hasExplicitHeading = true
                    }

                    record.transform?.let { tr ->
                        var frameCoordValid = !tr.hasInvalidCoordinate
                        tr.longitude?.let {
                            val candidateLon = if (hasRefLon) refLon + it else it
                            if (candidateLon.isFinite() && candidateLon in -180.0..180.0) {
                                obj.lon = candidateLon
                                obj.hasLon = true
                            } else {
                                frameCoordValid = false
                            }
                        }
                        tr.latitude?.let {
                            val candidateLat = if (hasRefLat) refLat + it else it
                            if (candidateLat.isFinite() && candidateLat in -90.0..90.0) {
                                obj.lat = candidateLat
                                obj.hasLat = true
                            } else {
                                frameCoordValid = false
                            }
                        }
                        tr.altitudeMeters?.let {
                            if (it.isFinite()) {
                                obj.alt = it
                            } else {
                                frameCoordValid = false
                            }
                        }
                        tr.rollDeg?.takeIf { it.isFinite() }?.let { obj.roll = it; obj.hasRoll = true }
                        tr.pitchDeg?.takeIf { it.isFinite() }?.let { obj.pitch = it; obj.hasPitch = true }
                        (tr.headingDeg ?: tr.yawDeg)?.takeIf { it.isFinite() }?.let {
                            obj.heading = ((it % 360.0) + 360.0) % 360.0
                            obj.hasExplicitHeading = true
                        }

                        if (frameCoordValid && obj.hasLat && obj.hasLon &&
                            obj.lat.isFinite() && obj.lon.isFinite() && obj.alt.isFinite()
                        ) {
                            val rawSamples = obj.rawSamples
                            if (rawSamples.isNotEmpty() && record.timestampSeconds < rawSamples.last().time) {
                                obj.needsTimestampSort = true
                            }
                            rawSamples.add(
                                RawTransformSample(
                                    time = record.timestampSeconds,
                                    lat = obj.lat,
                                    lon = obj.lon,
                                    alt = obj.alt,
                                    agl = obj.aglMeters,
                                    fuelPercent = obj.fuelPercent,
                                    roll = obj.roll,
                                    pitch = obj.pitch,
                                    hasRoll = obj.hasRoll,
                                    hasPitch = obj.hasPitch,
                                    heading = obj.heading,
                                    hasExplicitHeading = obj.hasExplicitHeading,
                                    recordedTasMps = obj.recordedTasMps,
                                    recordedIasMps = obj.recordedIasMps,
                                    recordedMach = obj.recordedMach,
                                    recordedGsMps = obj.recordedGsMps
                                )
                            )
                        }
                    }
                }
            }
        }

        require(hasValidHeaderOrFrames || objectStates.isNotEmpty()) {
            "Unsupported or invalid ACMI file. Please select a valid .acmi, .txt.acmi, or .zip recording."
        }

        val aircraftObjects = objectStates.values.filter { obj ->
            obj.rawSamples.size >= 2 && !isNonAircraftCategory(obj.objectCategory)
        }

        require(aircraftObjects.isNotEmpty()) {
            "No valid aircraft flight tracks with position records found in ACMI file."
        }

        for (obj in aircraftObjects) {
            if (obj.needsTimestampSort) {
                obj.rawSamples.sortBy { it.time }
            }
        }

        val minTime = aircraftObjects.minOf { it.rawSamples.first().time }
        val colorRoles = listOf(
            TrackColorRole.CYAN,
            TrackColorRole.AMBER,
            TrackColorRole.CRIMSON,
            TrackColorRole.GREEN,
            TrackColorRole.VIOLET
        )

        val tracks = aircraftObjects.mapIndexed { idx, obj ->
            val colorRole = if (obj.coalition == Coalition.RED) {
                TrackColorRole.CRIMSON
            } else {
                colorRoles[idx % colorRoles.size]
            }
            val samples = buildDerivedSamples(obj.rawSamples, minTime)
            val createdSec = samples.first().timestampSeconds
            val removedSec = obj.removedAt?.let { (it - minTime).coerceAtLeast(0.0) }
            AircraftTrack(
                id = obj.id,
                callsign = obj.callsign.ifBlank { obj.aircraftType.ifBlank { obj.id } },
                aircraftType = obj.aircraftType.ifBlank { "Aircraft" },
                pilotName = obj.pilotName.ifBlank { "Unassigned" },
                coalition = obj.coalition,
                colorRole = colorRole,
                samples = samples,
                createdAtSeconds = createdSec,
                removedAtSeconds = removedSec
            )
        }

        val maxSampleTime = tracks.maxOf { it.samples.last().timestampSeconds }
        val maxRemovalTime = tracks.mapNotNull { it.removedAtSeconds }.maxOrNull() ?: 0.0
        val duration = maxOf(maxSampleTime, maxRemovalTime).coerceAtLeast(1.0)

        var latSum = 0.0
        var lonSum = 0.0
        var sampleCount = 0
        for (track in tracks) {
            for (sample in track.samples) {
                latSum += sample.latitude
                lonSum += sample.longitude
                sampleCount++
            }
        }
        val centerLat = if (sampleCount > 0) {
            latSum / sampleCount
        } else if (hasRefLat) {
            refLat
        } else {
            0.0
        }
        val centerLon = if (sampleCount > 0) {
            lonSum / sampleCount
        } else if (hasRefLon) {
            refLon
        } else {
            0.0
        }
        val events = extractKeyEvents(tracks)

        val baseRefEpochMs = IsoTimestampParser.parseToEpochMillis(refTime)
        val recordingStartEpochMs = baseRefEpochMs?.let { it + (minTime * 1000.0).toLong() }

        FlightRecording(
            id = recordingId,
            title = title,
            theater = formatCoordinateCenter(centerLat, centerLon),
            recordedDate = refTime.take(10).ifBlank { "Date Unknown" },
            fileName = fileName,
            fileSizeBytes = fileSizeBytes,
            durationSeconds = duration,
            sourceType = FlightSourceType.LOCAL_FILE,
            referenceLat = centerLat,
            referenceLon = centerLon,
            tracks = tracks,
            events = events,
            rawHeaderPreview = headerPreviewLines.joinToString("\n"),
            referenceTimeEpochMs = recordingStartEpochMs
        )
    }

    private inline fun streamRecords(
        inputStream: InputStream,
        fileName: String,
        headerLinesOut: MutableList<String>?,
        onRecord: (AcmiRecord) -> Unit
    ) {
        withAcmiReader(inputStream, fileName) { reader ->
            var fileType = "text/acmi/tacview"
            var fileVersion = "2.2"
            var headerEmitted = false
            var currentTime = 0.0
            var anyLine = false

            var lineCount = 0
            while (true) {
                val firstLine = reader.readLine() ?: break
                lineCount++
                check(lineCount <= MAX_ACMI_LINES) {
                    "ACMI stream exceeded maximum supported line count ($MAX_ACMI_LINES lines)."
                }
                anyLine = true
                var line = firstLine.trimStart('\uFEFF').trim()
                while (line.endsWith("\\")) {
                    val nextLine = reader.readLine() ?: break
                    lineCount++
                    check(lineCount <= MAX_ACMI_LINES) {
                        "ACMI stream exceeded maximum supported line count ($MAX_ACMI_LINES lines)."
                    }
                    line = line.dropLast(1) + "\n" + nextLine.trim()
                }

                if (line.isBlank() || line.startsWith("//")) continue

                if (headerLinesOut != null && headerLinesOut.size < 14 && !line.startsWith("#")) {
                    headerLinesOut.add(line)
                }

                if (line.startsWith("FileType=", ignoreCase = true)) {
                    fileType = line.substringAfter('=').trim()
                    continue
                }
                if (line.startsWith("FileVersion=", ignoreCase = true)) {
                    fileVersion = line.substringAfter('=').trim()
                    onRecord(AcmiRecord.Header(fileType, fileVersion))
                    headerEmitted = true
                    continue
                }

                if (!headerEmitted && !line.startsWith("#")) {
                    onRecord(AcmiRecord.Header(fileType, fileVersion))
                    headerEmitted = true
                }

                if (line.startsWith("#")) {
                    val parsedTime = line.substring(1).trim().toFiniteDoubleOrNull()
                    if (parsedTime != null) {
                        currentTime = parsedTime
                        onRecord(AcmiRecord.TimeFrame(currentTime))
                    }
                    continue
                }

                if (line.startsWith("-")) {
                    val removedId = line.substringBefore(',').drop(1).trim()
                    if (removedId.isNotEmpty()) {
                        onRecord(AcmiRecord.ObjectRemove(removedId, currentTime))
                    }
                    continue
                }

                val firstComma = line.indexOf(',')
                if (firstComma <= 0) continue

                val rawId = line.substring(0, firstComma).trim()
                val payload = line.substring(firstComma + 1)

                if (rawId == "0") {
                    val props = splitKeyValues(payload)
                    props.forEach { (k, v) ->
                        onRecord(AcmiRecord.GlobalProperty(k, v))
                    }
                    continue
                }

                val props = splitKeyValues(payload)
                val transform = props["T"]?.let(::parseTransform)
                val aglVal = props["AGL"]?.toFiniteDoubleOrNull()
                val fuelVal = (props["FuelVolume"] ?: props["FuelWeight"])?.toFiniteDoubleOrNull()
                    ?.takeIf { it in 0.0..100.0 }
                val recTasMps = props["TAS"]?.toFiniteDoubleOrNull()?.takeIf { it >= 0.0 }
                val recIasMps = (props["IAS"] ?: props["CAS"])?.toFiniteDoubleOrNull()?.takeIf { it >= 0.0 }
                val recMach = props["Mach"]?.toFiniteDoubleOrNull()?.takeIf { it >= 0.0 }
                val recGsMps = props["GS"]?.toFiniteDoubleOrNull()?.takeIf { it >= 0.0 }
                val recHdgDeg = (props["HDG"] ?: props["Heading"])?.toFiniteDoubleOrNull()
                val metadata = AcmiObjectMetadata(
                    name = props["Name"],
                    callsign = props["CallSign"],
                    pilot = props["Pilot"],
                    objectType = props["Type"],
                    coalition = props["Coalition"]?.let(::parseCoalition),
                    aglMeters = aglVal,
                    fuelPercent = fuelVal,
                    recordedTasMps = recTasMps,
                    recordedIasMps = recIasMps,
                    recordedMach = recMach,
                    recordedGsMps = recGsMps,
                    recordedHeadingDeg = recHdgDeg
                )
                onRecord(
                    AcmiRecord.ObjectUpdate(
                        objectId = rawId,
                        timestampSeconds = currentTime,
                        transform = transform,
                        metadata = metadata
                    )
                )
            }

            require(anyLine) { "ACMI file is empty." }
        }
    }

    private inline fun withAcmiReader(
        inputStream: InputStream,
        fileName: String,
        block: (BufferedReader) -> Unit
    ) {
        val buffered = BufferedInputStream(inputStream, 32 * 1024)
        buffered.mark(4)
        val magic = ByteArray(4)
        val n = buffered.read(magic)
        buffered.reset()

        val isZipHeader = n >= 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        if (fileName.lowercase(Locale.US).endsWith(".zip") || isZipHeader) {
            ZipInputStream(buffered).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val entryName = entry.name
                    val baseName = entryName.substringAfterLast('/')
                    val lower = entryName.lowercase(Locale.US)
                    val isMetadataEntry = entry.isDirectory ||
                        lower.startsWith("__macosx/") ||
                        lower.contains("/__macosx/") ||
                        baseName.startsWith("._")
                    if (!isMetadataEntry &&
                        (lower.endsWith(".acmi") || lower.endsWith(".txt"))
                    ) {
                        BufferedReader(InputStreamReader(zis, StandardCharsets.UTF_8)).use(block)
                        return
                    }
                    entry = zis.nextEntry
                }
            }
            error("ZIP archive does not contain an .acmi or .txt recording.")
        } else {
            BufferedReader(InputStreamReader(buffered, StandardCharsets.UTF_8)).use(block)
        }
    }

    private fun isNonAircraftCategory(category: String): Boolean {
        if (category.isBlank()) return false
        val lower = category.lowercase(Locale.US)
        return lower.contains("projectile") ||
            lower.contains("missile") ||
            lower.contains("decoy") ||
            lower.contains("flare") ||
            lower.contains("chaff") ||
            lower.contains("bomb") ||
            lower.contains("torpedo") ||
            lower.contains("shrapnel") ||
            lower.contains("explosion") ||
            lower.contains("parachutist") ||
            lower.contains("ground") ||
            lower.contains("watercraft") ||
            lower.contains("sea") ||
            lower.contains("navaid") ||
            lower.contains("bullseye")
    }

    companion object {
        const val MAX_ACMI_LINES = 2_000_000
        private const val MPS_TO_KNOTS = 3600.0 / 1852.0
        private const val MPS_TO_FPM = 196.8503937
        private const val STATIONARY_HORIZ_THRESHOLD_M = 0.5
    }

    private fun parseTransform(transformStr: String): AcmiTransform {
        val parts = transformStr.split('|')
        val rawLon = parts.getOrNull(0)?.trim().orEmpty()
        val rawLat = parts.getOrNull(1)?.trim().orEmpty()
        val rawAlt = parts.getOrNull(2)?.trim().orEmpty()
        val lon = rawLon.takeIf { it.isNotEmpty() }?.toFiniteDoubleOrNull()
        val lat = rawLat.takeIf { it.isNotEmpty() }?.toFiniteDoubleOrNull()
        val alt = rawAlt.takeIf { it.isNotEmpty() }?.toFiniteDoubleOrNull()
        val invalidCoord = (rawLon.isNotEmpty() && lon == null) ||
            (rawLat.isNotEmpty() && lat == null) ||
            (rawAlt.isNotEmpty() && alt == null)
        return AcmiTransform(
            longitude = lon,
            latitude = lat,
            altitudeMeters = alt,
            rollDeg = parts.getOrNull(3)?.toFiniteDoubleOrNull(),
            pitchDeg = parts.getOrNull(4)?.toFiniteDoubleOrNull(),
            yawDeg = parts.getOrNull(5)?.toFiniteDoubleOrNull(),
            uMeters = parts.getOrNull(6)?.toFiniteDoubleOrNull(),
            vMeters = parts.getOrNull(7)?.toFiniteDoubleOrNull(),
            headingDeg = parts.getOrNull(8)?.toFiniteDoubleOrNull(),
            hasInvalidCoordinate = invalidCoord
        )
    }

    private fun String.toFiniteDoubleOrNull(): Double? =
        trim().toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun parseCoalition(value: String): Coalition {
        return when {
            value.contains("Red", ignoreCase = true) ||
                value.contains("Hostile", ignoreCase = true) ||
                value.contains("Enemies", ignoreCase = true) -> Coalition.RED
            value.contains("Neutral", ignoreCase = true) -> Coalition.NEUTRAL
            else -> Coalition.BLUE
        }
    }

    private fun splitKeyValues(payload: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val sb = StringBuilder()
        var escaped = false
        val tokens = mutableListOf<String>()
        for (ch in payload) {
            if (escaped) {
                sb.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == ',') {
                tokens.add(sb.toString())
                sb.clear()
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) tokens.add(sb.toString())

        for (token in tokens) {
            val eq = token.indexOf('=')
            if (eq > 0) {
                result[token.substring(0, eq).trim()] = token.substring(eq + 1).trim()
            }
        }
        return result
    }

    private fun buildDerivedSamples(
        raw: List<RawTransformSample>,
        minTime: Double
    ): List<TelemetrySample> {
        val out = ArrayList<TelemetrySample>(raw.size)
        val firstNonZeroTrackDeg = findInitialTrackBearingDeg(raw)
        var prevEstAtt: com.example.domain.analysis.AttitudeEstimator.Att? = null
        var prevRenderHeading = if (raw.first().hasExplicitHeading) {
            normalizeDeg(raw.first().heading)
        } else {
            firstNonZeroTrackDeg ?: 0.0
        }
        var prevGroundSpeedMs = computeSegmentHorizontalSpeedMs(raw.getOrNull(0), raw.getOrNull(1))
        var prevVsFpm = computeSegmentVsFpm(raw.getOrNull(0), raw.getOrNull(1))

        for (i in raw.indices) {
            val cur = raw[i]
            val prev = if (i > 0) raw[i - 1] else cur
            val rawDt = cur.time - prev.time

            val horizDistMeters = if (i > 0) {
                haversineMeters(prev.lat, prev.lon, cur.lat, cur.lon)
            } else {
                val next = raw.getOrNull(1)
                if (next != null) {
                    haversineMeters(cur.lat, cur.lon, next.lat, next.lon)
                } else {
                    0.0
                }
            }
            val dUp = cur.alt - prev.alt

            val calcGroundSpeedMs = when {
                i == 0 -> prevGroundSpeedMs
                rawDt > 0.005 -> {
                    if (horizDistMeters <= 0.05) {
                        0.0
                    } else {
                        (horizDistMeters / rawDt).coerceIn(0.0, 1200.0)
                    }
                }
                else -> prevGroundSpeedMs
            }
            val vsFpm = when {
                i == 0 -> prevVsFpm
                rawDt > 0.005 -> (dUp / rawDt) * MPS_TO_FPM
                else -> prevVsFpm
            }
            prevGroundSpeedMs = calcGroundSpeedMs
            prevVsFpm = vsFpm

            val hasRecordedGs = cur.recordedGsMps != null && cur.recordedGsMps.isFinite() && cur.recordedGsMps >= 0.0
            val groundSpeedMs = if (hasRecordedGs) cur.recordedGsMps!! else calcGroundSpeedMs
            val groundSpeedKnots = groundSpeedMs * MPS_TO_KNOTS

            // Strictly preserve recorded airspeeds when present in ACMI; never derive IAS/TAS/Mach from Ground Speed.
            val recordedTasKnots = cur.recordedTasMps
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?.let { it * MPS_TO_KNOTS }
            val recordedIasKnots = cur.recordedIasMps
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?.let { it * MPS_TO_KNOTS }
            val recordedMach = cur.recordedMach
                ?.takeIf { it.isFinite() && it >= 0.0 }

            // Separate recorded aircraft heading/yaw from calculated ground track (forward spherical azimuth).
            val recordedHeadingDeg = if (cur.hasExplicitHeading) {
                normalizeDeg(cur.heading)
            } else {
                null
            }
            val calculatedTrackDeg = when {
                i > 0 && horizDistMeters > STATIONARY_HORIZ_THRESHOLD_M ->
                    computeBearingDeg(prev.lat, prev.lon, cur.lat, cur.lon)
                i == 0 && horizDistMeters > STATIONARY_HORIZ_THRESHOLD_M && raw.size >= 2 ->
                    computeBearingDeg(cur.lat, cur.lon, raw[1].lat, raw[1].lon)
                else -> null
            }

            val renderHeading = recordedHeadingDeg ?: calculatedTrackDeg ?: prevRenderHeading

            val dHeadingRad = Math.toRadians(((renderHeading - prevRenderHeading + 540.0) % 360.0) - 180.0)
            val turnRate = if (i > 0 && rawDt > 0.005) abs(dHeadingRad / rawDt) else 0.0
            val speedForTurnMs = cur.recordedTasMps ?: groundSpeedMs
            val lateralAccel = speedForTurnMs * turnRate
            val gLoad = (sqrt((9.80665 * 9.80665) + lateralAccel * lateralAccel) / 9.80665).coerceIn(0.3, 9.5)
            val estAtt = com.example.domain.analysis.AttitudeEstimator.smooth(
                prevEstAtt,
                com.example.domain.analysis.AttitudeEstimator.estimate(
                    speedMs = groundSpeedMs,
                    turnRateRadPerSec = if (i > 0 && rawDt > 0.005) dHeadingRad / rawDt else 0.0,
                    verticalSpeedMs = vsFpm / MPS_TO_FPM
                )
            )
            prevEstAtt = estAtt
            prevRenderHeading = renderHeading

            out.add(
                TelemetrySample(
                    timestampSeconds = (cur.time - minTime).coerceAtLeast(0.0),
                    latitude = cur.lat,
                    longitude = cur.lon,
                    altitudeMeters = cur.alt,
                    radarAltMeters = cur.agl,
                    tasKnots = recordedTasKnots ?: groundSpeedKnots,
                    iasKnots = recordedIasKnots ?: Double.NaN,
                    mach = recordedMach ?: Double.NaN,
                    headingDeg = renderHeading,
                    pitchDeg = cur.pitch,
                    rollDeg = cur.roll,
                    verticalSpeedFpm = vsFpm,
                    gLoad = gLoad,
                    fuelPercent = cur.fuelPercent,
                    groundSpeedKnots = groundSpeedKnots,
                    recordedTasKnots = recordedTasKnots,
                    recordedIasKnots = recordedIasKnots,
                    recordedMach = recordedMach,
                    recordedHeadingDeg = recordedHeadingDeg,
                    calculatedTrackDeg = calculatedTrackDeg,
                    hasRecordedGs = hasRecordedGs,
                    hasRecordedRoll = cur.hasRoll,
                    hasRecordedPitch = cur.hasPitch,
                    estPitchDeg = estAtt.pitchDeg,
                    estRollDeg = estAtt.rollDeg
                )
            )
        }
        return out
    }

    private fun normalizeDeg(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

    private fun findInitialTrackBearingDeg(raw: List<RawTransformSample>): Double? {
        if (raw.size < 2) return null
        val first = raw.first()
        for (i in 1 until raw.size) {
            val dist = haversineMeters(first.lat, first.lon, raw[i].lat, raw[i].lon)
            if (dist > STATIONARY_HORIZ_THRESHOLD_M) {
                return computeBearingDeg(first.lat, first.lon, raw[i].lat, raw[i].lon)
            }
        }
        return null
    }

    private fun computeSegmentHorizontalSpeedMs(a: RawTransformSample?, b: RawTransformSample?): Double {
        if (a == null || b == null) return 0.0
        val dt = b.time - a.time
        if (dt <= 0.005) return 0.0
        val horizMeters = haversineMeters(a.lat, a.lon, b.lat, b.lon)
        if (horizMeters <= 0.05) return 0.0
        return (horizMeters / dt).coerceIn(0.0, 1200.0)
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0) * sin(dLon / 2.0)).coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return r * c
    }

    private fun computeBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return ((Math.toDegrees(atan2(y, x)) % 360.0) + 360.0) % 360.0
    }

    private fun computeSegmentVsFpm(a: RawTransformSample?, b: RawTransformSample?): Double {
        if (a == null || b == null) return 0.0
        val dt = b.time - a.time
        if (dt <= 0.005) return 0.0
        return ((b.alt - a.alt) / dt) * MPS_TO_FPM
    }

    private fun extractKeyEvents(tracks: List<AircraftTrack>): List<FlightEvent> {
        val events = mutableListOf<FlightEvent>()
        val lead = tracks.first()
        events.add(
            FlightEvent(
                id = "ev_start",
                timestampSeconds = 0.0,
                title = "ACMI Telemetry Start",
                category = EventCategory.TAKEOFF,
                description = "${tracks.size} tracked aircraft initialized from offline ACMI stream.",
                aircraftId = lead.id
            )
        )
        tracks.forEach { track ->
            val peakAlt = track.samples.maxByOrNull { it.altitudeFeet }
            if (peakAlt != null) {
                events.add(
                    FlightEvent(
                        id = "ev_alt_${track.id}",
                        timestampSeconds = peakAlt.timestampSeconds,
                        title = "${track.callsign} Peak Altitude",
                        category = EventCategory.MILESTONE,
                        description = "Reached FL${peakAlt.flightLevel} (${peakAlt.altitudeFeet.toInt()} ft MSL)",
                        aircraftId = track.id
                    )
                )
            }
            val peakG = track.samples.maxByOrNull { it.gLoad }
            if (peakG != null && peakG.gLoad >= 2.5) {
                val spdUnit = if (peakG.recordedTasKnots != null) "kts TAS" else "kts GS"
                val spdVal = peakG.recordedTasKnots ?: peakG.groundSpeedKnots
                events.add(
                    FlightEvent(
                        id = "ev_g_${track.id}",
                        timestampSeconds = peakG.timestampSeconds,
                        title = "${track.callsign} High-G Maneuver",
                        category = EventCategory.MANEUVER,
                        description = String.format(
                            Locale.US,
                            "Pulled %.1fG at %.0f %s",
                            peakG.gLoad,
                            spdVal,
                            spdUnit
                        ),
                        aircraftId = track.id
                    )
                )
            }
        }
        return events.sortedBy { it.timestampSeconds }
    }

    private fun formatCoordinateCenter(lat: Double, lon: Double): String {
        val latHem = if (lat >= 0.0) "N" else "S"
        val lonHem = if (lon >= 0.0) "E" else "W"
        return String.format(Locale.US, "%.2f°%s %.2f°%s", abs(lat), latHem, abs(lon), lonHem)
    }

    private data class RawTransformSample(
        val time: Double,
        val lat: Double,
        val lon: Double,
        val alt: Double,
        val agl: Double?,
        val fuelPercent: Double?,
        val roll: Double,
        val pitch: Double,
        val hasRoll: Boolean = false,
        val hasPitch: Boolean = false,
        val heading: Double,
        val hasExplicitHeading: Boolean,
        val recordedTasMps: Double? = null,
        val recordedIasMps: Double? = null,
        val recordedMach: Double? = null,
        val recordedGsMps: Double? = null
    )

    private data class MutableAcmiObject(
        val id: String,
        var callsign: String = "",
        var aircraftType: String = "",
        var pilotName: String = "",
        var objectCategory: String = "Air+FixedWing",
        var coalition: Coalition = Coalition.BLUE,
        var lat: Double = 0.0,
        var lon: Double = 0.0,
        var hasLat: Boolean = false,
        var hasLon: Boolean = false,
        var alt: Double = 0.0,
        var aglMeters: Double? = null,
        var fuelPercent: Double? = null,
        var roll: Double = 0.0,
        var pitch: Double = 0.0,
        var hasRoll: Boolean = false,
        var hasPitch: Boolean = false,
        var heading: Double = 0.0,
        var hasExplicitHeading: Boolean = false,
        var recordedTasMps: Double? = null,
        var recordedIasMps: Double? = null,
        var recordedMach: Double? = null,
        var recordedGsMps: Double? = null,
        var removedAt: Double? = null,
        var needsTimestampSort: Boolean = false,
        val rawSamples: MutableList<RawTransformSample> = mutableListOf()
    )
}
