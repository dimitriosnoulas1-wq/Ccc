package com.example.engine.regime

import com.example.data.model.MarketRegime
import kotlin.math.roundToInt

/** One completed UTC day of BTC, with where and when the number came from. */
data class DailyBar(
    val epochDay: Long,
    val close: Double,
    val source: String,
    val sourceTimestampMs: Long
)

data class RegimeReading(
    val epochDay: Long,
    val regime: MarketRegime,
    /** 0 (cold) .. 100 (hot). A description of the inputs, not a probability. */
    val score: Int,
    val price: Double,
    /** Fraction, 0 at the high, -0.5 half way down. */
    val drawdown: Double,
    val cycleHigh: Double,
    val emaFast: Double,
    val emaSlow: Double,
    val rsi: Double,
    val volatility: Double,
    val volatilityRank: Double,
    val fearGreed: Int?,
    val fearGreedMomentum: Double?
)

/**
 * The cycle regime at any day of a daily series. [at] only ever looks backwards, so the live
 * reading and the backtest are the same computation.
 */
class RegimeModel(
    bars: List<DailyBar>,
    private val fearGreed: Map<Long, Int> = emptyMap(),
    private val config: RegimeConfig = RegimeConfig.DEFAULT
) {
    val bars: List<DailyBar> = bars.asSequence()
        .filter { it.close > 0.0 && it.close.isFinite() }
        .sortedBy { it.epochDay }
        .distinctBy { it.epochDay }
        .toList()

    private val closes = DoubleArray(this.bars.size) { this.bars[it].close }
    private val emaFast = Indicators.ema(closes, config.windows.emaFast)
    private val emaSlow = Indicators.ema(closes, config.windows.emaSlow)
    private val rsi = Indicators.rsi(closes, config.windows.rsi)
    private val vol = Indicators.realizedVolatility(closes, config.windows.volatility)

    fun latest(): RegimeReading? = if (bars.isEmpty()) null else at(bars.lastIndex)

    /** Null until [RegimeConfig.Windows.minBars] days of history exist. */
    fun at(index: Int): RegimeReading? {
        val w = config.windows
        if (index < 0 || index >= bars.size || index + 1 < w.minBars) return null
        val price = closes[index]
        val fast = emaFast[index]
        val slow = emaSlow[index]
        val r = rsi[index]
        if (fast.isNaN() || slow.isNaN() || r.isNaN()) return null

        var high = price
        for (j in maxOf(0, index - w.cycleHigh + 1)..index) if (closes[j] > high) high = closes[j]
        val drawdown = price / high - 1.0

        val day = bars[index].epochDay
        val fg = fearGreed[day] ?: fearGreed[day - 1]
        val fgPast = (1..w.sentimentMomentum).mapNotNull { fearGreed[day - it] }
        // Momentum needs at least half of its window; otherwise it is unknown, not zero.
        val momentum = if (fg != null && fgPast.size >= w.sentimentMomentum / 2) fg - fgPast.average() else null

        val s = config.scales
        val drawdownHeat = 100.0 * (1.0 + drawdown / s.drawdownFloor).coerceIn(0.0, 1.0)
        val trend = ((price / slow - 1.0) / s.priceVsSlowEma).coerceIn(-1.0, 1.0) +
            ((fast / slow - 1.0) / s.fastVsSlowEma).coerceIn(-1.0, 1.0)
        val trendHeat = 50.0 + 25.0 * trend
        val sentimentHeat = fg?.let { (it + (momentum ?: 0.0) * s.sentimentMomentumGain).coerceIn(0.0, 100.0) }

        val wt = config.weights
        var total = drawdownHeat * wt.drawdown + trendHeat * wt.trend + r * wt.rsi
        var weight = wt.drawdown + wt.trend + wt.rsi
        if (sentimentHeat != null) {
            total += sentimentHeat * wt.sentiment
            weight += wt.sentiment
        }
        val score = (total / weight).roundToInt().coerceIn(0, 100)

        val volRank = Indicators.trailingRank(vol, index, w.volatilityRank)
        return RegimeReading(
            epochDay = day,
            regime = classify(score, drawdown, volRank, momentum),
            score = score,
            price = price,
            drawdown = drawdown,
            cycleHigh = high,
            emaFast = fast,
            emaSlow = slow,
            rsi = r,
            volatility = vol[index],
            volatilityRank = volRank,
            fearGreed = fg,
            fearGreedMomentum = momentum
        )
    }

    private fun classify(score: Int, drawdown: Double, volRank: Double, momentum: Double?): MarketRegime {
        val r = config.rules
        val fading = momentum != null && momentum <= r.fadingSentiment && volRank >= r.highVolatilityRank
        return when {
            score >= r.peakScore && drawdown >= r.peakDrawdown -> MarketRegime.CYCLE_PEAK_EXIT
            drawdown >= r.stretchedDrawdown && (score >= r.stretchedScore || fading) -> MarketRegime.LEVERAGE_DISTRIBUTION
            score <= r.accumulationScore && drawdown <= r.accumulationDrawdown -> MarketRegime.ACCUMULATION
            else -> MarketRegime.CYCLE_EXPANSION
        }
    }
}
