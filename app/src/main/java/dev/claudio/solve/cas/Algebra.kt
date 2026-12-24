package dev.claudio.solve.cas

import dev.claudio.solve.edit.Show
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.OutOfTime
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isPositive
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.parts
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.split
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** Infinity is only ever a limit of integration. */
const val INFINITY = "∞"

/** One line of reasoning: the rule's name, the general formula, and what it gives here (tape notation); [axes] adds a drawing of the coordinates. */
class Step(val title: String, val formula: String?, val math: List<String>, val axes: Coords? = null)

class Trace {
    val steps = mutableListOf<Step>()
    fun add(title: String, formula: String?, vararg math: String) {
        // "a=a" teaches nothing.
        steps += Step(title, formula, math.filter { m -> m.isNotBlank() && m.split("=").let { it.size != 2 || it[0] != it[1] } })
    }

    /** Runs an attempt; if it finds nothing, its steps go too. */
    fun <T> attempt(f: () -> T?): T? {
        val mark = steps.size
        return f() ?: run { while (steps.size > mark) steps.removeAt(steps.lastIndex); null }
    }
}

/** Text of an expression, in the notation steps are written in. */
fun s(e: Expr): String = Show.row(e).toString()

// ---- walking expressions ----

fun Expr.has(x: String): Boolean = when (this) {
    is Sym -> name == x
    is Num, Pi, E -> false
    is Sum -> terms.any { it.has(x) }
    is Prod -> factors.any { it.has(x) }
    is Pow -> base.has(x) || exp.has(x)
    is Fn -> arg.has(x)
    is Mat -> cells.any { it.has(x) }
}

/** Every node, outermost first. */
fun Expr.nodes(): Sequence<Expr> = sequence {
    yield(this@nodes)
    when (val e = this@nodes) {
        is Sum -> e.terms.forEach { yieldAll(it.nodes()) }
        is Prod -> e.factors.forEach { yieldAll(it.nodes()) }
        is Pow -> { yieldAll(e.base.nodes()); yieldAll(e.exp.nodes()) }
        is Fn -> yieldAll(e.arg.nodes())
        is Mat -> e.cells.forEach { yieldAll(it.nodes()) }
        else -> {}
    }
}

fun Expr.symbols(): List<String> = nodes().filterIsInstance<Sym>().map { it.name }.filter { it != INFINITY }.distinct()
    .sortedBy { Letters.all.indexOf(it).let { i -> if (i < 0) 99 else i } }.toList()

/** Rebuilds with every direct child changed. */
inline fun Expr.children(f: (Expr) -> Expr): Expr = when (this) {
    is Sum -> sum(terms.map { f(it) })
    is Prod -> prod(factors.map { f(it) })
    is Pow -> pow(f(base), f(exp))
    is Fn -> fn(this.f, f(arg))
    is Mat -> Mat(rows, cols, cells.map { f(it) })
    else -> this
}

/** Replaces [from] everywhere; a power of [from] counts too, so x⁴ is (x²)² and e^2x is (e^x)². */
fun Expr.replace(from: Expr, to: Expr): Expr {
    if (this == from) return to
    if (this is Pow) {
        if (from is Pow && base == from.base) {
            val k = exp / from.exp
            if (k is Num && k.isReal && k.re.isInt) return pow(to, k)
        }
        if (base == from) return pow(to, exp.replace(from, to))
    }
    return children { it.replace(from, to) }
}

fun Expr.at(x: String, v: Expr) = replace(Sym(x), v)

// ---- expanding and collecting ----

private const val MAX_TERMS = 400

fun expand(e: Expr): Expr = when (e) {
    is Sum -> sum(e.terms.map(::expand))
    is Prod -> {
        val fs = e.factors.map(::expand)
        val (sums, rest) = fs.partition { it is Sum }
        if (sums.isEmpty() || sums.fold(1L) { n, it -> n * (it as Sum).terms.size } > MAX_TERMS) prod(fs)
        else sums.fold(listOf(prod(rest))) { acc, f -> acc.flatMap { a -> (f as Sum).terms.map { prod(listOf(a, it)) } } }
            .let { sum(it).let { r -> if (r is Sum && r.terms.any { t -> t is Prod && t.factors.any { f -> f is Sum } }) sum(r.terms.map(::expand)) else r } }
    }
    is Pow -> {
        val b = expand(e.base)
        val k = (e.exp as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
        if (b is Sum && k != null && k in 2..10 && Math.pow(b.terms.size.toDouble(), k.toDouble()) < 3000) {
            var acc: Expr = b
            repeat(k - 1) { acc = sum((acc as? Sum)?.terms.orEmpty().ifEmpty { listOf(acc) }.flatMap { a -> b.terms.map { prod(listOf(a, it)) } }) }
            acc
        } else pow(b, expand(e.exp))
    }
    is Fn -> fn(e.f, expand(e.arg))
    is Mat -> e.map(::expand)
    else -> e
}

/** Coefficients by power of [x], lowest first; null when it isn't a polynomial in x. */
fun coeffs(e: Expr, x: String, maxDegree: Int = 40): List<Expr>? {
    val out = sortedMapOf<Int, Expr>()
    val all = expand(e)
    for (t in (all as? Sum)?.terms ?: listOf(all)) {
        var deg = 0
        val rest = mutableListOf<Expr>()
        for (f in (t as? Prod)?.factors ?: listOf(t)) {
            when {
                !f.has(x) -> rest += f
                f is Sym -> deg += 1
                f is Pow && f.base is Sym && f.exp is Num && f.exp.isReal ->
                    deg += f.exp.re.intOrNull()?.takeIf { it > 0 } ?: return null
                else -> return null
            }
        }
        if (deg > maxDegree) return null
        out[deg] = (out[deg] ?: Num.ZERO) + prod(rest)
    }
    val top = out.keys.lastOrNull { !isZero(out.getValue(it)) } ?: return listOf(Num.ZERO)
    return (0..top).map { out[it] ?: Num.ZERO }
}

fun fromCoeffs(c: List<Expr>, x: Expr): Expr = sum(c.mapIndexed { k, a -> if (k == 0) a else a * pow(x, Num.of(k.toLong())) })

/** ax + b as (a, b), with a ≠ 0. */
fun linear(e: Expr, x: String): Pair<Expr, Expr>? = coeffs(e, x, 1)?.takeIf { it.size == 2 }?.let { it[1] to it[0] }

// ---- is it zero? ----

private val probes = listOf(0.7315, 1.3873, 2.1927, 0.4139, 1.8713, 3.1173, 0.9371, 2.7191, 1.1237, 0.5519)

/** Values for the variables, different at every [round]. */
fun probe(names: List<String>, round: Int): Map<String, Cx> =
    names.mapIndexed { i, n ->
        // Past ten letters the list comes round again, shifted so that no two letters share a value.
        val v = probes[(i * 3 + round) % probes.size] + round * 0.0917 + i / probes.size * 0.3719
        n to if (Letters.isComplex(n)) Cx(v, probes[(i * 3 + round + 4) % probes.size] * 0.618) else Cx(v)
    }.toMap()

fun isZero(e: Expr): Boolean {
    if (e is Num) return e.isZero
    if (e is Sym || e == Pi || e == E) return false
    val names = e.symbols()
    return try {
        (0..2).all { r ->
            val v = probe(names, r)
            val size = (e as? Sum)?.terms?.maxOf { it.numeric(v).mod } ?: 1.0
            e.numeric(v).mod <= 1e-11 * maxOf(size, 1e-3)
        }
    } catch (x: OutOfTime) { throw x } catch (_: MathError) { false }
}

/** Equal at several points: the last word on whether a result is right. */
fun sameValue(a: Expr, b: Expr): Boolean {
    val names = (a.symbols() + b.symbols()).distinct()
    var seen = 0
    for (r in 0..8) {
        val v = probe(names, r)
        val (p, q) = try { a.numeric(v) to b.numeric(v) } catch (x: OutOfTime) { throw x } catch (_: MathError) { continue }
        if (!p.mod.isFinite() || !q.mod.isFinite()) continue
        if ((p - q).mod > 1e-7 * (1 + p.mod)) return false
        seen++
    }
    return seen > 0
}

// ---- fractions ----

/** One fraction over a common denominator: (top, bottom), both free of divisions by a variable. */
fun together(e: Expr): Pair<Expr, Expr> = when {
    e is Sum -> {
        val parts = e.terms.map(::together)
        val powers = LinkedHashMap<Expr, Rat>()
        parts.forEach { (_, d) ->
            for (f in (d as? Prod)?.factors ?: listOf(d)) {
                if (f is Num) continue
                val (b, k) = if (f is Pow && f.exp is Num && f.exp.isReal) f.base to f.exp.re else f to Rat.ONE
                if ((powers[b] ?: Rat.ZERO) < k) powers[b] = k
            }
        }
        val den = prod(powers.map { (b, k) -> pow(b, Num(k)) })
        expand(sum(parts.map { (n, d) -> prod(listOf(n, den, pow(d, Num.MINUS))) })) to den
    }
    e is Prod -> e.factors.map(::together).let { ps -> prod(ps.map { it.first }) to prod(ps.map { it.second }) }.let { (n, d) ->
        // Multiplying may have cancelled or crossed the bar again.
        val q = n / d
        if (q is Prod) sides(q) else sides(q)
    }
    e is Pow && e.exp is Num && e.exp.isReal && e.base != E -> {
        val (n, d) = together(e.base)
        if (d is Num && d.isOne && e.base is Sum) sides(pow(n, e.exp))
        // √(1/x) is not 1/√x when x is negative.
        else if (!e.exp.re.isInt && !d.isPositive()) e to Num.ONE
        else if (e.exp.re.sign > 0) pow(n, e.exp) to pow(d, e.exp)
        else pow(d, -e.exp) to pow(n, -e.exp)
    }
    else -> e to Num.ONE
}

/** Splits a product at the fraction bar. */
private fun sides(e: Expr): Pair<Expr, Expr> {
    val fs = (e as? Prod)?.factors ?: listOf(e)
    val (down, up) = fs.partition { it is Pow && it.base != E && it.exp is Num && it.exp.isReal && it.exp.re.sign < 0 }
    return prod(up) to prod(down.map { (it as Pow).let { p -> pow(p.base, -p.exp) } })
}

/** The things an expression is a polynomial of: x, or sin(x), or e^x... */
private fun atoms(e: Expr): Set<Expr> = when (e) {
    is Num -> emptySet()
    is Sum -> e.terms.flatMap(::atoms).toSet()
    is Prod -> e.factors.flatMap(::atoms).toSet()
    is Pow -> if (e.exp is Num && e.exp.isReal && e.exp.re.isInt) atoms(e.base) else setOf(e)
    else -> setOf(e)
}

/** Divides out what top and bottom have in common. */
fun cancel(e: Expr): Expr {
    val (n, d) = together(e)
    if (d is Num) return n / d
    val g = (atoms(n) + atoms(d))
    if (g.size == 1) {
        val u = Sym("·")
        val p = Poly.of(n.replace(g.first(), u), "·")
        val q = Poly.of(d.replace(g.first(), u), "·")
        if (p != null && q != null) {
            val c = p.gcd(q)
            if (c.degree > 0) return p.divide(c).first.expr(g.first()) / q.divide(c).first.expr(g.first())
            return n / d
        }
    }
    for (x in d.symbols()) divideExact(n, d, x)?.let { return it }
    return n / d
}

/** n/d when it comes out even, as polynomials in x with any coefficients. */
fun divideExact(n: Expr, d: Expr, x: String): Expr? {
    val a = coeffs(n, x)?.toMutableList() ?: return null
    val b = coeffs(d, x) ?: return null
    if (b.size < 2 || a.size < b.size) return null
    val q = MutableList<Expr>(a.size - b.size + 1) { Num.ZERO }
    for (i in q.indices.reversed()) {
        val lead = a[i + b.size - 1]
        if (isZero(lead)) continue
        val k = divideTerms(lead, b.last()) ?: return null
        q[i] = k
        b.forEachIndexed { j, c -> a[i + j] = expand(a[i + j] - k * c) }
    }
    return if (a.all(::isZero)) fromCoeffs(q, Sym(x)) else null
}

private fun divideTerms(a: Expr, b: Expr): Expr? {
    val q = expand(a / b)
    if (together(q).second.let { it is Num }) return q
    for (x in b.symbols()) divideExact(a, b, x)?.let { return it }
    return null
}

// ---- Euler ----

/** e^(a+ib) → e^a (cos b + i sin b). */
fun toTrig(e: Expr): Expr {
    if (e is Pow && e.base == E && !e.exp.isRealExpr()) {
        val w = toTrig(e.exp).parts()
        if (w != null) return pow(E, w.first) * (fn(F.COS, w.second) + Num.I * fn(F.SIN, w.second))
    }
    return e.children(::toTrig)
}

/** sin and cos of real things → complex exponentials. */
fun toExponential(e: Expr): Expr {
    val u = (e as? Fn)?.arg?.let(::toExponential)
    if (u != null) {
        val p = pow(E, Num.I * u)
        val m = pow(E, -(Num.I * u))
        if (e.f == F.SIN) return (p - m) / (Num.TWO * Num.I)
        if (e.f == F.COS) return (p + m) / Num.TWO
    }
    return e.children(::toExponential)
}

/** Re(z) = (z + conj z)/2 and Im(z) = (z − conj z)/2i: how Re(z) + i·Im(z) becomes z again. */
private fun rejoin(e: Expr): Expr {
    if (e is Fn && (e.f == F.RE || e.f == F.IM)) {
        val c = fn(F.CONJ, e.arg)
        return if (e.f == F.RE) (e.arg + c) / Num.TWO else (e.arg - c) / (Num.TWO * Num.I)
    }
    return e.children(::rejoin)
}

/** z written as Re(z) + i·Im(z). */
fun splitParts(e: Expr): Expr? = e.parts()?.let { (a, b) -> a + Num.I * b }

internal fun Expr.hasImaginary() = nodes().any { it is Num && !it.isReal }

// ---- simplifying ----

/** Rough length of the written formula; the shortest form wins. */
fun score(e: Expr): Int = when (e) {
    is Num -> (if (e.isReal) 2 else 3) + (if (e.re.isInt && e.im.isInt) 0 else 1) + e.re.n.bitLength() / 10 + e.re.d.bitLength() / 10
    is Sym, Pi, E -> 2
    is Sum -> e.terms.sumOf { score(it) + 1 }
    is Prod -> e.factors.sumOf { (if (it is Num && it == Num.MINUS) 1 else score(it)) + stacked(it) } + 1
    is Pow -> if (e.exp is Num && e.exp.isReal) {
        score(e.base) + 1 + (if (e.exp.re == -Rat.ONE || e.exp.re == Rat.HALF) 0 else 1) + (if (e.base is Sum) 1 else 0) + stacked(e.base)
    } else score(e.base) + score(e.exp)
    is Fn -> 2 + score(e.arg)
    is Mat -> e.cells.sumOf(::score)
}

/** A fraction inside a fraction costs extra. */
private fun stacked(e: Expr) = if (e is Sum && e.terms.any { t -> ((t as? Prod)?.factors ?: listOf(t)).any { it is Pow && it.exp is Num && it.exp.isReal && it.exp.re.sign < 0 && !it.isConst() } }) 4 else 0

/** sin² + cos² = 1 and its hyperbolic twin, by rewriting every even power of one function. */
private fun swapSquares(e: Expr, from: F, to: F): Expr {
    if (e is Pow && e.base is Fn && e.base.f == from && e.exp is Num && e.exp.isReal) {
        val k = e.exp.re.intOrNull()
        if (k != null && k >= 2) {
            val sq = pow(fn(to, e.base.arg), Num.TWO)
            val one = when (from) {
                F.SINH -> sq - Num.ONE
                F.COSH -> Num.ONE + sq
                else -> Num.ONE - sq
            }
            return pow(one, Num.of((k / 2).toLong())) * (if (k % 2 == 1) e.base else Num.ONE)
        }
    }
    return e.children { swapSquares(it, from, to) }
}
fun sinToCos(e: Expr) = swapSquares(e, F.SIN, F.COS)
fun cosToSin(e: Expr) = swapSquares(e, F.COS, F.SIN)

/** sin/cos → tan. */
private fun tangents(e: Expr): Expr {
    val fs = (e as? Prod)?.factors ?: return e.children(::tangents)
    for (f in fs) {
        val (b, k) = if (f is Pow && f.exp is Num && f.exp.isReal) f.base to f.exp.re else f to Rat.ONE
        if (b is Fn && b.f == F.SIN && k.isInt && k.sign > 0) {
            val c = fs.firstOrNull { it is Pow && it.base is Fn && it.base.f == F.COS && it.base.arg == b.arg && it.exp is Num && it.exp.re == -k }
            if (c != null) return tangents(prod(fs.filter { it !== f && it !== c })) * pow(fn(F.TAN, b.arg), Num(k))
        }
    }
    return e.children(::tangents)
}

/** Takes what every term shares out of a sum: x·e^x − e^x → (x−1)e^x. */
fun pullCommon(e: Expr): Expr {
    if (e !is Sum) return if (e is Prod) e.children(::pullCommon) else e
    fun powers(t: Expr) = ((t as? Prod)?.factors ?: listOf(t)).filter { it !is Num }.associate { f ->
        if (f is Pow && f.exp is Num && f.exp.isReal) f.base to f.exp.re else f to Rat.ONE
    }
    val maps = e.terms.map(::powers)
    val shared = maps[0].mapNotNull { (b, _) ->
        val ks = maps.map { it[b] ?: return@mapNotNull null }
        if (ks.all { it.sign > 0 }) b to ks.min() else if (ks.all { it.sign < 0 }) b to ks.max() else null
    }
    val rational = e.terms.map { it.split().first }.let { ks ->
        if (ks.any { !it.isReal }) Num.ONE
        else Num(Rat.of(ks.fold(java.math.BigInteger.ZERO) { g, k -> g.gcd(k.re.n) }, ks.fold(java.math.BigInteger.ONE) { l, k -> l / l.gcd(k.re.d) * k.re.d }))
    }
    if (shared.isEmpty() && rational.isOne) return e
    val c = prod(shared.map { (b, k) -> pow(b, Num(k)) })
    val inner = sum(e.terms.map { it / c / rational })
    // Kept as a product on purpose: a bare number in front of a sum is multiplied back in.
    return if (shared.isEmpty()) e else c * rational * inner
}

fun simplify(e: Expr): Expr {
    if (e is Num || e is Sym || e == Pi || e == E) return e
    if (e is Mat) return e.map(::simplify)
    val base = e.children(::simplify).let { if (it.nodes().any { n -> n is Fn && (n.f == F.DELTA || n.f == F.DELTA1 || n.f == F.DELTA2) }) sift(it) else it }
    val forms = LinkedHashSet<Expr>()
    forms += base
    fun offer(f: () -> Expr) {
        try { forms += f() } catch (x: OutOfTime) { throw x } catch (_: MathError) { }
    }
    val wide = expand(base)
    forms += wide
    offer { pullCommon(wide) }
    if (!base.isConst()) {
        offer { cancel(base) }
        offer { cancel(wide) }
        offer { pullCommon(expand(cancel(base))) }
    }
    val fns = base.nodes().filterIsInstance<Fn>().map { it.f }.toSet()
    if (F.SIN in fns || F.COS in fns) {
        offer { expand(sinToCos(wide)) }
        offer { expand(cosToSin(wide)) }
        offer { pullCommon(expand(sinToCos(wide))) }
        offer { cancel(sinToCos(base)) }
        offer { cancel(cosToSin(base)) }
        offer { tangents(base) }
        offer { tangents(wide) }
    }
    if (F.SINH in fns || F.COSH in fns) {
        offer { expand(swapSquares(wide, F.COSH, F.SINH)) }
        offer { expand(swapSquares(wide, F.SINH, F.COSH)) }
    }
    if (base.hasImaginary() && !base.isConst()) {
        offer { expand(toTrig(base)) }
        offer { expand(toExponential(wide)) }
        offer { pullCommon(expand(toExponential(wide))) }
    }
    if ((F.RE in fns || F.IM in fns) && F.ARG !in fns) offer { expand(rejoin(wide)) }
    return forms.minBy(::score).also { Budget.check() }
}
