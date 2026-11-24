package com.example.engine.acmi

import com.example.domain.model.Coalition

/**
 * Strongly-typed intermediate records emitted by an ACMI stream tokenizer/parser.
 * Decouples raw file format decoding (ACMI 2.x text, zip, future binary) from
 * telemetry assembly and kinematic derivation.
 */
sealed interface AcmiRecord {
    data class Header(val fileType: String, val fileVersion: String) : AcmiRecord
    data class GlobalProperty(val key: String, val value: String) : AcmiRecord
    data class TimeFrame(val timestampSeconds: Double) : AcmiRecord
    data class ObjectUpdate(
        val objectId: String,
        val timestampSeconds: Double,
        val transform: AcmiTransform?,
        val metadata: AcmiObjectMetadata
    ) : AcmiRecord
    data class ObjectRemove(
        val objectId: String,
        val timestampSeconds: Double
    ) : AcmiRecord
}

data class AcmiTransform(
    val longitude: Double? = null,
    val latitude: Double? = null,
    val altitudeMeters: Double? = null,
    val rollDeg: Double? = null,
    val pitchDeg: Double? = null,
    val yawDeg: Double? = null,
    val uMeters: Double? = null,
    val vMeters: Double? = null,
    val headingDeg: Double? = null,
    val hasInvalidCoordinate: Boolean = false
)

data class AcmiObjectMetadata(
    val name: String? = null,
    val callsign: String? = null,
    val pilot: String? = null,
    val objectType: String? = null,
    val coalition: Coalition? = null,
    val aglMeters: Double? = null,
    val fuelPercent: Double? = null,
    val recordedTasMps: Double? = null,
    val recordedIasMps: Double? = null,
    val recordedMach: Double? = null,
    val recordedGsMps: Double? = null,
    val recordedHeadingDeg: Double? = null
)
