package dev.claudio.solve

import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Line
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.numeric
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/** Textbook questions against answers worked out by other programs: see tools/known_answers.py. */
class KnownTest {
    private val wrong = mutableListOf<String>()
    private fun cx(s: String) = s.split(" ").let { Cx(it[0].toDouble(), it[1].toDouble()) }
    private fun near(a: Cx, b: Cx, tol: Double = 1e-8) = (a - b).mod <= tol * (1 + b.mod)
    private fun ask(q: String): Result = Budget.within(6000) { Solver.run(Tokens.read(q), Env()) }
    private fun at(x: Double) = mapOf("x" to Cx(x))

    /** What the display says: "x=2,  y=1" read back into numbers. "≈" lines are decimals of at least 9 digits. */
    private fun shown(l: Line, k: Int = 0): List<Cx> {
        val out = mutableListOf<Cx>(); var part = Row()
        fun close() {
            val cut = part.items.indexOfFirst { it is Glyph && (it.t == "=" || it.t == "≈") }
            val value = Row().also { r -> part.items.drop(cut + 1).forEach { r.add(if (it is Glyph && it.t == "k") Glyph("$k") else it.copy()) } }
            // 2πk with k = −1 would read as 2π−1, so k stays a whole number from 0 up, and the turn is closed below.
            out += Parser(value, Env()).parse().numeric(); part = Row()
        }
        l.exact.items.forEach { if (it is Glyph && it.t == ",") close() else part.add(it.copy()) }
        close()
        return out
    }

    private fun sameSet(got: List<List<Cx>>, want: List<List<Cx>>, tol: Double): Boolean =
        got.size == want.size && want.all { w -> got.any { g -> g.size == w.size && g.zip(w).all { (a, b) -> near(a, b, tol) } } }

    private fun check(kind: String, q: String, want: List<String>): String? {
        when (kind) {
            "number" -> ask(q).value.numeric().let { if (!near(it, cx(want[0]))) return "$it" }
            "derivative" -> ask("\\d{x}{$q}").value.let { d ->
                listOf(.7, 1.9).zip(want).forEach { (x, w) -> d.numeric(at(x)).let { if (!near(it, cx(w))) return "at $x: $it, from $d" } }
            }
            "integral" -> ask("\\i{$q}{x}").value.let { f -> (f.numeric(at(1.9)) - f.numeric(at(.7))).let { if (!near(it, Cx(want[0].toDouble()))) return "$it" } }
            "area" -> ask(q).value.numeric().let { if (!near(it, Cx(want[0].toDouble()))) return "$it" }
            "diverges" -> return try { "${ask(q).value}" } catch (e: MathError) { if (e.message == "DOES NOT CONVERGE") null else e.message }
            "roots", "reals" -> ask(q).let { r ->
                val got = r.lines.map(::shown)
                if (!sameSet(got, want.map { listOf(cx(it)) }, 1e-7)) return "$got ${r.note}"
            }
            "none" -> ask(q).let { if (it.lines.isNotEmpty() || it.note?.startsWith("NO ") != true) return "${it.lines.map { l -> l.exact }} ${it.note}" }
            "always" -> ask(q).let { if (it.note != "TRUE FOR EVERY x") return "${it.note}" }
            "turn" -> ask(q).let { r ->
                val got = r.lines.flatMap { l -> (0..4).flatMap { k -> shown(l, k) } }.map { it.re.mod(2 * PI) }.map { if (2 * PI - it < 1e-6) 0.0 else it }
                    .fold(listOf<Double>()) { a, x -> if (a.any { Math.abs(it - x) < 1e-5 }) a else a + x }
                // SymPy's double roots are only good to six digits.
                if (!sameSet(got.map { listOf(Cx(it)) }, want.map { listOf(cx(it)) }, 2e-6)) return "$got from ${r.lines.map { it.exact }}"
            }
            "system" -> ask(q).let { r ->
                val lines = r.lines.map(::shown)
                val got = if (lines.all { it.size == 1 }) listOf(lines.map { it[0] }) else lines
                if (!sameSet(got, want.map { it.split(";").map(::cx) }, 1e-8)) return "$got"
            }
            "cells" -> ask(q).value.let { v ->
                val got = (if (v is Mat) v.cells else listOf(v)).map { e: Expr -> e.numeric(mapOf("x" to Cx(.7), "y" to Cx(1.3), "z" to Cx(.4))) }
                val cells = want[0].split(";").map(::cx)
                if (got.size != cells.size || got.zip(cells).any { (a, b) -> !near(a, b) }) return "$got"
            }
            else -> error(kind)
        }
        return null
    }

    @Test fun knownAnswers() {
        val count = HashMap<String, Int>()
        javaClass.getResource("/known.tsv")!!.readText().lines().filter { it.isNotBlank() }.forEach { l ->
            val f = l.split("\t")
            val said = try { check(f[0], f[1], f.drop(2)) } catch (e: MathError) { e.message } catch (e: RuntimeException) { "$e ${e.stackTrace.take(2)}" }
            count.merge(f[0], 1, Int::plus)
            if (said != null) wrong += "${f[0]} ${f[1]}  want ${f.drop(2)}  →  $said"
        }
        println("KNOWN $count")
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }
}
