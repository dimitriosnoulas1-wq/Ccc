package com.example.engine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AuditOutcomeStatus
import com.example.data.repository.ForwardAuditTrailRepository
import com.example.engine.audit.PricePoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditStorageTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val signalMs = 1_700_000_000_000L

    @Test
    fun recordsFromTheOldFormatLoadThenVerifyAndSurviveAReload() = runBlocking {
        // As saved by the previous build: no "horizons", and a live move stored before any outcome.
        context.getSharedPreferences("crypto_cycles_forward_audit", Context.MODE_PRIVATE).edit().putString(
            "audit_logs",
            """[{"id":"sig-$signalMs","dateIso":"2023-11-14T22:13:20","displayDate":"14 Nov 2023 22:13",
                "signalType":"ACCUMULATION LIVE","regime":"ACCUMULATION","btcPriceAtSignalUsd":100.0,
                "performancePercent":3.5,"isVerified":false,"outcomeStatus":"ACTIVE_TRACKING",
                "keyEvidenceEn":"en","keyEvidenceEl":"el","daysElapsedSinceSignal":2}]"""
        ).commit()

        val repo = ForwardAuditTrailRepository(context)
        val old = repo.auditLogs.value.single()
        assertNull(old.performancePercent)
        assertTrue(old.horizons.isEmpty())
        assertEquals("el", old.keyEvidenceEl)

        repo.verifyPending(nowMs = signalMs + 100 * 86_400_000L) { PricePoint(120.0, "test feed", it) }
        val reloaded = ForwardAuditTrailRepository(context).auditLogs.value.single()
        assertEquals(listOf(7, 30, 90), reloaded.horizons.map { it.days })
        assertEquals(120.0, reloaded.verificationOutcomePriceUsd!!, 0.0)
        assertTrue(reloaded.isVerified)
        assertEquals(AuditOutcomeStatus.VALIDATED, reloaded.outcomeStatus)
    }
}
