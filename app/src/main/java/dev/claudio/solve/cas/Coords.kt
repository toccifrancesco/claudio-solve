package dev.claudio.solve.cas

import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.tools.Formulas

/**
 * The coordinates ∇ works in. [suffix] ends the operator's name in the tape's notation; [angles] says
 * where the angles are measured, because books disagree on which letter is which.
 */
enum class Coords(val suffix: String, val title: String, val letters: List<String>, val angles: String) {
    CARTESIAN("", "cartesian", listOf("x", "y", "z"), ""),
    CYLINDRICAL("cyl", "cylindrical", listOf("r", "φ", "z"), "r FROM THE z AXIS · φ AROUND IT"),
    SPHERICAL("sph", "spherical", listOf("r", "θ", "φ"), "θ DOWN FROM THE z AXIS · φ AROUND IT");

    companion object {
        /** By the operator's name: "divsph" is spherical. */
        fun of(name: String) = entries.last { name.endsWith(it.suffix) }
    }
}

/**
 * Gradient, divergence, curl and laplacian. A step along one coordinate covers a different distance in
 * each system (r·dφ, r·sin θ·dφ): [scale] holds those factors, and one formula covers all three.
 */
class Nabla(private val coords: Coords, private val t: Trace) {
    private val names = coords.letters
    private val cartesian = coords == Coords.CARTESIAN
    /** A distance is never negative, so √(r²) is r. */
    private val r = Sym("r", positive = true)
    private val one: Expr = Num.ONE
    private val sine = fn(F.SIN, Sym("θ"))

    private val scale: List<Expr> = when (coords) {
        Coords.CARTESIAN -> listOf(one, one, one)
        Coords.CYLINDRICAL -> listOf(one, r, one)
        Coords.SPHERICAL -> listOf(one, r, r * sine)
    }

    /** Divergence, term by term: front · ∂(inside · F). */
    private val flux: List<Pair<Expr, Expr>> = when (coords) {
        Coords.CARTESIAN -> listOf(one to one, one to one, one to one)
        Coords.CYLINDRICAL -> listOf(one / r to r, one / r to one, one to one)
        Coords.SPHERICAL -> listOf(pow(r, Num.of(-2)) to pow(r, Num.TWO), one / (r * sine) to sine, one / (r * sine) to one)
    }

    private fun d(x: String, e: Expr) = "\\d{$x}{${s(e)}}"
    private fun front(e: Expr) = if (e == one) "" else s(e)
    private fun plus(parts: List<Expr>) = parts.joinToString("+") { s(it).let { p -> if (p.startsWith("−")) "($p)" else p } }

    /** The general formula, as printed in the tables. */
    private fun formula(name: String): String? = when {
        !cartesian -> Formulas.chapters.last().sections.first { it.title.startsWith(coords.title) }.formulas.first { it.math.startsWith(name) }.math
        name == "grad" -> "grad f=\\m3x1{\\d{x}{f}}{\\d{y}{f}}{\\d{z}{f}}"
        name == "div" -> "div F=\\d{x}{P}+\\d{y}{Q}+\\d{z}{R}"
        name == "curl" -> "curl F=\\m3x1{\\d{y}{R}-\\d{z}{Q}}{\\d{z}{P}-\\d{x}{R}}{\\d{x}{Q}-\\d{y}{P}}"
        else -> "lap f=\\d{x}{\\d{x}{f}}+\\d{y}{\\d{y}{f}}+\\d{z}{\\d{z}{f}}"
    }

    private fun ready(f: Expr): Expr {
        val used = f.symbols()
        if (names.any { dev.claudio.solve.math.Letters.isComplex(it) && it in used }) throw MathError("${names.joinToString(", ")} MUST BE REAL HERE")
        if (cartesian) return f
        // x inside a spherical field is a slip, not a constant.
        val stray = used.firstOrNull { it in setOf("x", "y", "z", "θ") && it !in names }
        if (stray != null) throw MathError("USE ${names.joinToString(", ")} HERE, NOT $stray")
        if (t.steps.none { it.axes == coords }) t.steps += Step("${coords.title} coordinates", null, emptyList(), coords)
        return f.at("r", r)
    }

    private fun field(e: Expr): Mat {
        val v = (e as? Mat)?.takeIf { it.isVector && it.rows in 2..3 } ?: throw MathError("NEEDS A VECTOR FIELD")
        if (coords == Coords.SPHERICAL && v.rows == 2) throw MathError("NEEDS 3 COMPONENTS: ${names.joinToString(", ")}")
        return ready(v) as Mat
    }

    fun gradient(e: Expr): Expr {
        if (e is Mat) throw MathError("GRADIENT NEEDS A SCALAR FIELD")
        val f = ready(e)
        val used = if (!cartesian || f.has("z")) names else names.take(2)
        val m = Mat.vector(used.mapIndexed { i, x -> simplify(diff(f, x) / scale[i]) })
        t.add("gradient", formula("grad"), *used.mapIndexed { i, x -> "${front(one / scale[i])}${d(x, f)}=${s(m.cells[i])}" }.toTypedArray())
        return m
    }

    fun divergence(e: Expr): Expr {
        val v = field(e)
        val parts = v.cells.mapIndexed { i, c -> simplify(flux[i].first * diff(flux[i].second * c, names[i])) }
        val r = simplify(sum(parts))
        t.add("divergence", formula("div"), *v.cells.mapIndexed { i, c -> "${front(flux[i].first)}${d(names[i], flux[i].second * c)}=${s(parts[i])}" }.toTypedArray(), "div${coords.suffix} F=${s(r)}")
        return r
    }

    fun curl(e: Expr): Expr {
        val v = field(e)
        val c = v.cells + listOfNotNull(Num.ZERO.takeIf { v.rows == 2 })
        val lines = ArrayList<String>()
        val m = Mat.vector((0..2).map { i ->
            val j = (i + 1) % 3
            val k = (i + 2) % 3
            val a = scale[k] * c[k]
            val b = scale[j] * c[j]
            val k0 = one / (scale[j] * scale[k])
            val out = simplify(k0 * (diff(a, names[j]) - diff(b, names[k])))
            val inside = "${d(names[j], a)}-${d(names[k], b)}"
            lines += (if (k0 == one) inside else "${s(k0)}($inside)") + "=${s(out)}"
            out
        })
        t.add("curl", formula("curl"), *lines.toTypedArray())
        return m
    }

    fun laplacian(e: Expr): Expr {
        if (e is Mat) {
            if (cartesian) return e.map { laplacian(it) }
            // The directions themselves turn from point to point, so it is not one laplacian per component.
            val f = field(e).let { if (it.rows == 3) it else Mat.vector(it.cells + Num.ZERO) }
            t.add("laplacian of a vector field", "lap F=grad(div F)-curl(curl F)")
            val a = gradient(divergence(f)) as Mat
            val b = curl(curl(f)) as Mat
            val m = Mat.vector(a.cells.zip(b.cells) { p, q -> simplify(p - q) })
            t.add("put together", null, "${s(a)}-${s(b)}=${s(m)}")
            return m
        }
        val f = ready(e)
        val parts = names.indices.map { i -> simplify(flux[i].first * diff(flux[i].second * diff(f, names[i]) / scale[i], names[i])) }
        val out = simplify(sum(parts))
        t.add("laplacian", formula("lap"), "${plus(parts)}=${s(out)}")
        return out
    }
}
