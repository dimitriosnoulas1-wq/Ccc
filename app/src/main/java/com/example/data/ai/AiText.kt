package com.example.data.ai

/** Strips markdown so formatting marks never reach the screen. */
object AiText {
    fun plain(text: String): String = text
        .replace(Regex("```[a-zA-Z]*\\n?"), "")
        .replace(Regex("^\\s{0,3}#{1,6}\\s+", RegexOption.MULTILINE), "")
        .replace(Regex("^\\s*[*+-]\\s+", RegexOption.MULTILINE), "• ")
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
        .replace(Regex("\\*\\*|__|`"), "")
        .replace(Regex("(^|\\s)\\*([^*\\n]+)\\*(?=\\s|[.,;:!?]|$)", RegexOption.MULTILINE), "$1$2")
        .trim()

    fun looksLikeJson(text: String): Boolean {
        val t = text.trimStart()
        return t.startsWith("{") || t.startsWith("[{") || t.startsWith("[\"")
    }
}
