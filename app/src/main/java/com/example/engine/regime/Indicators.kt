package com.example.engine.regime

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Causal indicator series: element i depends only on values 0..i, so a walk-forward test
 * that reads element i cannot see the future. Elements without enough history are NaN.
 */
object Indicators {

    fun ema(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size) { Double.NaN }
        if (period <= 0 || values.size < period) return out
        val k = 2.0 / (period + 1)
        var ema = 0.0
        for (i in 0 until period) ema += values[i]
        ema /= period
        out[period - 1] = ema
        for (i in period until values.size) {
            ema += (values[i] - ema) * k
            out[i] = ema
        }
        return out
    }

    /** Wilder RSI. A completely flat window reads 50. */
    fun rsi(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size) { Double.NaN }
        if (period <= 0 || values.size <= period) return out
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val d = values[i] - values[i - 1]
            if (d >= 0) gain += d else loss -= d
        }
        gain /= period
        loss /= period
        out[period] = rsiFrom(gain, loss)
        for (i in period + 1 until values.size) {
            val d = values[i] - values[i - 1]
            gain = (gain * (period - 1) + if (d > 0) d else 0.0) / period
            loss = (loss * (period - 1) + if (d < 0) -d else 0.0) / period
            out[i] = rsiFrom(gain, loss)
        }
        return out
    }

    private fun rsiFrom(gain: Double, loss: Double): Double = when {
        gain == 0.0 && loss == 0.0 -> 50.0
        loss == 0.0 -> 100.0
        else -> 100.0 - 100.0 / (1.0 + gain / loss)
    }

    /** Annualized standard deviation of daily log returns over [period] returns (crypto trades 365 days). */
    fun realizedVolatility(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size) { Double.NaN }
        if (period < 2) return out
        for (i in period until values.size) {
            var sum = 0.0
            var sumSq = 0.0
            for (j in i - period + 1..i) {
                val r = ln(values[j] / values[j - 1])
                sum += r
                sumSq += r * r
            }
            val variance = ((sumSq - sum * sum / period) / (period - 1)).coerceAtLeast(0.0)
            out[i] = sqrt(variance * 365.0)
        }
        return out
    }

    /** Share (0..1) of the trailing [window] values that are at or below element i. */
    fun trailingRank(values: DoubleArray, i: Int, window: Int): Double {
        val current = values[i]
        if (current.isNaN()) return Double.NaN
        var total = 0
        var atOrBelow = 0
        for (j in maxOf(0, i - window + 1)..i) {
            val v = values[j]
            if (v.isNaN()) continue
            total++
            if (v <= current) atOrBelow++
        }
        return atOrBelow.toDouble() / total
    }
}
