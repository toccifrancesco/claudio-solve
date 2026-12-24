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
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isComplexLettered
import dev.claudio.solve.math.isNonNegative
import dev.claudio.solve.math.isPositive
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.split
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** An antiderivative, checked by differentiating it back, or null when the rules don't reach it. */
fun integrate(f: Expr, x: String, t: Trace): Expr? {
    if (f is Mat) return Mat(f.rows, f.cols, f.cells.map { integrate(it, x, t) ?: return null })
    val g = simplify(f)
    if (g.nodes().any { it is Fn && it.has(x) && (it.f == F.STEP || it.f == F.ABS && g.nodes().any { n -> n is Fn && n.f == F.STEP } || it.isDelta(x)) }) return byPieces(g, x, t)
    val r = t.attempt { Integrator(t).run(g, x, 0) } ?: return null
    val out = tidy(r, x)
    val good = listOf(out, r).firstOrNull { sameValue(diff(it, x), f) } ?: return null
    return good
}

/** Between one step and the next as usual, and the pieces joined so that the area never jumps, but at an impulse. */
private fun byPieces(f: Expr, x: String, t: Trace): Expr? {
    val p = pieces(f, x)
    val each = p.values.map { v -> if (isZero(v)) Num.ZERO else integrate(simplify(v), x, Trace()) ?: return null }
    var out: Expr = each[0]
    for (k in p.cuts.indices) {
        val gap = each[k + 1] - each[k]
        out += simplify(gap - gap.at(x, p.cuts[k])) * fn(F.STEP, Sym(x) - p.cuts[k])
    }
    for (i in p.impulses) out += i.weight * fn(listOf(F.STEP, F.DELTA, F.DELTA1)[i.order], Sym(x) - i.at)
    t.add("piece by piece, from one step to the next", "\\i{f(x)u(x-a)}{x}=(F(x)-F(a))u(x-a),  \\i{δ(x-a)}{x}=u(x-a)", "\\i{${s(f)}}{$x}=${s(out)}")
    return out
}

/** Simplified, and without the constants that fall out of a substitution: they belong to C. */
private fun tidy(e: Expr, x: String): Expr {
    val s = simplify(e)
    return if (s is Sum) sum(s.terms.filter { it.has(x) }) else s
}

private fun two(k: Long) = Num.of(k)
private val HALF = Num.HALF

/** ln|u|, the antiderivative of u'/u; with complex letters it is ln(u). */
private fun lnAbs(u: Expr) = fn(F.LN, if (u.isComplexLettered()) u else fn(F.ABS, u))

/** A square root that comes out clean for a², taking letters as positive. */
internal fun cleanRoot(e: Expr): Expr = when {
    e is Pow && e.exp is Num && e.exp.isReal && e.exp.re.isInt && e.isNonNegative() -> pow(e.base, e.exp * HALF)
    e is Prod && e.factors.all { it.isNonNegative() } -> prod(e.factors.map(::cleanRoot))
    else -> sqrt(e)
}

private class Integrator(private val t: Trace) {
    private val seen = HashSet<String>()

    private fun fresh(g: Expr, x: String) = Letters.fresh(g.symbols() + x, "u", "v", "w")

    private fun I(f: Expr, x: String) = "\\i{${s(f)}}{$x}"

    fun run(f: Expr, x: String, depth: Int): Expr? {
        if (!f.has(x)) return f * Sym(x)
        if (depth > 9) return null
        // Numbers and other letters wait outside.
        val (moving, still) = ((f as? Prod)?.factors ?: listOf(f)).partition { it.has(x) }
        val c = prod(still)
        val g = prod(moving)
        if (!seen.add("$x:${g.key}")) return null
        try {
            return (find(g, x, depth) ?: return null).let { if (c is Num && c.isOne) it else c * it }
        } finally {
            seen.remove("$x:${g.key}")
        }
    }

    private fun find(g: Expr, x: String, depth: Int): Expr? {
        table(g, x)?.let { (title, formula, r) ->
            t.add(title, formula, "${I(g, x)}=${s(simplify(r))}")
            return r
        }
        if (g is Sum) t.attempt {
            t.add("split the sum", "\\i{f+g}{x}=\\i{f}{x}+\\i{g}{x}", g.terms.joinToString("+") { I(it, x) })
            val parts = ArrayList<Expr>()
            for (e in g.terms) parts += run(e, x, depth + 1) ?: return@attempt null
            sum(parts)
        }?.let { return it }
        for (rule in listOf(::rational, ::tangentPower, ::substitution, ::cyclic, ::byParts, ::trigPowers, ::radical, ::rootOut)) {
            t.attempt { rule(g, x, depth) }?.let { return it }
        }
        val wide = expand(g)
        if (wide != g && wide is Sum) t.attempt {
            t.add("expand", null, "${s(g)}=${s(wide)}")
            run(wide, x, depth + 1)
        }?.let { return it }
        return t.attempt { halfAngle(g, x, depth) }
    }

    // ---- known forms, with any ax+b inside ----

    private fun table(g: Expr, x: String): Triple<String, String, Expr>? {
        val std = "known form"
        fun lin(u: Expr) = linear(u, x)?.first
        if (g is Sym) return Triple("power rule", "\\i{x^{n}}{x}=\\f{x^{n+1}}{n+1}", pow(g, Num.TWO) / Num.TWO)
        if (g is Pow) {
            val u = g.base
            val n = g.exp
            if (!n.has(x)) {
                lin(u)?.let { a ->
                    return if (n is Num && n == Num.MINUS) Triple(std, "\\i{\\f{1}{x}}{x}=ln\\a{x}", lnAbs(u) / a)
                    else Triple("power rule", "\\i{x^{n}}{x}=\\f{x^{n+1}}{n+1}", pow(u, n + Num.ONE) / (a * (n + Num.ONE)))
                }
                if (u is Fn && n is Num) lin(u.arg)?.let { a ->
                    val v = u.arg
                    val (formula, r) = when {
                        u.f == F.COS && n == two(-2) -> "\\i{\\f{1}{cos^{2}(x)}}{x}=tan(x)" to fn(F.TAN, v)
                        u.f == F.SIN && n == two(-2) -> "\\i{\\f{1}{sin^{2}(x)}}{x}=-\\f{1}{tan(x)}" to -pow(fn(F.TAN, v), Num.MINUS)
                        u.f == F.COS && n == Num.MINUS -> "\\i{\\f{1}{cos(x)}}{x}=ln\\a{\\f{1+sin(x)}{cos(x)}}" to lnAbs((Num.ONE + fn(F.SIN, v)) / fn(F.COS, v))
                        u.f == F.SIN && n == Num.MINUS -> "\\i{\\f{1}{sin(x)}}{x}=ln\\a{tan(\\f{x}{2})}" to lnAbs(fn(F.TAN, v / Num.TWO))
                        u.f == F.TAN && n == Num.TWO -> "\\i{tan^{2}(x)}{x}=tan(x)-x" to fn(F.TAN, v) - v
                        u.f == F.TAN && n == Num.MINUS -> "\\i{\\f{1}{tan(x)}}{x}=ln\\a{sin(x)}" to lnAbs(fn(F.SIN, v))
                        u.f == F.COSH && n == two(-2) -> "\\i{\\f{1}{cosh^{2}(x)}}{x}=tanh(x)" to fn(F.TANH, v)
                        else -> return null
                    }
                    return Triple(std, formula, r / a)
                }
                if (n == Num.MINUS) quadratic(u, x)?.let { (a, b, c) ->
                    return Triple(std, inverseFormula(a, b, c), inverseQuadratic(a, b, c, x))
                }
                if (n == Num.of(-3, 2)) quadratic(u, x)?.let { (a, b, c) ->
                    val d = two(4) * a * c - b * b
                    if (!isZero(d)) return Triple(std, "\\i{\\f{1}{(x^{2}+a^{2})^{\\f{3}{2}}}}{x}=\\f{x}{a^{2}\\s{x^{2}+a^{2}}}",
                        two(2) * (two(2) * a * Sym(x) + b) / (d * sqrt(u)))
                }
            } else if (!u.has(x)) lin(n)?.let { a ->
                return if (u == E) Triple(std, "\\i{e^{a x}}{x}=\\f{e^{a x}}{a}", g / a)
                else Triple(std, "\\i{a^{x}}{x}=\\f{a^{x}}{ln(a)}", g / (a * fn(F.LN, u)))
            }
        }
        if (g is Fn) lin(g.arg)?.let { a ->
            val u = g.arg
            val one = Num.ONE
            val (formula, r) = when (g.f) {
                F.SIN -> "\\i{sin(x)}{x}=-cos(x)" to -fn(F.COS, u)
                F.COS -> "\\i{cos(x)}{x}=sin(x)" to fn(F.SIN, u)
                F.TAN -> "\\i{tan(x)}{x}=-ln\\a{cos(x)}" to -lnAbs(fn(F.COS, u))
                F.SINH -> "\\i{sinh(x)}{x}=cosh(x)" to fn(F.COSH, u)
                F.COSH -> "\\i{cosh(x)}{x}=sinh(x)" to fn(F.SINH, u)
                F.TANH -> "\\i{tanh(x)}{x}=ln(cosh(x))" to fn(F.LN, fn(F.COSH, u))
                F.LN -> "\\i{ln(x)}{x}=x ln(x)-x" to u * g - u
                F.ASIN -> "\\i{asin(x)}{x}=x asin(x)+\\s{1-x^{2}}" to u * g + sqrt(one - u * u)
                F.ACOS -> "\\i{acos(x)}{x}=x acos(x)-\\s{1-x^{2}}" to u * g - sqrt(one - u * u)
                F.ATAN -> "\\i{atan(x)}{x}=x atan(x)-\\f{1}{2}ln(1+x^{2})" to u * g - HALF * fn(F.LN, one + expand(u * u))
                F.ASINH -> "\\i{asinh(x)}{x}=x asinh(x)-\\s{x^{2}+1}" to u * g - sqrt(one + u * u)
                F.ABS -> "\\i{\\a{x}}{x}=\\f{x\\a{x}}{2}" to u * g * HALF
                else -> return null
            }
            return Triple(std, formula, r / a)
        }
        return null
    }

    private fun quadratic(u: Expr, x: String): Triple<Expr, Expr, Expr>? =
        coeffs(u, x, 2)?.takeIf { it.size == 3 }?.let { Triple(it[2], it[1], it[0]) }

    private fun inverseFormula(a: Expr, b: Expr, c: Expr) =
        if ((b * b - two(4) * a * c).isPositive()) "\\i{\\f{1}{x^{2}-a^{2}}}{x}=\\f{1}{2a}ln\\a{\\f{x-a}{x+a}}"
        else "\\i{\\f{1}{x^{2}+a^{2}}}{x}=\\f{1}{a}atan(\\f{x}{a})"

    /** ∫dx/(ax²+bx+c) */
    private fun inverseQuadratic(a: Expr, b: Expr, c: Expr, x: String): Expr {
        val d = expand(two(4) * a * c - b * b)
        val top = two(2) * a * Sym(x) + b
        return when {
            isZero(d) -> -(two(2) / top)
            (-d).isNonNegative() -> cleanRoot(-d).let { r -> lnAbs(cancel((top - r) / (top + r))) / r }
            else -> cleanRoot(d).let { r -> two(2) / r * fn(F.ATAN, expand(top / r)) }
        }
    }

    // ---- ratios of polynomials ----

    private fun rational(g: Expr, x: String, depth: Int): Expr? {
        val (n, d) = together(g)
        if (!d.has(x)) return null
        val nc = coeffs(n, x) ?: return null
        val dc = coeffs(d, x) ?: return null
        val X = Sym(x)
        val p = Poly.of(n, x)
        val q = Poly.of(d, x)
        if (p == null || q == null) {
            // Letters among the numbers: still fine with a single quadratic below.
            if (dc.size != 3 || nc.size > 2) return null
            val (c, b, a) = dc
            val m = nc.getOrElse(1) { Num.ZERO } / (two(2) * a)
            val r = m * lnAbs(d) + (nc[0] - m * b) * inverseQuadratic(a, b, c, x)
            t.add("known form", inverseFormula(a, b, c), "${I(g, x)}=${s(simplify(r))}")
            return r
        }
        val common = p.gcd(q)
        val (whole, rest) = p.divide(common).first.divide(q.divide(common).first)
        val den = q.divide(common).first
        val out = mutableListOf<Expr>()
        if (!whole.isZero) {
            if (!rest.isZero) t.add("divide the polynomials", null, "${s(g)}=${s(whole.expr(X))}+${s(rest.expr(X) / den.expr(X))}")
            out += whole.c.mapIndexed { k, a -> Num(a / Rat.of(k + 1L)) * pow(X, Num.of(k + 1L)) }
            if (rest.isZero) { t.add("power rule", "\\i{x^{n}}{x}=\\f{x^{n+1}}{n+1}", "${I(whole.expr(X), x)}=${s(sum(out))}"); return sum(out) }
        }
        val (lead, factors) = den.factor()
        val pieces = partialFractions(rest.scale(lead.inverse()), factors, x) ?: return null
        if (pieces.size > 1) t.add("partial fractions", "\\f{1}{(x-a)(x-b)}=\\f{A}{x-a}+\\f{B}{x-b}",
            "${s(rest.expr(X) / den.expr(X))}=" + pieces.joinToString("+") { s(it.expr(X)) })
        for (piece in pieces) {
            val r = piece.integral(x)
            t.add("known form", piece.formula(), "${I(piece.expr(X), x)}=${s(simplify(r))}")
            out += r
        }
        return sum(out)
    }

    /** (bx+c)/q^k with q = x−r (b = 0) or an irreducible quadratic x²+mx+n. */
    private inner class Piece(val b: Expr, val c: Expr, val q: List<Expr>, val k: Int) {
        fun expr(X: Expr) = (b * X + c) * pow(fromCoeffs(q, X), Num.of(-k.toLong()))

        fun formula() = when {
            q.size == 2 && k == 1 -> "\\i{\\f{1}{x-a}}{x}=ln\\a{x-a}"
            q.size == 2 -> "\\i{\\f{1}{(x-a)^{n}}}{x}=-\\f{1}{(n-1)(x-a)^{n-1}}"
            isZero(b) -> "\\i{\\f{1}{x^{2}+a^{2}}}{x}=\\f{1}{a}atan(\\f{x}{a})"
            else -> "\\i{\\f{f'}{f}}{x}=ln\\a{f}"
        }

        fun integral(x: String): Expr {
            val u = fromCoeffs(q, Sym(x))
            val km = Num.of(k - 1L)
            if (q.size == 2) return if (k == 1) c * lnAbs(u) else -(c / km) * pow(u, -km)
            val (n, m) = q
            val log = if (k == 1) b * HALF * lnAbs(u) else -(b * HALF / km) * pow(u, -km)
            return log + (c - b * m * HALF) * inverse(n, m, u, k, x)
        }

        /** ∫dx/q^k, stepping k down. */
        private fun inverse(n: Expr, m: Expr, u: Expr, k: Int, x: String): Expr {
            if (k == 1) return inverseQuadratic(Num.ONE, m, n, x)
            val d = two(4) * n - m * m
            val km = Num.of(k - 1L)
            return (two(2) * Sym(x) + m) / (km * d) * pow(u, -km) + two(2) * Num.of(2L * k - 3) / (km * d) * inverse(n, m, u, k - 1, x)
        }
    }

    private fun partialFractions(p: Poly, factors: List<Pair<Poly, Int>>, x: String): List<Piece>? {
        val blocks = ArrayList<Pair<List<Expr>, Int>>()
        for ((f, m) in factors) {
            when {
                f.degree <= 2 -> blocks += f.c.map { Num(it) } to m
                f.degree == 4 && f[1].isZero && f[3].isZero -> {
                    // x⁴+px²+q over the reals.
                    val h = f[2]; val q = f[0]
                    val disc = h * h - Rat.of(4) * q
                    if (disc.sign >= 0) {
                        val r = sqrt(Num(disc))
                        for (e in listOf((Num(h) - r) * HALF, (Num(h) + r) * HALF)) blocks += listOf(e, Num.ZERO, Num.ONE) to m
                    } else {
                        val b = sqrt(Num(q))
                        val a = sqrt(two(2) * b - Num(h))
                        blocks += listOf(b, a, Num.ONE) to m
                        blocks += listOf(b, -a, Num.ONE) to m
                    }
                }
                else -> return null
            }
        }
        val X = Sym(x)
        val den = prod(blocks.map { (q, m) -> pow(fromCoeffs(q, X), Num.of(m.toLong())) })
        // One unknown per numerator coefficient, one equation per power of x.
        val slots = ArrayList<Triple<List<Expr>, Int, Int>>()
        for ((q, m) in blocks) for (k in 1..m) for (j in 0 until q.size - 1) slots += Triple(q, k, j)
        val size = slots.size
        val columns = slots.map { (q, k, j) -> coeffs(prod(listOf(den, pow(fromCoeffs(q, X), Num.of(-k.toLong())), pow(X, Num.of(j.toLong())))), x) ?: return null }
        val rows = List(size) { r -> MutableList<Expr>(size + 1) { c -> if (c == size) Num(p[r]) else columns[c].getOrElse(r) { Num.ZERO } } }
        val v = solveSquare(rows) ?: return null
        val out = ArrayList<Piece>()
        var i = 0
        for ((q, m) in blocks) for (k in 1..m) {
            val c = v[i++]
            val b = if (q.size == 3) v[i++] else Num.ZERO
            if (!isZero(b) || !isZero(c)) out += Piece(b, c, q, k)
        }
        return out
    }

    // ---- substitution ----

    private fun substitution(g: Expr, x: String, depth: Int): Expr? {
        if (depth > 4) return null
        val u = Sym(fresh(g, x))
        val inner = LinkedHashSet<Expr>()
        for (n in g.nodes()) {
            if (!n.has(x)) continue
            when (n) {
                is Fn -> { inner += n; inner += n.arg }
                is Pow -> { if (n.exp.has(x)) { inner += if (n.base == E) smallestExp(g, n) else n; inner += n.exp } else inner += n.base }
                else -> {}
            }
            if (n is Pow && n.base is Fn && n.base.f == F.COS && n.exp is Num && n.exp.isReal && n.exp.re.sign < 0) inner += fn(F.TAN, n.base.arg)
        }
        // x³·f(x⁴), x·f(x²): the power itself.
        coeffsPowers(g, x).forEach { inner += pow(Sym(x), Num.of(it.toLong())) }
        for (v in inner.filter { it.has(x) && it !is Sym && linear(it, x) == null }.sortedByDescending(::score)) {
            val dv = simplify(diff(v, x))
            if (isZero(dv)) continue
            val isExp = v is Pow && v.base == E
            val w = if (isExp) Sym(u.name, positive = !g.isComplexLettered()) else u
            var r = cancel(g / dv).replace(v, w)
            if (r.has(x)) r = matchSquares(r, v, w)
            if (r.has(x)) r = cancel(expand(g) / dv).replace(v, w)
            if (r.has(x)) continue
            r = simplify(r)
            // The substitution must make things simpler, or it only goes round in circles.
            if (score(r) > score(g) + 8) continue
            t.attempt {
                t.add("substitution", "\\i{f(u)u'}{x}=\\i{f(u)}{u}", "${u.name}=${s(v)}", "d ${u.name}=${dx(dv, x)}", "${I(g, x)}=${I(r, u.name)}")
                run(r, u.name, depth + 2)?.let { R ->
                    val back = R.replace(w, v)
                    t.add("back to `$x`", null, s(simplify(back)))
                    back
                }
            }?.let { return it }
        }
        return null
    }

    private fun dx(e: Expr, x: String) = (if (e is Sum) "(${s(e)})" else if (e is Num && e.isOne) "" else s(e)) + " d $x"

    /** e^x rather than e^2x when both appear. */
    private fun smallestExp(g: Expr, n: Pow): Expr =
        g.nodes().filterIsInstance<Pow>().filter { it.base == E && it.exp.has(linearName(n)) }.minByOrNull { score(it.exp) } ?: n
    private fun linearName(n: Pow) = n.exp.symbols().first()

    private fun coeffsPowers(g: Expr, x: String): List<Int> =
        g.nodes().filterIsInstance<Pow>().filter { it.base == Sym(x) && it.exp is Num && it.exp.isReal }
            .mapNotNull { (it.exp as Num).re.abs().intOrNull() }.filter { it >= 2 }.flatMap { listOf(it, it / 2) }.filter { it >= 2 }.distinct().toList()

    /** With u = cos x, an even power of sin x is a power of 1−u²; and so on. */
    private fun matchSquares(r: Expr, v: Expr, u: Expr): Expr {
        if (v !is Fn) return r
        return when (v.f) {
            F.COS -> sinToCos(r).replace(v, u)
            F.SIN -> cosToSin(r).replace(v, u)
            F.TAN -> evenSecants(r, v.arg, u)
            else -> r
        }
    }

    private fun evenSecants(e: Expr, arg: Expr, u: Expr): Expr {
        if (e is Pow && e.base is Fn && e.base.f == F.COS && e.base.arg == arg && e.exp is Num && e.exp.isReal) {
            val k = e.exp.re.intOrNull()
            if (k != null && k % 2 == 0) return pow(Num.ONE + u * u, Num.of(-k / 2L))
        }
        return e.children { evenSecants(it, arg, u) }
    }

    /** ∫tanⁿ, two powers at a time. */
    private fun tangentPower(g: Expr, x: String, depth: Int): Expr? {
        if (g !is Pow || g.base !is Fn || g.base.f != F.TAN || g.exp !is Num || !g.exp.isReal) return null
        val n = g.exp.re.intOrNull()?.takeIf { it in 3..12 } ?: return null
        val a = linear(g.base.arg, x)?.first ?: return null
        val first = pow(g.base, Num.of(n - 1L)) / (a * Num.of(n - 1L))
        val next = pow(g.base, Num.of(n - 2L))
        t.add("lower the power", "\\i{tan^{n}(x)}{x}=\\f{tan^{n-1}(x)}{n-1}-\\i{tan^{n-2}(x)}{x}", "${I(g, x)}=${s(first)}-${I(next, x)}")
        return first - (run(next, x, depth + 1) ?: return null)
    }

    // ---- by parts ----

    /** ∫e^(ax)·sin(bx): by parts twice brings the integral back, so it has a closed form. */
    private fun cyclic(g: Expr, x: String, depth: Int): Expr? {
        val fs = (g as? Prod)?.factors ?: return null
        if (fs.size != 2) return null
        val e = fs.firstOrNull { it is Pow && it.base == E } as? Pow ?: return null
        val w = fs.firstOrNull { it is Fn && (it.f == F.SIN || it.f == F.COS) } as? Fn ?: return null
        val a = linear(e.exp, x)?.first ?: return null
        val b = linear(w.arg, x)?.first ?: return null
        val sin = fn(F.SIN, w.arg)
        val cos = fn(F.COS, w.arg)
        val r = e * (if (w.f == F.SIN) a * sin - b * cos else a * cos + b * sin) / (a * a + b * b)
        t.add("by parts, twice",
            if (w.f == F.SIN) "\\i{e^{a x}sin(b x)}{x}=\\f{e^{a x}(a sin(b x)-b cos(b x))}{a^{2}+b^{2}}"
            else "\\i{e^{a x}cos(b x)}{x}=\\f{e^{a x}(a cos(b x)+b sin(b x))}{a^{2}+b^{2}}",
            "${I(g, x)}=${s(simplify(r))}")
        return r
    }

    private fun byParts(g: Expr, x: String, depth: Int): Expr? {
        val fs = (g as? Prod)?.factors ?: listOf(g)
        fun core(e: Expr) = if (e is Pow && e.exp is Num && e.exp.isReal && e.exp.re.isInt && e.exp.re.sign > 0) e.base else e
        // First what only gets simpler when differentiated: logs and inverse functions, then polynomials.
        val hard = fs.firstOrNull { f -> core(f).let { it is Fn && it.f in setOf(F.LN, F.ATAN, F.ASIN, F.ACOS, F.ASINH) } }
        val (u, dv) = if (hard != null) hard to prod(fs.filter { it !== hard })
        else {
            val (poly, rest) = fs.partition { coeffs(it, x) != null }
            if (poly.isEmpty() || rest.size != 1) return null
            val ok = rest[0].let { r ->
                r is Pow && !r.base.has(x) && linear(r.exp, x) != null ||
                    r is Fn && r.f in setOf(F.SIN, F.COS, F.SINH, F.COSH) && linear(r.arg, x) != null ||
                    r is Pow && r.base is Fn && r.base.f == F.COS && r.exp == two(-2)
            }
            if (!ok) return null
            prod(poly) to rest[0]
        }
        val quiet = Trace()
        val v = simplify(Integrator(quiet).run(dv, x, depth + 2) ?: return null)
        val du = simplify(diff(u, x))
        // −∫−f is +∫f.
        val raw = simplify(v * du)
        val flip = raw.split().first.let { it.isReal && it.re.sign < 0 } && raw !is Sum
        val next = if (flip) simplify(-raw) else raw
        t.add("by parts", "\\i{f g'}{x}=f g-\\i{f'g}{x}", "f=${s(u)},  g'=${s(dv)}", "f'=${s(du)},  g=${s(v)}", "${I(g, x)}=${s(simplify(u * v))}${if (flip) "+" else "-"}${I(next, x)}")
        val rest = run(next, x, depth + 1) ?: return null
        return if (flip) u * v + rest else u * v - rest
    }

    // ---- trigonometric products ----

    private fun trigPowers(g: Expr, x: String, depth: Int): Expr? {
        val fs = (g as? Prod)?.factors ?: listOf(g)
        val waves = ArrayList<Fn>()
        for (f in fs) {
            val (b, k) = if (f is Pow && f.exp is Num && f.exp.isReal) f.base to (f.exp.re.intOrNull() ?: return null) else f to 1
            if (b !is Fn || b.f != F.SIN && b.f != F.COS || k !in 1..8 || linear(b.arg, x) == null) return null
            repeat(k) { waves += b }
        }
        if (waves.size !in 2..8) return null
        // Products of waves become sums of waves, two at a time.
        var acc: Expr = waves[0]
        for (w in waves.drop(1)) acc = expand(sum(((acc as? Sum)?.terms ?: listOf(acc)).map { term -> timesWave(term, w) }))
        t.add("products to sums",
            if (waves.all { it == waves[0] }) (if (waves[0].f == F.SIN) "sin^{2}(x)=\\f{1-cos(2x)}{2}" else "cos^{2}(x)=\\f{1+cos(2x)}{2}")
            else "sin(a)cos(b)=\\f{sin(a+b)+sin(a-b)}{2}",
            "${s(g)}=${s(acc)}")
        return run(acc, x, depth + 1)
    }

    private fun timesWave(term: Expr, w: Fn): Expr {
        val fs = (term as? Prod)?.factors ?: listOf(term)
        val f = fs.firstOrNull { it is Fn && (it.f == F.SIN || it.f == F.COS) } as? Fn ?: return term * w
        val k = prod(fs.filter { it !== f }) * HALF
        val plus = expand(f.arg + w.arg)
        val minus = expand(f.arg - w.arg)
        fun sin(e: Expr) = fn(F.SIN, e)
        fun cos(e: Expr) = fn(F.COS, e)
        return k * when {
            f.f == F.SIN && w.f == F.SIN -> cos(minus) - cos(plus)
            f.f == F.COS && w.f == F.COS -> cos(minus) + cos(plus)
            f.f == F.SIN -> sin(plus) + sin(minus)
            else -> sin(plus) - sin(minus)
        }
    }

    // ---- square roots of quadratics ----

    private fun radical(g: Expr, x: String, depth: Int): Expr? {
        val fs = (g as? Prod)?.factors ?: listOf(g)
        val r = fs.firstOrNull { it is Pow && (it.exp == HALF || it.exp == Num.of(-1, 2)) } as? Pow ?: return null
        val (a, b, c) = quadratic(r.base, x) ?: return null
        val p = coeffs(prod(fs.filter { it !== r }) * (if (r.exp == HALF) r.base else Num.ONE), x) ?: return null
        // ∫P/√Q = R·√Q + k·∫dx/√Q, matching coefficients from the top.
        val left = p.toMutableList()
        val R = MutableList<Expr>(maxOf(0, p.size - 1)) { Num.ZERO }
        for (m in R.indices.reversed()) {
            val v = left[m + 1] / (a * Num.of(m + 1L))
            R[m] = v
            left[m] = expand(left[m] - v * b * Num.of(2L * m + 1, 2))
            if (m >= 1) left[m - 1] = expand(left[m - 1] - v * c * Num.of(m.toLong()))
        }
        val q = r.base
        val root = sqrt(q)
        val d = expand(b * b - two(4) * a * c)
        val top = two(2) * a * Sym(x) + b
        val negative = (-a).isPositive()
        val (formula, base) = when {
            negative -> "\\i{\\f{1}{\\s{a^{2}-x^{2}}}}{x}=asin(\\f{x}{a})" to -(fn(F.ASIN, expand(top / cleanRoot(d))) / cleanRoot(-a))
            isZero(b) && c.isNonNegative() -> "\\i{\\f{1}{\\s{x^{2}+a^{2}}}}{x}=asinh(\\f{x}{a})" to fn(F.ASINH, Sym(x) * cleanRoot(a) / cleanRoot(c)) / cleanRoot(a)
            else -> "\\i{\\f{1}{\\s{x^{2}-a^{2}}}}{x}=ln\\a{x+\\s{x^{2}-a^{2}}}" to lnAbs(top / two(2) + cleanRoot(a) * root) / cleanRoot(a)
        }
        val out = fromCoeffs(R.ifEmpty { listOf(Num.ZERO) }, Sym(x)) * root + left[0] * base
        val shape = if (p.size == 1) formula
        else if (r.exp == HALF && fs.size == 1 && isZero(b)) {
            if (negative) "\\i{\\s{a^{2}-x^{2}}}{x}=\\f{x}{2}\\s{a^{2}-x^{2}}+\\f{a^{2}}{2}asin(\\f{x}{a})"
            else "\\i{\\s{x^{2}+a^{2}}}{x}=\\f{x}{2}\\s{x^{2}+a^{2}}+\\f{a^{2}}{2}asinh(\\f{x}{a})"
        } else "\\i{\\f{P}{\\s{Q}}}{x}=R\\s{Q}+k\\i{\\f{1}{\\s{Q}}}{x}"
        t.add("root of a quadratic", shape, "${I(g, x)}=${s(simplify(out))}")
        return out
    }

    /** √(ax+b) → u, which leaves a ratio of polynomials. */
    private fun rootOut(g: Expr, x: String, depth: Int): Expr? {
        if (depth > 4) return null
        val roots = g.nodes().filterIsInstance<Pow>().filter { it.exp is Num && it.exp.isReal && !it.exp.re.isInt && linear(it.base, x) != null }.toList()
        val base = roots.map { it.base }.distinct().singleOrNull() ?: return null
        val (a, b) = linear(base, x)!!
        val n = roots.fold(1) { l, r -> (r.exp as Num).re.d.toInt().let { d -> l / gcd(l, d) * d } }
        val u = Sym(fresh(g, x), positive = !g.isComplexLettered())
        val k = Num.of(n.toLong())
        // The base first, so (u^n)^(1/n) closes up, then whatever x is left.
        val h = g.replace(base, pow(u, k)).at(x, (pow(u, k) - b) / a) * k * pow(u, k - Num.ONE) / a
        if (h.has(x)) return null
        val r = simplify(h)
        val U = pow(base, Num.of(1, n.toLong()))
        t.add("clear the root", "u=\\r{n}{a x+b}", "${u.name}=${s(U)}", "${I(g, x)}=${I(r, u.name)}")
        val R = run(r, u.name, depth + 2) ?: return null
        val back = R.replace(u, U)
        t.add("back to `$x`", null, s(simplify(back)))
        return back
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /** The last resort for ratios of sines and cosines: t = tan(x/2). */
    private fun halfAngle(g: Expr, x: String, depth: Int): Expr? {
        val arg = g.nodes().filterIsInstance<Fn>().filter { it.f == F.SIN || it.f == F.COS || it.f == F.TAN }.map { it.arg }.distinct().toList().singleOrNull() ?: return null
        val a = linear(arg, x)?.first ?: return null
        val n = Letters.fresh(g.symbols() + x, "t", "u", "v")
        val T = Sym(n)
        val one = Num.ONE
        val bottom = one + T * T
        val sin = two(2) * T / bottom
        val cos = (one - T * T) / bottom
        val h = g.replace(fn(F.TAN, arg), sin / cos).replace(fn(F.SIN, arg), sin).replace(fn(F.COS, arg), cos) * two(2) / (a * bottom)
        if (h.has(x)) return null
        val r = cancel(h)
        t.add("half-angle substitution", "$n=tan(\\f{x}{2}),  sin(x)=\\f{2$n}{1+$n^{2}},  cos(x)=\\f{1-$n^{2}}{1+$n^{2}}", "${I(g, x)}=${I(r, n)}")
        val R = rational(r, n, depth + 1) ?: table(r, n)?.third ?: run(r, n, depth + 2) ?: return null
        val back = R.replace(T, fn(F.TAN, arg / two(2)))
        t.add("back to `$x`", null, s(simplify(back)))
        return back
    }
}

/** Gauss–Jordan on an n×(n+1) table; null when there isn't exactly one solution. */
fun solveSquare(m: List<MutableList<Expr>>): List<Expr>? = reduceSquare(m)?.map { it[m.size] }

/** Clears the first n columns of n rows down to the identity, carrying along whatever is on the right. */
fun reduceSquare(m: List<MutableList<Expr>>): List<List<Expr>>? {
    val n = m.size
    val last = m[0].lastIndex
    val rows = m.toMutableList()
    for (c in 0 until n) {
        val p = (c until n).firstOrNull { !isZero(rows[it][c]) } ?: return null
        rows[c] = rows[p].also { rows[p] = rows[c] }
        val k = rows[c][c]
        for (j in c..last) rows[c][j] = simplify(rows[c][j] / k)
        for (r in 0 until n) if (r != c && !isZero(rows[r][c])) {
            val f = rows[r][c]
            for (j in c..last) rows[r][j] = simplify(rows[r][j] - f * rows[c][j])
        }
    }
    return rows
}

// ---- definite integrals ----

/** [exact] is null when only the number is known. */
class Area(val exact: Expr?, val value: Double?)

fun definite(f: Expr, x: String, lo: Expr, hi: Expr, t: Trace): Area {
    if (Letters.isComplex(x)) throw MathError("$x IS COMPLEX: FROM a TO b IT MUST BE REAL")
    if (lo == hi) return Area(Num.ZERO, 0.0)
    val mark = t.steps.size
    if (f.hasDelta(x)) return withImpulses(f, x, lo, hi, t)
    val F0 = integrate(f, x, t)
    val known = (f.symbols() - x + lo.symbols() + hi.symbols()).isEmpty()
    val a = edge(lo)
    val b = edge(hi)
    val number = if (known) Quadrature.run({ v -> f.numeric1(x, v) }, breaks(f, x, a, b), a, b) else null
    if (F0 != null) {
        val top = limit(F0, x, hi)
        val bottom = limit(F0, x, lo)
        if (top != null && bottom != null) {
            val r = simplify(top - bottom)
            // A jump in the antiderivative would spoil F(b)−F(a): the number has the last word.
            val agrees = !known || number != null && runCatching { Math.abs(r.real() - number) <= 1e-6 * (1 + Math.abs(number)) }.getOrDefault(false)
            if (agrees) {
                t.add("put in the limits", "\\I{a}{b}{f(x)}{x}=F(b)-F(a)", "F(b)=${s(top)}", "F(a)=${s(bottom)}", "F(b)-F(a)=${s(r)}")
                return Area(r, number)
            }
        }
    }
    famous(f, x, a, b)?.let { (formula, r) ->
        while (t.steps.size > mark) t.steps.removeAt(t.steps.lastIndex)
        t.add("famous integral", formula, "\\I{${s(lo)}}{${s(hi)}}{${s(f)}}{$x}=${s(r)}")
        return Area(r, null)
    }
    if (number == null) throw MathError(if (known) "DOES NOT CONVERGE" else "NO FORMULA FOUND")
    while (t.steps.size > mark) t.steps.removeAt(t.steps.lastIndex)
    t.add("no formula here: worked out numerically", null, "\\I{${s(lo)}}{${s(hi)}}{${s(f)}}{$x}≈${Digits.of(number)}")
    return Area(null, number)
}

/** ∫ g(x)δ(x−p)dx is g(p) when p is inside. */
private fun withImpulses(f: Expr, x: String, lo: Expr, hi: Expr, t: Trace): Area {
    val p = pieces(f, x)
    fun place(e: Expr) = if (e.nodes().any { it is Sym && it.name == INFINITY }) edge(e) else e.sample().re
    val (a, b) = place(lo) to place(hi)
    if (p.impulses.any { val at = it.at.sample().re; Math.abs(at - a) < 1e-12 || Math.abs(at - b) < 1e-12 }) throw MathError("δ SITS RIGHT ON A LIMIT")
    val inside = p.impulses.filter { it.order == 0 && (it.at.sample().re - minOf(a, b)) * (it.at.sample().re - maxOf(a, b)) < 0 }
    val hits = simplify(sum(inside.map { it.weight }) * (if (a < b) Num.ONE else Num.MINUS))
    t.add("an impulse picks out one value", "\\I{a}{b}{f(x)δ(x-p)}{x}=f(p)", s(hits))
    val rest = simplify(sum(((expand(f) as? Sum)?.terms ?: listOf(f)).filter { !it.hasDelta(x) }))
    if (isZero(rest)) return Area(hits, null)
    val r = definite(rest, x, lo, hi, t)
    return Area(r.exact?.let { simplify(it + hits) }, r.value?.let { it + hits.real() })
}

/** Areas known exactly although the function has no antiderivative to write down. */
private fun famous(f: Expr, x: String, a: Double, b: Double): Pair<String, Expr>? {
    val whole = a == Double.NEGATIVE_INFINITY && b == Double.POSITIVE_INFINITY
    val half = a == 0.0 && b == Double.POSITIVE_INFINITY
    if (!whole && !half) return null
    val (moving, still) = ((simplify(f) as? Prod)?.factors ?: listOf(simplify(f))).partition { it.has(x) }
    val k = prod(still) * if (half) HALF else Num.ONE
    if (k.symbols().isNotEmpty()) return null
    val g = moving.singleOrNull()
    if (g is Pow && g.base == E) {
        val c = coeffs(g.exp, x, 2)?.takeIf { it.size == 3 } ?: return null
        val p = -c[2]
        if (!p.isPositive() || half && !isZero(c[1])) return null
        return "\\I{-∞}{∞}{e^{-a x^{2}}}{x}=\\s{\\f{π}{a}}" to simplify(k * sqrt(Pi / p) * pow(E, c[0] + c[1] * c[1] / (two(4) * p)))
    }
    if (moving.size == 2 && moving.any { it == pow(Sym(x), Num.MINUS) }) {
        val w = moving.firstOrNull { it is Fn && it.f == F.SIN } as? Fn ?: return null
        coeffs(w.arg, x, 1)?.takeIf { it.size == 2 && isZero(it[0]) && it[1].isPositive() } ?: return null
        return "\\I{0}{∞}{\\f{sin(a x)}{x}}{x}=\\f{π}{2}" to simplify(k * Pi)
    }
    return null
}

private fun edge(e: Expr): Double = when {
    e is Sym && e.name == INFINITY -> Double.POSITIVE_INFINITY
    (-e).let { it is Sym && it.name == INFINITY } -> Double.NEGATIVE_INFINITY
    e.symbols().isNotEmpty() -> Double.NaN
    else -> e.real()
}

internal fun Expr.real(): Double = numericOrNaN(emptyMap())

internal fun Expr.numericOrNaN(v: Map<String, Cx>): Double = try {
    numeric(v).let { if (Math.abs(it.im) > 1e-9 * (1 + Math.abs(it.re))) Double.NaN else it.re }
} catch (e: OutOfTime) { throw e } catch (_: MathError) { Double.NaN }

internal fun Expr.numeric1(x: String, v: Double) = numericOrNaN(mapOf(x to Cx(v)))

/** Value at the end of the interval; past infinity, the limit where it is plain to see. */
private fun limit(e0: Expr, x: String, to: Expr): Expr? {
    // Past the last step nothing is left to switch on.
    val e = if (to.nodes().none { it is Sym && it.name == INFINITY }) e0 else settled(e0, x, edge(to))
    val up = to is Sym && to.name == INFINITY
    val down = !up && (-to).let { it is Sym && it.name == INFINITY }
    if (!up && !down) return try {
        e.at(x, to).takeIf { v -> v.symbols().isNotEmpty() || v.real().isFinite() }
    } catch (o: OutOfTime) { throw o } catch (_: MathError) { limitBeside(e, x, to) }
    return far(e, x, if (up) 1.0 else -1.0)
}

/** x·ln(x) at 0 and the like: sneak up on the point, accept only a clear zero, term by term. */
private fun limitBeside(e: Expr, x: String, to: Expr): Expr? {
    if (to.symbols().isNotEmpty()) return null
    val p = to.real()
    val parts = ((e as? Sum)?.terms ?: listOf(e)).map { term ->
        try { term.at(x, to) } catch (o: OutOfTime) { throw o } catch (_: MathError) {
            val near = listOf(1e-6, 1e-9, 1e-12).map { h -> term.numeric1(x, p + h).let { if (it.isNaN()) term.numeric1(x, p - h) else it } }
            if (near.all { it.isFinite() } && Math.abs(near[2]) < 1e-5 && Math.abs(near[2]) <= Math.abs(near[0])) Num.ZERO else return null
        }
    }
    return sum(parts)
}

private fun settled(e: Expr, x: String, side: Double): Expr =
    if (e is Fn && e.f == F.STEP && e.arg.has(x)) e.arg.numeric1(x, Math.signum(side) * 1e9).let { if (it > 0) Num.ONE else if (it < 0) Num.ZERO else e } else e.children { settled(it, x, side) }

private fun far(e: Expr, x: String, sign: Double): Expr? {
    if (!e.has(x)) return e
    val (p, q) = e.numeric1(x, sign * 1e4) to e.numeric1(x, sign * 1e8)
    if (Math.abs(q) < 1e-3 && (Math.abs(q) < Math.abs(p) || q == 0.0)) return Num.ZERO
    return when (e) {
        is Sum -> sum(e.terms.map { far(it, x, sign) ?: return null })
        is Prod -> prod(e.factors.map { far(it, x, sign) ?: return null })
        is Pow -> { val b = far(e.base, x, sign) ?: return null; pow(b, far(e.exp, x, sign) ?: return null) }
        is Fn -> {
            val grows = e.arg.numeric1(x, sign * 1e8)
            val half = Pi / Num.TWO
            if (e.f == F.ATAN && Math.abs(grows) > 1e3) (if (grows > 0) half else -half)
            else if (e.f == F.TANH && Math.abs(grows) > 50) (if (grows > 0) Num.ONE else Num.MINUS)
            else far(e.arg, x, sign)?.let { fn(e.f, it) }
        }
        else -> null
    }
}

/** Points inside the interval where something is divided by zero: the numeric rule must not step over them. */
private fun breaks(f: Expr, x: String, a: Double, b: Double): List<Double> {
    if (a.isNaN() || b.isNaN()) return emptyList()
    val risky = f.nodes().flatMap { n ->
        when {
            n is Pow && n.base.has(x) && n.exp is Num && n.exp.isReal && (n.exp.re.sign < 0 || !n.exp.re.isInt) -> listOf(n.base)
            n is Fn && (n.f == F.LN || n.f == F.STEP) -> listOf(n.arg)
            n is Fn && n.f == F.ABS -> listOf(n.arg)
            n is Fn && n.f == F.TAN -> listOf(fn(F.COS, n.arg))
            else -> emptyList()
        }
    }.distinct().toList()
    val lo = maxOf(minOf(a, b), -1e3)
    val hi = minOf(maxOf(a, b), 1e3)
    return risky.flatMap { r -> Roots.scan({ v -> r.numeric1(x, v) }, lo, hi, 2000) }.filter { it > lo + 1e-9 && it < hi - 1e-9 }.distinct().sorted()
}

/** Double-exponential quadrature: exact to rounding for smooth functions, and calm about singular ends. */
object Quadrature {
    fun run(f: (Double) -> Double, breaks: List<Double>, a: Double, b: Double): Double? {
        if (a.isNaN() || b.isNaN()) return null
        if (a > b) return run(f, breaks, b, a)?.let { -it }
        val ends = listOf(a) + breaks + b
        var total = 0.0
        for ((p, q) in ends.zipWithNext()) total += piece(f, p, q) ?: return null
        return if (Math.abs(total) < 1e-15) 0.0 else total
    }

    private fun piece(f: (Double) -> Double, a: Double, b: Double): Double? {
        val h2 = Math.PI / 2
        val infinite = a.isInfinite() || b.isInfinite()
        val reach = if (infinite) 5.0 else 4.5
        val g: (Double) -> Double = { t ->
            val u = h2 * Math.sinh(t)
            val speed = h2 * Math.cosh(t)
            when {
                a.isInfinite() && b.isInfinite() -> f(Math.sinh(u)) * speed * Math.cosh(u)
                b.isInfinite() -> Math.exp(u).let { f(a + it) * speed * it }
                a.isInfinite() -> Math.exp(u).let { f(b - it) * speed * it }
                else -> {
                    // Distance from the nearer end, kept exact so singular ends stay sharp.
                    val side = (b - a) / (1 + Math.exp(2 * Math.abs(u)))
                    val x = if (u > 0) b - side else a + side
                    if (side == 0.0 || x == a || x == b) 0.0 else f(x) * (b - a) / 2 * speed / (Math.cosh(u) * Math.cosh(u))
                }
            }
        }
        fun at(t: Double): Double = g(t).let { if (it.isFinite()) it else 0.0 }
        var h = 0.5
        var sum = at(0.0)
        var k = 1
        while (k * h <= reach) { sum += at(k * h) + at(-k * h); k++ }
        var last = sum * h
        val bad = (-40..40).count { g(it * reach / 41).isNaN() }
        if (bad > 25) return null
        repeat(8) {
            h /= 2
            k = 1
            while (k * h <= reach) { sum += at(k * h) + at(-k * h); k += 2 }
            val now = sum * h
            if (it > 1 && Math.abs(now - last) <= 1e-10 * (1e-3 + Math.abs(now))) {
                // A pole at an end fools the rule into a finite number; its terms there don't die out.
                val edge = maxOf(Math.abs(at(reach * .97)), Math.abs(at(-reach * .97)))
                return if (edge > 1e-6 * (1e-3 + Math.abs(now))) null else now
            }
            last = now
        }
        return null
    }
}

object Roots {
    /** Sign changes of a function on a grid, polished by bisection; jumps across a pole don't count. */
    fun scan(f: (Double) -> Double, lo: Double, hi: Double, n: Int): List<Double> {
        val out = mutableListOf<Double>()
        var x0 = lo
        var y0 = f(lo)
        if (y0 == 0.0) out += lo
        for (i in 1..n) {
            val x1 = lo + (hi - lo) * i / n
            val y1 = f(x1)
            if (y1 == 0.0) out += x1
            else if (y0.isFinite() && y1.isFinite() && y0 * y1 < 0) {
                var a = x0; var b = x1; var fa = y0
                repeat(200) {
                    val m = (a + b) / 2
                    if (m == a || m == b) return@repeat
                    val fm = f(m)
                    if (fa * fm <= 0) b = m else { a = m; fa = fm }
                }
                val r = (a + b) / 2
                if (Math.abs(f(r)) <= 1e-6 * (1 + Math.abs(y0) + Math.abs(y1))) out += r
            }
            x0 = x1; y0 = y1
        }
        return out
    }
}
