package com.example.data.journal

import com.example.engine.audit.PricePoint
import com.example.engine.regime.DailyBar
import com.example.engine.regime.RegimeModel
import com.example.engine.regime.RegimeReading

/** Why a metric has no number. */
enum class Unavailable {
    /** No license to show this feed's history. */
    NOT_LICENSED,
    /** The feed has nothing for this day, or it has not loaded. */
    NO_DATA
}

enum class JournalMetricId {
    PRICE, REGIME, SCORE, DRAWDOWN, EMA_FAST, EMA_SLOW, RSI, VOLATILITY, FEAR_GREED,
    ETF_FLOWS, DERIVATIVES, WHALES
}

/** One number for one day. [value] is null exactly when [unavailable] is set. */
data class JournalMetric(
    val id: JournalMetricId,
    val value: Double?,
    val source: String?,
    val timestampMs: Long?,
    val unavailable: Unavailable? = null
)

data class JournalDay(
    val epochDay: Long,
    val reading: RegimeReading?,
    val metrics: List<JournalMetric>
) {
    fun metric(id: JournalMetricId): JournalMetric = metrics.first { it.id == id }
}

/** The day-by-day record: daily bars, Fear & Greed history and prices looked up on demand. */
data class DayJournal(
    val bars: List<DailyBar> = emptyList(),
    val fearGreed: Map<Long, Int> = emptyMap(),
    val lookups: Map<Long, PricePoint> = emptyMap()
) {
    private val model by lazy { RegimeModel(bars, fearGreed) }
    private val indexByDay by lazy { model.bars.withIndex().associate { it.value.epochDay to it.index } }

    val firstEpochDay: Long? get() = bars.minOfOrNull { it.epochDay }

    fun price(epochDay: Long): PricePoint? =
        indexByDay[epochDay]?.let { i ->
            val bar = model.bars[i]
            PricePoint(bar.close, bar.source, bar.sourceTimestampMs)
        } ?: lookups[epochDay]

    fun day(epochDay: Long): JournalDay {
        val index = indexByDay[epochDay]
        val reading = index?.let { model.at(it) }
        val price = price(epochDay)
        val barStamp = index?.let { model.bars[it].sourceTimestampMs }
        val derived = index?.let { "computed from ${model.bars[it].source}" }

        fun computed(id: JournalMetricId, value: Double?) =
            if (value == null || value.isNaN()) missing(id) else JournalMetric(id, value, derived, barStamp)

        val fg = fearGreed[epochDay]
        return JournalDay(
            epochDay = epochDay,
            reading = reading,
            metrics = listOf(
                price?.let { JournalMetric(JournalMetricId.PRICE, it.priceUsd, it.source, it.timestampMs) }
                    ?: missing(JournalMetricId.PRICE),
                computed(JournalMetricId.REGIME, reading?.regime?.zoneNumber?.toDouble()),
                computed(JournalMetricId.SCORE, reading?.score?.toDouble()),
                computed(JournalMetricId.DRAWDOWN, reading?.let { it.drawdown * 100 }),
                computed(JournalMetricId.EMA_FAST, reading?.emaFast),
                computed(JournalMetricId.EMA_SLOW, reading?.emaSlow),
                computed(JournalMetricId.RSI, reading?.rsi),
                computed(JournalMetricId.VOLATILITY, reading?.let { it.volatility * 100 }),
                fg?.let {
                    JournalMetric(JournalMetricId.FEAR_GREED, it.toDouble(), "alternative.me", epochDay * DAY_MS)
                } ?: missing(JournalMetricId.FEAR_GREED),
                unlicensed(JournalMetricId.ETF_FLOWS),
                unlicensed(JournalMetricId.DERIVATIVES),
                unlicensed(JournalMetricId.WHALES)
            )
        )
    }

    private fun missing(id: JournalMetricId) = JournalMetric(id, null, null, null, Unavailable.NO_DATA)

    private fun unlicensed(id: JournalMetricId) = JournalMetric(id, null, null, null, Unavailable.NOT_LICENSED)

    companion object {
        const val DAY_MS = 86_400_000L
    }
}

/** Line-per-day files. A damaged line is skipped, never guessed. Sources never contain tabs. */
object DayJournalCodec {
    fun encodeBars(bars: List<DailyBar>): String =
        bars.joinToString("\n") { "${it.epochDay}\t${it.close}\t${it.sourceTimestampMs}\t${it.source}" }

    fun decodeBars(text: String): List<DailyBar> = text.lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 4) return@mapNotNull null
        val day = p[0].toLongOrNull() ?: return@mapNotNull null
        val close = p[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return@mapNotNull null
        val stamp = p[2].toLongOrNull() ?: return@mapNotNull null
        DailyBar(day, close, p[3], stamp)
    }.toList()

    fun encodeSentiment(values: Map<Long, Int>): String =
        values.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}\t${it.value}" }

    fun decodeSentiment(text: String): Map<Long, Int> = text.lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 2) return@mapNotNull null
        val day = p[0].toLongOrNull() ?: return@mapNotNull null
        val value = p[1].toIntOrNull()?.takeIf { it in 0..100 } ?: return@mapNotNull null
        day to value
    }.toMap()

    fun encodeLookups(values: Map<Long, PricePoint>): String =
        values.entries.sortedBy { it.key }.joinToString("\n") {
            "${it.key}\t${it.value.priceUsd}\t${it.value.timestampMs}\t${it.value.source}"
        }

    fun decodeLookups(text: String): Map<Long, PricePoint> =
        decodeBars(text).associate { it.epochDay to PricePoint(it.close, it.source, it.sourceTimestampMs) }
}
