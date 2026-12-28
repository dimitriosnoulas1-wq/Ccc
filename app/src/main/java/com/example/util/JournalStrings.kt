package com.example.util

import com.example.data.journal.JournalMetricId

/** Day journal and backtest copy. No defaults: a new line cannot ship in only one language. */
data class JournalStrings(
    val title: String,
    val subtitle: String,
    val previousMonth: String,
    val nextMonth: String,
    val weekdays: List<String>,
    val loading: String,
    val lookUp: String,
    val lookingUp: String,
    val notLicensed: String,
    val noData: String,
    val timeUnknown: String,
    val backtestTitle: String,
    val backtestWaiting: String,
    val backtestIntro: String,
    val horizon: String,
    val days: String,
    val baseRate: String,
    val skill: String,
    val hitRate: String,
    val meanMove: String,
    val samples: String,
    val independent: String,
    val calibration: String,
    val predicted: String,
    val observed: String,
    val disclaimer: String,
    val price: String,
    val regime: String,
    val score: String,
    val drawdown: String,
    val emaFast: String,
    val emaSlow: String,
    val rsi: String,
    val volatility: String,
    val fearGreed: String,
    val etfFlows: String,
    val derivatives: String,
    val whales: String
) {
    fun label(id: JournalMetricId): String = when (id) {
        JournalMetricId.PRICE -> price
        JournalMetricId.REGIME -> regime
        JournalMetricId.SCORE -> score
        JournalMetricId.DRAWDOWN -> drawdown
        JournalMetricId.EMA_FAST -> emaFast
        JournalMetricId.EMA_SLOW -> emaSlow
        JournalMetricId.RSI -> rsi
        JournalMetricId.VOLATILITY -> volatility
        JournalMetricId.FEAR_GREED -> fearGreed
        JournalMetricId.ETF_FLOWS -> etfFlows
        JournalMetricId.DERIVATIVES -> derivatives
        JournalMetricId.WHALES -> whales
    }

    companion object {
        fun of(greek: Boolean): JournalStrings = if (greek) GREEK else ENGLISH

        val ENGLISH = JournalStrings(
            title = "DAY JOURNAL",
            subtitle = "Every day with its numbers, source and time (UTC)",
            previousMonth = "Previous month",
            nextMonth = "Next month",
            weekdays = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"),
            loading = "Loading daily history…",
            lookUp = "Look up this day's price",
            lookingUp = "Looking up…",
            notLicensed = "Unavailable: no licensed history",
            noData = "Unavailable",
            timeUnknown = "time not reported",
            backtestTitle = "Walk-forward backtest",
            backtestWaiting = "Needs at least 200 days of history.",
            backtestIntro = "Each past day is read using only data up to that day, then compared with what followed. " +
                "Zones 1–2 are tested against a higher price, zones 3–4 against a lower one.",
            horizon = "After",
            days = "days",
            baseRate = "All days that closed higher",
            skill = "Skill vs base rate (above 0 adds information)",
            hitRate = "hit",
            meanMove = "mean",
            samples = "days",
            independent = "roughly independent",
            calibration = "Calibration (predicted vs observed rise)",
            predicted = "predicted",
            observed = "observed",
            disclaimer = "Past behaviour, for education only. Not investment advice.",
            price = "BTC price",
            regime = "Zone",
            score = "Heat score (0–100)",
            drawdown = "From cycle high",
            emaFast = "EMA20",
            emaSlow = "EMA50",
            rsi = "RSI(14)",
            volatility = "Realized volatility (30d)",
            fearGreed = "Fear & Greed",
            etfFlows = "ETF flows",
            derivatives = "Derivatives",
            whales = "Whale activity"
        )

        val GREEK = JournalStrings(
            title = "ΗΜΕΡΟΛΟΓΙΟ ΗΜΕΡΩΝ",
            subtitle = "Κάθε ημέρα με τους αριθμούς, την πηγή και την ώρα της (UTC)",
            previousMonth = "Προηγούμενος μήνας",
            nextMonth = "Επόμενος μήνας",
            weekdays = listOf("Δε", "Τρ", "Τε", "Πε", "Πα", "Σα", "Κυ"),
            loading = "Φόρτωση ημερήσιου ιστορικού…",
            lookUp = "Αναζήτηση τιμής αυτής της ημέρας",
            lookingUp = "Αναζήτηση…",
            notLicensed = "Μη διαθέσιμο: χωρίς αδειοδοτημένο ιστορικό",
            noData = "Μη διαθέσιμο",
            timeUnknown = "χωρίς ώρα πηγής",
            backtestTitle = "Αναδρομικός έλεγχος (walk-forward)",
            backtestWaiting = "Χρειάζονται τουλάχιστον 200 ημέρες ιστορικού.",
            backtestIntro = "Κάθε παλιά ημέρα διαβάζεται μόνο με δεδομένα έως τότε και συγκρίνεται με ό,τι ακολούθησε. " +
                "Οι ζώνες 1–2 ελέγχονται ως προς άνοδο, οι ζώνες 3–4 ως προς πτώση.",
            horizon = "Μετά από",
            days = "ημέρες",
            baseRate = "Όλες οι ημέρες που έκλεισαν ψηλότερα",
            skill = "Αξία έναντι βασικού ποσοστού (πάνω από 0 προσθέτει πληροφορία)",
            hitRate = "επιτυχία",
            meanMove = "μέσος",
            samples = "ημέρες",
            independent = "περίπου ανεξάρτητες",
            calibration = "Βαθμονόμηση (προβλεπόμενη και πραγματική άνοδος)",
            predicted = "προβλ.",
            observed = "πραγμ.",
            disclaimer = "Παρελθούσα συμπεριφορά, μόνο για εκπαίδευση. Δεν αποτελεί επενδυτική συμβουλή.",
            price = "Τιμή BTC",
            regime = "Ζώνη",
            score = "Δείκτης έντασης (0–100)",
            drawdown = "Από το υψηλό κύκλου",
            emaFast = "EMA20",
            emaSlow = "EMA50",
            rsi = "RSI(14)",
            volatility = "Πραγματοποιημένη μεταβλητότητα (30η)",
            fearGreed = "Fear & Greed",
            etfFlows = "Ροές ETF",
            derivatives = "Παράγωγα",
            whales = "Κινήσεις φαλαινών"
        )
    }
}
