package com.example.engine.convert

import com.example.engine.common.IsoTimestampParser
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/**
 * Converts KML and CSV track files into GPX 1.1 text so they flow through the existing,
 * tested [com.example.engine.gpx.GpxParser] pipeline.
 *
 * Data integrity rules (same as the GPX parser):
 * - Nothing is invented. Missing time or elevation stays missing.
 * - KML altitude is only passed through when the placemark declares altitudeMode=absolute
 *   (otherwise it is relative to ground or clamped and is not a real MSL altitude).
 */
object TrackFormatConverters {

    /** Hard limits so a hostile or huge file fails cleanly instead of exhausting memory. */
    const val MAX_KML_POINTS = 1_000_000
    const val MAX_CSV_ROWS = 3_000_000
    const val MAX_CSV_LINE_CHARS = 16_384
    const val MAX_CSV_COLUMNS = 256

    /**
     * Rejects any stream containing a DOCTYPE or ENTITY declaration anywhere in its bytes.
     * Android's XML parser does not support the disallow-doctype feature, so this guard is what
     * blocks entity expansion ("billion laughs") and external entity tricks on every platform.
     */
    private class DtdGuardInputStream(input: InputStream) : FilterInputStream(input) {
        private val a = "<!doctype".toByteArray()
        private val b = "<!entity".toByteArray()
        private var ia = 0
        private var ib = 0

        private fun feed(byte: Int) {
            val c = if (byte in 65..90) byte + 32 else byte
            ia = if (c == a[ia].toInt()) ia + 1 else if (c == a[0].toInt()) 1 else 0
            ib = if (c == b[ib].toInt()) ib + 1 else if (c == b[0].toInt()) 1 else 0
            if (ia == a.size || ib == b.size) {
                throw IOException("XML with DOCTYPE or ENTITY declarations is not supported for safety.")
            }
        }

        override fun read(): Int = super.read().also { if (it >= 0) feed(it) }
        override fun read(buf: ByteArray, off: Int, len: Int): Int {
            val n = super.read(buf, off, len)
            for (i in 0 until n) feed(buf[off + i].toInt() and 0xFF)
            return n
        }
    }

    fun isKml(fileName: String) = fileName.lowercase(Locale.US).endsWith(".kml")
    fun isCsv(fileName: String) = fileName.lowercase(Locale.US).endsWith(".csv")
    fun isConvertible(fileName: String) = isKml(fileName) || isCsv(fileName)

    // ---------------------------------------------------------------- KML

    private class KmlPoint(val lat: Double, val lon: Double, val ele: Double?, val epochMs: Long?)

    fun kmlToGpx(input: InputStream): String = StringBuilder().also { kmlToGpx(input, it) }.toString()

    fun kmlToGpx(input: InputStream, out: Appendable) {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            runCatching { isXIncludeAware = false }
            runCatching {
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
        }
        val tracks = ArrayList<Pair<String, List<KmlPoint>>>()
        val waypoints = ArrayList<Triple<String, KmlPoint, String>>()

        val handler = object : DefaultHandler() {
            val text = StringBuilder()
            var placemarkName = ""
            var placemarkDesc = ""
            var absolute = false
            var inPlacemark = false
            var inPoint = false
            var inLine = false
            var inGxTrack = false
            val lineCoords = ArrayList<String>()
            val pointCoords = ArrayList<String>()
            val gxWhen = ArrayList<String>()
            val gxCoord = ArrayList<String>()

            private fun tag(q: String?) = q.orEmpty().substringAfter(':').lowercase(Locale.US)

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                text.setLength(0)
                when (tag(qName)) {
                    "placemark" -> {
                        inPlacemark = true
                        placemarkName = ""; placemarkDesc = ""; absolute = false
                        lineCoords.clear(); pointCoords.clear(); gxWhen.clear(); gxCoord.clear()
                    }
                    "point" -> inPoint = true
                    "linestring", "linearring" -> inLine = true
                    "track" -> if (inPlacemark) inGxTrack = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (text.length < 4_000_000) text.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val t = tag(qName)
                val value = text.toString().trim()
                if (inPlacemark) {
                    when (t) {
                        "name" -> if (placemarkName.isEmpty()) placemarkName = value
                        "description" -> placemarkDesc = value
                        "altitudemode" -> if (value.equals("absolute", ignoreCase = true)) absolute = true
                        "coordinates" -> when {
                            inPoint -> pointCoords.add(value)
                            inLine -> lineCoords.add(value)
                        }
                        "when" -> if (inGxTrack) gxWhen.add(value)
                        "coord" -> if (inGxTrack) gxCoord.add(value)
                        "point" -> inPoint = false
                        "linestring", "linearring" -> inLine = false
                        "track" -> inGxTrack = false
                        "placemark" -> {
                            finishPlacemark()
                            inPlacemark = false
                        }
                    }
                }
                text.setLength(0)
            }

            private fun parseCoordTuple(s: String, sep: Regex): KmlPoint? {
                val p = s.trim().split(sep).filter { it.isNotEmpty() }
                val lon = p.getOrNull(0)?.toDoubleOrNull() ?: return null
                val lat = p.getOrNull(1)?.toDoubleOrNull() ?: return null
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
                val alt = if (absolute) p.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() } else null
                return KmlPoint(lat, lon, alt, null)
            }

            var totalPoints = 0

            private fun checkLimit(add: Int) {
                totalPoints += add
                require(totalPoints <= MAX_KML_POINTS) {
                    "KML has more than $MAX_KML_POINTS points. Split or simplify the file."
                }
            }

            private fun finishPlacemark() {
                val name = placemarkName.ifBlank { "KML ${tracks.size + waypoints.size + 1}" }
                if (gxCoord.isNotEmpty()) {
                    val pts = gxCoord.mapIndexedNotNull { i, c ->
                        val base = parseCoordTuple(c, Regex("\\s+")) ?: return@mapIndexedNotNull null
                        val ms = gxWhen.getOrNull(i)?.let { IsoTimestampParser.parseToEpochMillis(it) }
                        // gx:Track altitude is only trusted under absolute mode as well
                        KmlPoint(base.lat, base.lon, base.ele, ms)
                    }
                    if (pts.isNotEmpty()) { checkLimit(pts.size); tracks.add(name to pts) }
                }
                for (block in lineCoords) {
                    val pts = block.split(Regex("\\s+")).filter { it.isNotBlank() }
                        .mapNotNull { parseCoordTuple(it, Regex(",")) }
                    if (pts.isNotEmpty()) { checkLimit(pts.size); tracks.add(name to pts) }
                }
                for (block in pointCoords) {
                    parseCoordTuple(block, Regex(","))?.let { waypoints.add(Triple(name, it, placemarkDesc)) }
                }
            }
        }
        factory.newSAXParser().parse(DtdGuardInputStream(input), handler)
        require(tracks.isNotEmpty() || waypoints.isNotEmpty()) {
            "No usable coordinates found in KML (expected LineString, gx:Track or Point placemarks)."
        }

        val sb = out
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"FlightScope KML import\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for ((name, pts) in tracks) {
            sb.append("<trk><name>").append(xml(name)).append("</name><trkseg>\n")
            for (p in pts) appendPoint(sb, "trkpt", p)
            sb.append("</trkseg></trk>\n")
        }
        for ((name, p, desc) in waypoints) {
            sb.append("<wpt lat=\"").append(num(p.lat)).append("\" lon=\"").append(num(p.lon)).append("\">")
            p.ele?.let { sb.append("<ele>").append(num(it)).append("</ele>") }
            sb.append("<name>").append(xml(name)).append("</name>")
            if (desc.isNotBlank()) sb.append("<desc>").append(xml(desc.take(500))).append("</desc>")
            sb.append("</wpt>\n")
        }
        sb.append("</gpx>\n")
    }

    // ---------------------------------------------------------------- CSV

    private val TIME_KEYS = listOf("time", "timestamp", "datetime", "utc", "date_time", "time_utc", "epoch")
    private val LAT_KEYS = listOf("latitude", "lat")
    private val LON_KEYS = listOf("longitude", "lon", "lng", "long")
    private val ALT_KEYS = listOf("altitude", "alt", "elevation", "ele", "height")

    fun csvToGpx(input: InputStream, trackName: String = "CSV track"): String =
        StringBuilder().also { csvToGpx(input, it, trackName) }.toString()

    /** Streaming CSV to GPX: memory use does not grow with the number of rows. */
    fun csvToGpx(input: InputStream, out: Appendable, trackName: String = "CSV track") {
        val reader = input.bufferedReader(Charsets.UTF_8)
        val headerLine = readBoundedLine(reader)?.removePrefix("\uFEFF")
        require(!headerLine.isNullOrBlank()) { "CSV needs a header row and at least one data row." }
        val delim = listOf(',', ';', '\t').maxByOrNull { d -> headerLine.count { it == d } }!!
        require(headerLine.contains(delim)) { "CSV header has no recognizable delimiter." }
        val header = splitCsv(headerLine, delim).map { it.trim().lowercase(Locale.US) }
        require(header.size <= MAX_CSV_COLUMNS) { "CSV has more than $MAX_CSV_COLUMNS columns." }

        fun find(keys: List<String>): Int {
            for (k in keys) {
                val exact = header.indexOfFirst { it == k }
                if (exact >= 0) return exact
            }
            for (k in keys) {
                val part = header.indexOfFirst { it.startsWith(k) || it.contains("($k") || it.contains("_$k") }
                if (part >= 0) return part
            }
            return -1
        }
        val latIdx = find(LAT_KEYS)
        val lonIdx = find(LON_KEYS)
        require(latIdx >= 0 && lonIdx >= 0) {
            "CSV must have latitude and longitude columns (e.g. lat, lon). Found: ${header.joinToString(", ").take(120)}"
        }
        val timeIdx = find(TIME_KEYS)
        val altIdx = find(ALT_KEYS)
        val altHeader = if (altIdx >= 0) header[altIdx] else ""
        val altFactor = if (altHeader.contains("ft") || altHeader.contains("feet")) 0.3048 else 1.0

        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<gpx version=\"1.1\" creator=\"FlightScope CSV import\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        out.append("<trk><name>").append(xml(trackName)).append("</name><trkseg>\n")
        var kept = 0
        var rows = 0
        while (true) {
            val line = readBoundedLine(reader) ?: break
            if (line.isBlank()) continue
            rows++
            require(rows <= MAX_CSV_ROWS) { "CSV has more than $MAX_CSV_ROWS rows. Split the file." }
            val c = splitCsv(line, delim)
            val lat = c.getOrNull(latIdx)?.trim()?.toDoubleOrNull() ?: continue
            val lon = c.getOrNull(lonIdx)?.trim()?.toDoubleOrNull() ?: continue
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            val ele = if (altIdx >= 0) c.getOrNull(altIdx)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }?.times(altFactor) else null
            val ms = if (timeIdx >= 0) parseTime(c.getOrNull(timeIdx)) else null
            appendPoint(out, "trkpt", KmlPoint(lat, lon, ele, ms))
            kept++
        }
        out.append("</trkseg></trk>\n</gpx>\n")
        require(kept > 0) { "CSV had no valid latitude/longitude rows." }
    }

    /** Reads one line, failing if it is longer than [MAX_CSV_LINE_CHARS] (binary or hostile file). */
    private fun readBoundedLine(r: BufferedReader): String? {
        val sb = StringBuilder()
        while (true) {
            val ch = r.read()
            if (ch < 0) return if (sb.isEmpty()) null else sb.toString()
            if (ch == '\n'.code) return sb.toString().trimEnd('\r')
            if (ch == 0) throw IllegalArgumentException("File looks binary, not a CSV text file.")
            sb.append(ch.toChar())
            if (sb.length > MAX_CSV_LINE_CHARS) throw IllegalArgumentException("CSV line is too long, not a valid track file.")
        }
    }

    private fun parseTime(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val n = s.toDoubleOrNull()
        if (n != null && n.isFinite()) {
            return when {
                n > 1e11 -> n.toLong()          // epoch milliseconds
                n > 1e8 -> (n * 1000.0).toLong() // epoch seconds
                else -> null                     // relative seconds are not a wall-clock time
            }
        }
        return IsoTimestampParser.parseToEpochMillis(s)
    }

    private fun splitCsv(line: String, delim: Char): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var q = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && q && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                ch == '"' -> q = !q
                ch == delim && !q -> { out.add(cur.toString()); cur.setLength(0) }
                else -> cur.append(ch)
            }
            i++
        }
        out.add(cur.toString())
        return out
    }

    // ---------------------------------------------------------------- helpers

    private fun appendPoint(sb: Appendable, tag: String, p: KmlPoint) {
        sb.append('<').append(tag).append(" lat=\"").append(num(p.lat)).append("\" lon=\"").append(num(p.lon)).append("\">")
        p.ele?.let { sb.append("<ele>").append(num(it)).append("</ele>") }
        p.epochMs?.let { sb.append("<time>").append(IsoTimestampParser.formatUtc(it)).append("</time>") }
        sb.append("</").append(tag).append(">\n")
    }

    private fun num(d: Double) = String.format(Locale.US, "%.8f", d)

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
