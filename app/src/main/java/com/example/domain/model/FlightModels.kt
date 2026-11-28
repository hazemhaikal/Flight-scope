package com.example.domain.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.BanditCrimson
import com.example.ui.theme.HudCyan
import com.example.ui.theme.WingmanViolet
import kotlin.math.abs

enum class Coalition(val label: String) {
    BLUE("ALLIES"),
    RED("HOSTILE"),
    NEUTRAL("NEUTRAL")
}

enum class FlightSourceType(val label: String) {
    LOCAL_FILE("OFFLINE ACMI")
}

enum class EventCategory(val label: String) {
    TAKEOFF("TAKEOFF"),
    MANEUVER("MANEUVER"),
    ENGAGEMENT("TACTICAL"),
    MILESTONE("TELEMETRY"),
    APPROACH("APPROACH")
}

enum class CameraPreset(val label: String, val defaultYaw: Float, val defaultPitch: Float) {
    ORBIT("ORBIT 3D", 38f, 28f),
    FREE("FREE CAM", 38f, 22f),
    FOLLOW("FOLLOW", 35f, 22f),
    CHASE("CHASE CAM", 0f, 14f),
    TOP("TOP DOWN", 0f, 88f),
    SIDE("PROFILE", 90f, 6f)
}

enum class ViewportGestureMode(val label: String) {
    ORBIT("ORBIT"),
    PAN("PAN")
}

data class TelemetrySample(
    val timestampSeconds: Double,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val radarAltMeters: Double?,
    val tasKnots: Double,
    val iasKnots: Double,
    val mach: Double,
    val headingDeg: Double,
    val pitchDeg: Double,
    val rollDeg: Double,
    val verticalSpeedFpm: Double,
    val gLoad: Double,
    val fuelPercent: Double?,
    /**
     * Calculated 2D Ground Speed (or recorded GS if explicitly provided in ACMI) in knots.
     * Derived from horizontal WGS84 Haversine displacement divided by elapsed time.
     * Never represents True Airspeed unless wind is zero.
     */
    val groundSpeedKnots: Double = tasKnots,
    /**
     * Explicitly recorded True Airspeed (KTAS) from ACMI `TAS` property, or null when not recorded.
     * Never derived from GPS/ACMI position displacement.
     */
    val recordedTasKnots: Double? = null,
    /**
     * Explicitly recorded Indicated/Calibrated Airspeed (KIAS/KCAS) from ACMI `IAS`/`CAS` property,
     * or null when not recorded. Never derived from Ground Speed without wind & atmospheric data.
     */
    val recordedIasKnots: Double? = null,
    /**
     * Explicitly recorded Mach number from ACMI `Mach` property, or null when not recorded.
     * Never derived from Ground Speed without valid TAS and atmospheric temperature.
     */
    val recordedMach: Double? = null,
    /**
     * Explicitly recorded aircraft True Heading / Yaw in degrees [0, 360) from ACMI transform or `HDG` property,
     * or null when the recording only provides position coordinates.
     */
    val recordedHeadingDeg: Double? = null,
    /**
     * Calculated Ground Track (Course Over Ground / forward spherical azimuth) in degrees [0, 360)
     * between consecutive horizontal positions when displacement > 0.5 m, or null when stationary.
     */
    val calculatedTrackDeg: Double? = null,
    val hasRecordedGs: Boolean = false,
    /** True only when the recording explicitly carried roll / pitch for this sample (not the 0.0 default). */
    val hasRecordedRoll: Boolean = false,
    val hasRecordedPitch: Boolean = false,
    /** ESTIMATED attitude (flight-path angle and coordinated-turn bank), display only. Never a recorded value. */
    val estPitchDeg: Double = 0.0,
    val estRollDeg: Double = 0.0
) {
    val altitudeFeet: Double get() = altitudeMeters * 3.28084
    val radarAltFeet: Double? get() = radarAltMeters?.let { it * 3.28084 }
    val flightLevel: Int get() = (altitudeFeet / 100.0).toInt()
}

data class FlightEvent(
    val id: String,
    val timestampSeconds: Double,
    val title: String,
    val category: EventCategory,
    val description: String,
    val aircraftId: String
)

enum class AircraftShape(
    val id: String,
    val label: String,
    val shortLabel: String
) {
    F16_VIPER("f16_viper", "F-16 Multirole Fighter", "F-16 Jet"),
    F22_RAPTOR("f22_raptor", "F-22 Stealth Twin-Tail", "F-22 Stealth"),
    SU27_FLANKER("su27_flanker", "Generic Twin-Jet (F-15 / F-14 / F-18 / MiG-29 class, not a specific type model)", "Generic Twin-Jet"),
    SU27_SUKHOI("su27_sukhoi", "Sukhoi Su-27 Flanker", "Su-27"),
    STEALTH_GENERIC("stealth_generic", "Generic Stealth Fighter (F-35 class, not an F-35 model)", "Generic Stealth"),
    DELTA_MIRAGE("delta_mirage", "Mirage / Typhoon Delta", "Delta Wing"),
    COMMERCIAL_AIRLINER("airliner", "Commercial Airliner", "Airliner"),
    HELICOPTER("helicopter", "Tactical Helicopter", "Helicopter"),
    MI24_HIND("mi24_hind", "Mi-24 Hind Attack Helicopter", "Mi-24 Hind"),
    AH64_APACHE("ah64_apache", "AH-64 Apache Attack Helicopter", "AH-64 Apache"),
    CH47_CHINOOK("ch47_chinook", "CH-47 Chinook Tandem-Rotor", "CH-47 Chinook"),
    KA52_ALLIGATOR("ka52_alligator", "Ka-52 Alligator Coaxial Attack", "Ka-52"),
    RAFALE("rafale", "Dassault Rafale Canard Delta", "Rafale"),
    MIRAGE2000("mirage2000", "Mirage 2000 Delta", "Mirage 2000"),
    C130_HERCULES("c130_hercules", "C-130 Hercules Transport", "C-130"),
    CASA_C295("casa_c295", "CASA/Airbus C-295 Transport", "CASA C-295");

    /** Rotor blades live in the exhaust/rotor mesh buffer, so they are drawn as rotor, not as a flame. */
    val isRotorcraft: Boolean
        get() = this == HELICOPTER || this == MI24_HIND || this == AH64_APACHE ||
            this == CH47_CHINOOK || this == KA52_ALLIGATOR

    companion object {
        fun fromId(id: String?): AircraftShape? = entries.firstOrNull { it.id == id }

        fun inferFromTrack(callsign: String, aircraftType: String): AircraftShape {
            val combined = "$callsign $aircraftType".lowercase()
            return when {
                "mi-24" in combined || "mi24" in combined || "mi-35" in combined || "mi35" in combined || "hind" in combined -> MI24_HIND
                "ah-64" in combined || "ah64" in combined || "apache" in combined -> AH64_APACHE
                "ch-47" in combined || "ch47" in combined || "chinook" in combined -> CH47_CHINOOK
                "ka-52" in combined || "ka52" in combined || "alligator" in combined || "hokum" in combined -> KA52_ALLIGATOR
                "f-22" in combined || "f22" in combined || "raptor" in combined -> F22_RAPTOR
                "f-35" in combined || "f35" in combined || "lightning ii" in combined -> STEALTH_GENERIC
                "su-27" in combined || "su27" in combined || "su-30" in combined || "su30" in combined || "su-35" in combined || "su35" in combined || "flanker" in combined -> SU27_SUKHOI
                "f-15" in combined || "f15" in combined || "f-14" in combined || "f-18" in combined || "fa-18" in combined || "mig-29" in combined -> SU27_FLANKER
                "rafale" in combined -> RAFALE
                "mirage 2000" in combined || "mirage2000" in combined || "mirage-2000" in combined || "m2000" in combined -> MIRAGE2000
                "c-295" in combined || "c295" in combined || "casa" in combined -> CASA_C295
                "c-130" in combined || "c130" in combined || "hercules" in combined -> C130_HERCULES
                "mirage" in combined || "rafale" in combined || "typhoon" in combined || "gripen" in combined -> DELTA_MIRAGE
                "737" in combined || "747" in combined || "777" in combined || "a320" in combined || "a330" in combined || "airliner" in combined || "c-17" in combined || "il-76" in combined -> COMMERCIAL_AIRLINER
                "uh-60" in combined || "ah-64" in combined || "mi-8" in combined || "mi-24" in combined || "ka-50" in combined || "heli" in combined || "apache" in combined || "blackhawk" in combined -> HELICOPTER
                else -> F16_VIPER
            }
        }
    }
}

data class AircraftTrack(
    val id: String,
    val callsign: String,
    val aircraftType: String,
    val pilotName: String,
    val coalition: Coalition,
    val colorRole: TrackColorRole,
    val samples: List<TelemetrySample>,
    val createdAtSeconds: Double = samples.firstOrNull()?.timestampSeconds ?: 0.0,
    val removedAtSeconds: Double? = null,
    val shape: AircraftShape = AircraftShape.inferFromTrack(callsign, aircraftType),
    val originalCallsign: String = callsign,
    val originalAircraftType: String = aircraftType
) {
    val lastSampleTimestampSeconds: Double
        get() = samples.lastOrNull()?.timestampSeconds ?: createdAtSeconds

    val activeEndSeconds: Double
        get() = removedAtSeconds?.let { minOf(it, lastSampleTimestampSeconds) } ?: lastSampleTimestampSeconds

    val maxAltitudeFeet: Double get() = samples.maxOfOrNull { it.altitudeFeet } ?: 0.0
    val maxSpeedKnots: Double get() = samples.maxOfOrNull { it.recordedTasKnots ?: it.groundSpeedKnots } ?: 0.0
    val maxGroundSpeedKnots: Double get() = samples.maxOfOrNull { it.groundSpeedKnots } ?: 0.0
    val maxRecordedTasKnots: Double? get() = samples.mapNotNull { it.recordedTasKnots }.maxOrNull()
    val maxRecordedIasKnots: Double? get() = samples.mapNotNull { it.recordedIasKnots }.maxOrNull()
    val maxRecordedMach: Double? get() = samples.mapNotNull { it.recordedMach }.maxOrNull()
    val maxMach: Double get() = maxRecordedMach ?: Double.NaN
    val hasRecordedTas: Boolean get() = samples.any { it.recordedTasKnots != null }
    val hasRecordedHeading: Boolean get() = samples.any { it.recordedHeadingDeg != null }
    val maxGLoad: Double get() = samples.maxOfOrNull { it.gLoad } ?: 1.0
    val minGLoad: Double get() = samples.minOfOrNull { it.gLoad } ?: 1.0
}

enum class TrackColorRole(val color: Color) {
    CYAN(HudCyan),
    AMBER(AmberCaution),
    CRIMSON(BanditCrimson),
    GREEN(AvionicsGreen),
    VIOLET(WingmanViolet)
}

data class FlightRecording(
    val id: String,
    val title: String,
    val theater: String,
    val recordedDate: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val durationSeconds: Double,
    val sourceType: FlightSourceType,
    val referenceLat: Double,
    val referenceLon: Double,
    val tracks: List<AircraftTrack>,
    val events: List<FlightEvent>,
    val rawHeaderPreview: String = "",
    val referenceTimeEpochMs: Long? = null
)

enum class GroundCalibrationMode(val shortLabel: String) {
    AUTO_AGL("GND AUTO"),
    ON_GROUND("ON GND"),
    RAW_MSL("RAW ALT, FLAT GND")
}

data class PlaybackUiState(
    val isPlaying: Boolean = false,
    val currentTimeSeconds: Double = 0.0,
    val speedMultiplier: Float = 1.0f,
    val selectedAircraftId: String = "",
    val cameraPreset: CameraPreset = CameraPreset.ORBIT,
    val gestureMode: ViewportGestureMode = ViewportGestureMode.ORBIT,
    val showTrailHistory: Boolean = true,
    val trailColorMode: TrailColorMode = TrailColorMode.TRACK,
    val radarMode: RadarMode = RadarMode.OFF,
    /** Sun/sky from the recording time; false = fixed daylight. */
    val lightAuto: Boolean = false,
    val sunAzimuthDeg: Float = 40f,
    val sunElevationDeg: Float = 60f,
    val radarRangeKm: Float = 18.52f,
    val compareAircraftId: String = "",
    val showFuturePath: Boolean = true,
    val showDropLines: Boolean = true,
    val showGroundGrid: Boolean = true,
    val showHudLabels: Boolean = true,
    val showWingtipVortices: Boolean = true,
    val terrainReliefScale: Float = 0.0f,
    val aircraftScaleMultiplier: Float = 1.0f,
    val groundCalibrationMode: GroundCalibrationMode = GroundCalibrationMode.AUTO_AGL,
    val customGroundDatumMeters: Double? = null,
    val cameraYawDeg: Float = CameraPreset.ORBIT.defaultYaw,
    val cameraPitchDeg: Float = CameraPreset.ORBIT.defaultPitch,
    val cameraZoom: Float = 2.8f,
    val cameraPanEastKm: Float = 0f,
    val cameraPanNorthKm: Float = 0f,
    val cameraFreeAltKm: Float = 1.8f
)

object TelemetryInterpolator {

    /**
     * Interpolates telemetry strictly between recorded timestamps.
     * Returns null before object creation, after object removal, or beyond available telemetry
     * (never extrapolates beyond recorded timestamps).
     */
    fun sampleAt(track: AircraftTrack, timeSeconds: Double): TelemetrySample? {
        val samples = track.samples
        if (samples.isEmpty()) return null

        val firstTime = samples.first().timestampSeconds
        val lastTime = samples.last().timestampSeconds
        val activeStart = maxOf(track.createdAtSeconds, firstTime)
        if (timeSeconds < activeStart - 1e-6) return null
        if (timeSeconds > lastTime + 1e-6) return null
        val removedAt = track.removedAtSeconds
        if (removedAt != null && timeSeconds > removedAt + 1e-6) return null

        if (samples.size == 1 || timeSeconds <= firstTime + 1e-6) return samples.first()
        if (timeSeconds >= lastTime - 1e-6) return samples.last()

        var low = 0
        var high = samples.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val midVal = samples[mid].timestampSeconds
            if (midVal < timeSeconds) {
                low = mid + 1
            } else if (midVal > timeSeconds) {
                high = mid - 1
            } else {
                return samples[mid]
            }
        }

        val i1 = low.coerceIn(1, samples.lastIndex)
        val i0 = i1 - 1
        val s0 = samples[i0]
        val s1 = samples[i1]
        val dt = s1.timestampSeconds - s0.timestampSeconds
        if (dt <= 1e-6) return s0
        val t = ((timeSeconds - s0.timestampSeconds) / dt).coerceIn(0.0, 1.0)

        val interpGs = lerp(s0.groundSpeedKnots, s1.groundSpeedKnots, t)
        val interpRecTas = lerpNullable(s0.recordedTasKnots, s1.recordedTasKnots, t)
        val interpRecIas = lerpNullable(s0.recordedIasKnots, s1.recordedIasKnots, t)
        val interpRecMach = lerpNullable(s0.recordedMach, s1.recordedMach, t)
        val interpRecHdg = lerpAngleNullable(s0.recordedHeadingDeg, s1.recordedHeadingDeg, t)
        val interpCalcTrack = lerpAngleNullable(s0.calculatedTrackDeg, s1.calculatedTrackDeg, t)

        return TelemetrySample(
            timestampSeconds = timeSeconds,
            latitude = lerp(s0.latitude, s1.latitude, t),
            longitude = lerp(s0.longitude, s1.longitude, t),
            altitudeMeters = lerp(s0.altitudeMeters, s1.altitudeMeters, t),
            radarAltMeters = lerpNullable(s0.radarAltMeters, s1.radarAltMeters, t),
            tasKnots = interpRecTas ?: interpGs,
            iasKnots = interpRecIas ?: Double.NaN,
            mach = interpRecMach ?: Double.NaN,
            headingDeg = lerpAngle(s0.headingDeg, s1.headingDeg, t),
            pitchDeg = lerp(s0.pitchDeg, s1.pitchDeg, t),
            rollDeg = lerpAngleSigned(s0.rollDeg, s1.rollDeg, t),
            verticalSpeedFpm = lerp(s0.verticalSpeedFpm, s1.verticalSpeedFpm, t),
            gLoad = lerp(s0.gLoad, s1.gLoad, t),
            fuelPercent = lerpNullable(s0.fuelPercent, s1.fuelPercent, t),
            groundSpeedKnots = interpGs,
            recordedTasKnots = interpRecTas,
            recordedIasKnots = interpRecIas,
            recordedMach = interpRecMach,
            recordedHeadingDeg = interpRecHdg,
            calculatedTrackDeg = interpCalcTrack,
            hasRecordedGs = s0.hasRecordedGs && s1.hasRecordedGs,
            hasRecordedRoll = s0.hasRecordedRoll && s1.hasRecordedRoll,
            hasRecordedPitch = s0.hasRecordedPitch && s1.hasRecordedPitch,
            estPitchDeg = lerp(s0.estPitchDeg, s1.estPitchDeg, t),
            estRollDeg = lerp(s0.estRollDeg, s1.estRollDeg, t)
        )
    }

    private fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    private fun lerpNullable(a: Double?, b: Double?, t: Double): Double? {
        return when {
            a != null && b != null -> a + (b - a) * t
            else -> a ?: b
        }
    }

    private fun lerpAngleNullable(a: Double?, b: Double?, t: Double): Double? {
        return when {
            a != null && b != null -> lerpAngle(a, b, t)
            else -> a ?: b
        }
    }

    private fun lerpAngle(aDeg: Double, bDeg: Double, t: Double): Double {
        var diff = ((bDeg - aDeg + 540.0) % 360.0) - 180.0
        if (abs(diff) > 180.0) diff -= 360.0
        return ((aDeg + diff * t) % 360.0 + 360.0) % 360.0
    }

    private fun lerpAngleSigned(aDeg: Double, bDeg: Double, t: Double): Double {
        var diff = ((bDeg - aDeg + 540.0) % 360.0) - 180.0
        if (diff < -180.0) diff += 360.0
        val res = aDeg + diff * t
        return when {
            res > 180.0 -> res - 360.0
            res < -180.0 -> res + 360.0
            else -> res
        }
    }
}
