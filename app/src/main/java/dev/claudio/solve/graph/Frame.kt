package dev.claudio.solve.graph

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/** The part of the plane in sight. */
data class Frame(val x0: Double, val x1: Double, val y0: Double, val y1: Double) {
    val w get() = x1 - x0
    val h get() = y1 - y0

    fun moved(dx: Double, dy: Double) = Frame(x0 + dx, x1 + dx, y0 + dy, y1 + dy).takeIf { it.sound } ?: this

    /** [kx] and [ky] above 1 show less of the plane; the point ([x], [y]) stays where it is. */
    fun zoomed(kx: Double, ky: Double, x: Double, y: Double) =
        Frame(x - (x - x0) / kx, x + (x1 - x) / kx, y - (y - y0) / ky, y + (y1 - y) / ky).takeIf { it.sound } ?: this

    /** Wide enough on both sides for a unit to be as long across as it is up, with [aspect] = height / width. */
    fun square(aspect: Double): Frame {
        val want = maxOf(w, h / aspect)
        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        return Frame(cx - want / 2, cx + want / 2, cy - want * aspect / 2, cy + want * aspect / 2)
    }

    private val sound get() = listOf(x0 to x1, y0 to y1).all { (a, b) -> a.isFinite() && b.isFinite() && b - a in 1e-9..1e12 && b - a > 1e-11 * maxOf(abs(a), abs(b)) }
}

/** A line of the grid; the ones without a label only help the eye. */
class Tick(val at: Double, val label: String?)

object Ticks {
    /** Round numbers from [a] to [b], [count] or so of them, with [parts] of each step in between. With [turns] they are fractions of π. */
    fun of(a: Double, b: Double, count: Int, turns: Boolean = false): List<Tick> {
        if (turns) return pi(a, b, count) ?: of(a, b, count)
        val step = step((b - a) / count)
        val lead = (step / 10.0.pow(floor(log10(step) + 1e-9))).roundToLong()
        val fine = step / if (lead == 2L) 4 else 5
        val every = (step / fine).roundToLong()
        return (ceil(a / fine).toLong()..floor(b / fine).toLong()).map { k -> Tick(k * fine, if (k % every == 0L) text(k / every, step) else null) }
    }

    /** 1, 2 or 5 times a power of ten, not less than [x]. */
    fun step(x: Double): Double {
        val p = 10.0.pow(floor(log10(x)))
        return listOf(1.0, 2.0, 5.0, 10.0).first { it * p >= x * (1 - 1e-9) } * p
    }

    private fun text(k: Long, step: Double): String = number(BigDecimal(k).multiply(BigDecimal(step).round(MathContext(3))))

    fun number(v: BigDecimal): String {
        if (v.signum() == 0) return "0"
        val s = v.stripTrailingZeros()
        val exp = s.precision() - s.scale() - 1
        return (if (exp in -3..4) s.toPlainString() else s.movePointLeft(exp).toPlainString() + "E" + exp).replace('-', '−')
    }

    private fun pi(a: Double, b: Double, count: Int): List<Tick>? {
        val want = (b - a) / count / Math.PI
        // From a twelfth of π to a hundred: past that, plain numbers read better.
        val (n, d) = listOf(1 to 12, 1 to 6, 1 to 4, 1 to 2, 1 to 1, 2 to 1, 5 to 1, 10 to 1, 20 to 1, 50 to 1, 100 to 1).firstOrNull { (n, d) -> n.toDouble() / d >= want } ?: return null
        if (want < 1.0 / 30) return null
        val parts = if (n == 5) 5 else if (d == 12 || d == 4) 3 else 2
        val fine = n * Math.PI / d / parts
        return (ceil(a / fine).toLong()..floor(b / fine).toLong()).map { k -> Tick(k * fine, if (k % parts == 0L) turns(k / parts * n, d.toLong()) else null) }
    }

    /** n/d of π, reduced. */
    fun turns(n: Long, d: Long): String {
        if (n == 0L) return "0"
        val g = java.math.BigInteger.valueOf(n).gcd(java.math.BigInteger.valueOf(d)).toLong()
        val p = abs(n / g)
        return (if (n < 0) "−" else "") + (if (p == 1L) "" else "$p") + "π" + if (d / g == 1L) "" else "/${d / g}"
    }

    /** [x] with as many digits as tell apart two points [resolution] away from each other. */
    fun reading(x: Double, resolution: Double): String {
        if (!x.isFinite()) return "–"
        if (abs(x) < resolution * 1e-6) return "0"
        val digits = (floor(log10(abs(x))) - floor(log10(resolution)) + 1).toInt().coerceIn(2, 10)
        return number(BigDecimal(x).round(MathContext(digits)))
    }
}
