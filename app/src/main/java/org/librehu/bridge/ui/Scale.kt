package org.librehu.bridge.ui

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Values of a slider, from 0 to 1 along it: every [step] from [min] to [max]. A range that goes over two powers of ten
 * (20 to 20000 Hz) is logarithmic, as on an equaliser: otherwise the bass would be the first two millimetres.
 */
class Scale(
    val min: Int,
    max: Int,
    step: Int,
) {
    val max = max.coerceAtLeast(min + 1)
    private val step = step.coerceIn(1, this.max - min)
    private val log = min > 0 && this.max / min >= 100

    /** How many values there are. */
    val count = (this.max - min) / this.step + 1

    /** Stops drawn on the slider: past 20 values, they are only noise. */
    val stops = if (log || count > 20) 0 else count - 2

    fun position(value: Int): Float {
        val v = value.coerceIn(min, max).toDouble()
        return (if (log) ln(v / min) / ln(max.toDouble() / min) else (v - min) / (max - min)).toFloat()
    }

    fun value(position: Float): Int {
        val p = position.coerceIn(0f, 1f).toDouble()
        if (!log) return nearest(min + p * (max - min))
        val v = min * (max.toDouble() / min).pow(p)
        // Two figures are enough for the finger (1 200, not 1 187); the buttons and the keyboard give the others.
        val unit = 10.0.pow((ln(v) / ln(10.0)).toInt() - 1).coerceAtLeast(1.0)
        return if (p == 1.0) max else nearest((v / unit).roundToInt() * unit)
    }

    /** The allowed value closest to [v]. */
    fun nearest(v: Double): Int = if (v >= max) max else (min + ((v - min) / step).roundToInt() * step).coerceIn(min, max)

    /** One step up or down: a hundredth of a logarithmic scale's value. */
    fun next(
        value: Int,
        up: Boolean,
    ): Int {
        val d = if (log) maxOf(step, value / 100) else step
        return nearest((value + if (up) d else -d).toDouble())
    }
}
