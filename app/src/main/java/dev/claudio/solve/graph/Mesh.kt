package dev.claudio.solve.graph

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One piece of a surface, in the box −1..1 on every side: x, y, z of each corner; [light] is how much it faces the lamp. */
class Tile(val i: Int, val j: Int, val sheet: Int, val p: DoubleArray, val light: Double, val middle: Double, val rim: BooleanArray)

/** A surface cut into tiles, over a square of side 2·[reach] centred on ([cx], [cy]), with heights from [z0] to [z1]. */
class Mesh(val cx: Double, val cy: Double, val reach: Double, val z0: Double, val z1: Double, val n: Int, val tiles: List<Tile>) {
    fun height(z: Double) = (z - z0) / (z1 - z0) * 2 - 1

    /** Height of the box over its width: the true one when it's sensible, so that a sphere is round; otherwise a little lower than wide. */
    val tall: Double = ((z1 - z0) / (2 * reach)).let { if (it in .25..1.1) it else .85 }

    companion object {
        fun of(fs: List<(Double, Double) -> Double>, cx: Double, cy: Double, reach: Double, n: Int = 44): Mesh {
            val step = 2 * reach / n
            fun x(i: Double) = cx - reach + i * step
            fun y(j: Double) = cy - reach + j * step
            val nets = fs.map { f -> Array(n + 1) { j -> DoubleArray(n + 1) { i -> f(x(i.toDouble()), y(j.toDouble())) } } }
            val (z0, z1) = heights(nets.flatMap { net -> net.flatMap { row -> row.filter { it.isFinite() } } })
            fun up(z: Double) = (z - z0) / (z1 - z0) * 2 - 1
            val tiles = ArrayList<Tile>()
            for ((sheet, f) in fs.withIndex()) for (j in 0 until n) for (i in 0 until n) {
                val net = nets[sheet]
                val corners = listOf(i to j, i + 1 to j, i + 1 to j + 1, i to j + 1)
                val zs = corners.map { (a, b) -> net[b][a] }
                if (zs.all { it.isNaN() }) continue
                // Each corner is u, v (in steps), height; edges to nowhere are cut where the surface ends.
                var poly = ArrayList<DoubleArray>()
                for (k in 0..3) {
                    val (a, b) = corners[k]; val (c, d) = corners[(k + 1) % 4]
                    val za = zs[k]; val zb = zs[(k + 1) % 4]
                    if (!za.isNaN()) poly.add(doubleArrayOf(a.toDouble(), b.toDouble(), up(za)))
                    if (za.isNaN() != zb.isNaN()) {
                        var real = if (za.isNaN()) 1.0 else 0.0; var none = 1 - real; var z = if (za.isNaN()) zb else za
                        repeat(24) { val m = (real + none) / 2; val t = f(x(a + (c - a) * m), y(b + (d - b) * m)); if (t.isNaN()) none = m else { real = m; z = t } }
                        poly.add(doubleArrayOf(a + (c - a) * real, b + (d - b) * real, up(z)))
                    }
                }
                // A pole between two corners: the tile would be a wall that isn't there.
                val mid = f(x(i + .5), y(j + .5)).let { if (it.isNaN()) Double.NaN else up(it) }
                val lo = poly.minOf { it[2] }; val hi = poly.maxOf { it[2] }
                if (hi - lo > 2 && !(mid >= lo - .1 * (hi - lo) && mid <= hi + .1 * (hi - lo))) continue
                poly = clip(clip(poly, 1.0), -1.0)
                if (poly.size < 3) continue
                val p = DoubleArray(poly.size * 3)
                poly.forEachIndexed { k, q -> p[3 * k] = q[0] / n * 2 - 1; p[3 * k + 1] = q[1] / n * 2 - 1; p[3 * k + 2] = q[2] }
                // Edges along the net are drawn as lines, cuts are not.
                val rim = BooleanArray(poly.size) { k -> val q = poly[k]; val r = poly[(k + 1) % poly.size]; (q[0] == r[0] && q[0] == Math.rint(q[0])) || (q[1] == r[1] && q[1] == Math.rint(q[1])) }
                tiles += Tile(i, j, sheet, p, light(p), (0 until poly.size).sumOf { p[3 * it + 2] } / poly.size, rim)
            }
            return Mesh(cx, cy, reach, z0, z1, n, tiles)
        }

        /** What is above 1 (or below −1) goes, with a clean edge. */
        private fun clip(poly: List<DoubleArray>, at: Double): ArrayList<DoubleArray> {
            val out = ArrayList<DoubleArray>()
            fun inside(p: DoubleArray) = if (at > 0) p[2] <= at + 1e-9 else p[2] >= at - 1e-9
            for (k in poly.indices) {
                val a = poly[k]; val b = poly[(k + 1) % poly.size]
                if (inside(a)) out.add(a)
                if (inside(a) != inside(b)) { val t = (at - a[2]) / (b[2] - a[2]); out.add(DoubleArray(3) { if (it == 2) at else a[it] + (b[it] - a[it]) * t }) }
            }
            return out
        }

        private fun light(p: DoubleArray): Double {
            val n = p.size / 3
            fun d(k: Int, c: Int) = p[3 * (k % n) + c] - p[c]
            val a = 1; val b = n - 1
            var nx = d(a, 1) * d(b, 2) - d(a, 2) * d(b, 1)
            var ny = d(a, 2) * d(b, 0) - d(a, 0) * d(b, 2)
            var nz = d(a, 0) * d(b, 1) - d(a, 1) * d(b, 0)
            val l = sqrt(nx * nx + ny * ny + nz * nz)
            if (l == 0.0) return 1.0
            if (nz < 0) { nx = -nx; ny = -ny; nz = -nz }
            return ((-.45 * nx - .35 * ny + .82 * nz) / l).coerceIn(-1.0, 1.0) * .5 + .5
        }

        /** Most of the surface; spikes at poles are cut. */
        private fun heights(all: List<Double>): Pair<Double, Double> {
            if (all.isEmpty()) return -1.0 to 1.0
            val z = all.sorted()
            fun q(k: Double) = z[(k * (z.size - 1)).toInt()]
            val middle = q(.9) - q(.1)
            var lo = if (q(.1) - z.first() <= 3 * middle) z.first() else q(.1) - middle
            var hi = if (z.last() - q(.9) <= 3 * middle) z.last() else q(.9) + middle
            if (hi - lo < 1e-9 * maxOf(1.0, abs(hi))) { val r = maxOf(1.0, abs(hi)); lo -= r; hi += r }
            return lo to hi
        }
    }
}

/** A turntable: [yaw] around the vertical, [pitch] from the side (0) to straight above (π/2). No perspective, so lengths can be compared. */
class Turntable(val yaw: Double, val pitch: Double, val scale: Double, val ox: Double, val oy: Double, val tall: Double = .85) {
    private val cy = cos(yaw); private val sy = sin(yaw); private val cp = cos(pitch); private val sp = sin(pitch)
    fun px(x: Double, y: Double) = ox + (x * cy - y * sy) * scale
    fun py(x: Double, y: Double, z: Double) = oy - ((x * sy + y * cy) * sp + z * tall * cp) * scale
    /** Bigger is nearer. */
    fun near(x: Double, y: Double, z: Double) = -(x * sy + y * cy) * cp + z * tall * sp

    /** Every tile after the ones it may hide: along the diagonals of the net from the far corner, lower sheets first. */
    fun ordered(m: Mesh): List<List<Tile>> {
        val di = if (sy > 0) -1 else 1
        val dj = if (cy > 0) -1 else 1
        fun rank(t: Tile) = (if (di > 0) t.i else m.n - 1 - t.i) + (if (dj > 0) t.j else m.n - 1 - t.j)
        val rows = List(2 * m.n - 1) { ArrayList<Tile>() }
        m.tiles.forEach { rows[rank(it)].add(it) }
        rows.forEach { r -> r.sortBy { it.middle } }
        return rows.filter { it.isNotEmpty() }
    }
}
