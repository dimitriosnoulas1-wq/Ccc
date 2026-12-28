package com.example.engine.regime

/**
 * Every number the cycle regime model uses, in one place. Nothing here is a price level
 * or a day count since a halving: all inputs are relative to the series itself.
 */
data class RegimeConfig(
    val windows: Windows = Windows(),
    val weights: Weights = Weights(),
    val scales: Scales = Scales(),
    val rules: Rules = Rules()
) {
    data class Windows(
        /** Daily closes needed before any reading is given. */
        val minBars: Int = 200,
        /** Look-back for the cycle high the drawdown is measured from (about four years). */
        val cycleHigh: Int = 1461,
        val emaFast: Int = 20,
        val emaSlow: Int = 50,
        val rsi: Int = 14,
        val volatility: Int = 30,
        /** Realized volatility is ranked against its own values over this many days. */
        val volatilityRank: Int = 365,
        val sentimentMomentum: Int = 30
    )

    /** Share of each input in the 0..100 heat score. Missing inputs are left out and the rest re-weighted. */
    data class Weights(
        val drawdown: Double = 0.30,
        val trend: Double = 0.25,
        val rsi: Double = 0.20,
        val sentiment: Double = 0.25
    )

    data class Scales(
        /** A drawdown this deep (or deeper) is heat 0; no drawdown is heat 100. */
        val drawdownFloor: Double = 0.70,
        /** Price this far above/below the slow EMA saturates that half of the trend reading. */
        val priceVsSlowEma: Double = 0.25,
        /** Fast EMA this far above/below the slow EMA saturates the other half. */
        val fastVsSlowEma: Double = 0.10,
        /** Points added per point of Fear & Greed momentum. */
        val sentimentMomentumGain: Double = 0.25
    )

    data class Rules(
        val peakScore: Int = 80,
        val peakDrawdown: Double = -0.10,
        val stretchedScore: Int = 65,
        val stretchedDrawdown: Double = -0.20,
        /** Near the high, a high volatility rank together with fading sentiment also reads as stretched. */
        val highVolatilityRank: Double = 0.80,
        val fadingSentiment: Double = -10.0,
        val accumulationScore: Int = 35,
        val accumulationDrawdown: Double = -0.30
    )

    companion object {
        val DEFAULT = RegimeConfig()
    }
}

/** Settings of the walk-forward backtest. */
data class BacktestConfig(
    val horizonsDays: List<Int> = listOf(7, 30, 90),
    /** A forward close may be this many days late if the exact day is missing. */
    val forwardToleranceDays: Int = 2,
    /** Resolved observations needed before a calibrated probability is scored. */
    val minResolvedForCalibration: Int = 30,
    val reliabilityBins: Int = 5
) {
    companion object {
        val DEFAULT = BacktestConfig()
    }
}
