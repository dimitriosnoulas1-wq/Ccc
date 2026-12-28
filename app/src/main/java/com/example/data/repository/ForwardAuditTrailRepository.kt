package com.example.data.repository

import android.content.Context
import com.example.data.model.AuditOutcomeStatus
import com.example.data.model.ForwardSignalAuditEntry
import com.example.data.model.HorizonOutcome
import com.example.data.model.MarketRegime
import com.example.engine.audit.ForwardAuditVerifier
import com.example.engine.audit.PricePoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ForwardAuditTrailRepository(
    context: Context
) {
    private val prefs = context.getSharedPreferences("crypto_cycles_forward_audit", Context.MODE_PRIVATE)
    private val _auditLogs = MutableStateFlow(loadPersisted())
    val auditLogs: StateFlow<List<ForwardSignalAuditEntry>> = _auditLogs.asStateFlow()

    private val verifying = Mutex()

    /** Fills due +7d / +30d / +90d outcomes. Entries without a price stay tracking and are retried. */
    suspend fun verifyPending(
        nowMs: Long = System.currentTimeMillis(),
        priceAt: suspend (targetMs: Long) -> PricePoint?
    ) = verifying.withLock {
        val verified = _auditLogs.value.mapNotNull { entry ->
            val signalMs = signalTimeMs(entry)
            if (!ForwardAuditVerifier.hasDueHorizon(entry, signalMs, nowMs)) return@mapNotNull null
            val next = ForwardAuditVerifier.verify(entry, signalMs, nowMs, priceAt)
            if (next == entry) null else entry.id to next
        }.toMap()
        if (verified.isEmpty()) return@withLock
        // Merge by id so a signal logged while prices were loading is not lost.
        _auditLogs.update { list -> list.map { verified[it.id] ?: it } }
        persist(_auditLogs.value)
    }

    /** New ids carry the exact signal time; older records fall back to their stored local date. */
    private fun signalTimeMs(entry: ForwardSignalAuditEntry): Long =
        entry.id.removePrefix("sig-").toLongOrNull() ?: parseIso(entry.dateIso)

    fun logCurrentLiveRegime(
        currentPriceUsd: Double,
        regime: MarketRegime,
        evidenceEn: String,
        evidenceEl: String
    ) {
        if (currentPriceUsd <= 0.0) return
        val currentList = _auditLogs.value
        val latest = currentList.firstOrNull()
        val nowMs = System.currentTimeMillis()
        // One record per change of regime, and at most one per UTC day so a boundary cannot flap.
        if (latest != null) {
            val sameDay = Math.floorDiv(signalTimeMs(latest), 86_400_000L) == Math.floorDiv(nowMs, 86_400_000L)
            if (latest.regime == regime || sameDay) return
        }
        val now = Date()
        val iso = ISO.format(now)
        val display = DISPLAY.format(now)
        val newEntry = ForwardSignalAuditEntry(
            id = "sig-${now.time}",
            dateIso = iso,
            displayDate = display,
            signalType = "${regime.name} LIVE",
            regime = regime,
            btcPriceAtSignalUsd = currentPriceUsd,
            verificationOutcomePriceUsd = null,
            performancePercent = null,
            isVerified = false,
            outcomeStatus = AuditOutcomeStatus.ACTIVE_TRACKING,
            keyEvidenceEn = evidenceEn,
            keyEvidenceEl = evidenceEl,
            daysElapsedSinceSignal = 0
        )
        val next = (listOf(newEntry) + currentList).take(MAX_ENTRIES)
        _auditLogs.value = next
        persist(next)
    }

    private fun loadPersisted(): List<ForwardSignalAuditEntry> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ForwardSignalAuditEntry(
                            id = o.getString("id"),
                            dateIso = o.getString("dateIso"),
                            displayDate = o.getString("displayDate"),
                            signalType = o.getString("signalType"),
                            regime = MarketRegime.valueOf(o.getString("regime")),
                            btcPriceAtSignalUsd = o.getDouble("btcPriceAtSignalUsd"),
                            verificationOutcomePriceUsd = if (o.has("verificationOutcomePriceUsd") && !o.isNull("verificationOutcomePriceUsd")) o.getDouble("verificationOutcomePriceUsd") else null,
                            // Old builds stored a live move here before any outcome existed; only verified values are kept.
                            performancePercent = if (o.has("verificationOutcomePriceUsd") && !o.isNull("verificationOutcomePriceUsd") && o.has("performancePercent")) o.getDouble("performancePercent") else null,
                            isVerified = o.optBoolean("isVerified", false),
                            outcomeStatus = AuditOutcomeStatus.valueOf(o.optString("outcomeStatus", AuditOutcomeStatus.ACTIVE_TRACKING.name)),
                            keyEvidenceEn = o.optString("keyEvidenceEn"),
                            keyEvidenceEl = o.optString("keyEvidenceEl"),
                            daysElapsedSinceSignal = o.optInt("daysElapsedSinceSignal"),
                            horizons = readHorizons(o.optJSONArray("horizons"))
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(entries: List<ForwardSignalAuditEntry>) {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("dateIso", entry.dateIso)
                    put("displayDate", entry.displayDate)
                    put("signalType", entry.signalType)
                    put("regime", entry.regime.name)
                    put("btcPriceAtSignalUsd", entry.btcPriceAtSignalUsd)
                    if (entry.verificationOutcomePriceUsd != null) put("verificationOutcomePriceUsd", entry.verificationOutcomePriceUsd)
                    if (entry.performancePercent != null) put("performancePercent", entry.performancePercent)
                    put("isVerified", entry.isVerified)
                    put("outcomeStatus", entry.outcomeStatus.name)
                    put("keyEvidenceEn", entry.keyEvidenceEn)
                    put("keyEvidenceEl", entry.keyEvidenceEl)
                    put("daysElapsedSinceSignal", entry.daysElapsedSinceSignal)
                    put("horizons", JSONArray().also { list ->
                        entry.horizons.forEach { h ->
                            list.put(
                                JSONObject()
                                    .put("days", h.days)
                                    .put("priceUsd", h.priceUsd)
                                    .put("returnPercent", h.returnPercent)
                                    .put("source", h.source)
                                    .put("priceTimestampMs", h.priceTimestampMs)
                            )
                        }
                    })
                }
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun readHorizons(array: JSONArray?): List<HorizonOutcome> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val h = array.optJSONObject(i) ?: return@mapNotNull null
            val price = h.optDouble("priceUsd", 0.0)
            val ret = h.optDouble("returnPercent", Double.NaN)
            if (price <= 0.0 || ret.isNaN()) return@mapNotNull null
            HorizonOutcome(h.optInt("days"), price, ret, h.optString("source"), h.optLong("priceTimestampMs"))
        }
    }

    private fun parseIso(value: String): Long = runCatching { ISO.parse(value)?.time }.getOrNull() ?: 0L

    companion object {
        private const val KEY = "audit_logs"
        private const val MAX_ENTRIES = 400
        private val ISO = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        private val DISPLAY = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US)
    }
}
