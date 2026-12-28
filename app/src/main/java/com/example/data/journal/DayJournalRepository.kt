package com.example.data.journal

import android.content.Context
import com.example.data.network.MarketDataClient
import com.example.data.network.MarketHub
import com.example.data.repository.HistoricalMarketRepository
import com.example.engine.audit.PricePoint
import com.example.engine.regime.DailyBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

class DayJournalRepository(context: Context) {
    private val dir = context.applicationContext.filesDir
    private val barsFile = File(dir, "day_journal_bars.tsv")
    private val sentimentFile = File(dir, "day_journal_fng.tsv")
    private val lookupsFile = File(dir, "day_journal_lookups.tsv")

    private val _journal = MutableStateFlow(DayJournal())
    val journal: StateFlow<DayJournal> = _journal.asStateFlow()

    /** For background work: only downloads when the stored series has fallen behind. */
    suspend fun loadOrRefresh(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        loadStored()
        val yesterday = Math.floorDiv(nowMs, DayJournal.DAY_MS) - 1
        if ((_journal.value.bars.lastOrNull()?.epochDay ?: 0L) < yesterday) refresh(nowMs)
    }

    private fun loadStored() {
        if (_journal.value.bars.isNotEmpty()) return
        _journal.value = DayJournal(
            bars = DayJournalCodec.decodeBars(read(barsFile)),
            fearGreed = DayJournalCodec.decodeSentiment(read(sentimentFile)),
            lookups = DayJournalCodec.decodeLookups(read(lookupsFile))
        )
    }

    /** Shows what is stored, then updates from the feeds. A failed feed keeps the stored days. */
    suspend fun refresh(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        loadStored()
        val today = Math.floorDiv(nowMs, DayJournal.DAY_MS)

        HistoricalMarketRepository.loadDailyWithSource("BTC")?.let { (candles, source) ->
            // Today's row is still moving, so only finished days enter the journal.
            val fresh = candles.map { DailyBar(Math.floorDiv(it.timeMs, DayJournal.DAY_MS), it.close, source, it.timeMs) }
                .filter { it.epochDay < today && it.close > 0.0 }
                .distinctBy { it.epochDay }
            if (fresh.isNotEmpty()) {
                // Days the new pull does not cover stay, with their original source.
                val merged = (_journal.value.bars.associateBy { it.epochDay } + fresh.associateBy { it.epochDay })
                    .values.sortedBy { it.epochDay }
                _journal.update { it.copy(bars = merged) }
                write(barsFile, DayJournalCodec.encodeBars(merged))
            }
        }

        fetchFearGreedHistory()?.let { fresh ->
            val merged = _journal.value.fearGreed + fresh
            _journal.update { it.copy(fearGreed = merged) }
            write(sentimentFile, DayJournalCodec.encodeSentiment(merged))
        }
    }

    /**
     * The price for the UTC day of [targetMs]: the journal's own day if it has it, otherwise the
     * licensed Coinranking timestamp price through the hub (which holds the key).
     */
    suspend fun priceAt(targetMs: Long): PricePoint? = withContext(Dispatchers.IO) {
        val day = Math.floorDiv(targetMs, DayJournal.DAY_MS)
        _journal.value.price(day)?.let { return@withContext it }
        val point = fetchHubPrice(targetMs) ?: return@withContext null
        _journal.update { it.copy(lookups = it.lookups + (day to point)) }
        write(lookupsFile, DayJournalCodec.encodeLookups(_journal.value.lookups))
        point
    }

    private fun fetchHubPrice(targetMs: Long): PricePoint? {
        if (!MarketHub.isEnabled()) return null
        val url = "${MarketHub.baseUrl.trimEnd('/')}/v1/price?timestamp=${targetMs / 1000}"
        val body = MarketDataClient.getDirect(url) ?: return null
        return runCatching {
            val json = JSONObject(body)
            val price = json.optDouble("priceUsd", 0.0)
            val stamp = json.optLong("timestamp", 0L) * 1000L
            if (price > 0.0 && stamp > 0L && abs(stamp - targetMs) <= 36 * 3_600_000L) {
                PricePoint(price, json.optString("source", "Coinranking"), stamp)
            } else null
        }.getOrNull()
    }

    private fun fetchFearGreedHistory(): Map<Long, Int>? = runCatching {
        val body = MarketDataClient.getText("https://api.alternative.me/fng/?limit=0", attempts = 2) ?: return null
        val rows = JSONObject(body).optJSONArray("data") ?: return null
        buildMap {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val seconds = row.optString("timestamp").toLongOrNull() ?: continue
                val value = row.optString("value").toIntOrNull()?.takeIf { it in 0..100 } ?: continue
                put(Math.floorDiv(seconds * 1000L, DayJournal.DAY_MS), value)
            }
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun read(file: File): String = runCatching { if (file.exists()) file.readText() else "" }.getOrDefault("")

    private fun write(file: File, text: String) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }
    }
}
