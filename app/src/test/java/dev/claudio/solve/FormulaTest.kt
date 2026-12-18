package dev.claudio.solve

import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Item
import dev.claudio.solve.edit.Row
import dev.claudio.solve.math.Cx
import dev.claudio.solve.tools.Formulas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sinh
import kotlin.random.Random

/**
 * Works out both sides of every formula in the tables with plain floating point: derivatives as difference
 * quotients, integrals and sums by adding up. Nothing here uses the app's own engine.
 */
class FormulaTest {
    private class Cannot(message: String) : Exception(message)

    private inner class Numbers(val v: MutableMap<String, Cx>, val sign: Int, val start: Double) {
        fun with(name: String, x: Cx, f: () -> Cx): Cx { val old = v[name]; v[name] = x; try { return f() } finally { if (old == null) v.remove(name) else v[name] = old } }
        fun real(name: String, x: Double, f: () -> Cx) = with(name, Cx(x), f)

        /** Two arbitrary functions, for the rules that speak of f and g. */
        fun f(x: Cx) = Cx(1.5) + Cx(.3) * x * x
        fun g(x: Cx) = Cx(.8 + kotlin.math.sin(x.re) / 2)
        fun named(n: String, x: Cx) = if (n == "f") f(x) else g(x)
        fun slope(h: (Double) -> Cx, x: Double): Cx { val d = 2e-4; return (Cx(8.0) * (h(x + d) - h(x - d)) - (h(x + 2 * d) - h(x - 2 * d))) / Cx(12 * d) }

        fun sum(from: Double, to: Double, n: Int, h: (Double) -> Cx): Cx {
            var s = Cx(0.0); val w = (to - from) / n
            for (i in 0 until n) { // three-point Gauss on every slice
                val c = from + (i + .5) * w; val r = w / 2 * 0.7745966692414834
                s += (h(c - r) + h(c + r)) * Cx(5 * w / 18) + h(c) * Cx(8 * w / 18)
            }
            return s
        }
        fun area(a: Double, b: Double, h: (Double) -> Cx): Cx = when {
            // A wave that dies out slowly: halfway between two of its zeros is very close to the limit.
            b.isInfinite() && h(1000.0).re * h(1003.0).re < -1e-12 -> { val n = 4000; val s = sum(a, n * PI, n * 3, h); s + sum(n * PI, (n + 1) * PI, 3, h) * Cx(.5) }
            a.isInfinite() && b.isInfinite() -> sum(-3.6, 3.6, 400) { t -> val u = PI / 2 * sinh(t); h(sinh(u)) * Cx(kotlin.math.cosh(u) * PI / 2 * kotlin.math.cosh(t)) }
            b.isInfinite() -> sum(-3.8, 3.8, 400) { t -> val u = Math.exp(PI / 2 * sinh(t)); h(a + u) * Cx(u * PI / 2 * kotlin.math.cosh(t)) }
            else -> sum(a, b, 60, h)
        }

        fun name(r: Row) = r.items.joinToString("") { (it as Glyph).t }

        fun row(r: Row, from: Int = 0, to: Int = r.items.size): Cx {
            var i = from
            fun at(k: Int = i): Item? = if (k < to) r.items[k] else null
            fun t(k: Int = i) = (at(k) as? Glyph)?.t
            lateinit var sum: () -> Cx
            fun power(x: Cx): Cx { val b = at() as? Box; return if (b?.kind == BoxKind.SUP) { i++; val e = row(b.slots[0]); if (e.im == 0.0 && e.re == Math.rint(e.re) && abs(e.re) < 40) whole(x, e.re.toInt()) else x.pow(e) } else x }
            fun post(x: Cx): Cx { var y = power(x); while (t() == "!") { i++; y = Cx((1..y.re.toInt()).fold(1.0) { a, k -> a * k }) }; return y }
            fun inside(): Cx { if (t() != "(") throw Cannot("needs ("); i++; val x = sum(); if (t() != ")") throw Cannot("needs )"); i++; return x }
            fun atom(): Cx {
                val it = at() ?: throw Cannot("ends early"); i++
                if (it is Box && it.kind == BoxKind.LOG) { val b = row(it.slots[0]); return post(FUNCTIONS.getValue("ln")(inside()) / FUNCTIONS.getValue("ln")(b)) }
                if (it is Box) return post(box(it))
                val g = (it as Glyph).t
                if (g == "(") { i--; return post(inside()) }
                if (g[0].isDigit()) { var n = g; while (t()?.get(0)?.isDigit() == true) n += t().also { i++ }; return post(Cx(n.toDouble())) }
                val h = FUNCTIONS[g]
                if (h != null) { val up = (at() as? Box)?.takeIf { b -> b.kind == BoxKind.SUP }?.also { i++ }
                    val x = h((at() as? Box)?.takeIf { b -> b.kind == BoxKind.ABS }?.let { b -> i++; box(b) } ?: inside())
                    return if (up == null) post(x) else x.pow(row(up.slots[0])) }
                if (g == "f" || g == "g") {
                    val prime = t() == "′"; if (prime) i++
                    val x = if (t() == "(") inside() else v["x"]!!
                    return post(if (prime) slope({ named(g, Cx(it)) }, x.re) else named(g, x))
                }
                val sub = (at() as? Box)?.takeIf { b -> b.kind == BoxKind.SUB }?.also { i++ }
                val key = if (sub == null) g else g + "_" + name(sub.slots[0])
                return post(v[key] ?: throw Cannot("unknown $key"))
            }
            fun ends() = i >= to || t() in setOf("+", "−", "±", "∓", ")", "=")
            fun term(): Cx { var x = atom(); while (!ends()) x *= atom(); return x }
            sum = {
                fun op(): Int? = when (t()) { "+" -> 1; "−" -> -1; "±" -> sign; "∓" -> -sign; else -> null }
                val lead = op()?.also { i++ } ?: 1
                var x = term() * Cx(lead.toDouble())
                while (true) { val s = op() ?: break; i++; if (t() == "…") { i++; continue }; x += term() * Cx(s.toDouble()) }
                x
            }
            return sum().also { if (i < to) throw Cannot("left over ${r.items[i]}") }
        }

        fun whole(x: Cx, n: Int): Cx { var y = Cx(1.0); repeat(abs(n)) { y *= x }; return if (n < 0) Cx(1.0) / y else y }

        fun box(b: Box): Cx = when (b.kind) {
            BoxKind.FRAC -> row(b.slots[0]) / row(b.slots[1])
            BoxKind.SQRT -> row(b.slots[0]).sqrt()
            BoxKind.ROOT -> row(b.slots[1]).pow(Cx(1.0) / row(b.slots[0]))
            BoxKind.ABS -> Cx(row(b.slots[0]).mod)
            BoxKind.DERIVATIVE -> name(b.slots[0]).let { n -> slope({ x -> real(n, x) { row(b.slots[1]) } }, v[n]!!.re) }
            // An antiderivative is an area from a fixed point; the constant goes away in the comparison.
            BoxKind.INTEGRAL -> name(b.slots[1]).let { n ->
                if (n == "u") area(g(Cx(start)).re, g(v["x"]!!).re) { x -> f(Cx(x)) }
                else area(start, v[n]!!.re) { x -> real(n, x) { row(b.slots[0]) } }
            }
            BoxKind.AREA -> name(b.slots[3]).let { n ->
                fun end(r: Row) = when (r.toString()) { "∞" -> Double.POSITIVE_INFINITY; "−∞" -> Double.NEGATIVE_INFINITY; else -> row(r).re }
                area(end(b.slots[0]), end(b.slots[1])) { x -> if (n == "t") f(Cx(x)) else real(n, x) { row(b.slots[2]) } }
            }
            BoxKind.SUM -> {
                val from = (b.slots[0].items[2] as Glyph).t.toInt(); val n = name(b.slots[0]).substringBefore("=")
                val endless = b.slots[1].toString() == "∞"
                val to = if (endless) 400_000 else row(b.slots[1]).re.toInt()
                var s = Cx(0.0); var last = Cx(0.0); var tiny = 0; var k = from
                while (k <= to && tiny < 4) {
                    last = real(n, k.toDouble()) { row(b.slots[2]) }
                    if (last.mod.isNaN()) break
                    s += last; if (endless && last.mod < 1e-18) tiny++ ; k++
                }
                // Halfway between two partial sums is much closer for alternating ones.
                if (endless && tiny < 4) s - last * Cx(.5) else s
            }
            BoxKind.LIMIT -> {
                val (n, to) = name(b.slots[0]).split("→")
                val x = when (to) { "∞" -> 700.0; "0" -> 1e-4; else -> throw Cannot("limit at $to") }
                // Near 0 errors go like x, so two points give the limit; at infinity just go far.
                fun at(p: Double) = real(n, p) { row(b.slots[1]) }
                if (to == "0") at(x) * Cx(2.0) - at(2 * x) else at(x * 2e4).takeIf { it.mod.isFinite() } ?: at(x)
            }
            else -> throw Cannot("a ${b.kind}")
        }
    }

    private val FUNCTIONS: Map<String, (Cx) -> Cx> = run {
        val i = Cx.I; val one = Cx(1.0); val two = Cx(2.0)
        fun exp(z: Cx) = Cx(Math.exp(z.re) * kotlin.math.cos(z.im), Math.exp(z.re) * kotlin.math.sin(z.im))
        fun ln(z: Cx) = Cx(Math.log(z.mod), z.arg)
        fun sin(z: Cx) = (exp(i * z) - exp(Cx(0.0) - i * z)) / (two * i)
        fun cos(z: Cx) = (exp(i * z) + exp(Cx(0.0) - i * z)) / two
        fun sh(z: Cx) = (exp(z) - exp(Cx(0.0) - z)) / two
        fun ch(z: Cx) = (exp(z) + exp(Cx(0.0) - z)) / two
        fun real(f: (Double) -> Double) = { z: Cx -> Cx(f(z.re)) }
        mapOf(
            "sin" to ::sin, "cos" to ::cos, "tan" to { z -> sin(z) / cos(z) }, "cot" to { z -> cos(z) / sin(z) }, "sec" to { z -> one / cos(z) }, "csc" to { z -> one / sin(z) },
            "sinh" to ::sh, "cosh" to ::ch, "tanh" to { z -> sh(z) / ch(z) }, "ln" to ::ln, "arg" to { z -> Cx(z.arg) }, "conj" to { z -> Cx(z.re, -z.im) },
            "asin" to real(Math::asin), "acos" to real(Math::acos), "atan" to real(Math::atan),
            // Found by bisection, so that the logarithms in the tables are really put to the test.
            "asinh" to real { y -> solve(y, -50.0, 50.0) { Math.sinh(it) } }, "acosh" to real { y -> if (y < 1) Double.NaN else solve(y, 0.0, 50.0) { Math.cosh(it) } },
            "atanh" to real { y -> if (abs(y) >= 1) Double.NaN else solve(y, -20.0, 20.0) { Math.tanh(it) } },
        )
    }

    private fun solve(y: Double, a: Double, b: Double, f: (Double) -> Double): Double {
        var lo = a; var hi = b
        repeat(200) { val m = (lo + hi) / 2; if (f(m) < y) lo = m else hi = m }
        return (lo + hi) / 2
    }

    private fun parts(r: Row): List<Pair<Int, Int>> {
        val cuts = listOf(-1) + r.items.indices.filter { (r.items[it] as? Glyph)?.t == "=" } + r.items.size
        return cuts.zipWithNext().map { (a, b) -> a + 1 to b }
    }

    /** Null when both sides agree everywhere they can be worked out. */
    private fun check(math: String, row: Row, triangle: Boolean): String? {
        if ("^{(k)}" in math) throw Cannot("a k-th derivative")
        val sides = parts(row)
        if (sides.size < 2) throw Cannot("no equals sign")
        val r = Random(math.hashCode())
        val open = "\\i{" in math
        val complex = "i" in row.items.joinToString("") { it.toString() }.replace("sin", "").replace("\\i", "")
        val slow = "∞" in math && "\\S" in math
        // x below 1 first, then above 2 for the formulas that only live there.
        for (base in listOf(.15, 2.1)) {
            var compared = 0
            for (round in 0 until if (slow) 3 else 6) for (sign in listOf(1, -1)) {
                fun any(a: Double, b: Double) = a + r.nextDouble() * (b - a)
                val v = HashMap<String, Cx>()
                fun put(n: String, x: Double) { v[n] = Cx(x) }
                val x = if ("…" in math) any(.01, .02) else base + any(.05, .7)
                put("x", x); put("y", any(.2, .9)); put("a", any(1.2, 1.9)); put("b", any(.3, 1.1)); put("c", any(.4, 1.4)); put("d", any(2.0, 3.0))
                put("α", any(.2, .7)); put("β", any(.1, .8)); put("n", r.nextInt(3, 6).toDouble()); put("m", 2.0); put("q", any(.2, .7)); put("k", 0.0)
                put("t", Math.tan(x / 2)); put("π", PI); put("e", Math.E); v["i"] = Cx.I
                val a = v["a"]!!.re; val b = v["b"]!!.re; val c = v["c"]!!.re
                put("φ", Math.atan2(b, a)); put("r", Math.hypot(a, b)); v["z"] = Cx(a, b)
                val root = Cx(b * b - 4 * a * c).sqrt()
                v["x_1"] = (Cx(-b) + root) / Cx(2 * a); v["x_2"] = (Cx(-b) - root) / Cx(2 * a)
                v["x_1,2"] = if (sign > 0) v["x_1"]!! else v["x_2"]!!
                if (triangle) {
                    val (al, be) = v["α"]!!.re to v["β"]!!.re; val ga = PI - al - be
                    put("γ", ga); val (p, q, s) = Triple(Math.sin(al) * 3, Math.sin(be) * 3, Math.sin(ga) * 3)
                    put("a", p); put("b", q); put("c", s); put("p", (p + q + s) / 2)
                    // From the corners, not from either formula.
                    put("S", abs(s * q * Math.sin(al)) / 2)
                }
                val start = base + .02
                fun all(): List<Cx> = Numbers(v, sign, start).let { n -> sides.map { (from, to) -> n.row(row, from, to) } }
                var got = all()
                if (open) { v["x"] = Cx(x + .09); val other = all(); got = got.zip(other) { p, q -> q - p } }
                if (got.any { !it.mod.isFinite() || !complex && "x_" !in math && abs(it.im) > 1e-9 }) continue
                compared++
                val loose = if ("sin(x)}{x}}{x}" in math) 1e-6 else if ("\\L" in math) 2e-3 else if ("…" in math) 4e-5 else if (slow) 1e-5 else 1e-7
                got.drop(1).forEach { if ((it - got[0]).mod > loose * (.01 + got[0].mod).coerceAtLeast(if ("\\L" in math || slow) 1.0 else 0.0)) return "x=$x ±=$sign: ${got.joinToString(" vs ")}" }
            }
            if (compared >= 3) return null
        }
        return "could not be compared anywhere"
    }

    @Test fun everyFormulaHolds() {
        val wrong = mutableListOf<String>(); val unchecked = mutableListOf<String>(); var right = 0
        Formulas.chapters.forEach { c -> c.sections.forEach { s -> s.formulas.forEach { f ->
            val where = "${c.name}/${s.title}: ${f.math}"
            try { check(f.math, f.row, s.title == "triangles").let { if (it == null) right++ else wrong += "$where  →  $it" } }
            catch (e: Cannot) { unchecked += "$where  (${e.message})" }
            catch (e: Exception) { wrong += "$where  →  $e" }
        } } }
        println("FORMULAS right $right, unchecked ${unchecked.size}\n" + unchecked.joinToString("\n"))
        // Vector formulas are checked by tools/known_answers.py, the rest are definitions and tests of convergence.
        assertEquals("formulas nobody works out", 33, unchecked.size)
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** The test itself must notice a mistake. */
    @Test fun aWrongFormulaIsCaught() {
        listOf("sin(2x)=2sin(x)", "\\d{x}{tan(x)}=\\f{1}{sin^{2}(x)}", "\\i{ln(x)}{x}=x ln(x)+x", "\\S{k=1}{∞}{\\f{1}{k^{2}}}=\\f{π^{2}}{8}",
            "\\L{x→0}{\\f{1-cos(x)}{x^{2}}}=1", "tan(x)=x+\\f{x^{3}}{2}+…", "cos(α±β)=cos(α)cos(β)±sin(α)sin(β)").forEach {
            assertTrue(it, check(it, dev.claudio.solve.edit.Tokens.read(it), false) != null)
        }
    }
}
