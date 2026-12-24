package dev.claudio.solve

import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Line
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Letters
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
    /** The letter standing where the questions say x, and the ones declared complex. */
    private var letter = "x"
    private var complex = emptySet<String>()
    private fun rename(r: Row): Row = Row().also { out ->
        r.items.forEach { out.add(if (it is Glyph) Glyph(if (it.t == "x") letter else it.t) else (it as Box).let { b -> Box(b.kind, b.slots.map(::rename), b.cols) }) }
    }
    private fun ask(q: String): Result = Budget.within(6000) {
        val row = rename(Tokens.read(q))
        // The tape keeps questions as text: they must survive the trip.
        check(Tokens.read(row.toString()).toString() == row.toString()) { "$row reads back wrong" }
        Solver.run(row, Env(complex = complex))
    }
    private fun at(x: Double) = mapOf(letter to Cx(x))

    /** A fixed value for every letter, the same as in known_answers.py. */
    private val values get() = Letters.all.associateWith { n ->
        val k = n[0].code
        Cx(k * 37 % 101 / 60.0 + .3, if (n in complex) k * 53 % 97 / 80.0 - .5 else 0.0)
    }

    /** What the display says: "x=2,  y=1" read back into numbers. "≈" lines are decimals of at least 9 digits. */
    private fun shown(l: Line, k: Int = 0): List<Cx> {
        val out = mutableListOf<Cx>(); var part = Row()
        fun close() {
            val cut = part.items.indexOfFirst { it is Glyph && (it.t == "=" || it.t == "≈") }
            val whole = if (letter == "k" ) "n" else "k"
            fun fill(items: List<dev.claudio.solve.edit.Item>): Row = Row().also { r ->
                items.forEach { i ->
                    if (i is Glyph && i.t == whole) Tokens.read("($k)").items.toList().forEach { r.add(it) }
                    else r.add(if (i is Box) Box(i.kind, i.slots.map { fill(it.items) }, i.cols) else i.copy())
                }
            }
            val value = fill(part.items.drop(cut + 1))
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
            "always" -> ask(q).let { if (it.note != "TRUE FOR EVERY $letter") return "${it.note}" }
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
            "letters" -> {
                complex = want[0].split(",").toSet() - ""
                val v = ask(q).value
                val got = (if (v is Mat) v.cells else listOf(v)).map { it.numeric(values) }
                val cells = want[1].split(";").map(::cx)
                if (got.size != cells.size || got.zip(cells).any { (a, b) -> !near(a, b) }) return "$got from $v"
                // What the display shows, typed again, is still the same thing.
                val again = Letters.complex(complex) { Parser(Tokens.read(Show.row(v).toString()), Env()).parse() }
                val twice = (if (again is Mat) again.cells else listOf(again)).map { it.numeric(values) }
                if (twice.zip(cells).any { (a, b) -> !near(a, b) }) return "reads back as $twice from ${Show.row(v)}"
            }
            "primitive", "path" -> {
                val path = kind == "path"
                if (path) complex = want[1].split(",").toSet()
                val f = ask("\\i{$q}{${want[0]}}").value
                val (lo, hi) = if (path) .7 to 1.9 else want[1].toDouble() to want[2].toDouble()
                val area = f.numeric(values + (want[0] to Cx(hi))) - f.numeric(values + (want[0] to Cx(lo)))
                if (!near(area, if (path) cx(want[2]) else Cx(want[3].toDouble()))) return "$area from $f"
            }
            "refused" -> { complex = want[0].split(",").toSet() - ""; return try { "${ask(q).value}" } catch (e: MathError) { null } }
            "plane" -> {
                complex = setOf("z")
                val r = ask(q)
                val got = r.lines.flatMap { l -> (-9..9).map { k -> shown(l, k)[0] } }.filter { it.mod < 7 }.fold(listOf<Cx>()) { a, z -> if (a.any { near(it, z, 1e-6) }) a else a + z }
                if (!sameSet(got.map(::listOf), want.map { listOf(cx(it)) }, 1e-7)) return "$got from ${r.lines.map { it.exact }} ${r.note}"
            }
            "noplane" -> { complex = setOf("z"); ask(q).let { if (it.lines.isNotEmpty() || it.note?.startsWith("NO ") != true) return "${it.lines.map { l -> l.exact }} ${it.note}" } }
            "eig" -> {
                val r = ask(q)
                val m = (Parser(Tokens.read(q.removePrefix("eig(").removeSuffix(")")), Env()).parse() as Mat)
                // Each line: λ₁,₂ = value, then its vectors.
                val got = r.lines.map { l ->
                    val parts = l.exact.toString().split(",  ", ", ").joinToString(",").let(::pieces)
                    val value = Parser(Tokens.read(parts[0]), Env()).parse().numeric(values)
                    val vectors = parts.drop(1).map { p -> (Parser(Tokens.read(p), Env()).parse() as Mat).cells.map { it.numeric(values) } }
                    for (v in vectors) {
                        if (v.all { it.mod < 1e-9 }) return "a zero vector"
                        for (i in 0 until m.rows) {
                            val left = (0 until m.rows).fold(Cx.ZERO) { a, k -> a + m[i, k].numeric(values) * v[k] }
                            if (!near(left, value * v[i], 1e-6)) return "A v ≠ λ v for $value, $v"
                        }
                    }
                    if (rankOf(vectors) != vectors.size) return "vectors repeat for $value"
                    Triple(value, l.exact.toString().substringAfter("λ_{").substringBefore("}").count { it == ',' } + 1, vectors.size)
                }
                val ok = got.size == want.size && want.all { w -> w.split(";").let { (z, alg, geo) -> got.any { near(it.first, cx(z), 1e-7) && it.second == alg.toInt() && it.third == geo.toInt() } } }
                if (!ok) return "$got from ${r.lines.map { it.exact }}"
            }
            "limit", "limitletters", "nolimit", "divergent" -> ask(q).let { r ->
                val said = r.exact.toString()
                when {
                    kind == "nolimit" -> if (r.note?.startsWith("NO LIMIT") != true) return "$said ${r.decimal} ${r.note}"
                    kind == "divergent" -> if (if (want[0].isEmpty()) r.note != "DIVERGES" else said != (if (want[0] == "+") "+∞" else "−∞")) return "$said ${r.decimal} ${r.note}"
                    want[0].endsWith("inf") -> if (said != (if (want[0][0] == '+') "+∞" else "−∞")) return "$said ${r.decimal} ${r.note}"
                    !r.usable || !near(r.value.numeric(values), cx(want[0])) -> return "$said ${r.decimal} ${r.note}"
                }
            }
            "upto" -> ask(q).let { r ->
                listOf(6.0, 9.0).zip(want).forEach { (n, w) -> r.value.numeric(values + ("n" to Cx(n))).let { if (!near(it, cx(w))) return "at $n: $it from ${r.exact}" } }
                if (r.exact.toString().length > 90) return "too long: ${r.exact}"
                Parser(Tokens.read(Show.row(r.value).toString()), Env()).parse().numeric(values + ("n" to Cx(6.0))).let { if (!near(it, cx(want[0]))) return "reads back as $it from ${r.exact}" }
            }
            "endless", "power" -> ask(q).let { r ->
                if (!r.usable || !near(r.value.numeric(mapOf("x" to Cx(.3))), Cx(want[0].toDouble()), 1e-11)) return "${r.exact} ${r.decimal} ${r.note}"
            }
            "taylor" -> ask(q).value.let { v ->
                listOf(.2, .7).zip(want).forEach { (d, w) -> v.numeric(at(want[2].toDouble() + d)).let { if (!near(it, Cx(w.toDouble()))) return "$it from $v" } }
            }
            "poles" -> ask(q).let { r ->
                val got = r.lines.map { l ->
                    val text = l.exact.toString()
                    val name = l.exact.items[0].toString()
                    val order = if ("order" in name) name.substringAfter("order ").trim().toInt() else if ("double" in name) 2 else if ("triple" in name) 3 else 1
                    Triple(if ("zero" in name) "zero" else "pole", order, shown(l))
                }
                val ok = got.size == want.size && want.all { w -> w.split(";").let { p -> got.any { g -> g.first == p[0] && near(g.third[0], cx(p[1]), 1e-6) && g.second == p[2].toInt() && (p.size < 4 || near(g.third[1], cx(p[3]), 1e-6)) } } }
                if (!ok) return "${r.lines.map { it.exact }}"
            }
            "inequality" -> ask(q).let { r ->
                val always = r.note?.startsWith("TRUE") == true
                val pieces = r.lines.map { l -> if (r.note?.contains("WHOLE") == true) (-6..6).map { k -> conditions(l.exact, k) } else listOf(conditions(l.exact, 0)) }.flatten()
                val got = GRID.map { (x, round) -> always || (if (pieces.size == 0) false else if (r.lines.any { "≠" in it.exact.toString() }) pieces.all { it(x, round) } else pieces.any { it(x, round) }) }
                val bad = got.indices.filter { got[it] != (want[0][it] == '1') }
                if (bad.isNotEmpty()) return "wrong at ${bad.take(5).map { GRID[it].first }}: ${r.lines.map { it.exact }} ${r.note}"
            }
            else -> error(kind)
        }
        return null
    }

    /** The points known_analysis.py tried: a grid no answer falls on, then round numbers and quarters of π. */
    private val GRID: List<Pair<Double, Boolean>> = (0 until 204).map { -9.871 + it * .097 to false } + (-10..10).map { it.toDouble() to true } + (-9..9 step 2).map { it / 2.0 to true } + (-8..8).map { it * PI / 4 to true }

    /** "1<x≤3" as a test; close to an end it is the sign that decides. */
    private fun conditions(row: Row, k: Int): (Double, Boolean) -> Boolean {
        val parts = mutableListOf(Row()); val ops = mutableListOf<String>()
        val signs = setOf("<", ">", "≤", "≥", "=", "≠", "≈", ",")
        row.items.forEach { i -> if (i is Glyph && i.t in signs) { ops += i.t; parts += Row() } else if (i is Glyph && i.t == "k") Tokens.read("($k)").items.toList().forEach { parts.last().add(it) } else parts.last().add(filled(i, k)) }
        val sides: List<Double?> = parts.map { p -> if (p.toString() == "x") null else Parser(p, Env()).parse().numeric().re }
        return { x, _ ->
            ops.indices.all { i ->
                if (ops[i] == ",") return@all true
                val d = (sides[i] ?: x) - (sides[i + 1] ?: x)
                val same = Math.abs(d) < 1e-7
                when (ops[i]) { "<" -> !same && d < 0; ">" -> !same && d > 0; "≤" -> same || d < 0; "≥" -> same || d > 0; "≠" -> !same; else -> same }
            }
        }
    }
    private fun filled(i: dev.claudio.solve.edit.Item, k: Int): dev.claudio.solve.edit.Item = if (i !is Box) i.copy() else Box(i.kind, i.slots.map { s ->
        Row().also { r -> s.items.forEach { if (it is Glyph && it.t == "k") Tokens.read("($k)").items.toList().forEach { r.add(it) } else r.add(filled(it, k)) } } }, i.cols)

    /** "λ_{1}=2,v_{1}=…,v_{2}=…" cut at the commas outside brackets, without the names. */
    private fun pieces(t: String): List<String> {
        val out = mutableListOf(StringBuilder()); var depth = 0
        for (c in t) {
            if (c == '{') depth++; if (c == '}') depth--
            if (c == ',' && depth == 0) out += StringBuilder() else out.last().append(c)
        }
        return out.map { p -> p.toString().let { it.substring(it.indexOfFirst { c -> c == '=' || c == '≈' } + 1) } }
    }

    private fun rankOf(vs: List<List<Cx>>): Int {
        val m = vs.map { it.toMutableList() }.toMutableList(); var r = 0
        for (c in m[0].indices) {
            val p = (r until m.size).maxByOrNull { m[it][c].mod } ?: break
            if (m[p][c].mod < 1e-9) continue
            m[r] = m[p].also { m[p] = m[r] }
            for (i in r + 1 until m.size) { val f = m[i][c] / m[r][c]; for (j in c until m[0].size) m[i][j] = m[i][j] - f * m[r][j] }
            r++
        }
        return r
    }

    /** The questions about x, asked about letters the engine might be tempted to use itself. */
    @Test fun anyLetterWorks() {
        val kinds = setOf("derivative", "integral", "area", "diverges", "roots", "reals", "none", "always", "turn")
        val all = javaClass.getResource("/known.tsv")!!.readText().lines().filter { it.isNotBlank() }.map { it.split("\t") }.filter { it[0] in kinds && "y" !in it[1] }
        for (l in listOf("u", "t", "k", "v", "θ")) all.forEach { f ->
            letter = l
            val said = try { check(f[0], f[1], f.drop(2)) } catch (e: MathError) { e.message } catch (e: RuntimeException) { "$e ${e.stackTrace.take(2)}" }
            if (said != null) wrong += "$l: ${f[0]} ${f[1]}  want ${f.drop(2)}  →  $said"
        }
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun knownAnswers() = compare("/known.tsv")

    /** Limits, sums, products, series, residues, poles and inequalities: see tools/known_analysis.py. */
    @Test fun knownAnalysis() = compare("/known_analysis.tsv")

    /** What the tables say about sums, series and limits, the calculator must find on its own. */
    @Test fun theTablesAgree() {
        var right = 0
        val quiet = mutableListOf<String>()
        dev.claudio.solve.tools.Formulas.chapters.forEach { c -> c.sections.forEach { s -> s.formulas.forEach formula@{ f ->
            val left = f.row.items.firstOrNull() as? Box ?: return@formula
            if (left.kind !in setOf(dev.claudio.solve.edit.BoxKind.SUM, dev.claudio.solve.edit.BoxKind.PRODUCT, dev.claudio.solve.edit.BoxKind.LIMIT) || (f.row.items.getOrNull(1) as? Glyph)?.t != "=") return@formula
            val want = Row().also { r -> f.row.items.drop(2).forEach { r.add(it.copy()) } }
            val v = values + mapOf("x" to Cx(.3), "n" to Cx(5.0), "r" to Cx(.4), "a" to Cx(1.7))
            val said = try { ask(left.toString()).let { r -> if (!r.usable) "${r.exact} ${r.note}" else r.value.numeric(v).let { g -> val w = Parser(want, Env()).parse().numeric(v); if (near(g, w)) null else "$g not $w" } } } catch (e: MathError) { "!" + e.message }
            if (said == null) right++ else if (said.startsWith("!")) quiet += "${f.math}  $said" else wrong += "${f.math}  →  $said"
        } } }
        println("TABLES $right right, not found:\n" + quiet.joinToString("\n"))
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    private fun compare(file: String) {
        val count = HashMap<String, Int>()
        var slowest = 0L to ""
        javaClass.getResource(file)!!.readText().lines().filter { it.isNotBlank() }.forEach { l ->
            val f = l.split("\t")
            complex = emptySet()
            val start = System.nanoTime()
            val said = try { check(f[0], f[1], f.drop(2)) } catch (e: MathError) { e.message } catch (e: RuntimeException) { "$e ${e.stackTrace.take(2)}" }
            count.merge(f[0], 1, Int::plus)
            ((System.nanoTime() - start) / 1_000_000).let { if (it > slowest.first) slowest = it to f[1] }
            if (said != null) wrong += "${f[0]} ${f[1]}  want ${f.drop(2)}  →  $said"
        }
        println("KNOWN $count, slowest $slowest ms")
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }
}
