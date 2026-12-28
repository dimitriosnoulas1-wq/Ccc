package com.example.engine.regime

import com.example.data.model.MarketRegime

/** The direction each regime is tested against. A hypothesis to measure, not a promise. */
val MarketRegime.expectsHigherPrice: Boolean
    get() = this == MarketRegime.ACCUMULATION || this == MarketRegime.CYCLE_EXPANSION

data class RegimeStat(
    val regime: MarketRegime,
    val samples: Int,
    /** Share of samples whose forward move went the tested way. Null with no samples. */
    val hitRate: Double?,
    val meanReturn: Double?,
    val medianReturn: Double?
)

data class ReliabilityBin(val meanPredicted: Double, val observedUp: Double, val samples: Int)

data class HorizonReport(
    val horizonDays: Int,
    val samples: Int,
    /** Forward windows overlap, so only about this many are independent. */
    val independentSamples: Int,
    /** Share of all tested days that closed higher [horizonDays] later, whatever the regime. */
    val baseRateUp: Double?,
    val byRegime: List<RegimeStat>,
    /** Brier score of the walk-forward regime probability (lower is better). */
    val brier: Double?,
    /** Brier score of the walk-forward base rate, the no-skill benchmark. */
    val brierBaseRate: Double?,
    /** 1 - brier / brierBaseRate. Zero or below means the regime added nothing. */
    val skill: Double?,
    val reliability: List<ReliabilityBin>
)

data class BacktestReport(
    val firstEpochDay: Long,
    val lastEpochDay: Long,
    val bars: Int,
    val sources: List<String>,
    val horizons: List<HorizonReport>
)

/**
 * Deterministic walk-forward test: every reading uses only bars up to its own day, and every
 * probability uses only outcomes that had already resolved by that day.
 */
object WalkForwardBacktester {

    fun run(
        bars: List<DailyBar>,
        fearGreed: Map<Long, Int> = emptyMap(),
        regimeConfig: RegimeConfig = RegimeConfig.DEFAULT,
        config: BacktestConfig = BacktestConfig.DEFAULT
    ): BacktestReport? {
        val model = RegimeModel(bars, fearGreed, regimeConfig)
        val series = model.bars
        val readings = series.indices.mapNotNull { model.at(it) }
        if (readings.isEmpty()) return null
        val closeByDay = series.associate { it.epochDay to it.close }
        return BacktestReport(
            firstEpochDay = readings.first().epochDay,
            lastEpochDay = readings.last().epochDay,
            bars = readings.size,
            sources = series.map { it.source }.distinct(),
            horizons = config.horizonsDays.map { horizon(it, readings, closeByDay, config) }
        )
    }

    private class Sample(val epochDay: Long, val regime: MarketRegime, val forward: Double) {
        val up = forward > 0.0
    }

    private fun horizon(
        h: Int,
        readings: List<RegimeReading>,
        closeByDay: Map<Long, Double>,
        config: BacktestConfig
    ): HorizonReport {
        val samples = readings.mapNotNull { r ->
            val later = (0..config.forwardToleranceDays).firstNotNullOfOrNull { closeByDay[r.epochDay + h + it] }
            later?.let { Sample(r.epochDay, r.regime, it / r.price - 1.0) }
        }

        val stats = MarketRegime.values().map { regime ->
            val inRegime = samples.filter { it.regime == regime }
            val returns = inRegime.map { it.forward }.sorted()
            RegimeStat(
                regime = regime,
                samples = inRegime.size,
                hitRate = inRegime.ratio { if (regime.expectsHigherPrice) it.up else it.forward < 0.0 },
                meanReturn = returns.takeIf { it.isNotEmpty() }?.average(),
                medianReturn = median(returns)
            )
        }

        val regimeUps = IntArray(MarketRegime.values().size)
        val regimeCounts = IntArray(MarketRegime.values().size)
        var allUps = 0
        var allCount = 0
        var resolved = 0
        var brierSum = 0.0
        var baseSum = 0.0
        var scored = 0
        val predicted = DoubleArray(config.reliabilityBins)
        val observed = IntArray(config.reliabilityBins)
        val binned = IntArray(config.reliabilityBins)
        for (s in samples) {
            // Feed in only outcomes whose forward window closed on or before this sample's day.
            while (resolved < samples.size && samples[resolved].epochDay + h + config.forwardToleranceDays <= s.epochDay) {
                val past = samples[resolved++]
                regimeCounts[past.regime.ordinal]++
                allCount++
                if (past.up) {
                    regimeUps[past.regime.ordinal]++
                    allUps++
                }
            }
            if (allCount < config.minResolvedForCalibration) continue
            // Laplace smoothing: an unseen regime reads 50%, never 0% or 100%.
            val p = (regimeUps[s.regime.ordinal] + 1.0) / (regimeCounts[s.regime.ordinal] + 2.0)
            val base = (allUps + 1.0) / (allCount + 2.0)
            val outcome = if (s.up) 1.0 else 0.0
            brierSum += (p - outcome) * (p - outcome)
            baseSum += (base - outcome) * (base - outcome)
            scored++
            val bin = (p * config.reliabilityBins).toInt().coerceIn(0, config.reliabilityBins - 1)
            predicted[bin] += p
            binned[bin]++
            if (s.up) observed[bin]++
        }
        val brier = if (scored > 0) brierSum / scored else null
        val brierBase = if (scored > 0) baseSum / scored else null
        return HorizonReport(
            horizonDays = h,
            samples = samples.size,
            independentSamples = if (samples.isEmpty()) 0 else maxOf(1, samples.size / h),
            baseRateUp = samples.ratio { it.up },
            byRegime = stats,
            brier = brier,
            brierBaseRate = brierBase,
            skill = if (brier != null && brierBase != null && brierBase > 0.0) 1.0 - brier / brierBase else null,
            reliability = (0 until config.reliabilityBins).filter { binned[it] > 0 }.map {
                ReliabilityBin(predicted[it] / binned[it], observed[it].toDouble() / binned[it], binned[it])
            }
        )
    }

    private inline fun <T> List<T>.ratio(predicate: (T) -> Boolean): Double? =
        if (isEmpty()) null else count(predicate).toDouble() / size

    private fun median(sorted: List<Double>): Double? = when {
        sorted.isEmpty() -> null
        sorted.size % 2 == 1 -> sorted[sorted.size / 2]
        else -> (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }
}
