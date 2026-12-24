package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.OutOfTime
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times

enum class SpotKind { ZERO, POLE, ESSENTIAL, BRANCH }

/** A point that matters: [order] counts how many zeros or poles meet there. */
class Spot(val kind: SpotKind, val at: Expr, val order: Int, val residue: Expr?, val approx: Boolean)
class Spots(val list: List<Spot>, val note: String?)

/** tan and tanh as fractions, so that their poles show. */
private fun open(e: Expr, z: String): Expr {
    if (!e.has(z)) return e
    val k = e.children { open(it, z) }
    if (k is Fn && k.f == F.TAN) return fn(F.SIN, k.arg) / fn(F.COS, k.arg)
    if (k is Fn && k.f == F.TANH) return fn(F.SINH, k.arg) / fn(F.COSH, k.arg)
    return k
}

/** Everywhere [f] might stop being smooth, some of them for nothing; null when they can't all be found. */
private fun suspects(f: Expr, z: String): Pair<List<Root>, List<Root>>? {
    val poles = ArrayList<Root>()
    val branches = ArrayList<Root>()
    fun zeros(e: Expr): List<Root>? {
        if (!e.has(z)) return emptyList()
        val r = solveEquation(e, Num.ZERO, z, Trace())
        if (r.note != null && (r.note.startsWith("THE ") || r.note.startsWith("ENDLESS") || r.note.startsWith("NO SOLUTION FOUND"))) return null
        return r.roots
    }
    fun look(e: Expr): Boolean {
        for (n in e.nodes()) {
            if (!n.has(z)) continue
            when {
                n is Pow && n.exp is Num && n.exp.isReal -> {
                    if (!n.exp.re.isInt) branches += zeros(n.base) ?: return false
                    else if (n.exp.re.sign < 0) poles += zeros(n.base) ?: return false
                }
                n is Pow && n.exp.has(z) && n.base.has(z) -> branches += zeros(n.base) ?: return false
                n is Fn && (n.f == F.LN) -> branches += zeros(n.arg) ?: return false
                n is Fn && (n.f == F.ATAN) -> branches += zeros(n.arg * n.arg + Num.ONE) ?: return false
                n is Fn && (n.f == F.ASIN || n.f == F.ACOS || n.f == F.ATANH || n.f == F.ACOSH) -> branches += zeros(n.arg * n.arg - Num.ONE) ?: return false
                n is Fn && n.f == F.ASINH -> branches += zeros(n.arg * n.arg + Num.ONE) ?: return false
                n is Fn && n.f !in setOf(F.SIN, F.COS, F.SINH, F.COSH) -> return false
            }
        }
        return true
    }
    return try { if (look(f)) poles.distinctBy { it.value } to branches.distinctBy { it.value } else null } catch (e: OutOfTime) { throw e } catch (_: MathError) { null }
}

/** [bottom] is the denominator as it was typed, before anything cancelled. */
fun polesAndZeros(f0: Expr, z: String, t: Trace, bottom: Expr? = null): Spots {
    if (f0 is Mat) throw MathError("NEEDS A NUMBER, NOT A VECTOR")
    // Every zero and every pole counts, the complex ones too.
    return Letters.alsoComplex(z, true) { find(f0.at(z, Sym(z)), z, t, bottom?.at(z, Sym(z))) }
}

private fun find(f0: Expr, z: String, t: Trace, bottom: Expr?): Spots {
    if (f0.nodes().any { it is Fn && (it.f in setOf(F.ABS, F.RE, F.IM, F.ARG, F.CONJ, F.FACT)) && it.has(z) }) throw MathError("NOT A FUNCTION OF $z WITH POLES")
    val whole = cancel(open(simplify(f0), z))
    val gone = bottom?.let { cancelled(it, whole, z) }
    val f = whole.let { if (it.has(z)) it else return Spots(emptyList(), gone ?: "NO ZEROS AND NO POLES") }
    val (n, d) = together(f)
    t.add("one fraction", "f=\\f{N}{D}", "f($z)=\\f{${s(factored(n) ?: n)}}{${s(factored(d) ?: d)}}")
    val out = ArrayList<Spot>()
    val notes = LinkedHashSet<String>()
    gone?.let { notes += it }

    val P = Poly.of(n, z)
    val Q = Poly.of(d, z)
    if (P != null && Q != null) {
        fun roots(p: Poly) = p.factor().second.flatMap { (q, m) -> solveEquation(q.expr(Sym(z)), Num.ZERO, z, Trace()).roots.map { it to m } }
        val zeros = roots(P)
        val poles = roots(Q)
        t.add("zeros: where the top vanishes", null, "${s(n)}=0", zeros.joinToString(",  ") { (r, _) -> "$z${if (r.approx) "≈" else "="}${number(r)}" })
        t.add("poles: where the bottom vanishes", null, "${s(d)}=0", poles.joinToString(",  ") { (r, _) -> "$z${if (r.approx) "≈" else "="}${number(r)}" })
        zeros.forEach { (r, m) -> out += Spot(SpotKind.ZERO, r.value, m, null, r.approx) }
        val all = poles.map { it.first.value.numeric0() }
        for ((r, m) in poles) {
            val around = circle(f, z, r.value.numeric0(), all)
            val exact = if (r.approx) null else expandAround(f, z, r.value, -1).at(Num.MINUS).let(::simplify)
            if (exact != null && (exact.numeric0() - around).mod > 1e-6 * (1 + around.mod)) throw MathError("NO FORMULA FOUND")
            out += Spot(SpotKind.POLE, r.value, m, exact ?: approximate(around), r.approx)
        }
    } else {
        val (poles, branches) = suspects(f, z) ?: throw MathError("NO FORMULA FOUND")
        val zeros = if (n.has(z)) solveEquation(n, Num.ZERO, z, t).also { r -> r.note?.let { if (it.startsWith("THE ") || it.endsWith("WHOLE NUMBER")) notes += it } }.roots else emptyList()
        val roots = ArrayList<Spot>()
        for (r in poles) {
            if (branches.any { it.value == r.value }) continue
            val e = try { expandAround(f, z, r.value, -1).terms } catch (_: Essential) { null } catch (_: NotSmooth) { continue }
            if (e == null) { roots += Spot(SpotKind.ESSENTIAL, r.value, 0, runCatching { residue(f, z, r.value, Trace()) }.getOrNull(), false); continue }
            if (e.isEmpty()) continue
            val order = -((e[0].e as? Num)?.re?.intOrNull() ?: continue)
            if (r.value.symbols().any { it != z } && r.value.nodes().any { it is Sym && it.whole }) notes += "${r.value.nodes().filterIsInstance<Sym>().first { it.whole }.name} IS ANY WHOLE NUMBER"
            roots += Spot(SpotKind.POLE, r.value, order, simplify(e.firstOrNull { it.e == Num.MINUS }?.c ?: Num.ZERO), r.approx)
        }
        for (r in zeros) {
            // A zero of the top that the bottom cancels is no zero.
            val e = try { if (r.approx) null else taylor(f, z, r.value, 0).terms.firstOrNull() } catch (x: OutOfTime) { throw x } catch (_: MathError) { continue }
            if (e != null) continue
            val order = if (r.approx) 1 else (1..12).firstOrNull { taylor(f, z, r.value, it).terms.isNotEmpty() } ?: continue
            out += Spot(SpotKind.ZERO, r.value, order, null, r.approx)
        }
        out += roots
        // sin(z)/z vanishes at every πk but 0: look at each of the family.
        for (p in out) {
            val w = p.at.nodes().filterIsInstance<Sym>().firstOrNull { it.whole } ?: continue
            if (f.symbols() != listOf(z)) continue
            val not = (-4..4).filter { j ->
                val c = p.at.numeric(mapOf(w.name to Cx(j.toDouble())))
                val size = runCatching { f.numeric(mapOf(z to c + Cx(1e-5, 1.3e-5))).mod }.getOrDefault(Double.NaN)
                if (p.kind == SpotKind.ZERO) size > 1e-2 else size < 1e2
            }
            if (not.size in 1..3) { notes.clear(); notes += "${w.name} IS ANY WHOLE NUMBER BUT ${not.joinToString(", ") { "$it".replace("-", "−") }}" }
        }
        branches.forEach { out += Spot(SpotKind.BRANCH, it.value, 0, null, it.approx) }
        if (roots.isNotEmpty()) t.add("poles: where the bottom vanishes", null, roots.joinToString(",  ") { "$z=${s(it.at)}" })
    }
    if (out.any { it.kind == SpotKind.POLE }) t.add("residue at each pole", "Res=\\f{1}{(m-1)!}\\L{$z}{p}{\\f{\"d\"^{m-1}}{\"d\"$z^{m-1}}((z-p)^{m}f)}", *out.filter { it.kind == SpotKind.POLE && it.residue != null }.map { "$z=${number(Root(it.at, it.approx))},  \"order \"${it.order},  \"Res\"=${number(Root(it.residue!!, it.approx))}" }.toTypedArray())
    return Spots(out, if (out.isEmpty()) "NO ZEROS AND NO POLES" else notes.firstOrNull())
}

/** A zero on top of a pole: it doesn't show in the result, but whoever designs a controller wants to know. */
private fun cancelled(bottom: Expr, f: Expr, z: String): String? {
    val q = Poly.of(expand(bottom), z) ?: return null
    val d = Poly.of(together(f).second, z) ?: return null
    if (q.isZero || d.isZero) return null
    val (common, rest) = q.divide(d)
    if (!rest.isZero) return null
    if (common.degree < 1) return null
    val at = solveEquation(common.expr(Sym(z)), Num.ZERO, z, Trace()).roots
    return at.joinToString(", ") { "$z = ${if (it.approx) shortDigits(it.value) else flat(it.value)}" } + ": A ZERO AND A POLE CANCEL OUT"
}

private fun number(r: Root) = if (r.approx) shortDigits(r.value) else s(r.value)

/** The integral around a small circle over 2πi: the residue as a number, whatever the formula says. */
private fun circle(f: Expr, z: String, p: Cx, others: List<Cx>): Cx {
    val gap = others.map { (it - p).mod }.filter { it > 1e-7 }.minOrNull() ?: 1.0
    val r = minOf(gap * .5, 1.0)
    val n = 256
    var sum = Cx.ZERO
    for (i in 0 until n) { val e = Cx(0.0, 2 * Math.PI * (i + .5) / n).exp() * Cx(r); sum += f.numeric(mapOf(z to p + e)) * e }
    return sum / Cx(n.toDouble())
}

fun residue(f0: Expr, z: String, p: Expr, t: Trace): Expr = Letters.alsoComplex(z, true) {
    val f = simplify(open(f0.at(z, Sym(z)), z))
    if (p.has(z)) throw MathError("THE POINT CAN'T DEPEND ON $z")
    val w = "($z-${s(p).let { if (it.startsWith("−") || '+' in it || '−' in it) "($it)" else it }})".let { if (isZero(p)) z else it }
    try {
        val e = expandAround(f, z, p, -1)
        if (e.terms.any { (it.e as? Num)?.re?.isInt != true }) throw NotSmooth()
        val r = simplify(e.at(Num.MINUS))
        if (e.terms.isEmpty()) { t.add("no pole here: nothing to go around", null, "\\R{$z}{${s(p)}}{${s(f)}}=0"); return@alsoComplex Num.ZERO }
        val m = -(e.terms[0].e as Num).re.intOrNull()!!
        val formula = if (m == 1) "\\R{z}{p}{f}=\\L{z}{p}{(z-p)f}" else "\\R{z}{p}{f}=\\f{1}{(m-1)!}\\L{z}{p}{\\f{\"d\"^{m-1}}{\"d\"z^{m-1}}((z-p)^{m}f)}"
        t.add(if (m == 1) "a simple pole" else "a pole of order $m", formula,
            "${s(f)}=" + e.terms.joinToString("+") { q -> "\\f{${s(simplify(q.c))}}{$w${if (q.e == Num.MINUS) "" else "^{${s(simplify(Num.ZERO - q.e))}}"}}" } + "+…", "\\R{$z}{${s(p)}}{${s(f)}}=${s(r)}")
        r
    } catch (_: Essential) {
        // Seen from far away the only singularity is this one: expand in 1/(z−p) instead.
        val (poles, branches) = suspects(f, z) ?: throw MathError("NO FORMULA FOUND")
        if (branches.isNotEmpty() || poles.any { !isZero(it.value - p) }) throw MathError("NO FORMULA FOUND")
        val u = Sym("·u")
        val r = simplify(expandAround(f.at(z, p + pow(u, Num.MINUS)), u.name, Num.ZERO, 1).at(Num.ONE))
        t.add("essential singularity: the coefficient of 1/(z−p) in the series", "e^{\\f{1}{z}}=1+\\f{1}{z}+\\f{1}{2z^{2}}+…", "\\R{$z}{${s(p)}}{${s(f)}}=${s(r)}")
        r
    } catch (_: NotSmooth) { throw MathError("A BRANCH POINT HAS NO RESIDUE") }
}

internal fun shortDigits(e: Expr): String {
    fun cut(x: Double) = if (x == 0.0) 0.0 else java.math.BigDecimal(x).round(java.math.MathContext(9)).toDouble()
    return e.numeric0().let { dev.claudio.solve.math.Digits.of(Cx(cut(it.re), cut(it.im))) }
}

/** A Taylor series ready to be shown: (value, text, caption). */
internal class Series1(private val f: Expr, private val x: String, private val a: Expr, private val n: Int) {
    fun run(t: Trace): Triple<Expr, String, String?> {
        if (a.has(x)) throw MathError("THE POINT CAN'T DEPEND ON $x")
        val g = simplify(f)
        val e = try { taylor(g, x, a, n) } catch (_: Essential) { throw MathError("ESSENTIAL SINGULARITY: NO TAYLOR SERIES") }
        val base = Sym(x) - a
        val parts = e.terms.map { (k, c) -> c * pow(base, Num.of(k.toLong())) }
        val text = parts.joinToString("") { s(it).let { p -> if (p.startsWith("−")) p else "+$p" } }.removePrefix("+").ifEmpty { "0" } + if (e.exact) "" else "+…"
        val pole = -e.lowest
        if (pole > 0) t.add("a pole of order $pole: the series starts from a negative power", "f(x)=\\f{c_{-m}}{(x-a)^{m}}+…+c_{0}+c_{1}(x-a)+…", "")
        else {
            t.add("Taylor's formula", "f(x)=\\S{k}{0}{∞}{\\f{f^{(k)}(a)}{k!}(x-a)^{k}}", *(0..minOf(n, 5)).map { k ->
                val c = e.terms.firstOrNull { it.first == k }?.second ?: Num.ZERO
                "f${"'".repeat(k).let { if (k > 3) "^{($k)}" else it }}(${s(a)})=${s(simplify(c * Num((2..k).fold(Rat.ONE) { p, i -> p * Rat.of(i.toLong()) })))}"
            }.toTypedArray())
            known(g)?.let { t.add("known series", it, "") }
        }
        t.add("put together", null, "${s(g)}=$text")
        val range = if (e.exact) null else radius(g)
        return Triple(sum(parts), text, listOfNotNull(if (pole > 0) "LAURENT SERIES: $x = ${flat(a)} IS A POLE" + (if (pole > 1) " OF ORDER $pole" else "") else null, range).firstOrNull())
    }

    private fun known(g: Expr): String? {
        val X = Sym(x)
        return when (g) {
            pow(E, X) -> "e^{x}=\\S{k}{0}{∞}{\\f{x^{k}}{k!}}"
            fn(F.SIN, X) -> "sin(x)=\\S{k}{0}{∞}{\\f{(-1)^{k}x^{2k+1}}{(2k+1)!}}"
            fn(F.COS, X) -> "cos(x)=\\S{k}{0}{∞}{\\f{(-1)^{k}x^{2k}}{(2k)!}}"
            fn(F.LN, Num.ONE + X) -> "ln(1+x)=\\S{k}{1}{∞}{\\f{(-1)^{k+1}x^{k}}{k}}"
            fn(F.ATAN, X) -> "atan(x)=\\S{k}{0}{∞}{\\f{(-1)^{k}x^{2k+1}}{2k+1}}"
            pow(Num.ONE - X, Num.MINUS) -> "\\f{1}{1-x}=\\S{k}{0}{∞}{x^{k}}"
            else -> null
        }.takeIf { isZero(a) }
    }

    /** The series reaches as far as the nearest point where f breaks, also among the complex ones. */
    private fun radius(g: Expr): String? = Letters.alsoComplex(x, true) {
        if (!a.isConst()) return@alsoComplex null
        val f = open(g.at(x, Sym(x)), x)
        if (f.nodes().any { it is Fn && it.f in setOf(F.ABS, F.FACT, F.RE, F.IM, F.ARG, F.CONJ) } || f.symbols() != listOf(x)) return@alsoComplex null
        val (poles, branches) = try { suspects(f, x) } catch (e: MathError) { if (e is OutOfTime) throw e else null } ?: return@alsoComplex null
        if ((poles + branches).any { it.approx }) return@alsoComplex null
        val real = poles.filter { r -> try { expandAround(f, x, r.value, -1).terms.isNotEmpty() } catch (_: Essential) { true } catch (_: NotSmooth) { true } } + branches
        val center = a.numeric0()
        val near = real.flatMap { r ->
            val w = r.value.nodes().filterIsInstance<Sym>().firstOrNull { it.whole }
            if (w == null) listOf(r.value) else (-4..4).map { r.value.at(w.name, Num.of(it.toLong())) }
        }.map { simplify(fn(F.ABS, it - a)) }.filter { it.numeric0().re > 1e-9 }.minByOrNull { it.numeric0().re }
        val who = if (isZero(a)) "|$x|" else "|$x${flat(a).let { if (it.startsWith("−")) " + ${it.drop(1)}" else if ('+' in it || '−' in it) " − ($it)" else " − $it" }}|"
        if (near == null) "VALID FOR EVERY $x" else "VALID FOR $who < ${flat(near)}"
    }
}
