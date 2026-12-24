package dev.claudio.solve.math

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sinh

/** Complex double. Real inputs keep an exactly zero imaginary part wherever the result is real. */
data class Cx(val re: Double, val im: Double = 0.0) {
    val isReal get() = im == 0.0
    val mod get() = if (im == 0.0) abs(re) else hypot(re, im)
    val arg get() = atan2(im, re)

    operator fun plus(o: Cx) = Cx(re + o.re, im + o.im)
    operator fun minus(o: Cx) = Cx(re - o.re, im - o.im)
    operator fun times(o: Cx) = if (isReal && o.isReal) Cx(re * o.re) else Cx(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: Cx): Cx {
        if (o.isReal) return Cx(re / o.re, if (isReal) 0.0 else im / o.re)
        val m = o.re * o.re + o.im * o.im
        return Cx((re * o.re + im * o.im) / m, (im * o.re - re * o.im) / m)
    }
    operator fun unaryMinus() = Cx(-re, if (isReal) 0.0 else -im)
    fun exp() = if (isReal) Cx(exp(re)) else exp(re).let { Cx(it * cos(im), it * sin(im)) }
    fun ln() = if (isReal && re > 0) Cx(ln(re)) else Cx(ln(mod), arg)
    fun sqrt(): Cx = when {
        isReal && re >= 0 -> Cx(kotlin.math.sqrt(re))
        isReal -> Cx(0.0, kotlin.math.sqrt(-re))
        else -> {
            val r = mod
            val a = kotlin.math.sqrt((r + abs(re)) / 2)
            val b = abs(im) / (2 * a)
            val (x, y) = if (re >= 0) a to b else b to a
            Cx(x, if (im < 0) -y else y)
        }
    }
    fun pow(e: Cx): Cx = when {
        mod == 0.0 -> if (e.re > 0) ZERO else Cx(Double.NaN)
        e.isReal && isReal && (re > 0 || e.re == Math.rint(e.re)) -> Cx(Math.pow(re, e.re))
        e == Cx(0.5) -> sqrt()
        e.isReal && e.re == Math.rint(e.re) && abs(e.re) <= 64 -> {
            val p = (1..abs(e.re).toInt()).fold(ONE) { acc, _ -> acc * this }
            if (e.re < 0) ONE / p else p
        }
        else -> (e * ln()).exp()
    }

    companion object {
        val ZERO = Cx(0.0)
        val ONE = Cx(1.0)
        val I = Cx(0.0, 1.0)
    }
}

fun Expr.numeric(vars: Map<String, Cx> = emptyMap()): Cx = when (this) {
    is Num -> Cx(re.toDouble(), if (im.isZero) 0.0 else im.toDouble())
    Pi -> Cx(Math.PI)
    E -> Cx(Math.E)
    is Sym -> vars[name] ?: throw MathError("UNKNOWN $name")
    is Sum -> {
        var acc = Cx.ZERO
        var top = 0.0
        for (t in terms) t.numeric(vars).let { acc += it; top = maxOf(top, it.mod) }
        // What is left after a near-perfect cancellation is rounding noise, not a result.
        val noise = top * 4e-16 * terms.size
        Cx(if (abs(acc.re) < noise) 0.0 else acc.re, if (abs(acc.im) < noise) 0.0 else acc.im)
    }
    is Prod -> factors.fold(Cx.ONE) { a, f -> a * f.numeric(vars) }
    is Pow -> base.numeric(vars).let { b ->
        if (exp is Num && exp.isReal && exp.re == Rat.of(1, 3) && b.isReal && b.re >= 0) Cx(Math.cbrt(b.re))
        else if (base == E) exp.numeric(vars).exp() else b.pow(exp.numeric(vars))
    }
    is Fn -> f.numeric(arg.numeric(vars))
    is Mat -> throw MathError("NOT A SINGLE NUMBER")
}

fun F.numeric(z: Cx): Cx {
    val x = z.re
    val real = z.isReal
    fun half(a: Cx) = Cx(a.re / 2, a.im / 2)
    return when (this) {
        F.SIN -> if (real) Cx(sin(x)) else Cx(sin(x) * cosh(z.im), cos(x) * sinh(z.im))
        F.COS -> if (real) Cx(cos(x)) else Cx(cos(x) * cosh(z.im), -sin(x) * sinh(z.im))
        F.TAN -> if (real) Cx(kotlin.math.tan(x)) else F.SIN.numeric(z) / F.COS.numeric(z)
        F.ASIN -> if (real && abs(x) <= 1) Cx(kotlin.math.asin(x)) else -(Cx.I * (Cx.I * z + (Cx.ONE - z * z).sqrt()).ln())
        F.ACOS -> if (real && abs(x) <= 1) Cx(kotlin.math.acos(x)) else Cx(Math.PI / 2) - F.ASIN.numeric(z)
        F.ATAN -> if (real) Cx(kotlin.math.atan(x)) else half(Cx.I * ((Cx.ONE - Cx.I * z).ln() - (Cx.ONE + Cx.I * z).ln()))
        F.SINH -> if (real) Cx(sinh(x)) else Cx(sinh(x) * cos(z.im), cosh(x) * sin(z.im))
        F.COSH -> if (real) Cx(cosh(x)) else Cx(cosh(x) * cos(z.im), sinh(x) * sin(z.im))
        F.TANH -> if (real) Cx(kotlin.math.tanh(x)) else F.SINH.numeric(z) / F.COSH.numeric(z)
        F.ASINH -> if (real) Cx(kotlin.math.asinh(x)) else (z + (z * z + Cx.ONE).sqrt()).ln()
        F.ACOSH -> if (real && x >= 1) Cx(kotlin.math.acosh(x)) else (z + (z - Cx.ONE).sqrt() * (z + Cx.ONE).sqrt()).ln()
        F.ATANH -> if (real && abs(x) < 1) Cx(kotlin.math.atanh(x)) else half((Cx.ONE + z).ln() - (Cx.ONE - z).ln())
        F.LN -> z.ln()
        F.ABS -> Cx(z.mod)
        F.RE -> Cx(x)
        F.IM -> Cx(z.im)
        F.ARG -> Cx(z.arg)
        F.CONJ -> Cx(x, if (real) 0.0 else -z.im)
        F.FACT -> if (real) Cx(gamma(x + 1)) else throw MathError("FACTORIAL NEEDS A REAL NUMBER")
        F.STEP -> if (real) Cx(if (x > 0) 1.0 else if (x < 0) 0.0 else .5) else throw MathError("u(t) NEEDS A REAL NUMBER")
        F.DELTA, F.DELTA1, F.DELTA2 -> if (!real || x == 0.0) throw MathError("δ(0) IS INFINITE") else Cx.ZERO
    }
}

/** Lanczos approximation (g = 7, n = 9). */
fun gamma(x: Double): Double {
    if (x <= 0 && x == Math.rint(x)) throw MathError("FACTORIAL OF A NEGATIVE")
    if (x < 0.5) return Math.PI / (sin(Math.PI * x) * gamma(1 - x))
    val y = x - 1
    var a = LANCZOS[0]
    for (i in 1 until LANCZOS.size) a += LANCZOS[i] / (y + i)
    val t = y + 7.5
    // In two halves, so the power alone doesn't overflow before the exponential brings it back.
    val p = Math.pow(t, (y + 0.5) / 2)
    return kotlin.math.sqrt(2 * Math.PI) * p * exp(-t) * p * a
}

private val LANCZOS = doubleArrayOf(
    0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059,
    12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7,
)

/** Turns numbers into what the display shows. "ᴇ" never appears: the exponent marker is a plain E. */
object Digits {
    const val SHOWN = 12

    /** Text and whether it is the exact value. */
    fun of(r: Rat): Pair<String, Boolean> {
        val full = r.decimal(MathContext(SHOWN + 20))
        val shown = full.round(MathContext(SHOWN, RoundingMode.HALF_EVEN))
        // Integers stay whole as long as the line can hold them.
        if (r.isInt && r.n.abs().toString().length <= 15) return minus(r.n.toString()) to true
        return text(shown) to (Rat.of(shown) == r)
    }

    fun of(x: Double): String = when {
        x.isNaN() -> throw MathError("UNDEFINED")
        x.isInfinite() -> throw MathError("TOO LARGE")
        else -> text(BigDecimal(x).round(MathContext(SHOWN, RoundingMode.HALF_EVEN)))
    }

    /** A real or complex value; tiny leftovers next to a much larger part are dropped. */
    fun of(z: Cx): String {
        val re = if (abs(z.re) < abs(z.im) * 1e-14) 0.0 else z.re
        val im = if (abs(z.im) < abs(z.re) * 1e-14) 0.0 else z.im
        if (im == 0.0) return of(re)
        val b = of(abs(im)).let { if (it == "1") "i" else "${it}i" }
        val sign = if (im < 0) "−" else if (re == 0.0) "" else "+"
        return if (re == 0.0) sign + b else of(re) + sign + b
    }

    private fun text(v: BigDecimal): String {
        if (v.signum() == 0) return "0"
        val s = v.stripTrailingZeros()
        val exp = s.precision() - s.scale() - 1
        return minus(
            if (exp in -7..14) s.toPlainString()
            else s.movePointLeft(exp).toPlainString() + "E" + exp,
        )
    }

    private fun minus(s: String) = s.replace('-', '−')
}
