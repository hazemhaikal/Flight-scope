package com.example.domain.analysis

import com.example.domain.model.GpxCompatibilityAnalyzer

import com.example.domain.model.AircraftTrack
import com.example.domain.model.GpxTrack
import com.example.domain.model.TelemetrySample

/** X axis choices for user-built charts. */
enum class ChartXAxis(val label: String, val unit: String) {
    TIME("Time", "s"),
    DISTANCE("Distance", "km")
}

/**
 * One plottable property. [extract] returns null when the sample has no value, so a chart shows a gap
 * instead of a made-up number. [provenance] says whether the value was recorded or derived for this track.
 */
enum class ChartChannel(
    val label: String,
    val unit: String,
    val decimals: Int
) {
    ALTITUDE("Altitude MSL", "m", 0),
    RADAR_ALT("Radar altitude AGL", "m", 0),
    GROUND_SPEED("Ground speed", "kt", 0),
    TAS("True airspeed", "kt", 0),
    IAS("Indicated airspeed", "kt", 0),
    MACH("Mach", "", 2),
    HEADING("Heading", "deg", 0),
    GROUND_TRACK("Ground track", "deg", 0),
    PITCH("Pitch", "deg", 1),
    ROLL("Roll", "deg", 1),
    VERTICAL_SPEED("Vertical speed", "fpm", 0),
    G_LOAD("Turn load factor (estimate)", "g", 2),
    FUEL("Fuel", "%", 0);

    fun extract(s: TelemetrySample): Double? {
        val v: Double? = when (this) {
            ALTITUDE -> s.altitudeMeters
            RADAR_ALT -> s.radarAltMeters
            GROUND_SPEED -> s.groundSpeedKnots
            TAS -> s.recordedTasKnots
            IAS -> s.recordedIasKnots
            MACH -> s.recordedMach
            HEADING -> s.recordedHeadingDeg
            GROUND_TRACK -> s.calculatedTrackDeg
            PITCH -> if (s.hasRecordedPitch) s.pitchDeg else null
            ROLL -> if (s.hasRecordedRoll) s.rollDeg else null
            VERTICAL_SPEED -> s.verticalSpeedFpm
            G_LOAD -> s.gLoad
            FUEL -> s.fuelPercent
        }
        return v?.takeIf { it.isFinite() }
    }

    /**
     * What the plotted value is. RECORDED: written in the file. FROM POSITION: computed from
     * consecutive coordinates/altitude. ESTIMATE: a model, not an instrument reading.
     */
    fun source(track: AircraftTrack): ChartValueSource = when (this) {
        ALTITUDE, RADAR_ALT, TAS, IAS, MACH, HEADING, PITCH, ROLL, FUEL -> ChartValueSource.RECORDED
        GROUND_SPEED -> {
            val rec = track.samples.count { it.hasRecordedGs }
            when {
                rec == 0 -> ChartValueSource.FROM_POSITION
                rec == track.samples.size -> ChartValueSource.RECORDED
                else -> ChartValueSource.MIXED
            }
        }
        GROUND_TRACK, VERTICAL_SPEED -> ChartValueSource.FROM_POSITION
        G_LOAD -> ChartValueSource.ESTIMATE
    }

    /** Badge text. Mixed ground speed says how much of the track was recorded. */
    fun badge(track: AircraftTrack): String {
        val src = source(track)
        if (this == GROUND_SPEED && src == ChartValueSource.MIXED) {
            val pct = 100.0 * track.samples.count { it.hasRecordedGs } / track.samples.size.coerceAtLeast(1)
            return String.format(java.util.Locale.US, "MIXED (%.0f%% RECORDED)", pct)
        }
        return src.badge
    }

    /** Extra caveat shown under the panel, or null. */
    val note: String?
        get() = when (this) {
            G_LOAD -> "Horizontal turn only: sqrt(1 + (speed x turn rate / 9.80665)^2), limited to 0.3 to 9.5 g. Ignores pull-ups and vertical motion. Not a recorded g-meter value."
            GROUND_SPEED -> "Recorded GS where the file has it, otherwise computed from consecutive positions. The badge says which."
            VERTICAL_SPEED -> "Altitude change per second between samples, in ft/min. Not a recorded vertical-speed gauge."
            else -> null
        }
}

enum class ChartValueSource(val badge: String) {
    RECORDED("RECORDED"),
    FROM_POSITION("FROM POSITION"),
    MIXED("MIXED"),
    ESTIMATE("ESTIMATE")
}

/**
 * What the custom chart card needs from any recording type. Values return null when the source has
 * nothing for that sample, so charts draw gaps instead of invented numbers.
 */
interface ChartSource {
    val key: Any
    val label: String
    val sampleCount: Int
    /** True when samples carry usable timestamps; otherwise only the distance axis is offered. */
    val hasTimeAxis: Boolean
    val channels: List<ChartChannel>
    fun timeAt(i: Int): Double?
    fun latAt(i: Int): Double
    fun lonAt(i: Int): Double
    fun segmentAt(i: Int): Int = 0
    fun valueAt(channel: ChartChannel, i: Int): Double?
    fun badge(channel: ChartChannel): String
    fun note(channel: ChartChannel): String?
    /** Display name; sources override when the generic label would claim more than the file says. */
    fun title(channel: ChartChannel): String = channel.label
}

class AcmiChartSource(private val track: AircraftTrack) : ChartSource {
    override val key: Any get() = track
    override val label: String get() = track.callsign
    override val sampleCount: Int get() = track.samples.size
    override val hasTimeAxis: Boolean get() = true
    override val channels: List<ChartChannel> = ChartChannel.entries.filter { ch ->
        track.samples.any { ch.extract(it) != null }
    }
    override fun timeAt(i: Int) = track.samples[i].timestampSeconds
    override fun latAt(i: Int) = track.samples[i].latitude
    override fun lonAt(i: Int) = track.samples[i].longitude
    override fun valueAt(channel: ChartChannel, i: Int) = channel.extract(track.samples[i])
    override fun badge(channel: ChartChannel) = channel.badge(track)
    override fun note(channel: ChartChannel) = channel.note
}

/** GPX tracks, including KML and CSV imports that were converted to GPX. */
class GpxChartSource(private val track: GpxTrack) : ChartSource {
    override val key: Any get() = track
    override val label: String get() = track.name
    override val sampleCount: Int get() = track.points.size
    override val hasTimeAxis: Boolean get() = track.hasTimestamps
    private val vs: DoubleArray = DoubleArray(track.points.size) { Double.NaN }.also { out ->
        if (track.hasTimestamps) {
            for (i in 1 until track.points.size) {
                val a = track.points[i - 1]
                val b = track.points[i]
                val ea = a.elevationMeters
                val eb = b.elevationMeters
                val dt = b.relativeSeconds - a.relativeSeconds
                if (a.segmentIndex == b.segmentIndex && ea != null && eb != null && dt >= 0.5) {
                    out[i] = (eb - ea) / dt * 196.8504
                }
            }
        }
    }
    override val channels: List<ChartChannel> = buildList {
        if (track.points.any { it.elevationMeters != null }) add(ChartChannel.ALTITUDE)
        if (track.points.any { it.calculatedGroundSpeedKnots != null }) add(ChartChannel.GROUND_SPEED)
        if (track.points.any { it.calculatedTrackDeg != null }) add(ChartChannel.GROUND_TRACK)
        if (vs.any { it.isFinite() }) add(ChartChannel.VERTICAL_SPEED)
    }
    override fun timeAt(i: Int): Double? = if (track.hasTimestamps) track.points[i].relativeSeconds else null
    override fun latAt(i: Int) = track.points[i].latitude
    override fun lonAt(i: Int) = track.points[i].longitude
    override fun segmentAt(i: Int) = track.points[i].segmentIndex
    override fun valueAt(channel: ChartChannel, i: Int): Double? {
        val p = track.points[i]
        val v: Double? = when (channel) {
            ChartChannel.ALTITUDE -> p.elevationMeters
            ChartChannel.GROUND_SPEED -> p.calculatedGroundSpeedKnots
            ChartChannel.GROUND_TRACK -> p.calculatedTrackDeg
            ChartChannel.VERTICAL_SPEED -> vs[i].takeIf { it.isFinite() }
            else -> null
        }
        return v?.takeIf { it.isFinite() }
    }
    override fun title(channel: ChartChannel): String =
        if (channel == ChartChannel.ALTITUDE) "Elevation (datum not stated)" else channel.label
    override fun badge(channel: ChartChannel) =
        if (channel == ChartChannel.ALTITUDE) ChartValueSource.RECORDED.badge else ChartValueSource.FROM_POSITION.badge
    override fun note(channel: ChartChannel): String? = when (channel) {
        ChartChannel.ALTITUDE -> "Elevation as written in the file. GPX does not say whether it is above sea level, the ellipsoid or ground, so no datum is claimed here."
        ChartChannel.GROUND_SPEED -> "Computed from consecutive positions and timestamps. GPX has no recorded speed here."
        ChartChannel.GROUND_TRACK -> "Course computed from consecutive positions."
        ChartChannel.VERTICAL_SPEED -> "Elevation change per second between points, in ft/min. Noisy with GPS elevation."
        else -> null
    }
}

object ChartChannelCatalog {
    private const val MAX_POINTS = 600

    fun sourceFor(track: AircraftTrack): ChartSource = AcmiChartSource(track)
    fun sourceFor(track: GpxTrack): ChartSource = GpxChartSource(track)

    /**
     * Channels that carry data for [track]. Pitch and roll count only when the file explicitly
     * recorded them (a recorded 0 degrees still counts; an absent value does not).
     */
    fun availableChannels(track: AircraftTrack): List<ChartChannel> = AcmiChartSource(track).channels

    fun buildSeries(track: AircraftTrack, channel: ChartChannel, xAxis: ChartXAxis): List<AnalysisChartPoint> =
        buildSeries(AcmiChartSource(track), channel, xAxis, decimate = true)

    fun buildSeries(
        source: ChartSource,
        channel: ChartChannel,
        xAxis: ChartXAxis,
        decimate: Boolean = true
    ): List<AnalysisChartPoint> {
        val pts = ArrayList<AnalysisChartPoint>(source.sampleCount + 8)
        var cum = 0.0
        for (i in 0 until source.sampleCount) {
            if (i > 0) {
                cum += GpxCompatibilityAnalyzer.haversineKm(source.latAt(i - 1), source.lonAt(i - 1), source.latAt(i), source.lonAt(i))
                if (source.segmentAt(i) != source.segmentAt(i - 1)) {
                    // a segment break is a gap, never a bridged line
                    pts.add(AnalysisChartPoint(x = if (xAxis == ChartXAxis.TIME) (source.timeAt(i) ?: cum) else cum,
                        y = null, timeSeconds = source.timeAt(i), distanceKm = cum, segmentId = source.segmentAt(i)))
                }
            }
            val t = source.timeAt(i)
            pts.add(
                AnalysisChartPoint(
                    x = if (xAxis == ChartXAxis.TIME) (t ?: cum) else cum,
                    y = source.valueAt(channel, i),
                    timeSeconds = t,
                    distanceKm = cum,
                    segmentId = source.segmentAt(i)
                )
            )
        }
        return if (decimate) decimate(pts) else pts
    }

    /** Keeps every gap boundary; thins long runs by stride. */
    internal fun decimate(pts: List<AnalysisChartPoint>): List<AnalysisChartPoint> {
        if (pts.size <= MAX_POINTS) return pts
        val stride = (pts.size + MAX_POINTS - 1) / MAX_POINTS
        return pts.filterIndexed { i, p ->
            i % stride == 0 || i == pts.lastIndex ||
                p.y == null || pts[i - 1].y == null || (i + 1 < pts.size && pts[i + 1].y == null)
        }
    }
}

/** CSV of the selected chart properties at full sample resolution. Missing values are left empty. */
object ChartCsvExporter {
    fun toCsv(source: ChartSource, channels: List<ChartChannel>, sb: Appendable = StringBuilder()): Appendable {
        val chs = channels.filter { it in source.channels }
        sb.append("sample,time_s,distance_km")
        for (c in chs) sb.append(',').append(csvCell("${source.title(c)} (${c.unit.ifBlank { "-" }}) [${source.badge(c)}]"))
        sb.append('\n')
        var cum = 0.0
        for (i in 0 until source.sampleCount) {
            if (i > 0) cum += GpxCompatibilityAnalyzer.haversineKm(source.latAt(i - 1), source.lonAt(i - 1), source.latAt(i), source.lonAt(i))
            sb.append((i + 1).toString()).append(',')
            source.timeAt(i)?.let { sb.append(String.format(java.util.Locale.US, "%.3f", it)) }
            sb.append(',').append(String.format(java.util.Locale.US, "%.4f", cum))
            for (c in chs) {
                sb.append(',')
                source.valueAt(c, i)?.let { sb.append(String.format(java.util.Locale.US, "%.${maxOf(c.decimals, 2)}f", it)) }
            }
            sb.append('\n')
        }
        return sb
    }

    private fun csvCell(raw: String): String =
        if (raw.any { it == ',' || it == '"' || it == '\n' }) "\"" + raw.replace("\"", "\"\"") + "\"" else raw
}
