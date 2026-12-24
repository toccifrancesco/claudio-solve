package dev.claudio.solve.cas

import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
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
import dev.claudio.solve.math.isNonNegative
import dev.claudio.solve.math.isPositive
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/**
 * What a sum or a product comes to. [value] is null when it has none: [end] is then ±1 if it runs to ±∞, and 0 if it
 * never settles or only its convergence is known. [approx] marks a value that is only a number.
 */
class Total(val value: Expr?, val approx: Boolean = false, val end: Int = 0, val note: String? = null, val converges: Boolean = true)

fun sumOf(f: Expr, k: String, lo: Expr, hi: Expr, t: Trace): Total = Adder(f, k, lo, hi, t).sum()
fun productOf(f: Expr, k: String, lo: Expr, hi: Expr, t: Trace): Total = Adder(f, k, lo, hi, t).product()

/** c · R(k) · r^k · Π (αk+β)!^e */
private class Shape(val c: Expr, val rat: Expr, val r: Expr, val facts: List<Triple<Int, Int, Int>>) {
    /** How many more factorial-like factors every step brings: below zero the terms die out faster than any power grows. */
    val net = facts.sumOf { (a, _, e) -> a * e }
}

private class Verdict(val converges: Boolean, val note: String? = null)

private class Adder(private val typed: Expr, private val name: String, private val lo: Expr, private val hi: Expr, private val t: Trace) {
    private val K = Sym("·$name", whole = true)
    private val k = K.name
    private val g: Expr
    /** Something the answer takes for granted. */
    private var note: String? = null

    init {
        if (typed is Mat || lo is Mat || hi is Mat) throw MathError("NEEDS NUMBERS, NOT VECTORS")
        if (lo.has(name) || hi.has(name)) throw MathError("$name IS THE COUNTER: IT CAN'T BE A LIMIT TOO")
        if (isInfinity(lo) != 0) throw MathError("START FROM A WHOLE NUMBER")
        for (e in listOf(lo, hi)) if (isInfinity(e) == 0 && e.isConst() && !(e is Num && e.isReal && e.re.isInt)) throw MathError("COUNT FROM ONE WHOLE NUMBER TO ANOTHER")
        if (isInfinity(hi) < 0) throw MathError("COUNT UPWARDS")
        g = simplify(typed.at(name, K))
    }

    private fun num(n: Int) = Num.of(n.toLong())
    private val from = (lo as? Num)?.re?.intOrNull()
    private val to = (hi as? Num)?.re?.intOrNull()

    /** With k written as the letter that was typed. */
    private fun shown(e: Expr) = s(e.at(k, Sym(name)))
    private fun box(code: String, a: Expr, b: Expr, e: Expr) = "\\$code{$name}{${s(a)}}{${s(b)}}{${shown(e)}}"
    private fun S(e: Expr, a: Expr = lo, b: Expr = hi) = box("S", a, b, e)
    private fun P(e: Expr, a: Expr = lo, b: Expr = hi) = box("P", a, b, e)

    private fun real(e: Expr, v: Double): Double = e.numericOrNaN(mapOf(k to Cx(v)))

    // ---- sums with an end ----

    fun sum(): Total {
        if (isInfinity(hi) != 0) return series()
        if (from != null && to != null) {
            if (to < from) return Total(Num.ZERO, note = "NOTHING TO ADD: IT ENDS BEFORE IT STARTS")
            val n = to.toLong() - from + 1
            if (n <= (if (g.symbols() == listOf(k) || g.isConst()) 400 else 40)) return addUp(from, to)
        }
        closed()?.let { return Total(it, note = note) }
        if (from != null && to != null && g.symbols().all { it == k }) {
            if (to - from.toLong() > 3_000_000) throw MathError("TOO MANY TERMS")
            var s = 0.0
            for (j in from..to) { if (j % 1000 == 0) Budget.check(); s += real(g, j.toDouble()) }
            if (!s.isFinite()) throw MathError("NOT DEFINED FOR EVERY $name")
            t.add("no short formula: added up as decimals", null, "${S(g)}≈${Digits.of(s)}")
            return Total(approximate(s), approx = true)
        }
        throw MathError("NO FORMULA FOUND")
    }

    private fun addUp(a: Int, b: Int): Total {
        val terms = (a..b).map { simplify(g.at(k, num(it))) }
        val r = simplify(sum(terms))
        val some = if (terms.size <= 6) terms.joinToString("+") { s(it).let { x -> if (x.startsWith("−")) "($x)" else x } } else terms.take(3).joinToString("+") { s(it).let { x -> if (x.startsWith("−")) "($x)" else x } } + "+…+" + s(terms.last())
        t.add("add up the terms", null, "${S(g)}=$some", "=${s(r)}")
        return Total(r)
    }

    /** G(b+1) − G(a) for a G whose steps are the terms. */
    private fun closed(): Expr? {
        val n = hi.symbols().fold(hi) { e, x -> e.at(x, Sym(x, whole = true)) }
        logs(n)?.let { return it }
        binomial()?.let { return it }
        val G = t.attempt { steps(g) } ?: return null
        for (skip in 0..2) {
            val a = lo + num(skip)
            val r = try { G.at(k, n + Num.ONE) - G.at(k, a) + sum((0 until skip).map { g.at(k, lo + num(it)) }) } catch (e: OutOfTime) { throw e } catch (_: MathError) { continue }
            val nice = tidy(r)
            // Whatever the road, the formula must give what adding up gives.
            if (!agrees(nice)) return null
            t.add("last step minus first", "\\S{k}{a}{b}{(G(k+1)-G(k))}=G(b+1)-G(a)", "G($name)=${shown(tidy(G))}", "${S(g)}=${s(nice)}")
            return nice
        }
        return null
    }

    private fun unwhole(e: Expr) = (hi.symbols() + lo.symbols()).fold(e) { a, x -> a.at(x, Sym(x)) }

    private fun tidy(e: Expr): Expr {
        val v = simplify(gatherFactorials(unwhole(simplify(e))))
        return climb(byCount(v) ?: factored(v) ?: v)
    }

    /** What is added n times often has n as a factor: (n+1)(2a+nd)/2. */
    private fun byCount(v: Expr): Expr? {
        val x = hi.symbols().singleOrNull() ?: return null
        if (v.symbols().size < 2) return null
        val (n, d) = together(v)
        val count = expand(hi - lo + Num.ONE)
        if (coeffs(n, x) == null || count !is Sum && count !is Sym) return null
        return divideExact(expand(n), count, x)?.let { q -> count * (factored(simplify(q)) ?: simplify(q)) / d }?.takeIf { score(it) <= score(v) + 4 }
    }

    /** 2·2^(n+1) as 2^(n+2), and (1/2)^n as 2^(−n). */
    private fun powers(e: Prod): Expr {
        var c = e.factors.firstOrNull { it is Num } as? Num ?: Num.ONE
        if (!c.isReal) return e
        val rest = e.factors.filter { it !is Num }.map { f ->
            var b = ((f as? Pow)?.base as? Num)?.takeIf { it.isReal && it.re.sign > 0 }?.re ?: return@map f
            var u = f.exp
            if (u.symbols().isEmpty()) return@map f
            if (b.n == java.math.BigInteger.ONE) { b = b.inverse(); u = -u }
            if (!b.isInt) return@map f
            val still = ((expand(u) as? Sum)?.terms ?: emptyList()).filterIsInstance<Num>().firstOrNull { it.isReal && it.re.isInt }?.re?.intOrNull() ?: 0
            if (Math.abs(still) > 60) return@map f
            var k = c.re * b.pow(still)
            var j = 0
            while (k.n.mod(b.n).signum() == 0) { k = k / b; j++ }
            while (k.d.mod(b.n).signum() == 0) { k = k * b; j-- }
            c = Num(k)
            pow(Num(b), expand(u) - Num.of(still.toLong()) + Num.of(j.toLong()))
        }
        return prod(rest + c)
    }

    /** n·n! is easier to read as it is, (n+1)·n! as (n+1)!. */
    private fun climb(e: Expr): Expr {
        val r = e.children(::climb)
        if (r is Prod) for (f in r.factors) if (f is Fn && f.f == F.FACT) {
            val next = expand(f.arg + Num.ONE)
            if (r.factors.any { it == next }) return climb(prod(r.factors.filter { it != next && it !== f } + fn(F.FACT, next)))
        } else if (f is Pow && f.exp == Num.MINUS && f.base is Fn && f.base.f == F.FACT) {
            // (n+2)/(n+2)! = 1/(n+1)!
            val top = f.base.arg
            if (r.factors.any { it == top }) return climb(prod(r.factors.filter { it != top && it !== f } + pow(fn(F.FACT, expand(top - Num.ONE)), Num.MINUS)))
        }
        return if (r is Prod) powers(r) else if (r is Pow && r.base is Num) powers(Prod(listOf(r))) else r
    }

    /** Checks a closed form against plain addition at a few ends. */
    private fun agrees(r: Expr, product: Boolean = false): Boolean {
        val letters = (g.symbols() - k + hi.symbols() + lo.symbols()).distinct()
        val ends = hi.symbols()
        for (turn in 0..2) {
            val start = lo.symbols().associateWith { Cx(1.0 + turn) }
            val values = probe(letters, turn) + ends.mapIndexed { i, x -> x to Cx(3.0 + 2 * turn + i) } + start
            val a = try { lo.numeric(values).re } catch (_: MathError) { return false }
            val b = try { hi.numeric(values).re } catch (_: MathError) { return false }
            if (b < a || b - a > 5000 || Math.abs(b - Math.rint(b)) > 1e-9) continue
            try {
                var s = if (product) Cx.ONE else Cx.ZERO
                for (j in Math.rint(a).toInt()..Math.rint(b).toInt()) g.numeric(values + (k to Cx(j.toDouble()))).let { s = if (product) s * it else s + it }
                if ((r.numeric(values) - s).mod > 1e-7 * (1 + s.mod)) return false
            } catch (e: OutOfTime) { throw e } catch (_: MathError) { return false }
        }
        return true
    }

    /** Σ n!/(k!(n−k)!)·r^k from 0 to n. */
    private fun binomial(): Expr? {
        if (from != 0 || hi.isConst()) return null
        val n = fn(F.FACT, hi)
        val down = listOf(pow(fn(F.FACT, K), Num.MINUS), pow(fn(F.FACT, hi - K), Num.MINUS))
        val fs = (g as? Prod)?.factors ?: return null
        if (down.any { it !in fs } || n !in fs) return null
        val h = shape(prod(fs - down.toSet() - n)) ?: return null
        if (h.facts.isNotEmpty() || h.rat.has(k)) return null
        return (h.c * h.rat * pow(simplify(Num.ONE + h.r), hi)).takeIf { agrees(it) }?.also {
            t.add("binomial theorem", "(a+b)^{n}=\\S{k}{0}{n}{\\f{n!}{k!(n-k)!}a^{n-k}b^{k}}", "${S(g)}=${s(it)}")
        }
    }

    /** Σ ln(a) = ln(Π a). */
    private fun logs(n: Expr): Expr? {
        val l = g as? Fn ?: return null
        if (l.f != F.LN) return null
        return t.attempt {
            t.add("a sum of logarithms is the logarithm of a product", "\\S{k}{a}{b}{ln(f)}=ln(\\P{k}{a}{b}{f})", "${S(g)}=ln(${P(l.arg)})")
            val p = Adder(l.arg.at(k, Sym(name)), name, lo, hi, t).closedProduct() ?: return@attempt null
            simplify(fn(F.LN, p)).takeIf { agrees(it) }
        }
    }

    // ---- G(k+1) − G(k) = g(k) ----

    private fun steps(e: Expr): Expr? {
        if (!e.has(k)) return e * K
        val h = shape(e)
        if (h != null && h.facts.isEmpty()) coeffs(h.rat, k)?.let { p ->
            val one = isZero(h.r - Num.ONE)
            val power = h.r.isConst() && p.size == 1
            if (one) t.add("sum of powers", "\\S{k}{1}{n}{k}=\\f{n(n+1)}{2},  \\S{k}{1}{n}{k^{2}}=\\f{n(n+1)(2n+1)}{6}", "")
            else t.add("geometric sum", if (p.size == 1) "\\S{k}{0}{n}{r^{k}}=\\f{1-r^{n+1}}{1-r}" else "\\S{k}{0}{n}{k r^{k}}=\\f{r-(n+1)r^{n+1}+n r^{n+2}}{(1-r)^{2}}", "r=${s(h.r)}")
            if (!power && h.r.symbols().isNotEmpty()) note = "FOR ${flat(h.r)} ≠ 1"
            return h.c * geometric(p, h.r)
        }
        waves(e)?.let { return it }
        if (h != null) gosper(h)?.let { t.add("it telescopes: each term is a difference", null, "${shown(e)}=G($name+1)-G($name)"); return it }
        val wide = expand(e)
        if (wide is Sum) {
            // √(k+1) − √k: one term is another, one step later.
            for (p in wide.terms) for (q in wide.terms) if (p !== q && p.has(k) && isZero(p + q.at(k, K + Num.ONE))) {
                t.add("it telescopes: each term is a difference", null, "${shown(p + q)}=G($name+1)-G($name)")
                return -q + (steps(sum(wide.terms.filter { it !== p && it !== q })) ?: return null)
            }
            t.add("split the sum", "\\S{k}{a}{b}{(f+g)}=\\S{k}{a}{b}{f}+\\S{k}{a}{b}{g}", "")
            return sum(wide.terms.map { steps(it) ?: return null })
        }
        return null
    }

    /** q(k)·r^k with r·q(k+1) − q(k) = p(k), power by power from the top. */
    private fun geometric(p: List<Expr>, r: Expr): Expr {
        val m = p.size - 1
        fun binomial(n: Int, j: Int) = (1..j).fold(Rat.ONE) { a, i -> a * Rat.of((n - j + i).toLong(), i.toLong()) }
        if (isZero(r - Num.ONE)) {
            val q = MutableList<Expr>(m + 2) { Num.ZERO }
            for (j in m downTo 0) q[j + 1] = simplify((p[j] - sum((j + 2..m + 1).map { q[it] * Num(binomial(it, j)) })) / num(j + 1))
            return fromCoeffs(q, K)
        }
        val q = MutableList<Expr>(m + 1) { Num.ZERO }
        for (j in m downTo 0) q[j] = simplify((p[j] - r * sum((j + 1..m).map { q[it] * Num(binomial(it, j)) })) / (r - Num.ONE))
        return fromCoeffs(q, K) * pow(r, K)
    }

    /** Σ sin(αk+β): multiplied by 2sin(α/2) it telescopes. */
    private fun waves(e: Expr): Expr? {
        val (moving, still) = ((e as? Prod)?.factors ?: listOf(e)).partition { it.has(k) }
        val w = moving.singleOrNull() as? Fn ?: return null
        if (w.f != F.SIN && w.f != F.COS) return null
        val (a, b) = linear(w.arg, k) ?: return null
        val half = a / Num.TWO
        val d = simplify(Num.TWO * fn(F.SIN, half))
        if (isZero(d)) return null
        t.add("multiply by 2sin(α/2): it telescopes", "\\S{k}{a}{b}{sin(αk)}=\\f{cos(α(a-\\f{1}{2}))-cos(α(b+\\f{1}{2}))}{2sin(\\f{α}{2})}", "")
        if (a.symbols().isNotEmpty()) note = "FOR ${flat(a)} NOT A MULTIPLE OF 2π"
        val u = expand(a * K + b - half)
        return prod(still) * (if (w.f == F.SIN) -fn(F.COS, u) else fn(F.SIN, u)) / d
    }

    fun shape(e: Expr): Shape? {
        var c: Expr = Num.ONE
        var rat: Expr = Num.ONE
        var r: Expr = Num.ONE
        val facts = ArrayList<Triple<Int, Int, Int>>()
        fun whole(x: Expr) = (x as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
        for (f in (e as? Prod)?.factors ?: listOf(e)) {
            val (b, p) = if (f is Pow) f.base to f.exp else f to Num.ONE
            when {
                !f.has(k) -> c = c * f
                !b.has(k) -> linear(p, k)?.let { (x, y) -> r = r * pow(b, x); c = c * pow(b, y) } ?: return null
                b is Fn && b.f == F.FACT -> {
                    val (x, y) = linear(b.arg, k) ?: return null
                    facts += Triple(whole(x) ?: return null, whole(y) ?: return null, whole(p) ?: return null)
                }
                else -> { val (n, d) = together(f); if (coeffs(n, k) == null || coeffs(d, k) == null) return null; rat = rat * f }
            }
        }
        return Shape(c, rat, simplify(r), facts)
    }

    private fun Poly.shift(by: Int): Poly = c.foldRight(Poly(emptyList())) { a, acc -> acc * Poly(listOf(Rat.of(by.toLong()), Rat.ONE)) + Poly(listOf(a)) }

    /** Gosper's algorithm: finds G as a multiple of the term itself, whenever there is one. */
    private fun gosper(h: Shape): Expr? {
        val r = (h.r as? Num)?.takeIf { it.isReal && !it.isZero }?.re ?: return null
        val (n, d) = together(h.rat)
        val N = Poly.of(n, k) ?: return null
        val D = Poly.of(d, k) ?: return null
        // term(k+1)/term(k) = a/b · c(k+1)/c(k)
        var a = N.shift(1) * D
        var b = N * D.shift(1)
        a = a.scale(r)
        for ((x, y, e) in h.facts) {
            val step = (if (x > 0) 1..x else (x + 1)..0).fold(Poly.ONE) { p, i -> p * Poly(listOf(Rat.of(y.toLong() + i), Rat.of(x.toLong()))) }.pow(Math.abs(e))
            if ((x > 0) == (e > 0)) a *= step else b *= step
        }
        a.gcd(b).let { if (it.degree > 0) { a = a.divide(it).first; b = b.divide(it).first } }
        var c = Poly.ONE
        for (j in 0..40) {
            val q = a.gcd(b.shift(j))
            if (q.degree < 1) continue
            a = a.divide(q).first
            b = b.divide(q.shift(-j)).first
            for (i in 1..j) c *= q.shift(-i)
        }
        val before = b.shift(-1)
        val top = maxOf(a.degree, before.degree)
        val bound = if (a.degree != before.degree || a.lead != before.lead) c.degree - top
        else maxOf(c.degree - top + 1, ((before[top - 1] - a[top - 1]) / a.lead).let { if (top > 0 && it.isInt) it.intOrNull() ?: -1 else -1 })
        if (bound < 0 || bound > 24) return null
        // a(k)·x(k+1) − b(k−1)·x(k) = c(k), one unknown per power.
        val columns = (0..bound).map { i -> Poly(List(i) { Rat.ZERO } + Rat.ONE).let { a * it.shift(1) - before * it } }
        val x = solveRational(columns, c) ?: return null
        val R = before * Poly(x) * N
        val Q = c * D
        val common = R.gcd(Q)
        val fraction = R.divide(common).first.expr(K) / Q.divide(common).first.expr(K)
        val rest = h.facts.map { (p, q, e) -> pow(fn(F.FACT, num(p) * K + num(q)), num(e)) }
        return prod(rest + h.c + fraction + pow(h.r, K))
    }

    private fun solveRational(columns: List<Poly>, right: Poly): List<Rat>? {
        val n = columns.size
        val rows = (0..maxOf(right.degree, columns.maxOf { it.degree })).map { p -> (columns.map { it[p] } + right[p]).toMutableList() }.toMutableList()
        var at = 0
        val pivot = IntArray(n) { -1 }
        for (c in 0 until n) {
            // A column of its own zeros is free: 0 will do.
            val p = (at until rows.size).firstOrNull { !rows[it][c].isZero } ?: continue
            rows[at] = rows[p].also { rows[p] = rows[at] }
            pivot[c] = at
            val lead = rows[at][c]
            for (j in c..n) rows[at][j] = rows[at][j] / lead
            for (i in rows.indices) if (i != at && !rows[i][c].isZero) { val f = rows[i][c]; for (j in c..n) rows[i][j] = rows[i][j] - f * rows[at][j] }
            at++
        }
        if (rows.drop(at).any { !it[n].isZero }) return null
        return pivot.map { if (it < 0) Rat.ZERO else rows[it][n] }
    }

    // ---- endless sums ----

    private fun series(): Total {
        val a = from ?: throw MathError("START FROM A WHOLE NUMBER")
        if (!g.has(k)) return if (isZero(g)) Total(Num.ZERO) else diverges("the terms don't go to zero", g)
        for (j in a..a + 60) try { if (g.at(k, num(j)).let { it.isConst() && !it.numeric0().mod.isFinite() }) throw MathError("") } catch (e: OutOfTime) { throw e } catch (_: MathError) { throw MathError("NOT DEFINED FOR $name = $j") }
        val mark = t.steps.size
        val verdict = judge(g)
        if (!verdict.converges) return Total(null, end = grows(), note = null, converges = false)
        val tests = t.steps.size
        val known = g.symbols().all { it == k }
        val number = if (known) number(a) else null
        for (way in listOf(::finiteSteps, ::exponential, ::logarithmic, ::rational, ::fourier, ::termByTerm)) {
            val r = t.attempt { try { way(g, a) } catch (e: OutOfTime) { throw e } catch (_: MathError) { null } } ?: continue
            val nice = tidy(r)
            val right = if (number != null) runCatching { (nice.numeric0() - Cx(number)).mod <= 1e-7 * (1 + Math.abs(number)) }.getOrDefault(false) else if (known) true else tested(nice, a)
            if (!right) { while (t.steps.size > tests) t.steps.removeAt(t.steps.lastIndex); continue }
            t.add("altogether", null, "${S(g)}=${s(nice)}")
            return Total(nice, note = listOfNotNull(verdict.note, note.takeIf { verdict.note == null }).firstOrNull())
        }
        if (number == null) {
            if (known) return Total(null, note = "CONVERGES, BUT TOO SLOWLY FOR A VALUE")
            while (t.steps.size > mark) t.steps.removeAt(t.steps.lastIndex)
            throw MathError("NO FORMULA FOUND")
        }
        t.add("no short formula: worked out numerically", null, "${S(g)}≈${Digits.of(number)}")
        return Total(approximate(number), approx = true)
    }

    private fun diverges(why: String, limit: Expr): Total {
        t.add(why, "\\L{k}{∞}{a_{k}}≠0  →  \\S{k}{1}{∞}{a_{k}}\" diverges\"", "\\L{$name}{∞}{${shown(limit)}}≠0")
        return Total(null, end = grows(), converges = false)
    }

    /** Which way a divergent sum goes, when its terms keep one sign. */
    private fun grows(): Int {
        if (g.symbols().any { it != k }) return 0
        val v = listOf(40, 41, 90, 91, 400, 401, 9000, 9001).map { real(g, it.toDouble()) }.filter { !it.isNaN() }
        return if (v.isNotEmpty() && v.all { it > 0 }) 1 else if (v.isNotEmpty() && v.all { it < 0 }) -1 else 0
    }

    /** With letters: compared with adding terms up, at values small enough to be in range. */
    private fun tested(r: Expr, a: Int): Boolean {
        val letters = g.symbols() - k
        for (turn in 0..1) {
            val values = probe(letters, turn).mapValues { it.value * Cx(.31) }
            try {
                var s = Cx.ZERO
                var small = 0
                var j = a
                while (small < 6 && j < a + 20_000) { val v = g.numeric(values + (k to Cx(j.toDouble()))); s += v; if (v.mod < 1e-15 * (1 + s.mod)) small++ else small = 0; j++ }
                // Slow ones are cut short: what is missing is about the size of the last terms added.
                val slack = if (small >= 6) 1e-8 else 2e-3
                if ((r.numeric(values) - s).mod > slack * (1 + s.mod)) return false
            } catch (e: OutOfTime) { throw e } catch (_: MathError) { return false }
        }
        return true
    }

    // ---- does it converge? ----

    private fun without(e: Expr): Pair<Expr, Boolean> {
        val turn = pow(Num.MINUS, K)
        val fs = (e as? Prod)?.factors ?: listOf(e)
        if (fs.any { it == turn }) return prod(fs.filter { it != turn }) to true
        return e to false
    }

    private fun judge(e: Expr): Verdict {
        val h = shape(e)
        if (h != null) {
            val size = simplify(prod(listOf(fn(F.ABS, h.r)) + h.facts.map { (a, _, p) -> pow(num(Math.abs(a)), num(a * p)) }))
            val formula = "\\L{k}{∞}{\\a{\\f{a_{k+1}}{a_{k}}}}<1  →\" converges\""
            val ratio = "\\L{$name}{∞}{\\a{\\f{a_{$name+1}}{a_{$name}}}}="
            if (h.net != 0) {
                t.add("ratio test", formula, ratio + if (h.net < 0) "0" else "∞")
                return Verdict(h.net < 0)
            }
            if (size.symbols().isNotEmpty()) {
                t.add("ratio test", formula, "$ratio${s(size)}", "${s(size)}<1")
                return Verdict(true, "FOR ${range(size)}")
            }
            val L = size.numeric0().re
            if (Math.abs(L - 1) > 1e-12) { t.add("ratio test", formula, "$ratio${s(size)}"); return Verdict(L < 1) }
        }
        if (e.symbols().any { it != k }) return judgeLetters(h)
        val (a, turning) = without(e)
        val swing = a.nodes().filterIsInstance<Fn>().filter { (it.f == F.SIN || it.f == F.COS) && it.has(k) && towards(it.arg, k) is End.Infinite }.toList()
        if (swing.isNotEmpty()) return judgeWaves(a, swing)
        val limit = towards(a, k)
        if (limit is End.Infinite || limit is End.At && !isZero(limit.value)) {
            t.add("the terms don't go to zero", "\\S{k}{1}{∞}{a_{k}}\" converges only if \"a_{k}→0", "\\L{$name}{∞}{${if (turning) "\\a{${shown(e)}}" else shown(e)}}=${s(limit)}")
            return Verdict(false)
        }
        if (limit == null) throw MathError("CAN'T TELL IF IT CONVERGES")
        val size = fn(F.ABS, a)
        val p = (towards(-fn(F.LN, size) / fn(F.LN, K), k) ?: throw MathError("CAN'T TELL IF IT CONVERGES")).let { if (it is End.Infinite) Double.POSITIVE_INFINITY * it.sign else (it as End.At).value.numeric0().re }
        val compare = "\\S{k}{1}{∞}{\\f{1}{k^{p}}}\" converges for \"p>1"
        fun like(p: Double) = if (p.isInfinite()) "" else "\\a{a_{$name}}≈\\f{c}{$name^{${Digits.of(p)}}}"
        if (p > 1 + 1e-9) { t.add("compare with a power of `$name`", compare, like(p)); return Verdict(true) }
        if (turning) {
            t.add("alternating, and the terms shrink to zero: Leibniz", "\\S{k}{1}{∞}{(-1)^{k}a_{k}}\" converges if \"a_{k}↓0", "\\L{$name}{∞}{${shown(a)}}=0")
            return Verdict(true)
        }
        if (p < 1 - 1e-9) { t.add("compare with a power of `$name`", compare, like(p)); return Verdict(false) }
        // Right on the edge: 1/k diverges, 1/(k·ln²k) does not.
        val rest = towards(size * K, k)
        if (rest is End.Infinite || rest is End.At && !isZero(rest.value)) { t.add("compare with the harmonic series", "\\S{k}{1}{∞}{\\f{1}{k}}=∞", "\\L{$name}{∞}{$name \\a{a_{$name}}}=${s(rest)}"); return Verdict(false) }
        val q = (towards(-fn(F.LN, size * K) / fn(F.LN, fn(F.LN, K)), k) as? End.At)?.value?.numeric0()?.re ?: if (rest is End.At) Double.POSITIVE_INFINITY else throw MathError("CAN'T TELL IF IT CONVERGES")
        val edge = q in 1 - 1e-9..1 + 1e-9
        if (edge && (towards(size * K * fn(F.LN, K), k) as? End.At)?.let { !isZero(it.value) } != true) throw MathError("CAN'T TELL IF IT CONVERGES")
        t.add("integral test", "\\I{2}{∞}{\\f{1}{x ln^{q}(x)}}{x}\" converges for \"q>1", if (q.isInfinite()) "" else "q=${Digits.of(q)}")
        return Verdict(q > 1 + 1e-9)
    }

    /** Letters outside a power of k: only what holds for all of them can be said. */
    private fun judgeLetters(h: Shape?): Verdict {
        if (h == null) {
            val fs = (g as? Prod)?.factors ?: listOf(g)
            val waves = fs.filter { it is Fn && (it.f == F.SIN || it.f == F.COS) && it.has(k) }
            val rest = shape(prod(fs - waves.toSet()))
            if (waves.size == 1 && rest != null && rest.facts.isEmpty() && (isZero(rest.r - Num.ONE) || isZero(rest.r + Num.ONE))) {
                val (n, d) = together(rest.rat)
                val gap = coeffs(d, k)!!.size - coeffs(n, k)!!.size
                if (gap > 1) t.add("sine and cosine stay between −1 and 1: compare with a power of `$name`", "\\S{k}{1}{∞}{\\f{1}{k^{p}}}\" converges for \"p>1", "p=$gap")
                else if (gap == 1) t.add("the waves cancel out and the rest shrinks to zero: Dirichlet", null, "\\L{$name}{∞}{${shown(rest.rat)}}=0")
                return Verdict(gap > 0)
            }
            val (moving, _) = ((g as? Prod)?.factors ?: listOf(g)).partition { it.has(k) }
            val e = prod(moving)
            if (e != g && e.symbols() == listOf(k)) return judge(e)
            throw MathError("DEPENDS ON THE LETTERS")
        }
        val (n, d) = together(h.rat)
        val gap = coeffs(d, k)!!.size - coeffs(n, k)!!.size
        val turning = isZero(h.r + Num.ONE)
        t.add("compare with a power of `$name`", "\\S{k}{1}{∞}{\\f{1}{k^{p}}}\" converges for \"p>1", "p=$gap")
        return Verdict(gap > 1 || gap == 1 && turning)
    }

    private fun judgeWaves(a: Expr, swing: List<Fn>): Verdict {
        val (w, rest) = ((a as? Prod)?.factors ?: listOf(a)).partition { f -> swing.any { it in f.nodes() } }
        val h = fn(F.ABS, prod(rest))
        val bounded = w.all { it is Fn || it is Pow && it.base is Fn && it.exp is Num && it.exp.isReal && it.exp.re.sign > 0 }
        if (bounded) {
            val p = when (val l = if (h.isConst()) End.At(Num.ZERO) else towards(-fn(F.LN, h) / fn(F.LN, K), k)) { is End.At -> l.value.numeric0().re; is End.Infinite -> 1e9 * l.sign; else -> throw MathError("CAN'T TELL IF IT CONVERGES") }
            if (p > 1 + 1e-9) { t.add("sine and cosine stay between −1 and 1: compare with a power of `$name`", "\\S{k}{1}{∞}{\\f{1}{k^{p}}}\" converges for \"p>1", if (p > 1e8) "" else "p=${Digits.of(p)}"); return Verdict(true) }
            if (p <= 1e-9 && (towards(h, k) as? End.At)?.let { isZero(it.value) } != true) { t.add("the terms don't go to zero", null, shown(a)); return Verdict(false) }
            val only = w.singleOrNull() as? Fn
            val turn = only?.let { linear(it.arg, k)?.first }
            if (turn != null && !isZero(fn(F.SIN, turn / Num.TWO)) && (towards(h, k) as? End.At)?.let { isZero(it.value) } == true) {
                t.add("the waves cancel out and the rest shrinks to zero: Dirichlet", null, "\\L{$name}{∞}{${shown(prod(rest))}}=0")
                return Verdict(true)
            }
        }
        throw MathError("CAN'T TELL IF IT CONVERGES")
    }

    /** "|x| < 2" out of |x|/2 < 1. */
    private fun range(size: Expr): String {
        val (c, m) = size.let { e -> (((e as? Prod)?.factors ?: listOf(e)).partition { it.symbols().isEmpty() }).let { (a, b) -> prod(a) to prod(b) } }
        val r = simplify(Num.ONE / c)
        if (m is Pow && m.exp is Num && m.exp.isReal && m.exp.re.sign > 0) return "${flat(m.base).let { if (m.base is Fn) it else "|$it|" }} < ${flat(simplify(pow(r, Num.ONE / m.exp)))}"
        if (m is Pow && m.exp == Num.MINUS) return "${flat(m.base)} > ${flat(simplify(c))}"
        return "${flat(m)} < ${flat(r)}"
    }

    // ---- exact values ----

    /** The partial sums have a formula: take it to infinity. */
    private fun finiteSteps(e: Expr, a: Int): Expr? {
        val G = steps(e) ?: return null
        val h = shape(e)
        // r^k dies out where the series converges, whatever the letters.
        val end = if (h != null && h.r.symbols().isNotEmpty() && h.facts.isEmpty()) Num.ZERO else (towards(G, k) as? End.At)?.value ?: return null
        for (skip in 0..2) {
            val first = try { G.at(k, num(a + skip)) } catch (x: OutOfTime) { throw x } catch (_: MathError) { continue }
            val r = end - first + sum((0 until skip).map { e.at(k, num(a + it)) })
            t.add("the partial sums have a formula: let them run to infinity", null, "G($name)=${shown(tidy(G))}", "\\L{$name}{∞}{G($name)}-G($a)=${s(simplify(end))}-(${s(simplify(first))})")
            return r
        }
        return null
    }

    private fun factorial(n: Int) = (2..n).fold(Rat.ONE) { p, i -> p * Rat.of(i.toLong()) }

    /** p(j) in terms of j, j(j−1), j(j−1)(j−2)…: those turn into powers of x in front of e^x. */
    private fun falling(p: List<Expr>): List<Expr> {
        var rest = p
        val out = ArrayList<Expr>()
        var i = 0L
        while (rest.isNotEmpty()) {
            // Divide by (j − i): the remainder is the coefficient.
            val q = MutableList<Expr>(rest.size) { Num.ZERO }
            var carry: Expr = Num.ZERO
            for (d in rest.indices.reversed()) { q[d] = carry; carry = simplify(rest[d] + carry * Num.of(i)) }
            out += carry
            rest = q.dropLast(1)
            i++
        }
        return out
    }

    /** Σ p(k)·y^k/(αk+β)! for α = 1, 2: exponentials, sines and cosines. */
    private fun exponential(e: Expr, a: Int): Expr? {
        val h = shape(e) ?: return null
        val (α, β, power) = h.facts.singleOrNull() ?: return null
        if (power != -1 || α !in 1..2) return null
        val p = coeffs(h.rat, k) ?: return null
        val first = α * a + β
        if (first < 0) return null
        val j = Sym("·j")
        val c = falling(coeffs(fromCoeffs(p, (j - num(β)) / num(α)), j.name) ?: return null)
        val y = h.r
        val value: Expr
        val z: Expr
        if (α == 1) {
            z = y
            value = sum(c.mapIndexed { i, q -> q * pow(z, num(i)) }) * pow(E, z)
            t.add("known series", "\\S{k}{0}{∞}{\\f{x^{k}}{k!}}=e^{x}", "x=${s(z)}")
        } else {
            val down = y.isConst() && !y.isPositive() || (-y).isNonNegative()
            z = cleanRoot(if (down) -y else y)
            val (even, odd) = if (down) fn(F.COS, z) to fn(F.SIN, z) else fn(F.COSH, z) to fn(F.SINH, z)
            // z may stand for iz: i^i·cosh(iz) and i^i·sinh(iz) come out real once i^β is taken away.
            value = sum(c.mapIndexed { i, q ->
                val same = (i + β).mod(2) == 0
                val turns = i + (if (same) 0 else 1) - β.mod(2)
                q * pow(z, num(i)) * (if (same) even else odd) * (if (down) pow(Num.MINUS, num(turns / 2)) else Num.ONE)
            })
            t.add("known series", if (β.mod(2) == 0) (if (down) "\\S{k}{0}{∞}{\\f{(-1)^{k}x^{2k}}{(2k)!}}=cos(x)" else "\\S{k}{0}{∞}{\\f{x^{2k}}{(2k)!}}=cosh(x)")
                else if (down) "\\S{k}{0}{∞}{\\f{(-1)^{k}x^{2k+1}}{(2k+1)!}}=sin(x)" else "\\S{k}{0}{∞}{\\f{x^{2k+1}}{(2k+1)!}}=sinh(x)", "x=${s(z)}")
        }
        // The series starts at (αa+β)!: give back what comes before.
        val sign = if (α == 2 && (-y).let { it.isPositive() || it.isNonNegative() }) Num.MINUS else Num.ONE
        val before = (0 until first).filter { (it - β).mod(α) == 0 }.map { m ->
            val at = num(m)
            fromCoeffs(coeffs(fromCoeffs(p, (j - num(β)) / num(α)), j.name)!!, at) * pow(z, at) * Num(factorial(m).inverse()) * (if (α == 2) pow(sign, num(Math.floorDiv(m - β, 2) + Math.floorDiv(β, 2))) else Num.ONE)
        }
        val shift = if (α == 2 && sign == Num.MINUS) pow(Num.MINUS, num(Math.floorDiv(β, 2))) else Num.ONE
        return h.c * shift * (value - sum(before)) * pow(z, num(-β))
    }

    /** Σ r^k/(k+a): logarithms, atan, atanh. */
    private fun logarithmic(e: Expr, a: Int): Expr? {
        val h = shape(e) ?: return null
        if (h.facts.isNotEmpty() || isZero(h.r - Num.ONE) || isZero(h.r + Num.ONE)) return null
        val (n, d) = together(h.rat)
        val N = Poly.of(n, k) ?: return null
        val D = Poly.of(d, k) ?: return null
        if (D.degree < 1) return null
        val r = h.r
        val (whole, rest) = N.divide(D)
        val parts = ArrayList<Expr>()
        if (!whole.isZero) parts += -(geometric(whole.c.map { Num(it) }, r).at(k, num(a)))
        val (_, fs) = D.factor()
        for ((f, m) in fs) {
            if (f.degree != 1 || m != 1) return null
            val root = -f[0]
            val c = rest.at(root) / D.derivative().at(root)
            val start = Rat.of(a.toLong()) - root
            if (start.sign <= 0) return null
            val back = pow(r, Num(root))
            if (start.isInt) {
                parts += Num(c) * back * (-fn(F.LN, Num.ONE - r) - sum((1 until start.intOrNull()!!).map { pow(r, num(it)) / num(it) }))
                t.add("known series", "\\S{k}{1}{∞}{\\f{x^{k}}{k}}=-ln(1-x)", "x=${s(r)}")
            } else {
                if (!(start * Rat.of(2)).isInt) return null
                // 1/(k+a) = 2/(2j+1) with j = k + a − 1/2.
                val from = (start - Rat.HALF).intOrNull()!!
                val down = r.isConst() && !r.isPositive() || (-r).isNonNegative()
                val q = cleanRoot(if (down) -r else r)
                val all = fn(if (down) F.ATAN else F.ATANH, q) / q
                t.add("known series", if (down) "\\S{k}{0}{∞}{\\f{(-1)^{k}x^{2k+1}}{2k+1}}=atan(x)" else "\\S{k}{0}{∞}{\\f{x^{2k+1}}{2k+1}}=atanh(x)", "x=${s(q)}")
                val shift = (root + Rat.HALF).intOrNull()!!
                parts += Num(c) * Num.TWO * pow(r, num(shift)) * (all - sum((0 until from).map { pow(r, num(it)) / num(2 * it + 1) }))
            }
        }
        return h.c * sum(parts)
    }

    /** Σ sin(αk)/k^m and Σ cos(αk)/k^m: the Fourier series of ramps and parabolas. */
    private fun fourier(e: Expr, a: Int): Expr? {
        val turn = pow(Num.MINUS, K)
        val fs = ((e as? Prod)?.factors ?: listOf(e))
        val w = fs.singleOrNull { it is Fn && (it.f == F.SIN || it.f == F.COS) && it.has(k) } as? Fn ?: return null
        val (α0, β) = linear(w.arg, k) ?: return null
        if (!isZero(β)) return null
        val h = shape(prod(fs.filter { it !== w && it != turn })) ?: return null
        if (h.facts.isNotEmpty() || !isZero(h.r - Num.ONE)) return null
        val (m, front) = (1..4).firstNotNullOfOrNull { m -> simplify(h.rat * pow(K, num(m))).takeIf { !it.has(k) }?.let { q -> m to q } } ?: return null
        if ((m % 2 == 1) != (w.f == F.SIN) && !(m == 1 && w.f == F.COS)) return null
        var x = if (fs.any { it == turn }) α0 + Pi else α0
        if (x.isConst()) {
            // Everything repeats every 2π, the formula only holds on the first turn.
            val turns = Math.floor(x.numeric0().re / (2 * Math.PI)).toLong()
            x = expand(x - Num.of(2 * turns) * Pi)
            if (isZero(x)) return null
        } else {
            if (α0 !is Sym) return null
            note = if (x == α0) "FOR 0 < ${flat(α0)} < 2π" else "FOR −π < ${flat(α0)} < π"
        }
        val p = Pi
        val value = when {
            m == 1 && w.f == F.SIN -> (p - x) / Num.TWO
            m == 1 -> -fn(F.LN, Num.TWO * fn(F.SIN, x / Num.TWO))
            m == 2 -> p * p / num(6) - p * x / Num.TWO + x * x / num(4)
            m == 3 -> p * p * x / num(6) - p * x * x / num(4) + pow(x, num(3)) / num(12)
            else -> pow(p, num(4)) / num(90) - p * p * x * x / num(12) + p * pow(x, num(3)) / num(12) - pow(x, num(4)) / num(48)
        }
        t.add("a known Fourier series", when (m) {
            1 -> if (w.f == F.SIN) "\\S{k}{1}{∞}{\\f{sin(kx)}{k}}=\\f{π-x}{2}" else "\\S{k}{1}{∞}{\\f{cos(kx)}{k}}=-ln(2sin(\\f{x}{2}))"
            2 -> "\\S{k}{1}{∞}{\\f{cos(kx)}{k^{2}}}=\\f{π^{2}}{6}-\\f{πx}{2}+\\f{x^{2}}{4}"
            3 -> "\\S{k}{1}{∞}{\\f{sin(kx)}{k^{3}}}=\\f{π^{2}x}{6}-\\f{πx^{2}}{4}+\\f{x^{3}}{12}"
            else -> "\\S{k}{1}{∞}{\\f{cos(kx)}{k^{4}}}=\\f{π^{4}}{90}-\\f{π^{2}x^{2}}{12}+\\f{πx^{3}}{12}-\\f{x^{4}}{48}"
        }, "x=${s(simplify(x))}")
        if (a < 1) return null
        return h.c * front * value - sum((1 until a).map { e.at(k, num(it)) })
    }

    /** Ratios of polynomials, alternating or not. */
    private fun rational(e: Expr, a: Int): Expr? {
        val h = shape(e) ?: return null
        if (h.facts.isNotEmpty()) return null
        val turning = isZero(h.r + Num.ONE)
        if (!turning && !isZero(h.r - Num.ONE)) return null
        val (n, d) = together(h.rat)
        val N = Poly.of(n, k)
        val D = Poly.of(d, k)
        val sign = if (turning && a.mod(2) == 1) Num.MINUS else Num.ONE
        if (N == null || D == null) {
            // c/(αk²+γ) with letters.
            val q = coeffs(d, k)?.takeIf { it.size == 3 && isZero(it[1]) } ?: return null
            if (n.has(k)) return null
            val square = simplify(q[0] / q[2])
            if (!square.isNonNegative() && !square.isPositive()) return null
            val r = if (!turning) quadratic(Rat.of(a.toLong()), square) else quadratic(Rat.of(a.toLong(), 2), square / num(4))?.let { p -> quadratic(Rat.of(a + 1L, 2), square / num(4))?.let { sign * (p - it) / num(4) } }
            return h.c * n / q[2] * (r ?: return null)
        }
        if (!turning) return poles(N, D, Rat.of(a.toLong()))?.let { h.c * it }
        // Two terms at a time, the signs go away.
        fun stretch(p: Poly, by: Int) = p.c.foldRight(Poly(emptyList())) { x, acc -> acc * Poly(listOf(Rat.of(by.toLong()), Rat.of(2))) + Poly(listOf(x)) }
        val (n0, d0) = stretch(N, a) to stretch(D, a)
        val (n1, d1) = stretch(N, a + 1) to stretch(D, a + 1)
        t.add("take the terms two by two", "\\S{k}{0}{∞}{(-1)^{k}a_{k}}=\\S{j}{0}{∞}{(a_{2j}-a_{2j+1})}", "")
        return poles(n0 * d1 - n1 * d0, d0 * d1, Rat.ZERO)?.let { h.c * sign * it }
    }

    /** Σ N/D for k = a, a+1, …, one pole at a time. */
    private fun poles(N0: Poly, D0: Poly, a: Rat): Expr? {
        if (N0.isZero) return Num.ZERO
        val common = N0.gcd(D0)
        val N = N0.divide(common).first
        val D = D0.divide(common).first
        if (D.degree < N.degree + 2) return null
        val out = ArrayList<Expr>()
        /** Coefficient of every 1/(k+z)^m, with z between 0 and 1. */
        val at = HashMap<Pair<Int, Rat>, Rat>()
        for ((f, m) in D.factor().second) {
            if (f.degree == 1) {
                val root = -f[0]
                val w = expandAround(N.expr(K) / D.expr(K), k, Num(root), -1)
                val start = a - root
                if (start.sign <= 0 && start.isInt) return null
                for (j in 1..m) {
                    val c = (w.at(num(-j)) as? Num)?.takeIf { it.isReal }?.re ?: return null
                    if (c.isZero) continue
                    val z = (start - Rat.of(start.floor(), java.math.BigInteger.ONE)).let { if (it.isZero) Rat.ONE else it }
                    at.merge(j to z, c) { x, y -> x + y }
                    // Bring the first term back to z.
                    val gap = (start - z).intOrNull() ?: return null
                    if (Math.abs(gap) > 300) return null
                    if (gap > 0) out += Num(-c * (0 until gap).fold(Rat.ZERO) { s, i -> s + (z + Rat.of(i.toLong())).pow(-j) })
                    if (gap < 0) out += Num(c * (gap until 0).fold(Rat.ZERO) { s, i -> s + (z + Rat.of(i.toLong())).pow(-j) })
                }
            } else if (f.degree == 2 && m == 1) {
                // (Bk+C)·rest = N modulo f
                val rest = D.divide(f).first
                val (_, u) = rest.divide(f)
                val (_, v) = N.divide(f)
                val a11 = u[0] - u[1] * f[1]; val a12 = u[1]; val a21 = -(u[1] * f[0]); val a22 = u[0]
                val det = a11 * a22 - a12 * a21
                val B = (v[1] * a22 - a12 * v[0]) / det
                val C = (a11 * v[0] - v[1] * a21) / det
                if (!B.isZero) return null
                val p = f[1] * Rat.HALF
                out += Num(C) * (quadratic(a + p, Num(f[0] - p * p)) ?: return null)
            } else return null
        }
        val done = HashSet<Pair<Int, Rat>>()
        for ((q, c) in at) {
            val (m, z) = q
            if (c.isZero || q in done) continue
            done += q
            if (m == 1) { out += -(Num(c) * (digamma(z) ?: return null)); continue }
            if (z.isOne) { out += Num(c) * (zeta(m) ?: return null); continue }
            val mirror = m to Rat.ONE - z
            val even = m % 2 == 0
            if (mirror != q) {
                if (at[mirror] != (if (even) c else -c)) return null
                done += mirror
            } else if (!even) return null
            // Over all whole numbers, both ways, these add up to a derivative of the cotangent.
            val x = Sym("·z")
            var d: Expr = Pi * fn(F.COS, Pi * x) / fn(F.SIN, Pi * x)
            repeat(m - 1) { d = diff(d, x.name) }
            val both = simplify(d.at(x.name, Num(z))) * Num(factorial(m - 1).inverse() * Rat.of(if (even) -1L else 1L))
            out += Num(c) * both * (if (mirror == q) Num.HALF else Num.ONE)
        }
        t.add("partial fractions, then sums that are known", if (at.keys.any { it.first == 1 }) "\\S{k}{0}{∞}{(\\f{1}{k+1}-\\f{1}{k+a})}=ψ(a)+γ" else "\\S{k}{1}{∞}{\\f{1}{k^{2}}}=\\f{π^{2}}{6},  \\S{k}{1}{∞}{\\f{1}{k^{4}}}=\\f{π^{4}}{90}", "")
        return sum(out)
    }

    /** ψ(z)+γ where it has a short form. */
    private fun digamma(z: Rat): Expr? {
        val l2 = fn(F.LN, Num.TWO)
        val l3 = fn(F.LN, num(3))
        val r3 = sqrt(num(3))
        return when (z) {
            Rat.ONE -> Num.ZERO
            Rat.HALF -> Num.of(-2) * l2
            Rat.of(1, 3) -> -(Pi * r3 / num(6)) - Num.of(3, 2) * l3
            Rat.of(2, 3) -> Pi * r3 / num(6) - Num.of(3, 2) * l3
            Rat.of(1, 4) -> -(Pi / Num.TWO) - num(3) * l2
            Rat.of(3, 4) -> Pi / Num.TWO - num(3) * l2
            Rat.of(1, 6) -> -(Pi * r3 / Num.TWO) - Num.TWO * l2 - Num.of(3, 2) * l3
            Rat.of(5, 6) -> Pi * r3 / Num.TWO - Num.TWO * l2 - Num.of(3, 2) * l3
            else -> null
        }
    }

    private fun zeta(m: Int): Expr? = when (m) {
        2 -> Num.of(1, 6); 4 -> Num.of(1, 90); 6 -> Num.of(1, 945); 8 -> Num.of(1, 9450); 10 -> Num.of(1, 93555); 12 -> Num.of(691, 638512875)
        else -> null
    }?.let { it * pow(Pi, num(m)) }

    /** Σ 1/((j+z)²+q²) for j = 0, 1, …, with z whole or halfway; [q2] is q² and may be negative. */
    private fun quadratic(z: Rat, q2: Expr): Expr? {
        if (!(z * Rat.of(2)).isInt || isZero(q2)) return null
        val whole = z.isInt
        val waves = (-q2).isPositive()
        val q = cleanRoot(if (waves) -q2 else q2)
        val all = if (waves) (if (whole) -(Pi / (q * fn(F.TAN, Pi * q))) else Pi / q * fn(F.TAN, Pi * q)) else (if (whole) Pi / (q * fn(F.TANH, Pi * q)) else Pi / q * fn(F.TANH, Pi * q))
        fun term(x: Rat) = Num.ONE / (Num(x * x) + q2)
        val first = if (whole) Rat.ONE else Rat.HALF
        val half = if (whole) (all - Num.ONE / q2) / Num.TWO else all / Num.TWO
        val gap = (z - first).intOrNull() ?: return null
        if (Math.abs(gap) > 60) return null
        t.add("known series", "\\S{k}{1}{∞}{\\f{1}{k^{2}+a^{2}}}=\\f{π}{2a tanh(πa)}-\\f{1}{2a^{2}}", "a^{2}=${s(q2)}")
        return half - sum((0 until gap).map { term(first + Rat.of(it.toLong())) }) + sum((gap until 0).map { term(first + Rat.of(it.toLong())) })
    }

    private fun termByTerm(e: Expr, a: Int): Expr? {
        val wide = expand(e)
        if (wide !is Sum) return null
        val quiet = Adder(typed, name, lo, hi, Trace())
        if (wide.terms.any { x -> try { !quiet.judge(x).converges } catch (o: OutOfTime) { throw o } catch (_: MathError) { true } }) return null
        t.add("split the sum", "\\S{k}{a}{b}{(f+g)}=\\S{k}{a}{b}{f}+\\S{k}{a}{b}{g}", wide.terms.joinToString("+") { S(it) })
        return sum(wide.terms.map { x -> listOf(::finiteSteps, ::exponential, ::logarithmic, ::rational, ::fourier).firstNotNullOfOrNull { way -> t.attempt { way(x, a) } } ?: return null })
    }

    // ---- numbers only ----

    /** The sum as a number, without any formula; null when it settles too slowly to be trusted. */
    private fun number(a: Int): Double? {
        val (_, turning) = without(g)
        val h = shape(g)
        val fast = h != null && (h.net < 0 || h.net == 0 && h.r.isConst() && Math.abs(h.r.numeric0().mod * h.facts.fold(1.0) { p, (x, _, e) -> p * Math.pow(Math.abs(x).toDouble(), (x * e).toDouble()) } - 1) > 1e-9)
        fun at(j: Double) = real(g, j)
        var s = 0.0
        // Terms that die out like powers of something, or faster.
        var j = a
        var small = 0
        var worst = 0.0
        while (small < 8 && j < a + (if (fast) 60_000 else 4000)) {
            val v = at(j.toDouble())
            if (!v.isFinite()) { if (j - a > 60 && fast) break else return null }
            s += v; worst = maxOf(worst, Math.abs(v))
            if (Math.abs(v) < 1e-17 * (1e-300 + maxOf(Math.abs(s), worst * 1e-3))) small++ else small = 0
            j++
        }
        if (small >= 8 || fast) return s.takeIf { worst < 1e6 * (1e-9 + Math.abs(s)) || worst < 1e3 }
        if (g.nodes().any { it is Fn && (it.f == F.SIN || it.f == F.COS) && it.has(k) && towards(it.arg, k) !is End.At }) return null
        val head = 16
        s = (a until a + head).sumOf { at(it.toDouble()) }
        val base = a + head
        // Worked out with more and more terms: only what no longer moves counts.
        fun settled(a: (Int) -> Double): Double? {
            val seen = HashMap<Int, Double>()
            val v = listOf(18, 24, 30).map { n -> accelerate(n) { i -> seen.getOrPut(i) { a(i) } } }
            return v[2].takeIf { Math.abs(v[2] - v[1]) <= 1e-12 * (1 + Math.abs(s + v[2])) }
        }
        if (turning) {
            val tail = settled { i -> Math.abs(at((base + i).toDouble())) } ?: return null
            return s + (if (at(base.toDouble()) < 0) -1 else 1) * tail
        }
        val one = listOf(0, 1, 7, 50, 1000).map { at((base + it).toDouble()) }
        if (!(one.all { it > 0 } || one.all { it < 0 })) return null
        tail(a)?.let { return it }
        // Van Wijngaarden: a sum of one sign becomes an alternating one.
        var slow = false
        val tail = settled { i ->
            var b = 0.0
            var w = 1.0
            for (n in 0..900) {
                val v = w * at(base - 1 + w * (i + 1))
                if (!v.isFinite()) { slow = true; break }
                b += v
                if (Math.abs(v) < 1e-17 * Math.abs(b)) break
                if (n == 900) slow = true
                w *= 2
            }
            b
        } ?: return null
        return if (slow) null else s + tail
    }

    /** The first terms one by one, the endless rest from their expansion in powers of 1/k, whose sums are known. */
    private fun tail(a: Int): Double? = try {
        val w = Sym("¤", positive = true)
        val e = Expander(w, 9, null, false, ::constantSign, ::constantSign).of(plain(g.at(k, pow(w, Num.MINUS)), w.name))
        val parts = e.terms.map { it.e.numeric0().re to it.c.numeric0().re }
        val n = maxOf(a, 0) + 80
        var s = 0.0
        for (j in a until n) s += real(g, j.toDouble())
        // Close enough to the terms themselves?
        val fits = listOf(n, 3 * n).all { x -> Math.abs(parts.sumOf { (p, c) -> c * Math.pow(x.toDouble(), -p) } - real(g, x.toDouble())) <= 1e-13 }
        if (parts.any { it.first <= 1 } || !fits) null else (s + parts.sumOf { (p, c) -> c * hurwitz(p, n.toDouble()) }).takeIf { it.isFinite() }
    } catch (e: OutOfTime) { throw e } catch (_: MathError) { null }

    /** Σ 1/j^p from j = n on, by Euler and Maclaurin. */
    private fun hurwitz(p: Double, n: Double): Double =
        Math.pow(n, 1 - p) / (p - 1) + Math.pow(n, -p) / 2 + p * Math.pow(n, -p - 1) / 12 - p * (p + 1) * (p + 2) * Math.pow(n, -p - 3) / 720 + p * (p + 1) * (p + 2) * (p + 3) * (p + 4) * Math.pow(n, -p - 5) / 30240

    /** Σ (−1)^i·a(i) by Cohen, Rodriguez Villegas and Zagier: every term gives three quarters of a digit. */
    private fun accelerate(n: Int, a: (Int) -> Double): Double {
        var d = Math.pow(3 + Math.sqrt(8.0), n.toDouble())
        d = (d + 1 / d) / 2
        var b = -1.0
        var c = -d
        var s = 0.0
        for (i in 0 until n) {
            c = b - c
            s += c * a(i)
            b = (i + n).toDouble() * (i - n) * b / ((i + .5) * (i + 1))
        }
        return s / d
    }

    // ---- products ----

    fun product(): Total {
        if (isInfinity(hi) != 0) return endless()
        if (from != null && to != null) {
            if (to < from) return Total(Num.ONE, note = "NOTHING TO MULTIPLY: IT ENDS BEFORE IT STARTS")
            if (to - from.toLong() < 200) {
                val fs = (from..to).map { simplify(g.at(k, num(it))) }
                val r = simplify(prod(fs))
                fun b(e: Expr) = s(e).let { if (e is Num && e.isReal && e.re.isInt && e.re.sign >= 0) it else "($it)" }
                t.add("multiply the factors", null, "${P(g)}=" + if (fs.size <= 6) fs.joinToString("×", transform = ::b) else fs.take(3).joinToString("×", transform = ::b) + "×…×" + b(fs.last()), "=${s(r)}")
                return Total(r)
            }
        }
        closedProduct()?.let { return Total(it, note = note) }
        throw MathError("NO FORMULA FOUND")
    }

    fun closedProduct(): Expr? {
        val n = hi.symbols().fold(hi) { e, x -> e.at(x, Sym(x, whole = true)) }
        val r = t.attempt { try { factors(g, n) } catch (e: OutOfTime) { throw e } catch (_: MathError) { null } } ?: return null
        val nice = tidy(r)
        if (!agrees(nice, product = true)) return null
        t.add("altogether", null, "${P(g)}=${s(nice)}")
        return nice
    }

    /** Π of everything g is made of, up to [n]. */
    private fun factors(e: Expr, n: Expr): Expr? {
        val count = n - lo + Num.ONE
        val (top, bottom) = together(e).let { (p, q) -> if (coeffs(p, k) != null && coeffs(q, k) != null) p to q else e to Num.ONE }
        if (e is Prod && (top === e || top == e)) return prod(e.factors.map { factors(it, n) ?: return null })
        if (!e.has(k)) return pow(e, count)
        if (e is Pow && !e.base.has(k)) {
            val u = Adder(e.exp.at(k, Sym(name)), name, lo, hi, Trace()).closed() ?: return null
            t.add("the exponents add up", "\\P{k}{a}{b}{c^{f}}=c^{\\S{k}{a}{b}{f}}", "${P(e)}=${s(e.base)}^{${s(u)}}")
            return pow(e.base, u)
        }
        if (e is Pow && !e.exp.has(k)) return factors(e.base, n)?.let { pow(it, e.exp) }
        val p = coeffs(top, k) ?: return null
        val q = coeffs(bottom, k) ?: return null
        return (line(p, n, count) ?: return null) / (line(q, n, count) ?: return null)
    }

    /** Π of a polynomial that splits into whole or half steps: factorials. */
    private fun line(c: List<Expr>, n: Expr, count: Expr): Expr? {
        if (c.size == 1) return pow(c[0], count)
        val P = Poly(c.map { (it as? Num)?.takeIf { x -> x.isReal }?.re ?: return null })
        val (front, fs) = P.factor()
        return prod(listOf(pow(Num(front), count)) + fs.map { (f, m) ->
            if (f.degree != 1) return null
            val z = f[0]
            val one: Expr = if (z.isInt) {
                // (lo+z)…(n+z)
                val s = z.intOrNull() ?: return null
                val a = from ?: return null
                if (a + s in -200..0) return null
                if (a + s < 0) return null
                t.add("a run of whole numbers is a ratio of factorials", "\\P{k}{a}{b}{k}=\\f{b!}{(a-1)!}", "")
                fn(F.FACT, n + num(s)) / fn(F.FACT, num(a + s - 1))
            } else {
                val twice = z * Rat.of(2)
                if (!twice.isInt) return null
                // Π (2k+c) = (2n+c)!!, all odd: (M+1)!/(2^((M+1)/2)·((M+1)/2)!)
                val c2 = twice.intOrNull() ?: return null
                val a = from ?: return null
                if (2 * a + c2 < 0) return null
                fun odd(M: Expr): Expr = ((M + Num.ONE) / Num.TWO).let { h -> fn(F.FACT, expand(M + Num.ONE)) / (pow(Num.TWO, expand(h)) * fn(F.FACT, expand(h))) }
                t.add("a run of odd numbers is a ratio of factorials", "\\P{k}{1}{n}{(2k-1)}=\\f{(2n)!}{2^{n}n!}", "")
                odd(expand(Num.TWO * n + num(c2))) / odd(num(2 * a + c2 - 2)) / pow(Num.TWO, count)
            }
            pow(one, num(m))
        })
    }

    private fun endless(): Total {
        val a = from ?: throw MathError("START FROM A WHOLE NUMBER")
        if (!g.has(k)) {
            t.add("the same factor over and over", null, "${P(g)}=\\L{n}{∞}{${s(pow(g, Sym("n")))}}")
            val v = if (g.isConst() && g.isRealExpr()) g.numeric0().re else throw MathError("DEPENDS ON THE LETTERS")
            return if (isZero(g - Num.ONE)) Total(Num.ONE) else if (Math.abs(v) < 1) Total(Num.ZERO) else Total(null, end = if (v > 1) 1 else 0, converges = false)
        }
        if ((a..a + 60).any { j -> try { isZero(g.at(k, num(j))) } catch (e: OutOfTime) { throw e } catch (_: MathError) { throw MathError("NOT DEFINED FOR $name = $j") } }) {
            t.add("one of the factors is zero", null, ""); return Total(Num.ZERO)
        }
        val limit = towards(g, k)
        val known = g.symbols().all { it == k }
        if (limit is End.At && !isZero(limit.value - Num.ONE) || limit is End.Infinite) {
            val size = if (limit is End.At) runCatching { Math.abs(limit.value.numeric0().re) }.getOrDefault(Double.NaN) else Double.POSITIVE_INFINITY
            t.add("the factors don't go to 1", "\\P{k}{1}{∞}{a_{k}}\" converges only if \"a_{k}→1", "\\L{$name}{∞}{${shown(g)}}=${s(limit)}")
            if (size < 1) return Total(Num.ZERO)
            return Total(null, end = if (known && (limit !is End.At || limit.value.numeric0().re > 0) && grows() > 0) 1 else 0, converges = false)
        }
        val logs = simplify(fn(F.LN, g))
        val sums = Adder(logs.at(k, Sym(name)), name, lo, hi, t)
        val verdict = if (known) try { sums.judge(sums.g) } catch (e: OutOfTime) { throw e } catch (_: MathError) { null } else null
        t.attempt { try { sines(a) } catch (e: OutOfTime) { throw e } catch (_: MathError) { null } }?.let { r ->
            val nice = tidy(r)
            if (!known || sums.number(a)?.let { Math.abs(Math.exp(it) - nice.numeric0().re) <= 1e-6 * (1 + Math.exp(it)) } == true) { t.add("altogether", null, "${P(g)}=${s(nice)}"); return Total(nice, note = note) }
        }
        val n = Sym("·n", whole = true)
        val partial = t.attempt { try { factors(g, n) } catch (e: OutOfTime) { throw e } catch (_: MathError) { null } }
        if (partial != null) when (val r = towards(simplify(partial), n.name)) {
            is End.At -> {
                val nice = tidy(r.value)
                t.add("the partial products have a formula: let them run to infinity", null, "${P(g)}=${s(nice)}")
                val check = if (known) sums.number(a) else null
                if (check == null || Math.abs(Math.exp(check) - nice.numeric0().re) <= 1e-6 * (1 + Math.exp(check))) return Total(nice, note = note)
            }
            is End.Infinite -> return Total(null, end = r.sign, converges = false)
            else -> {}
        }
        // A product of powers of e is e to the sum.
        if (g is Pow && !g.base.has(k)) t.attempt { try { sums.series().takeIf { !it.approx }?.value } catch (e: OutOfTime) { throw e } catch (_: MathError) { null } }?.let { u ->
            t.add("the exponents add up", "\\P{k}{a}{b}{c^{f}}=c^{\\S{k}{a}{b}{f}}", "${P(g)}=${s(simplify(pow(E, u)))}")
            return Total(simplify(pow(E, u)), note = sums.note)
        }
        if (!known) throw MathError("NO FORMULA FOUND")
        if (verdict == null) throw MathError("CAN'T TELL IF IT CONVERGES")
        if (!verdict.converges) return when (sums.grows()) { 1 -> Total(null, end = 1, converges = false); -1 -> Total(Num.ZERO); else -> throw MathError("DOES NOT CONVERGE") }
        val v = Math.exp(sums.number(a) ?: return Total(null, note = "CONVERGES, BUT TOO SLOWLY FOR A VALUE"))
        t.add("no short formula: worked out numerically", null, "${P(g)}≈${Digits.of(v)}")
        return Total(approximate(v), approx = true)
    }

    /** Π (1 ± a²/k²): the products Euler wrote for sine and hyperbolic sine. */
    private fun sines(a: Int): Expr? {
        val (n, d) = together(g)
        val out = ArrayList<Expr>()
        var free = 0
        var front: Expr = Num.ONE
        for ((e, way) in listOf(n to 1, d to -1)) {
            val P = Poly.of(e, k)
            val parts: List<Pair<List<Expr>, Int>> = if (P != null) P.factor().let { (f, fs) -> front = front * pow(Num(f), num(way)); fs.map { (q, m) -> q.c.map { Num(it) } to m } }
                else coeffs(e, k)?.let { c -> front = front * pow(c.last(), num(way)); listOf(c.map { simplify(it / c.last()) } to 1) } ?: return null
            for ((c, m) in parts) when {
                c.size == 2 && isZero(c[0]) -> free += way * m
                c.size == 3 && isZero(c[1]) -> {
                    free += 2 * way * m
                    val q2 = c[0]
                    val down = (-q2).let { it.isPositive() || it.isNonNegative() }
                    if (!down && !q2.isPositive() && !q2.isNonNegative()) return null
                    val q = cleanRoot(if (down) -q2 else q2)
                    val all = fn(if (down) F.SIN else F.SINH, Pi * q) / (Pi * q)
                    val before = prod((1 until a).map { Num.ONE + q2 / num(it * it) })
                    out += pow(all / before, num(way * m))
                    t.add("Euler's product", if (down) "\\P{k}{1}{∞}{(1-\\f{a^{2}}{k^{2}})}=\\f{sin(πa)}{πa}" else "\\P{k}{1}{∞}{(1+\\f{a^{2}}{k^{2}})}=\\f{sinh(πa)}{πa}", "a=${s(q)}")
                }
                else -> return null
            }
        }
        if (out.isEmpty() || free != 0 || a < 1 || !isZero(front - Num.ONE)) return null
        return prod(out)
    }
}

/** Plain text for a caption: |x|/2 rather than a stacked fraction. */
internal fun flat(e: Expr): String {
    var t = s(e)
    val fraction = Regex("""\\f\{([^{}]*)\}\{([^{}]*)\}""")
    val bars = Regex("""\\a\{([^{}]*)\}""")
    val root = Regex("""\\s\{([^{}]*)\}""")
    val power = Regex("""\^\{([^{}]*)\}""")
    repeat(6) {
        t = t.replace(bars) { "|${it.groupValues[1]}|" }.replace(root) { "√${it.groupValues[1].let { x -> if (x.length > 1) "($x)" else x }}" }
        t = t.replace(power) { when (it.groupValues[1]) { "2" -> "²"; "3" -> "³"; else -> "^${it.groupValues[1]}" } }
        t = t.replace(fraction) { "${it.groupValues[1]}/${it.groupValues[2].let { d -> if (d.any { c -> c in "+−" }) "($d)" else d }}" }
    }
    return t
}
