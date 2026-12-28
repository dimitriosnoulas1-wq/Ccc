package com.example.data.ai

/** A number the answer relied on, with where and when it came from. */
data class AiFigure(
    val id: String,
    val label: String,
    val value: String,
    val source: String,
    /** ISO-8601 UTC, or null when the feed reported no time. Never filled in after the fact. */
    val timestamp: String?
)

data class AiSource(val source: String, val timestamp: String?)

data class AiStructuredAnswer(
    val summary: String,
    val figuresUsed: List<AiFigure> = emptyList(),
    val sources: List<AiSource> = emptyList(),
    val uncertainty: String = "",
    val disclaimer: String = "",
    /** Built on the phone from a template, without the AI model. */
    val offline: Boolean = false
) {
    /** Everything the bubble shows, for reports and for chat history. */
    fun toPlainText(): String = buildString {
        append(summary)
        figuresUsed.forEach { append("\n• ${it.label}: ${it.value} (${it.source}${it.timestamp?.let { t -> ", $t" } ?: ""})") }
        if (uncertainty.isNotBlank()) append("\n").append(uncertainty)
        if (disclaimer.isNotBlank()) append("\n").append(disclaimer)
    }
}

/** One earlier chat message sent along with a question. [fromUser] false means the analyst. */
data class AiTurn(val fromUser: Boolean, val text: String)
