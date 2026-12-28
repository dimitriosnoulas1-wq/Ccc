package com.example.data.model

import java.util.UUID

enum class AiMessageSender {
    USER,
    AI
}

data class AiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: AiMessageSender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isThinking: Boolean = false,
    val isError: Boolean = false,
    /** Set on analyst answers, so they render as sections instead of one block of text. */
    val structured: com.example.data.ai.AiStructuredAnswer? = null
)

data class LiveMarketContextSnapshot(
    val currentTimeString: String = "",
    val btcPrice: Double = 0.0,
    val btc24hChange: Double = 0.0,
    val btcTs: Long = System.currentTimeMillis(),
    val ethPrice: Double = 0.0,
    val eth24hChange: Double = 0.0,
    val ethTs: Long = System.currentTimeMillis(),
    val solPrice: Double = 0.0,
    val sol24hChange: Double = 0.0,
    val solTs: Long = System.currentTimeMillis(),
    val cyclePhase: String? = null,
    val cycleDay: Long = 0L,
    val daysSinceHalving: Long = 0L,
    val rainbowBand: String? = null,
    val distance200w: String? = null,
    val piCycleGap: String? = null,
    val fearAndGreedScore: Int = 0,
    val fearAndGreedSentiment: String = "—",
    val btcDominancePct: Double = 0.0,
    val altcoinSeasonIndex: Int = 0,
    val fundingRatePct: Double = 0.0,
    val futuresMarkPrice: Double = 0.0,
    val openInterestUsd: Double = 0.0,
    val activeFuturesSymbol: String = "BTCUSDT",
    val whaleNet24h: String? = null,
    val marketStance: String? = null,
    val targetedCoinInfo: String? = null,
    val allTrackedCoinsSummary: String = "",
    val topMarketPricesSummary: String = "",
    // Provenance. A blank source or a zero time means "not reported".
    val btcSource: String = "",
    val ethSource: String = "",
    val solSource: String = "",
    val fearAndGreedUpdatedMs: Long = 0L,
    val btcDominanceUpdatedMs: Long = 0L,
    val fundingUpdatedMs: Long = 0L,
    val cycleScore: Int? = null,
    val drawdownFromHighPct: Double? = null,
    val rsi14: Double? = null,
    val dailySource: String = "",
    val dailyBarMs: Long = 0L,
    val coinFigures: List<com.example.data.ai.AiFigure> = emptyList()
)
