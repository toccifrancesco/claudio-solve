package dev.claudio.solve

import dev.claudio.solve.cas.Trace
import dev.claudio.solve.cas.definite
import dev.claudio.solve.cas.diff
import dev.claudio.solve.cas.integrate
import dev.claudio.solve.cas.sameValue
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.solveEquation
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.OutOfTime
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.numeric
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Random questions, checked against plain floating point. */
class FuzzTest {
    private val bad = LinkedHashMap<String, String>()
    private fun report() = assertTrue("${bad.size} wrong\n" + bad.entries.take(25).joinToString("\n") { "${it.key}  →  ${it.value}" }, bad.isEmpty())

    /** Random formula text, so what is tested is what can be typed. */
    private fun text(r: Random, depth: Int, vars: List<String>, j: Boolean = false): String {
        if (depth == 0 || r.nextInt(6) == 0) return when (r.nextInt(if (j) 7 else 6)) {
            0, 1, 2 -> if (vars.isEmpty()) "${r.nextInt(1, 10)}" else vars.random(r)
            3, 4 -> "${r.nextInt(1, 10)}"
            5 -> if (vars.isEmpty()) listOf("π", "e").random(r) else "${r.nextInt(1, 4)}"
            else -> "i"
        }
        fun t() = text(r, depth - 1, vars, j)
        return when (r.nextInt(11)) {
            0, 1 -> "(${t()}+${t()})"
            2 -> "(${t()}-${t()})"
            3, 4 -> "(${t()})(${t()})"
            5 -> "\\f{${t()}}{${t()}}"
            6 -> "(${t()})^{${r.nextInt(2, 4)}}"
            7 -> "\\s{${t()}}"
            8 -> listOf("sin", "cos", "ln", "atan", "tan").random(r) + "(${t()})"
            9 -> "e^{${t()}}"
            else -> "\\a{${t()}}"
        }
    }

    private fun parse(q: String): Expr? = try { Parser(Tokens.read(q), Env()).parse() } catch (_: MathError) { null }

    /** Plain evaluation of the text, without any of the exact engine's rewriting. */
    private fun naive(q: String, v: Map<String, Cx>): Cx? {
        val row = Tokens.read(q)
        fun F.of(z: Cx): Cx {
            // Sines of astronomic angles are noise, and atan jumps along the imaginary axis.
            if (z.mod > 1e5 && this != F.LN && this != F.ATAN || this == F.ATAN && Math.abs(z.re) < 1e-12 && z.im != 0.0) throw MathError("noise")
            return numeric(z)
        }
        fun row(r: dev.claudio.solve.edit.Row): Cx {
            var i = 0
            fun t() = (r.items.getOrNull(i) as? dev.claudio.solve.edit.Glyph)?.t
            lateinit var sum: () -> Cx
            fun atom(): Cx {
                val it = r.items[i++]
                val x = if (it is dev.claudio.solve.edit.Box) when (it.kind) {
                    dev.claudio.solve.edit.BoxKind.FRAC -> row(it.slots[0]) / row(it.slots[1])
                    dev.claudio.solve.edit.BoxKind.SQRT -> row(it.slots[0]).sqrt()
                    else -> Cx(row(it.slots[0]).mod)
                } else when (val g = (it as dev.claudio.solve.edit.Glyph).t) {
                    "(" -> sum().also { i++ }
                    "π" -> Cx(Math.PI); "e" -> Cx(Math.E); "i" -> Cx.I
                    "sin" -> { i++; F.SIN.of(sum().also { i++ }) }
                    "cos" -> { i++; F.COS.of(sum().also { i++ }) }
                    "tan" -> { i++; F.TAN.of(sum().also { i++ }) }
                    "ln" -> { i++; F.LN.of(sum().also { i++ }) }
                    "atan" -> { i++; F.ATAN.of(sum().also { i++ }) }
                    else -> v[g] ?: Cx(g.toDouble())
                }
                val up = r.items.getOrNull(i)
                return if (up is dev.claudio.solve.edit.Box && up.kind == dev.claudio.solve.edit.BoxKind.SUP) { i++; x.pow(row(up.slots[0])) } else x
            }
            fun term(): Cx { var a = atom(); while (i < r.items.size && t() != "+" && t() != "−" && t() != ")") a *= atom(); return a }
            sum = { var a = term(); while (t() == "+" || t() == "−") { val op = t(); i++; val b = term(); a = if (op == "+") a + b else a - b }; a }
            return sum()
        }
        return row(row).takeIf { it.mod.isFinite() && it.mod < 1e8 }
    }

    private fun close(a: Cx, b: Cx) = (a - b).mod <= 1e-6 * (1 + a.mod)

    private fun values(vars: List<String>, vararg at: Double) = vars.mapIndexed { i, n -> n to Cx(at[i % at.size] + i * .31) }.toMap()

    @Test fun numbers() {
        val r = Random(11)
        repeat(6000) { k ->
            val q = text(r, 3, emptyList(), j = k % 2 == 0)
            val want = try { naive(q, emptyMap()) } catch (_: MathError) { null } ?: return@repeat
            try {
                Budget.within(4000) {
                    val e = parse(q) ?: return@within
                    if (!close(want, e.numeric())) bad[q] = "$want vs ${e.numeric()} = ${Show.row(e)}"
                    val back = Parser(Show.row(e), Env()).parse().numeric()
                    if (!close(want, back)) bad[q] = "reads back as $back from ${Show.row(e)}"
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        report()
    }

    @Test fun simplifying() {
        val r = Random(5)
        repeat(2500) { k ->
            val vars = if (k % 3 == 0) listOf("x", "y") else listOf("x")
            val q = text(r, 3, vars, j = k % 4 == 0)
            try {
                Budget.within(5000) {
                    val e = simplify(parse(q) ?: return@within)
                    val back = Parser(Show.row(e), Env()).parse()
                    for (at in listOf(0.73, 1.91, -1.37)) {
                        val v = values(vars, at)
                        val want = try { naive(q, v) } catch (_: MathError) { null } ?: continue
                        val got = try { e.numeric(v) } catch (_: MathError) { continue }
                        if (got.mod.isFinite() && !close(want, got)) { bad[q] = "at $at $want vs $got = ${Show.row(e)}"; break }
                        val again = try { back.numeric(v) } catch (_: MathError) { continue }
                        if (again.mod.isFinite() && !close(want, again)) { bad[q] = "at $at reads back wrong: ${Show.row(e)}"; break }
                    }
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        report()
    }

    @Test fun calculusAndEquations() {
        val r = Random(23)
        var found = 0; var asked = 0; var slow = 0
        repeat(1500) {
            val q = text(r, 2, listOf("x"))
            try {
                Budget.within(6000) {
                    val f = parse(q) ?: return@within
                    // Derivative against a difference quotient.
                    val d = try { simplify(diff(f, "x")) } catch (_: MathError) { return@within }
                    for (at in listOf(0.83, 2.17)) {
                        val h = 1e-5
                        val (a, b) = try { f.numeric(mapOf("x" to Cx(at + h))) to f.numeric(mapOf("x" to Cx(at - h))) } catch (_: MathError) { continue }
                        val want = (a - b) / Cx(2 * h)
                        val got = try { d.numeric(mapOf("x" to Cx(at))) } catch (_: MathError) { continue }
                        // Where the function jumps or explodes the quotient says nothing.
                        if (!want.isReal || want.mod > 1e4 || a.mod > 1e5 || !got.mod.isFinite()) continue
                        if ((want - got).mod > 1e-3 * (1 + want.mod)) bad["d $q"] = "at $at $want vs $got = ${Show.row(d)}"
                    }
                    asked++
                    val F = integrate(f, "x", Trace())
                    if (F != null) { found++; if (!sameValue(diff(F, "x"), f)) bad["∫ $q"] = Show.row(F).toString() }
                }
                Budget.within(6000) {
                    val f = parse(q) ?: return@within
                    val s = try { solveEquation(f, Num.TWO, "x", Trace()) } catch (_: MathError) { return@within }
                    for (root in s.roots) {
                        val v = root.value.numeric(mapOf("k" to Cx(2.0)))
                        val y = try { f.numeric(mapOf("x" to v)) } catch (_: MathError) { continue }
                        if ((y - Cx(2.0)).mod > 1e-5 * (1 + v.mod)) bad["$q=2"] = "x=${Show.row(root.value)} gives $y"
                    }
                }
                // No area may be off from a plain midpoint sum.
                Budget.within(6000) {
                    val f = parse(q) ?: return@within
                    val ys = (0 until 4000).map { k -> try { f.numeric(mapOf("x" to Cx(1 + (k + .5) / 4000))) } catch (_: MathError) { return@within } }
                    if (ys.any { !it.isReal || !(it.mod < 1e3) }) return@within
                    if (ys.zipWithNext().any { (a, b) -> (a - b).mod > 1 }) return@within
                    val want = ys.sumOf { it.re } / 4000
                    val got = definite(f, "x", Num.ONE, Num.TWO, Trace()).let { it.exact?.numeric()?.re ?: it.value!! }
                    if (Math.abs(want - got) > 1e-3 * (1 + Math.abs(want))) bad["∫₁² $q"] = "$want vs $got"
                }
            } catch (x: OutOfTime) { slow++; println("SLOW $q") } catch (x: MathError) { if (x.message != "NO FORMULA FOUND") bad["area $q"] = x.message!! } catch (x: RuntimeException) { bad[q] = x.toString() + x.stackTrace.take(3) }
        }
        println("FUZZ integrals found $found of $asked, slow $slow")
        if (slow > 15) bad["slow"] = "$slow"
        report()
    }

    /** Keys mashed at random: an answer or a message, never a crash. */
    @Test fun garbage() {
        val r = Random(3)
        val keys = listOf("1", "2", "0", ".", "E", "+", "−", "×", "÷", "(", ")", "x", "y", "i", "π", "e", "=", "!", "%", "∞", "ᵀ", "•", "sin", "ln", "det", "curl", "grad", "div", "mod", "nCr", "ANS",
            "\\f{1}{x}", "\\f{}{2}", "^{2}", "^{−1}", "^{x}", "\\s{x}", "\\r{3}{x}", "\\r{}{2}", "\\l{2}", "\\a{x}", "\\i{x}{x}", "\\i{}{x}", "\\I{0}{∞}{x}{x}", "\\d{x}{x^{2}}", "\\d{2}{x}", "\\D{x}{x}{}",
            "\\m2x2{1}{2}{3}{4}", "\\m3x1{x}{y}{z}", "\\m2x1{}{1}", "\\q2{x=1}{y=2}", "\\q2{x}{y=2}", "\\m1x2{1}{x}")
        repeat(20000) {
            val q = List(r.nextInt(1, 7)) { keys.random(r) }.joinToString(" ")
            try { Budget.within(1500) { Solver.run(Tokens.read(q), Env()) } } catch (_: MathError) { } catch (x: RuntimeException) { bad[q] = "$x ${x.stackTrace.take(3)}" }
        }
        report()
    }
}
