package com.example.engine

import com.example.data.journal.DayJournal
import com.example.data.journal.DayJournalCodec
import com.example.data.journal.JournalMetricId
import com.example.data.journal.Unavailable
import com.example.data.model.AuditOutcomeStatus
import com.example.data.model.ForwardSignalAuditEntry
import com.example.data.model.MarketRegime
import com.example.engine.audit.ForwardAuditVerifier
import com.example.engine.audit.PricePoint
import com.example.engine.regime.DailyBar
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditAndJournalTest {

    private val day = 86_400_000L
    private val signalMs = 20_000 * day + 3_600_000L

    private fun entry(regime: MarketRegime) = ForwardSignalAuditEntry(
        id = "sig-$signalMs",
        dateIso = "2024-10-04T01:00:00",
        displayDate = "04 Oct 2024",
        signalType = "${regime.name} LIVE",
        regime = regime,
        btcPriceAtSignalUsd = 100.0,
        verificationOutcomePriceUsd = null,
        performancePercent = null,
        isVerified = false,
        outcomeStatus = AuditOutcomeStatus.ACTIVE_TRACKING,
        keyEvidenceEn = "",
        keyEvidenceEl = ""
    )

    private fun prices(value: Double): suspend (Long) -> PricePoint? = { PricePoint(value, "test feed", it) }

    @Test
    fun horizonsFillOnlyOnceTheirDayIsOver() = runBlocking {
        val e = entry(MarketRegime.ACCUMULATION)
        // Day 7 has started but is not over.
        val early = ForwardAuditVerifier.verify(e, signalMs, signalMs + 7 * day, prices(110.0))
        assertEquals(e.horizons, early.horizons)
        assertNull(early.verificationOutcomePriceUsd)

        val week = ForwardAuditVerifier.verify(e, signalMs, signalMs + 8 * day, prices(110.0))
        assertEquals(listOf(7), week.horizons.map { it.days })
        assertTrue(week.isVerified)
        assertEquals(110.0, week.verificationOutcomePriceUsd!!, 0.0)
        assertEquals(10.0, week.performancePercent!!, 1e-9)
        assertEquals(AuditOutcomeStatus.ACTIVE_TRACKING, week.outcomeStatus)

        val done = ForwardAuditVerifier.verify(week, signalMs, signalMs + 91 * day, prices(80.0))
        assertEquals(listOf(7, 30, 90), done.horizons.map { it.days })
        // The verified week keeps its first price.
        assertEquals(110.0, done.horizons.first().priceUsd, 0.0)
        assertEquals(AuditOutcomeStatus.INVALIDATED, done.outcomeStatus)
    }

    @Test
    fun aDistributionSignalIsValidatedByALowerPrice() = runBlocking {
        val done = ForwardAuditVerifier.verify(
            entry(MarketRegime.LEVERAGE_DISTRIBUTION), signalMs, signalMs + 91 * day, prices(80.0)
        )
        assertEquals(AuditOutcomeStatus.VALIDATED, done.outcomeStatus)
    }

    @Test
    fun withoutAPriceTheRecordKeepsTracking() = runBlocking {
        val result = ForwardAuditVerifier.verify(entry(MarketRegime.ACCUMULATION), signalMs, signalMs + 91 * day) { null }
        assertTrue(result.horizons.isEmpty())
        assertEquals(false, result.isVerified)
        assertNull(result.verificationOutcomePriceUsd)
        assertEquals(AuditOutcomeStatus.ACTIVE_TRACKING, result.outcomeStatus)
        assertTrue(ForwardAuditVerifier.hasDueHorizon(result, signalMs, signalMs + 91 * day))
    }

    private val journal = DayJournal(
        bars = List(400) { DailyBar(19_000L + it, 100.0 + it, "test feed", (19_000L + it) * day) },
        fearGreed = mapOf(19_399L to 40),
        lookups = mapOf(18_000L to PricePoint(50.0, "Coinranking", 18_000L * day))
    )

    @Test
    fun everyNumberHasASourceAndTimeAndUnlicensedFeedsHaveNone() {
        val view = journal.day(19_399L)
        view.metrics.filter { it.value != null }.forEach {
            assertNotNull("${it.id} source", it.source)
            assertNotNull("${it.id} time", it.timestampMs)
        }
        listOf(JournalMetricId.ETF_FLOWS, JournalMetricId.DERIVATIVES, JournalMetricId.WHALES).forEach {
            assertNull(view.metric(it).value)
            assertEquals(Unavailable.NOT_LICENSED, view.metric(it).unavailable)
        }
        assertEquals(499.0, view.metric(JournalMetricId.PRICE).value!!, 0.0)
        assertEquals("alternative.me", view.metric(JournalMetricId.FEAR_GREED).source)
    }

    @Test
    fun missingDaysStayMissingAndLookupsCarryTheirOwnSource() {
        assertEquals("Coinranking", journal.day(18_000L).metric(JournalMetricId.PRICE).source)
        assertEquals(Unavailable.NO_DATA, journal.day(18_000L).metric(JournalMetricId.RSI).unavailable)
        assertEquals(Unavailable.NO_DATA, journal.day(17_000L).metric(JournalMetricId.PRICE).unavailable)
    }

    @Test
    fun storedFilesRoundTripAndSkipDamagedLines() {
        assertEquals(journal.bars, DayJournalCodec.decodeBars(DayJournalCodec.encodeBars(journal.bars)))
        assertEquals(journal.fearGreed, DayJournalCodec.decodeSentiment(DayJournalCodec.encodeSentiment(journal.fearGreed)))
        assertEquals(journal.lookups, DayJournalCodec.decodeLookups(DayJournalCodec.encodeLookups(journal.lookups)))
        assertEquals(1, DayJournalCodec.decodeBars("junk\n1\t-5\t1\tx\n2\t5.0\t1\tfeed\n3\t").size)
    }
}
