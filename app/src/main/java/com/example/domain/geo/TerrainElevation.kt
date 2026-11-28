package com.example.domain.geo

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Real ground elevation (metres above mean sea level) from Terrarium elevation tiles. The app loads the
 * tiles that cover the loaded track, and everything else reads [sample]. Used to turn a track's altitude
 * (MSL) into height above ground (AGL). When no tile covers a place, [sample] returns null and callers fall
 * back to the older estimate.
 */
object TerrainElevation {
    const val TILE = 256
    const val MAX_TILES = 36

    class Tile(val z: Int, val x: Int, val y: Int, val meters: FloatArray)

    private val tiles = ConcurrentHashMap<Long, Tile>()
    private val versionCounter = AtomicInteger(0)
    @Volatile var activeZoom: Int = -1
        private set

    /** Bumps whenever tiles are added or cleared, so cached trails can be rebuilt. */
    val version: Int get() = versionCounter.get()
    val hasData: Boolean get() = activeZoom >= 0 && tiles.isNotEmpty()

    private fun key(z: Int, x: Int, y: Int): Long = (z.toLong() shl 56) or (x.toLong() shl 28) or y.toLong()

    /** Terrarium encoding: metres = R*256 + G + B/256 - 32768. */
    fun decode(r: Int, g: Int, b: Int): Float = (r * 256 + g + b / 256f) - 32768f

    fun worldPixelX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * TILE * (1L shl z)

    fun worldPixelY(lat: Double, z: Int): Double {
        val la = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return (1.0 - ln(tan(la) + 1.0 / Math.cos(la)) / PI) / 2.0 * TILE * (1L shl z)
    }

    class Request(val z: Int, val tiles: List<Pair<Int, Int>>)

    /** Pick the sharpest zoom (up to 12, about 38 m per pixel at the equator) whose tiles for the box stay within [MAX_TILES]. */
    fun plan(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double, padDeg: Double = 0.01): Request {
        for (z in 12 downTo 5) {
            val x0 = floor(worldPixelX(minLon - padDeg, z) / TILE).toInt()
            val x1 = floor(worldPixelX(maxLon + padDeg, z) / TILE).toInt()
            val y0 = floor(worldPixelY(maxLat + padDeg, z) / TILE).toInt()
            val y1 = floor(worldPixelY(minLat - padDeg, z) / TILE).toInt()
            val n = (x1 - x0 + 1) * (y1 - y0 + 1)
            if (n <= MAX_TILES || z == 5) {
                val list = ArrayList<Pair<Int, Int>>()
                for (x in x0..x1) for (y in y0..y1) list.add(x to y)
                return Request(z, list)
            }
        }
        return Request(5, emptyList())
    }

    fun has(z: Int, x: Int, y: Int): Boolean = tiles.containsKey(key(z, x, y))

    fun put(tile: Tile) {
        tiles[key(tile.z, tile.x, tile.y)] = tile
        if (tile.z > activeZoom || activeZoom < 0) activeZoom = tile.z
        versionCounter.incrementAndGet()
    }

    fun clear() {
        tiles.clear(); activeZoom = -1; versionCounter.incrementAndGet()
    }

    private fun pixel(z: Int, gx: Int, gy: Int): Float? {
        val tx = Math.floorDiv(gx, TILE); val ty = Math.floorDiv(gy, TILE)
        val t = tiles[key(z, tx, ty)] ?: return null
        return t.meters[(gy - ty * TILE) * TILE + (gx - tx * TILE)]
    }

    /** Ground elevation in metres MSL at a position (bilinear between pixels), or null without data there. */
    fun sample(lat: Double, lon: Double): Double? {
        val z = activeZoom
        if (z < 0) return null
        val px = worldPixelX(lon, z) - 0.5
        val py = worldPixelY(lat, z) - 0.5
        val x0 = floor(px).toInt(); val y0 = floor(py).toInt()
        val fx = (px - x0).toFloat(); val fy = (py - y0).toFloat()
        val a = pixel(z, x0, y0) ?: return null
        val b = pixel(z, x0 + 1, y0) ?: a
        val c = pixel(z, x0, y0 + 1) ?: a
        val d = pixel(z, x0 + 1, y0 + 1) ?: a
        val top = a + (b - a) * fx
        val bot = c + (d - c) * fx
        return (top + (bot - top) * fy).toDouble()
    }

    /** Height above ground in metres: altitude MSL minus the ground there. Within 3 m of the ground reads 0 (GPS noise). Null without terrain data. */
    fun aglMeters(lat: Double, lon: Double, altitudeMslM: Double): Double? {
        val g = sample(lat, lon) ?: return null
        val h = altitudeMslM - g
        return if (h < 3.0) 0.0 else h
    }
}
