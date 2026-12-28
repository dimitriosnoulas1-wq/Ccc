package com.example.engine.forecasting

/** Every window, threshold and weight of the BTC tape score. */
data class QuantForecastConfig(
    val minCloses: Int = 30,
    val rsiPeriod: Int = 14,
    val atrPeriod: Int = 14,
    val emaFast: Int = 20,
    val emaSlow: Int = 50,
    val levelLookback: Int = 20,

    val trendPoints: Int = 40,

    val rsiBalanced: ClosedFloatingPointRange<Double> = 45.0..65.0,
    val rsiOverbought: Double = 75.0,
    val rsiOversold: Double = 30.0,
    val rsiBalancedPoints: Int = 25,
    val rsiOverboughtPoints: Int = -15,
    val rsiOversoldPoints: Int = 10,
    val rsiWeakPoints: Int = -20,

    /** Funding thresholds are 8h rates as fractions. */
    val fundingCalm: ClosedFloatingPointRange<Double> = 0.00001..0.00015,
    val fundingCrowded: Double = 0.0003,
    val fundingNegative: Double = -0.0001,
    val fundingCalmPoints: Int = 15,
    val fundingCrowdedPoints: Int = -20,
    val fundingNegativePoints: Int = 10,

    val etfThresholdUsd: Double = 50_000_000.0,
    val etfPoints: Int = 20,

    val strongScore: Int = 60,
    val directionalScore: Int = 25
) {
    companion object {
        val DEFAULT = QuantForecastConfig()
    }
}
