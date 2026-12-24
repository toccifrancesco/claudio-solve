package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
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
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.parts
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

// What transforms, series and differential equations share: a signal cut where it jumps, and each piece as a sum of c·tⁿ·e^{at}.

internal fun num(n: Int) = Num.of(n.toLong())
internal fun factorial(n: Int): Num = (2..n).fold(Num.ONE) { p, k -> p * num(k) }
internal fun binomial(n: Int, k: Int): Num = factorial(n) * (factorial(k) * factorial(n - k)).inverse()
internal fun terms(e: Expr) = (e as? Sum)?.terms ?: listOf(e)
internal fun factorsOf(e: Expr) = (e as? Prod)?.factors ?: listOf(e)
private val DELTAS = setOf(F.DELTA, F.DELTA1, F.DELTA2)
internal fun Expr.isDelta(x: String) = this is Fn && f in DELTAS && has(x)
internal fun Expr.hasDelta(x: String) = nodes().any { it.isDelta(x) }

/** Every letter but [x] taken as a positive number, as the constants of a circuit are: √(a²) is a. */
internal fun Expr.assumePositive(x: String): Expr = symbols().filter { it != x }.fold(this) { e, n -> e.at(n, Sym(n, positive = true)) }
internal fun Expr.forget(): Expr = symbols().fold(this) { e, n -> e.at(n, Sym(n)) }

/** Its value with some numbers in place of the letters, always the same ones for a given [round]; all of them positive. */
internal fun Expr.sample(round: Int = 0, x: String? = null, at: Double = 0.0): Cx =
    numeric(probe(symbols().sorted(), round).let { if (x == null) it else it + (x to Cx(at)) })

internal class Impulse(val at: Expr, val order: Int, val weight: Expr)

/** f(x) from one cut to the next: [values] has one more element than [cuts]. The impulses stand apart. */
internal class Pieces(val cuts: List<Expr>, val values: List<Expr>, val impulses: List<Impulse>) {
    /** All of it for x > [from] only, with whatever happens right at [from] still in. */
    fun after(from: Expr): Pieces {
        val k = cuts.count { (it - from).sample().re <= 1e-12 }
        return Pieces(cuts.drop(k), values.drop(k), impulses.filter { (it.at - from).sample().re >= -1e-12 })
    }
}

/** Cuts a signal at its steps and at the corners of its absolute values. */
internal fun pieces(f: Expr, x: String, window: Pair<Expr, Expr>? = null): Pieces {
    val (spiky, plain) = if (f.hasDelta(x)) terms(expand(f)).partition { it.hasDelta(x) } else emptyList<Expr>() to listOf(f)
    val impulses = spiky.flatMap { impulses(it, x) }
    val e = sum(plain)
    val nodes = e.nodes().filter { it is Fn && it.has(x) && (it.f == F.STEP || it.f == F.ABS && it.arg.isRealExpr()) }.map { it as Fn }.distinct().toList()
    if (nodes.isEmpty()) return Pieces(emptyList(), listOf(e), impulses)
    val cuts = ArrayList<Expr>()
    for (n in nodes) {
        val at = linear(n.arg, x)?.let { (a, b) -> listOf(simplify(-b / a)) } ?: together(n.arg).let { (top, bottom) -> if (bottom.has(x)) top * bottom else n.arg }.let { u -> solveEquation(u, Num.ZERO, x, Trace()) }.let { r ->
            fun turns(e: Expr) = e.nodes().filterIsInstance<Sym>().filter { it.whole }.map { it.name }.distinct().toList()
            if (window != null && r.roots.isNotEmpty() && r.roots.all { turns(it.value).size < 2 }) {
                // |sin(t)| changes for ever, but only so many times in one period.
                val (lo, hi) = window.first.sample().re to window.second.sample().re
                return@let r.roots.flatMap { root -> val k = turns(root.value).firstOrNull(); if (k == null) listOf(root.value) else (-60..60).map { simplify(root.value.at(k, num(it))) } }
                    .filter { it.isRealExpr() && it.sample().re.let { v -> v > lo + 1e-12 && v < hi - 1e-12 } }
            }
            if (r.roots.any { turns(it.value).isNotEmpty() } || r.roots.isEmpty() && r.note?.startsWith("NO SOLUTION") != true) throw MathError("NO FORMULA FOUND")
            r.roots.map { it.value }.filter { it.isRealExpr() }
        }
        at.forEach { p -> if (cuts.none { isZero(it - p) }) cuts += p }
    }
    fun order(round: Int) = cuts.indices.sortedBy { cuts[it].sample(round).re }
    // With letters in them the order of the cuts must not depend on the values.
    if (listOf(1, 2, 4).any { order(it) != order(0) }) throw MathError("WHICH COMES FIRST DEPENDS ON THE LETTERS")
    val sorted = order(0).map { cuts[it] }
    val places = sorted.map { it.sample().re }
    val values = (0..sorted.size).map { k ->
        val inside = if (places.isEmpty()) .37 else if (k == 0) places[0] - 1.0 else if (k == sorted.size) places.last() + 1.0 else (places[k - 1] + places[k]) / 2
        fun flat(a: Expr): Expr {
            if (a is Fn && a in nodes) {
                val u = flat(a.arg)
                val v = a.arg.numeric(probe(sorted.flatMap { it.symbols() }.distinct().sorted(), 0).let { p -> p + a.arg.symbols().filter { it != x && it !in p }.associateWith { Cx(1.0) } } + (x to Cx(inside))).re
                return if (a.f == F.STEP) (if (v > 0) Num.ONE else Num.ZERO) else if (v > 0) u else -u
            }
            return a.children(::flat)
        }
        flat(e)
    }
    return Pieces(sorted, values, impulses)
}

/** g(x)·δ(ax+b) as what it leaves at −b/a. */
private fun impulses(term: Expr, x: String): List<Impulse> {
    val fs = factorsOf(term)
    val d = fs.singleOrNull { it.isDelta(x) } as? Fn ?: throw MathError("δ TIMES δ HAS NO MEANING")
    val g = prod(fs.filter { it !== d })
    if (g.hasDelta(x)) throw MathError("δ INSIDE A FUNCTION HAS NO MEANING")
    val (a, b) = linear(d.arg, x) ?: throw MathError("δ NEEDS A STRAIGHT LINE INSIDE")
    val p = simplify(-b / a)
    if (g.nodes().any { it is Fn && it.f == F.STEP && it.has(x) && isZero(it.arg.at(x, p)) }) throw MathError("δ FALLS RIGHT ON A JUMP")
    val n = d.f.ordinal - F.DELTA.ordinal
    val k = fn(F.ABS, a) * pow(a, num(n))
    // g·δ⁽ⁿ⁾ = Σ (−1)ʲ C(n,j) g⁽ʲ⁾(p) δ⁽ⁿ⁻ʲ⁾
    var dg = g
    return (0..n).map { j ->
        val w = simplify(num(if (j % 2 == 0) 1 else -1) * binomial(n, j) * dg.at(x, p) / k)
        if (j < n) dg = diff(dg, x)
        Impulse(p, n - j, w)
    }.filter { !isZero(it.weight) }
}

/** t²·δ(t−3) is 9·δ(t−3): what multiplies an impulse counts only where it is. */
internal fun sift(e: Expr): Expr {
    val x = e.nodes().firstOrNull { it is Fn && it.f in DELTAS }?.let { d -> d.symbols().let { s -> listOf("x", "t").firstOrNull { it in s } ?: s.firstOrNull { linear((d as Fn).arg, it) != null } } } ?: return e
    val all = terms(expand(e))
    val (spiky, plain) = all.partition { it.hasDelta(x) }
    val found = try { spiky.flatMap { impulses(it, x) } } catch (o: OutOfTime) { throw o } catch (_: MathError) { return e }
    val main = if (plain.size == all.size) e else sum(plain)
    return sum(gather(found).map { spike(it, x) } + main)
}

/** Impulses at the same place added up. */
internal fun gather(all: List<Impulse>): List<Impulse> = all.groupBy { it.order to s(it.at) }.map { (_, l) -> Impulse(l[0].at, l[0].order, simplify(sum(l.map { it.weight }))) }.filter { !isZero(it.weight) }
internal fun spike(i: Impulse, x: String) = i.weight * fn(listOf(F.DELTA, F.DELTA1, F.DELTA2)[i.order], Sym(x) - i.at)

/** The pieces written with steps again: v₀ + Σ u(x−xₖ)(vₖ−vₖ₋₁), or with |x| when both sides mirror each other. */
internal fun rebuild(p: Pieces, x: String, bars: Boolean = true): Expr {
    val v = if (bars) p.values.map { simplify(it) } else p.values
    val X = Sym(x)
    val spikes = gather(p.impulses).map { spike(it, x) }
    val k = p.cuts.indexOfFirst { isZero(it) }
    if (bars && k >= 0 && v[k].has(x) && !isZero(v[k + 1] - v[k]) && sameValue(v[k].at(x, -X), v[k + 1])) {
        val whole = v[k + 1].at(x, fn(F.ABS, X))
        return rebuild(Pieces(p.cuts - p.cuts[k], v.take(k) + whole + v.drop(k + 2), p.impulses), x, false)
    }
    val parts = ArrayList<Expr>(spikes)
    // A window reads better as the difference of two steps than as what is left of three.
    parts += v[0]
    for (j in p.cuts.indices) {
        val jump = simplify(v[j + 1] - v[j])
        if (!isZero(jump)) parts += jump * fn(F.STEP, X - p.cuts[j])
    }
    val steps = sum(parts)
    if (p.cuts.size == 1 && isZero(v[1])) return sum(spikes + v[0] * fn(F.STEP, p.cuts[0] - X))
    return steps
}

/** Pieces that turned out equal on both sides of a cut become one. */
internal fun Pieces.merged(): Pieces {
    val c = ArrayList<Expr>(); val v = arrayListOf(values[0])
    for (k in cuts.indices) if (!isZero(simplify(values[k + 1] - v.last()))) { c += cuts[k]; v += values[k + 1] }
    return Pieces(c, v, impulses)
}

// ---- c·xⁿ·e^{ax} ----

/** One term c·xⁿ·e^{ax}, with a complex [a] for the waves. */
internal class Wave(val c: Expr, val n: Int, val a: Expr)

private fun exponentials(e: Expr, x: String): Expr {
    if (!e.has(x)) return e
    if (e is Fn && linear(e.arg, x) != null) {
        val i = Num.I * e.arg
        when (e.f) {
            F.SIN -> return (pow(E, i) - pow(E, -i)) / (Num.TWO * Num.I)
            F.COS -> return (pow(E, i) + pow(E, -i)) / Num.TWO
            F.SINH -> return (pow(E, e.arg) - pow(E, -e.arg)) / Num.TWO
            F.COSH -> return (pow(E, e.arg) + pow(E, -e.arg)) / Num.TWO
            else -> {}
        }
    }
    return e.children { exponentials(it, x) }
}

/** c·(the rest) of one term, with e^{ax} taken out: (c, a, rest). */
internal class Loose(val c: Expr, val a: Expr, val rest: List<Expr>)
internal fun split(e: Expr, x: String): List<Loose> = terms(expand(exponentials(expand(e), x))).map { t ->
    val c = ArrayList<Expr>(); val rest = ArrayList<Expr>(); var a: Expr = Num.ZERO
    for (f in factorsOf(t)) {
        val line = if (f is Pow && f.exp.has(x) && !f.base.has(x)) linear(f.exp, x) else null
        when {
            !f.has(x) -> c += f
            line != null -> { val l = fn(F.LN, (f as Pow).base); a = a + line.first * l; c += pow(f.base, line.second) }
            else -> rest += f
        }
    }
    Loose(prod(c), expand(a), rest)
}

/** [f] as a sum of c·xⁿ·e^{ax}; null when it isn't one. */
internal fun waves(f: Expr, x: String): List<Wave>? {
    val found = LinkedHashMap<Pair<Int, String>, Wave>()
    for (t in split(f, x)) {
        var n = 0
        for (r in t.rest) n += if (r is Sym) 1 else (r as? Pow)?.takeIf { it.base is Sym }?.exp?.let { (it as? Num)?.takeIf { k -> k.isReal }?.re?.intOrNull() }?.takeIf { it > 0 } ?: return null
        if (n > 40) return null
        val key = n to t.a.key
        found[key] = found[key]?.let { Wave(it.c + t.c, n, it.a) } ?: Wave(t.c, n, t.a)
    }
    return found.values.map { Wave(simplify(it.c), it.n, it.a) }.filter { !isZero(it.c) }
}

/** The real and imaginary part, when there is an imaginary part for sure. */
internal fun whirl(a: Expr): Pair<Expr, Expr>? = if (a.isRealExpr() || !a.hasImaginary()) null else a.parts()?.let { (p, q) -> simplify(p) to simplify(q) }?.takeIf { !isZero(it.second) }

/** Two waves that are each other's conjugates, kept as the one that turns forward: together they are 2·Re of it. */
internal class Turn(val w: Wave, val both: Boolean)
internal fun pairs(ws: List<Wave>): List<Turn> {
    val left = ws.toMutableList()
    val out = ArrayList<Turn>()
    while (left.isNotEmpty()) {
        val w = left.removeAt(0)
        val twin = if (whirl(w.a) == null) null else left.firstOrNull { it.n == w.n && isZero(expand(it.a - fn(F.CONJ, w.a))) && sameValue(it.c, fn(F.CONJ, w.c)) }
        if (twin == null) { out += Turn(w, false); continue }
        left.remove(twin)
        out += Turn(if (whirl(w.a)!!.second.sample().re > 0) w else twin, true)
    }
    return out
}

/** The sum of the waves as one would write it: e^{−t}(2cos(3t)+sin(3t)), with sines and cosines wherever they come in pairs. */
internal fun written(ws: List<Wave>, x: String, rough: Boolean = false): Expr {
    // Decimals are left as they are: "simplifying" them would only pull out odd fractions.
    fun short(e: Expr) = if (rough) e else simplify(e)
    val X = Sym(x)
    // Everything that shares its exponential goes in one bracket.
    val groups = LinkedHashMap<String, Pair<Expr, ArrayList<Expr>>>()
    for (t in pairs(ws)) {
        val w = t.w
        val power = pow(X, num(w.n))
        val turn = if (t.both) whirl(w.a) else null
        if (turn != null) {
            val (p, q) = turn
            val (cr, ci) = w.c.parts()?.let { (a, b) -> short(a) to short(b) } ?: (fn(F.RE, w.c) to fn(F.IM, w.c))
            val wave = Num.TWO * (cr * fn(F.COS, q * X) - ci * fn(F.SIN, q * X))
            groups.getOrPut(p.key) { p to ArrayList() }.second += expand(wave) * power
        } else groups.getOrPut(w.a.key) { w.a to ArrayList() }.second += w.c * power
    }
    return sum(groups.values.map { (a, l) -> short(sum(l)).let { inner -> pow(E, a * X).let { e -> if (e is Num) inner * e else prod(listOf(e, inner)) } } })
}

// ---- fractions ----

internal class PoleAt(val at: Expr, val times: Int, val approx: Boolean)

/** The roots of a polynomial in [x], each with how many times it counts. */
internal fun rootsOf(d: Expr, x: String): List<PoleAt> {
    fun of(q: Expr, m: Int): List<PoleAt> {
        val c = coeffs(q, x) ?: throw MathError("NO FORMULA FOUND")
        return when (c.size) {
            1 -> emptyList()
            2 -> listOf(PoleAt(simplify(-c[0] / c[1]), m, false))
            3 -> if (c.any { it.symbols().isNotEmpty() }) {
                // The formula as everyone knows it: with letters it is the easiest to recognise.
                val disc = simplify(c[1] * c[1] - num(4) * c[0] * c[2])
                val a2 = Num.TWO * c[2]
                if (isZero(disc)) listOf(PoleAt(simplify(-c[1] / a2), 2 * m, false))
                else sqrt((factored(disc) ?: disc).assumePositive(x)).let { r -> listOf(r, -r).map { PoleAt((it - c[1]) / a2, m, false) } }
            } else {
                val half = simplify(c[1] / (Num.TWO * c[2]))
                val disc = simplify(half * half - c[0] / c[2])
                if (isZero(disc)) listOf(PoleAt(simplify(-half), 2 * m, false))
                else sqrt(factored(disc) ?: disc).let { r -> listOf(PoleAt(simplify(r - half), m, false), PoleAt(simplify(-r - half), m, false)) }
            }
            else -> if (c.drop(1).dropLast(1).all(::isZero) && !c.all { it.isConst() }) throw MathError("NO FORMULA FOUND")
                else Dense.roots(q, x).map { PoleAt(it.first, m, it.second) }
        }
    }
    Poly.of(d, x)?.let { p -> return p.factor().second.flatMap { (q, m) -> of(q.expr(Sym(x)), m) } }
    val out = ArrayList<PoleAt>()
    for (f in factorsOf(d)) {
        if (!f.has(x)) continue
        val k = ((f as? Pow)?.exp as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
        if (f is Pow && k != null && k > 0) out += of(f.base, k) else out += of(f, 1)
    }
    // The same root may come from two factors.
    return out.fold(ArrayList()) { l, p -> l.also { val i = l.indexOfFirst { isZero(simplify(it.at - p.at)) }; if (i < 0) l += p else l[i] = PoleAt(p.at, l[i].times + p.times, p.approx) } }
}

/** All the roots of an irreducible polynomial of degree three or more. */
private object Dense {
    fun roots(q: Expr, x: String): List<Pair<Expr, Boolean>> {
        val c = coeffs(q, x)!!
        if (c.any { !it.isConst() }) throw MathError("NO FORMULA FOUND")
        val nice = solveEquation(q, Num.ZERO, x, Trace()).roots
        // Cube roots of complex numbers help nobody: past a short formula, decimals.
        if (nice.size == c.size - 1 && nice.none { it.approx } && nice.all { score(it.value) < 24 }) return nice.map { it.value to false }
        return polyRoots(c.map { it.numeric() / c.last().numeric() }).map { z -> approximate(if (kotlin.math.abs(z.im) < 1e-10 * (1 + z.mod)) Cx(z.re) else z) to true }
    }
}

/** n/d as a quotient and what is left over the same [d], for polynomials in [x]. */
internal fun longDivision(n: Expr, d: Expr, x: String): Pair<List<Expr>, Expr>? {
    val a = coeffs(n, x)?.toMutableList() ?: return null
    val b = coeffs(d, x) ?: return null
    if (a.size < b.size) return emptyList<Expr>() to n
    val q = MutableList<Expr>(a.size - b.size + 1) { Num.ZERO }
    for (i in q.indices.reversed()) {
        val k = simplify(a[i + b.size - 1] / b.last())
        q[i] = k
        b.forEachIndexed { j, c -> a[i + j] = expand(a[i + j] - k * c) }
    }
    return q to fromCoeffs(a.take(b.size - 1).map(::simplify).ifEmpty { listOf(Num.ZERO) }, Sym(x))
}

/** One piece c/(x−p)ᵏ of a fraction. */
internal class Partial(val c: Expr, val at: Expr, val k: Int, val approx: Boolean)

/** n/d in simple fractions over the complex numbers, d of higher degree than n. */
internal fun partials(n: Expr, d: Expr, x: String): List<Partial> {
    val X = Sym(x)
    val poles = rootsOf(d, x)
    val lead = coeffs(d, x)!!.last()
    val rough = poles.any { it.approx }
    val real = !n.hasImaginary() && !d.hasImaginary()
    val out = ArrayList<Partial>()
    for ((i, p) in poles.withIndex()) {
        val twin = if (!real || whirl(p.at) == null) null else poles.withIndex().firstOrNull { (j, q) -> j < i && isZero(expand(q.at - fn(F.CONJ, p.at))) }
        if (twin != null) {
            // Conjugate poles have conjugate coefficients: no need to work them out twice.
            out.filter { it.at === twin.value.at }.forEach { out += Partial(fn(F.CONJ, it.c), p.at, it.k, it.approx) }
            continue
        }
        var g = n / lead * prod(poles.filter { it !== p }.map { pow(X - it.at, num(-it.times)) })
        for (j in 0 until p.times) {
            val v = g.at(x, p.at) / factorial(j)
            val c = if (rough && v.isConst()) approximate(v.numeric()) else simplify(v)
            if (!isZero(c)) out += Partial(c, p.at, p.times - j, rough)
            if (j < p.times - 1) g = simplify(diff(g, x))
        }
    }
    return out
}

/** Constants with nothing exact to show, as decimals: the letters stay letters. For the display only. */
internal fun decimals(e: Expr, digits: Int = 7): Expr {
    fun text(v: Double): Expr {
        val r = java.math.BigDecimal(kotlin.math.abs(v)).round(java.math.MathContext(digits)).toDouble()
        if (r == 1.0 || r == 0.0) return if (v < 0) -Num(Rat.of(r.toLong())) else Num(Rat.of(r.toLong()))
        return Sym(Digits.of(r)).let { if (v < 0) -it else it }
    }
    // Whole numbers in an exponent, a factor of 2: already as short as they get.
    if (e is Num && e.isReal && e.re.isInt && e.re.n.bitLength() < 24) return e
    if (e.isConst()) {
        val z = try { e.numeric() } catch (_: MathError) { return e }
        val size = z.mod
        return if (kotlin.math.abs(z.im) < 1e-11 * size || z.im == 0.0) text(z.re) else if (kotlin.math.abs(z.re) < 1e-11 * size) Num.I * text(z.im) else text(z.re) + Num.I * text(z.im)
    }
    if (e is Pow && e.exp is Num && e.exp.isReal && e.exp.re.isInt) return pow(decimals(e.base, digits), e.exp)
    if (e is Pow && e.base == E) return pow(E, decimals(e.exp, digits))
    if (e is Prod) {
        val (k, rest) = e.factors.partition { it.isConst() }
        // A number in front of a bracket goes in: 4E−14·(9E12·x + …) says nothing.
        val sum = rest.firstOrNull { it is Sum } as? Sum
        if (k.isNotEmpty() && sum != null) return prod(rest.filter { it !== sum }.map { decimals(it, digits) } + decimals(sum(sum.terms.map { prod(k + it) }), digits))
        return if (k.isEmpty()) prod(rest.map { decimals(it, digits) }) else decimals(prod(k), digits) * prod(rest.map { decimals(it, digits) })
    }
    if (e is Sum) {
        // As decimals √2·x + 3x is one number times x.
        val alike = expand(e).let(::terms).groupBy { t -> prod(factorsOf(t).filter { !it.isConst() }).key }
        if (alike.size < e.terms.size) return sum(alike.values.map { l ->
            val rest = prod(factorsOf(l[0]).filter { !it.isConst() })
            val k = try { l.map { t -> prod(factorsOf(t).filter { it.isConst() }).numeric() }.reduce { a, b -> a + b } } catch (_: MathError) { return@map sum(l.map { decimals(it, digits) }) }
            if (k.mod < 1e-13) Num.ZERO else decimals((approximate(k.re) + Num.I * approximate(k.im)) * rest, digits)
        })
    }
    return e.children { decimals(it, digits) }
}
internal val Expr.half get() = this * Num.HALF
internal val TURN get() = Num.TWO * Pi

/** [f] without its impulses, and where those are with their weights; the derivatives of δ can't be drawn. */
internal fun spikes(f: Expr, x: String): Pair<Expr, List<Pair<Expr, Expr>>> {
    val (spiky, plain) = terms(expand(f)).partition { it.hasDelta(x) }
    return sum(plain) to gather(spiky.flatMap { impulses(it, x) }).filter { it.order == 0 }.map { it.at to it.weight }
}
