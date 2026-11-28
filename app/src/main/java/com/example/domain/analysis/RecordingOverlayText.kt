package com.example.domain.analysis

import com.example.domain.geo.CoordinateDisplay
import com.example.domain.geo.UnitDisplay
import java.util.Locale

/** Text lines burned into recorded video: aircraft identity, flight data, position (DMS or UTM per the COORD toggle) and time. */
object RecordingOverlayText {
    fun clock(seconds: Double): String {
        val t = Math.max(0L, Math.round(seconds))
        return String.format(Locale.US, "T+%02d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
    }

    fun build(
        callsign: String,
        type: String,
        altitudeMeters: Double?,
        speedKnots: Double?,
        speedLabel: String,
        headingDeg: Double?,
        verticalSpeedFpm: Double?,
        lat: Double,
        lon: Double,
        timeSeconds: Double
    ): List<String> {
        val head = listOf(callsign, type).filter { it.isNotBlank() }.joinToString("  ")
        val flight = ArrayList<String>()
        altitudeMeters?.let { flight.add("ALT " + UnitDisplay.altitudeM(it)) }
        speedKnots?.let { flight.add("$speedLabel " + UnitDisplay.speedKt(it)) }
        headingDeg?.let { flight.add(String.format(Locale.US, "HDG %03d\u00b0", Math.round(((it % 360.0) + 360.0) % 360.0).toInt() % 360)) }
        verticalSpeedFpm?.let { flight.add("VS " + UnitDisplay.verticalSpeedFpm(it)) }
        val out = ArrayList<String>()
        if (head.isNotBlank()) out.add(head)
        if (flight.isNotEmpty()) out.add(flight.joinToString("   "))
        out.add(CoordinateDisplay.format(lat, lon))
        out.add(clock(timeSeconds))
        return out
    }
}
