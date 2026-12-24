package dev.claudio.solve

import dev.claudio.solve.cas.Curve1
import dev.claudio.solve.cas.OdeAnswer
import dev.claudio.solve.cas.at
import dev.claudio.solve.cas.diff
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.graph.Plots
import dev.claudio.solve.graph.Response
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Differential equations, transforms, series and margins against known_signals.tsv: see tools/known_signals.py. */
class SignalsTest {
    private val rows = javaClass.getResource("/known_signals.tsv")!!.readText().trim('\n').lines().map { it.split("\t") }
    private val values = Letters.all.associateWith { n -> Cx(n[0].code * 37 % 101 / 60.0 + .3) }
    private fun cx(s: String) = s.split(" ").let { Cx(it[0].toDouble(), it[1].toDouble()) }
    private fun near(a: Cx, b: Cx, tol: Double = 1e-8) = (a - b).mod <= tol * (1 + b.mod)

    private fun each(vararg kinds: String, check: (List<String>) -> String?) {
        val bad = ArrayList<String>(); var n = 0; var slowest = 0L to ""
        for (r in rows.filter { it[0] in kinds }) {
            val from = System.nanoTime(); n++
            try { Budget.within(6000) { check(r) }?.let { bad += "${r[1]}: $it" } } catch (e: Throwable) { bad += "${r[1]}: $e ${if (e is MathError) "" else e.stackTrace.take(4)}" }
            ((System.nanoTime() - from) / 1_000_000).let { if (it > slowest.first) slowest = it to r[1] }
        }
        println("${kinds.toList()}: ${n - bad.size} of $n, slowest ${slowest.first} ms ${slowest.second}")
        assertTrue(bad.joinToString("\n", "\n"), bad.isEmpty() && n > 0)
    }

    // ---- differential equations ----

    private fun solve(q: String): OdeAnswer { val row = Tokens.read(q); return Solver.odeAnswer(row, Env(), Solver.unknown(row)!!) }
    private fun Expr.real(at: Map<String, Double>): Double = numeric(at.mapValues { Cx(it.value) }).let { if (abs(it.im) > 1e-7 * (1 + it.mod)) Double.NaN else it.re }

    /** Does some choice of the constants go through the starting values, and then through the points of the independent solution? */
    private fun reaches(c: Curve1, x0: Double, start: List<Double>, xs: List<Double>, ys: List<Double>): Boolean {
        c.implicit?.let { (a, b) ->
            val phi = a - b
            val names = phi.symbols() - "x" - "y"
            val zero = names.associateWith { 0.0 }
            val at0 = phi.real(zero + mapOf("x" to x0, "y" to start[0]))
            return xs.zip(ys).all { (x, y) -> abs(phi.real(zero + mapOf("x" to x, "y" to y)) - at0) < 1e-8 * (1 + abs(at0)) }
        }
        val ds = ArrayList<Expr>().also { l -> l += c.value!!; repeat(start.size - 1) { _ -> l += diff(l.last(), "x") } }
        val names = c.value!!.symbols() - "x"
        fun off(v: DoubleArray) = DoubleArray(start.size) { k -> try { ds[k].real(names.indices.associate { names[it] to v[it] } + ("x" to x0)) - start[k] } catch (_: MathError) { Double.NaN } }
        val tries = listOf(.5, 1.7, -1.3, 4.0, .05, -.4, 9.0, -5.0)
        for (s in tries) for (s2 in if (names.size > 1) tries else listOf(0.0)) {
            var v = DoubleArray(names.size) { if (it == 0) s else s2 + it * .37 }
            var e = off(v)
            for (step in 0..60) {
                if (e.any { it.isNaN() } || e.all { abs(it) < 1e-12 }) break
                val j = Array(e.size) { DoubleArray(names.size + 1) }
                for (k in names.indices) { val h = 1e-6 * (1 + abs(v[k])); val p = off(v.copyOf().also { it[k] += h }); val m = off(v.copyOf().also { it[k] -= h }); for (i in e.indices) j[i][k] = (p[i] - m[i]) / (2 * h) }
                for (i in e.indices) j[i][names.size] = -e[i]
                val d = gauss(j) ?: break
                var t = 1.0
                while (t > 1e-4) { val w = DoubleArray(v.size) { v[it] + t * d[it] }; val f = off(w); if (f.none { it.isNaN() } && f.sumOf { it * it } <= e.sumOf { it * it }) { v = w; e = f; break }; t /= 2 }
                if (t <= 1e-4) break
            }
            if (e.any { it.isNaN() || abs(it) > 1e-9 }) continue
            val at = names.indices.associate { names[it] to v[it] }
            if (xs.zip(ys).all { (x, y) -> try { abs(c.value.real(at + ("x" to x)) - y) < 1e-6 * (1 + abs(y)) } catch (_: MathError) { false } }) return true
        }
        return false
    }
    private fun gauss(m: Array<DoubleArray>): DoubleArray? {
        val n = m[0].size - 1
        if (m.size != n) return null
        for (c in 0 until n) {
            val p = (c until n).maxBy { abs(m[it][c]) }
            if (abs(m[p][c]) < 1e-14) return null
            val t = m[c]; m[c] = m[p]; m[p] = t
            for (r in 0 until n) if (r != c) { val f = m[r][c] / m[c][c]; for (k in c..n) m[r][k] -= f * m[c][k] }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }
    private fun list(s: String) = s.split(";").map { it.toDouble() }

    @Test fun generalSolutions() = each("ode") { (_, q, x0, start, xs, ys) ->
        val r = solve(q)
        val order = list(start).size
        when {
            r.track != null || r.curves.isEmpty() -> "no formula"
            r.curves.none { c -> (c.value?.symbols()?.minus("x")?.size ?: 1) == order } -> "not $order constants: ${r.curves.map { it.value }}"
            r.curves.none { reaches(it, x0.toDouble(), list(start), list(xs), list(ys)) } -> "doesn't reach ${list(ys)}: ${r.curves.map { it.value?.let(Show::row) ?: it.implicit }}"
            else -> null
        }
    }

    @Test fun startingValues() = each("ode", "numbers") { r ->
        val (_, q, x0, start, xs) = r; val ys = list(r[5])
        val from = start.split(";")
        val x = x0.removeSuffix(".0")
        val asked = "\\q${from.size + 1}{$q}" + from.withIndex().joinToString("") { (k, v) -> "{y${"′".repeat(k)}($x)=$v}" }
        val a = solve(asked)
        val row = Tokens.read(asked)
        check(Tokens.read(row.toString()).toString() == row.toString()) { "reads back wrong" }
        if (r[0] == "numbers") {
            val t = a.track ?: return@each "a formula? ${a.curves.map { it.value }}"
            return@each list(xs).zip(ys).firstOrNull { (p, y) -> !(abs(t(p) - y) < 1e-7 * (1 + abs(y))) }?.let { (p, y) -> "at $p: ${t(p)}, not $y" }
        }
        if (a.track != null || a.curves.size != 1) return@each "${a.curves.size} answers ${a.curves.map { it.value?.let(Show::row) ?: it.implicit }} ${a.track}"
        // What the display says, read back.
        val shown = Solver.run(row, Env()).lines.single().exact.toString()
        val c = a.curves[0]
        list(xs).zip(ys).firstOrNull { (p, y) ->
            c.implicit?.let { (l, m) -> return@firstOrNull abs((l - m).real(mapOf("x" to p, "y" to y))) > 1e-7 }
            val v = c.value!!.real(mapOf("x" to p))
            val said = Parser(Tokens.read(shown.substringAfter(if (c.approx) "≈" else "=")), Env()).parse().real(mapOf("x" to p))
            !(abs(v - y) < 1e-7 * (1 + abs(y))) || !(abs(said - y) < 1e-4 * (1 + abs(y)))
        }?.let { (p, y) -> "at $p not $y: $shown" }
    }

    // ---- transforms ----

    private fun value(q: String, env: Env = Env()) = Solver.run(Tokens.read(q), env).value

    @Test fun laplace() = each("laplace") { (_, q, a, b) ->
        val f = value("laplace($q)")
        listOf(Cx(3.1) to cx(a), Cx(4.7, 1.3) to cx(b)).firstOrNull { (s, w) -> !near(f.numeric(values + ("s" to s)), w, 1e-9) }?.let { (s, w) -> "at $s: ${f.numeric(values + ("s" to s))}, not $w, from $f" }
    }
    @Test fun laplaceBack() = each("ilaplace") { r ->
        val f = value("ilaplace(${r[1]})")
        listOf(.8, 1.9, 3.3).zip(r.drop(2)).firstOrNull { (t, w) -> !near(f.numeric(values + ("t" to Cx(t))), Cx(w.toDouble())) }?.let { (t, w) -> "at $t: ${f.numeric(values + ("t" to Cx(t)))}, not $w, from $f" }
    }
    @Test fun fourier() = each("fourier") { r ->
        listOf(false, true).firstNotNullOfOrNull { hz ->
            val f = value("fourier(${r[1]})", Env().also { it.hertz = hz })
            val name = if (hz) "f" else "ω"
            listOf(.7, -2.3).zip(r.drop(if (hz) 4 else 2)).firstOrNull { (w, v) -> !near(f.numeric(mapOf(name to Cx(w))), cx(v)) }?.let { (w, v) -> "at $name=$w: ${f.numeric(mapOf(name to Cx(w)))}, not $v, from $f" }
        }
    }
    @Test fun fourierBack() = each("ifourier") { r ->
        val f = value("ifourier(${r[1]})")
        listOf(.6, -1.7).zip(r.drop(2)).firstOrNull { (t, w) -> !near(f.numeric(mapOf("t" to Cx(t))), cx(w)) }?.let { (t, w) -> "at $t: ${f.numeric(mapOf("t" to Cx(t)))}, not $w, from $f" }
    }
    @Test fun tables() = each("table") { (_, q, want) ->
        val f = value(q); val w = Parser(Tokens.read(want), Env()).parse()
        if (simplify(f - w) == Num.ZERO) null else "$f, not $w"
    }
    /** There and back: the transform of the inverse is what was asked. */
    @Test fun roundTrips() = each("ilaplace", "laplace") { r ->
        val there = if (r[0] == "laplace") "laplace" else "ilaplace"; val again = if (r[0] == "laplace") "ilaplace" else "laplace"
        val one = Solver.run(Tokens.read("$there(${r[1]})"), Env())
        if ("≈" in "${one.about}${one.note}" || one.rounded) return@each null
        val f = try { value("$again(${Show.row(one.value)})") } catch (e: MathError) { return@each "$again(${Show.row(one.value)}): ${e.message}" }
        val asked = Parser(Tokens.read(r[1]), Env()).parse()
        val name = if (r[0] == "laplace") "t" else "s"
        listOf(.8, 2.35, 3.7).firstOrNull { !near(f.numeric(values + (name to Cx(it))), asked.numeric(values + (name to Cx(it))), 1e-7) }?.let { "at $it ${Show.row(f)}" }
    }
    @Test fun series() = each("series") { r ->
        val f = value(r[1])
        listOf(.35, 1.45).zip(r.drop(2)).firstOrNull { (t, w) -> !near(f.numeric(mapOf("t" to Cx(t))), Cx(w.toDouble())) }?.let { (t, w) -> "at $t: ${f.numeric(mapOf("t" to Cx(t)))}, not $w, from $f" }
    }

    // ---- loops ----

    @Test fun margins() = each("loop") { (_, q, pm, gm, open, right) ->
        val r = Response(Solver.loop(Tokens.read("bode($q)"), Env()))
        fun off(got: dev.claudio.solve.graph.Crossing?, want: String) = if (want == "none") got != null else got == null || want.split(" ").map { it.toDouble() }.let { (w, m) -> abs(got.w - w) > 1e-6 * w || abs(got.margin - m) > 1e-5 }
        val h = r.at(2.7)
        when {
            off(r.phaseMargin, pm) -> "phase margin ${r.phaseMargin?.margin} at ${r.phaseMargin?.w}, not $pm"
            off(r.gainMargin, gm) -> "gain margin ${r.gainMargin?.margin} at ${r.gainMargin?.w}, not $gm"
            r.unstable != open.toInt() -> "${r.unstable} open-loop poles on the right"
            r.closedRight != right.toInt() -> "${r.closedRight} closed-loop poles on the right, not $right"
            r.winding().let { it != null && it != right.toInt() - open.toInt() } -> "turns ${r.winding()} times"
            // Far from every corner the straight lines are the curves.
            abs(r.gain(1e-5) - r.gainLine(1e-5)) > .01 || r.delay == 0.0 && abs(r.gain(1e6) - r.gainLine(1e6)) > .01 -> "asymptotes ${r.gainLine(1e-5)} ${r.gainLine(1e6)}"
            r.delay == 0.0 && (abs(r.phase(1e-5) - r.phaseLine(1e-5)) > .1 || abs(r.phase(1e7) - r.phaseLine(1e7)) > .1) -> "phase lines ${r.phase(1e-5)} ${r.phaseLine(1e-5)}; ${r.phase(1e7)} ${r.phaseLine(1e7)}"
            abs((Math.toDegrees(h.arg) - r.phase(2.7)).let { it - 360 * Math.rint(it / 360) }) > 1e-6 -> "phase ${r.phase(2.7)}"
            else -> null
        }
    }

    /** A finger on the ruler of K asks for all of this at every frame. */
    @Test fun quickEnough() {
        val plot = Solver.loop(Tokens.read("nyquist(\\f{K(s+1)}{s(s^{2}+4s+13)})"), Env())
        fun once(k: Double) = Response(plot, mapOf("K" to k)).let { r -> r.phaseMargin; r.gainMargin; r.verdict; r.encirclements; r.path.size }
        repeat(200) { once(1.0 + it * .01) }
        val from = System.nanoTime(); repeat(100) { once(1.0 + it * .01) }
        val ms = (System.nanoTime() - from) / 1e8
        println("a response in %.2f ms, ${once(1.0)} points".format(ms))
        assertTrue("$ms ms", ms < 8)
    }

    /** Every solution, transform and response can be put on paper. */
    @Test fun drawn() = each("ode", "numbers", "laplace", "ilaplace", "fourier", "series", "loop") { r ->
        val q = when (r[0]) { "loop" -> "nyquist(${r[1]})"; "laplace", "ilaplace", "fourier" -> "${r[0]}(${r[1]})"
            "numbers" -> r[3].split(";").let { v -> "\\q${v.size + 1}{${r[1]}}" + v.withIndex().joinToString("") { (k, s) -> "{y${"′".repeat(k)}(${r[2].removeSuffix(".0")})=$s}" } }; else -> r[1] }
        // 1 and 1/s are flat lines without a letter.
        if (r[1] == "\\f{1}{s}") return@each null
        val p = Plots.read(Tokens.read(q), Env()) ?: return@each "nothing to draw"
        when (p) {
            is dev.claudio.solve.graph.Loop -> Response(p).let { l -> if (l.path.size < 50 || l.path.any { !it.first.isNaN() && !it.second.mod.isFinite() }) "path of ${l.path.size}" else null }
            is dev.claudio.solve.graph.Flat -> {
                val s = dev.claudio.solve.graph.Scene2(p, p.letters.withIndex().associate { (i, n) -> n to 1.0 + i }); val f = s.fit(1.6)
                val v = dev.claudio.solve.graph.View(f, 1080.0, 1700.0)
                if (p.curves.indices.all { s.strokes(it, v).isEmpty() } && s.spikes.isEmpty()) "an empty page: $f" else null
            }
            else -> "$p"
        }
    }
    /** Whatever is typed, there is an answer or a plain refusal, soon, and what is said can be read back and drawn. */
    @Test fun anything() {
        val r = kotlin.random.Random(7); val bad = ArrayList<String>(); var said = 0; var slowest = 0L to ""
        fun term(v: String, d: Int): String {
            if (d == 0) return listOf(v, "1", "2", "a", v, "0.5", "0").random(r)
            fun t() = term(v, d - 1)
            return when (r.nextInt(12)) {
                0 -> "${t()}+${t()}"; 1 -> "${t()}-${t()}"; 2 -> "(${t()})(${t()})"; 3 -> "\\f{${t()}}{${t()}}"; 4 -> "(${t()})^{2}"; 5 -> "\\s{${t()}}"; 6 -> "sin(${t()})"; 7 -> "e^{-${t()}}"
                8 -> "step(${t()})"; 9 -> "delta(${t()})"; 10 -> "\\a{${t()}}"; else -> t()
            }
        }
        repeat(1200) {
            val d = 1 + r.nextInt(2)
            val q = when (r.nextInt(9)) {
                0 -> "laplace(${term("t", d)})"; 1 -> "ilaplace(${term("s", d)})"; 2 -> "fourier(${term("t", d)})"; 3 -> "ifourier(${term("ω", d)})"
                4 -> "\\F{t}{-π}{π}{3}{${term("t", d)}}"; 5 -> (if (r.nextBoolean()) "bode" else "nyquist") + "(${term("s", d)})"
                6 -> "y′=${term("x", d)}+${term("y", d)}"; 7 -> "y′′+${term("x", 1)}y′+${term("y", d)}=${term("x", 1)}"
                else -> "\\q2{y′=${term("y", d)}(${term("x", 1)})}{y(0)=1}"
            }
            val from = System.nanoTime()
            try {
                val res = try { Budget.within(1500) { Solver.run(Tokens.read(q), Env()) } } catch (_: MathError) { null }
                if (res != null) {
                    said++
                    for (l in res.lines.map { it.exact } + res.exact) Tokens.read(l.toString()).let { if (it.toString() != l.toString()) bad += "$q: $l reads back as $it" }
                }
                val p = try { Budget.within(1500) { Plots.read(Tokens.read(q), Env()) } } catch (_: MathError) { null }
                when (p) {
                    is dev.claudio.solve.graph.Flat -> { val s = dev.claudio.solve.graph.Scene2(p); val f = s.fit(1.6); val v = dev.claudio.solve.graph.View(f, 1080.0, 1700.0)
                        if (!(f.w > 0 && f.h > 0 && f.w.isFinite() && f.h.isFinite())) bad += "$q: frame $f"
                        p.curves.indices.forEach { s.strokes(it, v) }; s.marks(f) }
                    is dev.claudio.solve.graph.Loop -> try { Response(p).let { l -> l.verdict; l.path; l.fit(1.6); l.decades.let { (a, b) -> if (!(b > a && b - a < 40)) bad += "$q: decades $a $b" }
                        l.winding()?.let { w -> l.encirclements?.let { e -> if (l.delay == 0.0 && w != e) bad += "$q: turns $w, by the roots $e" } } } } catch (_: MathError) {}
                    else -> {}
                }
            } catch (e: Throwable) { bad += "$q: $e ${e.stackTrace.take(3)}" }
            ((System.nanoTime() - from) / 1_000_000).let { if (it > slowest.first) slowest = it to q }
        }
        println("anything: $said of 1200 answered, slowest ${slowest.first} ms ${slowest.second}")
        assertTrue(bad.joinToString("\n", "\n"), bad.isEmpty() && slowest.first < 5000 && said > 500)
    }
    private operator fun <T> List<T>.component6() = this[5]
}
