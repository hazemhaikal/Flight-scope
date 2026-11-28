package com.example.data.map

import android.content.Context
import android.graphics.BitmapFactory
import com.example.domain.geo.TerrainElevation
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Downloads (and disk-caches) Terrarium elevation tiles that cover a track and hands them to [TerrainElevation]. */
object TerrainTileLoader {
    private const val URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/%d/%d/%d.png"
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    @Volatile private var lastKey: String = ""

    /** Blocking, call on an IO thread. Returns the number of tiles now available for the box. */
    fun ensure(context: Context, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): Int {
        val plan = TerrainElevation.plan(minLat, maxLat, minLon, maxLon)
        val key = "${plan.z}:${plan.tiles.first().let { it }}:${plan.tiles.size}"
        if (plan.tiles.isEmpty()) return 0
        if (key == lastKey && plan.tiles.all { TerrainElevation.has(plan.z, it.first, it.second) }) return plan.tiles.size
        if (TerrainElevation.activeZoom != plan.z) TerrainElevation.clear()
        val dir = File(context.cacheDir, "dem_tiles/${plan.z}").apply { mkdirs() }
        var ok = 0
        for ((x, y) in plan.tiles) {
            if (TerrainElevation.has(plan.z, x, y)) { ok++; continue }
            val f = File(dir, "${x}_${y}.png")
            val bytes: ByteArray? = if (f.exists() && f.length() > 0) f.readBytes() else runCatching {
                client.newCall(Request.Builder().url(URL.format(plan.z, x, y)).header("User-Agent", OfflineMapCacheManager.USER_AGENT).build())
                    .execute().use { r -> if (r.isSuccessful) r.body?.bytes()?.also { f.writeBytes(it) } else null }
            }.getOrNull()
            val tile = bytes?.let { decodeTile(plan.z, x, y, it) }
            if (tile != null) { TerrainElevation.put(tile); ok++ }
        }
        lastKey = key
        return ok
    }

    fun decodeTile(z: Int, x: Int, y: Int, png: ByteArray): TerrainElevation.Tile? {
        val bmp = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
        if (bmp.width != TerrainElevation.TILE || bmp.height != TerrainElevation.TILE) return null
        val px = IntArray(TerrainElevation.TILE * TerrainElevation.TILE)
        bmp.getPixels(px, 0, TerrainElevation.TILE, 0, 0, TerrainElevation.TILE, TerrainElevation.TILE)
        val m = FloatArray(px.size) { i ->
            val c = px[i]
            TerrainElevation.decode((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
        }
        return TerrainElevation.Tile(z, x, y, m)
    }
}
