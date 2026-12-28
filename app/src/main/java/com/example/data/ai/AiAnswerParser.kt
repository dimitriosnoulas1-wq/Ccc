package com.example.data.ai

import org.json.JSONArray
import org.json.JSONObject

/** Reads the hub's structured reply. Returns null for anything unusable, so the caller falls back. */
object AiAnswerParser {

    fun parse(body: String): AiStructuredAnswer? = runCatching {
        val json = JSONObject(body)
        // An older hub only sends "text".
        val summary = AiText.plain(json.string("summary").ifEmpty { json.string("text") })
        if (summary.isEmpty() || AiText.looksLikeJson(summary)) return null
        AiStructuredAnswer(
            summary = summary,
            figuresUsed = json.optJSONArray("figures_used").objects().mapNotNull { f ->
                val value = f.string("value")
                val source = f.string("source")
                if (value.isEmpty() || source.isEmpty()) return@mapNotNull null
                AiFigure(f.string("id"), f.string("label"), value, source, f.string("timestamp").ifEmpty { null })
            },
            sources = json.optJSONArray("sources_and_timestamps").objects().mapNotNull { s ->
                val source = s.string("source")
                if (source.isEmpty()) null else AiSource(source, s.string("timestamp").ifEmpty { null })
            },
            uncertainty = AiText.plain(json.string("uncertainty")),
            disclaimer = AiText.plain(json.string("disclaimer"))
        )
    }.getOrNull()

    private fun JSONObject.string(key: String): String = if (isNull(key)) "" else optString(key).trim()

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
