package dev.claudio.solve.edit

import dev.claudio.solve.cas.Root
import dev.claudio.solve.cas.Step
import dev.claudio.solve.cas.expand
import dev.claudio.solve.cas.factored
import dev.claudio.solve.cas.isZero
import dev.claudio.solve.cas.nodes
import dev.claudio.solve.cas.s
import dev.claudio.solve.cas.score
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.solveEquation
import dev.claudio.solve.cas.solveSystem
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.cas.toExponential
import dev.claudio.solve.cas.toTrig
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Unfinished
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.times

/** One solution of an equation, "x = ...", with its decimals when they say something more. */
class Line(val exact: Row, val decimal: String)

/**
 * What "=" found. [exact] is there only when it says more than the decimals do; [decimal] is empty when
 * the result has letters in it or is a matrix ([plain] then holds the matrix in decimals).
 * [lines] replaces them both for equations. [forms] are other ways to write the same thing.
 */
class Result(
    val value: Expr,
    val exact: Row?,
    val decimal: String,
    val rounded: Boolean,
    val plain: Row? = null,
    val lines: List<Line> = emptyList(),
    val note: String? = null,
    val variable: String? = null,
    val choices: List<String> = emptyList(),
    val steps: List<Step> = emptyList(),
    val forms: List<Pair<String, Row>> = emptyList(),
)

object Solver {
    private const val MAX_SYMBOLS = 34
    private const val MAX_SYMBOLIC = 400

    /** Throws [MathError] with a message for the display. [solveFor] picks the unknown among several letters. */
    fun run(row: Row, env: Env, solveFor: String? = null): Result = try {
        val system = row.items.singleOrNull() as? Box
        val cuts = row.items.indices.filter { (row.items[it] as? Glyph)?.t == Tokens.EQUALS }
        when {
            system?.kind == BoxKind.SYSTEM -> system(system, env)
            cuts.size == 1 -> equation(part(row, 0, cuts[0]), part(row, cuts[0] + 1, row.items.size), env, solveFor)
            cuts.size > 1 -> throw MathError("ONE = AT A TIME")
            else -> value(row, env)
        }
    } catch (_: StackOverflowError) {
        throw MathError("TOO COMPLEX")
    } catch (_: ArithmeticException) {
        throw MathError("TOO LARGE")
    }

    private fun part(row: Row, from: Int, to: Int) = Row().also { r -> row.items.subList(from, to).forEach { r.add(it.copy()) } }

    private fun value(row: Row, env: Env): Result {
        val text = row.toString()
        val raw = Parser(row, env).parse()
        val v = if (raw.isConst() && env.trace.steps.isEmpty()) raw else simplify(raw)
        val decimals = env.approximate || "." in text || Tokens.EE in text.replace(Tokens.ANS, "")
        val r = show(v, decimals)
        val openEnded = row.items.any { it is Box && it.kind == BoxKind.INTEGRAL }
        var exact = r.exact
        var forms = forms(v, text)
        if (!v.isConst() && exact.toString() == text && forms.isNotEmpty()) {
            // Nothing to simplify: show the other way to write it instead of echoing the question.
            exact = forms[0].second
            forms = forms.drop(1)
        }
        if (openEnded) {
            if (exact == null) exact = Show.row(v)
            exact.add(Glyph("+")); exact.add(Glyph("C"))
        }
        if (env.approximate) exact = null
        return Result(v, exact, r.decimal, r.rounded, r.plain, steps = env.trace.steps, forms = forms)
    }

    private fun equation(left: Row, right: Row, env: Env, solveFor: String?): Result {
        val a = Parser(left, env).parse()
        val b = Parser(right, env).parse()
        val names = (a.symbols() + b.symbols()).distinct().sortedBy { Tokens.variables.indexOf(it) }
        if (names.isEmpty()) {
            val same = if (a is Mat || b is Mat) a == b else isZero(a - b)
            return Result(a, null, "", false, note = if (same) "TRUE" else "FALSE", steps = env.trace.steps)
        }
        val x = solveFor?.takeIf { it in names } ?: names[0]
        val found = solveEquation(a, b, x, env.trace)
        return Result(
            found.roots.firstOrNull()?.value ?: Num.ZERO, null, "", false,
            lines = found.roots.map { line(listOf(x), listOf(it)) }, note = found.note, variable = x,
            choices = if (names.size > 1) names else emptyList(), steps = env.trace.steps,
        )
    }

    private fun system(box: Box, env: Env): Result {
        val fs = box.slots.map { r ->
            val cut = r.items.indices.filter { (r.items[it] as? Glyph)?.t == Tokens.EQUALS }
            if (r.isEmpty) throw Unfinished()
            if (cut.size != 1) throw MathError("EVERY ROW NEEDS ONE =")
            val a = Parser(part(r, 0, cut[0]), env).parse()
            val b = Parser(part(r, cut[0] + 1, r.items.size), env).parse()
            if (a is Mat || b is Mat) throw MathError("NEEDS NUMBERS, NOT VECTORS")
            a - b
        }
        val found = solveSystem(fs, env.trace)
        val one = found.sets.size == 1
        val lines = if (one) found.unknowns.zip(found.sets[0]).map { (n, r) -> line(listOf(n), listOf(r)) }
        else found.sets.map { line(found.unknowns, it) }
        val first = found.sets.firstOrNull()?.map { it.value }
        return Result(first?.let { if (it.size == 1) it[0] else Mat.vector(it) } ?: Num.ZERO, null, "", false, lines = lines, note = found.note, steps = env.trace.steps)
    }

    private fun line(names: List<String>, roots: List<Root>): Line {
        val exact = names.zip(roots).joinToString(",  ") { (n, r) ->
            if (r.approx) "$n≈${decimal(r.value)}" else "$n=${s(r.value)}"
        }
        val more = roots.any { !it.approx && it.value.isConst() && show(it.value).let { r -> r.exact != null } }
        val decimals = if (more && roots.all { it.value.isConst() }) names.zip(roots).joinToString(", ") { (_, r) -> decimal(r.value) } else ""
        return Line(Tokens.read(exact), decimals)
    }

    /** Shorter than the main display: solutions share their line with the exact form. */
    private fun decimal(e: Expr): String = e.numeric().let { z ->
        fun cut(x: Double) = if (x == 0.0) 0.0 else java.math.BigDecimal(x).round(java.math.MathContext(9)).toDouble()
        Digits.of(Cx(cut(z.re), cut(z.im)))
    }

    fun show(v: Expr, decimalsTyped: Boolean = false): Result {
        if (v is Mat || !v.isConst()) {
            val r = Show.row(v)
            if (size(r) > MAX_SYMBOLIC) throw MathError("TOO LONG TO SHOW")
            val plain = (v as? Mat)?.takeIf { m -> m.isConst() && m.cells.any { show(it).exact != null } }
                ?.let { m -> Tokens.read("\\m${m.rows}x${m.cols}" + m.cells.joinToString("") { "{${decimal(it)}}" }) }
            return Result(v, r, "", false, plain)
        }
        if (v is Num && v.isReal) {
            val (text, whole) = Digits.of(v.re)
            val digits = v.re.n.abs().toString().length + v.re.d.toString().length
            val useful = if (v.re.isInt) !whole && digits <= 33 else !decimalsTyped && digits <= 14
            return Result(v, if (useful) Show.row(v) else null, text, !whole)
        }
        if (v is Num) {
            val (a, ea) = Digits.of(v.re)
            val (b, eb) = Digits.of(v.im.abs())
            val im = (if (v.im.sign < 0) "−" else if (v.re.isZero) "" else "+") + (if (b == "1") "" else b) + "i"
            val text = (if (v.re.isZero) "" else a) + im
            val simple = listOf(v.re, v.im).all { it.isInt }
            val r = Show.row(v)
            return Result(v, if (simple || decimalsTyped || size(r) > MAX_SYMBOLS) null else r, text, !(ea && eb))
        }
        val z: Cx = v.numeric()
        val r = Show.row(v)
        return Result(v, if (size(r) <= MAX_SYMBOLS) r else null, Digits.of(z), true)
    }

    // ---- other ways to write it ----

    private fun forms(v: Expr, typed: String): List<Pair<String, Row>> {
        val out = LinkedHashMap<String, Pair<String, Row>>()
        val main = Show.row(v).toString()
        fun offer(name: String, make: () -> Row?) {
            val r = runCatching(make).getOrNull() ?: return
            val text = r.toString()
            if (text != main && text != typed && text !in out && size(r) <= MAX_SYMBOLIC) out[text] = name to r
        }
        if (v is Mat) return emptyList()
        if (v.isConst()) {
            if (v is Num && v.isReal || v.isRealExpr()) return emptyList()
            offer("rectangular") { Show.row(expand(toTrig(v))) }
            offer("exponential") {
                val r = fn(F.ABS, v)
                val a = fn(F.ARG, v)
                if (score(r) + score(a) > 40) null
                else Tokens.read((if (r is Num && r.isOne) "" else s(r)) + "e^{" + s(Num.I * a) + "}")
            }
            val z = v.numeric()
            offer("polar") { Tokens.read("${Digits.of(z.mod)}∠${Digits.of(Math.toDegrees(z.arg))}°") }
            return out.values.toList()
        }
        if (v.nodes().any { it is Pow && it.base == E && !it.exp.isRealExpr() }) offer("euler") { Show.row(expand(toTrig(v))) }
        offer("factored") { factored(v)?.let(Show::row) }
        offer("expanded") { Show.row(expand(v)) }
        if (v.nodes().any { it is Num && !it.isReal }) offer("exponential") { Show.row(expand(toExponential(v))) }
        return out.values.toList()
    }

    private fun size(r: Row): Int = r.items.sumOf { i -> if (i is Box) 1 + i.slots.sumOf(::size) else 1 }
}
