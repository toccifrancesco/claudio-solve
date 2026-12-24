package dev.claudio.solve.graph

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.gamma
import dev.claudio.solve.math.numeric
import kotlin.math.abs

/**
 * An expression as a fast function of the letters in [names], in that order. NaN where there is no real value.
 * It goes through plain doubles and only where those fail through complex ones: |√x| is real for a negative x too.
 */
class Real(val expr: Expr, val names: List<String>) {
    private val run = compile(expr)

    operator fun invoke(vararg v: Double): Double {
        val fast = run(v)
        if (!fast.isNaN()) return if (fast.isInfinite()) Double.NaN else fast
        val z = try { expr.numeric(names.indices.associate { names[it] to Cx(v[it]) }) } catch (_: MathError) { return Double.NaN }
        return if (z.re.isFinite() && abs(z.im) <= 1e-14 + 1e-10 * abs(z.re)) z.re else Double.NaN
    }

    private fun compile(e: Expr): (DoubleArray) -> Double = when (e) {
        is Num -> (if (e.isReal) e.re.toDouble() else Double.NaN).let { v -> { _ -> v } }
        Pi -> { _ -> Math.PI }
        E -> { _ -> Math.E }
        is Sym -> names.indexOf(e.name).let { i -> if (i < 0) throw MathError("UNKNOWN ${e.name}") else { v -> v[i] } }
        is Sum -> e.terms.map(::compile).toTypedArray().let { ts ->
            { v ->
                var acc = 0.0
                var top = 0.0
                for (t in ts) { val x = t(v); acc += x; top = maxOf(top, abs(x)) }
                // The same rounding noise the exact engine leaves out.
                if (abs(acc) < top * 4e-16 * ts.size) 0.0 else acc
            }
        }
        is Prod -> e.factors.map(::compile).toTypedArray().let { fs -> { v -> var acc = 1.0; for (f in fs) acc *= f(v); acc } }
        is Pow -> power(e)
        is Fn -> compile(e.arg).let { a -> val f = function(e.f); { v -> f(a(v)) } }
        is Mat -> throw MathError("NOT A SINGLE NUMBER")
    }

    private fun power(e: Pow): (DoubleArray) -> Double {
        val b = compile(e.base)
        val k = (e.exp as? Num)?.takeIf { it.isReal }?.re
        if (e.base == E) return compile(e.exp).let { x -> { v -> Math.exp(x(v)) } }
        if (k != null) {
            val p = k.toDouble()
            return when {
                k == Rat.of(2) -> { v -> b(v).let { it * it } }
                k == Rat.HALF -> { v -> kotlin.math.sqrt(b(v)) }
                k == Rat.of(-1) -> { v -> b(v).let { if (it == 0.0) Double.NaN else 1 / it } }
                k == Rat.of(1, 3) -> { v -> b(v).let { if (it < 0) Double.NaN else Math.cbrt(it) } }
                p < 0 -> { v -> b(v).let { if (it == 0.0) Double.NaN else Math.pow(it, p) } }
                else -> { v -> Math.pow(b(v), p) }
            }
        }
        val x = compile(e.exp)
        return { v -> val base = b(v); val p = x(v); if (base == 0.0 && p <= 0) Double.NaN else Math.pow(base, p) }
    }

    private fun function(f: F): (Double) -> Double = when (f) {
        F.SIN -> Math::sin
        F.COS -> Math::cos
        F.TAN -> Math::tan
        F.ASIN -> Math::asin
        F.ACOS -> Math::acos
        F.ATAN -> Math::atan
        F.SINH -> Math::sinh
        F.COSH -> Math::cosh
        F.TANH -> Math::tanh
        F.ASINH -> { x -> kotlin.math.asinh(x) }
        F.ACOSH -> { x -> kotlin.math.acosh(x) }
        F.ATANH -> { x -> if (abs(x) >= 1) Double.NaN else kotlin.math.atanh(x) }
        F.LN -> { x -> if (x > 0) Math.log(x) else Double.NaN }
        F.ABS -> { x -> abs(x) }
        F.RE, F.CONJ -> { x -> x }
        F.IM -> { x -> if (x.isNaN()) x else 0.0 }
        F.ARG -> { x -> if (x > 0) 0.0 else if (x < 0) Math.PI else Double.NaN }
        F.STEP -> { x -> if (x > 0) 1.0 else if (x < 0) 0.0 else if (x == 0.0) .5 else x }
        F.DELTA, F.DELTA1, F.DELTA2 -> { x -> if (x == 0.0) Double.NaN else x * 0.0 }
        F.FACT -> { x -> try { gamma(x + 1) } catch (_: MathError) { Double.NaN } }
    }
}
