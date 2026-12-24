package dev.claudio.solve

import dev.claudio.solve.graph.Loop
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.graph.Curves
import dev.claudio.solve.graph.Flat
import dev.claudio.solve.graph.Frame
import dev.claudio.solve.graph.Mark
import dev.claudio.solve.graph.MarkKind
import dev.claudio.solve.graph.Marks
import dev.claudio.solve.graph.Mesh
import dev.claudio.solve.graph.Plane
import dev.claudio.solve.graph.Plot
import dev.claudio.solve.graph.Plots
import dev.claudio.solve.graph.Real
import dev.claudio.solve.graph.Relief
import dev.claudio.solve.graph.Scene2
import dev.claudio.solve.graph.Ticks
import dev.claudio.solve.graph.Turntable
import dev.claudio.solve.graph.View
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.numeric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** What the graphs show, against known_graph.tsv (SymPy and mpmath) and against the functions themselves. */
class GraphTest {
    private fun plot(q: String): Plot? = Budget.within(4000) { Plots.read(Tokens.read(q), Env()) }
    private fun flat(q: String) = plot(q) as? Flat ?: throw AssertionError("no graph for $q")
    private val bad = ArrayList<String>()
    private fun report() = assertTrue("${bad.size} wrong\n" + bad.take(25).joinToString("\n"), bad.isEmpty())
    private val rows = javaClass.getResource("/known_graph.tsv")!!.readText().trim('\n').lines().map { it.split("\t") }
    private fun pairs(s: String) = s.split("; ").filter { it.isNotBlank() }.map { it.split(" ") }
    private fun close(a: Double, b: Double, width: Double) = abs(a - b) <= 1e-7 * (width * .1 + abs(b))

    @Test fun knownMarks() {
        val names = mapOf("zero" to MarkKind.ZERO, "max" to MarkKind.PEAK, "min" to MarkKind.DIP, "wall" to MarkKind.ASYMPTOTE, "hole" to MarkKind.HOLE)
        var points = 0
        for ((_, q, a, b, want) in rows.filter { it[0] == "marks" }) {
            val scene = Scene2(flat(q))
            val w = b.toDouble() - a.toDouble()
            val frame = Frame(a.toDouble(), b.toDouble(), -1.0, 1.0)
            val got = Budget.within(8000) { Plots.exact(scene.plot, scene.marks(frame), frame) }.toMutableList()
            for (p in pairs(want)) {
                points++
                val m = got.firstOrNull { it.kind == names[p[0]] && close(it.x, p[1].toDouble(), w) && (p.size < 3 || abs(it.y - p[2].toDouble()) < 1e-6 * (1 + abs(it.y))) }
                if (m == null) bad += "$q: missing $p among ${got.map { "${it.kind} ${it.x} ${it.y}" }}" else got -= m
            }
            if (got.isNotEmpty()) bad += "$q: too many, ${got.map { "${it.kind} ${it.x} ${it.y}" }}"
        }
        println("GRAPH $points marks")
        report()
    }

    @Test fun knownCrossings() {
        for ((kind, p, q, a, b, want) in rows.filter { it[0] != "marks" }.map { it + List(6 - it.size) { "" } }) {
            val r = Frame(a.toDouble(), b.toDouble(), a.toDouble(), b.toDouble())
            val scene = Scene2(flat(if (kind == "crossing") "$p=$q" else "\\q2{$p}{$q}"))
            val got = scene.marks(r).filter { it.kind == MarkKind.CROSSING }
            val sought = pairs(want).map { it[0].toDouble() to it[1].toDouble() }
            if (got.size != sought.size || sought.any { (x, y) -> got.none { abs(it.x - x) < 1e-6 && abs(it.y - y) < 1e-6 * (1 + abs(y)) } }) bad += "$p & $q: ${got.map { it.x to it.y }} not $sought"
        }
        report()
    }

    private operator fun <T> List<T>.component6() = this[5]

    /** Formulas beside the numbers, and never a formula that says something else. */
    @Test fun exactMarks() {
        for ((q, want) in listOf("x^{2}-2" to listOf("-1*{2^1/2}", "{2^1/2}"), "sin(x)-\\f{1}{2}" to listOf("[1/6*pi]", "[5/6*pi]"), "x^{3}-3x" to listOf("0", "-1", "1"), "x e^{-x}" to listOf("0", "1"))) {
            val scene = Scene2(flat(q))
            val f = Frame(-7.0, 7.0, -3.0, 3.0)
            val plain = scene.marks(f)
            val marks = Budget.within(5000) { Plots.exact(scene.plot, plain, f) }
            val keys = marks.mapNotNull { it.exact?.key }
            for (k in want) if (keys.none { it.replace("[-1*{2^1/2}]", "-1*{2^1/2}") == k }) bad += "$q: no $k in $keys"
            marks.zip(plain).forEach { (m, p) -> if (abs(m.x - p.x) > 1e-7) bad += "$q moved" }
        }
        report()
    }

    private val functions = listOf(
        "x^{2}", "sin(x)", "tan(x)", "\\f{1}{x}", "\\f{1}{x^{2}-1}", "\\s{x}", "ln(x)", "x^{x}", "sin(\\f{1}{x})", "sin(30x)", "\\a{sin(3x)}", "e^{x}", "x^{9}", "\\s{x^{2}-4}", "\\r{3}{x}", "\\f{sin(x)}{x}", "atan(\\f{1}{x})",
        "\\f{\\a{x}}{x}", "asin(x)", "\\s{sin(x)}", "ln(cos(x))", "\\f{x^{2}-1}{x-1}", "10000sin(x)", "\\f{1}{1+e^{\\f{1}{x}}}", "x!", "\\s{1-x^{2}}", "1000(x-1)(x-2)", "\\f{1}{sin(x)}",
    )

    /** Every stroke lies on the curve; what is missing isn't there; no wall joins the two sides of a pole or a jump. */
    @Test fun strokesFollowTheCurve() {
        val r = Random(3)
        var points = 0; var slowest = 0.0 to ""
        for (q in functions) for (frame in listOf(Frame(-5.0, 5.0, -4.0, 4.0), Frame(-.7, 2.1, -1.2, 9.0), Frame(-40.0, 41.0, -30.0, 30.0))) {
            val f = Scene2(flat(q)).function(0)
            val v = View(frame, 1000.0, 1300.0)
            val t0 = System.nanoTime()
            val strokes = Curves.trace(f, v)
            val ms = (System.nanoTime() - t0) / 1e6
            if (ms > slowest.first) slowest = ms to "$q $frame"
            val drawn = BooleanArray(1000)
            for (s in strokes) for (i in 0 until s.size - 1) {
                val (xa, ya) = s.xy[2 * i].toDouble() to s.xy[2 * i + 1].toDouble()
                val (xb, yb) = s.xy[2 * i + 2].toDouble() to s.xy[2 * i + 3].toDouble()
                for (p in Math.ceil(xa).toInt()..Math.floor(xb).toInt()) if (p in 0..999) drawn[p] = true
                if (maxOf(ya, yb) < 0 || minOf(ya, yb) > v.h) continue
                points++
                val k = r.nextDouble(.2, .8)
                val x = xa + (xb - xa) * k; val y = ya + (yb - ya) * k
                // The distance to the curve, not the height above it: a steep curve is a hair away and far below.
                val near = (-900..900).map { d -> v.py(f(v.x(x + d / 1500.0))) }
                if (near.none { abs(it - y) < 1.2 } && near.zipWithNext().none { (p, q) -> p.isNaN() != q.isNaN() || (p - y) * (q - y) < 0 }) bad += "$q in $frame: at pixel $x stroke at $y, curve at ${v.py(f(v.x(x)))}, from $xa $ya to $xb $yb"
            }
            for (p in 2..997) { val y = v.py(f(v.x(p.toDouble()))); if (y in 1.0..v.h - 1 && !drawn[p] && !v.py(f(v.x(p - .5))).isNaN() && !v.py(f(v.x(p + .5))).isNaN()) bad += "$q in $frame: nothing drawn at pixel $p" }
        }
        println("GRAPH $points strokes, slowest $slowest")
        for ((q, x) in listOf("\\f{1}{x}" to 0.0, "tan(x)" to Math.PI / 2, "\\f{\\a{x}}{x}" to 0.0, "atan(\\f{1}{x})" to 0.0)) {
            val v = View(Frame(-5.0, 5.0, -4.0, 4.0), 1000.0, 1000.0)
            for (s in Curves.trace(Scene2(flat(q)).function(0), v)) if ((0 until s.size).let { r2 -> r2.any { s.xy[2 * it] < v.px(x) - .1 } && r2.any { s.xy[2 * it] > v.px(x) + .1 } }) bad += "$q: a stroke crosses the break at $x"
        }
        report()
    }

    /** Curves given by an equation: every point on them, and all the way round. */
    @Test fun levels() {
        class Case(val q: String, val length: Double)
        for (c in listOf(Case("x^{2}+y^{2}=4", 4 * Math.PI), Case("x^{2}+4y^{2}=16", 19.3768964411), Case("\\a{x}+\\a{y}=3", 12 * Math.sqrt(2.0)), Case("(x^{2}+y^{2}-1)(x^{2}+y^{2}-9)=0", 8 * Math.PI), Case("x+2y=1", 10 * Math.sqrt(1.25)), Case("x y=0", 20.0), Case("(x^{2}+y^{2})^{2}=9(x^{2}-y^{2})", 3 * 5.24411510858), Case("\\f{1}{x-y}=1", Double.NaN))) {
            val scene = Scene2(flat(c.q))
            val v = View(Frame(-5.0, 5.0, -5.0, 5.0), 1000.0, 1000.0)
            val strokes = scene.strokes(0, v)
            val f = scene.level(0)
            val length = strokes.sumOf { s -> (0 until s.size - 1).sumOf { i -> Math.hypot((s.xy[2 * i + 2] - s.xy[2 * i]).toDouble(), (s.xy[2 * i + 3] - s.xy[2 * i + 1]).toDouble()) } } / 100
            if (!c.length.isNaN() && abs(length - c.length) > .01 * c.length) bad += "${c.q}: $length long, not ${c.length}"
            for (s in strokes) for (i in 0 until s.size) {
                val x = v.x(s.xy[2 * i].toDouble()); val y = v.y(s.xy[2 * i + 1].toDouble())
                val h = .02
                val around = listOf(f(x + h, y), f(x - h, y), f(x, y + h), f(x, y - h)).filter { !it.isNaN() }
                if (around.all { it > 0 } || around.all { it < 0 }) { bad += "${c.q}: ($x, $y) is not on it"; break }
            }
        }
        report()
    }

    /** The fast evaluator says what the exact engine's own numbers say. */
    @Test fun fastValues() {
        for (q in functions + listOf("\\a{\\s{x}}", "\\a{ln(x)}", "x^{\\f{2}{3}}", "\\a{e^{ix}+1}", "Re(\\f{1}{1+ix})", "mod", "acosh(x)", "atanh(x)", "arg(x)").filter { it != "mod" }) {
            val e = flat(q).curves[0].f
            val f = Real(e, listOf("x"))
            for (k in -60..60) {
                val x = k * .1137
                val z = try { e.numeric(mapOf("x" to Cx(x))) } catch (_: MathError) { null }
                val want = z?.takeIf { it.re.isFinite() && abs(it.im) <= 1e-14 + 1e-10 * abs(it.re) }?.re ?: Double.NaN
                val got = f(x)
                if (want.isNaN() != got.isNaN() || abs(want - got) > 1e-10 * (1 + abs(want))) bad += "$q at $x: $got, not $want"
            }
        }
        report()
    }

    /** What each kind of line becomes. */
    @Test fun whatIsDrawn() {
        fun say(p: Plot?): String = when (p) {
            null -> "nothing"
            is Flat -> "${p.up}(${p.across}) ${p.curves.joinToString(" & ") { "${it.label}" + if (it.level) "*" else "" }}" + (if (p.letters.isEmpty()) "" else " with ${p.letters.joinToString(",")}") + (if (p.where.isEmpty()) "" else " where") + (if (p.span == null) "" else " area")
            is Relief -> "${p.up}(${p.x},${p.y}) ${p.sheets.size}" + if (p.letters.isEmpty()) "" else " with ${p.letters.joinToString(",")}"
            is Loop -> "${if (p.nyquist) "nyquist" else "bode"} ${p.s}" + if (p.letters.isEmpty()) "" else " with ${p.letters.joinToString(",")}"
            is Plane -> "plane ${p.z} ${p.spots.size}" + if (p.letters.isEmpty()) "" else " with ${p.letters.joinToString(",")}"
        }
        for ((q, want) in listOf(
            "x^{2}" to "y(x) x^{2}", "2+3" to "nothing", "" to "nothing", "x^{2}=4" to "y(x) x^{2} & 4", "x^{2}-4=0" to "y(x) x^{2}−4", "y=x^{2}" to "y(x) x^{2}", "x^{2}=y" to "y(x) x^{2}",
            "x^{2}+y^{2}=4" to "y(x) x^{2}+y^{2}=4*", "x y" to "z(x,y) 1", "z=x^{2}-y^{2}" to "z(x,y) 1", "x^{2}+y^{2}+z^{2}=9" to "z(x,y) 2", "V=R I" to "V(I) RI with R", "a x^{2}+b x+c=0" to "y(x) ax^{2}+bx+c with a,b,c",
            "\\q2{x+y=3}{x-y=1}" to "y(x) x+y=3* & x−y=1*", "\\q2{y=2x}{y=x^{2}}" to "y(x) y=2x & y=x^{2}", "x^{2}-5x+6>0" to "y(x) x^{2}−5x+6 where", "1<x≤3" to "y(x) 1 & x & 3 where", "y>x^{2}" to "y(x) y>x^{2} where", "\\q2{x+y<2}{x≥0}" to "y(x) x+y<2* & x≥0* where",
            "\\I{0}{2}{x^{2}}{x}" to "y(x) x^{2} area", "\\I{0}{x}{t^{2}}{t}" to "y(x) \\I{0}{x}{t^{2}}{t}", "\\T{x}{0}{3}{sin(x)}" to "y(x) sin(x) & \\T{x}{0}{3}{sin(x)}", "\\L{x}{0}{\\f{sin(x)}{x}}" to "y(x) \\f{sin(x)}{x}", "\\L{x}{∞}{\\f{2x}{x+1}}" to "y(x) \\f{2x}{x+1} & 2",
            "\\d{x}{x^{3}}" to "y(x) \\d{x}{x^{3}}", "\\i{x}{x}" to "y(x) \\i{x}{x}", "poles(\\f{s+1}{s^{2}+2s+5})" to "plane s 3", "poles(\\f{K}{s^{2}+2ζ s+1})" to "plane s 2 with ζ,K", "\\m2x1{x}{y}" to "nothing", "e^{ix}" to "y(x) Re(e^{ix}) & Im(e^{ix})",
            "a sin(ω t)" to "y(t) a sin(ωt) with ω,a", "x=a cos(t)" to "x(t) a cos(t) with a", "x+" to "nothing", "sin(θ)" to "y(θ) sin(θ)", "\\S{k}{1}{n}{k}" to "y(n) \\S{k}{1}{n}{k}",
        )) { val got = say(plot(q)); if (got != want) bad += "$q → $got, not $want" }
        report()
    }

    /** The first look at a graph has what matters in it. */
    @Test fun frames() {
        for ((q, xs) in listOf("x^{2}-4" to listOf(-2.0, 0.0, 2.0), "(x-50)(x-60)" to listOf(50.0, 55.0, 60.0), "x^{2}-0.0001" to listOf(-.01, .01), "sin(x)" to listOf(0.0, Math.PI), "sin(314x)" to listOf(0.0, .01, .02), "ln(x)" to listOf(1.0), "x^{3}-3x" to listOf(-1.7320508, 1.0), "e^{x}" to listOf(0.0), "\\f{1}{x-3}" to listOf(3.0), "1000-x" to listOf(1000.0))) {
            val scene = Scene2(flat(q))
            val f = scene.fit(1.2)
            val shown = scene.marks(f)
            println("FRAME $q ${f.x0} ${f.x1} ${f.y0} ${f.y1}")
            if (xs.any { it < f.x0 || it > f.x1 }) bad += "$q: $xs not in $f"
            val need = xs.maxOf { abs(it) }.coerceAtLeast(.01)
            if (f.w > need * 60 + 30) bad += "$q: $f is too wide"
            val inside = (0..200).count { k -> scene.function(0)(f.x0 + f.w * k / 200) in f.y0..f.y1 }
            if (inside < 30) bad += "$q: only $inside of 200 in sight"
            if (shown.any { !it.y.isNaN() && it.y !in f.y0..f.y1 }) bad += "$q: a mark out of sight"
        }
        report()
    }

    @Test fun ticks() {
        fun labels(a: Double, b: Double, n: Int, pi: Boolean = false) = Ticks.of(a, b, n, pi).mapNotNull { it.label }.joinToString(" ")
        assertEquals("−4 −2 0 2 4", labels(-5.0, 5.0, 5))
        assertEquals("0 0.1 0.2 0.3", labels(-.05, .35, 5))
        assertEquals("−2π −π 0 π 2π", labels(-6.5, 6.5, 6, true))
        assertEquals("0 π/2 π 3π/2", labels(-.1, 5.0, 4, true))
        assertEquals("0 5E5 1E6", labels(-1000.0, 1.1e6, 4))
        assertEquals("0 0.0005 0.001".replace("0.0005", "5E−4"), labels(0.0, .0011, 3))
    }

    /** Painted from the back, what is left on top is what the eye would see. */
    @Test fun surfacesHideWhatIsBehind() {
        val r = Random(5)
        val fs = listOf<(Double, Double) -> Double>({ x, y -> Math.sin(x) * Math.cos(y) }, { x, y -> x * x - y * y }, { x, y -> 5 * Math.exp(-(x * x + y * y)) })
        for ((n, f) in fs.withIndex()) {
            val m = Mesh.of(listOf(f), 0.0, 0.0, 4.0, 24)
            repeat(12) {
                val t = Turntable(r.nextDouble(0.0, 6.28), r.nextDouble(.15, 1.4), 100.0, 0.0, 0.0)
                val order = t.ordered(m).flatten()
                assertEquals(m.tiles.size, order.size)
                repeat(150) {
                    val px = r.nextDouble(-120.0, 120.0); val py = r.nextDouble(-120.0, 120.0)
                    // Triangles under the point, with their depth there.
                    val hits = order.mapNotNull { tile ->
                        val k = tile.p.size / 3
                        (1 until k - 1).firstNotNullOfOrNull { c ->
                            val v = listOf(0, c, c + 1).map { q -> val (x, y, z) = tile.p.slice(3 * q..3 * q + 2); Triple(t.px(x, y), t.py(x, y, z), t.near(x, y, z)) }
                            val (a, b, d) = v
                            val det = (b.first - a.first) * (d.second - a.second) - (d.first - a.first) * (b.second - a.second)
                            if (abs(det) < 1e-9) return@firstNotNullOfOrNull null
                            val u = ((px - a.first) * (d.second - a.second) - (d.first - a.first) * (py - a.second)) / det
                            val w = ((b.first - a.first) * (py - a.second) - (px - a.first) * (b.second - a.second)) / det
                            if (u < 0 || w < 0 || u + w > 1) null else a.third + u * (b.third - a.third) + w * (d.third - a.third)
                        }
                    }
                    if (hits.isNotEmpty() && hits.last() < hits.max() - .02) bad += "surface $n: on top ${hits.last()}, nearest ${hits.max()}"
                }
            }
        }
        report()
    }

    /** Fast enough to follow a finger: a frame lasts 8 ms on the phone, which is a few times slower than here. */
    @Test fun quick() {
        fun ms(f: () -> Unit): Double { repeat(30) { f() }; return (1..9).map { val t = System.nanoTime(); f(); (System.nanoTime() - t) / 1e6 }.sorted()[4] }
        val wave = Scene2(flat("e^{-\\f{x}{5}}cos(2x)"))
        val round = Scene2(flat("x^{2}+y^{2}=25"))
        val v = View(Frame(-10.0, 10.0, -5.0, 5.0), 1080.0, 1200.0)
        val a = ms { wave.strokes(0, v) }; val b = ms { round.strokes(0, v) }; val c = ms { wave.marks(v.frame) }
        val hill = Real((plot("sin(x)cos(y)") as Relief).sheets[0].f, listOf("x", "y"))
        val d = ms { Mesh.of(listOf { x, y -> hill(x, y) }, 0.0, 0.0, 5.0) }
        println("GRAPH ms: curve $a, equation $b, marks $c, surface $d")
        assertTrue("$a $b $c $d", a < 8 && b < 40 && c < 60 && d < 40)
    }
}
