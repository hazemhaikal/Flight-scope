package com.example.engine.common

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * API-24-compatible ISO-8601 timestamp parser for ACMI ReferenceTime and GPX <time> elements.
 * Supports UTC 'Z', fractional seconds, and numeric timezone offsets (+HH:MM / -HH:MM).
 */
object IsoTimestampParser {

    private val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXX",
        "yyyy-MM-dd'T'HH:mm:ssXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss"
    )

    private val threadFormatters = object : ThreadLocal<List<SimpleDateFormat>>() {
        override fun initialValue(): List<SimpleDateFormat> {
            val utc = TimeZone.getTimeZone("UTC")
            return patterns.map { pattern ->
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = utc
                    isLenient = false
                }
            }
        }
    }

    private val threadUtcOutFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }
    }

    fun parseToEpochMillis(raw: String?): Long? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Normalize trailing fractional digits beyond 3 places (e.g. .123456Z -> .123Z)
        val normalized = normalizeFractionalSeconds(trimmed)
        val formatters = threadFormatters.get() ?: return null
        for (sdf in formatters) {
            try {
                val parsed = sdf.parse(normalized)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // Try next format
            }
        }
        return null
    }

    fun formatUtc(epochMillis: Long): String {
        val sdf = threadUtcOutFormat.get()!!
        return sdf.format(epochMillis)
    }

    private fun normalizeFractionalSeconds(input: String): String {
        val dotIdx = input.indexOf('.')
        if (dotIdx < 0) return input
        var endDigits = dotIdx + 1
        while (endDigits < input.length && input[endDigits].isDigit()) {
            endDigits++
        }
        val fracLen = endDigits - (dotIdx + 1)
        return if (fracLen > 3) {
            input.substring(0, dotIdx + 4) + input.substring(endDigits)
        } else if (fracLen in 1..2) {
            val padded = input.substring(dotIdx + 1, endDigits).padEnd(3, '0')
            input.substring(0, dotIdx + 1) + padded + input.substring(endDigits)
        } else {
            input
        }
    }
}
