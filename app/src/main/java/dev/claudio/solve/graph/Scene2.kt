package dev.claudio.solve.graph

import dev.claudio.solve.math.MathError
import dev.claudio.solve.cas.has
import dev.claudio.solve.cas.solveEquation
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.cas.Trace
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Num

/** A flat graph with a value for each of its loose letters, ready to be measured and drawn. */
class Scene2(val plot: Flat, private val values: Map<String, Double> = emptyMap()) {
    private val free = plot.letters.map { values[it] ?: 1.0 }.toDoubleArray()

    private fun along(e: Expr): (Double) -> Double {
        val f = Real(e, listOf(plot.across) + plot.letters)
        // Its own array: strokes and marks are worked out on different threads.
        return { x -> f(x, *free) }
    }
    private fun over(e: Expr): (Double, Double) -> Double {
        val f = Real(e, listOf(plot.across, plot.up) + plot.letters)
        return { x, y -> f(x, y, *free) }
    }
    private fun fixed(e: Expr): Double = Real(e, plot.letters)(*free)

    private val lines = plot.curves.map { if (it.level) null else (it.track ?: along(it.f)).let { f -> if (!plot.cut) f else fixed(plot.onward!!).let { from -> { x -> if (x < from) Double.NaN else f(x) } } } }
    private val slopes = plot.curves.map { c -> c.slope?.takeIf { !c.level }?.let(::along) }
    private val levels = plot.curves.map { if (it.level) over(it.f) else null }

    fun function(i: Int): (Double) -> Double = lines[i]!!
    fun level(i: Int): (Double, Double) -> Double = levels[i] ?: lines[i]!!.let { f -> { x, y -> y - f(x) } }

    /** How steep it is at x; null for a curve given by an equation. */
    fun slope(i: Int, x: Double): Double? = slopes[i]?.let { it(x) }?.takeIf { it.isFinite() }

    fun strokes(i: Int, v: View): List<Path2> = lines[i]?.let { Curves.trace(it, v) } ?: Curves.level(levels[i]!!, v)

    /** Points given with the question: where a series starts, what a limit tends to. */
    val points: List<Pair<Double, Double>> by lazy { plot.points.map { (a, b) -> fixed(a).let { x -> x to Real(b, listOf(plot.across) + plot.letters)(x, *free) } }.filter { !it.first.isNaN() && !it.second.isNaN() } }

    /** Impulses: where, and how strong. */
    val spikes: List<Pair<Double, Double>> by lazy { plot.spikes.map { (a, w) -> fixed(a) to fixed(w) }.filter { !it.first.isNaN() && !it.second.isNaN() } }

    /** From where to where the area goes, clipped to what is in sight. */
    fun span(v: Frame): Pair<Double, Double>? = plot.span?.let { s ->
        val a = s.from?.let(::fixed) ?: Double.NEGATIVE_INFINITY; val b = s.to?.let(::fixed) ?: Double.POSITIVE_INFINITY
        if (a.isNaN() || b.isNaN()) null else (minOf(a, b).coerceIn(v.x0, v.x1) to maxOf(a, b).coerceIn(v.x0, v.x1)).takeIf { it.first < it.second }
    }

    // ---- where the conditions hold ----

    private val whole = plot.where.isNotEmpty() && plot.where.any { it.left.has(plot.up) || it.right.has(plot.up) }
    private val tests: List<(Double, Double) -> Boolean> = plot.where.map { c ->
        val l = over(c.left); val r = over(c.right)
        val test: (Double, Double) -> Boolean = { x, y -> val a = l(x, y); val b = r(x, y); when (c.op) { "<" -> a < b; ">" -> a > b; "≤" -> a <= b; "≥" -> a >= b; else -> a == b } }
        test
    }
    /** A region of the plane is lit; otherwise only a part of the axis is. */
    val shaded get() = whole
    fun holds(x: Double, y: Double = 0.0) = tests.all { it(x, y) }

    /** The stretches of the axis where every condition holds. */
    fun stretches(v: Frame, n: Int = 1200): List<Pair<Double, Double>> {
        if (plot.where.isEmpty() || whole) return emptyList()
        val out = ArrayList<Pair<Double, Double>>()
        fun x(i: Int) = v.x0 + v.w * (i + .137) / n
        fun change(a: Double, b: Double): Double { var lo = a; var hi = b; val was = holds(a); repeat(50) { val m = (lo + hi) / 2; if (holds(m) == was) lo = m else hi = m }; return (lo + hi) / 2 }
        var start: Double? = if (holds(x(-1))) v.x0 else null
        for (i in 0..n) {
            val now = holds(x(i))
            if (now && start == null) start = change(x(i - 1), x(i))
            if (!now && start != null) { out += start to change(x(i - 1), x(i)); start = null }
        }
        start?.let { out += it to v.x1 }
        return out
    }

    // ---- what is worth naming ----

    /** Where something was divided by zero as it was typed: (x²−1)/(x−1) has no value at 1. */
    private fun holes(v: Frame): List<Double> {
        val x = plot.across
        return plot.divisors.filter { it.has(x) && it.symbols().all { n -> n == x || n in plot.letters } }.flatMap { d ->
            val f = along(d)
            Marks.of(f, null, v.x0, v.x1).filter { it.kind == MarkKind.ZERO }.map { it.x } + touching(d)
        }.distinctBy { Math.round(it * 1e9) }
    }
    private fun touching(d: Expr): List<Double> = if (plot.letters.isNotEmpty()) emptyList() else try {
        solveEquation(d, Num.ZERO, plot.across, Trace()).roots.filter { it.value.symbols().isEmpty() }.map { fixed(it.value) }.filter { !it.isNaN() }
    } catch (_: MathError) { emptyList() }

    /** Zeros, turning points, asymptotes, holes and crossings in sight (left and right of it too: heights don't matter). */
    fun marks(v: Frame): List<Mark> {
        val holes = if (plot.divisors.isEmpty()) emptyList() else holes(v)
        val out = ArrayList<Mark>()
        for (i in plot.curves.indices) {
            val f = lines[i]
            if (f == null) {
                // An equation's curve: where it meets the axes.
                val g = levels[i]!!
                out += Marks.of({ x -> g(x, 0.0) }, null, v.x0, v.x1, i).filter { it.kind == MarkKind.ZERO }
                if (plot.curves.size == 1) out += Marks.of({ y -> g(0.0, y) }, null, v.y0, v.y1, i).filter { it.kind == MarkKind.ZERO && it.x != 0.0 }.map { Mark(MarkKind.POINT, 0.0, it.x, i) }
            } else {
                // A curve with a hole in it isn't defined there, even when what is left after simplifying is.
                val pierced: (Double) -> Double = if (holes.isEmpty()) f else { x -> if (x in holes) Double.NaN else f(x) }
                val constant = plot.curves[i].track == null && !plot.curves[i].f.has(plot.across)
                if (!constant) out += Marks.of(pierced, slopes[i], v.x0, v.x1, i, holes)
            }
            for (j in 0 until i) out += if (f != null && lines[j] != null) {
                Marks.crossings(f, lines[j]!!, null, v.x0, v.x1, j, i)
            } else Marks.crossings(level(i), level(j), v, j, i)
        }
        // On a graph of two curves the crossings are what was asked for.
        return out.filter { it.kind != MarkKind.ZERO || plot.curves.size == 1 || out.none { c -> c.kind == MarkKind.CROSSING && c.x == it.x && c.y == it.y } }
    }

    /** Where to look first; [aspect] is height over width. */
    fun fit(aspect: Double): Frame {
        if (plot.levels) {
            val f = Fit.level(plot.curves.indices.map(::level), aspect)
            return f
        }
        val some = plot.curves.indices.map { lines[it]!! to slopes[it] }
        val ends = plot.span?.let { s -> listOfNotNull(s.from, s.to).map(::fixed).filter { it.isFinite() }.map { x -> x to lines[0]!!(x) } }.orEmpty()
        // A missing point is easy to overlook: near the middle it's always in sight.
        val missing = if (plot.divisors.isEmpty()) emptyList() else holes(Frame(-10.0, 10.0, -10.0, 10.0)).flatMap { x -> lines.mapNotNull { f ->
            val l = f!!(x - 1e-5); val r = f(x + 1e-5)
            if (kotlin.math.abs(l - r) < 1e-2) x to (l + r) / 2 else null
        } }.sortedBy { kotlin.math.abs(it.first) }.take(2)
        return Fit.flat(some, points + ends + missing + spikes.filter { kotlin.math.abs(it.first) < 1e4 }, plot.turns, plot.window?.let { (a, b) -> fixed(a) to fixed(b) }?.takeIf { it.second > it.first }, plot.onward?.let(::fixed)?.takeIf { it.isFinite() })
    }
}
