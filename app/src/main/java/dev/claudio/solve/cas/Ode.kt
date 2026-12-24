package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Letters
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
import dev.claudio.solve.graph.Real

/** y⁽ᵏ⁾(at) = value. */
class Start(val order: Int, val at: Expr, val value: Expr)

/** One solution: y = [value], or a relation between x and y when y can't be had alone. */
class Curve1(val value: Expr?, val implicit: Pair<Expr, Expr>? = null, val approx: Boolean = false, val alone: Boolean = false)

/** [track] is the solution as numbers, when there is no formula. */
class OdeAnswer(val curves: List<Curve1>, val note: String? = null, val track: Track? = null, val zero: Boolean = false)

/** The k-th derivative of the unknown, as a letter of its own while the equation is worked on. */
fun prime(y: String, k: Int) = y + "′".repeat(k)

/** Differential equations by the methods of the textbooks: the first that fits the equation's type; without one, by numbers from the starting values. */
class Ode(private val y: String, private val x: String, private val starts: List<Start>, private val t: Trace) {
    private val X = Sym(x)
    private val Y = Sym(y)
    private fun Y(k: Int) = Sym(prime(y, k))
    private var note: String? = null
    /** Laplace knows nothing of what came before 0. */
    private var after0 = false

    private fun order(f: Expr) = f.symbols().filter { it.startsWith(y) && it.drop(y.length).all { c -> c == '′' } }.maxOfOrNull { it.length - y.length } ?: 0
    private fun Expr.free(n: Int) = (0..n).none { has(prime(y, it)) }

    fun solve(l0: Expr, r0: Expr): OdeAnswer {
        val l = l0.assumePositive(x).let(::plainY); val r = r0.assumePositive(x).let(::plainY)
        val f = simplify(l - r)
        val n = order(f)
        if (n == 0) throw MathError("NO DERIVATIVE OF $y LEFT IN IT")
        if (n > 8) throw MathError("TOO COMPLEX")
        if (starts.size > n) throw MathError("$n ${if (n == 1) "CONDITION IS" else "CONDITIONS ARE"} ENOUGH")
        if (starts.any { it.order >= n }) throw MathError("CONDITIONS ONLY UP TO ${prime(y, n - 1)}")
        val found = try { t.attempt { formula(f, n) } } catch (e: OutOfTime) { throw e } catch (e: MathError) { if (e is Final) throw e else null }
        if (found != null) {
            val good = found.filter { fits(l, r, n, it) }.distinctBy { it.value?.key ?: it.implicit!!.let { (a, b) -> a.key + b.key } }
            if (good.isNotEmpty()) return OdeAnswer(good.map { c -> Curve1(c.value?.forget(), c.implicit?.let { (a, b) -> a.forget() to b.forget() }, c.approx, c.alone) }, note, zero = after0)
        }
        return numbers(f, n)
    }

    /** The unknown itself may well be negative. */
    private fun plainY(e: Expr): Expr = (0..order(e)).fold(e) { a, k -> a.at(prime(y, k), Y(k)) }

    /** Said for good: no use looking further. */
    private class Final(m: String) : MathError(m)

    /** Puts the solution back into the equation: the last word on whether it is one. */
    private fun fits(l: Expr, r: Expr, n: Int, c: Curve1): Boolean {
        val v = c.value ?: return c.implicit!!.let { (a, b) ->
            // Φ(x, y) = C: along it y′ is −Φx/Φy.
            if (n != 1) return true
            val phi = a - b
            val d = -(diff(phi, x) / diff(phi, y))
            compare(l.at(prime(y, 1), d), r.at(prime(y, 1), d), 1e-7)
        }
        val d = ArrayList<Expr>().also { it += v; repeat(n) { _ -> it += diff(it.last(), x) } }
        fun put(e: Expr) = (n downTo 0).fold(e) { a, k -> a.at(prime(y, k), d[k]) }
        return if (c.approx) roughly(put(l), put(r)) else sameWhereReal(put(l), put(r))
    }
    private fun roughly(a: Expr, b: Expr): Boolean = compare(a, b, 1e-6)
    private fun sameWhereReal(a: Expr, b: Expr): Boolean = compare(a, b, 1e-7)

    /** Equal at the points where the solution is real: a branch of a square root holds only on its side. */
    private fun compare(a: Expr, b: Expr, tol: Double): Boolean {
        val names = (a.symbols() + b.symbols()).distinct()
        var good = 0; var bad = 0
        for (k in 0..8) for (flip in if (after0) listOf(1.0) else listOf(1.0, -1.0)) {
            val v = probe(names, k).mapValues { (n, z) -> if (n == x) Cx(z.re * flip) else z }
            val (p, q) = try { a.numeric(v) to b.numeric(v) } catch (e: OutOfTime) { throw e } catch (_: MathError) { continue }
            if (!p.mod.isFinite() || !q.mod.isFinite()) continue
            if ((p - q).mod > tol * (1 + p.mod + q.mod)) bad++ else good++
        }
        // y′ = √y with y = (x+C)²/4: true only where x + C isn't negative.
        val sided = (a.nodes() + b.nodes()).any { it is Pow && it.exp is Num && it.exp.isReal && !it.exp.re.isInt && it.base.has(x) || it is Fn && it.f == F.ABS && it.arg.has(x) }
        if (sided && bad in 1..good) { note = "ONLY WHERE THE ROOT KEEPS ITS SIGN"; return true }
        return good > 0 && bad <= good / 2 && (bad == 0 || a.nodes().any { it is Pow && it.exp is Num && it.exp.isReal && !it.exp.re.isInt || it is Fn && (it.f == F.TAN || it.f == F.ABS || it.f == F.LN) })
    }

    private fun formula(f: Expr, n: Int): List<Curve1>? {
        linear(f, n)?.let { (a, g) -> linearOde(a, g, n)?.let { return it } }
        if (n == 1) return firstOrder(f)
        if (n == 2) { t.attempt { withoutY(f) }?.let { return it }; t.attempt { withoutX(f) }?.let { return it } }
        return null
    }

    /** Σ aₖ(x)·y⁽ᵏ⁾ = g(x) as (a₀…aₙ, g); null when it isn't linear. */
    private fun linear(f: Expr, n: Int): Pair<List<Expr>, Expr>? {
        val a = (0..n).map { k -> simplify(diff(f, prime(y, k))) }
        if (a.any { !it.free(n) }) return null
        val g = simplify(-(0..n).fold(f) { e, k -> e.at(prime(y, k), Num.ZERO) })
        return a to g
    }

    // ---- linear equations ----

    private fun linearOde(a: List<Expr>, g: Expr, n: Int): List<Curve1>? {
        val constant = a.none { it.has(x) }
        if (constant) return constantOde(a, g, n)
        if (n == 1) return listOf(factorMethod(simplify(a[0] / a[1]), simplify(g / a[1])) ?: return null)
        val b = a.mapIndexed { k, c -> simplify(c * pow(X, num(n - k)) / a[n]) }
        if (b.none { it.has(x) }) return euler(b, simplify(g / a[n]), n)
        return null
    }

    private fun constants(n: Int, taken: List<String> = emptyList()) = if (n == 1 && "C" !in taken) listOf("C") else (1..n).map { "C" + it.toString().map { d -> "₀₁₂₃₄₅₆₇₈₉"[d - '0'] }.joinToString("") }

    /** Constant coefficients: the exponentials that solve it with 0 on the right, plus one solution with [g]. */
    private fun constantOde(a: List<Expr>, g: Expr, n: Int): List<Curve1>? {
        val r = Letters.fresh(a.flatMap { it.symbols() } + x + y, "λ", "r", "m")
        val p = fromCoeffs(a, Sym(r))
        val roots = rootsOf(p, r)
        val rough = roots.any { it.approx }
        fun number(e: Expr) = s((if (rough) decimals(e) else e).forget())
        t.add("constant coefficients: try an exponential", "$y=e^{$r $x}", "${s(p.forget())}=0", roots.joinToString(",  ") { "$r${if (it.approx) "≈" else "="}${number(it.at)}" + (if (it.times > 1) "\"  (${it.times} times)\"" else "") })
        val basis = basis(roots) { j, s -> pow(X, num(j)) * pow(E, s * X) }
        val jumps = g.hasDelta(x) || g.nodes().any { it is Fn && it.f == F.STEP && it.has(x) }
        if (jumps) return listOf(byLaplace(a, g, n, basis, rough) ?: return null)
        val names = constants(n, a.flatMap { it.symbols() } + g.symbols())
        t.add("with 0 on the right", null, "y_{0}=${number(general(basis, names))}")
        val yp = if (isZero(g)) Num.ZERO else guess(a, g, rough) ?: variation(basis, g, a[n]) ?: return null
        warn(roots, a)
        return listOf(settle(basis, yp, names, rough))
    }

    /** With letters under a square root the shape of the solution rests on what is said here. */
    private fun warn(roots: List<PoleAt>, a: List<Expr>) {
        val letters = a.flatMap { it.symbols() }.distinct()
        if (letters.isEmpty()) return
        val open = roots.firstNotNullOfOrNull { r -> r.at.nodes().firstOrNull { it is Pow && it.exp == Num.HALF && !it.base.isConst() && it.base is Sum } as? Pow }
        note = if (open != null) "IF ${flat(open.base.forget())} ≠ 0" else if (roots.any { it.at.symbols().isNotEmpty() && (whirl(it.at) != null || it.at.nodes().any { e -> e is Pow && e.exp is Num && !e.exp.re.isInt }) }) letters.joinToString(", ") + " > 0" else null
    }

    /** The independent solutions that go with the roots; [e] builds one from how often its root came before and the exponent. */
    private fun basis(roots: List<PoleAt>, e: (Int, Expr) -> Expr): List<Expr> {
        val out = ArrayList<Expr>()
        val done = HashSet<Int>()
        for ((i, r) in roots.withIndex()) {
            if (i in done) continue
            val turn = whirl(r.at)
            val twin = if (turn == null) -1 else roots.indices.firstOrNull { it != i && it !in done && roots[it].times == r.times && isZero(expand(roots[it].at - fn(F.CONJ, r.at))) } ?: -1
            if (twin >= 0) {
                done += twin
                val (p, q0) = turn!!
                val q = if (q0.sample().re < 0) -q0 else q0
                for (j in 0 until r.times) { val u = e(j, p); val w = angle(q); out += u * fn(F.COS, w); out += u * fn(F.SIN, w) }
            } else for (j in 0 until r.times) out += e(j, r.at)
        }
        return out
    }
    private var angle: (Expr) -> Expr = { it * X }

    /** C₁y₁ + C₂y₂ + …, what shares an exponential in one bracket. */
    private fun general(basis: List<Expr>, c: List<String>): Expr = collect(basis.zip(c).map { (b, n) -> Sym(n) * b })
    private fun collect(all: List<Expr>): Expr = sum(all.groupBy { t -> factorsOf(t).filter { it is Pow && it.base == E && it.has(x) }.joinToString { it.key } }.values.map { l ->
        val e = prod(factorsOf(l[0]).filter { it is Pow && it.base == E && it.has(x) })
        prod(listOf(e, sum(l.map { it / e })))
    })

    /** y_p + ΣCᵢyᵢ, with the constants found from the conditions if there are any. */
    private fun settle(basis: List<Expr>, yp: Expr, names: List<String>, rough: Boolean = false): Curve1 {
        val whole = general(basis, names) + yp
        if (starts.isEmpty()) return Curve1(whole, approx = rough)
        val n = basis.size
        val rows = starts.map { st ->
            fun at(e: Expr) = (1..st.order).fold(e) { d, _ -> diff(d, x) }.let { d -> value(d, st.at) }
            (basis.map(::at) + (st.value - at(yp))).map { if (rough) approximateIf(it) else simplify(it) }
        }
        t.add("the conditions", null, *rows.mapIndexed { i, row -> "${prime(y, starts[i].order)}(${s(starts[i].at.forget())})=${s(starts[i].value.forget())}:  " +
            "${s((if (rough) decimals(sum(names.mapIndexed { k, c -> row[k] * Sym(c) })) else sum(names.mapIndexed { k, c -> row[k] * Sym(c) })).forget())}=${s((if (rough) decimals(row[n]) else row[n]).forget())}" }.toTypedArray())
        val exact = if (starts.size == n) (if (rough) solveNumbers(rows) else solveSquare(rows.map { it.toMutableList() })) else null
        val values: Map<String, Expr> = if (exact != null) names.zip(exact).toMap() else {
            val eqs = rows.map { row -> sum(names.mapIndexed { k, c -> row[k] * Sym(c) }) - row[n] }
            // 0 = 0 leaves a constant free, 0 = 1 leaves no solution.
            if (eqs.any { e -> names.none { simplify(e).has(it) } && !isZero(simplify(e)) }) throw Final("NO SOLUTION MEETS THE CONDITIONS")
            val live = eqs.map(::simplify).filter { e -> names.any { e.has(it) } }
            if (live.isEmpty()) emptyMap() else {
                val sol = solveSystem(live, Trace(), names.filter { c -> live.any { it.has(c) } }.take(live.size))
                if (sol.sets.isEmpty()) throw Final("NO SOLUTION MEETS THE CONDITIONS")
                sol.unknowns.zip(sol.sets[0].map { it.value }).toMap()
            }
        }
        val free = names.filter { it !in values }
        if (starts.size == n && free.isNotEmpty()) note = "ENDLESS SOLUTIONS: ${free.joinToString(", ")} CAN BE ANYTHING"
        val terms = basis.zip(names).map { (b, c) -> (values[c] ?: Sym(c)) * b }
        fun tidy(e: Expr) = if (rough) e else listOf(e, simplify(e)).minBy(::score)
        return Curve1(tidy(collect(terms.flatMap { terms(expand(it)) } + terms(yp))), approx = rough)
    }
    private fun approximateIf(e: Expr) = if (e.isConst()) approximate(e.numeric()) else simplify(e)

    /** Decimals by elimination with the largest pivot. */
    private fun solveNumbers(rows: List<List<Expr>>): List<Expr>? {
        if (rows.any { r -> r.any { !it.isConst() } }) return solveSquare(rows.map { it.toMutableList() })
        val m = rows.map { r -> r.map { it.numeric() }.toTypedArray() }.toTypedArray()
        val n = m.size
        for (c in 0 until n) {
            val p = (c until n).maxBy { m[it][c].mod }
            if (m[p][c].mod < 1e-12) return null
            m[c] = m[p].also { m[p] = m[c] }
            for (r in 0 until n) if (r != c) { val k = m[r][c] / m[c][c]; for (j in c..n) m[r][j] = m[r][j] - k * m[c][j] }
        }
        return (0 until n).map { approximate(m[it][n] / m[it][it]) }
    }

    /** e(p), or its limit when it can't just be put in. */
    private fun value(e: Expr, p: Expr): Expr = try { e.at(x, p) } catch (o: OutOfTime) { throw o } catch (_: MathError) {
        (approach(e, x, p, Side.BOTH, Trace()).end as? End.At)?.value ?: throw Final("NOT DEFINED AT $x = ${flat(p)}")
    }

    /** Undetermined coefficients: on the right a sum of xⁿe^{ax}, sines and cosines included. */
    private fun guess(a: List<Expr>, g: Expr, rough: Boolean, x: String = this.x): Expr? {
        val ws = waves(g, x) ?: return null
        val out = ArrayList<Wave>()
        var hit = false
        for (w in ws) {
            // Every derivative of the characteristic polynomial at the exponent.
            val p = ArrayList<Expr>(); var d = fromCoeffs(a, Sym("·r"))
            repeat(a.size) { p += simplify(expand(d.at("·r", w.a))); d = diff(d, "·r") }
            val m = p.indexOfFirst { !isZero(it) }
            if (m > 0) hit = true
            val q = HashMap<Int, Expr>()
            for (l in w.n downTo 0) {
                var rest: Expr = if (l == w.n) w.c else Num.ZERO
                for (j in l + m + 1..w.n + m) if (j - l < p.size) rest = rest - binomial(j, j - l) * p[j - l] * q.getValue(j)
                q[l + m] = simplify(rest / (binomial(l + m, m) * p[m]))
            }
            for ((j, c) in q) if (!isZero(c)) out += Wave(c, j, w.a)
        }
        val v = written(out.sortedByDescending { it.n }, x)
        t.add("one solution, by its likely shape", if (hit) "\"the right side already solves the left: times \"$x" else null, "y_{p}=${s((if (rough) decimals(v) else v).forget())}")
        return v
    }

    /** Variation of parameters: the constants become functions. */
    private fun variation(basis: List<Expr>, g: Expr, lead: Expr): Expr? {
        val n = basis.size
        val du = if (n == 2) {
            val (y1, y2) = basis
            val w = simplify(y1 * diff(y2, x) - y2 * diff(y1, x))
            if (isZero(w)) return null
            listOf(simplify(-(y2 * g) / (lead * w)), simplify(y1 * g / (lead * w)))
        } else spread(basis, g, lead) ?: return null
        // The same integrand written with sines or with cosines: whichever comes out shorter.
        val u = du.map { e -> overCos(e).let { o -> listOf({ e }, { expand(sinToCos(o)) }, { expand(cosToSin(o)) }) }.mapNotNull { f -> try { integrate(f(), x, Trace()) } catch (o: OutOfTime) { throw o } catch (_: MathError) { null } }.minByOrNull(::score) ?: return null }
        t.add("variation of parameters", "y_{p}=u_{1}y_{1}+u_{2}y_{2},  u_{1}′y_{1}+u_{2}′y_{2}=0", *du.mapIndexed { i, e -> "u_{${i + 1}}′=${s(e.forget())},  u_{${i + 1}}=${s(simplify(u[i]).forget())}" }.toTypedArray())
        // What the solutions with 0 on the right already contain adds nothing.
        val v = simplify(sum(u.zip(basis).map { (a, b) -> a * b }))
        val kept = terms(expand(v)).filter { e -> basis.none { b -> !simplify(e / b).has(x) } }
        t.add("one solution", null, "y_{p}=${s(sum(kept).forget())}")
        return if (kept.size == terms(expand(v)).size) v else sum(kept)
    }

    private fun overCos(e: Expr): Expr = if (e is Fn && e.f == F.TAN) fn(F.SIN, e.arg) / fn(F.COS, e.arg) else e.children(::overCos)

    private fun spread(basis: List<Expr>, g: Expr, lead: Expr): List<Expr>? {
        val n = basis.size
        val table = ArrayList<MutableList<Expr>>()
        var row = basis
        for (k in 0 until n) { table += (row + (if (k == n - 1) g / lead else Num.ZERO)).toMutableList(); row = row.map { diff(it, x) } }
        return solveSquare(table)?.map { simplify(it) }
    }

    /** A right side that jumps: Laplace carries the starting values along. */
    private fun byLaplace(a: List<Expr>, g: Expr, n: Int, basis: List<Expr>, rough: Boolean): Curve1? {
        val at0 = starts.all { isZero(it.at) }
        if (starts.isNotEmpty() && (!at0 || starts.size < n)) throw Final("WITH u OR δ GIVE ALL $n CONDITIONS AT $x = 0")
        val v = Letters.fresh(a.flatMap { it.symbols() } + g.symbols() + x + y, "s", "p")
        val S = Sym(v)
        val y0 = (0 until n).map { k -> starts.firstOrNull { it.order == k }?.value ?: Num.ZERO }
        val right = Laplace.forward(g.forget(), x, v, Trace()).value.assumePositive(v)
        val carried = sum((1..n).flatMap { k -> (0 until k).map { j -> a[k] * y0[j] * pow(S, num(k - 1 - j)) } })
        val p = fromCoeffs(a, S)
        t.add("Laplace: the starting values come along", "laplace(y′)=s Y-y(0),  laplace(y′′)=s^{2}Y-s y(0)-y′(0)", "(${s(p.forget())})Y=${s(simplify(right + carried).forget())}")
        val back = Laplace.back((expandDelays(right + carried, v) / p).forget(), v, x, Trace())
        t.add("back from Laplace", "Y=\\f{G(s)+…}{P(s)}", "$y=${s((if (back.approx) decimals(back.value) else back.value))}")
        val names = constants(n, a.flatMap { it.symbols() } + g.symbols())
        after0 = true
        note = if (starts.isEmpty()) "FOR $x ≥ 0; STARTED FROM REST WHEN THE CONSTANTS ARE 0" else "FOR $x ≥ 0; THE CONDITIONS HOLD JUST BEFORE 0"
        val whole = back.value.assumePositive(x)
        return Curve1(if (starts.isEmpty()) whole + general(basis, names) else whole, approx = back.approx || rough)
    }
    private fun expandDelays(e: Expr, v: String): Expr = if (e.nodes().any { it is Pow && it.base == E && it.has(v) }) expand(e) else e

    /** x²y″ + axy′ + by = g: with xʳ in place of the exponentials. */
    private fun euler(b: List<Expr>, g: Expr, n: Int): List<Curve1>? {
        val r = Letters.fresh(b.flatMap { it.symbols() } + x + y, "r", "λ", "m")
        val R = Sym(r)
        val p = expand(sum(b.mapIndexed { k, c -> c * (0 until k).fold(Num.ONE as Expr) { q, j -> q * (R - num(j)) } }))
        val roots = rootsOf(p, r)
        val rough = roots.any { it.approx }
        t.add("Euler's equation: try a power", "$y=$x^{$r}", "${s(p.forget())}=0", roots.joinToString(",  ") { "$r=${s((if (rough) decimals(it.at) else it.at).forget())}" + (if (it.times > 1) "\"  (${it.times} times)\"" else "") })
        val ln = fn(F.LN, X)
        angle = { it * ln }
        val basis = basis(roots) { j, s -> pow(X, s) * (if (j == 0) Num.ONE else pow(ln, num(j))) }
        val names = constants(n, b.flatMap { it.symbols() } + g.symbols())
        t.add("with 0 on the right", null, "y_{0}=${s((if (rough) decimals(general(basis, names)) else general(basis, names)).forget())}")
        val yp = if (isZero(g)) Num.ZERO else powers(p, r, g * pow(X, num(n)), rough) ?: variation(basis, g, Num.ONE) ?: return null
        warn(roots, b)
        if (basis.any { it.nodes().any { e -> e is Fn && e.f == F.LN || e is Pow && e.exp is Num && !e.exp.re.isInt } }) note = listOfNotNull("FOR $x > 0", note).joinToString("; ")
        return listOf(settle(basis, yp, names, rough))
    }

    /** With x = eᵘ the equation has constant coefficients, and powers of x are exponentials. */
    private fun powers(p: Expr, r: String, g: Expr, rough: Boolean): Expr? {
        val u = Letters.fresh(p.symbols() + g.symbols() + x + y, "u", "t", "v")
        val right = simplify(g.at(x, pow(E, Sym(u))))
        if (waves(right, u) == null) return null
        t.add("with an exponential in place of the variable the coefficients are constant", "x=e^{u},  x\\d{x}{y}=\\d{u}{y}", "")
        return guess(coeffs(p, r)!!, right, rough, u)?.at(u, fn(F.LN, X))
    }

    /** y′ + p(x)y = q(x), times e^{∫p}. */
    private fun factorMethod(p: Expr, q: Expr): Curve1? {
        val big = integrate(p, x, Trace()) ?: return null
        val m = simplify(bare(pow(E, bareLogs(big))))
        val right = integrate(simplify(m * q), x, Trace()) ?: return null
        t.add("linear, first order: the integrating factor", "y′+p(x)y=q(x),  μ=e^{\\i{p(x)}{x}}", "p=${s(p.forget())},  q=${s(q.forget())}", "μ=${s(m.forget())}")
        t.add("the left side is (μy)′", "y=\\f{1}{μ}(\\i{μ q}{x}+C)", "\\i{${s(simplify(m * q).forget())}}{$x}=${s(right.forget())}")
        return settle(listOf(simplify(Num.ONE / m)), simplify(right / m), constants(1, p.symbols() + q.symbols()))
    }
    /** ln|u| as ln(u): the sign goes into the constant. */
    private fun bareLogs(e: Expr): Expr = if (e is Fn && e.f == F.LN && e.arg is Fn && e.arg.f == F.ABS) Fn1.ln(e.arg.arg) else e.children(::bareLogs)
    private fun bare(e: Expr): Expr = if (e is Fn && e.f == F.ABS && e.arg.has(x)) bare(e.arg) else e.children(::bare)
    private object Fn1 { fun ln(e: Expr) = fn(F.LN, e) }

    // ---- first order, not linear ----

    private fun firstOrder(f: Expr): List<Curve1>? {
        val r = solveEquation(f, Num.ZERO, prime(y, 1), Trace()).roots
        val out = ArrayList<Curve1>()
        for (root in r) {
            if (root.approx || root.value.symbols().any { it == prime(y, 1) }) continue
            val g = plainY(simplify(root.value).assumePositive(x))
            if (r.size > 1 || f.symbols().contains(prime(y, 1))) t.add("solve for $y′", null, "${prime(y, 1)}=${s(g.forget())}")
            val one = listOf(::separable, ::bernoulli, ::homogeneous, ::shifted, ::exact).firstNotNullOfOrNull { m -> try { t.attempt { m(g).ifEmpty { null } } } catch (e: OutOfTime) { throw e } catch (e: Final) { throw e } catch (_: MathError) { null } }
            if (one != null) out += one
        }
        return out.ifEmpty { null }
    }

    private fun even(vararg v: Long) = v.map { Num.of(it) }

    /** y′ = g(x)·h(y). */
    private fun separable(r: Expr): List<Curve1> {
        val (g, h) = apart(r) ?: return emptyList()
        val left = integrate(simplify(Num.ONE / h), y, Trace()) ?: return emptyList()
        val right = integrate(g, x, Trace()) ?: return emptyList()
        t.add("the variables come apart", "y′=g(x)h(y),  \\i{\\f{1}{h(y)}}{y}=\\i{g(x)}{x}+C", "\\i{${s(simplify(Num.ONE / h).forget())}}{$y}=\\i{${s(g.forget())}}{$x}", "${s(left.forget())}=${s(right.forget())}+C")
        return explicit(left, right, h)
    }

    /** r(x, y) = g(x)·h(y), or null. */
    private fun apart(r: Expr): Pair<Expr, Expr>? {
        if (!r.has(y)) return r to Num.ONE
        if (!r.has(x)) return Num.ONE to r
        val found = ArrayList<Pair<Expr, Expr>>()
        for (x0 in even(0, 1, 2, -1, 3)) for (y0 in even(0, 1, 2, -1, 3)) {
            if (found.size > 3) break
            val (c, gx, hy) = try { Triple(simplify(r.at(x, x0).at(y, y0)), simplify(r.at(y, y0)), simplify(r.at(x, x0))) } catch (e: OutOfTime) { throw e } catch (_: MathError) { continue }
            if (isZero(c)) continue
            if (!sameValue(r * c, gx * hy)) return null
            // The number goes with whichever side it makes simpler.
            found += gx to simplify(hy / c); found += simplify(gx / c) to hy
        }
        return found.minByOrNull { score(it.first) + score(it.second) }
    }

    /**
     * From H(y) = G(x) + C to y = …. A sum of logarithms becomes a product: H = k·ln(R) gives R = C·e^{G/k}.
     * [h] is what was divided by: where it vanishes there is a constant solution too. [back] turns what was found into y.
     */
    private fun explicit(H: Expr, G: Expr, h: Expr?, v: String = y, start: Pair<Expr, Expr>? = starts.firstOrNull()?.let { it.at to it.value }, back: (Expr) -> Expr = { it }): List<Curve1> {
        val c = Letters.fresh((H.symbols() + G.symbols() + x + y).filter { it == "C" }, "C", "C₁")
        val C = Sym(c)
        // The start may sit right on a constant solution.
        val still = if (h == null || !h.has(v)) emptyList() else try { solveEquation(h, Num.ZERO, v, Trace()).roots.filter { !it.approx && it.value.symbols().none { n -> n == x } && it.value.isRealExpr() }.map { Root(principal(it.value)) } } catch (e: OutOfTime) { throw e } catch (_: MathError) { emptyList() }
        if (start != null) still.firstOrNull { isZero(simplify(it.value - start.second)) }?.let { t.add("it starts where nothing changes", null, "$y=${s(it.value.forget())}"); return listOf(Curve1(back(it.value))) }

        val logs = logs(H)
        val (left, right) = if (logs != null) logs.second to C * simplify(bare(pow(E, bareLogs(expand(G / logs.first))))) else H to G + C
        if (logs != null) t.add("out of the logarithm", "ln(u)=G(x)+C,  u=C e^{G(x)}", "${s(left.forget())}=${s(right.forget())}")
        var rhs = right
        if (start != null) {
            val (x0, v0) = start
            val eq = try { simplify(left.at(v, v0)) to simplify(right.at(x, x0)) } catch (e: OutOfTime) { throw e } catch (_: MathError) { return emptyList() }
            val value = solveEquation(eq.second, eq.first, c, Trace()).roots.firstOrNull()?.value ?: return emptyList()
            t.add("the condition", null, "$v(${s(x0.forget())})=${s(v0.forget())}:  $c=${s(value.forget())}")
            rhs = simplify(right.at(c, value))
        }
        val found = try { solveEquation(left, rhs, v, Trace()).let { r -> if (r.roots.any { it.approx || it.value.has(v) }) emptyList() else r.roots.map { principal(it.value) }.distinct() } } catch (e: OutOfTime) { throw e } catch (_: MathError) { emptyList() }
        if (found.isEmpty()) return if (v == y) listOf(Curve1(null, left to rhs)) else emptyList()
        var list = found
        if (start != null) {
            val on = list.filter { e -> try { val a = e.at(x, start.first); isZero(simplify(a - start.second)) || (a - start.second).let { it.isConst() && it.numeric().mod < 1e-9 } } catch (o: OutOfTime) { throw o } catch (_: MathError) { false } }
            if (on.isNotEmpty()) list = on else if (list.size > 1) return if (v == y) listOf(Curve1(null, left to rhs)) else emptyList()
        }
        val curves = list.map { Curve1(simplify(back(simplify(it)))) }
        t.add("solve for $y", null, curves.joinToString(",  ") { "$y=${s(it.value!!.forget())}" })
        // y = 0 is already there with C = 0.
        val extra = if (start != null) emptyList() else still.filter { st -> list.none { e -> try { isZero(simplify(e.at(c, Num.ZERO) - st.value)) } catch (o: OutOfTime) { throw o } catch (_: MathError) { false } } }.map { Curve1(simplify(back(it.value)), alone = true) }
        return curves + extra
    }

    /** asin has many values, "2πk" away from each other: C already takes care of that. */
    private fun principal(e: Expr): Expr = e.nodes().filterIsInstance<Sym>().filter { it.whole }.distinct().fold(e) { a, k -> a.at(k.name, Num.ZERO) }.let(::simplify)

    /** k and R when H = k·ln(R); null when there is anything but logarithms in it. */
    private fun logs(H: Expr): Pair<Expr, Expr>? {
        val parts = terms(expand(H)).filter { it.has(y) || it.nodes().any { n -> n is Fn && n.f == F.LN } }.map { t ->
            val l = factorsOf(t).firstOrNull { it is Fn && it.f == F.LN } as? Fn ?: return null
            val k = prod(factorsOf(t).filter { it !== l })
            if (k.has(y)) return null
            k to (if (l.arg is Fn && l.arg.f == F.ABS) l.arg.arg else l.arg)
        }
        if (parts.isEmpty()) return null
        // Whole powers if they can be had: ½ln(y−1) − ½ln(y+1) is ½·ln((y−1)/(y+1)).
        val ks = parts.map { simplify(it.first / parts[0].first) as? Num ?: return null }
        if (ks.any { !it.isReal }) return null
        val den = ks.fold(java.math.BigInteger.ONE) { l, k -> l / l.gcd(k.re.d) * k.re.d }
        val k = simplify(parts[0].first / Num(Rat.of(den, java.math.BigInteger.ONE)))
        return k to simplify(prod(parts.zip(ks).map { (p, q) -> pow(p.second, q * Num(Rat.of(den, java.math.BigInteger.ONE))) }))
    }

    /** y′ + p(x)y = q(x)yᵐ, linear in y^{1−m}. */
    private fun bernoulli(r: Expr): List<Curve1> {
        val by = HashMap<Expr, Expr>()
        for (term in terms(expand(r))) {
            val (ys, xs) = factorsOf(term).partition { it.has(y) }
            val k = when (val u = ys.singleOrNull()) { null -> if (ys.isEmpty()) Num.ZERO else return emptyList(); is Sym -> Num.ONE; is Pow -> if (u.base == Y && u.exp is Num) u.exp else return emptyList(); else -> return emptyList() }
            by[k] = (by[k] ?: Num.ZERO) + prod(xs)
        }
        val m = by.keys.singleOrNull { it != Num.ONE } as? Num ?: return emptyList()
        if (by.size != 2 || !m.isReal || m.isZero) return emptyList()
        val k = Num.ONE - m
        val p = simplify(-(k * by.getValue(Num.ONE))); val q = simplify(k * by.getValue(m))
        val u = Letters.fresh(r.symbols() + x + y, "u", "v", "w")
        t.add("Bernoulli's equation: a power of y makes it linear", "y′+p(x)y=q(x)y^{m},  u=y^{1-m}", "$u=${s(pow(Y, k))}", "$u′+(${s(p.forget())})$u=${s(q.forget())}")
        val st = starts.map { Start(0, it.at, simplify(pow(it.value, k))) }
        val v = Ode(u, x, st, t).factorMethod(p, q)?.value ?: return emptyList()
        val back = solveEquation(pow(Y, k), v, y, Trace()).roots.map { principal(it.value) }.distinct()
        if (back.isEmpty()) return listOf(Curve1(null, pow(Y, k) to v))
        return choose(back).map { Curve1(it) }.also { c -> t.add("back to $y", null, c.joinToString(",  ") { "$y=${s(it.value!!.forget())}" }) }
    }

    /** Among the branches of a root, the ones that pass through the starting point. */
    private fun choose(all: List<Expr>): List<Expr> {
        val st = starts.firstOrNull() ?: return all
        return all.filter { e -> try { val d = simplify(e.at(x, st.at) - st.value); isZero(d) || d.isConst() && d.numeric().mod < 1e-9 } catch (o: OutOfTime) { throw o } catch (_: MathError) { false } }.ifEmpty { all }
    }

    /** y′ depends on y/x only. */
    private fun homogeneous(r: Expr): List<Curve1> {
        val v = Letters.fresh(r.symbols() + x + y, "v", "u", "w")
        val phi = simplify(r.at(y, Sym(v)).at(x, Num.ONE))
        if (!phi.has(v) || !sameValue(r.at(y, Sym(v) * X), phi)) return emptyList()
        val h = simplify(cancel(phi - Sym(v)))
        if (isZero(h)) return emptyList()
        val left = integrate(simplify(Num.ONE / h), v, Trace()) ?: return emptyList()
        t.add("it depends on y/x alone", "v=\\f{y}{x},  y′=v+x v′", "$x $v′=${s(h.forget())}", "${s(left.forget())}=ln(\\a{$x})+C")
        val st = starts.firstOrNull()?.let { it.at to simplify(it.value / it.at) }
        val found = Ode(v, x, emptyList(), t).explicit(left, fn(F.LN, fn(F.ABS, X)), h, v, st) { it }
        if (found.isEmpty()) return emptyList()
        return found.map { c -> if (c.value != null) Curve1(simplify(c.value * X), alone = c.alone) else c.implicit!!.let { (a, b) -> Curve1(null, simplify(a.at(v, Y / X)) to b) } }.let { l -> l.also { t.add("back to $y", "y=v x", l.joinToString(",  ") { c -> c.value?.let { "$y=${s(it.forget())}" } ?: "" }) } }
    }

    /** y′ = φ(y + kx): the bracket is the new unknown. */
    private fun shifted(r: Expr): List<Curve1> {
        val ry = simplify(diff(r, y)); val rx = simplify(diff(r, x))
        if (isZero(ry) || isZero(rx)) return emptyList()
        val k = simplify(rx / ry)
        if (k.has(x) || k.has(y)) return emptyList()
        val u = Letters.fresh(r.symbols() + x + y, "u", "v", "w")
        val g = simplify(expandInside(r.at(y, Sym(u) - k * X)))
        if (g.has(x)) return emptyList()
        val h = simplify(g + k)
        val left = integrate(simplify(Num.ONE / h), u, Trace()) ?: return emptyList()
        t.add("the same bracket everywhere", "u=y+k x,  u′=y′+k", "$u=${s((Y + k * X).forget())}", "$u′=${s(h.forget())}")
        val st = starts.firstOrNull()?.let { it.at to simplify(it.value + k * it.at) }
        val found = Ode(u, x, emptyList(), t).explicit(left, X, h, u, st) { it }
        return found.map { c -> if (c.value != null) Curve1(simplify(unbroken(c.value) - k * X), alone = c.alone) else c.implicit!!.let { (a, b) -> Curve1(null, simplify(a.at(u, Y + k * X)) to b) } }
    }
    /** atan((ax+b)/(cx+d)) jumps where cx+d = 0, a solution doesn't: the same angle, up to a constant, as atan((x+p)/q). */
    private fun unbroken(e: Expr): Expr {
        val v = e.children(::unbroken)
        if (v !is Fn || v.f != F.ATAN) return v
        val (n, m) = together(v.arg)
        val (a, b) = linear(n, x) ?: return v
        val (c, d) = linear(m, x) ?: return v
        if (isZero(a) || isZero(c)) return v
        val size = simplify(a * a + c * c)
        val q = simplify((b * c - a * d) / size)
        if (isZero(q)) return v
        return simplify(fn(F.ATAN, a / c) - Pi.half - fn(F.ATAN, simplify(X + (d * c + a * b) / size) / q))
    }
    private fun expandInside(e: Expr): Expr = e.children(::expandInside).let { if (it is Sum || it is Prod) expand(it) else it }

    /** M(x,y) + N(x,y)y′ = 0 that comes from a potential, perhaps after multiplying by a function of x or of y. */
    private fun exact(r: Expr): List<Curve1> {
        val (top, bottom) = together(simplify(r))
        var m = -top; var n = bottom
        fun gap() = simplify(diff(m, y) - diff(n, x))
        if (!isZero(gap())) {
            val overX = simplify(cancel(gap() / n)); val overY = simplify(cancel(-gap() / m))
            val mu = if (!overX.has(y)) integrate(overX, x, Trace()) else if (!overY.has(x)) integrate(overY, y, Trace()) else null
            val f = simplify(pow(E, bareLogs(mu ?: return emptyList())))
            t.add("times a factor that makes it exact", "\\d{y}{(μ M)}=\\d{x}{(μ N)}", "μ=${s(f.forget())}")
            m = simplify(m * f); n = simplify(n * f)
            if (!isZero(gap())) return emptyList()
        }
        val a = integrate(m, x, Trace()) ?: return emptyList()
        val rest = simplify(expand(n - diff(a, y)))
        if (rest.has(x)) return emptyList()
        val phi = simplify(a + (if (isZero(rest)) Num.ZERO else integrate(rest, y, Trace()) ?: return emptyList()))
        t.add("exact: both parts come from one function", "M+N y′=0,  \\d{y}{M}=\\d{x}{N}", "M=${s(m.forget())},  N=${s(n.forget())}", "Φ=${s(phi.forget())}=C")
        val c: Expr = starts.firstOrNull()?.let { simplify(phi.at(x, it.at).at(y, it.value)) } ?: Sym("C")
        val roots = try { solveEquation(phi, c, y, Trace()).roots } catch (e: OutOfTime) { throw e } catch (_: MathError) { emptyList() }
        if (roots.isEmpty() || roots.size > 2 || roots.any { it.approx || it.value.has(y) || score(it.value) > 60 }) return listOf(Curve1(null, phi to c))
        return choose(roots.map { principal(it.value) }).map { Curve1(it) }
    }

    // ---- second order that comes down to the first ----

    private fun withoutY(f: Expr): List<Curve1>? {
        if (f.has(y)) return null
        val v = Letters.fresh(f.symbols().map { it.take(1) } + x + y, "v", "u", "w")
        val g = f.at(prime(y, 2), Sym(prime(v, 1))).at(prime(y, 1), Sym(v))
        t.add("$y is missing: $y′ is the unknown", null, "$v=$y′:  ${s(g.forget())}=0")
        val first = starts.firstOrNull { it.order == 1 }
        val ode = Ode(v, x, listOfNotNull(first?.let { Start(0, it.at, it.value) }), t)
        val found = ode.linear(g, 1)?.let { (a, q) -> ode.linearOde(a, q, 1) } ?: ode.firstOrder(g) ?: return null
        val used = if (first == null) "C₁" else null
        return found.map { c ->
            val e = (c.value ?: return null).let { if (used != null) it.at("C", Sym(used)) else it }
            val big = integrate(e, x, Trace()) ?: return null
            t.add("and once more", "$y=\\i{$v}{$x}+C_{2}", "\\i{${s(e.forget())}}{$x}=${s(big.forget())}")
            val st = starts.firstOrNull { it.order == 0 }
            Curve1(big + (if (st == null) Sym(if (used == null) "C" else "C₂") else simplify(st.value - value(big, st.at))), alone = c.alone)
        }
    }

    private fun withoutX(f: Expr): List<Curve1>? {
        if (f.has(x)) return null
        val v = Letters.fresh(f.symbols().map { it.take(1) } + x + y, "v", "u", "w")
        val at0 = starts.firstOrNull { it.order == 0 }; val at1 = starts.firstOrNull { it.order == 1 }
        if (starts.isNotEmpty() && (at0 == null || at1 == null)) return null
        // v = y′ as a function of y: y″ = v·dv/dy.
        val g = f.at(prime(y, 2), Sym(prime(v, 1)) * Sym(v)).at(prime(y, 1), Sym(v))
        t.add("$x is missing: $y′ as a function of $y", "y′=v(y),  y′′=v\\d{y}{v}", "${s(g.forget())}=0")
        val ode = Ode(v, y, listOfNotNull(at1?.let { Start(0, at0!!.value, it.value) }), t)
        val speeds = (ode.linear(simplify(g / Sym(v)), 1)?.let { (a, q) -> ode.linearOde(a, q, 1) } ?: ode.firstOrder(simplify(g))) ?: return null
        val out = ArrayList<Curve1>()
        for (c in speeds) {
            val e = (c.value ?: continue).at("C", Sym("C₁"))
            if (isZero(e)) continue
            val one = Ode(y, x, listOfNotNull(at0), t).separable(plainY(e))
            out += one.mapNotNull { k -> k.value?.let { Curve1(it.at("C", Sym("C₂")), alone = k.alone) } ?: k.implicit?.let { (a, b) -> Curve1(null, a to b.at("C", Sym("C₂"))) } }
        }
        return out.filter { it.value != null }.ifEmpty { null }
    }

    // ---- by numbers ----

    private fun numbers(f: Expr, n: Int): OdeAnswer {
        val a = simplify(diff(f, prime(y, n)))
        if (a.has(prime(y, n))) throw MathError("NO FORMULA FOUND")
        val rhs = -(f.at(prime(y, n), Num.ZERO)) / a
        val loose = rhs.symbols().filter { s -> s != x && (0 until n).none { s == prime(y, it) } }
        if (loose.isNotEmpty()) throw MathError("NO FORMULA FOUND: GIVE ${loose.joinToString(", ")} A VALUE")
        val need = (0 until n).joinToString(", ") { "${prime(y, it)}(0)" }
        if (starts.size < n || starts.map { it.order }.toSet().size < n || starts.any { !it.at.isConst() || !it.value.isConst() || !isZero(it.at - starts[0].at) }) throw MathError("NO FORMULA FOUND: WITH $need IT GOES BY NUMBERS")
        if (rhs.hasDelta(x)) throw MathError("NO FORMULA FOUND")
        val x0 = starts[0].at.real()
        val run = Real(rhs, listOf(x) + (0 until n).map { prime(y, it) })
        val track = Track(x0, DoubleArray(n) { k -> starts.first { it.order == k }.value.real() }, run)
        if (track(x0 + 1e-3).isNaN() && track(x0 - 1e-3).isNaN()) throw MathError("CAN'T START FROM THERE")
        t.add("no formula here: followed step by step", "\"Runge–Kutta, with an error below 10\"^{-10}\" at each step\"", "${prime(y, n)}=${s(rhs.forget())}")
        val end = listOf(track(x0 + 10).isNaN() to 1, track(x0 - 10).isNaN() to -1).firstOrNull { it.first }?.second?.let { track.reach(it) }
        return OdeAnswer(emptyList(), if (end != null && kotlin.math.abs(end - x0) < 10) "STOPS OR BLOWS UP NEAR $x = ${Digits.of(if (kotlin.math.abs(end) < 1e-6) 0.0 else java.math.BigDecimal(end).round(java.math.MathContext(4)).toDouble())}" else "BY NUMBERS: THERE IS NO FORMULA", track)
    }
}

/** The solution of y⁽ⁿ⁾ = f(x, y, y′…) from one point on, both ways; worked out as far as it is asked for. */
class Track(private val x0: Double, private val from: DoubleArray, private val f: Real) {
    val start get() = x0
    private class Node(val x: Double, val y: DoubleArray, val h: Double)
    private val sides = arrayOf(arrayListOf(Node(x0, from, 1e-3)), arrayListOf(Node(x0, from, -1e-3)))
    private val ends = arrayOf<Double?>(null, null)

    private fun slope(x: Double, y: DoubleArray): DoubleArray {
        val v = DoubleArray(y.size + 1); v[0] = x; y.copyInto(v, 1)
        return DoubleArray(y.size) { if (it < y.size - 1) y[it + 1] else f(*v) }
    }

    /** One Dormand–Prince step: where it lands and how far off it may be. */
    private fun step(x: Double, y: DoubleArray, h: Double): Pair<DoubleArray, Double> {
        val k = ArrayList<DoubleArray>(7)
        for (i in 0..6) {
            val p = DoubleArray(y.size) { c -> var s = y[c]; for (j in 0 until i) s += h * A[i][j] * k[j][c]; s }
            k += slope(x + C[i] * h, p)
        }
        val out = DoubleArray(y.size) { c -> var s = y[c]; for (j in 0..5) s += h * A[6][j] * k[j][c]; s }
        var worst = 0.0
        for (c in y.indices) { var e = 0.0; for (j in 0..6) e += h * D[j] * k[j][c]; worst = maxOf(worst, kotlin.math.abs(e) / (1e-12 + 1e-10 * maxOf(kotlin.math.abs(y[c]), kotlin.math.abs(out[c])))) }
        return out to if (out.any { !it.isFinite() } || worst.isNaN()) Double.POSITIVE_INFINITY else worst
    }

    /** Where the solution stops going up ([side] 1) or down (−1), if it is known to. */
    fun reach(side: Int): Double? = ends[if (side > 0) 0 else 1]

    /** y(x), NaN past the end of the solution. */
    @Synchronized operator fun invoke(x: Double): Double = at(x)?.get(0) ?: Double.NaN

    @Synchronized fun at(x: Double): DoubleArray? {
        val s = if (x >= x0) 0 else 1
        val dir = if (s == 0) 1.0 else -1.0
        val list = sides[s]
        while (dir * (x - list.last().x) > 0) {
            // As far as it is worth going: whatever turns faster and faster has to stop somewhere.
            if (ends[s] != null || list.size > 20_000) return null
            val n = list.last()
            var h = n.h
            while (true) {
                val (y, err) = step(n.x, n.y, h)
                if (err <= 1) {
                    if (y.any { kotlin.math.abs(it) > 1e12 }) { ends[s] = n.x + h; return null }
                    list += Node(n.x + h, y, dir * minOf(kotlin.math.abs(h) * minOf(4.0, .9 * Math.pow(maxOf(err, 1e-10), -.2)), 1.0))
                    break
                }
                h *= if (err.isInfinite()) .25 else maxOf(.1, .9 * Math.pow(err, -.2))
                if (kotlin.math.abs(h) < 1e-11 * (1 + kotlin.math.abs(n.x))) { ends[s] = n.x; return null }
            }
        }
        // The last node before x, and one shorter step from there.
        var lo = 0; var hi = list.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (dir * (x - list[m].x) >= 0) lo = m else hi = m - 1 }
        val n = list[lo]
        return if (n.x == x) n.y else step(n.x, n.y, x - n.x).first
    }

    private companion object {
        val C = doubleArrayOf(0.0, .2, .3, .8, 8.0 / 9, 1.0, 1.0)
        val A = arrayOf(
            doubleArrayOf(), doubleArrayOf(.2), doubleArrayOf(3.0 / 40, 9.0 / 40), doubleArrayOf(44.0 / 45, -56.0 / 15, 32.0 / 9),
            doubleArrayOf(19372.0 / 6561, -25360.0 / 2187, 64448.0 / 6561, -212.0 / 729),
            doubleArrayOf(9017.0 / 3168, -355.0 / 33, 46732.0 / 5247, 49.0 / 176, -5103.0 / 18656),
            doubleArrayOf(35.0 / 384, 0.0, 500.0 / 1113, 125.0 / 192, -2187.0 / 6784, 11.0 / 84),
        )
        val D = doubleArrayOf(71.0 / 57600, 0.0, -71.0 / 16695, 71.0 / 1920, -17253.0 / 339200, 22.0 / 525, -1.0 / 40)
    }
}
