package com.example.engine

import com.example.data.engine.CycleCommandEngine
import com.example.data.model.BitcoinEtfFlowData
import com.example.data.model.MarketRegime
import com.example.data.model.StablecoinLiquidityData
import com.example.engine.regime.DailyBar
import com.example.engine.regime.Indicators
import com.example.engine.regime.RegimeModel
import com.example.engine.regime.WalkForwardBacktester
import com.example.util.HalvingCycleUtils
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegimeModelTest {

    private val start = 18_000L

    private fun bars(closes: List<Double>) =
        closes.mapIndexed { i, c -> DailyBar(start + i, c, "test feed", (start + i) * 86_400_000L) }

    private fun wave(n: Int = 900, scale: Double = 1.0) =
        List(n) { scale * (100.0 + it * 0.2 + 30.0 * sin(it / 40.0) + 3.0 * sin(it / 3.0)) }

    private val rising = List(400) { 100.0 * Math.pow(1.005, it.toDouble()) }
    private val crashed = List(400) { if (it < 300) 100.0 + it else 400.0 - (it - 300) * 2.8 }

    @Test
    fun noReadingWithoutEnoughHistory() {
        assertNull(RegimeModel(bars(wave(199))).latest())
        assertNotNull(RegimeModel(bars(wave(200))).latest())
    }

    @Test
    fun aReadingNeverUsesLaterDays() {
        val all = bars(wave())
        val fearGreed = all.associate { it.epochDay to (it.epochDay % 100).toInt() }
        val full = RegimeModel(all, fearGreed)
        for (i in listOf(199, 365, 600, 899)) {
            val truncated = RegimeModel(all.take(i + 1), fearGreed.filterKeys { it <= start + i })
            assertEquals(truncated.latest(), full.at(i))
        }
    }

    @Test
    fun theReadingIsRelativeSoPriceLevelDoesNotMatter() {
        val small = RegimeModel(bars(wave(scale = 1.0))).latest()!!
        val large = RegimeModel(bars(wave(scale = 1000.0))).latest()!!
        assertEquals(small.regime, large.regime)
        assertEquals(small.score, large.score)
        assertEquals(small.drawdown, large.drawdown, 1e-9)
    }

    @Test
    fun strongRiseWithGreedIsHotAndADeepFallWithFearIsCold() {
        val up = bars(rising)
        val hot = RegimeModel(up, up.associate { it.epochDay to 90 }).latest()!!
        assertEquals(MarketRegime.CYCLE_PEAK_EXIT, hot.regime)
        assertEquals(0.0, hot.drawdown, 1e-9)

        val down = bars(crashed)
        val cold = RegimeModel(down, down.associate { it.epochDay to 15 }).latest()!!
        assertEquals(MarketRegime.ACCUMULATION, cold.regime)
        assertTrue(cold.drawdown < -0.6)
        assertTrue(cold.score < 35 && hot.score > 80)
    }

    @Test
    fun flatSeriesReadsNeutralRsi() {
        assertEquals(50.0, Indicators.rsi(DoubleArray(30) { 5.0 }, 14).last(), 0.0)
    }

    @Test
    fun elapsedDaysAloneDoNotMoveTheScore() {
        val series = bars(wave())
        val day = series.last().epochDay + 1
        fun stateAt(offsetDays: Long) = CycleCommandEngine.computeCycleCommandState(
            btcPrice = series.last().close,
            etfFlowData = BitcoinEtfFlowData(),
            liquidityData = StablecoinLiquidityData(),
            futuresMarkFunding = null,
            fearGreedScore = 50,
            // The same prices, placed later on the calendar.
            dailyBars = series.map { it.copy(epochDay = it.epochDay + offsetDays) },
            nowMs = (day + offsetDays) * 86_400_000L
        )
        val early = stateAt(1_000L)
        val late = stateAt(2_000L)
        assertTrue(early.hasRegimeReading && late.hasRegimeReading)
        assertEquals(early.compositeCycleScore, late.compositeCycleScore)
        assertEquals(early.regime, late.regime)
    }

    @Test
    fun aLowPriceAloneIsNotAccumulation() {
        val state = CycleCommandEngine.computeCycleCommandState(
            btcPrice = 30_000.0,
            etfFlowData = BitcoinEtfFlowData(),
            liquidityData = StablecoinLiquidityData(),
            futuresMarkFunding = null,
            nowMs = HalvingCycleUtils.HALVING_4TH_TIMESTAMP
        )
        assertEquals(false, state.hasRegimeReading)
        assertEquals(MarketRegime.CYCLE_EXPANSION, state.regime)
        assertEquals(0, state.compositeCycleScore)
    }

    @Test
    fun backtestIsDeterministicAndScoresEveryHorizon() {
        val series = bars(wave())
        val report = WalkForwardBacktester.run(series)!!
        assertEquals(report, WalkForwardBacktester.run(series))
        assertEquals(listOf(7, 30, 90), report.horizons.map { it.horizonDays })
        assertEquals(900 - 199, report.bars)
        report.horizons.forEach { h ->
            // Days whose forward close has not happened yet are not counted.
            assertEquals(report.bars - h.horizonDays, h.samples)
            assertEquals(h.samples, h.byRegime.sumOf { it.samples })
            assertTrue(h.brier!! in 0.0..1.0 && h.brierBaseRate!! in 0.0..1.0)
            assertTrue(h.byRegime.all { it.hitRate == null || it.hitRate in 0.0..1.0 })
        }
    }

    @Test
    fun backtestHitRatesFollowTheTestedDirection() {
        val report = WalkForwardBacktester.run(bars(rising))!!
        report.horizons.forEach { h ->
            assertEquals(1.0, h.baseRateUp!!, 0.0)
            // Peak readings are tested against a fall, so a market that only rises scores them 0.
            val peak = h.byRegime.first { it.regime == MarketRegime.CYCLE_PEAK_EXIT }
            if (peak.samples > 0) assertEquals(0.0, peak.hitRate!!, 0.0)
        }
    }
}
