package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ai.IsoTime
import com.example.data.journal.DayJournal
import com.example.data.journal.JournalMetric
import com.example.data.journal.JournalMetricId
import com.example.data.journal.Unavailable
import com.example.data.model.MarketRegime
import com.example.engine.regime.BacktestReport
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.holographicCard
import com.example.util.JournalStrings
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private fun utcCalendar(epochDay: Long) = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
    timeInMillis = epochDay * DayJournal.DAY_MS
}

/** First day of the month [offset] months away from the month of [today]. */
private fun monthStart(today: Long, offset: Int): Long = utcCalendar(today).apply {
    set(Calendar.DAY_OF_MONTH, 1)
    add(Calendar.MONTH, offset)
}.timeInMillis / DayJournal.DAY_MS

@Composable
fun DayJournalCard(
    journal: DayJournal,
    backtest: BacktestReport?,
    lookingUpDay: Long?,
    onLookUpDay: (Long) -> Unit,
    isGreek: Boolean
) {
    val palette = LocalAppColors.current
    val s = JournalStrings.of(isGreek)
    val today = System.currentTimeMillis() / DayJournal.DAY_MS
    var monthOffset by rememberSaveable { mutableStateOf(0) }
    var selected by rememberSaveable { mutableStateOf(today - 1) }
    var showBacktest by rememberSaveable { mutableStateOf(false) }

    val start = monthStart(today, monthOffset)
    val calendar = utcCalendar(start)
    val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    // Calendar.SUNDAY is 1; the grid starts on Monday.
    val leading = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val day = remember(journal, selected) { journal.day(selected) }
    val earliest = journal.firstEpochDay

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .holographicCard(shape = RoundedCornerShape(16.dp), glowColor = NeonCyan)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column {
            Text(s.title, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = palette.textPrimary)
            Text(s.subtitle, fontSize = 10.sp, color = palette.textMuted)
        }
        if (journal.bars.isEmpty()) {
            Text(s.loading, fontSize = 11.sp, color = palette.textMuted)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = { monthOffset-- },
                enabled = earliest == null || start > earliest,
                modifier = Modifier.semantics { contentDescription = s.previousMonth }
            ) { Text("‹", fontSize = 20.sp) }
            Text(
                text = String.format(Locale.US, "%02d / %d", calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.YEAR)),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            TextButton(
                onClick = { monthOffset++ },
                enabled = monthOffset < 0,
                modifier = Modifier.semantics { contentDescription = s.nextMonth }
            ) { Text("›", fontSize = 20.sp) }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            s.weekdays.forEach {
                Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 9.sp, color = palette.textMuted)
            }
        }
        (0 until (leading + daysInMonth + 6) / 7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                (0..6).forEach { weekday ->
                    val number = week * 7 + weekday - leading + 1
                    val epochDay = start + number - 1
                    val inMonth = number in 1..daysInMonth
                    val selectable = inMonth && epochDay < today
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.2f)
                            .padding(1.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .then(
                                if (selectable && epochDay == selected) {
                                    Modifier.border(1.dp, NeonCyan, RoundedCornerShape(6.dp))
                                } else Modifier
                            )
                            .then(
                                if (selectable && journal.price(epochDay) != null) {
                                    Modifier.background(NeonEmerald.copy(alpha = 0.12f))
                                } else Modifier
                            )
                            .clickable(enabled = selectable) { selected = epochDay },
                        contentAlignment = Alignment.Center
                    ) {
                        if (inMonth) {
                            Text(
                                "$number",
                                fontSize = 11.sp,
                                color = if (selectable) palette.textPrimary else palette.textMuted
                            )
                        }
                    }
                }
            }
        }

        val date = utcCalendar(selected)
        Text(
            text = String.format(
                Locale.US, "%04d-%02d-%02d",
                date.get(Calendar.YEAR), date.get(Calendar.MONTH) + 1, date.get(Calendar.DAY_OF_MONTH)
            ),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = NeonCyan
        )
        day.metrics.forEach { metric ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.label(metric.id), modifier = Modifier.weight(1f), fontSize = 11.sp, color = palette.textSecondary)
                Column(modifier = Modifier.weight(1.3f), horizontalAlignment = Alignment.End) {
                    if (metric.value != null) {
                        Text(
                            formatMetric(metric, day.reading?.regime, isGreek),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            textAlign = TextAlign.End
                        )
                        Text(
                            "${metric.source} · ${metric.timestampMs?.let { IsoTime.utcShort(it) } ?: s.timeUnknown}",
                            fontSize = 8.5.sp,
                            color = palette.textMuted,
                            textAlign = TextAlign.End
                        )
                    } else {
                        Text(
                            if (metric.unavailable == Unavailable.NOT_LICENSED) s.notLicensed else s.noData,
                            fontSize = 10.sp,
                            color = palette.textMuted,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
        }
        if (selected < today && day.metric(JournalMetricId.PRICE).value == null) {
            TextButton(onClick = { onLookUpDay(selected) }, enabled = lookingUpDay == null) {
                Text(if (lookingUpDay == selected) s.lookingUp else s.lookUp, fontSize = 11.sp)
            }
        }

        Text(
            text = "${s.backtestTitle} ${if (showBacktest) "▲" else "▼"}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = NeonEmerald,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showBacktest = !showBacktest }
                .padding(vertical = 8.dp)
        )
        if (showBacktest) BacktestSummary(backtest, s, isGreek)
        Text(s.disclaimer, fontSize = 9.sp, color = palette.textMuted)
    }
}

private fun formatMetric(metric: JournalMetric, regime: MarketRegime?, greek: Boolean): String {
    val v = metric.value ?: return "—"
    return when (metric.id) {
        JournalMetricId.PRICE, JournalMetricId.EMA_FAST, JournalMetricId.EMA_SLOW -> String.format(Locale.US, "$%,.0f", v)
        JournalMetricId.REGIME -> regime?.let { if (greek) it.titleEl else it.titleEn } ?: "—"
        JournalMetricId.DRAWDOWN, JournalMetricId.VOLATILITY -> String.format(Locale.US, "%.1f%%", v)
        else -> String.format(Locale.US, "%.0f", v)
    }
}

@Composable
private fun BacktestSummary(report: BacktestReport?, s: JournalStrings, greek: Boolean) {
    val palette = LocalAppColors.current

    @Composable
    fun line(text: String, bold: Boolean = false) {
        Text(
            text,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = if (bold) palette.textPrimary else palette.textSecondary
        )
    }

    fun pct(v: Double?) = v?.let { String.format(Locale.US, "%.0f%%", it * 100) } ?: "—"

    if (report == null) {
        line(s.backtestWaiting)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        line(s.backtestIntro)
        line(
            "${IsoTime.utc(report.firstEpochDay * DayJournal.DAY_MS)?.take(10) ?: "—"} → " +
                "${IsoTime.utc(report.lastEpochDay * DayJournal.DAY_MS)?.take(10) ?: "—"} · ${report.sources.joinToString()}"
        )
        report.horizons.forEach { h ->
            line("${s.horizon} ${h.horizonDays} ${s.days}: ${h.samples} ${s.samples}, ~${h.independentSamples} ${s.independent}", bold = true)
            line("${s.baseRate}: ${pct(h.baseRateUp)}")
            h.byRegime.filter { it.samples > 0 }.forEach { r ->
                val mean = r.meanReturn?.let { String.format(Locale.US, "%+.1f%%", it * 100) } ?: "—"
                line("${if (greek) r.regime.titleEl else r.regime.titleEn}: ${s.hitRate} ${pct(r.hitRate)}, ${s.meanMove} $mean (${r.samples})")
            }
            val brier = h.brier?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
            val base = h.brierBaseRate?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
            val skill = h.skill?.let { String.format(Locale.US, "%+.3f", it) } ?: "—"
            line("Brier $brier / $base · ${s.skill}: $skill")
            if (h.reliability.isNotEmpty()) {
                line(
                    "${s.calibration}: " + h.reliability.joinToString("; ") {
                        "${s.predicted} ${pct(it.meanPredicted)} → ${s.observed} ${pct(it.observedUp)}"
                    }
                )
            }
        }
    }
}
