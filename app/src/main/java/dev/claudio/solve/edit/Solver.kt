package dev.claudio.solve.edit

import dev.claudio.solve.graph.Response
import dev.claudio.solve.graph.Loop
import dev.claudio.solve.cas.approximate
import dev.claudio.solve.cas.Start
import dev.claudio.solve.cas.OdeAnswer
import dev.claudio.solve.cas.Ode
import dev.claudio.solve.cas.flat
import dev.claudio.solve.cas.Harmonics
import dev.claudio.solve.math.Fn
import dev.claudio.solve.cas.decimals
import dev.claudio.solve.cas.cancel
import dev.claudio.solve.cas.Condition
import dev.claudio.solve.cas.Eigen
import dev.claudio.solve.cas.End
import dev.claudio.solve.cas.Region
import dev.claudio.solve.cas.Root
import dev.claudio.solve.cas.Spot
import dev.claudio.solve.cas.SpotKind
import dev.claudio.solve.cas.Spots
import dev.claudio.solve.cas.Step
import dev.claudio.solve.cas.expand
import dev.claudio.solve.cas.factored
import dev.claudio.solve.cas.isZero
import dev.claudio.solve.cas.nodes
import dev.claudio.solve.cas.polesAndZeros
import dev.claudio.solve.cas.s
import dev.claudio.solve.cas.score
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.solveEquation
import dev.claudio.solve.cas.solveInequalities
import dev.claudio.solve.cas.solveSystem
import dev.claudio.solve.cas.splitParts
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.cas.toExponential
import dev.claudio.solve.cas.toTrig
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.Unfinished
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.times

/** One solution of an equation, "x = ...", with its decimals when they say something more; [plain] is the whole line in decimals. */
class Line(val exact: Row, val decimal: String, val plain: Row? = null)

/**
 * What "=" found. [exact] is there only when it says more than the decimals do; [decimal] is empty when
 * the result has letters in it or is a matrix ([plain] then holds the matrix in decimals).
 * [lines] replaces them both for equations. [forms] are other ways to write the same thing.
 * [about] is a caption: what the components of a vector are measured along.
 * [variables] are the unknowns solved for, out of [choices]. [usable] is false when there is no value to go on
 * with, as for an interval or a limit that is infinite.
 */
class Result(
    val value: Expr,
    val exact: Row?,
    val decimal: String,
    val rounded: Boolean,
    val plain: Row? = null,
    val lines: List<Line> = emptyList(),
    val note: String? = null,
    val variables: List<String> = emptyList(),
    val choices: List<String> = emptyList(),
    val steps: List<Step> = emptyList(),
    val forms: List<Pair<String, Row>> = emptyList(),
    val about: String? = null,
    val usable: Boolean = true,
)

object Solver {
    private const val MAX_SYMBOLS = 34
    private const val MAX_SYMBOLIC = 400

    /** Throws [MathError] with a message for the display. [solveFor] picks the unknowns among several letters. */
    fun run(row: Row, env: Env, solveFor: List<String> = emptyList()): Result = Letters.complex(env.complex) { answer(row, env, solveFor) }

    private fun answer(row: Row, env: Env, solveFor: List<String>): Result = try {
        val system = row.items.singleOrNull() as? Box
        val cuts = row.items.indices.filter { (row.items[it] as? Glyph)?.t == Tokens.EQUALS }
        val ode = unknown(row)
        when {
            ode != null -> differential(row, env, ode)
            system?.kind == BoxKind.SYSTEM -> if (system.slots.any(::compares)) inequalities(system.slots, env, solveFor) else system(system, env, solveFor)
            compares(row) -> inequalities(listOf(row), env, solveFor)
            spansAll(row, "poles") -> poles(row, env, solveFor)
            isLoop(row) -> response(row, env)
            Tokens.transforms.any { spansAll(row, it) } -> transform(row, env)
            cuts.size == 1 -> equation(part(row, 0, cuts[0]), part(row, cuts[0] + 1, row.items.size), env, solveFor)
            cuts.size > 1 -> throw MathError("ONE = AT A TIME")
            else -> value(row, env)
        }
    } catch (_: StackOverflowError) {
        throw MathError("TOO COMPLEX")
    } catch (_: ArithmeticException) {
        throw MathError("TOO LARGE")
    }

    /** The unknown of a differential equation, y in y′ or in dy/dx, and what it depends on; null when the row holds none. */
    internal fun unknown(row: Row): Pair<String, String>? {
        val rows = (row.items.singleOrNull() as? Box)?.takeIf { it.kind == BoxKind.SYSTEM }?.slots ?: listOf(row)
        var y: String? = null; var x: String? = null
        fun look(r: Row) {
            r.items.forEachIndexed { i, it ->
                if (it is Glyph && it.t == Tokens.PRIME && y == null) y = r.items.subList(0, i).lastOrNull { (it as? Glyph)?.t != Tokens.PRIME }?.let { (it as? Glyph)?.t }?.takeIf { it in Tokens.variables }
                if (it !is Box) return@forEachIndexed
                val inner = it.slots.getOrNull(1)?.items?.singleOrNull()
                val v = (it.slots.getOrNull(0)?.items?.singleOrNull() as? Glyph)?.t
                if (it.kind == BoxKind.DERIVATIVE && inner is Glyph && inner.t in Tokens.variables && inner.t != v) { if (y == null) y = inner.t; if (y == inner.t) x = v }
                it.slots.forEach(::look)
            }
        }
        rows.filter { r -> r.items.any { (it as? Glyph)?.t == Tokens.EQUALS } }.forEach(::look)
        val f = y ?: return null
        val letters = rows.flatMap(Tokens::letters).filter { it != f }
        return f to (x ?: listOf("x", "t").firstOrNull { it in letters } ?: if (f == "y") "x" else "t")
    }

    /** What a differential equation comes to; the graph draws the same. */
    internal fun odeAnswer(row: Row, env: Env, of: Pair<String, String>): OdeAnswer {
        val (e, starts) = readOde(row, env, of)
        return Ode(of.first, of.second, starts, env.trace).solve(e.first, e.second)
    }
    internal fun starts(row: Row, env: Env, of: Pair<String, String>) = readOde(row, env, of).second

    private fun readOde(row: Row, env: Env, of: Pair<String, String>): Pair<Pair<Expr, Expr>, List<Start>> {
        val (y, x) = of
        env.unknown = y; env.along = x
        val rows = (row.items.singleOrNull() as? Box)?.takeIf { it.kind == BoxKind.SYSTEM }?.slots ?: listOf(row)
        val starts = ArrayList<Start>()
        var equation: Pair<Expr, Expr>? = null
        for (r in rows) {
            if (r.isEmpty) throw Unfinished()
            val cut = r.items.indices.filter { (r.items[it] as? Glyph)?.t == Tokens.EQUALS }.singleOrNull() ?: throw MathError("EVERY ROW NEEDS ONE =")
            // y′(0) = 1: the unknown, its primes, a point in parentheses and nothing else.
            var k = 1
            while ((r.items.getOrNull(k) as? Glyph)?.t == Tokens.PRIME) k++
            val point = if ((r.items[0] as? Glyph)?.t == y && (r.items.getOrNull(k) as? Glyph)?.t == "(" && (r.items.getOrNull(cut - 1) as? Glyph)?.t == ")" && cut > k + 1) part(r, k + 1, cut - 1) else null
            if (point != null && point.toString() != x) {
                val at = Parser(point, env).parse()
                val v = Parser(part(r, cut + 1, r.items.size), env).parse()
                if (at is Mat || v is Mat) throw MathError("NEEDS NUMBERS, NOT VECTORS")
                if ((at.symbols() + v.symbols()).any { it == x || it.startsWith(y) }) throw MathError("A CONDITION NEEDS VALUES")
                starts += Start(k - 1, at, v)
                continue
            }
            if (equation != null) throw MathError("ONE UNKNOWN FUNCTION AT A TIME")
            val a = Parser(part(r, 0, cut), env).parse(); val b = Parser(part(r, cut + 1, r.items.size), env).parse()
            if (a is Mat || b is Mat) throw MathError("NEEDS NUMBERS, NOT VECTORS")
            equation = a to b
        }
        return (equation ?: throw MathError("THE EQUATION IS MISSING")) to starts
    }

    private fun differential(row: Row, env: Env, of: Pair<String, String>): Result {
        val (y, x) = of
        val r = odeAnswer(row, env, of)
        val lines = r.track?.let { track ->
            listOf(1, 2, 5, 10).map { it + track.start }.filter { !track(it).isNaN() }.ifEmpty { listOf(.1, .2, .5).map { it + track.start }.filter { !track(it).isNaN() } }
                .map { p -> Line(Tokens.read("$y(${Digits.of(p)})≈${decimal(approximate(track(p)))}"), "") }
        } ?: r.curves.map { c ->
            // Asked with decimals, answered with decimals.
            val rough = c.approx || row.toString().let { "." in it || Tokens.EE in it }
            Line(if (c.value != null) Tokens.read("$y${if (c.approx) "≈" else "="}${s(if (rough) decimals(c.value) else c.value)}") else Tokens.read(c.implicit!!.let { (a, b) -> "${s(a)}=${s(b)}" }), "")
        }
        if (lines.sumOf { size(it.exact) } > MAX_SYMBOLIC) throw MathError("TOO LONG TO SHOW")
        val free = r.curves.flatMap { c -> c.value?.symbols() ?: c.implicit!!.let { it.first.symbols() + it.second.symbols() } }.distinct().filter { it[0] == 'C' && it !in Tokens.letters(row) }.sorted()
        val about = listOfNotNull(r.note, if (free.isEmpty() || r.note?.startsWith("ENDLESS") == true) null else "${free.joinToString(", ")}: ANY CONSTANT${if (free.size > 1) "S" else ""}").joinToString("; ").ifEmpty { null }
        val value = r.curves.firstOrNull()?.value
        return Result(value ?: env.ans, null, "", false, lines = lines, steps = env.trace.steps, about = about, usable = value != null)
    }

    internal fun part(row: Row, from: Int, to: Int) = Row().also { r -> row.items.subList(from, to).forEach { r.add(it.copy()) } }

    private fun value(row: Row, env: Env): Result {
        val text = row.toString()
        env.alone = (row.items.singleOrNull() as? Box)?.kind in setOf(BoxKind.LIMIT, BoxKind.SUM, BoxKind.PRODUCT, BoxKind.TAYLOR, BoxKind.HARMONICS)
        val raw = Parser(row, env).parse()
        env.eigen?.let { if (spansAll(row, "eig")) return eigen(it, raw, env) }
        env.limit?.let { r ->
            val x = (row.items[0] as Box).slots.let { "${it[0]}→${it[1]}" }
            fun side(e: End, mark: String) = Line(Tokens.read("$x$mark:  ${s(e)}"), "")
            when (r.end) {
                null -> return without(env, "NO LIMIT: THE TWO SIDES DIFFER", listOf(side(r.right!!, "⁺"), side(r.left!!, "⁻")))
                is End.Infinite -> return endless(env, s(r.end), r.note)
                End.Never -> return without(env, "NO LIMIT: IT KEEPS OSCILLATING")
                else -> {}
            }
        }
        env.total?.let { r ->
            if (r.value == null) return if (r.end != 0) endless(env, if (r.end > 0) "+∞" else "−∞", "DIVERGES") else without(env, r.note ?: "DIVERGES")
        }
        env.series?.let { return Result(raw, it, "", false, steps = env.trace.steps, about = env.about) }
        env.harmonics?.let { return harmonics(it, raw, env) }
        // Sums come already in the shape they are best known in.
        val v = if (raw.isConst() && env.trace.steps.isEmpty() || env.total != null) raw else simplify(raw)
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
        return Result(v, exact, r.decimal, r.rounded, r.plain, steps = env.trace.steps, forms = forms, about = env.about)
    }

    internal fun isLoop(row: Row) = spansAll(row, "bode") || spansAll(row, "nyquist")

    /** The transfer function in bode(…) or nyquist(…). */
    internal fun loop(row: Row, env: Env): Loop {
        val inside = part(row, 1, row.items.size)
        val h = Parser(inside, env).parse()
        if (h is Mat) throw MathError("NEEDS A NUMBER, NOT A VECTOR")
        return Response.loop(h, inside.toString(), (row.items[0] as Glyph).t == "nyquist")
    }

    /** Crossovers, margins and what they mean once the loop is closed. */
    private fun response(row: Row, env: Env): Result {
        val loop = loop(row, env)
        if (loop.letters.isNotEmpty()) {
            // Without values there is still the curve, with a ruler for every letter.
            return without(env, "GIVE ${loop.letters.joinToString(", ")} A VALUE ON THE GRAPH")
        }
        val r = Response(loop)
        fun d(v: Double, unit: String = "", digits: Int = 6) = Digits.of(if (kotlin.math.abs(v) < 1e-9) 0.0 else java.math.BigDecimal(v).round(java.math.MathContext(digits)).toDouble()) + unit
        val lines = ArrayList<String>()
        r.phaseMargin?.let { lines += "\"phase margin \"${d(it.margin, "°", 4)}\" at \"ω=${d(it.w, "", 4)}" } ?: lines.add(if (r.allPass) "\"|H| is 1 at every ω\"" else "\"phase margin: none, \"\\a{H}≠1")
        r.gainMargin?.let { lines += "\"gain margin \"${d(it.margin, "", 4)}\" dB at \"ω=${d(it.w, "", 4)}" } ?: lines.add("\"gain margin \"∞")
        if (loop.nyquist) {
            r.encirclements?.let { n -> lines += "\"turns around −1: \"${kotlin.math.abs(n)}" + if (n == 0) "" else if (n > 0) "\" clockwise\"" else "\" counterclockwise\"" }
            lines += "\"open poles on the right: \"${r.unstable}"
        } else if (r.atZero == 0) lines += "\"gain at ω = 0: \"${d(r.gain(0.0))}\" dB\""
        else lines += "\"${if (r.atZero < 0) "type ${-r.atZero}: −${-20 * r.atZero}" else "+${20 * r.atZero}"} dB/decade\""
        env.trace.add("along the imaginary axis", "s=i ω,  \"dB\"=20log(\\a{H(i ω)})", "")
        env.trace.add("phase margin: what is left to −180° where |H| = 1", null, *r.gainCrossings.take(4).map { "ω=${d(it.w)}:  180°+(${d(r.phase(it.w), "°")})=${d(it.margin, "°")}" }.toTypedArray())
        env.trace.add("gain margin: what is left to 0 dB where the phase is −180°", null, *r.phaseCrossings.take(4).map { "ω=${d(it.w)}:  −(${d(-it.margin)}\" dB\")=${d(it.margin)}\" dB\"" }.toTypedArray())
        r.closedRight?.let { z -> env.trace.add("Nyquist: clockwise turns around −1 are closed-loop poles on the right less open-loop ones", "N=Z-P", "N=${z - r.unstable},  P=${r.unstable},  Z=$z") }
        return Result(env.ans, null, "", false, lines = lines.map { Line(Tokens.read(it), "") }, note = r.verdict.first, steps = env.trace.steps, about = "WITH UNIT NEGATIVE FEEDBACK", usable = false)
    }

    /** A transform comes out as the tables write it: no other shape is simpler to its readers. */
    private fun transform(row: Row, env: Env): Result {
        val v = Parser(row, env).parse()
        if (v.isConst()) return show(simplify(v)).let { Result(v, it.exact, it.decimal, it.rounded, steps = env.trace.steps, about = env.about) }
        if (env.approximate) return Result(v, Show.row(decimals(v)), "", true, steps = env.trace.steps, about = env.about)
        val r = show(v)
        val main = r.exact.toString()
        val one = runCatching { cancel(v).takeIf { it.nodes().none { n -> n is Fn && n.f in setOf(F.STEP, F.DELTA) } }?.let(Show::row) }.getOrNull()
        val forms = listOfNotNull(one?.takeIf { it.toString() != main && size(it) <= MAX_SYMBOLIC }?.let { "one fraction" to it }) + forms(v, main).filter { it.first != "factored" && it.second.toString() != one.toString() }
        return Result(v, r.exact, "", false, steps = env.trace.steps, forms = forms, about = env.about)
    }

    private fun harmonics(h: Harmonics, v: Expr, env: Env): Result {
        fun line(name: String, e: Expr): Line {
            val better = !h.approx && e.isConst() && show(e).exact != null
            return Line(Tokens.read(if (h.approx) "$name≈${s(decimals(e))}" else "$name=${s(e)}"), if (better) decimal(e) else "")
        }
        val lines = arrayListOf(line("a_{0}", h.a0))
        if (h.a != null && h.b != null) { lines += line("a_{${h.n}}", h.a); lines += line("b_{${h.n}}", h.b) }
        for ((k, a, b) in h.special) {
            if (!isZero(a) || isZero(b)) lines += line("a_{$k}", a)
            if (!isZero(b)) lines += line("b_{$k}", b)
        }
        // From the slowest wave to the fastest, not in the order sums are kept in.
        val sum = Tokens.read(h.terms.joinToString("") { t -> s(if (h.approx) decimals(t) else t).let { if (it.startsWith("−")) it else "+$it" } }.removePrefix("+").ifEmpty { "0" })
        if (h.a != null && size(sum) <= MAX_SYMBOLIC / 2) lines += Line(Tokens.read("f≈$sum"), "")
        val but = if (h.a == null || h.special.isEmpty()) "" else "; ${h.n} ≠ ${h.special.joinToString(", ") { "${it.first}" }}"
        return Result(v, null, "", false, lines = lines, steps = env.trace.steps, about = "a₀/2 IS THE MEAN, ω₀ = ${flat(h.w0)}$but")
    }

    /** An answer that is only words, or a list of cases. */
    private fun without(env: Env, note: String, lines: List<Line> = emptyList()) =
        Result(env.ans, null, "", false, lines = lines, note = note, steps = env.trace.steps, usable = false)

    private fun endless(env: Env, text: String, about: String?) =
        Result(env.ans, Tokens.read(text), "", false, steps = env.trace.steps, about = about, usable = false)

    private fun compares(r: Row) = r.items.any { it is Glyph && it.t in Tokens.relations }

    /** Every row may hold a chain, 1 < x ≤ 3; all of them have to be true together. */
    private fun inequalities(rows: List<Row>, env: Env, solveFor: List<String>): Result {
        val all = rows.flatMap { r ->
            if (r.isEmpty) throw Unfinished()
            val cuts = r.items.indices.filter { i -> (r.items[i] as? Glyph)?.t.let { it in Tokens.relations || it == Tokens.EQUALS } }
            if (cuts.isEmpty()) throw MathError("EVERY ROW NEEDS ONE = OR <")
            val sides = (listOf(-1) + cuts + r.items.size).zipWithNext().map { (a, b) -> Parser(part(r, a + 1, b), env).parse() }
            cuts.mapIndexed { i, c -> Condition(sides[i], sides[i + 1], (r.items[c] as Glyph).t) }
        }
        val divisors = env.divisors.filter { it !is Mat && it.symbols().isNotEmpty() }
        val names = (all.flatMap { it.left.symbols() + it.right.symbols() } + divisors.flatMap { it.symbols() }).distinct().sortedBy { Tokens.variables.indexOf(it) }
        val x = solveFor.firstOrNull { it in names } ?: names.firstOrNull()
        val found: Region = solveInequalities(all, x ?: "x", env.trace, divisors)
        val note = if (x == null) (if (found.note == "ALWAYS TRUE") "TRUE" else "FALSE") else found.note
        return Result(env.ans, null, "", false, lines = found.pieces.map { Line(Tokens.read(it.exact), "", it.plain?.let(Tokens::read)) }, note = note,
            variables = listOfNotNull(x), choices = if (names.size > 1) names else emptyList(), steps = env.trace.steps, usable = false)
    }

    /** What poles(...) finds, the letter it is about, and all the letters. */
    internal class Plane(val z: String, val names: List<String>, val spots: Spots)
    internal fun isPoles(row: Row) = spansAll(row, "poles")
    internal fun plane(row: Row, env: Env, solveFor: List<String> = emptyList()): Plane {
        val f = Parser(part(row, 1, row.items.size), env).parse()
        val names = (f.symbols() + env.divisors.flatMap { it.symbols() }).distinct().sortedBy { Tokens.variables.indexOf(it) }
        // Typed as one fraction, its denominator is the last thing divided by.
        val inside = part(row, 1, row.items.size).items.filter { (it as? Glyph)?.t !in setOf("(", ")") }
        val bottom = env.divisors.lastOrNull()?.takeIf { (inside.singleOrNull() as? Box)?.kind == BoxKind.FRAC }
        val z = solveFor.firstOrNull { it in names } ?: names.firstOrNull { it == "s" || it == "z" } ?: names.firstOrNull() ?: throw MathError("NEEDS A FUNCTION OF s, z OR x")
        return Plane(z, names, polesAndZeros(f, z, env.trace, bottom))
    }

    private fun poles(row: Row, env: Env, solveFor: List<String>): Result {
        val plane = plane(row, env, solveFor)
        val z = plane.z
        val names = plane.names
        val found = plane.spots
        fun line(p: Spot): Line {
            val times = when (p.order) { 0, 1 -> ""; 2 -> "double "; 3 -> "triple "; else -> "" }
            val name = when (p.kind) { SpotKind.ZERO -> "${times}zero"; SpotKind.POLE -> "${times}pole"; SpotKind.ESSENTIAL -> "essential singularity"; SpotKind.BRANCH -> "branch point" } +
                if (p.order > 3) " of order ${p.order}" else ""
            fun text(plain: Boolean) = "\"$name \"$z" + (if (p.approx) "≈" else "=") + (if (p.approx || plain) decimal(p.at) else s(p.at)) +
                (p.residue?.let { ",  \"Res\"" + (if (p.approx) "≈" else "=") + (if (p.approx || plain) decimal(it) else s(it)) } ?: "")
            val more = !p.approx && listOfNotNull(p.at, p.residue).let { l -> l.all { it.isConst() } && l.any { show(it).exact != null } }
            return Line(Tokens.read(text(false)), "", if (more) Tokens.read(text(true)) else null)
        }
        return Result(env.ans, null, "", false, lines = found.list.map(::line), note = found.note, variables = listOf(z),
            choices = if (names.size > 1) names else emptyList(), steps = env.trace.steps, usable = false)
    }

    /** A function's name, its parentheses, and nothing else on the line. */
    internal fun spansAll(row: Row, name: String): Boolean {
        val ts = row.items.map { (it as? Glyph)?.t }
        if (ts.firstOrNull() != name) return false
        if (ts.getOrNull(1) != "(") return ts.size == 2
        var open = 0
        ts.forEachIndexed { i, t -> if (t == "(") open++; if (t == ")" && --open == 0) return i == ts.lastIndex }
        return true
    }

    /** λ₁ = ..., with its eigenvectors beside it; a double one is λ₁,₂. */
    private fun eigen(found: List<Eigen>, values: Expr, env: Env): Result {
        var at = 1
        fun mat(m: Mat, cell: (Expr) -> String) = "\\m${m.rows}x1" + m.cells.joinToString("") { "{${cell(it)}}" }
        val lines = found.map { e ->
            val index = (at until at + e.times).joinToString(",")
            val vectors = e.vectors.mapIndexed { i, v -> "v_{${at + i}}" to v }
            at += e.times
            val exact = "λ_{$index}" + (if (e.approx) "≈" + decimal(e.value) else "=" + s(e.value)) +
                vectors.joinToString("") { (n, v) -> ",  $n" + if (e.approx) "≈" + mat(v, ::decimal) else "=" + mat(v, ::s) }
            val constant = e.value.isConst() && e.vectors.all { it.isConst() }
            val better = !e.approx && constant && (listOf(e.value) + e.vectors.flatMap { it.cells }).any { show(it).exact != null }
            val plain = if (!better) null else Tokens.read("λ_{$index}=${decimal(e.value)}" + vectors.joinToString("") { (n, v) -> ",  $n=" + mat(v, ::decimal) })
            Line(Tokens.read(exact), if (better && show(e.value).exact != null) decimal(e.value) else "", plain)
        }
        val short = found.any { it.vectors.size < it.times }
        return Result(values, null, "", false, lines = lines, steps = env.trace.steps, about = if (short) "TOO FEW EIGENVECTORS: NOT DIAGONALIZABLE" else null)
    }

    private fun equation(left: Row, right: Row, env: Env, solveFor: List<String>): Result {
        val a = Parser(left, env).parse()
        val b = Parser(right, env).parse()
        val names = (a.symbols() + b.symbols()).distinct().sortedBy { Tokens.variables.indexOf(it) }
        if (names.isEmpty()) {
            val same = if (a is Mat || b is Mat) a == b else isZero(a - b)
            return Result(a, null, "", false, note = if (same) "TRUE" else "FALSE", steps = env.trace.steps)
        }
        val x = solveFor.firstOrNull { it in names } ?: names[0]
        val found = solveEquation(a, b, x, env.trace)
        return Result(
            found.roots.firstOrNull()?.value ?: Num.ZERO, null, "", false,
            lines = found.roots.map { line(listOf(x), listOf(it)) }, note = found.note, variables = listOf(x),
            choices = if (names.size > 1) names else emptyList(), steps = env.trace.steps,
        )
    }

    private fun system(box: Box, env: Env, solveFor: List<String>): Result {
        val fs = box.slots.map { r ->
            val cut = r.items.indices.filter { (r.items[it] as? Glyph)?.t == Tokens.EQUALS }
            if (r.isEmpty) throw Unfinished()
            if (cut.size != 1) throw MathError("EVERY ROW NEEDS ONE =")
            val a = Parser(part(r, 0, cut[0]), env).parse()
            val b = Parser(part(r, cut[0] + 1, r.items.size), env).parse()
            if (a is Mat || b is Mat) throw MathError("NEEDS NUMBERS, NOT VECTORS")
            a - b
        }
        val found = solveSystem(fs, env.trace, solveFor)
        val names = fs.flatMap { it.symbols() }.distinct().sortedBy { Tokens.variables.indexOf(it) }
        val one = found.sets.size == 1
        val lines = if (one) found.unknowns.zip(found.sets[0]).map { (n, r) -> line(listOf(n), listOf(r)) }
        else found.sets.map { line(found.unknowns, it) }
        val first = found.sets.firstOrNull()?.map { it.value }
        return Result(first?.let { if (it.size == 1) it[0] else Mat.vector(it) } ?: Num.ZERO, null, "", false, lines = lines, note = found.note,
            variables = found.unknowns, choices = if (names.size > found.unknowns.size) names else emptyList(), steps = env.trace.steps)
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
        if (v.nodes().any { it is Sym && !it.real }) offer("real and imaginary part") { splitParts(v)?.let { Show.row(expand(it)) } }
        if (v.nodes().any { it is Num && !it.isReal }) offer("exponential") { Show.row(expand(toExponential(v))) }
        return out.values.toList()
    }

    private fun size(r: Row): Int = r.items.sumOf { i -> if (i is Box) 1 + i.slots.sumOf(::size) else 1 }
}
