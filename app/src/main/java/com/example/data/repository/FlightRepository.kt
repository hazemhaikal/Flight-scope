package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.model.AcmiGpxAssociation
import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxRecording
import com.example.engine.acmi.Acmi2xParser
import com.example.engine.convert.TrackFormatConverters
import com.example.engine.acmi.AcmiParser
import com.example.engine.gpx.GpxParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

data class ParsingErrorEntry(
    val fileName: String,
    val sourceKind: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

interface FlightRepository {
    suspend fun loadAllFlights(): List<FlightRecording>
    suspend fun importFromUri(uri: Uri): Result<FlightRecording>
    suspend fun deleteLocalFlight(recordingId: String): Boolean

    suspend fun loadAllGpx(): List<GpxRecording>
    suspend fun importGpxFromUri(uri: Uri): Result<GpxRecording>
    suspend fun deleteLocalGpx(gpxId: String): Boolean

    suspend fun loadAssociations(): Map<String, AcmiGpxAssociation>
    suspend fun saveAssociation(association: AcmiGpxAssociation)
    suspend fun removeAssociation(acmiRecordingId: String)

    fun drainRecentParsingErrors(): List<ParsingErrorEntry> = emptyList()
}

class LocalFlightRepository(
    private val context: Context,
    private val acmiParser: AcmiParser = Acmi2xParser(),
    private val gpxParser: GpxParser = GpxParser()
) : FlightRepository {

    private val libraryDir: File by lazy {
        File(context.filesDir, "acmi_library").apply { mkdirs() }
    }

    private val gpxDir: File by lazy {
        File(context.filesDir, "gpx_library").apply { mkdirs() }
    }

    private val associationsFile: File by lazy {
        File(context.filesDir, "acmi_gpx_associations.json")
    }

    private val errorLock = Any()
    private val recentParsingErrors = mutableListOf<ParsingErrorEntry>()

    private fun recordParsingError(fileName: String, sourceKind: String, error: Throwable?) {
        val msg = error?.message?.takeIf { it.isNotBlank() } ?: "Malformed or unreadable $sourceKind file"
        synchronized(errorLock) {
            if (recentParsingErrors.size >= 24) {
                recentParsingErrors.removeAt(0)
            }
            recentParsingErrors.add(
                ParsingErrorEntry(
                    fileName = fileName,
                    sourceKind = sourceKind,
                    message = msg
                )
            )
        }
    }

    override fun drainRecentParsingErrors(): List<ParsingErrorEntry> = synchronized(errorLock) {
        if (recentParsingErrors.isEmpty()) return emptyList()
        val copy = recentParsingErrors.toList()
        recentParsingErrors.clear()
        copy
    }

    override suspend fun loadAllFlights(): List<FlightRecording> = withContext(Dispatchers.IO) {
        val localFiles = libraryDir.listFiles()
            ?.filter { it.isFile && acmiParser.canParse(it.name) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

        localFiles.mapNotNull { file ->
            runCatching {
                file.inputStream().use { stream ->
                    acmiParser.parse(
                        inputStream = stream,
                        fileName = file.name,
                        fileSizeBytes = file.length(),
                        recordingId = "local_${file.name}"
                    ).getOrThrow()
                }
            }.onFailure { err ->
                recordParsingError(file.name, "ACMI", err)
            }.getOrNull()
        }
    }

    override suspend fun importFromUri(uri: Uri): Result<FlightRecording> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri) ?: "flight_${System.currentTimeMillis()}.txt.acmi"
            val safeName = sanitizeAcmiFileName(rawName)
            val targetFile = uniqueTargetFile(libraryDir, safeName, "acmi")
            val tempFile = File.createTempFile("import_acmi_", ".tmp", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().buffered().use { output ->
                        input.copyTo(output)
                    }
                } ?: error("Unable to open selected file stream.")

                val fileSize = tempFile.length()
                require(fileSize > 0L) { "Selected ACMI file is empty." }

                val parsed = tempFile.inputStream().buffered().use { stream ->
                    acmiParser.parse(
                        inputStream = stream,
                        fileName = targetFile.name,
                        fileSizeBytes = fileSize,
                        recordingId = "local_${targetFile.name}"
                    ).getOrThrow()
                }

                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                parsed
            } finally {
                if (tempFile.exists()) tempFile.delete()
            }
        }
    }

    override suspend fun deleteLocalFlight(recordingId: String): Boolean = withContext(Dispatchers.IO) {
        if (!recordingId.startsWith("local_")) return@withContext false
        val fileName = recordingId.removePrefix("local_")
        val file = File(libraryDir, fileName)
        val deleted = if (file.exists()) file.delete() else false
        if (deleted) {
            removeAssociationInternal(recordingId)
        }
        deleted
    }

    override suspend fun loadAllGpx(): List<GpxRecording> = withContext(Dispatchers.IO) {
        val localFiles = gpxDir.listFiles()
            ?.filter { it.isFile && gpxParser.canParse(it.name) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

        localFiles.mapNotNull { file ->
            runCatching {
                file.inputStream().use { stream ->
                    gpxParser.parse(
                        inputStream = stream,
                        fileName = file.name,
                        fileSizeBytes = file.length(),
                        recordingId = "gpx_${file.name}"
                    ).getOrThrow()
                }
            }.onFailure { err ->
                recordParsingError(file.name, "GPX", err)
            }.getOrNull()
        }
    }

    override suspend fun importGpxFromUri(uri: Uri): Result<GpxRecording> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri) ?: "track_${System.currentTimeMillis()}.gpx"
            val sourceIsConvertible = TrackFormatConverters.isConvertible(rawName)
            val safeName = sanitizeGpxFileName(
                if (sourceIsConvertible) rawName.substringBeforeLast('.') + ".gpx" else rawName
            )
            val targetFile = uniqueTargetFile(gpxDir, safeName, "gpx")
            val tempFile = File.createTempFile("import_gpx_", ".tmp", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().buffered().use { output ->
                        input.copyTo(output)
                    }
                } ?: error("Unable to open selected GPX file stream.")

                // KML and CSV tracks are converted to GPX text (streamed to a second temp file)
                // so they use the same parser. Oversized inputs are rejected up front.
                if (sourceIsConvertible) {
                    require(tempFile.length() > 0L) { "Selected track file is empty." }
                    require(tempFile.length() <= MAX_CONVERTIBLE_FILE_BYTES) {
                        "File is larger than ${MAX_CONVERTIBLE_FILE_BYTES / (1024 * 1024)} MB. Split or simplify it."
                    }
                    val convertedFile = File.createTempFile("import_conv_", ".tmp", context.cacheDir)
                    try {
                        tempFile.inputStream().buffered().use { stream ->
                            convertedFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                                if (TrackFormatConverters.isKml(rawName)) {
                                    TrackFormatConverters.kmlToGpx(stream, writer)
                                } else {
                                    TrackFormatConverters.csvToGpx(
                                        stream,
                                        writer,
                                        rawName.substringBeforeLast('.').replace('_', ' ').ifBlank { "CSV track" }
                                    )
                                }
                            }
                        }
                        convertedFile.copyTo(tempFile, overwrite = true)
                    } finally {
                        convertedFile.delete()
                    }
                }

                val fileSize = tempFile.length()
                require(fileSize > 0L) { "Selected GPX file is empty." }

                val parsed = tempFile.inputStream().buffered().use { stream ->
                    gpxParser.parse(
                        inputStream = stream,
                        fileName = targetFile.name,
                        fileSizeBytes = fileSize,
                        recordingId = "gpx_${targetFile.name}"
                    ).getOrThrow()
                }

                // Preserve original imported GPX file bytes locally
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                parsed
            } finally {
                if (tempFile.exists()) tempFile.delete()
            }
        }
    }

    override suspend fun deleteLocalGpx(gpxId: String): Boolean = withContext(Dispatchers.IO) {
        if (!gpxId.startsWith("gpx_")) return@withContext false
        val fileName = gpxId.removePrefix("gpx_")
        val file = File(gpxDir, fileName)
        val deleted = if (file.exists()) file.delete() else false
        if (deleted) {
            val current = readAssociationsInternal().toMutableMap()
            val toRemove = current.filterValues { it.gpxRecordingId == gpxId }.keys.toList()
            if (toRemove.isNotEmpty()) {
                toRemove.forEach { current.remove(it) }
                writeAssociationsInternal(current)
            }
        }
        deleted
    }

    override suspend fun loadAssociations(): Map<String, AcmiGpxAssociation> = withContext(Dispatchers.IO) {
        readAssociationsInternal()
    }

    override suspend fun saveAssociation(association: AcmiGpxAssociation) = withContext(Dispatchers.IO) {
        val current = readAssociationsInternal().toMutableMap()
        current[association.acmiRecordingId] = association
        writeAssociationsInternal(current)
    }

    override suspend fun removeAssociation(acmiRecordingId: String) = withContext(Dispatchers.IO) {
        removeAssociationInternal(acmiRecordingId)
    }

    private fun removeAssociationInternal(acmiRecordingId: String) {
        val current = readAssociationsInternal().toMutableMap()
        if (current.remove(acmiRecordingId) != null) {
            writeAssociationsInternal(current)
        }
    }

    private fun readAssociationsInternal(): Map<String, AcmiGpxAssociation> {
        if (!associationsFile.exists()) return emptyMap()
        return runCatching {
            val raw = associationsFile.readText()
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, AcmiGpxAssociation>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val acmiId = obj.optString("acmiRecordingId")
                val gpxId = obj.optString("gpxRecordingId")
                val sync = obj.optBoolean("syncByTimestamp", true)
                if (acmiId.isNotBlank() && gpxId.isNotBlank()) {
                    map[acmiId] = AcmiGpxAssociation(
                        acmiRecordingId = acmiId,
                        gpxRecordingId = gpxId,
                        syncByTimestamp = sync
                    )
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun writeAssociationsInternal(map: Map<String, AcmiGpxAssociation>) {
        val arr = JSONArray()
        map.values.forEach { assoc ->
            arr.put(
                JSONObject().apply {
                    put("acmiRecordingId", assoc.acmiRecordingId)
                    put("gpxRecordingId", assoc.gpxRecordingId)
                    put("syncByTimestamp", assoc.syncByTimestamp)
                }
            )
        }
        associationsFile.writeText(arr.toString())
    }

    private fun resolveDisplayName(uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        }.getOrNull()
        if (queried != null) return queried
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun sanitizeAcmiFileName(name: String): String {
        val clean = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (acmiParser.canParse(clean)) clean else "$clean.txt.acmi"
    }

    private companion object {
        const val MAX_CONVERTIBLE_FILE_BYTES = 150L * 1024L * 1024L
    }

    private fun sanitizeGpxFileName(name: String): String {
        val clean = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (gpxParser.canParse(clean)) clean else "$clean.gpx"
    }

    private fun uniqueTargetFile(dir: File, fileName: String, defaultExt: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val stem = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', defaultExt)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$counter.$ext")
            counter++
        }
        return candidate
    }
}
