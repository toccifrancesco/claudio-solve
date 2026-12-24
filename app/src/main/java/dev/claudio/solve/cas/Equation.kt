package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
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
import dev.claudio.solve.math.REAL_VALUED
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
import dev.claudio.solve.math.parts
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.split
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus
import java.math.BigDecimal
import java.math.MathContext

/** A solution; [approx] when it is only a number, found by iteration. */
class Root(val value: Expr, val approx: Boolean = false)
class Solutions(val roots: List<Root>, val note: String? = null)

fun approximate(x: Double): Num = Num(Rat.of(BigDecimal(x).round(MathContext(14))))
fun approximate(z: Cx): Num = if (z.isReal) approximate(z.re) else Num(approximate(z.re).re, approximate(z.im).re)

fun solveEquation(left: Expr, right: Expr, x: String, t: Trace): Solutions {
    if (left is Mat || right is Mat) throw MathError("SOLVE VECTORS ONE ROW AT A TIME")
    val f = simplify(left - right)
    if (!f.has(x)) return Solutions(emptyList(), if (isZero(f)) "TRUE FOR EVERY $x" else "NO SOLUTION")
    if (!(right is Num && right.isZero && f == left)) t.add("everything on one side", null, "${s(f)}=0")
    return EquationSolver(x, t, Letters.fresh(f.symbols() + x, "k", "n", "m")).run(left - right, f)
}

/** [K] stands for any whole number in the solutions of periodic equations. An unknown declared complex gets all its solutions, a real one the real ones (and the complex roots of polynomials). */
private class EquationSolver(private val x: String, private val t: Trace, private val K: String) {
    private val X = Sym(x)
    private val complex = Letters.isComplex(x)
    private var note: String? = null
    private var polynomial = false

    fun run(original: Expr, f: Expr): Solutions {
        if (complex && f.nodes().any { it is Fn && (it.f in REAL_VALUED || it.f == F.CONJ) && it.has(x) }) return inParts(original, f)
        val found = find(f, 0) ?: if (complex) complexNumeric(f) else numeric(f)
        val others = f.symbols() - x
        val real = if (polynomial || complex) found else found.filter { r -> isRealValue(r.value) }
        val good = real.filter { fits(original, it) }
        if (good.size < real.size) t.add("check", null, *real.filter { it !in good }.map { "$x=${s(it.value)} ≠" }.toTypedArray())
        val distinct = good.distinctBy { it.value }.let { rs ->
            if (others.isNotEmpty() || rs.any { it.value.has(K) }) rs
            else rs.sortedWith(compareBy({ kotlin.math.abs(it.value.numeric().im) > 1e-12 }, { it.value.numeric().re }, { it.value.numeric().im }))
        }
        if (distinct.isEmpty()) note = if (found.isNotEmpty() && real.isEmpty()) "NO REAL SOLUTION" else note ?: "NO SOLUTION"
        else if (distinct.any { it.value.has(K) }) note = "$K IS ANY WHOLE NUMBER"
        return Solutions(distinct, note)
    }

    private fun isRealValue(e: Expr): Boolean {
        val names = e.symbols()
        if (names.any { it != K }) return true
        return runCatching { e.numeric(mapOf(K to Cx(1.0))) }.getOrNull()?.let { kotlin.math.abs(it.im) <= 1e-9 * (1 + it.mod) } ?: false
    }

    /** Squaring and clearing denominators can invent solutions; put each one back in. */
    private fun fits(f: Expr, r: Root): Boolean {
        if ((f.symbols() - x).isNotEmpty() || r.value.symbols().any { it != K }) return true
        return try {
            val v = r.value.numeric(mapOf(K to Cx(1.0)))
            val at = { z: Cx -> f.numeric(mapOf(x to z)) }
            val y = at(v)
            // Compare with how fast the function moves around there.
            val h = 1e-5 * (1 + v.mod)
            val scale = maxOf((at(v + Cx(h)) - y).mod, (at(v - Cx(h)) - y).mod)
            y.mod.isFinite() && y.mod <= maxOf(1e-9, scale * 1e-2)
        } catch (e: OutOfTime) { throw e } catch (_: MathError) { false }
    }

    private fun find(f: Expr, depth: Int): List<Root>? {
        if (depth > 6) return null
        if (!f.has(x)) return emptyList()
        coeffs(f, x)?.let { return polynomial(f, it, depth) }
        val (n, d) = together(f)
        if (d.has(x)) {
            t.add("clear the denominators", "\\f{P}{Q}=0  →  P=0", "${s(n)}=0")
            return find(simplify(n), depth + 1)
        }
        if (f is Prod || n is Prod) {
            val parts = ((if (f is Prod) f else n) as Prod).factors.filter { it.has(x) }
            if (parts.size > 1) {
                t.add("a product is zero when one factor is", "a b=0  →  a=0,  b=0", *parts.map { "${s(it)}=0" }.toTypedArray())
                return parts.flatMap { find(it, depth + 1) ?: return null }
            }
        }
        for (way in listOf(::isolate, ::mergeLogs, ::newUnknown, ::removeRoot, ::sameWave, ::halfAngle, ::doubleAngle)) {
            t.attempt { way(f, depth) }?.let { return it }
        }
        return null
    }

    // ---- polynomials ----

    private fun polynomial(f: Expr, c: List<Expr>, depth: Int): List<Root>? {
        if (depth == 0) polynomial = true
        when (c.size) {
            2 -> {
                val r = simplify(-c[0] / c[1])
                t.add("linear equation", "a x+b=0  →  x=-\\f{b}{a}", "$x=${s(r)}")
                return listOf(Root(r))
            }
            3 -> return quadratic(c[2], c[1], c[0])
        }
        val p = Poly.of(f, x)
        if (p == null) {
            // a·xⁿ = b with letters.
            if (c.drop(1).dropLast(1).all(::isZero)) return power(c.size - 1, simplify(-c[0] / c.last()))
            evenQuartic(c)?.let { return it }
            if (!c.all { it.isConst() }) return null
            return polyRoots(c.map { it.numeric() }).map { Root(approximate(it), approx = true) }.also {
                t.add("no simple formula: roots found by iteration", null, *it.map { r -> "$x≈${digits(r.value)}" }.toTypedArray())
            }
        }
        val (_, factors) = p.factor()
        if (factors.size > 1 || factors.any { it.second > 1 }) {
            t.add("factor", null, "${factors.joinToString("") { (q, m) -> if (q.degree == 1 && q[0].isZero) (if (m > 1) "$x^{$m}" else x) + " " else "(${s(q.expr(X))})" + if (m > 1) "^{$m}" else "" }}=0")
        }
        return factors.flatMap { (q, _) ->
            val qc = q.c.map { Num(it) }
            when {
                q.degree == 1 -> listOf(Root(-qc[0])).also { t.add("root", null, "$x=${s(it[0].value)}") }
                q.degree == 2 -> quadratic(qc[2], qc[1], qc[0])
                q.c.drop(1).dropLast(1).all { it.isZero } -> power(q.degree, -qc[0])
                else -> evenQuartic(qc) ?: q.numericRoots().map { Root(approximate(it), approx = true) }.also {
                    t.add("no simple formula: roots found by iteration", null, *it.map { r -> "$x≈${digits(r.value)}" }.toTypedArray())
                }
            }
        }
    }

    private fun quadratic(a: Expr, b: Expr, c: Expr): List<Root> {
        val d = simplify(b * b - Num.of(4) * a * c)
        val r = perfectRoot(d)
        val roots = if (isZero(d)) listOf(-b / (Num.TWO * a)) else listOf((-b - r) / (Num.TWO * a), (-b + r) / (Num.TWO * a))
        val shown = roots.map(::simplify)
        t.add("quadratic formula", "a x^{2}+b x+c=0  →  x=\\f{-b±\\s{b^{2}-4a c}}{2a}",
            listOf("a" to a, "b" to b, "c" to c).filter { (n, v) -> s(v) != n }.joinToString(",  ") { (n, v) -> "$n=${s(v)}" }, if (d.symbols().isEmpty()) "b^{2}-4a c=${s(d)}" else "", shown.joinToString(",  ") { "$x=${s(it)}" })
        return shown.map { Root(it) }
    }

    private fun evenQuartic(c: List<Expr>): List<Root>? {
        if (c.size != 5 || !isZero(c[1]) || !isZero(c[3])) return null
        t.add("only even powers", null, "u=$x^{2}", "${s(fromCoeffs(listOf(c[0], c[2], c[4]), Sym("u")))}=0")
        return quadratic(c[4], c[2], c[0]).flatMap { r -> perfectRoot(r.value).let { listOf(Root(simplify(-it)), Root(simplify(it))) } }
    }

    /** xⁿ = c: one root, turned n times around the circle. */
    private fun power(n: Int, c: Expr): List<Root> {
        val k = Num.of(1, n.toLong())
        if (c.isConst() && !c.isRealExpr()) {
            val size = pow(fn(F.ABS, c), k)
            val turn = fn(F.ARG, c)
            t.add("n-th roots", "z^{n}=r e^{i φ}  →  z=\\r{n}{r}e^{i\\f{φ+2πk}{n}}", "$x^{$n}=${s(c)}", "r=${s(fn(F.ABS, c))},  φ=${s(turn)}")
            return (0 until n).map { j ->
                val angle = simplify((turn + Num.of(2L * j) * Pi) * k)
                val way = fn(F.COS, angle) + Num.I * fn(F.SIN, angle)
                if (way.nodes().any { it is Fn }) Root(approximate((size * way).numeric()), approx = true) else Root(simplify(expand(size * way)))
            }
        }
        val negative = (-c).isPositive()
        val r = pow(if (negative) -c else c, k)
        t.add("n-th roots", "x^{n}=c  →  x=\\r{n}{c}e^{i\\f{2πk}{n}}", "$x^{$n}=${s(c)}")
        return (0 until n).map { j ->
            val angle = Num.of(2L * j + (if (negative) 1 else 0), n.toLong()) * Pi
            val turn = fn(F.COS, angle) + Num.I * fn(F.SIN, angle)
            val exact = simplify(expand(r * turn))
            if (turn.nodes().any { it is Fn } && c.isConst()) Root(approximate((r * turn).numeric()), approx = true) else Root(exact)
        }
    }

    /** √(4a²) = 2a, √(a²−2ab+b²) = a−b. */
    private fun perfectRoot(d: Expr): Expr {
        if (d is Pow && d.exp == Num.TWO) return d.base
        if (d is Prod && d.factors.all { it.isNonNegative() }) return prod(d.factors.map { if (it is Pow && it.exp == Num.TWO) it.base else sqrt(it) })
        for (v in d.symbols()) {
            val c = coeffs(d, v, 2)?.takeIf { it.size == 3 } ?: continue
            if (isZero(expand(c[1] * c[1] - Num.of(4) * c[0] * c[2]))) {
                val a = perfectRoot(c[2])
                return expand(a * Sym(v) + c[1] / (Num.TWO * a))
            }
        }
        // √(4ω²(ζ²−1)) is 2ω√(ζ²−1); the sign of ω doesn't matter, both roots are taken anyway.
        if (d.symbols().isNotEmpty()) {
            val pulled = pullCommon(expand(d)).let { (it as? Prod)?.factors ?: listOf(it) }
            // What the numbers in the brackets have in common goes out too.
            var c = pulled.filterIsInstance<Num>().firstOrNull()?.takeIf { it.isReal } ?: Num.ONE
            val fs = pulled.map { f ->
                val ks = (f as? Sum)?.terms?.map { it.split().first } ?: return@map f
                if (ks.any { !it.isReal || !it.re.isInt }) return@map f
                val g = ks.fold(java.math.BigInteger.ZERO) { a, k -> a.gcd(k.re.n) }
                val square = (1..12).last { g.mod(java.math.BigInteger.valueOf(it.toLong() * it)).signum() == 0 }.let { Num.of(it.toLong() * it) }
                c = Num(c.re * square.re)
                expand(f / square)
            }
            val (squares, rest) = fs.filter { it !is Num }.partition { it is Pow && it.exp is Num && it.exp.isReal && (it.exp.re / Rat.of(2)).isInt }
            if (squares.isNotEmpty() || !c.isOne) return sqrt(Num(c.re.abs())) * prod(squares.map { pow((it as Pow).base, it.exp / Num.TWO) }) * sqrt(if (c.re.sign < 0) -prod(rest) else prod(rest))
        }
        return sqrt(d)
    }

    // ---- undoing one thing at a time ----

    private fun count(e: Expr): Int = e.nodes().count { it == X }

    private fun isolate(f: Expr, depth: Int): List<Root>? {
        if (count(f) != 1) return null
        return undo(f, Num.ZERO)
    }

    /** Solves l = r where x appears once, inside l. */
    private fun undo(l: Expr, r: Expr): List<Root>? {
        fun step(title: String, formula: String?, vararg next: Pair<Expr, Expr>): List<Root>? {
            t.add(title, formula, *next.map { (a, b) -> "${s(a)}=${s(b)}" }.toTypedArray())
            return next.flatMap { (a, b) -> undo(a, b) ?: return null }
        }
        val k = Sym(K, whole = true)
        val lap = if (complex) Num.TWO * Pi * Num.I * k else Num.ZERO
        when (l) {
            // iπ+2πik rather than π(i+2ik).
            X -> return listOf(Root(simplify(r).let { if (complex && it.has(K)) expand(it) else it }))
            is Sum -> {
                val (w, c) = l.terms.partition { it.has(x) }
                if (w.size != 1) return null
                return undo(w[0], simplify(r - sum(c)))
            }
            is Prod -> {
                val (w, c) = l.factors.partition { it.has(x) }
                if (w.size != 1) return null
                val v = simplify(r / prod(c))
                return undo(w[0], v)
            }
            is Pow -> {
                if (!l.exp.has(x)) {
                    val n = l.exp as? Num ?: return step("take the root", null, l.base to simplify(pow(r, Num.ONE / l.exp)))
                    if (!n.isReal) return null
                    if (n.re.sign < 0) { if (isZero(r)) return emptyList(); return undo(pow(l.base, -n), simplify(Num.ONE / r)) }
                    if (!n.re.isInt) return step("raise both sides", "\\r{n}{a}=b  →  a=b^{n}", l.base to simplify(pow(r, Num.ONE / n)))
                    val even = !n.re.n.testBit(0)
                    if (isZero(r)) return step("take the root", null, l.base to Num.ZERO)
                    if (complex && n.re > Rat.of(2)) return power(n.re.intOrNull()?.takeIf { it <= 40 } ?: return null, r).flatMap { undo(l.base, it.value) ?: return null }
                    val root = dev.claudio.solve.math.nthRoot(n, r)
                    return if (even) step("take the root", "a^{2}=b  →  a=±\\s{b}", l.base to -root, l.base to root)
                    else step("take the root", "a^{3}=b  →  a=\\r{3}{b}", l.base to root)
                }
                if (l.base.has(x) || isZero(r)) return if (l.base.has(x)) null else emptyList()
                return if (l.base == E) step("take the logarithm", if (complex) "e^{a}=b  →  a=ln(b)+2πk i" else "e^{a}=b  →  a=ln(b)", l.exp to simplify(fn(F.LN, r)) + lap)
                else step("take the logarithm", if (complex) "c^{a}=b  →  a=\\f{ln(b)+2πk i}{ln(c)}" else "c^{a}=b  →  a=\\f{ln(b)}{ln(c)}", l.exp to simplify(dev.claudio.solve.math.log(l.base, r)) + lap / fn(F.LN, l.base))
            }
            is Fn -> {
                val u = l.arg
                val turn = Num.TWO * Pi * k
                val c = if (r.isConst()) runCatching { r.numeric() }.getOrNull()?.takeIf { kotlin.math.abs(it.im) < 1e-12 }?.re else 0.0
                return when (l.f) {
                    F.SIN, F.COS -> {
                        if (!complex && (c == null || kotlin.math.abs(c) > 1 + 1e-12)) { t.add("sine and cosine stay between −1 and 1", null, "${s(l)}=${s(r)}"); note = "NO REAL SOLUTION"; return emptyList() }
                        val a = simplify(fn(if (l.f == F.SIN) F.ASIN else F.ACOS, r))
                        if (l.f == F.SIN) {
                            if (isZero(r)) step("undo the sine", "sin(a)=0  →  a=πk", u to Pi * k)
                            else if (c != null && kotlin.math.abs(c) == 1.0) step("undo the sine", null, u to a + turn)
                            else step("undo the sine", "sin(a)=b  →  a=asin(b)+2πk,  a=π-asin(b)+2πk", u to a + turn, u to simplify(Pi - a) + turn)
                        } else {
                            if (isZero(r)) step("undo the cosine", "cos(a)=0  →  a=\\f{π}{2}+πk", u to Pi / Num.TWO + Pi * k)
                            else if (c != null && kotlin.math.abs(c) == 1.0) step("undo the cosine", null, u to a + turn)
                            else step("undo the cosine", "cos(a)=b  →  a=±acos(b)+2πk", u to a + turn, u to -a + turn)
                        }
                    }
                    F.TAN -> step("undo the tangent", "tan(a)=b  →  a=atan(b)+πk", u to simplify(fn(F.ATAN, r)) + Pi * k)
                    F.LN -> step("undo the logarithm", "ln(a)=b  →  a=e^{b}", u to simplify(pow(E, r)))
                    F.ABS -> if (c != null && c < 0) emptyList() else step("absolute value", "\\a{a}=b  →  a=±b", u to -r, u to r)
                    F.COSH -> if (complex) step("undo the function", "cosh(a)=b  →  a=±acosh(b)+2πk i", u to -fn(F.ACOSH, r) + lap, u to fn(F.ACOSH, r) + lap) else step("undo the function", "cosh(a)=b  →  a=±acosh(b)", u to -fn(F.ACOSH, r), u to fn(F.ACOSH, r))
                    F.ASIN -> step("undo the function", null, u to fn(F.SIN, r))
                    F.ACOS -> step("undo the function", null, u to fn(F.COS, r))
                    F.ATAN -> step("undo the function", null, u to fn(F.TAN, r))
                    F.SINH -> if (complex) step("undo the function", "sinh(a)=b  →  a=asinh(b)+2πk i,  a=π i-asinh(b)+2πk i", u to fn(F.ASINH, r) + lap, u to Pi * Num.I - fn(F.ASINH, r) + lap) else step("undo the function", null, u to fn(F.ASINH, r))
                    F.TANH -> if (complex) step("undo the function", "tanh(a)=b  →  a=atanh(b)+πk i", u to fn(F.ATANH, r) + lap / Num.TWO) else step("undo the function", null, u to fn(F.ATANH, r))
                    F.ASINH -> step("undo the function", null, u to fn(F.SINH, r))
                    F.ACOSH -> step("undo the function", null, u to fn(F.COSH, r))
                    F.ATANH -> step("undo the function", null, u to fn(F.TANH, r))
                    else -> null
                }
            }
            else -> return null
        }
    }

    // ---- bringing x together ----

    /** ln a + ln b = c → ab = e^c */
    private fun mergeLogs(f: Expr, depth: Int): List<Root>? {
        val (w, c) = ((f as? Sum)?.terms ?: return null).partition { it.has(x) }
        if (w.size < 2) return null
        val parts = w.map { term ->
            val (k, l) = term.let { if (it is Prod) prod(it.factors.filter { g -> !(g is Fn && g.f == F.LN && g.has(x)) }) to it.factors.firstOrNull { g -> g is Fn && g.f == F.LN && g.has(x) } else Num.ONE to it }
            if (l !is Fn || l.f != F.LN || k.has(x)) return null
            l.arg to k
        }
        // A shared factor (as in log₁₀) divides away first.
        val k0 = parts[0].second
        val powers = parts.map { (u, k) -> u to (simplify(k / k0) as? Num ?: return null) }
        val joined = prod(powers.map { (u, k) -> pow(u, k) })
        val right = simplify(pow(E, simplify(-sum(c) / k0)))
        t.add("join the logarithms", "ln(a)+ln(b)=ln(a b)", "${s(joined)}=${s(right)}")
        return find(simplify(joined - right), depth + 1)
    }

    /** A polynomial in e^x, sin x, ln x, √x...: solve for that, then for x. */
    private fun newUnknown(f: Expr, depth: Int): List<Root>? {
        val name = Letters.fresh(f.symbols() + x, "u", "v", "w")
        return Letters.alsoComplex(name, complex) { newUnknown(f, depth, Sym(name)) }
    }

    private fun newUnknown(f: Expr, depth: Int, u: Sym): List<Root>? {
        val candidates = f.nodes().filter { it.has(x) && it != X && (it is Fn || it is Pow) && it != f }.distinct().sortedBy(::score).toList()
        for (g in candidates) {
            val isExp = g is Pow && !g.base.has(x)
            for (form in listOf(f, sinToCos(f), cosToSin(f)).distinct()) {
                val h = expand(form).replace(g, if (isExp) Sym(u.name, positive = !complex) else u)
                if (h.has(x)) continue
                val (n, _) = together(h)
                val c = coeffs(n, u.name) ?: continue
                if (c.size < 2 || c.size == 2 && count(f) == 1) continue
                t.attempt {
                    t.add("new unknown", null, "${u.name}=${s(g)}", "${s(fromCoeffs(c, u))}=0")
                    val inner = EquationSolver(u.name, t, K)
                    val us = inner.find(fromCoeffs(c, u), depth + 1) ?: return@attempt null
                    val out = ArrayList<Root>()
                    for (r in us) {
                        if (!complex && r.value.isConst() && r.value.numeric().let { kotlin.math.abs(it.im) > 1e-9 * (1 + it.mod) }) continue
                        if (!complex && isExp && r.value.isConst() && r.value.numeric().re <= 0) continue
                        t.add("back to `$x`", null, "${s(g)}=${s(r.value)}")
                        val xs = if (count(g) == 1) undo(g, r.value) else find(simplify(g - r.value), depth + 1)
                        out += (xs ?: return@attempt null).map { Root(it.value, it.approx || r.approx) }
                    }
                    if (out.isEmpty()) note = if (complex) "NO SOLUTION" else "NO REAL SOLUTION"
                    out
                }?.let { return it }
            }
        }
        return null
    }

    /** One root alone on its side, then both sides squared. */
    private fun removeRoot(f: Expr, depth: Int): List<Root>? {
        val terms = (f as? Sum)?.terms ?: return null
        fun root(e: Expr) = ((e as? Prod)?.factors ?: listOf(e)).firstOrNull { it is Pow && it.has(x) && it.exp is Num && it.exp.isReal && !it.exp.re.isInt } as? Pow
        val term = terms.filter { root(it) != null }.maxByOrNull { score(it) } ?: return null
        val r = root(term)!!
        val k = simplify(term / r)
        if (k.has(x)) return null
        val n = Num(Rat.of((r.exp as Num).re.d, java.math.BigInteger.ONE))
        val other = simplify(-(f - term) / k)
        val next = simplify(expand(pow(r, n)) - expand(pow(other, n)))
        t.add("root alone, then raise both sides", "\\s{a}=b  →  a=b^{2}", "${s(r)}=${s(other)}", "${s(next)}=0")
        return find(next, depth + 1)
    }

    /** sin(2x) = cos(x): equal sines mean equal angles, or angles that add up to π. */
    private fun sameWave(f: Expr, depth: Int): List<Root>? {
        val terms = (f as? Sum)?.terms?.takeIf { it.size == 2 } ?: return null
        val waves = terms.map { e -> ((e as? Prod)?.factors ?: listOf(e)).singleOrNull { it is Fn && (it.f == F.SIN || it.f == F.COS) && it.has(x) } as? Fn ?: return null }
        val (p, q) = terms.zip(waves).map { (e, w) -> (e / w).also { if (it.has(x)) return null } }
        val same = if (isZero(p + q)) true else if (isZero(p - q)) false else return null
        fun sine(w: Fn) = if (w.f == F.SIN) w.arg else Pi / Num.TWO - w.arg
        val u = sine(waves[0])
        val v = if (same) sine(waves[1]) else -sine(waves[1])
        if (linear(u, x) == null || linear(v, x) == null) return null
        val turn = Num.TWO * Pi * Sym(K, whole = true)
        t.add("two sines are equal", "sin(u)=sin(v)  →  u=v+2πk,  u=π-v+2πk", "${s(expand(u))}=${s(expand(v + turn))}", "${s(expand(u))}=${s(expand(Pi - v + turn))}")
        return listOf(v, Pi - v).flatMap { r ->
            val (a, b) = linear(expand(u - r), x) ?: return@flatMap emptyList()
            // Every whole number, so the sign of k is ours to choose.
            listOf(Root(expand((if (a.isConst() && a.numeric().re < 0) -turn - b else turn - b) / a)))
        }
    }

    /** sin(2x) and cos(2x) in terms of x, when x is there on its own too. */
    private fun doubleAngle(f: Expr, depth: Int): List<Root>? {
        val waves = f.nodes().filter { it is Fn && (it.f == F.SIN || it.f == F.COS) && it.has(x) }.map { it as Fn }.distinct().toList()
        val double = waves.filter { w -> waves.any { isZero(w.arg - Num.TWO * it.arg) } }
        if (double.isEmpty()) return null
        for (sines in listOf(true, false)) {
            val g = double.fold(f) { e, w ->
                val h = w.arg / Num.TWO
                e.replace(w, if (w.f == F.SIN) Num.TWO * fn(F.SIN, h) * fn(F.COS, h) else if (sines) Num.ONE - Num.TWO * pow(fn(F.SIN, h), Num.TWO) else Num.TWO * pow(fn(F.COS, h), Num.TWO) - Num.ONE)
            }
            t.attempt {
                t.add("double angle", "sin(2x)=2sin(x)cos(x),  cos(2x)=1-2sin^{2}(x)=2cos^{2}(x)-1", "${s(g)}=0")
                find(pullCommon(expand(g)), depth + 1)
            }?.let { return it }
        }
        return null
    }

    /** a·sin x + b·cos x = c through t = tan(x/2). */
    private fun halfAngle(f: Expr, depth: Int): List<Root>? {
        val arg = f.nodes().filterIsInstance<Fn>().filter { it.has(x) }.map { it.arg }.distinct().toList().singleOrNull() ?: return null
        if (linear(arg, x) == null) return null
        val name = Letters.fresh(f.symbols() + x, "u", "v", "w")
        return Letters.alsoComplex(name, complex) { halfAngle(f, depth, arg, Sym(name)) }
    }

    private fun halfAngle(f: Expr, depth: Int, arg: Expr, T: Sym): List<Root>? {
        val v = T.name
        val b = Num.ONE + T * T
        val h = f.replace(fn(F.TAN, arg), fn(F.SIN, arg) / fn(F.COS, arg)).replace(fn(F.SIN, arg), Num.TWO * T / b).replace(fn(F.COS, arg), (Num.ONE - T * T) / b)
        if (h.has(x)) return null
        val (n, _) = together(h)
        val c = coeffs(n, v) ?: return null
        t.add("half-angle substitution", "$v=tan(\\f{x}{2}),  sin(x)=\\f{2$v}{1+$v^{2}},  cos(x)=\\f{1-$v^{2}}{1+$v^{2}}", "${s(fromCoeffs(c, T))}=0")
        val us = EquationSolver(v, t, K).find(fromCoeffs(c, T), depth + 1) ?: return null
        val out = us.filter { complex || !it.value.isConst() || kotlin.math.abs(it.value.numeric().im) < 1e-9 }
            .flatMap { r -> (undo(arg, simplify(Num.TWO * fn(F.ATAN, r.value)) + Num.TWO * Pi * Sym(K, whole = true)) ?: return null).map { Root(it.value, r.approx) } }.toMutableList()
        // tan(x/2) never reaches x = π.
        if (isZero(f.replace(arg, Pi))) out += undo(arg, Pi + Num.TWO * Pi * Sym(K, whole = true)) ?: return null
        return out
    }

    // ---- numbers only ----

    private fun numeric(f: Expr): List<Root> {
        if ((f.symbols() - x).isNotEmpty()) throw MathError("NO FORMULA FOUND FOR $x")
        val g = { v: Double ->
            try { f.numeric(mapOf(x to Cx(v))).let { if (kotlin.math.abs(it.im) > 1e-9 * (1 + it.mod)) Double.NaN else it.re } }
            catch (e: OutOfTime) { throw e } catch (_: MathError) { Double.NaN }
        }
        val found = (Roots.scan(g, -100.0003, 100.0007, 8000)).distinct()
        if (found.isEmpty()) { note = "NO SOLUTION FOUND"; return emptyList() }
        val near = found.sortedBy { kotlin.math.abs(it) }.take(8).sorted()
            // 0 rather than 10⁻⁸, when 0 does at least as well.
            .map { r -> (Math.rint(r * 1e6) / 1e6).let { q -> if (Math.abs(q - r) < 2e-7 && kotlin.math.abs(g(q)) <= kotlin.math.abs(g(r))) q else r } }
        t.add("no formula for this one: searched numerically from −100 to 100", null, *near.map { "$x≈${digits(approximate(it))}" }.toTypedArray())
        if (found.size > near.size) note = "${near.size} OF ${found.size} FOUND IN −100…100"
        return near.map { Root(approximate(it), approx = true) }
    }

    /** z = x + iy turns conj(z), Re(z), |z| into two equations between real numbers. */
    private fun inParts(original: Expr, f: Expr): Solutions {
        val taken = f.symbols() + x
        val p = Letters.fresh(taken, "x", "y", "u", "v")
        val q = Letters.fresh(taken + p, "y", "u", "v", "w")
        val (re, im) = expand(f.at(x, Sym(p) + Num.I * Sym(q))).parts()?.let { (a, b) -> simplify(a) to simplify(b) } ?: throw MathError("NO FORMULA FOUND FOR $x")
        t.add("real and imaginary part", "$x=$p+i $q", "${s(re)}=0", "${s(im)}=0")
        if (isZero(re) || isZero(im)) return alone(if (isZero(re)) im else re, p, q, t)
        val found = solveSystem(listOf(re, im), t, listOf(p, q))
        if (found.note?.startsWith("ENDLESS") == true) return Solutions(emptyList(), "ENDLESS SOLUTIONS: A LINE IN THE COMPLEX PLANE")
        val roots = found.sets.filter { set -> set.all { isRealValue(it.value) } }.map { set ->
            Root(simplify(set[0].value + Num.I * set[1].value), set.any { it.approx })
        }.filter { fits(original, it) }.distinctBy { it.value }
        if (roots.isNotEmpty()) t.add("back to `$x`", null, *roots.map { "$x=${s(it.value)}" }.toTypedArray())
        return Solutions(roots, if (roots.isEmpty()) "NO SOLUTION" else null)
    }

    /** One real equation for two real unknowns: a curve, unless it never gets to zero or only touches it. */
    private fun alone(g: Expr, p: String, q: String, t: Trace): Solutions {
        val curve = Solutions(emptyList(), "ENDLESS SOLUTIONS: A CURVE IN THE COMPLEX PLANE")
        if ((g.symbols() - p - q).isNotEmpty()) return curve
        val zeros = mutableListOf<Pair<Int, Int>>()
        var below = false; var above = false
        for (a in -40..40) for (b in -40..40) {
            val y = try { g.numeric(mapOf(p to Cx(a / 4.0), q to Cx(b / 4.0))).re } catch (e: OutOfTime) { throw e } catch (_: MathError) { continue }
            if (Math.abs(y) < 1e-12) zeros += a to b else if (y < 0) below = true else if (y > 0) above = true
        }
        if (below && above) return curve
        val roots = zeros.map { (a, b) -> Root(Num(Rat.of(a.toLong(), 4), Rat.of(b.toLong(), 4))) }
        if (roots.isEmpty()) return Solutions(emptyList(), "NO SOLUTION FOUND")
        if (roots.size > 4) return curve
        t.add("a sum of squares is zero only where each one is", null, *roots.map { "$x=${s(it.value)}" }.toTypedArray())
        return Solutions(roots)
    }

    /** Newton's method from a grid of starting points around 0, for a complex unknown. */
    private fun complexNumeric(f: Expr): List<Root> {
        if ((f.symbols() - x).isNotEmpty()) throw MathError("NO FORMULA FOUND FOR $x")
        val g = { z: Cx -> try { f.numeric(mapOf(x to z)) } catch (e: OutOfTime) { throw e } catch (_: MathError) { Cx(Double.NaN) } }
        val found = mutableListOf<Cx>()
        for (a in -8..8) for (b in -8..8) {
            var z = Cx(a * 1.25 + .013, b * 1.25 + .017)
            for (n in 0 until 40) {
                val y = g(z)
                val h = 1e-6 * (1 + z.mod)
                val slope = (g(z + Cx(h)) - g(z - Cx(h))) / Cx(2 * h)
                val next = z - y / slope
                if (!next.mod.isFinite() || next.mod > 40) break
                val done = (next - z).mod < 1e-13 * (1 + z.mod)
                z = next
                if (done) {
                    if (g(z).mod < 1e-9 * (1 + slope.mod) && found.none { (it - z).mod < 1e-6 }) found += z
                    break
                }
            }
        }
        val near = found.sortedWith(compareBy({ Math.rint(it.mod * 1e6) }, { it.im })).take(8).map { if (kotlin.math.abs(it.im) < 1e-11) Cx(it.re) else if (kotlin.math.abs(it.re) < 1e-11) Cx(0.0, it.im) else it }
        if (near.isEmpty()) { note = "NO SOLUTION FOUND"; return emptyList() }
        t.add("no formula for this one: searched numerically around 0", null, *near.map { "$x≈${digits(approximate(it))}" }.toTypedArray())
        note = "THE ${near.size} NEAREST TO 0 THAT WERE FOUND"
        return near.map { Root(approximate(it), approx = true) }
    }

    private fun digits(e: Expr): String {
        fun cut(x: Double) = if (x == 0.0) 0.0 else BigDecimal(x).round(MathContext(8)).toDouble()
        return e.numeric().let { Digits.of(Cx(cut(it.re), cut(it.im))) }
    }
}

// ---- systems ----

class SystemSolutions(val unknowns: List<String>, val sets: List<List<Root>>, val note: String?)

/** [wanted] are the unknowns to look for first; the other letters are data once there are enough unknowns. */
fun solveSystem(equations: List<Expr>, t: Trace, wanted: List<String> = emptyList()): SystemSolutions {
    val fs = equations.map(::simplify)
    val all = fs.flatMap { it.symbols() }.distinct().let { seen -> sum(seen.map { Sym(it) }).symbols() }
    val unknowns = (wanted.filter { it in all } + all).distinct().take(fs.size).let { u -> all.filter { it in u } }
    if (unknowns.isEmpty()) return SystemSolutions(unknowns, emptyList(), if (fs.all(::isZero)) "ALWAYS TRUE" else "NO SOLUTION")
    linearRows(fs, unknowns)?.let { return eliminate(it, unknowns, t) }
    if (unknowns.size < fs.size) return SystemSolutions(unknowns, emptyList(), "MORE EQUATIONS THAN UNKNOWNS")
    val sets = substitute(fs, unknowns, t, 0)
    val good = sets.filter { set ->
        val v = unknowns.zip(set).toMap()
        set.any { it.value.symbols().isNotEmpty() } || fs.all { f ->
            runCatching { f.numeric(v.mapValues { it.value.value.numeric() }).mod < 1e-6 * (1 + f.symbols().maxOf { n -> v.getValue(n).value.numeric().mod }.let { it * it }) }.getOrDefault(false)
        }
    }.distinctBy { set -> set.map { it.value } }
    return SystemSolutions(unknowns, good, if (good.isEmpty()) "NO SOLUTION" else null)
}

/** One row of numbers per equation, or null if it isn't linear. */
private fun linearRows(fs: List<Expr>, names: List<String>): List<MutableList<Expr>>? = fs.map { f ->
    val row = MutableList<Expr>(names.size + 1) { Num.ZERO }
    var rest = expand(f)
    names.forEachIndexed { i, n ->
        val c = coeffs(rest, n, 1) ?: return null
        val a = c.getOrElse(1) { Num.ZERO }
        if (names.any { a.has(it) }) return null
        row[i] = a
        rest = c[0]
    }
    row[names.size] = simplify(-rest)
    row
}

private fun table(rows: List<List<Expr>>) = "\\m${rows.size}x${rows[0].size}" + rows.joinToString("") { r -> r.joinToString("") { "{${s(it)}}" } }

private fun eliminate(m: List<MutableList<Expr>>, names: List<String>, t: Trace): SystemSolutions {
    val rows = m.toMutableList()
    val n = names.size
    t.add("write the coefficients as a table", null, table(rows))
    val pivots = mutableListOf<Int>()
    for (c in 0 until n) {
        val r0 = pivots.size
        val p = (r0 until rows.size).firstOrNull { !isZero(rows[it][c]) } ?: continue
        rows[r0] = rows[p].also { rows[p] = rows[r0] }
        val k = rows[r0][c]
        for (j in c..n) rows[r0][j] = simplify(rows[r0][j] / k)
        for (r in rows.indices) if (r != r0 && !isZero(rows[r][c])) {
            val f = rows[r][c]
            for (j in c..n) rows[r][j] = simplify(rows[r][j] - f * rows[r0][j])
        }
        pivots += c
        t.add("clear the column of `${names[c]}`", null, table(rows))
    }
    if (rows.drop(pivots.size).any { !isZero(it[n]) }) return SystemSolutions(names, emptyList(), "NO SOLUTION")
    val set = names.indices.map { c ->
        val r = pivots.indexOf(c)
        if (r < 0) Root(Sym(names[c]))
        else Root(simplify(rows[r][n] - sum((0 until n).filter { it !in pivots }.map { rows[r][it] * Sym(names[it]) })))
    }
    val free = names.filterIndexed { i, _ -> i !in pivots }
    return SystemSolutions(names, listOf(set), if (free.isEmpty()) null else "ENDLESS SOLUTIONS: ${free.joinToString(", ")} FREE")
}

/** Solve the easiest equation for one unknown, put it into the others, repeat. */
private fun substitute(fs: List<Expr>, names: List<String>, t: Trace, depth: Int): List<List<Root>> {
    if (depth > 8) throw MathError("TOO COMPLEX")
    val live = fs.filter { f -> names.any { f.has(it) } }
    if (live.size < names.size) throw MathError(if (fs.any { !isZero(it) && it !in live }) "NO SOLUTION" else "ENDLESS SOLUTIONS")
    val (f, x) = live.flatMap { f -> names.filter { f.has(it) }.map { f to it } }.minBy { (f, n) ->
        val c = coeffs(f, n)
        val alone = names.none { it != n && f.has(it) }
        if (c == null) 1000 + score(f)
        else (if (alone) 0 else 20) + (c.size - 2) * 60 + score(c.last()) + (if (names.any { c.last().has(it) }) 25 else 0)
    }
    // y(2x+1) = 0 also holds for y = 0: where what multiplies x vanishes is a case of its own.
    val lead = coeffs(f, x)?.takeIf { it.size > 1 && names.any { n -> it.last().has(n) } }
    val aside = if (lead == null) emptyList() else {
        val left = simplify(fromCoeffs(lead.dropLast(1), Sym(x)))
        val more = listOf(simplify(lead.last())) + listOfNotNull(left.takeIf { !isZero(it) && simplify(it / lead.last()) !is Num })
        val side = Trace()
        val found = try { substitute(live.filter { it !== f } + more, names, side, depth + 1) }
            catch (e: OutOfTime) { throw e } catch (e: MathError) { if (e.message == "ENDLESS SOLUTIONS") throw e else emptyList() }
        if (found.isNotEmpty()) { t.add("first the case that would divide by zero", null, *more.map { "${s(it)}=0" }.toTypedArray()); t.steps += side.steps }
        found
    }
    return aside + substituteFor(f, x, live, names, t, depth)
}

private fun substituteFor(f: Expr, x: String, live: List<Expr>, names: List<String>, t: Trace, depth: Int): List<List<Root>> {
    val sub = Trace()
    val xs = solveEquation(f, Num.ZERO, x, sub).roots
    t.add("solve one equation for `$x`", null, "${s(f)}=0", *xs.map { "$x=${s(it.value)}" }.toTypedArray())
    val others = live.filter { it !== f }
    val rest = names - x
    if (rest.isEmpty()) return xs.filter { r -> r.approx || others.all { isZero(it.at(x, r.value)) } }.map { listOf(it) }
    return xs.flatMap { r ->
        val next = others.map { simplify(it.at(x, r.value)) }
        t.add("put `$x` in the others", null, *next.map { "${s(it)}=0" }.toTypedArray())
        try {
            substitute(next, rest, t, depth + 1).map { set ->
                var v = r.value
                rest.zip(set).forEach { (n, q) -> v = v.at(n, q.value) }
                val mine = Root(simplify(v), r.approx || set.any { it.approx })
                names.map { n -> if (n == x) mine else set[rest.indexOf(n)] }
            }
        } catch (e: OutOfTime) { throw e } catch (e: MathError) { if (xs.size == 1) throw e else emptyList() }
    }
}
