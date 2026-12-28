package com.example.engine

import com.example.data.ai.AiAnswerParser
import com.example.data.ai.AiText
import com.example.data.ai.AiTurn
import com.example.data.model.AppLanguage
import com.example.data.model.LiveMarketContextSnapshot
import com.example.data.network.GeminiAiService
import com.example.util.JournalStrings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiAnswerTest {

    private val service = GeminiAiService(hubBaseUrl = "")

    @Test
    fun parsesTheStructuredReplyWithoutMarkdownOrJson() {
        val answer = AiAnswerParser.parse(
            """{"summary":"## Now\n**BTC** is calm.","figures_used":[{"id":"btc_price","label":"BTC","value":"${'$'}80,000",
            "source":"Binance","timestamp":null}],"sources_and_timestamps":[{"source":"Binance","timestamp":null}],
            "uncertainty":"`Funding` missing","disclaimer":"Not investment advice.","text":"x"}"""
        )!!
        assertEquals("Now\nBTC is calm.", answer.summary)
        assertEquals("Funding missing", answer.uncertainty)
        assertNull(answer.figuresUsed.single().timestamp)
        assertFalse(answer.toPlainText().contains("{"))
        assertFalse(answer.toPlainText().contains("null"))
    }

    @Test
    fun unusableRepliesAreRejected() {
        listOf("", "not json", "{}", """{"summary":"{\"a\":1}"}""").forEach { assertNull(it, AiAnswerParser.parse(it)) }
        assertEquals("old hub", AiAnswerParser.parse("""{"text":"old hub"}""")!!.summary)
    }

    @Test
    fun offlineReplyCitesOnlyWhatItPrintsAndSaysItIsATemplate() = runBlocking {
        val snapshot = LiveMarketContextSnapshot(
            btcPrice = 85_200.0, btcTs = 1_700_000_000_000L, btcSource = "https://api.binance.com",
            ethPrice = 2_750.0, fearAndGreedScore = 65, fearAndGreedUpdatedMs = 1_700_000_000_000L
        )
        val answer = service.analyze("fear and greed", snapshot, AppLanguage.ENGLISH)
        assertTrue(answer.offline)
        assertEquals(listOf("fear_greed"), answer.figuresUsed.map { it.id })
        assertEquals("alternative.me", answer.sources.single().source)
        assertTrue(answer.disclaimer.contains("Not investment advice"))
        assertFalse(answer.summary.contains("**"))

        val greek = service.analyze("fear and greed", snapshot, AppLanguage.GREEK)
        assertTrue(greek.disclaimer.contains("επενδυτική συμβουλή"))
    }

    @Test
    fun aPriceWithoutANamedFeedGetsNoInventedTime() {
        val figures = service.figuresFor(LiveMarketContextSnapshot(btcPrice = 80_000.0), AppLanguage.ENGLISH)
        assertNull(figures.single().timestamp)
    }

    @Test
    fun historyKeepsTheLastSixQuestions() {
        val history = (1..9).flatMap { listOf(AiTurn(true, "q$it"), AiTurn(false, "a$it")) }
        val kept = service.lastTurns(history)
        assertEquals(12, kept.size)
        assertEquals("q4", kept.first().text)
    }

    @Test
    fun markdownCleanerLeavesPlainMathAlone() {
        assertEquals("2 * 3 = 6", AiText.plain("2 * 3 = 6"))
        assertEquals("• one", AiText.plain("- one"))
    }

    @Test
    fun journalCopyExistsInBothLanguages() {
        val en = JournalStrings.ENGLISH
        val el = JournalStrings.GREEK
        assertEquals(en.weekdays.size, el.weekdays.size)
        assertFalse(el.disclaimer == en.disclaimer)
        com.example.data.journal.JournalMetricId.values().forEach {
            assertTrue(en.label(it).isNotBlank() && el.label(it).isNotBlank())
        }
    }
}
