package com.example.engine.audit

import com.example.data.model.AuditOutcomeStatus
import com.example.data.model.ForwardSignalAuditEntry
import com.example.data.model.HorizonOutcome
import com.example.engine.regime.expectsHigherPrice

/** A real price with its provenance. */
data class PricePoint(val priceUsd: Double, val source: String, val timestampMs: Long)

/**
 * Fills the +7d / +30d / +90d outcome of a logged signal from real prices. A horizon that
 * has not arrived, or has no price yet, stays empty and is tried again later.
 */
object ForwardAuditVerifier {
    val HORIZONS_DAYS = listOf(7, 30, 90)
    private const val DAY_MS = 86_400_000L

    fun hasDueHorizon(entry: ForwardSignalAuditEntry, signalMs: Long, nowMs: Long): Boolean =
        signalMs > 0L && HORIZONS_DAYS.any { h -> isDue(signalMs, h, nowMs) && entry.horizons.none { it.days == h } }

    /** A horizon is due once its whole UTC day is over, so its daily price is final. */
    private fun isDue(signalMs: Long, days: Int, nowMs: Long): Boolean =
        Math.floorDiv(signalMs + days * DAY_MS, DAY_MS) < Math.floorDiv(nowMs, DAY_MS)

    suspend fun verify(
        entry: ForwardSignalAuditEntry,
        signalMs: Long,
        nowMs: Long,
        priceAt: suspend (targetMs: Long) -> PricePoint?
    ): ForwardSignalAuditEntry {
        if (entry.btcPriceAtSignalUsd <= 0.0 || signalMs <= 0L) return entry
        val outcomes = entry.horizons.associateBy { it.days }.toMutableMap()
        for (h in HORIZONS_DAYS) {
            if (h in outcomes || !isDue(signalMs, h, nowMs)) continue
            val point = priceAt(signalMs + h * DAY_MS) ?: continue
            if (point.priceUsd <= 0.0) continue
            outcomes[h] = HorizonOutcome(
                days = h,
                priceUsd = point.priceUsd,
                returnPercent = (point.priceUsd / entry.btcPriceAtSignalUsd - 1.0) * 100.0,
                source = point.source,
                priceTimestampMs = point.timestampMs
            )
        }
        val sorted = outcomes.values.sortedBy { it.days }
        val latest = sorted.lastOrNull()
        val final = outcomes[HORIZONS_DAYS.last()]
        val status = when {
            final == null -> AuditOutcomeStatus.ACTIVE_TRACKING
            (final.returnPercent > 0.0) == entry.regime.expectsHigherPrice -> AuditOutcomeStatus.VALIDATED
            else -> AuditOutcomeStatus.INVALIDATED
        }
        return entry.copy(
            horizons = sorted,
            verificationOutcomePriceUsd = latest?.priceUsd,
            performancePercent = latest?.returnPercent,
            isVerified = latest != null,
            outcomeStatus = status,
            daysElapsedSinceSignal = ((nowMs - signalMs) / DAY_MS).toInt().coerceAtLeast(0)
        )
    }
}
