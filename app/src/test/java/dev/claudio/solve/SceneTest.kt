package dev.claudio.solve

import dev.claudio.solve.graph.Response
import dev.claudio.solve.graph.Loop
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.graph.Flat
import dev.claudio.solve.graph.Frame
import dev.claudio.solve.graph.MarkKind
import dev.claudio.solve.graph.Plane
import dev.claudio.solve.graph.PlaneScene
import dev.claudio.solve.graph.Plot
import dev.claudio.solve.graph.Plots
import dev.claudio.solve.graph.Real
import dev.claudio.solve.graph.Relief
import dev.claudio.solve.graph.ReliefScene
import dev.claudio.solve.graph.Scene2
import dev.claudio.solve.graph.View
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.MathError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

/** The graphs as they are used: letters with values, poles, regions, kept curves, and lines of any kind. */
class SceneTest {
    private fun plot(q: String, across: String? = null, space: Boolean? = null): Plot? = Budget.within(4000) { Plots.read(Tokens.read(q), Env(), across, space) }
    private val bad = ArrayList<String>()
    private fun report() = assertTrue("${bad.size} wrong\n" + bad.take(25).joinToString("\n"), bad.isEmpty())

    private fun poles(q: String, vararg v: Pair<String, Double>) = PlaneScene(plot("poles($q)") as Plane, mapOf(*v))
    private fun say(p: PlaneScene, frame: Frame? = null) = p.dots(frame).sortedWith(compareBy({ it.zero }, { Math.round(it.re * 1e6) }, { it.im }))
        .joinToString(" ") { "${if (it.zero) "o" else "x"}(%.4f,%.4f)%s".format(java.util.Locale.ROOT, it.re + 0.0, it.im + 0.0, if (it.order > 1) "^${it.order}" else "") }

    @Test fun secondOrderSystem() {
        // Known from every control course: −ζω ± ω√(ζ²−1), on the axis without damping.
        val q = "\\f{ω^{2}}{s^{2}+2ζ ω s+ω^{2}}"
        for (w in listOf(.5, 1.0, 3.0)) for (z in listOf(0.0, .2, .6, 1.0, 1.5, -.3)) {
            val p = poles(q, "ω" to w, "ζ" to z)
            val dots = p.dots(null)
            val want = if (z * z < 1) listOf(-z * w to w * sqrt(1 - z * z), -z * w to -w * sqrt(1 - z * z)) else listOf(-z * w + w * sqrt(z * z - 1) to 0.0, -z * w - w * sqrt(z * z - 1) to 0.0)
            for ((a, b) in want) if (dots.none { hypot(it.re - a, it.im - b) < 1e-7 }) bad += "ω=$w ζ=$z: no pole at $a, $b in ${say(p)}"
            if (dots.sumOf { it.order } != 2) bad += "ω=$w ζ=$z: ${say(p)}"
            val stable = if (z > 0) true else if (z == 0.0) null else false
            if (p.verdict?.second != stable || p.verdict == null) bad += "ω=$w ζ=$z: ${p.verdict}"
        }
        report()
    }

    @Test fun poleMaps() {
        assertEquals("x(-1.0000,-2.0000) x(-1.0000,0.0000) x(-1.0000,2.0000) o(-3.0000,0.0000)", say(poles("\\f{s+3}{(s^{2}+2s+5)(s+1)}")))
        assertEquals("x(-2.0000,0.0000)^3 x(0.0000,0.0000)", say(poles("\\f{1}{s(s+2)^{3}}")))
        assertEquals("x(-3.1416,0.0000) x(0.0000,0.0000) x(3.1416,0.0000)", say(poles("\\f{1}{sin(z)}"), Frame(-4.0, 4.0, -4.0, 4.0)))
        fun verdict(q: String) = poles(q).verdict?.let { if (it.second == true) "stable" else if (it.second == null) "edge" else "unstable" }
        val want = mapOf(
            "\\f{1}{s+1}" to "stable", "\\f{1}{s}" to "edge", "\\f{1}{s^{2}}" to "unstable", "\\f{1}{s^{2}+4}" to "edge", "\\f{1}{(s^{2}+4)^{2}}" to "unstable",
            "\\f{1}{s-1}" to "unstable", "\\f{s-1}{s+1}" to "stable", "\\f{1}{s^{3}+2s^{2}+3s+4}" to "stable", "\\f{1}{s^{3}+s^{2}+2s+8}" to "unstable", "\\f{1}{s^{4}+s^{3}+s^{2}+s+1}" to "unstable",
            "\\f{z}{z-\\f{1}{2}}" to "stable", "\\f{1}{z-1}" to "edge", "\\f{1}{(z-1)^{2}}" to "unstable", "\\f{1}{z^{2}+z+1}" to "edge", "\\f{1}{z-2}" to "unstable", "\\f{1}{z^{2}+0.81}" to "stable",
            "\\f{1}{x+1}" to null, "\\f{1}{sin(z)}" to null,
        )
        for ((q, w) in want) if (verdict(q) != w) bad += "$q: ${verdict(q)}, not $w"
        report()
    }

    @Test fun lettersWithValues() {
        val p = plot("a sin(ω t+φ)", "t", false) as Flat
        val f = p.fitted(mapOf("a" to 2.0, "ω" to 3.0, "φ" to .5))
        for (t in listOf(-1.0, 0.0, .7)) assertEquals(2 * kotlin.math.sin(3 * t + .5), f.function(0)(t), 1e-12)
        val zeros = f.marks(Frame(-2.0, 2.0, -3.0, 3.0)).filter { it.kind == MarkKind.ZERO }.map { it.x }
        val want = (-5..5).map { (it * PI - .5) / 3 }.filter { it in -2.0..2.0 }
        assertEquals(want.size, zeros.size)
        for ((a, b) in want.zip(zeros.sorted())) assertEquals(a, b, 1e-9)
        assertEquals("a", (plot("a sin(ω t+φ)", "a", false) as Flat).across)
    }
    private fun Flat.fitted(v: Map<String, Double>) = Scene2(this, v)

    @Test fun regionsAndStretches() {
        fun lit(q: String, a: Double = -5.0, b: Double = 5.0) = Scene2(plot(q) as Flat).stretches(Frame(a, b, -5.0, 5.0)).joinToString(" ") { "%.4f..%.4f".format(java.util.Locale.ROOT, it.first, it.second) }
        assertEquals("-5.0000..2.0000 3.0000..5.0000", lit("x^{2}-5x+6>0"))
        assertEquals("2.0000..3.0000", lit("x^{2}-5x+6≤0"))
        assertEquals("-1.0000..0.0000 1.0000..5.0000", lit("x>\\f{1}{x}"))
        assertEquals("0.0000..4.0000", lit("\\s{x}<2"))
        assertEquals("-3.0000..-1.0000 1.0000..3.0000", lit("\\q2{x^{2}>1}{x^{2}<9}"))
        // Regions of the plane against the plain formulas.
        val r = Random(3)
        val two = mapOf<String, (Double, Double) -> Boolean>(
            "x^{2}+y^{2}<4" to { x, y -> x * x + y * y < 4 }, "y>x^{2}" to { x, y -> y > x * x }, "\\q2{x+y<2}{x≥0}" to { x, y -> x + y < 2 && x >= 0 }, "x y≥1" to { x, y -> x * y >= 1 },
        )
        for ((q, f) in two) {
            val s = Scene2(plot(q) as Flat)
            if (!s.shaded) bad += "$q isn't shaded"
            repeat(500) { val x = r.nextDouble(-4.0, 4.0); val y = r.nextDouble(-4.0, 4.0); if (s.holds(x, y) != f(x, y)) bad += "$q at $x, $y" }
        }
        report()
    }

    @Test fun keptCurves() {
        val a = plot("x^{2}") as Flat; val b = plot("x+2") as Flat; val c = plot("k x", "x", false) as Flat; val t = plot("sin(t)") as Flat
        val all = Plots.together(a, listOf(b, c, t))
        assertEquals("x^{2} x+2 kx", all.curves.joinToString(" ") { it.label.toString() })
        assertEquals(listOf("k"), all.letters)
        val meet = Scene2(all, mapOf("k" to 0.0)).marks(Frame(-5.0, 5.0, -5.0, 9.0)).filter { it.kind == MarkKind.CROSSING && it.curve == 100 }.map { it.x }.sorted()
        assertEquals(2, meet.size); assertEquals(-1.0, meet[0], 1e-9); assertEquals(2.0, meet[1], 1e-9)
        assertTrue(Plots.together(a, listOf(t)) === a)
    }

    @Test fun holesAreInSight() {
        for ((q, x, y) in listOf(Triple("\\f{x^{2}-1}{x-1}", 1.0, 2.0), Triple("\\f{x^{2}-9}{x+3}", -3.0, -6.0), Triple("\\f{sin(x)}{x}", 0.0, 1.0))) {
            val s = Scene2(plot(q) as Flat); val f = s.fit(1.6)
            if (x !in f.x0..f.x1 || y !in f.y0..f.y1 || s.marks(f).none { it.kind == MarkKind.HOLE && abs(it.x - x) < 1e-9 && abs(it.y - y) < 1e-6 }) bad += "$q: $f ${s.marks(f).map { "${it.kind} ${it.x} ${it.y}" }}"
        }
        report()
    }

    @Test fun surfaces() {
        assertEquals(.6, ReliefScene(plot("x^{2}+y^{2}+z^{2}=9") as Relief).mesh(5.0).tall, .02)
        val s = ReliefScene(plot("x^{2}+y^{2}+z^{2}=9") as Relief)
        for ((x, y) in listOf(0.0 to 0.0, 1.0 to 2.0, -2.0 to .5)) assertEquals(setOf(sqrt(9 - x * x - y * y), -sqrt(9 - x * x - y * y)).map { Math.round(it * 1e9) }.toSet(), (0..1).map { Math.round(s.height(it, x, y) * 1e9) }.toSet())
        assertTrue("reach ${s.reach()}", s.reach() >= 3)
        assertTrue(ReliefScene(plot("\\s{1-x^{2}-y^{2}}") as Relief).reach() in 1.0..2.0)
        val m = s.mesh(5.0)
        for (t in m.tiles) for (i in 0 until t.p.size / 3) if (listOf(t.p[3 * i], t.p[3 * i + 1], t.p[3 * i + 2]).any { !it.isFinite() || abs(it) > 1 + 1e-9 }) bad += "a corner outside the box"
        report()
    }

    /** Anything that can be typed: no crash, nothing but finite strokes, marks where they say, and quickly. */
    private fun anything(seed: Int, n: Int) {
        val r = Random(seed)
        val atoms = listOf("x", "x", "x", "y", "t", "a", "2", "3", "0.5", "π", "e", "k", "z")
        fun text(d: Int): String {
            fun t() = text(d - 1)
            return if (d == 0) atoms.random(r) else when (r.nextInt(17)) {
                0 -> "${t()}+${t()}"; 1 -> "${t()}-${t()}"; 2 -> "(${t()})(${t()})"; 3 -> "\\f{${t()}}{${t()}}"; 4 -> "(${t()})^{2}"; 5 -> "\\s{${t()}}"
                6 -> "sin(${t()})"; 7 -> "ln(${t()})"; 8 -> "e^{${t()}}"; 9 -> "tan(${t()})"; 10 -> "\\a{${t()}}"; 11 -> "(${t()})^{${t()}}"; 12 -> "atan(${t()})"; 13 -> "(${t()})^{-1}"
                14 -> "\\r{3}{${t()}}"; else -> atoms.random(r)
            }
        }
        var drawn = 0; var slowest = 0L to ""
        repeat(n) {
            val d = 1 + r.nextInt(3)
            val q = when (r.nextInt(9)) {
                0 -> "${text(d)}=${text(1)}"; 1 -> "${text(d)}<${text(1)}"; 2 -> "poles(${text(d)})"; 3 -> "\\q2{${text(d)}≥0}{${text(1)}<2}"; 4 -> "\\I{0}{2}{${text(1)}}{x}"
                5 -> "\\L{x}{0}{${text(d)}}"; 6 -> "\\T{x}{0}{3}{${text(1)}}"; else -> text(d)
            }
            val from = System.nanoTime()
            try {
                val p = try { Budget.within(700) { Plots.read(Tokens.read(q), Env()) } } catch (_: MathError) { null } ?: return@repeat
                drawn++
                when (p) {
                    is Flat -> {
                        val s = Scene2(p); val f = s.fit(1.6)
                        if (!(f.w > 0 && f.h > 0 && f.w.isFinite() && f.h.isFinite() && f.x0.isFinite() && f.y0.isFinite())) bad += "$q: frame $f"
                        val v = View(f, 1080.0, 1700.0)
                        for (i in p.curves.indices) if (s.strokes(i, v).any { k -> k.xy.any { !it.isFinite() } }) bad += "$q: a stroke to nowhere"
                        s.stretches(f); s.span(f); s.points
                        val marks = s.marks(f)
                        for (m in marks) if (!m.x.isFinite() || m.y.isInfinite()) bad += "$q: ${m.kind} at ${m.x}, ${m.y}"
                        for (m in marks) if (m.kind == MarkKind.ZERO && !p.levels && abs(s.function(m.curve)(m.x)) > 1e-6 * (1 + f.h) + 1e-9 * (1 + abs(m.x)) * abs(s.slope(m.curve, m.x) ?: 0.0)) bad += "$q: no zero at ${m.x}: ${s.function(m.curve)(m.x)}"
                        Budget.within(1500) { try { Plots.exact(p, marks, f) } catch (_: MathError) { emptyList() } }.forEachIndexed { i, m ->
                            val e = m.exact ?: return@forEachIndexed
                            if (abs(Real(e, emptyList())() - m.x) > 1e-9 * (1 + abs(m.x)) || abs(m.x - marks[i].x) > 1e-4 * f.w) bad += "$q: $e isn't ${marks[i].x}"
                        }
                    }
                    is Relief -> { val s = ReliefScene(p); val k = s.reach(); if (s.mesh(k).tiles.any { t -> t.p.any { !it.isFinite() } }) bad += "$q: a corner nowhere" }
                    is Loop -> { val s = Response(p); s.verdict; s.path; s.fit(1.6); s.decades }
                    is Plane -> { val s = PlaneScene(p); s.dots(null); s.dots(Frame(-9.0, 9.0, -9.0, 9.0)); s.verdict }
                }
            } catch (e: Throwable) { bad += "$q: $e ${e.stackTrace.take(3)}" }
            ((System.nanoTime() - from) / 1_000_000).let { if (it > slowest.first) slowest = it to q }
        }
        println("anything $seed: $drawn of $n drawn, slowest ${slowest.first} ms ${slowest.second}")
        if (slowest.first > 4000) bad += "slow: $slowest"
        assertTrue("$drawn drawn", drawn > n / 4)
        report()
    }
    @Test fun anything1() = anything(1, 500)
    @Test fun anything2() = anything(2, 500)
}
