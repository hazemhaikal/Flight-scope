package com.example.domain.model

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

enum class MapLayerType(
    val id: String,
    val label: String,
    val tileSourceName: String,
    val attribution: String,
    val licenseName: String,
    val minZoom: Int,
    val maxZoom: Int,
    val tileSizePx: Int,
    val offlineDownloadAllowed: Boolean,
    val policyNote: String,
    private val urlBuilder: (z: Int, x: Int, y: Int) -> String
) {
    STANDARD(
        id = "osm_standard",
        label = "Standard",
        tileSourceName = "FlightScope-OSM-Standard",
        attribution = "© OpenStreetMap contributors (ODbL)",
        licenseName = "ODbL 1.0 / OSM Tile Usage Policy",
        minZoom = 2,
        maxZoom = 19,
        tileSizePx = 256,
        offlineDownloadAllowed = false,
        policyNote = "OSM Tile Usage Policy permits live viewing with app attribution; bulk offline downloads are disabled.",
        urlBuilder = { z, x, y -> "https://tile.openstreetmap.org/$z/$x/$y.png" }
    ),
    SATELLITE(
        id = "usgs_imagery",
        label = "Satellite",
        tileSourceName = "FlightScope-USGS-Imagery",
        attribution = "Imagery: USGS The National Map (Public Domain)",
        licenseName = "U.S. Government Public Domain (CC0)",
        minZoom = 2,
        maxZoom = 19,
        tileSizePx = 256,
        offlineDownloadAllowed = true,
        policyNote = "USGS Public Domain imagery permits bounded corridor offline caching for offline flight analysis.",
        urlBuilder = { z, x, y ->
            "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/$z/$y/$x"
        }
    ),
    TOPOGRAPHICAL(
        id = "opentopomap_topo",
        label = "Topographical",
        tileSourceName = "FlightScope-OpenTopoMap",
        attribution = "© OpenTopoMap (CC-BY-SA) • SRTM Contours",
        licenseName = "CC-BY-SA 3.0 / OpenTopoMap Tile Usage Policy",
        minZoom = 2,
        maxZoom = 18,
        tileSizePx = 256,
        offlineDownloadAllowed = false,
        policyNote = "OpenTopoMap provides terrain contours and elevation shading with attribution; bulk offline downloads are disabled.",
        urlBuilder = { z, x, y ->
            "https://tile.opentopomap.org/$z/$x/$y.png"
        }
    ),
    ELEVATION(
        id = "usgs_relief",
        label = "Elevation",
        tileSourceName = "FlightScope-USGS-3DEP-Relief",
        attribution = "Relief: USGS 3DEP Shaded Relief (Public Domain) + Recorded Elevation Overlay",
        licenseName = "U.S. Government Public Domain (CC0)",
        minZoom = 2,
        maxZoom = 18,
        tileSizePx = 256,
        offlineDownloadAllowed = true,
        policyNote = "USGS 3DEP relief supports offline caching and overlays actual recorded altitude/elevation color gradients.",
        urlBuilder = { z, x, y ->
            "https://basemap.nationalmap.gov/arcgis/rest/services/USGSShadedReliefOnly/MapServer/tile/$z/$y/$x"
        }
    );

    fun tileUrl(z: Int, x: Int, y: Int): String = urlBuilder(z, x, y)

    /**
     * Ordered candidate URLs for live tile fetching and corridor caching.
     * Provides global coverage (including Middle East/Egypt, Europe, Asia, Americas)
     * and automatic failover when regional or community servers rate-limit or lack high-zoom coverage.
     */
    fun candidateTileUrls(z: Int, x: Int, y: Int): List<String> {
        val center = SlippyTileMath.tileToBounds(z, x, y)
        val isInContiguousUs = center.centerLat in 24.0..50.0 && center.centerLon in -125.0..-66.0
        val sub = when ((x + y) and 3) {
            0 -> "a"
            1 -> "b"
            else -> "c"
        }
        return when (this) {
            STANDARD -> listOf(
                "https://tile.openstreetmap.org/$z/$x/$y.png",
                "https://$sub.basemaps.cartocdn.com/rastertiles/voyager/$z/$x/$y.png",
                "https://services.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
            )
            SATELLITE -> if (isInContiguousUs || z <= 7) {
                listOf(
                    "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/$z/$y/$x",
                    "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
                )
            } else {
                listOf(
                    "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x",
                    "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/$z/$y/$x"
                )
            }
            TOPOGRAPHICAL -> listOf(
                "https://$sub.tile.opentopomap.org/$z/$x/$y.png",
                "https://tile.opentopomap.org/$z/$x/$y.png",
                "https://services.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$z/$y/$x"
            )
            ELEVATION -> if (isInContiguousUs || z <= 7) {
                listOf(
                    "https://basemap.nationalmap.gov/arcgis/rest/services/USGSShadedReliefOnly/MapServer/tile/$z/$y/$x",
                    "https://services.arcgisonline.com/ArcGIS/rest/services/World_Shaded_Relief/MapServer/tile/$z/$y/$x",
                    "https://services.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$z/$y/$x"
                )
            } else {
                listOf(
                    "https://services.arcgisonline.com/ArcGIS/rest/services/World_Shaded_Relief/MapServer/tile/$z/$y/$x",
                    "https://services.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$z/$y/$x",
                    "https://basemap.nationalmap.gov/arcgis/rest/services/USGSShadedReliefOnly/MapServer/tile/$z/$y/$x"
                )
            }
        }
    }
}

data class GeoBounds(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    val centerLat: Double get() = (minLat + maxLat) * 0.5
    val centerLon: Double get() = (minLon + maxLon) * 0.5

    fun contains(lat: Double, lon: Double): Boolean =
        lat in minLat..maxLat && lon in minLon..maxLon

    fun padded(padDeg: Double): GeoBounds = GeoBounds(
        minLat = (minLat - padDeg).coerceAtLeast(-85.0),
        maxLat = (maxLat + padDeg).coerceAtMost(85.0),
        minLon = (minLon - padDeg).coerceAtLeast(-180.0),
        maxLon = (maxLon + padDeg).coerceAtMost(180.0)
    )
}

data class MapTileCoord(
    val zoom: Int,
    val x: Int,
    val y: Int
)

data class OfflineMapRegion(
    val id: String,
    val name: String,
    val layerId: String,
    val bounds: GeoBounds,
    val minZoom: Int,
    val maxZoom: Int,
    val tileCount: Int,
    val sizeBytes: Long,
    val downloadedAtEpochMs: Long
)

data class MapViewportStatus(
    val centerLat: Double = 0.0,
    val centerLon: Double = 0.0,
    val zoomLevel: Double = 10.0,
    val bearingDeg: Float = 0f,
    val metersPerPixel: Double = 0.0,
    val cachedTilesInViewport: Int = 0,
    val expectedTilesInViewport: Int = 0,
    val isNetworkOnline: Boolean = false,
    val forceOfflineMode: Boolean = false
) {
    val isOfflineEffective: Boolean
        get() = forceOfflineMode || !isNetworkOnline

    val isMapDataUnavailableOffline: Boolean
        get() = isOfflineEffective && expectedTilesInViewport > 0 && cachedTilesInViewport == 0

    val isPartialOfflineCache: Boolean
        get() = isOfflineEffective && cachedTilesInViewport > 0 && cachedTilesInViewport < expectedTilesInViewport

    val isFullyCachedOffline: Boolean
        get() = expectedTilesInViewport > 0 && cachedTilesInViewport >= expectedTilesInViewport
}

sealed interface MapDownloadState {
    data object Idle : MapDownloadState
    data class Downloading(
        val regionName: String,
        val layer: MapLayerType,
        val completedTiles: Int,
        val totalTiles: Int
    ) : MapDownloadState

    data class Completed(val region: OfflineMapRegion) : MapDownloadState
    data class Failed(val message: String) : MapDownloadState
}

object SlippyTileMath {

    private const val MAX_MERCATOR_LAT = 85.05112878

    fun latLonToTile(lat: Double, lon: Double, zoom: Int): MapTileCoord {
        val safeZoom = zoom.coerceIn(0, 20)
        val n = 1 shl safeZoom
        val clampedLat = lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val normLon = ((lon + 180.0) / 360.0)
        val x = (normLon * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(clampedLat)
        val yDouble = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        val y = yDouble.toInt().coerceIn(0, n - 1)
        return MapTileCoord(zoom = safeZoom, x = x, y = y)
    }

    fun tileToBounds(z: Int, x: Int, y: Int): GeoBounds {
        val n = (1 shl z.coerceIn(0, 20)).toDouble()
        val minLon = x / n * 360.0 - 180.0
        val maxLon = (x + 1) / n * 360.0 - 180.0
        val maxLat = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / n))))
        val minLat = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * (y + 1) / n))))
        return GeoBounds(minLat = minLat, maxLat = maxLat, minLon = minLon, maxLon = maxLon)
    }

    fun computeCorridorTiles(
        bounds: GeoBounds,
        zoomLevels: IntRange,
        maxTiles: Int = 350
    ): List<MapTileCoord> {
        val result = ArrayList<MapTileCoord>()
        for (z in zoomLevels) {
            val nw = latLonToTile(bounds.maxLat, bounds.minLon, z)
            val se = latLonToTile(bounds.minLat, bounds.maxLon, z)
            val xStart = minOf(nw.x, se.x)
            val xEnd = maxOf(nw.x, se.x)
            val yStart = minOf(nw.y, se.y)
            val yEnd = maxOf(nw.y, se.y)
            for (x in xStart..xEnd) {
                for (y in yStart..yEnd) {
                    if (result.size >= maxTiles) return result
                    result.add(MapTileCoord(zoom = z, x = x, y = y))
                }
            }
        }
        return result
    }

    fun computeBoundsForTracks(
        acmi: FlightRecording?,
        gpx: GpxRecording?
    ): GeoBounds? {
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        var found = false

        acmi?.tracks?.forEach { track ->
            track.samples.forEach { s ->
                found = true
                if (s.latitude < minLat) minLat = s.latitude
                if (s.latitude > maxLat) maxLat = s.latitude
                if (s.longitude < minLon) minLon = s.longitude
                if (s.longitude > maxLon) maxLon = s.longitude
            }
        }

        gpx?.tracks?.forEach { track ->
            track.points.forEach { p ->
                found = true
                if (p.latitude < minLat) minLat = p.latitude
                if (p.latitude > maxLat) maxLat = p.latitude
                if (p.longitude < minLon) minLon = p.longitude
                if (p.longitude > maxLon) maxLon = p.longitude
            }
        }

        gpx?.waypoints?.forEach { w ->
            found = true
            if (w.latitude < minLat) minLat = w.latitude
            if (w.latitude > maxLat) maxLat = w.latitude
            if (w.longitude < minLon) minLon = w.longitude
            if (w.longitude > maxLon) maxLon = w.longitude
        }

        if (!found) return null
        return GeoBounds(minLat, maxLat, minLon, maxLon)
    }

    /**
     * Maps actual recorded altitude/elevation (m) onto an aviation hypsometric color gradient:
     * Cyan (low) -> Emerald Green (mid-low) -> Amber (mid-high) -> Magenta/Crimson (high).
     */
    fun elevationToColorArgb(
        elevationMeters: Double,
        minElevationMeters: Double,
        maxElevationMeters: Double
    ): Int {
        val span = (maxElevationMeters - minElevationMeters).coerceAtLeast(1.0)
        val t = ((elevationMeters - minElevationMeters) / span).coerceIn(0.0, 1.0).toFloat()
        val r: Int
        val g: Int
        val b: Int
        when {
            t < 0.33f -> {
                val u = t / 0.33f
                r = (0 + (46 - 0) * u).toInt()
                g = (229 + (232 - 229) * u).toInt()
                b = (255 + (135 - 255) * u).toInt()
            }
            t < 0.67f -> {
                val u = (t - 0.33f) / 0.34f
                r = (46 + (255 - 46) * u).toInt()
                g = (232 + (179 - 232) * u).toInt()
                b = (135 + (0 - 135) * u).toInt()
            }
            else -> {
                val u = (t - 0.67f) / 0.33f
                r = (255 + (255 - 255) * u).toInt()
                g = (179 + (59 - 179) * u).toInt()
                b = (0 + (92 - 0) * u).toInt()
            }
        }
        return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }
}
