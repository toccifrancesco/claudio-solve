package dev.claudio.solve.graph

import kotlin.math.abs

/** Chooses what to look at: the piece of the plane where something happens. */
object Fit {
    /**
     * A frame for y = f(x) curves. [aspect] is the canvas's height over its width; [keep] are points that must be in sight.
     */
    fun flat(curves: List<Pair<(Double) -> Double, ((Double) -> Double)?>>, keep: List<Pair<Double, Double>> = emptyList(), turns: Boolean = false, window: Pair<Double, Double>? = null, onward: Double? = null): Frame {
        // Everything of interest at three sizes; the nearest to 0 decides.
        val found = ArrayList<Mark>()
        for (reach in listOf(10.0, 200.0, 5000.0)) {
            found.clear()
            for ((i, c) in curves.withIndex()) {
                found += Marks.of(c.first, c.second, -reach, reach, i).filter { abs(it.x) < reach * .999 && (it.kind == MarkKind.ASYMPTOTE || abs(it.y) < 1e6) }
                for (j in 0 until i) found += Marks.crossings(c.first, curves[j].first, null, -reach, reach, j, i)
            }
            if (found.isNotEmpty()) break
        }
        val xs = found.map { it.x }.distinctBy { Math.round(it * 1e6) }.sortedBy { abs(it) } + emptyList()
        val span = if (turns) 2 * Math.PI else 5.0
        var (a, b) = -span to span
        if (xs.size > 8) {
            // A wave: a few turns of it, symmetric when it goes both ways.
            val r = abs(xs[8]) * 1.05
            a = if (xs.any { it < 0 }) -r else 0.0; b = if (xs.any { it > 0 }) r else 0.0
            if (turns && r < 2 * Math.PI && r > 1.5) { if (a < 0) a = -2 * Math.PI; if (b > 0) b = 2 * Math.PI }
        } else if (xs.isNotEmpty()) {
            val lo = xs.min(); val hi = xs.max()
            val wide = maxOf(hi - lo, if (xs.size == 1) maxOf(1.0, abs(lo)) * 4 else (hi - lo) * 1.0, 1e-6)
            if (!turns || wide > 4 * Math.PI) { a = lo - wide * .45; b = hi + wide * .45 }
            // The origin is worth having when it is near.
            if (a > 0 && a < wide * .8) a = -wide * .1
            if (b < 0 && -b < wide * .8) b = wide * .1
        }
        for ((x, _) in keep) if (x.isFinite()) { val m = (b - a) * .25; if (x - m < a) a = x - m; if (x + m > b) b = x + m }
        window?.let { (lo, hi) -> a = lo; b = hi }
        // What starts at one moment is watched from there on, for as long as it takes to settle.
        onward?.let { from -> val w = settles(curves[0].first, from) ?: (b - a); a = from - w * .06; b = from + w }
        // Don't leave half the canvas empty where f isn't real.
        val alive = (0..400).map { a + (b - a) * it / 400 }.filter { x -> curves.any { !it.first(x).isNaN() } }
        if (alive.size > 4) {
            val w = alive.last() - alive.first()
            a = maxOf(a, alive.first() - w * .18); b = minOf(b, alive.last() + w * .18)
        }
        val ys = up(curves.map { it.first }, a, b, found.filter { it.x in a..b && !it.y.isNaN() }.map { it.y } + keep.map { it.second })
        return Frame(a, b, ys.first, ys.second)
    }

    /** How long it takes until most of the change is in the first fifth: five time constants of e^{−t/τ}, whatever τ is. */
    private fun settles(f: (Double) -> Double, from: Double): Double? {
        var l = 1e-9
        while (l < 1e7) {
            val ys = (0..400).map { f(from + l * (it + .01) / 400) }
            if (ys.any { it.isNaN() }) return null
            val steps = ys.zipWithNext { p, q -> abs(q - p) }
            val all = steps.sum()
            if (all.isInfinite()) return null
            if (all > 1e-9 * (abs(ys[0]) + 1e-12) && steps.take(80).sum() > .6 * all) return l
            l *= 1.25
        }
        return null
    }

    /** Heights that show the marks and most of the curves; what runs off to infinity is cut. */
    fun up(curves: List<(Double) -> Double>, a: Double, b: Double, keep: List<Double>): Pair<Double, Double> {
        val each = curves.map { f -> (0..600).map { f(a + (b - a) * (it + .37) / 601) }.filter { it.isFinite() }.sorted() }.filter { it.isNotEmpty() }
        if (each.isEmpty()) return -5.0 to 5.0
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        for (y in each) {
            fun q(k: Double) = y[(k * (y.size - 1)).toInt()]
            val middle = q(.85) - q(.15)
            // Without poles or steep powers the whole curve fits.
            lo = minOf(lo, if (q(.15) - y.first() < 2.5 * middle + 1e-12) y.first() else q(.15) - middle * .6)
            hi = maxOf(hi, if (y.last() - q(.85) < 2.5 * middle + 1e-12) y.last() else q(.85) + middle * .6)
        }
        val seen = keep.filter { it.isFinite() }
        if (seen.isNotEmpty()) {
            // With marks to show, a power that shoots up at the ends doesn't get to flatten them.
            val m0 = minOf(seen.min(), 0.0); val m1 = maxOf(seen.max(), 0.0)
            val room = m1 - m0
            if (room > 0) { if (hi > m1 + room * 1.5) hi = m1 + room * 1.5; if (lo < m0 - room * 1.5) lo = m0 - room * 1.5 }
            lo = minOf(lo, m0); hi = maxOf(hi, m1)
        }
        // The axis is worth having when it is near.
        if (lo > 0 && lo < (hi - lo) * 1.5) lo = 0.0
        if (hi < 0 && -hi < (hi - lo) * 1.5) hi = 0.0
        if (hi - lo < 1e-9 * maxOf(1.0, abs(hi))) { val r = maxOf(1.0, abs(hi)); lo -= r; hi += r }
        val pad = (hi - lo) * .1
        return lo - pad to hi + pad
    }

    /** A square frame around F(x, y) = 0 curves: the smallest that holds what is closed, or a common one. */
    fun level(fs: List<(Double, Double) -> Double>, aspect: Double): Frame {
        fun square(r: Double) = Frame(-r, r, -r, r).square(aspect)
        for (r in listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0)) {
            val f = square(r * 1.3)
            val v = View(f, 300.0, 300.0 * aspect)
            val points = fs.map { Curves.level(it, v, 10.0).flatMap { p -> (0 until p.size).map { i -> p.xy[2 * i] to p.xy[2 * i + 1] } } }
            if (points.any { it.isEmpty() }) continue
            val out = points.any { ps -> ps.any { (x, y) -> x < 12 || x > v.w - 12 || y < 12 || y > v.h - 12 } }
            if (!out) return f
        }
        return square(6.0)
    }

    /** Around the zeros and poles, with the axes. */
    fun plane(at: List<Pair<Double, Double>>, aspect: Double, circle: Boolean): Frame {
        val near = at.sortedBy { Math.hypot(it.first, it.second) }.take(12)
        var r = near.maxOfOrNull { maxOf(abs(it.first), abs(it.second) / aspect) } ?: 1.0
        if (r < 1e-9) r = 1.0
        if (circle) r = maxOf(r, 1.0)
        return Frame(-r * 1.4, r * 1.4, -r * 1.4 * aspect, r * 1.4 * aspect)
    }
}
