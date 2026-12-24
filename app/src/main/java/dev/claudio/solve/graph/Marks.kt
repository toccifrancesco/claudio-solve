package dev.claudio.solve.graph

import dev.claudio.solve.math.Expr
import kotlin.math.abs
import kotlin.math.hypot

enum class MarkKind(val title: String) {
    ZERO("zero"), CROSSING("meet"), PEAK("maximum"), DIP("minimum"), ASYMPTOTE("asymptote"), HOLE("hole"), POINT("point"),
}

/** A point worth naming. [curve] is the number of the curve it is on; [exact] is its x when a formula gives it. */
class Mark(val kind: MarkKind, val x: Double, val y: Double, val curve: Int = 0, val exact: Expr? = null, val exactY: Expr? = null)

object Marks {
    private const val SAMPLES = 1600

    private class Sampled(val f: (Double) -> Double, val a: Double, val b: Double) {
        // Slightly irregular, so that no round number (a zero, a pole) falls exactly on a sample by design.
        val x = DoubleArray(SAMPLES + 1) { a + (b - a) * (it + (if (it in 1 until SAMPLES) .31 * ((it * 7) % 5 - 2) / 2 else 0.0)) / SAMPLES }
        val y = DoubleArray(SAMPLES + 1) { f(x[it]) }
        /** How big the values usually are: "nothing" has to be small next to this. */
        val size = y.filter { !it.isNaN() }.map { abs(it) }.sorted().let { if (it.isEmpty()) 1.0 else it[it.size / 2].coerceIn(1e-12, 1e12) }
    }

    /** Halves [lo, hi] around a change of sign down to neighbouring doubles. */
    private fun halve(f: (Double) -> Double, a: Double, b: Double): Pair<Double, Double>? {
        var lo = a; var hi = b
        val up = f(lo) > 0
        repeat(200) {
            val m = (lo + hi) / 2
            if (m <= lo || m >= hi) return lo to hi
            var y = f(m)
            if (y.isNaN()) {
                // Right on the pole, most likely: it is between these two all the same.
                if (hi - lo < 1e-12 * (1 + abs(m))) return lo to hi
                y = f(m + (hi - m) * .01)
                if (y.isNaN()) return null
            }
            if (y == 0.0) return m to m
            if ((y > 0) == up) lo = m else hi = m
        }
        return lo to hi
    }

    /** A number that was meant to be round: 0.30000000000000004 is .3, 1e-17 is nothing. */
    private fun tidy(x: Double, width: Double): Double {
        if (abs(x) < width * 1e-13) return 0.0
        return java.math.BigDecimal(x).round(java.math.MathContext(14)).toDouble().let { if (abs(it - x) < width * 1e-13) it else x }
    }

    private enum class Turn { SMOOTH, EXPLODES, JUMPS }

    /** ln takes equal steps towards −∞, √ takes smaller and smaller ones. */
    private fun logs(y: List<Double>): Boolean {
        if (y.any { it.isNaN() }) return false
        val gaps = y.zipWithNext { p, q -> q - p }
        return gaps.all { it > 0 == gaps[0] > 0 } && gaps.zipWithNext().all { (p, q) -> abs(q) > .8 * abs(p) } && abs(gaps[2]) > 1e-6 * (abs(y[0]) + abs(gaps[0]))
    }

    /** What f does at a place where its sign, or its slope's sign, changes. */
    private fun around(f: (Double) -> Double, x: Double, width: Double, size: Double): Turn {
        val sides = listOf(-1, 1).map { s -> listOf(1e-4, 1e-6, 1e-8, 1e-10).map { f(x + s * it * width) } }
        if (sides.any(::logs)) return Turn.EXPLODES
        if (sides.any { s -> s.none { it.isNaN() } && abs(s[2]) > size && abs(s[2]) > 1.5 * abs(s[1]) && abs(s[1]) > 1.5 * abs(s[0]) }) return Turn.EXPLODES
        val (l, r) = sides.map { it[2] }
        return if (!l.isNaN() && !r.isNaN() && abs(l - r) > 1e-3 * (size + abs(l)) && abs(l - r) > .5 * abs(sides[0][1] - sides[1][1])) Turn.JUMPS else Turn.SMOOTH
    }

    /**
     * Zeros, peaks, dips, vertical asymptotes and holes of f between [a] and [b]. [slope] is its derivative, when there is one.
     * What is between two samples and changes nothing on either side goes unseen.
     */
    fun of(f: (Double) -> Double, slope: ((Double) -> Double)?, a: Double, b: Double, curve: Int = 0, holes: List<Double> = emptyList()): List<Mark> {
        val s = Sampled(f, a, b)
        val w = b - a
        val out = ArrayList<Mark>()
        fun near(kind: MarkKind, x: Double) = out.any { it.kind == kind && abs(it.x - x) < w * 1e-9 }
        fun zero(x0: Double) { val x = tidy(x0, w); if (!near(MarkKind.ZERO, x)) out += Mark(MarkKind.ZERO, x, 0.0, curve) }
        fun wall(x0: Double) { val x = tidy(x0, w); if (!near(MarkKind.ASYMPTOTE, x)) out += Mark(MarkKind.ASYMPTOTE, x, Double.NaN, curve) }

        for (i in 0 until SAMPLES) {
            val (xa, xb) = s.x[i] to s.x[i + 1]
            val (ya, yb) = s.y[i] to s.y[i + 1]
            if (ya.isNaN() && yb.isNaN()) continue
            if (ya.isNaN() || yb.isNaN()) { edge(f, xa, xb, ya.isNaN(), s, w).let { (x, kind) ->
                if (kind == MarkKind.ZERO) zero(x) else if (kind != null) wall(x)
                else {
                    // Between where it starts and the next sample it may still go through zero.
                    val from = if (ya.isNaN()) f(x) else ya; val to = if (yb.isNaN()) f(x) else yb
                    if (!from.isNaN() && !to.isNaN() && (from > 0) != (to > 0)) halve(f, if (ya.isNaN()) x else xa, if (yb.isNaN()) x else xb)?.let { (l, _) -> if (abs(l - x) > w * 1e-9) zero(l) }
                }
            }; continue }
            if (ya == 0.0) { if (i == 0 || s.y[i - 1] != 0.0 && yb != 0.0) zero(xa); continue }
            if (yb != 0.0 && (ya > 0) != (yb > 0)) {
                val (lo, hi) = halve(f, xa, xb) ?: continue
                val x = if (abs(f(lo)) < abs(f(hi))) lo else hi
                when (around(f, x, w, minOf(s.size, maxOf(abs(ya), abs(yb))))) { Turn.SMOOTH -> zero(x); Turn.EXPLODES -> wall(x); Turn.JUMPS -> {} }
            }
        }
        if (slope != null) turns(f, slope, s, w, { x -> wall(x) }) { x, kind ->
            val y = f(x)
            if (!y.isNaN()) {
                // Touching the axis without crossing it.
                val beside = maxOf(abs(f(x - w * 1e-3)), abs(f(x + w * 1e-3))).let { if (it.isNaN()) s.size else it }
                if (abs(y) <= 1e-9 * beside) zero(x)
                if (!near(kind, x)) out += Mark(kind, tidy(x, w), if (abs(y) <= 1e-12 * beside) 0.0 else y, curve)
            }
        }
        for (x in holes) if (x in a..b && f(x).isNaN()) {
            val l = f(x - w * 1e-7); val r = f(x + w * 1e-7)
            if (l.isNaN() || r.isNaN() || abs(l - r) > 1e-3 * (abs(l) + abs(r)) + 1e-5 || out.any { it.kind == MarkKind.ASYMPTOTE && abs(it.x - x) < w * 1e-7 }) continue
            // Beside a hole rounding makes ripples.
            out.removeAll { abs(it.x - x) < w * 1e-4 }
            fun mean(h: Double) = (f(x - h) + f(x + h)) / 2
            val y = (4 * mean(w * 1e-4) - mean(w * 2e-4)) / 3
            out += Mark(MarkKind.HOLE, x, if (y.isNaN()) (l + r) / 2 else java.math.BigDecimal(y).round(java.math.MathContext(9)).toDouble().let { if (abs(it) < 1e-9 * s.size) 0.0 else it }, curve)
        } else if (x in a..b && out.none { it.kind == MarkKind.HOLE && it.x == x } && f(x) == 0.0) zero(x)
        return out.sortedBy { it.x }
    }

    /** Where the slope changes sign, or jumps from one to the other as |x| does at 0. */
    private fun turns(f: (Double) -> Double, slope: (Double) -> Double, s: Sampled, w: Double, wall: (Double) -> Unit, found: (Double, MarkKind) -> Unit) {
        var last = -1
        val d = DoubleArray(s.x.size) { if (s.y[it].isNaN()) Double.NaN else slope(s.x[it]) }
        for (i in d.indices) {
            if (d[i].isNaN()) { if (s.y[i].isNaN()) last = -1; continue }
            if (d[i] == 0.0) continue
            if (last >= 0 && (d[last] > 0) != (d[i] > 0)) {
                val flat = i - last > 1 && (last + 1 until i).all { d[it] == 0.0 } && i - last > 3
                val (lo, hi) = halve(slope, s.x[last], s.x[i]) ?: halve({ x -> slope(x).let { if (it.isNaN()) d[last] else it } }, s.x[last], s.x[i])!!
                val x = tidy((lo + hi) / 2, w)
                val kind = if (d[last] > 0) MarkKind.PEAK else MarkKind.DIP
                if (!flat) when (around(f, x, w, s.size)) { Turn.EXPLODES -> wall(x); Turn.JUMPS -> {}; Turn.SMOOTH -> found(x, kind) }
            }
            last = i
        }
    }

    /** Where f stops being real: a zero if it gets there at zero, an asymptote if it runs away. */
    private fun edge(f: (Double) -> Double, xa: Double, xb: Double, noneFirst: Boolean, s: Sampled, w: Double): Pair<Double, MarkKind?> {
        var none = if (noneFirst) xa else xb
        var real = if (noneFirst) xb else xa
        repeat(200) { val m = (none + real) / 2; if (m == none || m == real) return@repeat; if (f(m).isNaN()) none = m else real = m }
        val x = tidy(real, w)
        val way = if (noneFirst) 1 else -1
        val steps = listOf(1e-3, 1e-5, 1e-7, 1e-9).map { f(x + way * it * w) }
        if (steps.any { it.isNaN() }) return real to null
        if (logs(steps) || abs(steps[3]) > s.size && steps.zipWithNext().all { (p, q) -> abs(q) > 1.5 * abs(p) }) return x to MarkKind.ASYMPTOTE
        // x·ln x gets as close to (0, 0) as one likes, but it isn't there.
        val end = f(x).let { if (it.isNaN() && x != 0.0) f(real) else it }
        return if (abs(end) <= 1e-6 * s.size && abs(end) <= 1e-3 * abs(steps[0])) x to MarkKind.ZERO else real to null
    }

    /** Where two curves have the same height. */
    fun crossings(f: (Double) -> Double, g: (Double) -> Double, slope: ((Double) -> Double)?, a: Double, b: Double, first: Int, second: Int): List<Mark> =
        of({ x -> f(x) - g(x) }, slope, a, b).filter { it.kind == MarkKind.ZERO }.mapNotNull { m ->
            val y = g(m.x).let { if (it.isNaN()) f(m.x) else it }
            // The same curve twice meets itself everywhere.
            if (y.isNaN()) null else Mark(MarkKind.CROSSING, m.x, y, second * 100 + first)
        }

    /** Where F = 0 and G = 0 meet in the frame: Newton from every square of a net where both could vanish. */
    fun crossings(f: (Double, Double) -> Double, g: (Double, Double) -> Double, v: Frame, first: Int, second: Int, n: Int = 90): List<Mark> {
        val out = ArrayList<Mark>()
        val dx = v.w / n; val dy = v.h / n
        fun net(h: (Double, Double) -> Double) = Array(n + 1) { j -> DoubleArray(n + 1) { i -> h(v.x0 + (i + .013) * dx, v.y0 + (j + .017) * dy) } }
        val nf = net(f); val ng = net(g)
        fun change(m: Array<DoubleArray>, i: Int, j: Int): Boolean {
            // A square around, so that a tangency next door isn't missed.
            var lo = false; var hi = false
            for (q in maxOf(0, j - 1)..minOf(n, j + 2)) for (p in maxOf(0, i - 1)..minOf(n, i + 2)) m[q][p].let { if (it > 0) hi = true else if (it <= 0) lo = true }
            return lo && hi
        }
        for (j in 0 until n) for (i in 0 until n) {
            if (!change(nf, i, j) || !change(ng, i, j)) continue
            var x = v.x0 + (i + .5) * dx; var y = v.y0 + (j + .5) * dy
            var ok = false
            for (step in 0 until 60) {
                val a = f(x, y); val b = g(x, y)
                val hx = dx * 1e-5; val hy = dy * 1e-5
                val fx = (f(x + hx, y) - f(x - hx, y)) / (2 * hx); val fy = (f(x, y + hy) - f(x, y - hy)) / (2 * hy)
                val gx = (g(x + hx, y) - g(x - hx, y)) / (2 * hx); val gy = (g(x, y + hy) - g(x, y - hy)) / (2 * hy)
                val det = fx * gy - fy * gx
                if (det == 0.0 || det.isNaN()) break
                val ex = (a * gy - b * fy) / det; val ey = (fx * b - gx * a) / det
                x -= ex; y -= ey
                if (abs(x - v.x0 - (i + .5) * dx) > 4 * dx || abs(y - v.y0 - (j + .5) * dy) > 4 * dy) break
                if (hypot(ex / dx, ey / dy) < 1e-7) { ok = true; break }
            }
            if (!ok || x !in v.x0..v.x1 || y !in v.y0..v.y1 || out.any { abs(it.x - x) < 1e-2 * dx && abs(it.y - y) < 1e-2 * dy }) continue
            fun clean(t: Double, width: Double) = java.math.BigDecimal(t).round(java.math.MathContext(8)).toDouble().let { if (abs(t) < 1e-8 * width) 0.0 else if (abs(it - t) < 1e-8 * width) it else t }
            out += Mark(MarkKind.CROSSING, clean(x, v.w), clean(y, v.h), second * 100 + first)
        }
        return out.sortedWith(compareBy({ it.x }, { it.y }))
    }
}
