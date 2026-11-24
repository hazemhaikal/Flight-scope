package com.example.data.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.domain.model.GeoBounds
import com.example.domain.model.MapLayerType
import com.example.domain.model.MapTileCoord
import com.example.domain.model.OfflineMapRegion
import com.example.domain.model.SlippyTileMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ViewportTileAvailability(
    val cachedCount: Int,
    val expectedCount: Int
)

/**
 * Off-UI-thread offline map tile cache & policy-compliant corridor downloader.
 *
 * Tiles are cached privately in app internal storage (filesDir/offline_map_tiles)
 * without requiring legacy external storage permissions.
 *
 * Supports dynamic high-zoom tile loading (up to Z20) with automatic parent-tile
 * overzoom synthesis when remote providers lack ultra-high-zoom imagery in remote regions
 * or when zooming in beyond cached offline corridor zoom levels.
 */
class OfflineMapCacheManager(
    private val context: Context,
    private val cacheRootDir: File = File(context.filesDir, "offline_map_tiles"),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build(),
    private val tileUrlResolver: (MapLayerType, Int, Int, Int) -> String = { layer, z, x, y ->
        layer.tileUrl(z, x, y)
    }
) {
    private val regionsFile: File
        get() = File(cacheRootDir, "regions.json")

    private val lock = Any()

    init {
        if (!cacheRootDir.exists()) {
            cacheRootDir.mkdirs()
        }
    }

    fun isDeviceOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun tileFile(layer: MapLayerType, z: Int, x: Int, y: Int): File {
        return File(cacheRootDir, "${layer.id}/$z/$x/$y.tile")
    }

    fun hasCachedTile(layer: MapLayerType, z: Int, x: Int, y: Int): Boolean {
        val file = tileFile(layer, z, x, y)
        return file.exists() && file.length() > 0L
    }

    fun readCachedTileBytes(layer: MapLayerType, z: Int, x: Int, y: Int): ByteArray? {
        val file = tileFile(layer, z, x, y)
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    /**
     * Reads tile bytes from local disk cache or, when [allowNetwork] is true, fetches the tile
     * over HTTPS with automatic mirror failover and persists it to disk cache.
     * When zooming into high zoom levels (`z >= 14`) where native tiles may be unavailable
     * for a remote desert/ocean sector (or when zooming beyond cached offline levels),
     * automatically synthesizes a sharp overzoomed sub-tile from the nearest parent zoom level.
     */
    fun getOrFetchTileBytes(
        layer: MapLayerType,
        z: Int,
        x: Int,
        y: Int,
        allowNetwork: Boolean
    ): ByteArray? {
        val requestedZ = z.coerceIn(layer.minZoom, 20)
        val gridCount = 1 shl requestedZ
        val normX = ((x % gridCount) + gridCount) % gridCount
        val normY = y.coerceIn(0, gridCount - 1)

        // 1. Check exact tile in local cache first
        readCachedTileBytes(layer, requestedZ, normX, normY)?.let { return it }

        // 2. If within native provider zoom range and network is allowed, fetch native tile
        if (allowNetwork && requestedZ <= layer.maxZoom) {
            fetchSingleTileFromNetwork(layer, requestedZ, normX, normY)?.let { return it }
        }

        // 3. High-zoom parent tile overzoom synthesis (supports Z14..Z20 seamlessly)
        if (requestedZ >= 14) {
            synthesizeOverzoomedTile(
                layer = layer,
                targetZ = requestedZ,
                targetX = normX,
                targetY = normY,
                allowNetwork = allowNetwork && !hasCustomUrlOverride()
            )?.let { return it }
        }

        return null
    }

    private fun fetchSingleTileFromNetwork(
        layer: MapLayerType,
        z: Int,
        x: Int,
        y: Int
    ): ByteArray? {
        val urls = candidateUrlsForTile(layer, z, x, y)
        val targetFile = tileFile(layer, z, x, y)

        for (url in urls) {
            val fetched = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "image/png,image/jpeg,image/webp,image/*,*/*;q=0.8")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bodyBytes = response.body?.bytes() ?: return@use null
                    if (!isValidImageTile(bodyBytes)) return@use null
                    writeTileBytesAtomically(targetFile, bodyBytes)
                    bodyBytes
                }
            }.getOrNull()
            if (fetched != null) {
                return fetched
            }
        }
        return null
    }

    /**
     * Synthesizes a high-zoom tile (`targetZ`, `targetX`, `targetY`) by cropping and bilinearly
     * upscaling the corresponding quadrant from the nearest available parent tile (`targetZ - 1` .. `11`).
     */
    private fun synthesizeOverzoomedTile(
        layer: MapLayerType,
        targetZ: Int,
        targetX: Int,
        targetY: Int,
        allowNetwork: Boolean
    ): ByteArray? {
        val minParentZ = 11.coerceAtLeast(layer.minZoom)
        for (delta in 1..4) {
            val parentZ = targetZ - delta
            if (parentZ < minParentZ) break
            if (parentZ > layer.maxZoom) continue

            val parentX = targetX shr delta
            val parentY = targetY shr delta

            val parentBytes = readCachedTileBytes(layer, parentZ, parentX, parentY)
                ?: if (allowNetwork) fetchSingleTileFromNetwork(layer, parentZ, parentX, parentY) else null
            if (parentBytes == null) continue

            val croppedBytes = runCatching {
                val parentBmp = BitmapFactory.decodeByteArray(parentBytes, 0, parentBytes.size)
                    ?: return@runCatching null
                val w = parentBmp.width
                val h = parentBmp.height
                if (w < 2 || h < 2) return@runCatching null
                val div = 1 shl delta
                val subW = (w / div).coerceAtLeast(1)
                val subH = (h / div).coerceAtLeast(1)
                val subX = ((targetX and (div - 1)) * subW).coerceIn(0, (w - subW).coerceAtLeast(0))
                val subY = ((targetY and (div - 1)) * subH).coerceIn(0, (h - subH).coerceAtLeast(0))

                val subBmp = Bitmap.createBitmap(parentBmp, subX, subY, subW, subH)
                val scaledBmp = Bitmap.createScaledBitmap(subBmp, layer.tileSizePx, layer.tileSizePx, true)
                val out = ByteArrayOutputStream(16384)
                scaledBmp.compress(Bitmap.CompressFormat.PNG, 92, out)
                out.toByteArray().takeIf { isValidImageTile(it) }
            }.getOrNull() ?: parentBytes.takeIf { isValidImageTile(it) }

            if (croppedBytes != null) {
                return croppedBytes
            }
        }
        return null
    }

    private fun candidateUrlsForTile(layer: MapLayerType, z: Int, x: Int, y: Int): List<String> {
        return if (hasCustomUrlOverride()) {
            listOf(tileUrlResolver(layer, z, x, y))
        } else {
            layer.candidateTileUrls(z, x, y)
        }
    }

    private fun writeTileBytesAtomically(targetFile: File, bodyBytes: ByteArray) {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmpFile = File(parent, "${targetFile.name}_${Thread.currentThread().id}.tmp")
        try {
            tmpFile.writeBytes(bodyBytes)
            if (!tmpFile.renameTo(targetFile)) {
                targetFile.writeBytes(bodyBytes)
                tmpFile.delete()
            }
        } finally {
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

    suspend fun countViewportTileAvailability(
        layer: MapLayerType,
        bounds: GeoBounds,
        zoom: Int
    ): ViewportTileAvailability = withContext(Dispatchers.IO) {
        val safeZoom = zoom.coerceIn(layer.minZoom, layer.maxZoom)
        val visibleTiles = SlippyTileMath.computeCorridorTiles(
            bounds = bounds,
            zoomLevels = safeZoom..safeZoom,
            maxTiles = 64
        )
        var cached = 0
        for (tile in visibleTiles) {
            if (hasCachedTile(layer, tile.zoom, tile.x, tile.y)) {
                cached++
            }
        }
        ViewportTileAvailability(
            cachedCount = cached,
            expectedCount = visibleTiles.size
        )
    }

    suspend fun loadRegions(): List<OfflineMapRegion> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            readRegionsLocked()
        }
    }

    suspend fun seedTileBytesForCache(
        layer: MapLayerType,
        z: Int,
        x: Int,
        y: Int,
        bytes: ByteArray
    ) = withContext(Dispatchers.IO) {
        require(isValidImageTile(bytes)) { "Tile bytes must be a valid PNG or JPEG image." }
        val file = tileFile(layer, z, x, y)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    suspend fun downloadCorridor(
        regionName: String,
        layer: MapLayerType,
        bounds: GeoBounds,
        zoomRange: IntRange = 9..12,
        maxTiles: Int = 220,
        requestDelayMs: Long = 20L,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<OfflineMapRegion> = withContext(Dispatchers.IO) {
        if (!layer.offlineDownloadAllowed) {
            return@withContext Result.failure(
                IllegalStateException(
                    "${layer.label} (${layer.licenseName}) does not permit bulk offline tile downloading. " +
                        "Select Satellite or Elevation (USGS Public Domain) to cache tiles offline."
                )
            )
        }
        if (!isDeviceOnline() && !hasCustomUrlOverride()) {
            return@withContext Result.failure(
                IllegalStateException("Device is offline. Connect to a network to download map tiles.")
            )
        }

        val clampedRange = zoomRange.first.coerceIn(layer.minZoom, layer.maxZoom)..
            zoomRange.last.coerceIn(layer.minZoom, layer.maxZoom)
        val paddedBounds = bounds.padded(0.03)
        val tiles = SlippyTileMath.computeCorridorTiles(
            bounds = paddedBounds,
            zoomLevels = clampedRange,
            maxTiles = maxTiles
        )
        if (tiles.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("No tiles computed for the requested geographic corridor.")
            )
        }

        var completed = 0
        var totalBytes = 0L
        var savedTiles = 0
        var lastError: String? = null

        for (tile in tiles) {
            coroutineContext.ensureActive()
            val existing = tileFile(layer, tile.zoom, tile.x, tile.y)
            if (existing.exists() && existing.length() > 0L) {
                savedTiles++
                totalBytes += existing.length()
                completed++
                onProgress(completed, tiles.size)
                continue
            }

            val urls = candidateUrlsForTile(layer, tile.zoom, tile.x, tile.y)
            var tileSuccessBytes: Long? = null
            var tileFailMsg: String? = null

            for (url in urls) {
                try {
                    val request = Request.Builder()
                        .url(url)
                        .header("User-Agent", USER_AGENT)
                        .header("Accept", "image/png,image/jpeg,image/webp,image/*,*/*;q=0.8")
                        .build()
                    val count = httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("HTTP ${response.code} for z=${tile.zoom} x=${tile.x} y=${tile.y}")
                        }
                        val bodyBytes = response.body?.bytes()
                            ?: error("Empty tile response for z=${tile.zoom}")
                        if (!isValidImageTile(bodyBytes)) {
                            error("Tile response was not a valid PNG/JPEG image")
                        }
                        writeTileBytesAtomically(existing, bodyBytes)
                        bodyBytes.size.toLong()
                    }
                    tileSuccessBytes = count
                    break
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    tileFailMsg = t.message
                }
            }

            if (tileSuccessBytes != null) {
                savedTiles++
                totalBytes += tileSuccessBytes
            } else {
                lastError = tileFailMsg
            }

            completed++
            onProgress(completed, tiles.size)
            if (requestDelayMs > 0L && completed < tiles.size) {
                delay(requestDelayMs)
            }
        }

        if (savedTiles == 0) {
            return@withContext Result.failure(
                IllegalStateException(lastError ?: "No map tiles could be downloaded for this corridor.")
            )
        }

        val region = OfflineMapRegion(
            id = "region_${UUID.randomUUID().toString().take(8)}",
            name = regionName.ifBlank { "Flight Corridor" },
            layerId = layer.id,
            bounds = paddedBounds,
            minZoom = clampedRange.first,
            maxZoom = clampedRange.last,
            tileCount = savedTiles,
            sizeBytes = totalBytes,
            downloadedAtEpochMs = System.currentTimeMillis()
        )

        synchronized(lock) {
            val existingRegions = readRegionsLocked().toMutableList()
            existingRegions.add(0, region)
            writeRegionsLocked(existingRegions)
        }

        Result.success(region)
    }

    suspend fun deleteRegion(regionId: String): Boolean = withContext(Dispatchers.IO) {
        val removed = synchronized(lock) {
            val regions = readRegionsLocked().toMutableList()
            val target = regions.firstOrNull { it.id == regionId } ?: return@synchronized null
            regions.removeAll { it.id == regionId }
            writeRegionsLocked(regions)
            target
        } ?: return@withContext false

        val layer = MapLayerType.entries.firstOrNull { it.id == removed.layerId } ?: return@withContext true
        val otherRegionsSameLayer = loadRegions().filter { it.layerId == removed.layerId }
        val protectedTiles = otherRegionsSameLayer.flatMapTo(HashSet()) { region ->
            SlippyTileMath.computeCorridorTiles(
                bounds = region.bounds,
                zoomLevels = region.minZoom..region.maxZoom,
                maxTiles = 400
            )
        }

        val candidateTiles = SlippyTileMath.computeCorridorTiles(
            bounds = removed.bounds,
            zoomLevels = removed.minZoom..removed.maxZoom,
            maxTiles = 400
        )
        for (tile in candidateTiles) {
            if (tile !in protectedTiles) {
                tileFile(layer, tile.zoom, tile.x, tile.y).delete()
            }
        }
        true
    }

    suspend fun clearAllTiles(): Unit = withContext(Dispatchers.IO) {
        synchronized(lock) {
            cacheRootDir.deleteRecursively()
            cacheRootDir.mkdirs()
        }
    }

    private fun hasCustomUrlOverride(): Boolean {
        val probe = tileUrlResolver(MapLayerType.SATELLITE, 5, 10, 10)
        return !probe.startsWith("https://basemap.nationalmap.gov/")
    }

    private fun readRegionsLocked(): List<OfflineMapRegion> {
        if (!regionsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(regionsFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val b = obj.getJSONObject("bounds")
                    add(
                        OfflineMapRegion(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            layerId = obj.getString("layerId"),
                            bounds = GeoBounds(
                                minLat = b.getDouble("minLat"),
                                maxLat = b.getDouble("maxLat"),
                                minLon = b.getDouble("minLon"),
                                maxLon = b.getDouble("maxLon")
                            ),
                            minZoom = obj.getInt("minZoom"),
                            maxZoom = obj.getInt("maxZoom"),
                            tileCount = obj.getInt("tileCount"),
                            sizeBytes = obj.getLong("sizeBytes"),
                            downloadedAtEpochMs = obj.getLong("downloadedAtEpochMs")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeRegionsLocked(regions: List<OfflineMapRegion>) {
        if (!cacheRootDir.exists()) cacheRootDir.mkdirs()
        val arr = JSONArray()
        for (region in regions) {
            val obj = JSONObject().apply {
                put("id", region.id)
                put("name", region.name)
                put("layerId", region.layerId)
                put("minZoom", region.minZoom)
                put("maxZoom", region.maxZoom)
                put("tileCount", region.tileCount)
                put("sizeBytes", region.sizeBytes)
                put("downloadedAtEpochMs", region.downloadedAtEpochMs)
                put(
                    "bounds",
                    JSONObject().apply {
                        put("minLat", region.bounds.minLat)
                        put("maxLat", region.bounds.maxLat)
                        put("minLon", region.bounds.minLon)
                        put("maxLon", region.bounds.maxLon)
                    }
                )
            }
            arr.put(obj)
        }
        regionsFile.writeText(arr.toString(2))
    }

    companion object {
        const val USER_AGENT = "FlightScope-Android/1.0 (Aviation Telemetry Viewer)"

        fun isValidImageTile(bytes: ByteArray): Boolean {
            if (bytes.size < 12) return false
            // PNG signature: 89 50 4E 47 0D 0A 1A 0A
            val isPng = bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            // JPEG signature: FF D8 FF
            val isJpeg = bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            // WEBP signature: RIFF....WEBP
            val isWebp = bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            return isPng || isJpeg || isWebp
        }
    }
}
