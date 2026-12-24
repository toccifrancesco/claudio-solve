package dev.claudio.solve.graph

import dev.claudio.solve.cas.SpotKind
import dev.claudio.solve.cas.at
import dev.claudio.solve.cas.nodes
import dev.claudio.solve.cas.s
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.numeric
import kotlin.math.abs

/** A pole (×), a zero (○) or something stranger, at re + i·im. */
class Dot(val re: Double, val im: Double, val zero: Boolean, val other: Boolean, val order: Int, val name: String, val exact: String?)

/** The complex plane of a function, with a value for each of its loose letters. */
class PlaneScene(val plot: Plane, private val values: Map<String, Double> = emptyMap()) {
    /** s is where engineers put continuous systems, z the sampled ones. Said on screen, because to everyone else they are just letters. */
    val halfPlane get() = plot.z == "s"
    val circle get() = plot.z == "z" && rational && plot.spots.any { it.kind == SpotKind.POLE }
    private val rational = plot.spots.all { (it.kind == SpotKind.ZERO || it.kind == SpotKind.POLE) && whole(it.at) == null }

    private fun whole(e: Expr) = e.nodes().filterIsInstance<Sym>().firstOrNull { it.name !in plot.letters }

    /** Families without end are cut to what is in [frame]. */
    fun dots(frame: Frame?): List<Dot> = plot.spots.flatMap { p ->
        val k = whole(p.at)
        val given = plot.letters.associateWith { Cx(values[it] ?: 1.0) }
        val all = if (k == null) listOf(null) else (-60..60).toList()
        all.mapNotNull { n ->
            val z = try { p.at.numeric(if (n == null) given else given + (k!!.name to Cx(n.toDouble()))) } catch (_: MathError) { return@mapNotNull null }
            if (!z.re.isFinite() || !z.im.isFinite()) return@mapNotNull null
            if (n != null && (frame?.let { z.re !in it.x0..it.x1 || z.im !in it.y0..it.y1 } ?: (abs(n) > 3))) return@mapNotNull null
            val name = when (p.kind) { SpotKind.ZERO -> "zero"; SpotKind.POLE -> "pole"; SpotKind.ESSENTIAL -> "essential singularity"; SpotKind.BRANCH -> "branch point" }
            val here = if (n == null) p.at else p.at.at(k!!.name, Num.of(n.toLong()))
            val exact = if (p.approx || !here.isConst()) null else s(here).takeIf { it.length < 40 }
            Dot(z.re, z.im, p.kind == SpotKind.ZERO, p.kind == SpotKind.ESSENTIAL || p.kind == SpotKind.BRANCH, p.order, name, exact)
        }
    }.let { merged(it) }

    /** With a letter at the right value two poles can fall on each other. */
    private fun merged(all: List<Dot>): List<Dot> {
        val out = ArrayList<Dot>()
        for (d in all) {
            val i = out.indexOfFirst { it.name == d.name && Math.hypot(it.re - d.re, it.im - d.im) < 1e-7 * (1 + Math.hypot(d.re, d.im)) }
            if (i < 0) out += d else out[i] = out[i].let { Dot(it.re, it.im, it.zero, it.other, it.order + d.order, it.name, it.exact) }
        }
        return out
    }

    /** What the poles say about a system with this transfer function: true for stable, null on the edge. */
    val verdict: Pair<String, Boolean?>? by lazy {
        val poles = dots(null).filter { !it.zero }
        if (!rational || poles.isEmpty() || !halfPlane && plot.z != "z") return@lazy null
        // How far each pole is from trouble: left of the axis, or inside the circle.
        val far = poles.map { (if (halfPlane) -it.re else 1 - Math.hypot(it.re, it.im)).let { d -> if (abs(d) < 1e-9 * (1 + abs(it.im))) 0.0 else d } to it.order }
        val kind = if (halfPlane) "AS A SYSTEM IN s" else "AS A SAMPLED SYSTEM IN z"
        when {
            far.all { it.first > 0 } -> "$kind: STABLE" to true
            far.any { it.first < 0 } -> "$kind: UNSTABLE, A POLE IS ${if (halfPlane) "ON THE RIGHT" else "OUTSIDE THE CIRCLE"}" to false
            far.any { it.first == 0.0 && it.second > 1 } -> "$kind: UNSTABLE, A REPEATED POLE ON THE ${if (halfPlane) "AXIS" else "CIRCLE"}" to false
            else -> "$kind: ON THE EDGE OF STABILITY" to null
        }
    }
}
