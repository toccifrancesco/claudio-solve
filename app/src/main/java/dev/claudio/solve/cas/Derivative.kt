package dev.claudio.solve.cas

import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.REAL_VALUED
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isComplexLettered
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** Derivative, not simplified. Other variables count as constants, so this is the partial derivative too. */
fun diff(e: Expr, x: String): Expr = when {
    !e.has(x) -> Num.ZERO
    e is Sym -> Num.ONE
    e is Sum -> sum(e.terms.map { diff(it, x) })
    e is Prod -> sum(e.factors.indices.filter { e.factors[it].has(x) }.map { i ->
        prod(e.factors.mapIndexed { j, f -> if (j == i) diff(f, x) else f })
    })
    e is Pow -> when {
        !e.exp.has(x) -> prod(listOf(e.exp, pow(e.base, e.exp - Num.ONE), diff(e.base, x)))
        !e.base.has(x) -> prod(listOf(e, fn(F.LN, e.base), diff(e.exp, x)))
        else -> e * (diff(e.exp, x) * fn(F.LN, e.base) + e.exp * diff(e.base, x) / e.base)
    }
    e is Fn && e.f == F.LN && e.arg is Fn && e.arg.f == F.ABS && !e.arg.arg.isComplexLettered() -> diff(e.arg.arg, x) / e.arg.arg
    e is Fn && (e.f in REAL_VALUED && e.f != F.ABS || e.f == F.CONJ || e.arg.isComplexLettered() && e.f == F.ABS) -> partsDerivative(e, x)
    e is Fn -> outer(e.f, e.arg) * diff(e.arg, x)
    e is Mat -> e.map { diff(it, x) }
    else -> Num.ZERO
}

/** Re, Im, conj and | | of something complex can be followed along a real letter only: in z they have no derivative. */
private fun partsDerivative(e: Fn, x: String): Expr {
    if (Letters.isComplex(x)) throw MathError("${if (e.f == F.ABS) "| |" else e.f.label} HAS NO DERIVATIVE IN A COMPLEX $x")
    val d = diff(e.arg, x)
    return when (e.f) {
        F.ABS -> fn(F.RE, fn(F.CONJ, e.arg) * d) / e
        F.ARG -> fn(F.IM, d / e.arg)
        else -> fn(e.f, d)
    }
}

/** f′(u) */
private fun outer(f: F, u: Expr): Expr {
    val one = Num.ONE
    val sq = pow(u, Num.TWO)
    return when (f) {
        F.SIN -> fn(F.COS, u)
        F.COS -> -fn(F.SIN, u)
        F.TAN -> pow(fn(F.COS, u), Num.of(-2))
        F.ASIN -> one / sqrt(one - sq)
        F.ACOS -> -(one / sqrt(one - sq))
        F.ATAN -> one / (one + sq)
        F.SINH -> fn(F.COSH, u)
        F.COSH -> fn(F.SINH, u)
        F.TANH -> pow(fn(F.COSH, u), Num.of(-2))
        F.ASINH -> one / sqrt(sq + one)
        F.ACOSH -> one / sqrt(sq - one)
        F.ATANH -> one / (one - sq)
        F.LN -> one / u
        F.ABS -> u / fn(F.ABS, u)
        F.STEP -> fn(F.DELTA, u)
        F.DELTA -> fn(F.DELTA1, u)
        F.DELTA1 -> fn(F.DELTA2, u)
        F.DELTA2 -> throw MathError("STOPS AT δ″")
        else -> throw MathError("NO DERIVATIVE FOR ${f.label.uppercase()}")
    }
}

/** The derivative with the rules that lead to it, outermost first. */
fun derive(e: Expr, x: String, t: Trace): Expr {
    if (e is Mat) return e.map { derive(it, x, t) }
    val r = simplify(diff(e, x))
    if (e.has(x)) {
        explain(e, x, t, 0)
        val last = "${d(x, e)}=${s(r)}"
        if (t.steps.size > 1 && t.steps.none { last in it.math }) t.add("put together", null, last)
    }
    return r
}

private fun d(x: String, e: Expr) = "\\d{$x}{${s(e)}}"

private fun explain(e: Expr, x: String, t: Trace, depth: Int) {
    if (!e.has(x) || e is Sym || t.steps.size > 14) return
    fun done(title: String, formula: String) = t.add(title, formula, "${d(x, e)}=${s(simplify(diff(e, x)))}")
    when (e) {
        is Sum -> {
            t.add("sum rule", "(f+g)'=f'+g'", "${d(x, e)}=" + e.terms.filter { it.has(x) }.joinToString("+") { d(x, it) })
            e.terms.forEach { explain(it, x, t, depth + 1) }
        }
        is Prod -> {
            val (moving, still) = e.factors.partition { it.has(x) }
            if (moving.size == 1) {
                val m = moving[0]
                if (m is Sym) return
                if (m is Pow && m.base is Sym && !m.exp.has(x)) return done("power rule", "(k x^{n})'=k n x^{n-1}")
                return explain(m, x, t, depth + 1)
            }
            val (below, above) = moving.partition { it is Pow && it.base != E && it.exp is Num && it.exp.isReal && it.exp.re.sign < 0 }
            if (below.isNotEmpty()) {
                val f = prod(above)
                val g = pow(prod(below), Num.MINUS)
                if (above.isNotEmpty()) {
                    t.add("quotient rule", "(\\f{f}{g})'=\\f{f'g-f g'}{g^{2}}", "f=${s(prod(still + above))}", "g=${s(g)}", "${d(x, e)}=${s(simplify(diff(e, x)))}")
                    explain(f, x, t, depth + 1)
                    explain(g, x, t, depth + 1)
                    return
                }
            }
            val f = moving[0]
            val g = prod(moving.drop(1))
            t.add("product rule", "(f g)'=f'g+f g'", "f=${s(f)}", "g=${s(g)}", "${d(x, f * g)}=${d(x, f)}(${s(g)})+(${s(f)})${d(x, g)}")
            explain(f, x, t, depth + 1)
            explain(g, x, t, depth + 1)
        }
        is Pow -> when {
            !e.exp.has(x) -> if (e.base is Sym) done("power rule", "(x^{n})'=n x^{n-1}") else {
                done("chain rule on a power", "(u^{n})'=n u^{n-1}u'")
                explain(e.base, x, t, depth + 1)
            }
            !e.base.has(x) -> {
                val formula = if (e.base == E) "(e^{u})'=e^{u}u'" else "(a^{u})'=a^{u}ln(a)u'"
                done(if (e.exp is Sym) "exponential" else "chain rule on an exponential", formula)
                if (linear(e.exp, x) == null) explain(e.exp, x, t, depth + 1)
            }
            else -> done("logarithmic derivative", "(f^{g})'=f^{g}(g'ln(f)+g\\f{f'}{f})")
        }
        is Fn -> {
            val name = e.f.label
            if (e.f in REAL_VALUED && !e.arg.isRealExpr() || e.f == F.CONJ) {
                val u = "\\a{u}'=\\f{Re(conj(u)u')}{\\a{u}}".takeIf { e.f == F.ABS } ?: "arg(u)'=Im(\\f{u'}{u})".takeIf { e.f == F.ARG } ?: "$name(u)'=$name(u')"
                done("derivative along a real letter", u)
                return explain(e.arg, x, t, depth + 1)
            }
            val simple = e.arg is Sym
            val u = Sym(if (simple) x else "u")
            val formula = when (e.f) {
                F.ABS -> "\\a{u}'=\\f{u}{\\a{u}}u'"
                else -> "($name(${u.name}))'=${s(outer(e.f, u))}" + if (simple) "" else "u'"
            }
            done(if (simple) "standard derivative" else "chain rule", formula)
            if (!simple && linear(e.arg, x) == null) explain(e.arg, x, t, depth + 1)
        }
        else -> {}
    }
}
