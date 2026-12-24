package dev.claudio.solve.graph

import kotlin.math.abs

/** Points one after the other: x, y, x, y... already in pixels. */
class Path2(val xy: FloatArray) { val size get() = xy.size / 2 }

private class Pen {
    val done = ArrayList<Path2>()
    private var now = FloatArray(256)
    private var n = 0
    fun to(x: Double, y: Double) {
        if (n + 2 > now.size) now = now.copyOf(now.size * 2)
        now[n++] = x.toFloat(); now[n++] = y.toFloat()
    }
    fun lift() { if (n >= 4) done += Path2(now.copyOf(n)); n = 0 }
}

/** From the plane to a canvas [w] × [h] pixels. */
class View(val frame: Frame, val w: Double, val h: Double) {
    fun px(x: Double) = (x - frame.x0) / frame.w * w
    fun py(y: Double) = (frame.y1 - y) / frame.h * h
    fun x(px: Double) = frame.x0 + px / w * frame.w
    fun y(py: Double) = frame.y1 - py / h * frame.h
}

object Curves {
    /** A stretch this short, in pixels, has stopped being a curve: either it is steep or it is broken. */
    private const val SHORT = 1.0 / 512
    private const val MOST = 60_000

    /** y = f(x) as strokes, broken where the function jumps, explodes or stops being real. */
    fun trace(f: (Double) -> Double, v: View, step: Double = 2.0): List<Path2> {
        val pen = Pen()
        var left = MOST
        val far = v.h * 1.5
        // Far outside the canvas only the side matters.
        fun up(x: Double): Double { left--; return f(x).let { y -> if (y.isNaN()) y else v.py(y).coerceIn(-far, v.h + far) } }
        fun seen(y: Double) = y > -v.h * .2 && y < v.h * 1.2

        /** The curve goes from (a, ya) to (b, yb), and the pen is already on a. */
        fun go(a: Double, ya: Double, b: Double, yb: Double) {
            val m = (a + b) / 2
            if (ya.isNaN() && yb.isNaN()) return
            if (ya.isNaN() != yb.isNaN()) {
                // Where it starts or ends: halve down to the last real value.
                var real = if (ya.isNaN()) b else a
                var none = if (ya.isNaN()) a else b
                var y = if (ya.isNaN()) yb else ya
                repeat(40) { val c = (real + none) / 2; val yc = up(v.x(c)); if (yc.isNaN()) none = c else { real = c; y = yc } }
                if (ya.isNaN()) { pen.lift(); pen.to(real, y); go(real, y, b, yb) } else { if (b - a > SHORT) go(a, ya, real, y) else pen.to(real, y); pen.lift() }
                return
            }
            val ym = up(v.x(m))
            if (ym.isNaN()) { if (b - a > SHORT) { go(a, ya, m, ym); go(m, ym, b, yb) } else { pen.lift(); pen.to(b, yb) }; return }
            val off = abs(ym - (ya + yb) / 2)
            val inSight = seen(ya) || seen(yb) || seen(ym) || (ya < 0) != (yb < 0)
            if (left > 0 && b - a > SHORT && inSight && (off > .25 || abs(yb - ya) > 6 && b - a > .05)) { go(a, ya, m, ym); go(m, ym, b, yb); return }
            if (abs(yb - ya) > 2 && b - a <= SHORT && jumps(f, v, a, ya, b, yb)) { pen.lift(); pen.to(b, yb); return }
            pen.to(b, yb)
        }

        var a = -step
        var ya = up(v.x(a))
        if (!ya.isNaN()) pen.to(a, ya)
        while (a < v.w + step) {
            val b = a + step
            // A little off the regular step, or a fast wave could look like a slow one.
            val m = a + step * .43
            val yb = up(v.x(b))
            val ym = up(v.x(m))
            if (ym.isNaN() && !ya.isNaN() && !yb.isNaN()) pen.lift()
            go(a, ya, m, ym); go(m, ym, b, yb)
            a = b; ya = yb
        }
        pen.lift()
        return pen.done
    }

    /** Halves towards the side where the gap is: a steep curve closes it, a broken one never does. */
    private fun jumps(f: (Double) -> Double, v: View, a0: Double, ya0: Double, b0: Double, yb0: Double): Boolean {
        var a = v.x(a0); var b = v.x(b0)
        var ya = v.py(f(a)); var yb = v.py(f(b))
        repeat(60) {
            val m = (a + b) / 2
            if (m == a || m == b) return abs(yb - ya) > 2
            val ym = v.py(f(m))
            if (ym.isNaN()) return true
            if (abs(ym - ya) > abs(yb - ym)) { b = m; yb = ym } else { a = m; ya = ym }
            if (abs(yb - ya) < 1) return false
        }
        return true
    }

    // ---- F(x, y) = 0 ----

    /** Where F changes sign, on a net of [cell] pixels, each point then brought onto the curve. */
    fun level(f: (Double, Double) -> Double, v: View, cell: Double = 7.0): List<Path2> {
        val nx = (v.w / cell).toInt() + 2
        val ny = (v.h / cell).toInt() + 2
        // Off the round numbers, where curves like to pass exactly through the corners.
        fun gx(i: Int) = (i - .4837) * cell
        fun gy(j: Int) = (j - .4391) * cell
        val at = Array(ny + 1) { j -> DoubleArray(nx + 1) { i -> f(v.x(gx(i)), v.y(gy(j))) } }
        val out = ArrayList<Path2>()

        fun cross(xa: Double, ya: Double, fa: Double, xb: Double, yb: Double, fb: Double): Pair<Double, Double>? {
            if (fa.isNaN() || fb.isNaN() || (fa > 0) == (fb > 0)) return null
            var lo = 0.0; var hi = 1.0; var fl = fa; var fh = fb
            repeat(22) {
                // False position and halving in turns: fast, and never stuck.
                val k = if (it % 2 == 0) lo + (hi - lo) * (fl / (fl - fh)) else (lo + hi) / 2
                val y = f(v.x(xa + (xb - xa) * k), v.y(ya + (yb - ya) * k))
                if (y.isNaN()) return null
                if ((y > 0) == (fl > 0)) { lo = k; fl = y } else { hi = k; fh = y }
            }
            // The sign also changes across a pole, but there the values grow.
            if (abs(fl) + abs(fh) > .5 * (abs(fa) + abs(fb))) return null
            val k = (lo + hi) / 2
            return xa + (xb - xa) * k to ya + (yb - ya) * k
        }

        for (j in 0 until ny) for (i in 0 until nx) {
            val a = at[j][i]; val b = at[j][i + 1]; val c = at[j + 1][i + 1]; val d = at[j + 1][i]
            val signs = listOf(a, b, c, d).filter { !it.isNaN() }.map { it > 0 }
            if (signs.size < 2 || signs.all { it == signs[0] }) continue
            val x0 = gx(i); val x1 = gx(i + 1); val y0 = gy(j); val y1 = gy(j + 1)
            val top = cross(x0, y0, a, x1, y0, b)
            val right = cross(x1, y0, b, x1, y1, c)
            val bottom = cross(x1, y1, c, x0, y1, d)
            val left = cross(x0, y1, d, x0, y0, a)
            val hits = listOfNotNull(top, right, bottom, left)
            fun join(p: Pair<Double, Double>, q: Pair<Double, Double>) {
                // The middle of the chord is brought onto the curve too, across it: round shapes stay round.
                val mx = (p.first + q.first) / 2; val my = (p.second + q.second) / 2
                val dx = q.second - p.second; val dy = p.first - q.first
                val m = cross(mx - dx * .3, my - dy * .3, f(v.x(mx - dx * .3), v.y(my - dy * .3)), mx + dx * .3, my + dy * .3, f(v.x(mx + dx * .3), v.y(my + dy * .3)))
                out += Path2(listOfNotNull(p, m, q).flatMap { listOf(it.first.toFloat(), it.second.toFloat()) }.toFloatArray())
            }
            if (hits.size == 2) join(hits[0], hits[1])
            else if (hits.size == 4) {
                // Two strokes through one square: the middle says which corners belong together.
                if ((f(v.x((x0 + x1) / 2), v.y((y0 + y1) / 2)) > 0) == (a > 0)) { join(top!!, right!!); join(bottom!!, left!!) } else { join(left!!, top!!); join(right!!, bottom!!) }
            }
        }
        return out
    }
}
