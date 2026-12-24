package dev.claudio.solve.graph

import dev.claudio.solve.cas.num
import dev.claudio.solve.cas.nodes
import dev.claudio.solve.cas.s
import dev.claudio.solve.cas.spikes
import dev.claudio.solve.cas.Condition
import dev.claudio.solve.cas.End
import dev.claudio.solve.cas.Spot
import dev.claudio.solve.cas.Trace
import dev.claudio.solve.cas.at
import dev.claudio.solve.cas.diff
import dev.claudio.solve.cas.has
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.solveEquation
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.div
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
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.times

/** What a typed line looks like when it is drawn. [letters] are the ones left over: each gets a value by hand. */
sealed interface Plot {
    val letters: List<String>
}

/** One curve, y = f(x) or, when [level], f(x, y) = 0. [slope] is the derivative of a y = f(x). [track] stands in for f when there is no formula, only numbers. */
class Curve(val label: Row, val f: Expr, val level: Boolean = false, val slope: Expr? = null, val track: ((Double) -> Double)? = null)

/** Between which x the area under the first curve is filled; null is an infinite bound. */
class Span(val from: Expr?, val to: Expr?, val total: Expr)

/**
 * Curves on a plane, [across] going right and [up] going up. [where] are conditions that must hold together: the part of the axis
 * (of the plane, when they have both letters) where they do is lit. [points] are marked as they are; [spikes] are impulses, where and how strong.
 * The first look is at [window], or from the moment [onward] on; with [cut] there is nothing before it.
 */
class Flat(
    val across: String, val up: String, override val letters: List<String>, val curves: List<Curve>,
    val where: List<Condition> = emptyList(), val span: Span? = null, val points: List<Pair<Expr, Expr>> = emptyList(), val divisors: List<Expr> = emptyList(), val spikes: List<Pair<Expr, Expr>> = emptyList(),
    val window: Pair<Expr, Expr>? = null, val onward: Expr? = null, val cut: Boolean = false,
) : Plot {
    val levels get() = curves.any { it.level } || where.any { it.left.has(up) || it.right.has(up) }
    /** Angles are read better in fractions of π. */
    val turns get() = curves.none { it.level } && curves.any { c -> wave(c.f, across) }
}

/** Surfaces: the height [up] over the plane of [x] and [y]. */
class Relief(val x: String, val y: String, val up: String, override val letters: List<String>, val sheets: List<Curve>) : Plot

/** Zeros and poles of a function of [z]. */
class Plane(val z: String, override val letters: List<String>, val spots: List<Spot>, val note: String?) : Plot

/** sin(x), cos(2x), tan(x/3)... but not sin(πx), which is at home among whole numbers. */
private fun wave(e: Expr, x: String): Boolean = e.has(x) && when (e) {
    is Fn -> e.f in setOf(F.SIN, F.COS, F.TAN) && pure(e.arg, x) || wave(e.arg, x)
    is Sum -> e.terms.any { wave(it, x) }
    is Prod -> e.factors.any { wave(it, x) }
    is Pow -> wave(e.base, x) || wave(e.exp, x)
    else -> false
}
private fun pure(arg: Expr, x: String): Boolean = try { diff(arg, x).let { it is Num || it is Sym } } catch (_: MathError) { false }

object Plots {
    /** Which letter goes along the axis when nobody says: x, then time and angles, and data last. */
    private val order = listOf("x", "t", "θ", "φ", "ω", "s", "z", "u", "v", "r", "y").let { it + (Letters.all - it.toSet()) }
    private fun rank(names: Collection<String>) = names.distinct().sortedBy { order.indexOf(it) }

    /** Null when there is nothing to draw. [across] and [space] are what the user picked, if they did. */
    fun read(row: Row, env: Env, across: String? = null, space: Boolean? = null): Plot? = try {
        Letters.complex(env.complex) { plot(row, env, across, space) }
    } catch (e: OutOfTime) { null } catch (e: MathError) { null } catch (e: StackOverflowError) { null } catch (e: ArithmeticException) { null }

    private fun plot(row: Row, env: Env, across: String?, space: Boolean?): Plot? {
        if (Solver.isPoles(row)) return Solver.plane(row, env).let { p -> if (p.spots.list.isEmpty()) null else Plane(p.z, rank(p.names - p.z), p.spots.list, p.spots.note) }
        if (Solver.isLoop(row)) return Solver.loop(row, env).let { l -> Response(l); Loop(l.h, l.s, rank(l.letters), l.label, l.nyquist) }
        if (Tokens.letters(row).any { it in env.complex }) return null
        Solver.unknown(row)?.let { return solution(row, env, it, across) }
        val only = row.items.singleOrNull() as? Box
        fun parse(r: Row): Expr = Parser(r, env).parse().also { if (it is Mat) throw MathError("NOT A SINGLE NUMBER") }
        val rows = if (only?.kind == BoxKind.SYSTEM) only.slots else listOf(row)
        val cuts = rows.map { r -> r.items.indices.filter { i -> (r.items[i] as? Glyph)?.t.let { it in Tokens.relations || it == Tokens.EQUALS } } }
        fun sides(r: Row, cut: List<Int>) = (listOf(-1) + cut + r.items.size).zipWithNext().map { (a, b) -> Solver.part(r, a + 1, b) }

        if (rows.any { r -> r.items.any { it is Glyph && it.t in Tokens.relations } }) return region(rows.zip(cuts).flatMap { (r, c) ->
            val parts = sides(r, c)
            val values = parts.map(::parse)
            c.mapIndexed { i, at -> Piece(parts[i], parts[i + 1], Condition(values[i], values[i + 1], (r.items[at] as Glyph).t)) }
        }, env, across)
        if (rows.size > 1) {
            if (cuts.any { it.size != 1 }) return null
            return system(rows.zip(cuts).map { (r, c) -> sides(r, c).let { (a, b) -> Triple(parse(a), parse(b), r) } }, env)
        }
        if (cuts[0].size > 1) return null
        if (cuts[0].size == 1) return sides(row, cuts[0]).let { (a, b) -> equation(a, b, parse(a), parse(b), env, across, space) }

        when (only?.kind) {
            BoxKind.TAYLOR -> {
                val x = name(only.slots[0]) ?: return null
                val f = parse(only.slots[3])
                val a = parse(only.slots[1])
                val p = parse(row)
                return Flat(x, up(x, f), rank(f.symbols() + p.symbols()) - x, listOf(curve(only.slots[3], f, x), curve(row, p, x)), points = listOf(a to p), divisors = env.divisors)
            }
            BoxKind.LIMIT -> {
                val x = name(only.slots[0]) ?: return null
                env.alone = true
                Parser(row, env).parse()
                val f = parse(only.slots[2])
                if (!f.has(x)) return null
                val end = (env.limit?.end as? End.At)?.value?.takeIf { it.isRealExpr() }
                val point = Row().also { r -> only.slots[1].items.filter { (it as? Glyph)?.t !in Tokens.sides }.forEach { r.add(it.copy()) } }
                val a = if (point.items.any { (it as? Glyph)?.t == "∞" }) null else parse(point)
                // At infinity the limit is a line the curve leans on.
                val lines = listOfNotNull(curve(only.slots[2], f, x), if (a == null && end != null) Curve(Show.row(end), end, slope = Num.ZERO) else null)
                return Flat(x, up(x, f), rank(lines.flatMap { it.f.symbols() } + a?.symbols().orEmpty()) - x, lines, points = if (a != null && end != null) listOf(a to end) else emptyList(), divisors = env.divisors)
            }
            BoxKind.HARMONICS -> {
                val t = name(only.slots[0]) ?: return null
                val p = parse(row)
                val lo = parse(only.slots[1]); val hi = parse(only.slots[2])
                val f = simplify(parse(only.slots[4]))
                // The signal itself goes on for ever, one period after the other.
                val whole = if ((f.symbols() - t + lo.symbols() + hi.symbols()).isEmpty()) {
                    val one = Real(f, listOf(t)); val a = real(lo); val w = real(hi) - a
                    Curve(only.slots[4], Num.ZERO, track = { x -> one(a + (x - a) - w * Math.floor((x - a) / w)) })
                } else null
                return Flat(t, up(t, f), rank(p.symbols()) - t, listOfNotNull(curve(Tokens.read("\"${only.slots[3]} harmonics\""), p, t), whole), window = simplify(lo - (hi - lo) / num(2)) to simplify(hi + (hi - lo) / num(2)))
            }
            BoxKind.AREA -> parse(row).takeIf { it.isConst() }?.let { total ->
                val x = name(only.slots[3]) ?: return null
                val f = parse(only.slots[2])
                fun bound(r: Row): Expr? = if (r.items.any { (it as? Glyph)?.t == "∞" }) null else parse(r)
                return Flat(x, up(x, f), emptyList(), listOf(curve(only.slots[2], f, x)), span = Span(bound(only.slots[0]), bound(only.slots[1]), total), divisors = env.divisors)
            }
            else -> {}
        }
        return value(row, parse(row), null, env, across, space)
    }

    /** The solutions of a differential equation; the constants still free get a ruler each. */
    private fun solution(row: Row, env: Env, of: Pair<String, String>, across: String?): Plot? {
        val (y, x) = of
        val r = Solver.odeAnswer(row, env, of)
        val starts = Solver.starts(row, env, of).filter { it.order == 0 }.map { it.at to it.value }
        val label = Row().also { it.add(Glyph(y)) }
        r.track?.let { t -> return Flat(x, y, emptyList(), listOf(Curve(label, Num.ZERO, track = { t(it) })), points = starts, onward = starts.firstOrNull()?.first) }
        val names = r.curves.flatMap { c -> c.value?.symbols() ?: c.implicit!!.let { (a, b) -> a.symbols() + b.symbols() } }.distinct()
        val along = across?.takeIf { it in names } ?: x
        val curves = r.curves.map { c -> c.value?.let { v -> smooth(v, along).first.let { curve(if (r.curves.size == 1) label else Show.row(v), it, along) } } ?: c.implicit!!.let { (a, b) -> Curve(Tokens.read("${s(a)}=${s(b)}"), a - b, level = true) } }
        val spikes = r.curves.singleOrNull()?.value?.let { smooth(it, along).second }.orEmpty()
        return Flat(along, y, rank(names) - along - y, curves, points = if (along == x) starts else emptyList(), spikes = spikes,
            onward = if (along != x) null else starts.firstOrNull()?.first ?: if (r.zero) Num.ZERO else null, cut = along == x && r.zero)
    }

    /** The function without its impulses, and the impulses. */
    private fun smooth(f: Expr, x: String): Pair<Expr, List<Pair<Expr, Expr>>> {
        if (f.nodes().none { it is Fn && it.has(x) && (it.f == F.DELTA || it.f == F.DELTA1 || it.f == F.DELTA2) }) return f to emptyList()
        return spikes(f, x)
    }

    private class Piece(val left: Row, val right: Row, val c: Condition)

    private fun name(r: Row) = (r.items.singleOrNull() as? Glyph)?.t?.takeIf { it in Tokens.variables }
    private fun up(across: String, vararg f: Expr) = listOf("y", "f").first { n -> n != across && f.none { it.has(n) } }
    private fun curve(label: Row, f: Expr, x: String) = Curve(label, f, slope = try { diff(f, x) } catch (e: OutOfTime) { throw e } catch (_: MathError) { null })

    /** Something with letters in it: a curve, or a surface when it has both x and y. */
    private fun value(label: Row, f: Expr, dependent: String?, env: Env, across: String?, space: Boolean?): Plot? {
        val names = rank(f.symbols())
        if (names.isEmpty()) return null
        if (names.size > 1 && (space ?: (across == null && "x" in names && "y" in names))) {
            val (x, y) = if ("x" in names && "y" in names) listOf("x", "y") else names.take(2)
            return Relief(x, y, dependent ?: listOf("z", "f").first { it !in names }, names - x - y, listOf(Curve(label, f)))
        }
        val x = across?.takeIf { it in names } ?: names[0]
        val up = dependent ?: up(x, f)
        // The way back from Laplace says nothing about what was before 0.
        val late = x == "t" && Solver.spansAll(label, "ilaplace")
        smooth(f, x).let { (rest, spikes) -> if (spikes.isNotEmpty()) {
            val imaginary = !rest.isRealExpr() || spikes.any { !it.second.isRealExpr() }
            val parts = if (imaginary) listOf(Curve(Tokens.read("Re($label)"), fn(F.RE, rest)), Curve(Tokens.read("Im($label)"), fn(F.IM, rest))) else listOf(curve(label, rest, x))
            return Flat(x, up, names - x, parts, divisors = env.divisors, spikes = spikes.filter { it.second.isRealExpr() }, onward = if (late) Num.ZERO else null, cut = late)
        } }
        // e^{jx} is two curves: its real part and its imaginary part.
        if (!f.isRealExpr() && neverReal(f, names)) {
            val re = fn(F.RE, f); val im = fn(F.IM, f)
            return Flat(x, up, names - x, listOf(Curve(Tokens.read("Re($label)"), re), Curve(Tokens.read("Im($label)"), im)), divisors = env.divisors)
        }
        return Flat(x, up, names - x, listOf(curve(label, f, x)), divisors = env.divisors, onward = if (late) Num.ZERO else null, cut = late)
    }

    private fun neverReal(f: Expr, names: List<String>): Boolean {
        val r = Real(f, names)
        return (1..9).all { k -> r(*DoubleArray(names.size) { i -> (k - 5.3) * .7 + i }).isNaN() } && (1..9).any { k ->
            try { f.numeric(names.withIndex().associate { (i, n) -> n to Cx((k - 5.3) * .7 + i) }).let { it.re.isFinite() && it.im.isFinite() } } catch (_: MathError) { false }
        }
    }

    private fun equation(l: Row, r: Row, a: Expr, b: Expr, env: Env, across: String?, space: Boolean?): Plot? {
        val names = rank(a.symbols() + b.symbols())
        if (names.isEmpty()) return null
        // "y = ..." and "V = R·I" define a letter; in "x² = a" there is x to look for.
        fun defines(s: Expr, other: Expr) = (s as? Sym)?.name?.takeIf { n -> !other.has(n) && !other.isConst() && !(n == "x" && other.has("y")) }
        val left = defines(a, b)
        val right = defines(b, a)?.takeIf { it == "y" || it == "z" }
        if (left != null) return value(r, b, left, env, across, space)
        if (right != null) return value(l, a, right, env, across, space)
        if ("x" in names && "y" in names && across == null) {
            val whole = Row().also { t -> l.items.forEach { t.add(it.copy()) }; t.add(Glyph("=")); r.items.forEach { t.add(it.copy()) } }
            if ("z" in names) return sheets(listOf(Triple(a, b, whole)), names, env)
            return Flat("x", "y", names - "x" - "y", listOf(Curve(whole, a - b, level = true)), divisors = env.divisors)
        }
        val x = across?.takeIf { it in names } ?: names[0]
        return Flat(x, up(x, a, b), names - x, sidesOf(l, r, a, b, x), divisors = env.divisors)
    }

    /** Both sides as curves, meeting at the solutions; "= 0" is the axis itself. */
    private fun sidesOf(l: Row, r: Row, a: Expr, b: Expr, x: String) =
        listOf(l to a, r to b).filter { (_, e) -> !(e is Num && e.isZero) }.map { (t, e) -> curve(t, e, x) }

    /** The height, worked out from each equation: a sphere has two. */
    private fun sheets(all: List<Triple<Expr, Expr, Row>>, names: List<String>, env: Env): Plot? {
        val sheets = all.flatMap { (a, b, row) ->
            val r = solveEquation(a, b, "z", Trace())
            if (r.roots.isEmpty() || r.roots.any { it.approx || it.value.symbols().any { n -> n !in names } }) return null
            r.roots.map { Curve(row, it.value) }
        }
        return Relief("x", "y", "z", names - listOf("x", "y", "z").toSet(), sheets)
    }

    private fun system(all: List<Triple<Expr, Expr, Row>>, env: Env): Plot? {
        val names = rank(all.flatMap { it.first.symbols() + it.second.symbols() })
        if (listOf("x", "y", "z").all { it in names }) return sheets(all, names, env)
        val (x, y) = when { "x" in names && "y" in names -> "x" to "y"; names.size == 2 -> names[0] to names[1]; else -> return null }
        return Flat(x, y, names - x - y, all.map { (a, b, row) ->
            if (a is Sym && a.name == y && !b.has(y)) curve(row, b, x) else if (b is Sym && b.name == y && !a.has(y)) curve(row, a, x) else Curve(row, a - b, level = true)
        }, divisors = env.divisors)
    }

    private fun region(all: List<Piece>, env: Env, across: String?): Plot? {
        val names = rank(all.flatMap { it.c.left.symbols() + it.c.right.symbols() })
        if (names.isEmpty()) return null
        val conditions = all.map { it.c }
        val plane = all.any { it.c.op != "=" } && "x" in names && "y" in names && across == null
        if (plane) return Flat("x", "y", names - "x" - "y", all.map { p ->
            val label = Row().also { t -> p.left.items.forEach { t.add(it.copy()) }; t.add(Glyph(p.c.op)); p.right.items.forEach { t.add(it.copy()) } }
            val (a, b) = p.c.left to p.c.right
            if (a is Sym && a.name == "y" && !b.has("y")) curve(label, b, "x") else if (b is Sym && b.name == "y" && !a.has("y")) curve(label, a, "x") else Curve(label, a - b, level = true)
        }, where = conditions, divisors = env.divisors)
        val x = across?.takeIf { it in names } ?: names[0]
        val curves = all.flatMap { sidesOf(it.left, it.right, it.c.left, it.c.right, x) }.distinctBy { it.f }
        return Flat(x, up(x, *curves.map { it.f }.toTypedArray()), names - x, curves, where = conditions, divisors = env.divisors)
    }

    /** The first graph with the curves of the others on it, as far as they run along the same letter. */
    fun together(first: Flat, others: List<Flat>): Flat {
        val same = others.filter { it.across == first.across }
        if (same.isEmpty()) return first
        val all = listOf(first) + same
        return Flat(first.across, first.up, rank(all.flatMap { it.letters }).filter { it != first.across && !(first.levels && it == first.up) }, all.flatMap { it.curves }, first.where, first.span, all.flatMap { it.points }, all.flatMap { it.divisors }, first.spikes, first.window, first.onward, first.cut)
    }

    private class Known(val v: Double, val e: Expr)

    /** The marks of a graph without loose letters, with a formula beside the number wherever the solver has one. */
    fun exact(plot: Flat, marks: List<Mark>, frame: Frame): List<Mark> {
        if (plot.letters.isNotEmpty() || plot.levels) return marks
        // The walls of tan and its like stand at simple fractions of π.
        fun turns(m: Mark): Expr? = (1L..12L).firstNotNullOfOrNull { d -> (m.x / Math.PI * d).let { q -> if (kotlin.math.abs(q - Math.rint(q)) < 1e-10 * (1 + kotlin.math.abs(q)) && Math.rint(q) != 0.0) Num.of(Math.rint(q).toLong(), d) * Pi else null } }
        val x = plot.across
        fun roots(f: Expr): List<Known> = try {
            solveEquation(f, Num.ZERO, x, Trace()).roots.filter { !it.approx }.flatMap { r ->
                val k = r.value.symbols().firstOrNull { it != x }
                if (k == null) listOf(Known(real(r.value), r.value))
                else family(r.value, k, frame)
                }.filter { !it.v.isNaN() }
        } catch (e: OutOfTime) { throw e } catch (_: MathError) { emptyList() }
        fun value(c: Curve, at: Expr) = try { simplify(c.f.at(x, at)).takeIf { it.isRealExpr() } } catch (e: OutOfTime) { throw e } catch (_: MathError) { null }

        val sources = HashMap<String, List<Known>>()
        fun lookup(key: String, f: () -> Expr) = sources.getOrPut(key) { roots(f()) }
        return marks.map { m ->
            if (plot.curves[m.curve % 100].track != null || plot.curves[m.curve / 100].track != null) return@map m
            if (m.kind == MarkKind.ASYMPTOTE) return@map if (plot.turns) Mark(m.kind, m.x, m.y, m.curve, turns(m)) else m
            val known = when (m.kind) {
                MarkKind.ZERO -> lookup("z${m.curve}") { plot.curves[m.curve].f }
                MarkKind.PEAK, MarkKind.DIP -> plot.curves[m.curve].slope?.let { s -> lookup("d${m.curve}") { simplify(s) } }.orEmpty()
                MarkKind.CROSSING -> lookup("c${m.curve}") { plot.curves[m.curve % 100].f - plot.curves[m.curve / 100].f }
                else -> emptyList()
            }
            val k = known.firstOrNull { kotlin.math.abs(it.v - m.x) < 1e-8 * (frame.w + kotlin.math.abs(m.x)) }
                // A triple zero is so flat that numbers alone miss it by a little.
                ?: known.firstOrNull { m.kind == MarkKind.ZERO && kotlin.math.abs(it.v - m.x) < 1e-4 * frame.w && flat(plot, m, it.v) } ?: return@map m
            val at = simplify(k.e)
            Mark(m.kind, k.v, m.y, m.curve, at, if (m.kind == MarkKind.ZERO) null else value(plot.curves[m.curve % 100], at))
        }
    }

    private fun flat(plot: Flat, m: Mark, x: Double): Boolean {
        val f = Real(plot.curves[m.curve].f, listOf(plot.across))
        val d = maxOf(kotlin.math.abs(m.x - x), 1e-9)
        return kotlin.math.abs(f((m.x + x) / 2)) < 1e-6 * kotlin.math.abs(f(x + 100 * d))
    }

    private fun real(e: Expr) = try { e.numeric().let { if (kotlin.math.abs(it.im) < 1e-12 * (1 + it.mod)) it.re else Double.NaN } } catch (_: MathError) { Double.NaN }

    /** π/6 + 2πk for every k that lands in sight. */
    private fun family(e: Expr, k: String, frame: Frame): List<Known> {
        val a = real(e.at(k, Num.ZERO))
        val step = real(e.at(k, Num.ONE)) - a
        val (from, to) = listOf((frame.x0 - a) / step, (frame.x1 - a) / step).sorted()
        val range = if (from.isFinite() && to - from < 400) Math.floor(from).toLong()..Math.ceil(to).toLong() else -40L..40L
        return range.map { n -> e.at(k, Num.of(n)).let { Known(real(it), it) } }
    }
}
