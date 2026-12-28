package com.example.data.engine

import com.example.data.model.BitcoinEtfFlowData
import com.example.data.model.CycleCommandState
import com.example.data.model.FuturesMarkFunding
import com.example.data.model.MarketRegime
import com.example.data.model.StablecoinLiquidityData
import com.example.engine.regime.DailyBar
import com.example.engine.regime.RegimeConfig
import com.example.engine.regime.RegimeModel
import com.example.util.HalvingCycleUtils
import java.util.Locale

object CycleCommandEngine {

    /** Display-only threshold for the funding tile. Funding does not enter the regime. */
    const val FUNDING_HEATED_PERCENT = 0.035
    private const val DAY_MS = 86_400_000L

    /**
     * The regime and score come only from [RegimeModel] on the daily series (with the live price
     * as today's bar). ETF, stablecoin and funding figures are shown beside it, never scored,
     * so the live reading is exactly what the backtest measures. The halving day count is a clock.
     */
    fun computeCycleCommandState(
        btcPrice: Double,
        etfFlowData: BitcoinEtfFlowData,
        liquidityData: StablecoinLiquidityData,
        futuresMarkFunding: FuturesMarkFunding?,
        fearGreedScore: Int? = null,
        altSeasonScore: Int = -1,
        dailyBars: List<DailyBar> = emptyList(),
        fearGreedHistory: Map<Long, Int> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        config: RegimeConfig = RegimeConfig.DEFAULT
    ): CycleCommandState {
        val halvingDays = HalvingCycleUtils.calendarDaysBetween(HalvingCycleUtils.HALVING_4TH_TIMESTAMP, nowMs)
        val totalDays = (
            (HalvingCycleUtils.HALVING_5TH_TIMESTAMP - HalvingCycleUtils.HALVING_4TH_TIMESTAMP) / DAY_MS
            ).toInt().coerceAtLeast(1)

        val fundingIsLive = futuresMarkFunding?.fundingRate != null
        val fundingRate = if (fundingIsLive) futuresMarkFunding?.fundingRate?.times(100.0) ?: 0.0 else 0.0
        val isFundingHeated = fundingIsLive && fundingRate > FUNDING_HEATED_PERCENT

        val etf5d = if (etfFlowData.isLive) etfFlowData.fiveDayCumulativeMillionUsd else 0.0
        val stablecoinChangeBillion = if (liquidityData.isLive) liquidityData.change7dUsd / 1_000_000_000.0 else 0.0
        val stablecoinTotalBillion = if (liquidityData.isLive) liquidityData.totalCirculatingUsd / 1_000_000_000.0 else 0.0

        val today = Math.floorDiv(nowMs, DAY_MS)
        val series = if (btcPrice > 0.0) {
            dailyBars.filter { it.epochDay < today } + DailyBar(today, btcPrice, "live price", nowMs)
        } else {
            dailyBars
        }
        val sentiment = if (fearGreedScore != null) fearGreedHistory + (today to fearGreedScore) else fearGreedHistory
        val reading = RegimeModel(series, sentiment, config).latest()
            // A series that stopped updating is not a reading of today.
            ?.takeIf { today - it.epochDay <= 2 }

        val rainbowBand = if (btcPrice <= 0.0) {
            "Waiting for live price"
        } else {
            val band = com.example.ui.rainbow.RainbowModel.bandIndex(com.example.ui.rainbow.DateUtil.today(), btcPrice)
            com.example.ui.rainbow.RainbowModel.BANDS[band].name
        }

        fun num(value: Double, decimals: Int = 1) = String.format(Locale.US, "%.${decimals}f", value)
        val regimeEn = reading?.let {
            " ${num(it.drawdown * 100)}% from the cycle high, RSI ${num(it.rsi, 0)}, " +
                "volatility ${num(it.volatility * 100, 0)}%."
        } ?: " Daily history offline, no regime reading."
        val regimeEl = reading?.let {
            " ${num(it.drawdown * 100)}% από το υψηλό κύκλου, RSI ${num(it.rsi, 0)}, " +
                "μεταβλητότητα ${num(it.volatility * 100, 0)}%."
        } ?: " Ημερήσιο ιστορικό εκτός σύνδεσης, χωρίς ένδειξη καθεστώτος."

        val summaryEn = "Day $halvingDays of $totalDays since the 4th halving.$regimeEn" +
            (if (fearGreedScore != null) " F&G $fearGreedScore." else " F&G offline.") +
            (if (fundingIsLive) " Funding ${num(fundingRate, 4)}%." else " Funding offline.") +
            " No trade call."
        val summaryEl = "Ημέρα $halvingDays από $totalDays μετά το 4ο halving.$regimeEl" +
            (if (fearGreedScore != null) " F&G $fearGreedScore." else " F&G εκτός σύνδεσης.") +
            (if (fundingIsLive) " Funding ${num(fundingRate, 4)}%." else " Funding εκτός σύνδεσης.") +
            " Χωρίς εντολή συναλλαγής."

        return CycleCommandState(
            regime = reading?.regime ?: MarketRegime.CYCLE_EXPANSION,
            compositeCycleScore = reading?.score ?: 0,
            halvingDaysElapsed = halvingDays,
            halvingCycleLength = totalDays,
            rainbowBandName = rainbowBand,
            fundingRatePercent = fundingRate,
            isFundingHeated = isFundingHeated,
            etf5dNetFlowMillionUsd = etf5d,
            stablecoinTotalUsdBillion = stablecoinTotalBillion,
            stablecoin7dChangeBillion = stablecoinChangeBillion,
            fearAndGreedIndex = fearGreedScore ?: -1,
            altcoinSeasonIndex = altSeasonScore,
            etfFlowIsLive = etfFlowData.isLive,
            fundingIsLive = fundingIsLive,
            hasRegimeReading = reading != null,
            drawdownFromHighPercent = reading?.let { it.drawdown * 100 },
            rsi14 = reading?.rsi,
            emaFast = reading?.emaFast,
            emaSlow = reading?.emaSlow,
            realizedVolatilityPercent = reading?.let { it.volatility * 100 },
            keyStanceSummaryEn = summaryEn,
            keyStanceSummaryEl = summaryEl
        )
    }
}
