package com.example.data.ai

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** UTC timestamps for attribution. minSdk 24 has no java.time. */
object IsoTime {
    fun utc(ms: Long): String? = if (ms <= 0L) null else format("yyyy-MM-dd'T'HH:mm:ss'Z'", ms)

    fun utcShort(ms: Long): String? = if (ms <= 0L) null else format("dd MMM yyyy HH:mm 'UTC'", ms)

    private fun format(pattern: String, ms: Long): String =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
}
