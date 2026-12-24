package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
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
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** [left] [op] [right], where op is one of < > ≤ ≥ =. */
class Condition(val left: Expr, val right: Expr, val op: String)
/** One piece of a solution, "1<x≤√5"; [plain] is the same with decimals, when they say more. */
class Piece(val exact: String, val plain: String? = null)
/** Any of the [pieces] will do. */
class Region(val pieces: List<Piece>, val note: String?)

/** All the conditions at once, for the one unknown [x]; the [divisors] can't be zero. */
fun solveInequalities(all: List<Condition>, x: String, t: Trace, divisors: List<Expr> = emptyList()): Region {
    if (all.any { it.left is Mat || it.right is Mat }) throw MathError("NEEDS NUMBERS, NOT VECTORS")
    if (Letters.isComplex(x)) throw MathError("$x IS COMPLEX: < AND > NEED A REAL UNKNOWN")
    val names = all.flatMap { it.left.symbols() + it.right.symbols() }.distinct()
    if (names.size > 1) return withLetters(all, x, t)
    return Splitter(all, x, t, divisors.filter { it.has(x) }).run()
}

private val FLIPPED = mapOf("<" to ">", ">" to "<", "≤" to "≥", "≥" to "≤")

/** Other letters are fine as long as x is only multiplied by something of a known sign. */
private fun withLetters(all: List<Condition>, x: String, t: Trace): Region {
    val c = all.singleOrNull() ?: throw MathError("ONE UNKNOWN AT A TIME")
    val f = simplify(c.left - c.right)
    if (!f.has(x)) throw MathError("$x CANCELS OUT")
    val (a, b) = linear(f, x) ?: throw MathError("WITH OTHER LETTERS, ONLY UP TO $x¹")
    t.add("everything on one side", null, "${s(f)}${c.op}0")
    val up = constantSign(a) > 0
    val r = simplify(-b / a)
    t.add(if (up) "divide by a positive number" else "divide by a negative number: the sign turns around", if (up) null else "-a x<b  →  x>-\\f{b}{a}", "$x${if (up) c.op else FLIPPED[c.op]}${s(r)}")
    return Region(listOf(Piece("$x${if (up) c.op else FLIPPED[c.op]}${s(r)}")), null)
}

private class Splitter(private val all: List<Condition>, private val x: String, private val t: Trace, private val divisors: List<Expr>) {
    private class Mark(val at: Expr, val v: Double, val approx: Boolean)
    private val fs = all.map { simplify(it.left - it.right) to it.op }

    fun run(): Region {
        for ((f, op) in fs) if (!(f == simplify(all[0].left) && all.size == 1)) t.add("everything on one side", null, "${s(f)}${op}0")
        if (divisors.isEmpty() && fs.none { it.first.has(x) }) return Region(emptyList(), if (fs.indices.all { holds(it, 0.5) }) "ALWAYS TRUE" else "NO SOLUTION")
        val period = period()
        val marks = marks(period)
        if (marks.isNotEmpty()) t.add("where the sign can change", null, marks.joinToString(",  ") { "$x${if (it.approx) "≈" else "="}${show(it)}" })
        return if (period == null) straight(marks) else round(marks, period)
    }

    private fun show(m: Mark, plain: Boolean = false) = if (m.approx || plain) shortDigits(m.at) else s(m.at)
    private fun rough(m: Mark?) = m != null && !m.approx && !(m.at is Num && m.at.isReal && m.at.re.isInt)

    // ---- where it can change ----

    private fun marks(period: Expr?): List<Mark> {
        val out = ArrayList<Mark>()
        // Written as typed, too: simplifying may have hidden a division by zero.
        for (e in fs.map { it.first } + all.flatMap { listOf(it.left, it.right) }) for (n in e.nodes()) {
            if (!n.has(x)) continue
            val edges = when {
                n is Pow && n.exp is Num && n.exp.isReal && (n.exp.re.sign < 0 || !n.exp.re.isInt) -> listOf(n.base)
                n is Fn && n.f == F.LN -> listOf(n.arg)
                n is Fn && n.f == F.TAN -> listOf(dev.claudio.solve.math.fn(F.COS, n.arg))
                n is Fn && (n.f == F.ASIN || n.f == F.ACOS || n.f == F.ATANH) -> listOf(n.arg - Num.ONE, n.arg + Num.ONE)
                n is Fn && n.f == F.ACOSH -> listOf(n.arg - Num.ONE)
                else -> emptyList()
            }
            edges.forEach { out += zeros(it, period, 0) }
        }
        divisors.forEach { out += zeros(it, period, 0) }
        fs.forEach { if (it.first.has(x)) out += zeros(it.first, period, 0) }
        return out.sortedBy { it.v }.fold(ArrayList()) { a, m ->
            val last = a.lastOrNull()
            if (last != null && Math.abs(last.v - m.v) < 1e-9 * (1 + Math.abs(m.v))) { if (last.approx && !m.approx) a[a.lastIndex] = m } else a += m
            a
        }
    }

    private fun zeros(e: Expr, period: Expr?, depth: Int): List<Mark> {
        if (!e.has(x)) return emptyList()
        val bars = e.nodes().filter { it is Fn && it.f == F.ABS && it.has(x) }.map { it as Fn }.distinct().toList()
        // The innermost ones hold no others.
        val bar = bars.firstOrNull { b -> bars.none { it !== b && b.arg.has(x) && it in b.arg.nodes() } }
        if (bar != null && depth < 6) {
            // |u| is u or −u: solve both, keep what fits.
            val turn = zeros(bar.arg, period, depth + 1)
            val both = listOf(1, -1).flatMap { sign ->
                zeros(simplify(e.replace(bar, if (sign > 0) bar.arg else -bar.arg)), period, depth + 1).filter { m -> value(bar.arg, m.v).let { it.isFinite() && it * sign >= -1e-9 } }
            }
            return turn + both
        }
        val found = solveEquation(e, Num.ZERO, x, Trace())
        if (found.note?.contains(" OF ") == true) throw MathError("NO FORMULA FOUND")
        return found.roots.flatMap { r ->
            val w = r.value.nodes().filterIsInstance<Sym>().firstOrNull { it.whole }
            if (w == null) listOf(r) else {
                if (period == null) throw MathError("NO FORMULA FOUND")
                (-24..24).map { k -> Root(simplify(r.value.at(w.name, Num.of(k.toLong()))), r.approx) }
            }
        }.mapNotNull { r ->
            val v = r.value.numeric0()
            if (Math.abs(v.im) > 1e-9 * (1 + v.mod)) return@mapNotNull null
            if (period != null && (v.re < -1e-9 || v.re >= period.numeric0().re - 1e-9)) return@mapNotNull null
            Mark(r.value, v.re, r.approx)
        }
    }

    /** 2π/a when x only appears inside sines, cosines and tangents; null when it repeats nowhere. */
    private fun period(): Expr? {
        val turns = ArrayList<Expr>()
        var other = false
        fun look(e: Expr) {
            if (!e.has(x)) return
            if (e is Fn && (e.f == F.SIN || e.f == F.COS || e.f == F.TAN)) { linear(e.arg, x)?.let { turns += it.first } ?: run { other = true }; return }
            if (e is Sym) { other = true; return }
            when (e) { is dev.claudio.solve.math.Sum -> e.terms.forEach(::look); is dev.claudio.solve.math.Prod -> e.factors.forEach(::look); is Pow -> { look(e.base); look(e.exp) }; is Fn -> look(e.arg); else -> {} }
        }
        fs.forEach { look(it.first) }
        divisors.forEach(::look)
        if (turns.isEmpty() || other) return null
        val ratios = turns.map { (simplify(it / turns[0]) as? Num)?.takeIf { r -> r.isReal }?.re?.abs() ?: throw MathError("NO FORMULA FOUND") }
        val common = ratios.fold(ratios[0]) { a, b -> Rat.of(a.n.multiply(b.d).gcd(b.n.multiply(a.d)), a.d.multiply(b.d)) }
        var T: Expr = Num.TWO * Pi / dev.claudio.solve.math.fn(F.ABS, Num(common) * turns[0])
        // tan(x) and sin²(x) come back sooner.
        for (n in listOf(2, 2, 3)) {
            val step = T.numeric0().re / n
            val same = (1..12).all { i -> val v = i * .37 * step; (fs.map { it.first } + divisors).all { f -> val a = value(f, v); val b = value(f, v + step); a.isNaN() && b.isNaN() || Math.abs(a - b) <= 1e-9 * (1 + Math.abs(a)) } }
            if (same) T = T / Num.of(n.toLong())
        }
        return simplify(T)
    }

    // ---- does it hold? ----

    private fun value(e: Expr, v: Double): Double = e.numericOrNaN(mapOf(x to Cx(v)))

    private fun holds(i: Int, v: Double): Boolean {
        val c = all[i]
        // Both sides have to exist, as they were typed.
        val a = value(c.left, v); val b = value(c.right, v)
        if (!a.isFinite() || !b.isFinite()) return a.isInfinite() && b.isFinite() && (if (a > 0) c.op in ">≥" else c.op in "<≤") || b.isInfinite() && a.isFinite() && (if (b > 0) c.op in "<≤" else c.op in ">≥")
        val d = value(fs[i].first, v).let { if (it.isNaN()) a - b else it }
        val noise = 1e-13 * (Math.abs(a) + Math.abs(b))
        return when (c.op) { "<" -> d < -noise; ">" -> d > noise; "≤" -> d <= noise; "≥" -> d >= -noise; else -> Math.abs(d) <= noise }
    }

    private fun holdsAt(m: Mark): Boolean = divisors.none { d -> runCatching { d.at(x, m.at).numeric0().mod < 1e-9 }.getOrDefault(true) } && all.indices.all { i ->
        val c = all[i]
        try {
            val a = c.left.at(x, m.at); val b = c.right.at(x, m.at)
            val p = a.numeric0(); val q = b.numeric0()
            if (!p.mod.isFinite() || !q.mod.isFinite() || Math.abs(p.im) + Math.abs(q.im) > 1e-9 * (1 + p.mod + q.mod)) return@all false
            // Not defined at the point itself, even if it could be patched.
            if (listOf(c.left, c.right).any { e -> e.nodes().any { n -> n is Pow && n.exp is Num && n.exp.isReal && n.exp.re.sign < 0 && n.base.has(x) && n.base.at(x, m.at).numeric0().mod < 1e-9 } }) return@all false
            val same = if (m.approx) (p - q).mod < 1e-8 * (1 + p.mod) else isZero(simplify(a - b))
            if (same) c.op in listOf("≤", "≥", "=") else when (c.op) { "<", "≤" -> p.re < q.re; ">", "≥" -> p.re > q.re; else -> false }
        } catch (e: OutOfTime) { throw e } catch (_: MathError) { false }
    }

    private fun between(points: List<Double>): Boolean {
        val v = points.map { p -> all.indices.all { holds(it, p) } }
        // A change of sign without a mark means that one was missed.
        if (v.distinct().size > 1) throw MathError("NO FORMULA FOUND")
        return v[0]
    }

    private fun inside(a: Double, b: Double) = (1..19).map { a + (b - a) * (it / 20.0 + .003) }

    // ---- putting the pieces together ----

    private fun straight(marks: List<Mark>): Region {
        val n = marks.size
        if (n == 0) { val yes = between(listOf(-997.3, -31.7, -3.3, -.41, .37, 2.9, 41.3, 1003.1)); return Region(emptyList(), if (yes) "TRUE FOR EVERY $x" else "NO SOLUTION") }
        val steps = listOf(.003, .11, .57, 1.3, 4.7, 19.1, 97.0, 703.0)
        val open = (0..n).map { i -> between(if (i == 0) steps.map { marks[0].v - it } else if (i == n) steps.map { marks[n - 1].v + it } else inside(marks[i - 1].v, marks[i].v)) }
        val on = marks.map(::holdsAt)
        fun name(i: Int) = if (i == 0) "$x<${show(marks[0])}" else if (i == n) "$x>${show(marks[n - 1])}" else "${show(marks[i - 1])}<$x<${show(marks[i])}"
        t.add("try a value in each piece", null, *(0..n).map { "${name(it)}:\"  ${if (open[it]) "true" else "false"}\"" }.toTypedArray())
        if (open.all { it }) {
            val out = marks.indices.filter { !on[it] }
            return if (out.isEmpty()) Region(emptyList(), "TRUE FOR EVERY $x") else Region(listOf(Piece(out.joinToString(",  ") { "$x≠${show(marks[it])}" }, out.joinToString(",  ") { "$x≠${show(marks[it], true)}" }.takeIf { out.any { rough(marks[it]) } })), null)
        }
        val lines = ArrayList<Piece>()
        var i = 0
        while (i <= n) {
            if (open[i]) {
                var j = i
                while (j < n && on[j] && open[j + 1]) j++
                val lo = if (i == 0) null else marks[i - 1] to on[i - 1]
                val hi = if (j == n) null else marks[j] to on[j]
                fun text(plain: Boolean) = line(lo?.let { show(it.first, plain) to it.second }, hi?.let { show(it.first, plain) to it.second })
                lines += Piece(text(false), if (rough(lo?.first) || rough(hi?.first)) text(true) else null)
                i = j + 1
            } else {
                // A single point standing alone.
                if (i < n && on[i] && !open[i + 1]) lines += Piece("$x${if (marks[i].approx) "≈" else "="}${show(marks[i])}", if (rough(marks[i])) "$x=${show(marks[i], true)}" else null)
                i++
            }
        }
        return Region(lines, if (lines.isEmpty()) "NO SOLUTION" else if (marks.any { it.approx }) "THE ENDS ARE ROUNDED" else null)
    }

    private fun line(lo: Pair<String, Boolean>?, hi: Pair<String, Boolean>?): String = when {
        lo == null -> "$x${if (hi!!.second) "≤" else "<"}${hi.first}"
        hi == null -> "$x${if (lo.second) "≥" else ">"}${lo.first}"
        else -> "${lo.first}${if (lo.second) "≤" else "<"}$x${if (hi.second) "≤" else "<"}${hi.first}"
    }

    /** One turn around the circle, then the same again every period. */
    private fun round(marks: List<Mark>, period: Expr): Region {
        val T = period.numeric0().re
        val n = marks.size
        if (n == 0) return Region(emptyList(), if (between(inside(0.0, T))) "TRUE FOR EVERY $x" else "NO SOLUTION")
        val open = (0 until n).map { i -> between(inside(marks[i].v, if (i + 1 < n) marks[i + 1].v else marks[0].v + T)) }
        val on = marks.map(::holdsAt)
        val k = Letters.fresh(listOf(x), "k", "n")
        val K = Sym(k, whole = true)
        fun at(i: Int, turns: Int) = simplify(marks[i].at + period * Num.of(turns.toLong()))
        fun shown(e: Expr, approx: Boolean) = (if (approx) shortDigits(e) + "+" + s(period * K) else s(expand(e + period * K)))
        t.add("it repeats every `${flat(period)}`: try a value in each piece of one turn", null, *(0 until n).map { i -> "${s(marks[i].at)}<$x<${s(at((i + 1) % n, if (i + 1 < n) 0 else 1))}:\"  ${if (open[i]) "true" else "false"}\"" }.toTypedArray())
        if (open.all { it } && on.all { it }) return Region(emptyList(), "TRUE FOR EVERY $x")
        val note = "$k IS ANY WHOLE NUMBER"
        if (open.all { it }) return Region(marks.indices.filter { !on[it] }.map { Piece("$x≠${shown(marks[it].at, marks[it].approx)}") }, note)
        val lines = ArrayList<Pair<Double, String>>()
        for (i in 0 until n) {
            // Pieces start where the one before doesn't hold, or doesn't reach.
            if (open[i] && !(open[(i + n - 1) % n] && on[i])) {
                var j = i
                while (on[(j + 1) % n] && open[(j + 1) % n]) j++
                val end = j + 1
                // Start from a negative angle rather than run past a full turn.
                val back = if (at(end % n, end / n).numeric0().re > T + 1e-9) -1 else 0
                val lo = at(i, back)
                val hi = at(end % n, end / n + back)
                val approx = marks[i].approx || marks[end % n].approx
                lines += lo.numeric0().re to line(shown(lo, approx) to on[i], shown(hi, approx) to on[end % n])
            }
            if (on[i] && !open[i] && !open[(i + n - 1) % n]) lines += marks[i].v to "$x=${shown(marks[i].at, marks[i].approx)}"
        }
        return Region(lines.sortedBy { it.first }.map { Piece(it.second) }, if (lines.isEmpty()) "NO SOLUTION" else note)
    }
}
