package com.example.engine.acmi

import com.example.domain.model.FlightRecording
import java.io.InputStream

/**
 * Modular contract for ACMI (Air Combat Maneuvering Instrumentation) parsers.
 * Exposes both full recording parsing and low-level record streaming so future
 * binary ACMI or live UDP/TCP telemetry adapters can plug directly into the assembler.
 */
interface AcmiParser {
    fun canParse(fileName: String): Boolean
    fun decodeRecords(inputStream: InputStream, fileName: String): Result<List<AcmiRecord>>
    fun parse(
        inputStream: InputStream,
        fileName: String,
        fileSizeBytes: Long,
        recordingId: String
    ): Result<FlightRecording>
}
