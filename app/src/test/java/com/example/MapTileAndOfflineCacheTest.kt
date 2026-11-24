package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.map.OfflineMapCacheManager
import com.example.domain.model.GeoBounds
import com.example.domain.model.MapLayerType
import com.example.domain.model.MapViewportStatus
import com.example.domain.model.SlippyTileMath
import com.example.engine.acmi.Acmi2xParser
import com.example.engine.gpx.GpxParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MapTileAndOfflineCacheTest {

    // Minimal valid 1x1 PNG file bytes
    private val validPngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
        0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
        0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
        0x42, 0x60, 0x82.toByte()
    )

    @Test
    fun `computes slippy tile coordinates, inverse bounds, track bounds, and elevation colors`() {
        val lat = 47.4500
        val lon = 8.5500
        val tile = SlippyTileMath.latLonToTile(lat, lon, 12)
        val bounds = SlippyTileMath.tileToBounds(tile.zoom, tile.x, tile.y)
        assertTrue(bounds.contains(lat, lon))

        val corridor = SlippyTileMath.computeCorridorTiles(
            bounds = GeoBounds(47.40, 47.50, 8.50, 8.60),
            zoomLevels = 10..12,
            maxTiles = 25
        )
        assertTrue(corridor.isNotEmpty())
        assertTrue(corridor.size <= 25)

        val lowColor = SlippyTileMath.elevationToColorArgb(500.0, 500.0, 3000.0)
        val highColor = SlippyTileMath.elevationToColorArgb(3000.0, 500.0, 3000.0)
        assertTrue(lowColor != highColor)
        assertNull(SlippyTileMath.computeBoundsForTracks(null, null))

        // Verify 3D ground tile ENU coordinates straddle aircraft position when ACMI reference origin is far away
        val sceneRefLat = 25.0
        val sceneRefLon = 25.0
        val aircraftLat = 30.27
        val aircraftLon = 30.50
        val aircraftEnu = com.example.engine.render3d.Projection3D.geoToEnuKm(
            lat = aircraftLat,
            lon = aircraftLon,
            altMeters = 500.0,
            refLat = sceneRefLat,
            refLon = sceneRefLon
        )
        for (z in intArrayOf(9, 11)) {
            val centerTile = SlippyTileMath.latLonToTile(aircraftLat, aircraftLon, z)
            val tileBounds = SlippyTileMath.tileToBounds(z = z, x = centerTile.x, y = centerTile.y)
            val nw = com.example.engine.render3d.Projection3D.geoToEnuKm(
                lat = tileBounds.maxLat,
                lon = tileBounds.minLon,
                altMeters = 0.0,
                refLat = sceneRefLat,
                refLon = sceneRefLon
            )
            val se = com.example.engine.render3d.Projection3D.geoToEnuKm(
                lat = tileBounds.minLat,
                lon = tileBounds.maxLon,
                altMeters = 0.0,
                refLat = sceneRefLat,
                refLon = sceneRefLon
            )
            assertTrue("Aircraft X should be inside center tile west..east", aircraftEnu.x in nw.x..se.x)
            assertTrue("Aircraft Z should be inside center tile north..south", aircraftEnu.z in nw.z..se.z)
        }
    }

    @Test
    fun `enforces licensed map offline policies and caches tiles via real HTTP off UI thread`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = File(app.cacheDir, "test_map_tiles_${System.nanoTime()}")
        cacheDir.deleteRecursively()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/good/") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, validPngBytes.size.toLong())
            exchange.responseBody.use { it.write(validPngBytes) }
        }
        server.createContext("/html/") { exchange ->
            val html = "<html><body>Not an image</body></html>".toByteArray()
            exchange.sendResponseHeaders(200, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
        }
        server.start()

        try {
            val port = server.address.port
            val manager = OfflineMapCacheManager(
                context = app,
                cacheRootDir = cacheDir,
                tileUrlResolver = { layer, z, x, y ->
                    if (layer == MapLayerType.SATELLITE) {
                        "http://127.0.0.1:$port/good/$z/$x/$y.png"
                    } else {
                        "http://127.0.0.1:$port/html/$z/$x/$y.png"
                    }
                }
            )

            runBlocking(Dispatchers.IO) {
                val regionBounds = GeoBounds(47.44, 47.46, 8.54, 8.56)

                // 1. OSM Standard must reject bulk offline downloading per OSM Tile Usage Policy
                val osmResult = manager.downloadCorridor(
                    regionName = "Zurich OSM",
                    layer = MapLayerType.STANDARD,
                    bounds = regionBounds,
                    zoomRange = 10..11,
                    requestDelayMs = 0L
                )
                assertTrue(osmResult.isFailure)

                // 2. USGS Public Domain Satellite allows downloading valid PNG corridor tiles
                val satResult = manager.downloadCorridor(
                    regionName = "Zurich Sat",
                    layer = MapLayerType.SATELLITE,
                    bounds = regionBounds,
                    zoomRange = 10..11,
                    requestDelayMs = 0L
                )
                assertTrue(satResult.isSuccess)
                val region = satResult.getOrThrow()
                assertTrue(region.tileCount >= 2)
                assertTrue(region.sizeBytes > 0L)

                // 3. Reloading persisted regions preserves offline catalog
                val reloadedManager = OfflineMapCacheManager(context = app, cacheRootDir = cacheDir)
                val regions = reloadedManager.loadRegions()
                assertEquals(1, regions.size)
                assertEquals("Zurich Sat", regions.first().name)

                val avail = reloadedManager.countViewportTileAvailability(
                    layer = MapLayerType.SATELLITE,
                    bounds = regionBounds,
                    zoom = 11
                )
                assertEquals(avail.expectedCount, avail.cachedCount)
                assertTrue(avail.expectedCount > 0)

                // 4. Reject non-image HTML payload on Elevation test route
                val badPayloadResult = manager.downloadCorridor(
                    regionName = "Bad HTML",
                    layer = MapLayerType.ELEVATION,
                    bounds = regionBounds,
                    zoomRange = 10..10,
                    requestDelayMs = 0L
                )
                assertTrue(badPayloadResult.isFailure)

                // 5. Offline unavailability detection accurately flags uncached areas when offline
                val emptyAvail = reloadedManager.countViewportTileAvailability(
                    layer = MapLayerType.SATELLITE,
                    bounds = GeoBounds(10.0, 10.1, 10.0, 10.1),
                    zoom = 11
                )
                assertEquals(0, emptyAvail.cachedCount)
                assertTrue(emptyAvail.expectedCount > 0)
                val unavailableStatus = MapViewportStatus(
                    cachedTilesInViewport = emptyAvail.cachedCount,
                    expectedTilesInViewport = emptyAvail.expectedCount,
                    isNetworkOnline = false,
                    forceOfflineMode = true
                )
                assertTrue(unavailableStatus.isMapDataUnavailableOffline)

                // 6. Deleting region removes region metadata and unreferenced tiles
                assertTrue(reloadedManager.deleteRegion(region.id))
                assertTrue(reloadedManager.loadRegions().isEmpty())
                val afterDelete = reloadedManager.countViewportTileAvailability(
                    layer = MapLayerType.SATELLITE,
                    bounds = regionBounds,
                    zoom = 11
                )
                assertEquals(0, afterDelete.cachedCount)
            }
        } finally {
            server.stop(0)
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `computes combined geographic bounds from real imported ACMI and GPX recordings`() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            #0.0
            A01,T=0.0000|0.0000|1500
            #10.0
            A01,T=0.0200|0.0300|1600
        """.trimIndent()
        val flight = Acmi2xParser().parse(acmi.byteInputStream(), "a.txt.acmi", acmi.length.toLong(), "acmi_1").getOrThrow()

        val gpx = """
            <gpx version="1.1">
              <wpt lat="47.4200" lon="8.5200"><name>SOUTH-WPT</name></wpt>
              <trk><trkseg>
                <trkpt lat="47.4500" lon="8.5500"><ele>1500</ele></trkpt>
                <trkpt lat="47.5000" lon="8.6000"><ele>1700</ele></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val gpxRec = GpxParser().parse(gpx.byteInputStream(), "g.gpx", gpx.length.toLong(), "gpx_1").getOrThrow()

        val bounds = SlippyTileMath.computeBoundsForTracks(flight, gpxRec)
        assertNotNull(bounds)
        assertEquals(47.42, bounds!!.minLat, 0.001)
        assertEquals(47.50, bounds.maxLat, 0.001)
        assertEquals(8.52, bounds.minLon, 0.001)
        assertEquals(8.60, bounds.maxLon, 0.001)
        assertFalse(OfflineMapCacheManager.isValidImageTile("NOT_PNG".toByteArray()))
        assertTrue(OfflineMapCacheManager.isValidImageTile(validPngBytes))

        val topoUrl = MapLayerType.TOPOGRAPHICAL.tileUrl(10, 536, 358)
        assertTrue(topoUrl.contains("tile.opentopomap.org/10/536/358.png"))
        assertTrue(MapLayerType.TOPOGRAPHICAL.attribution.contains("OpenTopoMap"))
        assertFalse(MapLayerType.TOPOGRAPHICAL.offlineDownloadAllowed)
        assertTrue(MapLayerType.SATELLITE.offlineDownloadAllowed)
        assertEquals(19, MapLayerType.SATELLITE.maxZoom)
        assertEquals(19, MapLayerType.STANDARD.maxZoom)
    }

    @Test
    fun `resolves panned camera ENU coordinates beyond initial bounds and synthesizes overzoomed tiles`() {
        val refLat = 30.20
        val refLon = 30.40
        val pannedLat = 31.45
        val pannedLon = 32.10
        val enu = com.example.engine.render3d.Projection3D.geoToEnuKm(
            lat = pannedLat,
            lon = pannedLon,
            altMeters = 0.0,
            refLat = refLat,
            refLon = refLon
        )
        val recovered = com.example.engine.render3d.Projection3D.enuKmToGeo(
            eastKm = enu.x,
            northKm = -enu.z,
            refLat = refLat,
            refLon = refLon
        )
        assertEquals(pannedLat, recovered.first, 1e-4)
        assertEquals(pannedLon, recovered.second, 1e-4)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = File(app.cacheDir, "test_overzoom_${System.nanoTime()}")
        cacheDir.deleteRecursively()
        try {
            val manager = OfflineMapCacheManager(context = app, cacheRootDir = cacheDir)
            val parentZ = 15
            val parentTile = SlippyTileMath.latLonToTile(pannedLat, pannedLon, parentZ)
            val parentFile = manager.tileFile(MapLayerType.SATELLITE, parentZ, parentTile.x, parentTile.y)
            parentFile.parentFile?.mkdirs()
            parentFile.writeBytes(validPngBytes)

            val childZ = 18
            val shift = childZ - parentZ
            val childX = (parentTile.x shl shift) + 3
            val childY = (parentTile.y shl shift) + 5
            val synthesizedBytes = manager.getOrFetchTileBytes(
                layer = MapLayerType.SATELLITE,
                z = childZ,
                x = childX,
                y = childY,
                allowNetwork = false
            )
            assertNotNull("Overzoomed Z18 tile should be synthesized from cached Z15 parent tile", synthesizedBytes)
            assertTrue(OfflineMapCacheManager.isValidImageTile(synthesizedBytes!!))
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
