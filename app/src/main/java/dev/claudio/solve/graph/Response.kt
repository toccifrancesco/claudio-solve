package dev.claudio.solve.graph

import dev.claudio.solve.cas.approximate
import dev.claudio.solve.cas.at
import dev.claudio.solve.cas.coeffs
import dev.claudio.solve.cas.has
import dev.claudio.solve.cas.linear
import dev.claudio.solve.cas.polyRoots
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.cas.together
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.prod
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow

/** The frequency response of a transfer function H(s), as a Bode pair or as a Nyquist curve. */
class Loop(val h: Expr, val s: String, override val letters: List<String>, val label: String, val nyquist: Boolean) : Plot

/** Where |H| is 1 or its phase −180°: [margin] is in degrees or in dB. */
class Crossing(val w: Double, val margin: Double)

/**
 * H(s) = N(s)/D(s)·e^{−delay·s} along s = iω, with a value for every loose letter.
 * Everything about the closed loop is for unit negative feedback: 1/(1+H).
 */
class Response(val loop: Loop, values: Map<String, Double> = emptyMap()) {
    private val num: List<Double>
    private val den: List<Double>
    val delay: Double
    val zeros: List<Cx>
    val poles: List<Cx>
    /** The gain with every factor written as 1 − s/r. */
    val k0: Double
    /** Zeros at the origin, less the poles there. */
    val atZero: Int

    init {
        var h = loop.letters.fold(loop.h) { e, n -> e.at(n, approximate(values[n] ?: 1.0)) }
        h = simplify(h)
        var late = 0.0
        val fs = (h as? Prod)?.factors ?: listOf(h)
        h = prod(fs.filter { f ->
            val a = if (f is Pow && f.base == E && f.exp.has(loop.s)) linear(f.exp, loop.s) else null
            if (a != null) late -= real(a.first) else return@filter true
            // e^{−2s+1}: the 1 is only gain.
            false
        } + fs.mapNotNull { f -> if (f is Pow && f.base == E && f.exp.has(loop.s)) linear(f.exp, loop.s)?.let { dev.claudio.solve.math.pow(E, it.second) } else null })
        if (late < 0) throw MathError("e^{+s} LOOKS INTO THE FUTURE")
        delay = late
        val (n, d) = together(h)
        fun list(e: Expr) = (coeffs(e, loop.s) ?: throw MathError("NEEDS A FRACTION IN ${loop.s}")).map(::real)
        num = list(n); den = list(d)
        if (num.all { it == 0.0 }) throw MathError("NEEDS A FUNCTION OF ${loop.s}")
        fun roots(c: List<Double>) = if (c.size < 2) emptyList() else {
            // Roots at the origin are exactly there; the others are found with numbers.
            val o = c.indexOfFirst { it != 0.0 }
            List(o) { Cx.ZERO } + polyRoots(c.drop(o).map { Cx(it / c.last()) }).map { z -> Cx(if (abs(z.re) < 1e-7 * z.mod) 0.0 else z.re, if (abs(z.im) < 1e-9 * z.mod) 0.0 else z.im) }
        }
        zeros = roots(num); poles = roots(den)
        atZero = zeros.count { it.mod == 0.0 } - poles.count { it.mod == 0.0 }
        k0 = num.first { it != 0.0 } / den.first { it != 0.0 }
    }

    private fun real(e: Expr): Double {
        val v = e.numeric()
        if (abs(v.im) > 1e-9 * (1 + v.mod)) throw MathError("NEEDS REAL COEFFICIENTS")
        return v.re
    }

    fun at(s: Cx): Cx {
        fun poly(c: List<Double>) = c.foldRight(Cx.ZERO) { a, acc -> acc * s + Cx(a) }
        val v = poly(num) / poly(den)
        return if (delay == 0.0) v else v * (s * Cx(-delay)).exp()
    }
    fun at(w: Double) = at(Cx(0.0, w))

    fun gain(w: Double) = 20 * log10(at(w).mod)

    /** How much one factor 1 − iω/r turns, without ever jumping by a full turn. */
    private fun turn(r: Cx, w: Double): Double {
        if (r.mod == 0.0) return 90.0
        val m = r.re * r.re + r.im * r.im
        val y = -w * r.re / m
        val x = 1 - w * r.im / m
        // On the axis, as if there were still a little damping.
        return Math.toDegrees(if (y == 0.0) (if (x < 0) PI else 0.0) else atan2(y, x))
    }
    private val sign by lazy {
        if (k0 > 0) return@lazy 0.0
        // −1 is half a turn either way: the one that stays nearer to 0 overall.
        val end = zeros.sumOf { turn(it, 1e12) } - poles.sumOf { turn(it, 1e12) }
        if (end > 0) -180.0 else 180.0
    }
    /** Continuous, in degrees. */
    fun phase(w: Double): Double {
        val whole = sign + zeros.sumOf { turn(it, w) } - poles.sumOf { turn(it, w) } - Math.toDegrees(w * delay)
        // The factors say which turn it is on, H itself the exact angle: a triple root is only known to a few digits.
        val h = at(w)
        if (h.mod == 0.0 || !h.mod.isFinite()) return whole
        val off = Math.toDegrees(h.arg) - whole
        return whole + (off - 360 * Math.rint(off / 360)).let { if (abs(it) < 1) it else 0.0 }
    }

    // ---- the straight lines ----

    /** Where the asymptotes change slope. */
    val corners: List<Double> = (zeros + poles).map { it.mod }.filter { it > 0 }.sorted().fold(ArrayList()) { l, w -> l.also { if (it.isEmpty() || w > it.last() * (1 + 1e-7)) it += w } }

    fun gainLine(w: Double): Double {
        fun of(r: Cx) = if (r.mod == 0.0) 20 * log10(w) else if (w > r.mod) 20 * log10(w / r.mod) else 0.0
        return 20 * log10(abs(k0)) + zeros.sumOf(::of) - poles.sumOf(::of)
    }

    /** A real root turns from a tenth to ten times its frequency; a pair faster, the less it is damped. */
    fun phaseLine(w: Double): Double {
        fun of(r: Cx): Double {
            if (r.mod == 0.0) return 90.0
            val spread = maxOf(abs(r.re) / r.mod, 1e-3)
            val u = ((log10(w / r.mod) + spread) / (2 * spread)).coerceIn(0.0, 1.0)
            return 90 * u * if (r.re > 0) -1 else 1
        }
        return sign + zeros.sumOf(::of) - poles.sumOf(::of) - Math.toDegrees(w * delay)
    }

    /** The bends of both lines, so that they are drawn as straight as they are. */
    val bends: List<Double> by lazy { (corners + (zeros + poles).filter { it.mod > 0 }.flatMap { r -> val z = maxOf(abs(r.re) / r.mod, 1e-3); listOf(r.mod * 10.0.pow(-z), r.mod * 10.0.pow(z)) }).sorted() }

    // ---- crossovers ----

    /** From well before the first thing that happens to well after the last. */
    private val span: Pair<Double, Double> = run {
        val at = ArrayList(corners)
        if (atZero != 0) at += abs(k0).pow(-1.0 / atZero)
        val high = zeros.size - poles.size
        if (high != 0) at += abs(num.last { it != 0.0 } / den.last { it != 0.0 }).pow(-1.0 / high)
        if (delay > 0) at += PI / delay
        val good = at.filter { it.isFinite() && it > 0 }.ifEmpty { listOf(1.0) }
        good.min() to good.max()
    }
    /** Closer together near every corner, where a sharp resonance could hide; log₁₀ω, gain and phase, worked out once. */
    private val grid: Array<DoubleArray> by lazy {
        val a = log10(span.first) - 3; val b = log10(span.second) + 3
        val n = ((b - a) * 60).toInt().coerceIn(300, 4000)
        val near = doubleArrayOf(1e-6, 1e-4, 1e-3, 4e-3, 1e-2)
        // What a delay does it does evenly in ω, not in its logarithm.
        val late = if (delay > 0) (1..600).map { log10(it * .1 / delay) }.filter { it in a..b } else emptyList()
        val u = ((0..n).map { a + (b - a) * (it + .31) / (n + 1) } + corners.flatMap { w -> near.flatMap { listOf(log10(w) - it, log10(w) + it) } } + late).sorted().toDoubleArray()
        arrayOf(u, DoubleArray(u.size) { gain(10.0.pow(u[it])) }, DoubleArray(u.size) { phase(10.0.pow(u[it])) })
    }
    private fun scan(ys: DoubleArray, line: Double, step: Double, f: (Double) -> Double): List<Double> {
        val us = grid[0]
        val out = ArrayList<Double>()
        for (i in 1 until us.size) {
            val y0 = ys[i - 1] - line; val y1 = ys[i] - line
            if (y0.isFinite() && y1.isFinite() && (y0 < 0) != (y1 < 0) && abs(y1 - y0) < step) {
                var lo = us[i - 1]; var hi = us[i]
                repeat(60) { val m = (lo + hi) / 2; if ((f(10.0.pow(m)) - line < 0) == (y0 < 0)) lo = m else hi = m }
                out += 10.0.pow((lo + hi) / 2)
            }
        }
        return out
    }

    /** |H| = 1 at every frequency: only the phase changes. */
    val allPass by lazy { (0..40).all { abs(gain(10.0.pow(log10(span.first) - 2 + it * (log10(span.second / span.first) + 4) / 40))) < 1e-7 } }

    /** Where |H| = 1, each with its phase margin. */
    val gainCrossings: List<Crossing> by lazy {
        if (allPass) emptyList()
        else scan(grid[1], 0.0, Double.MAX_VALUE, ::gain).map { w -> Crossing(w, wrap(phase(w) + 180)) }
    }
    /** Where the phase is −180° (or a full turn from there), each with its gain margin. */
    val phaseCrossings: List<Crossing> by lazy {
        // With a delay it goes round for ever: a few are enough.
        val low = listOf(1e-3, 1.0, 1e3).minOf { phase(span.second * it) }.coerceAtLeast(-3000.0)
        val high = maxOf(phase(span.first * 1e-3), phase(span.second), 180.0) + 360
        val turns = ceil((low - 180) / 360).toInt()..floor((high + 180) / 360).toInt()
        turns.flatMap { k -> scan(grid[2], 360.0 * k - 180, 90.0, ::phase) }.distinct().sorted()
            .filter { w -> val h = at(w); h.re < 0 && abs(h.im) < 1e-6 * h.mod }.map { Crossing(it, -gain(it)) }.take(12)
    }
    private fun wrap(d: Double) = d - 360 * ceil((d - 180) / 360)

    /** The one nearest to trouble; when the loop is already unstable, one that says so. */
    private fun worst(l: List<Crossing>) = (l.filter { it.margin < 0 }.takeIf { it.isNotEmpty() && (closedRight ?: 0) > 0 } ?: l).minByOrNull { abs(it.margin) }
    val phaseMargin by lazy { worst(gainCrossings) }
    val gainMargin by lazy { worst(phaseCrossings) }

    // ---- the closed loop ----

    /** Open-loop poles with a positive real part. */
    val unstable get() = poles.count { it.re > 0 }

    /** Poles of 1/(1+H) on the right; null when one sits on the axis itself. */
    val closedRight: Int? by lazy {
        if (delay > 0) return@lazy winding()?.let { it + unstable }
        val c = (0 until maxOf(num.size, den.size)).map { k -> (num.getOrElse(k) { 0.0 }) + den.getOrElse(k) { 0.0 } }.dropLastWhile { abs(it) < 1e-14 }
        if (c.size < 2) return@lazy 0
        val o = c.indexOfFirst { abs(it) > 1e-13 * c.maxOf(::abs) }
        if (o > 0) return@lazy null
        val r = polyRoots(c.map { Cx(it / c.last()) })
        if (r.any { abs(it.re) < 1e-7 * (1e-3 + it.mod) }) null else r.count { it.re > 0 }
    }

    /** Clockwise turns of H(iω) around −1, ω from −∞ to +∞. */
    val encirclements: Int? get() = closedRight?.minus(unstable)

    /** The same, counted along the curve; around the poles on the axis it goes by on the right. */
    fun winding(): Int? {
        if (zeros.size > poles.size) return null
        val scale = maxOf(span.second, 1e-3)
        val on = poles.filter { it.re == 0.0 && it.im >= 0 }.map { it.im }.distinct().sorted()
        val gaps = (on + corners.filter { it > 0 }).sorted().let { l -> (listOf(span.first) + l.zipWithNext { a, b -> b - a }.filter { it > 1e-9 * scale }).min() }
        val eps = minOf(gaps, span.first) * 1e-3
        var total = 0.0
        fun piece(path: (Double) -> Cx, a: Double, b: Double) {
            fun f(t: Double) = at(path(t)) + Cx.ONE
            fun go(a: Double, fa: Cx, b: Double, fb: Cx, depth: Int) {
                val d = (fb / fa).arg
                if (depth > 6 && abs(d) < .3 || depth > 40) { total += d; return }
                val m = (a + b) / 2; val fm = f(m)
                go(a, fa, m, fm, depth + 1); go(m, fm, b, fb, depth + 1)
            }
            go(a, f(a), b, f(b), 0)
        }
        var from = 0.0
        for (w in on) {
            if (w > 0) piece({ t -> Cx(0.0, t) }, from, w - eps)
            piece({ t -> Cx(eps * kotlin.math.cos(t), w + eps * kotlin.math.sin(t)) }, if (w == 0.0) 0.0 else -PI / 2, PI / 2)
            from = w + eps
        }
        val top = maxOf(scale, delay.let { if (it > 0) 50 / it else 0.0 }) * 1e4
        // With a delay it keeps circling, but ever closer to 0: it stops mattering once |H| < 1.
        val last = (gainCrossings.maxOfOrNull { it.w } ?: from).coerceAtLeast(from + eps)
        val end = if (delay > 0 && zeros.size < poles.size) last * 1.5 + span.second else top
        piece({ u -> Cx(0.0, 10.0.pow(u)) }, log10(maxOf(from, eps)), log10(end))
        if (from == 0.0) piece({ t -> Cx(0.0, t) }, 0.0, eps)
        // What is left to get to H(∞), in a straight line.
        val h = if (zeros.size == poles.size && delay == 0.0) Cx(num.last() / den.last()) else Cx.ZERO
        if (delay == 0.0 || zeros.size < poles.size) total += ((h + Cx.ONE) / (at(end) + Cx.ONE)).arg else return null
        val turns = -2 * total / (2 * PI)
        return if (abs(turns - Math.rint(turns)) > .02) null else Math.rint(turns).toInt()
    }

    /** In words, and whether it is good news. */
    val verdict: Pair<String, Boolean?> get() = when (val z = closedRight) {
        null -> if (zeros.size > poles.size && delay > 0) "CLOSED LOOP: CAN'T TELL" to null else "CLOSED LOOP ON THE EDGE OF STABILITY" to null
        0 -> "CLOSED LOOP STABLE" to true
        else -> "CLOSED LOOP UNSTABLE: $z ${if (z == 1) "POLE" else "POLES"} ON THE RIGHT" to false
    }

    // ---- frames ----

    /** Decades to look at, as powers of ten. */
    val decades: Pair<Double, Double> by lazy {
        val at = corners + listOfNotNull(phaseMargin?.w, gainMargin?.w)
        val lo = (at.minOrNull() ?: 1.0); val hi = (at.maxOrNull() ?: 1.0)
        floor(log10(lo) - .7) to ceil(log10(hi) + .7)
    }

    /** The upper half of the Nyquist curve: (ω, H(iω)), closer together where it bends. */
    val path: List<Pair<Double, Cx>> by lazy {
        val out = ArrayList<Pair<Double, Cx>>()
        val a = log10(span.first) - 4; val b = log10(span.second) + if (delay > 0) 1.5 else 4.0
        fun go(u: Double, p: Cx, v: Double, q: Cx, depth: Int) {
            val m = (u + v) / 2; val r = at(10.0.pow(m))
            val far = maxOf(p.mod, q.mod, .05)
            val off = hypot(r.re - (p.re + q.re) / 2, r.im - (p.im + q.im) / 2)
            if (depth < 5 || depth < 14 && off > far * 6e-4) { go(u, p, m, r, depth + 1); go(m, r, v, q, depth + 1) } else { out += 10.0.pow(m) to r; out += 10.0.pow(v) to q }
        }
        // Apart at every pole on the axis, where the curve leaves for infinity.
        val stops = (listOf(a) + poles.filter { it.re == 0.0 && it.im > 0 }.map { log10(it.im) }.distinct().sorted() + b)
        for ((u, v) in stops.zipWithNext()) {
            val e = (v - u) * 1e-5
            val p = at(10.0.pow(u + e))
            if (out.isNotEmpty()) out += Double.NaN to Cx(Double.NaN)
            out += 10.0.pow(u + e) to p
            go(u + e, p, v - e, at(10.0.pow(v - e)), 0)
        }
        out
    }

    /** Around −1 and as much of the curve as doesn't run away. */
    fun fit(aspect: Double): Frame {
        val open = poles.any { it.re == 0.0 }
        val near = path.filter { !it.first.isNaN() && (!open || it.second.mod < 3.0) }.map { it.second }
        val xs = near.map { it.re } + listOf(-1.0, 0.0); val ys = near.map { abs(it.im) } + .5
        val w = maxOf(xs.max() - xs.min(), ys.max() * 2 / aspect) * 1.25
        val cx = (xs.max() + xs.min()) / 2
        return Frame(cx - w / 2, cx + w / 2, -w * aspect / 2, w * aspect / 2)
    }

    companion object {
        /** The letter H depends on, and the ones left to be given a value. */
        fun loop(h: Expr, label: String, nyquist: Boolean): Loop {
            val names = h.symbols()
            val s = listOf("s", "p").firstOrNull { it in names } ?: names.singleOrNull() ?: throw MathError("NEEDS A FUNCTION OF s")
            return Loop(h, s, names - s, label, nyquist)
        }
    }
}
