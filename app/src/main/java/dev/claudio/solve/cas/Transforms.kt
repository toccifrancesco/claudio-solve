package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Digits
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.OutOfTime
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.parts
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** What a transform found: [note] says where it holds and by which convention, [approx] that some numbers are decimals. */
class Transform(val value: Expr, val note: String?, val approx: Boolean = false)

// ---- Laplace ----

object Laplace {
    private const val L = "laplace"
    private const val BACK = "ilaplace"

    /** ∫₀^∞ f(t)e^{−st}dt, from just before 0: an impulse at 0 is in. */
    fun forward(f0: Expr, t: String, s: String, trace: Trace): Transform {
        if (f0.has(s)) throw MathError("$s IS TAKEN BY THE TRANSFORM")
        val f = f0.assumePositive(t)
        trace.add("definition", "$L(f(t))=F(s)=\\I{0}{∞}{f(t)e^{-s t}}{t}", "")
        val p = pieces(f, t).after(Num.ZERO)
        val S = Sym(s)
        val out = ArrayList<Expr>()
        for (i in gather(p.impulses)) {
            val v = i.weight * pow(S, num(i.order)) * pow(E, -(i.at * S))
            trace.add("an impulse", "$L(δ(t-a))=e^{-a s}", "$L(${s(spike(i, t))})=${s(v)}")
            out += v
        }
        var reach: List<Wave> = emptyList()
        for ((k, v) in p.values.withIndex()) {
            val g = if (k == 0) v else simplify(v - p.values[k - 1])
            if (isZero(g)) continue
            val at = if (k == 0) Num.ZERO else p.cuts[k - 1]
            val moved = if (k == 0) g else simplify(expand(g.at(t, Sym(t) + at)))
            val (big, w) = image(moved, t, s, trace)
            if (k > 0) trace.add("starting later", "$L(f(t-a)u(t-a))=e^{-a s}F(s)", "$L(${s(moved.at(t, Sym(t) - at) * fn(F.STEP, Sym(t) - at))})=${s(pow(E, -(at * S)) * big)}")
            if (k == p.values.lastIndex) reach = w
            out += pow(E, -(at * S)) * big
        }
        val last = waves(p.values.last(), t) ?: reach
        val r = sum(out).forget()
        if (out.size > 1) trace.add("put together", null, "F(s)=${s(r)}")
        return Transform(r, region(last, s))
    }

    /** For which s the integral converges, when it can be said in a word. */
    private fun region(ws: List<Wave>, s: String): String? {
        if (ws.isEmpty()) return "FOR EVERY $s"
        val edges = ws.map { simplify(fn(F.RE, it.a)) }.distinct()
        val top = if (edges.all { it.isConst() }) edges.maxBy { it.numeric().re } else edges.singleOrNull() ?: return null
        return "FOR Re($s) > ${flat(top.forget())}"
    }

    /** One smooth piece from 0 on; the waves are the ones that decide where it converges. */
    private fun image(f: Expr, t: String, s: String, trace: Trace): Pair<Expr, List<Wave>> {
        val S = Sym(s)
        waves(f, t)?.let { ws ->
            val v = ofWaves(ws, S)
            explain(f, t, s, trace)
            trace.add("transform", null, "$L(${s(f)})=${s(v)}")
            return v to ws
        }
        // Powers that aren't whole, and things divided by t.
        val parts = ArrayList<Expr>()
        val edges = ArrayList<Wave>()
        val divided = ArrayList<Expr>()
        for (term in split(f, t)) {
            val power = term.rest.singleOrNull()?.let { if (it is Sym) Num.ONE else if (it is Pow && it.base is Sym && it.exp is Num && it.exp.isReal) it.exp else null } ?: if (term.rest.isEmpty()) Num.ZERO else null
            if (power == null) {
                if (term.rest.any { it is Pow && it.base == E && (coeffs(it.exp, t)?.let { c -> c.size > 2 && c.last().sample().re > 0 } == true) }) throw MathError("GROWS TOO FAST: NO TRANSFORM")
                throw MathError("NO FORMULA FOUND")
            }
            edges += Wave(term.c, 0, term.a)
            if (power.re > -Rat.ONE) parts += term.c * gammaOf(power + Num.ONE) * pow(S - term.a, -(power + Num.ONE))
            else if (power == Num.MINUS) divided += term.c * pow(E, term.a * Sym(t))
            else throw MathError("DOES NOT CONVERGE")
        }
        if (divided.isNotEmpty()) {
            // f(t)/t is the area under F from s on, if f starts from 0.
            val ws = waves(sum(divided), t)!!
            if (!isZero(simplify(sum(ws.map { it.c })))) throw MathError("DOES NOT CONVERGE")
            val turns = pairs(ws)
            val v = sum(turns.map { u ->
                val turn = if (u.both) whirl(u.w.a) else null
                if (turn == null) -(u.w.c * fn(F.LN, S - u.w.a))
                else {
                    val (cr, ci) = u.w.c.parts() ?: throw MathError("NO FORMULA FOUND")
                    -(cr * fn(F.LN, pow(S - turn.first, Num.TWO) + turn.second * turn.second)) - Num.TWO * ci * fn(F.ATAN, turn.second / (S - turn.first))
                }
            })
            trace.add("divided by t", "$L(\\f{f(t)}{t})=\\I{s}{∞}{F(σ)}{σ}", "$L(${s(simplify(sum(divided) / Sym(t)))})=${s(joinLogs(v))}")
            parts += joinLogs(v)
        }
        return sum(parts) to edges
    }

    /** ln(s+2) − ln(s+1) is ln((s+2)/(s+1)). */
    private fun joinLogs(e: Expr): Expr {
        val (logs, rest) = terms(e).partition { t -> factorsOf(t).any { it is Fn && it.f == F.LN } }
        if (logs.size < 2) return e
        val parts = logs.map { t -> factorsOf(t).first { it is Fn && it.f == F.LN }.let { l -> prod(factorsOf(t).filter { it !== l }) to (l as Fn).arg } }
        val k = parts.map { it.first }.firstOrNull { it.sample().re > 0 } ?: return e
        val inside = parts.map { (c, a) -> pow(a, (simplify(c / k) as? Num)?.takeIf { it.isReal && it.re.isInt } ?: return e) }
        return sum(rest) + k * fn(F.LN, prod(inside))
    }

    /** Γ(p), exact at the halves. */
    internal fun gammaOf(p: Num): Expr {
        val twice = (p * Num.TWO).re
        if (twice.isInt && twice.n.testBit(0) && p.re > Rat.ZERO) {
            var v: Expr = sqrt(Pi); var q = Rat.HALF
            while (q < p.re) { v = v * Num(q); q += Rat.ONE }
            return v
        }
        return fn(F.FACT, p - Num.ONE)
    }

    /** Σ c·n!/(s−a)ⁿ⁺¹, the conjugate ones two by two over ((s−p)²+q²)ⁿ⁺¹. */
    internal fun ofWaves(ws: List<Wave>, S: Expr): Expr {
        val over = LinkedHashMap<String, Pair<Expr, ArrayList<Expr>>>()
        for (u in pairs(ws)) {
            val w = u.w
            val turn = if (u.both) whirl(w.a) else null
            val (bottom, top) = if (turn == null) pow(S - w.a, num(w.n + 1)) to w.c * factorial(w.n)
            else {
                val (p, q) = turn
                val m = Sym("·m")
                val lifted = expand(w.c * pow(m + Num.I * q, num(w.n + 1)))
                val re = lifted.parts()?.first ?: throw MathError("NO FORMULA FOUND")
                pow(pow(S - p, Num.TWO) + q * q, num(w.n + 1)) to simplify(expand(Num.TWO * factorial(w.n) * re).at("·m", S - p))
            }
            over.getOrPut(bottom.key) { bottom to ArrayList() }.second += top
        }
        return sum(over.values.map { (d, l) -> simplify(sum(l)).let { n -> (factored(n) ?: n) / d } })
    }

    private fun explain(f: Expr, t: String, s: String, trace: Trace) {
        val fns = f.nodes().filterIsInstance<Fn>().map { it.f }.toSet()
        val table = ArrayList<String>()
        if (f.nodes().any { it is Pow && it.base == E && it.exp.has(t) }) table += "$L(e^{a t})=\\f{1}{s-a}"
        if (F.SIN in fns) table += "$L(sin(ω t))=\\f{ω}{s^{2}+ω^{2}}"
        if (F.COS in fns) table += "$L(cos(ω t))=\\f{s}{s^{2}+ω^{2}}"
        if (F.SINH in fns) table += "$L(sinh(a t))=\\f{a}{s^{2}-a^{2}}"
        if (F.COSH in fns) table += "$L(cosh(a t))=\\f{s}{s^{2}-a^{2}}"
        if (table.isEmpty() || f.nodes().any { it is Sym && it.name == t } && terms(expand(f)).any { it is Sym || factorsOf(it).any { x -> x is Sym && x.name == t || x is Pow && x.base == Sym(t) } }) table += "$L(t^{n})=\\f{n!}{s^{n+1}}"
        trace.add("from the table", table.joinToString(",  "), "")
        if (f.nodes().any { it is Pow && it.base == E && it.exp.has(t) } && (table.size > 1)) trace.add("times an exponential: s moves", "$L(e^{a t}f(t))=F(s-a)", "")
    }

    // ---- and back ----

    /** The f(t), for t ≥ 0, whose transform is F(s). */
    fun back(F0: Expr, s: String, t: String, trace: Trace): Transform {
        if (F0.has(t)) throw MathError("$t IS TAKEN BY THE TRANSFORM")
        val f = F0.assumePositive(s)
        // e^{−as} in front: the same thing, a later.
        val delays = f.nodes().filter { it is Pow && it.base == E && it.exp.has(s) }.map { it as Pow }.distinct().toList()
        val names = delays.indices.map { "·q$it" }
        var g = f
        delays.forEachIndexed { i, d -> if (linear(d.exp, s) == null) throw MathError("NO FORMULA FOUND"); g = g.replace(d, Sym(names[i])) }
        var groups: List<Pair<Expr, Expr>> = listOf(Num.ZERO to g)
        for ((i, d) in delays.withIndex()) {
            val (a, b) = linear(d.exp, s)!!
            groups = groups.flatMap { (at, e) -> (coeffs(e, names[i]) ?: throw MathError("NO FORMULA FOUND")).mapIndexed { k, c -> simplify(at - num(k) * a) to c * pow(E, num(k) * b) } }.filter { !isZero(it.second) }
        }
        if (groups.any { names.any { n -> it.second.has(n) } }) throw MathError("NO FORMULA FOUND")
        if (groups.any { it.first.sample().re < 0 }) throw MathError("STARTS BEFORE 0: NO SUCH SIGNAL")
        val same = groups.groupBy { it.first.key }.values.map { l -> l[0].first to sum(l.map { it.second }) }.sortedBy { it.first.sample().re }
        var rough = false
        val out = same.map { (at, e) ->
            val (v, r) = original(e, s, t, trace)
            rough = rough || r
            if (isZero(at)) v else {
                val moved = v.at(t, Sym(t) - at)
                val step = fn(F.STEP, Sym(t) - at)
                val shown = sum(terms(moved).map { if (it.hasDelta(t)) it else it * step }.let { l -> val (d, rest) = terms(moved).zip(l).partition { it.first.hasDelta(t) }; d.map { it.first } + sum(rest.map { it.first }) * step })
                trace.add("starting later", "$BACK(e^{-a s}F(s))=f(t-a)u(t-a)", "$BACK(${s(pow(E, -(at * Sym(s))) * e)})=${s(shown)}")
                shown
            }
        }
        val r = sum(out).forget()
        if (out.size > 1) trace.add("put together", null, "f(t)=${s(r)}")
        return Transform(r, "FOR $t ≥ 0", rough)
    }

    private fun original(e0: Expr, s: String, t: String, trace: Trace): Pair<Expr, Boolean> {
        val e = simplify(e0)
        val (n, d) = together(e)
        val T = Sym(t)
        if (coeffs(n, s) != null && factorsOf(d).all { f -> !f.has(s) || coeffs(if (f is Pow) f.base else f, s) != null && (f !is Pow || (f.exp as? Num)?.re?.isInt == true) }) {
            val (q, r) = longDivision(n, d, s) ?: throw MathError("NO FORMULA FOUND")
            if (q.size > 3) throw MathError("NEEDS MORE DERIVATIVES OF δ")
            if (q.isNotEmpty()) trace.add("divide first: the top isn't smaller", "$BACK(1)=δ(t),  $BACK(s)=δ′(t)", "${s(e)}=${s(fromCoeffs(q, Sym(s)))}+\\f{${s(r)}}{${s(d)}}")
            val spikes = sum(q.mapIndexed { k, c -> spike(Impulse(Num.ZERO, k, c), t) })
            if (isZero(r)) return spikes to false
            val ps = partials(r, d, s)
            val rough = ps.any { it.approx }
            fun show(x: Expr) = s((if (rough) decimals(x) else x).forget())
            trace.add("simple fractions", "\\f{N(s)}{D(s)}=\\S{k}{1}{n}{\\f{A_{k}}{(s-p_{k})^{m}}}", "${s((r / d).forget())}${if (rough) "≈" else "="}" + ps.joinToString("+") { p ->
                "\\f{${show(p.c)}}{${show(Sym(s) - p.at).let { if (p.k > 1) "($it)^{${p.k}}" else it }}}"
            })
            val v = written(ps.map { Wave((it.c / factorial(it.k - 1)).let { c -> if (rough) c else simplify(c) }, it.k - 1, it.at) }, t, rough)
            trace.add("back from the table, one by one", "$BACK(\\f{A}{(s-p)^{m}})=\\f{A t^{m-1}}{(m-1)!}e^{p t}", "$BACK(${s((r / d).forget())})${if (rough) "≈" else "="}${show(v)}")
            return spikes + v to rough
        }
        // c·(s+a)^{−p} with p a half.
        val halves = ArrayList<Expr>()
        val rest = ArrayList<Expr>()
        for (term in terms(expand(e))) {
            val (moving, still) = factorsOf(term).partition { it.has(s) }
            val f = moving.singleOrNull() as? Pow
            val k = (f?.exp as? Num)?.takeIf { it.isReal && it.re.sign < 0 }
            val line = f?.let { linear(it.base, s) }
            if (k != null && line != null) {
                val p = -k
                halves += prod(still) * pow(line.first, k) * pow(T, p - Num.ONE) * pow(E, -(line.second / line.first) * T) / gammaOf(p)
            } else rest += term
        }
        if (halves.isNotEmpty()) trace.add("a power that isn't whole", "$BACK(\\f{1}{(s+a)^{p}})=\\f{t^{p-1}e^{-a t}}{Γ(p)}", s(sum(halves)))
        if (rest.isEmpty()) return sum(halves) to false
        // ln and atan become fractions once differentiated.
        val g = sum(rest)
        if (g.nodes().none { it is Fn && (it.f == F.LN || it.f == F.ATAN) }) throw MathError("NO FORMULA FOUND")
        val small = listOf(1e3, 1e6).map { g.sample(0, s, it).mod }
        if (small[1] > 1e-2 * maxOf(1e-6, small[0]) && small[1] > 1e-5) throw MathError("NO FORMULA FOUND")
        val dg = simplify(diff(g, s))
        trace.add("differentiate: it turns into a fraction", "$BACK(F(s))=-\\f{1}{t}$BACK(F′(s))", "F′(s)=${s(dg)}")
        val (v, rough) = original(dg, s, t, trace)
        return sum(halves) + simplify(-(v / T)) to rough
    }
}

// ---- Fourier ----

/** With [hertz] the spectrum is a function of the frequency f, otherwise of ω = 2πf. */
object Fourier {
    private const val FT = "fourier"
    private const val BACK = "ifourier"
    fun rule(hertz: Boolean, w: String = if (hertz) "f" else "ω") = if (hertz) "X($w)=\\I{-∞}{∞}{x(t)e^{-i 2π $w t}}{t}" else "X($w)=\\I{-∞}{∞}{x(t)e^{-i $w t}}{t}"
    fun backRule(hertz: Boolean, w: String = if (hertz) "f" else "ω") = if (hertz) "x(t)=\\I{-∞}{∞}{X($w)e^{i 2π $w t}}{$w}" else "x(t)=\\f{1}{2π}\\I{-∞}{∞}{X($w)e^{i $w t}}{$w}"
    private fun said(hertz: Boolean) = if (hertz) "f IN HERTZ: NO 1/2π ANYWHERE" else "ω IN RAD/S: THE 1/2π IS IN THE WAY BACK"

    fun forward(f0: Expr, t: String, w: String, hertz: Boolean, trace: Trace): Transform {
        if (f0.has(w)) throw MathError("$w IS TAKEN BY THE TRANSFORM")
        trace.add("definition", rule(hertz, w), "")
        val v = Spectrum(t, "·w", trace).run(f0.assumePositive(t))
        val r = finish(v.at("·w", if (hertz) TURN * Sym(w) else Sym(w)), w)
        trace.add("put together", null, "$FT(${s(f0)})=${s(r)}")
        return Transform(r, said(hertz) + (assumed(f0, t) ?: ""))
    }

    fun back(F0: Expr, w: String, t: String, hertz: Boolean, trace: Trace): Transform {
        if (F0.has(t)) throw MathError("$t IS TAKEN BY THE TRANSFORM")
        trace.add("definition", backRule(hertz, w), "")
        trace.add("the same integral as the way there, with t turned around", if (hertz) "$BACK(X(f))=$FT(X)(-t)" else "$BACK(X(ω))=\\f{1}{2π}$FT(X)(-t)", "")
        val v = Spectrum(w, "·w", Trace()).run(F0.assumePositive(w))
        val r = finish(if (hertz) v.at("·w", -(TURN * Sym(t))) else v.at("·w", -Sym(t)) / TURN, t)
        trace.add("put together", null, "$BACK(${s(F0)})=${s(r)}")
        return Transform(r, said(hertz) + (assumed(F0, w) ?: ""))
    }

    private fun assumed(f: Expr, x: String) = f.symbols().filter { it != x }.takeIf { it.isNotEmpty() }?.let { "; ${it.joinToString(", ")} > 0" }

    private fun finish(v: Expr, x: String): Expr = tidy(v, x).forget()

    /** Steps and impulses put in order, each piece in its shortest form. */
    private fun tidy(v: Expr, x: String): Expr {
        val p = pieces(v, x)
        fun short(e: Expr): Expr = if (!e.has(x)) simplify(e) else {
            val a = simplify(e)
            val b = simplify(cancel(toTrig(expand(e))))
            val c = together(e).let { (n, d) -> simplify(expand(n) / expand(d)) }
            listOf(a, b, c).filter { sameValue(it, e) }.minByOrNull(::score) ?: a
        }
        return rebuild(Pieces(p.cuts, p.values.map(::short), gather(p.impulses)).merged(), x)
    }
}

/** ∫ f(t)e^{−iwt}dt over the whole line. */
private class Spectrum(private val t: String, private val w: String, private val trace: Trace) {
    private val T = Sym(t)
    private val W = Sym(w)
    private fun shown(e: Expr) = s(e.at(w, Sym("ω")).forget())

    fun run(f: Expr): Expr {
        val p = pieces(f, t)
        val out = ArrayList<Expr>()
        for (i in p.impulses) {
            val v = i.weight * pow(Num.I * W, num(i.order)) * pow(E, -(Num.I * W * i.at))
            trace.add("an impulse", "fourier(δ(t-a))=e^{-i ω a}", "fourier(${s(spike(i, t))})=${shown(v)}")
            out += v
        }
        if (p.values.all { isZero(it) }) return sum(out)
        val all = p.values.map { waves(it, t) }
        if (all.all { it != null }) return sum(out + pieced(p.cuts, all.map { it!! }))
        if (p.cuts.isNotEmpty()) throw MathError("NO FORMULA FOUND")
        return sum(out + smooth(p.values[0]))
    }

    /** Σ c·xⁿe^{ax} between cuts: the antiderivatives at the ends, and impulses for waves that never die. */
    private fun pieced(cuts: List<Expr>, all: List<List<Wave>>): Expr {
        val out = ArrayList<Expr>()
        fun side(ws: List<Wave>, right: Boolean) {
            for (u in ws) {
                val grows = (if (right) 1 else -1) * u.a.sample(0).re.let { if (kotlin.math.abs(it) < 1e-12) 0.0 else it }
                if (listOf(1, 3).any { r -> Math.signum(u.a.sample(r).re.let { if (kotlin.math.abs(it) < 1e-12) 0.0 else it }) != Math.signum(u.a.sample(0).re.let { if (kotlin.math.abs(it) < 1e-12) 0.0 else it }) }) throw MathError("DEPENDS ON THE SIGN OF ${flat(simplify(fn(F.RE, u.a)).forget())}")
                if (grows > 0) throw MathError("GROWS FOREVER: NO FOURIER TRANSFORM")
                if (grows == 0.0) {
                    if (u.n > 2) throw MathError("NEEDS MORE DERIVATIVES OF δ")
                    // ∫tⁿe^{iat}e^{−iwt} over half the line leaves π·iⁿδ⁽ⁿ⁾(w−a), besides what the end gives.
                    val v = Pi * u.c * pow(Num.I, num(u.n)) * fn(listOf(F.DELTA, F.DELTA1, F.DELTA2)[u.n], W + Num.I * u.a)
                    out += v
                }
            }
        }
        side(all.first(), false); side(all.last(), true)
        if (out.isNotEmpty()) trace.add("a wave that never dies is an impulse", "fourier(e^{i a t})=2π δ(ω-a)", shown(sum(out)))
        fun end(ws: List<Wave>, at: Expr): Expr = sum(ws.map { u ->
            // The antiderivative of xⁿe^{bx}, b = a − iw.
            val b = u.a - Num.I * W
            u.c * pow(E, u.a * at) * sum((0..u.n).map { k -> num(if (k % 2 == 0) 1 else -1) * factorial(u.n) / factorial(u.n - k) * (if (u.n == k) Num.ONE else pow(at, num(u.n - k))) / pow(b, num(k + 1)) })
        })
        val ends = cuts.mapIndexed { k, c -> simplify(end(all[k], c) - end(all[k + 1], c)) * pow(E, -(Num.I * W * c)) }
        if (ends.isNotEmpty()) trace.add("integrate each piece", "\\i{e^{(a-i ω)t}}{t}=\\f{e^{(a-i ω)t}}{a-i ω}", shown(sum(ends)))
        return sum(out + ends)
    }

    private fun smooth(f: Expr): Expr {
        val fractions = LinkedHashMap<String, Pair<Expr, ArrayList<Expr>>>()
        val out = ArrayList<Expr>()
        for (u in split(f, t)) {
            val bell = u.rest.firstOrNull { it is Pow && it.base == E } as? Pow
            if (bell != null) {
                val c = coeffs(bell.exp, t, 2)?.takeIf { it.size == 3 } ?: throw MathError("NO FORMULA FOUND")
                val n = u.rest.filter { it !== bell }.sumOf { r -> if (r is Sym) 1 else ((r as? Pow)?.takeIf { it.base is Sym }?.exp as? Num)?.re?.intOrNull()?.takeIf { it in 1..8 } ?: throw MathError("NO FORMULA FOUND") }
                val a = -c[2]
                if (a.sample().re <= 0) throw MathError("GROWS FOREVER: NO FOURIER TRANSFORM")
                val b = c[1] + u.a - Num.I * W
                var v: Expr = sqrt(Pi / a) * pow(E, simplify(expand(b * b / (num(4) * a))))
                trace.add("a bell stays a bell", "fourier(e^{-a t^{2}})=\\s{\\f{π}{a}}e^{-\\f{ω^{2}}{4a}}", "")
                if (n > 0) trace.add("times t is a derivative", "fourier(t x(t))=i\\d{ω}{X(ω)}", "")
                repeat(n) { v = simplify(Num.I * diff(v, w)) }
                out += u.c * pow(E, c[0]) * v
                continue
            }
            val g = fractions.getOrPut(u.a.key) { u.a to ArrayList() }
            g.second += u.c * prod(u.rest)
        }
        for ((a, list) in fractions.values) {
            if (!isZero(simplify(fn(F.RE, a)))) throw MathError("GROWS FOREVER: NO FOURIER TRANSFORM")
            out += fraction(sum(list), W + Num.I * a)
        }
        return sum(out)
    }

    /** N(t)/D(t): the residues below the axis for w > 0, the ones above for w < 0, half of the ones on it. */
    private fun fraction(e: Expr, v: Expr): Expr {
        val (n, d) = together(simplify(e))
        if (coeffs(n, t) == null || !d.has(t) || factorsOf(d).any { it.has(t) && coeffs(if (it is Pow) it.base else it, t) == null }) throw MathError("NO FORMULA FOUND")
        val (q, r) = longDivision(n, d, t) ?: throw MathError("NO FORMULA FOUND")
        if (q.size > 3) throw MathError("NEEDS MORE DERIVATIVES OF δ")
        val out = ArrayList<Expr>()
        q.forEachIndexed { k, c -> if (!isZero(c)) out += TURN * c * pow(Num.I, num(k)) * fn(listOf(F.DELTA, F.DELTA1, F.DELTA2)[k], v) }
        if (!isZero(r)) {
            var above: Expr = Num.ZERO; var below: Expr = Num.ZERO; var on: Expr = Num.ZERO
            for (p in partials(r, d, t)) {
                val res = p.c * pow(-(Num.I * v), num(p.k - 1)) / factorial(p.k - 1) * pow(E, simplify(expand(-(Num.I * p.at))) * v)
                val h = p.at.sample().im
                if (kotlin.math.abs(h) < 1e-12) on += res else if (h > 0) above += res else below += res
            }
            trace.add("residues: the poles above for ω < 0, the ones below for ω > 0", "X(ω)=2π i\\S{k}{1}{n}{\\R{t}{p_{k}}{x(t)e^{-i ω t}}}", "")
            val u = fn(F.STEP, v); val m = Num.ONE - u
            out += TURN * Num.I * (simplify(above) * m - simplify(below) * u) - Pi * Num.I * simplify(on) * (u - m)
        }
        return sum(out)
    }
}

// ---- Fourier series ----

/**
 * f(t) = a₀/2 + Σ (aₙcos(nω₀t) + bₙsin(nω₀t)). [a] and [b] hold for any whole [n] but the ones in [special];
 * they are null when each coefficient is only a number.
 */
class Harmonics(val period: Expr, val w0: Expr, val a0: Expr, val a: Expr?, val b: Expr?, val n: String, val special: List<Triple<Int, Expr, Expr>>, val terms: List<Expr>, val approx: Boolean) {
    val partial get() = sum(terms)
}

/** The signal is [f] from [lo] to [hi], over and over. */
fun fourierSeries(f0: Expr, t: String, lo0: Expr, hi0: Expr, count: Int, trace: Trace): Harmonics {
    val f = f0.assumePositive(t); val lo = lo0.assumePositive(t); val hi = hi0.assumePositive(t)
    if (lo.has(t) || hi.has(t)) throw MathError("THE PERIOD CAN'T DEPEND ON $t")
    val period = simplify(hi - lo)
    if (period.sample().re <= 0) throw MathError("THE PERIOD GOES FROM LOW TO HIGH")
    val w0 = simplify(TURN / period)
    val T = Sym(t)
    trace.add("the formulas", "f(t)=\\f{a_{0}}{2}+\\S{n}{1}{∞}{a_{n}cos(n ω_{0}t)+b_{n}sin(n ω_{0}t)},  ω_{0}=\\f{2π}{T}", "T=${s(period.forget())},  ω_{0}=${s(w0.forget())}")
    trace.add("the coefficients", "a_{n}=\\f{2}{T}\\I{0}{T}{f(t)cos(n ω_{0}t)}{t},  b_{n}=\\f{2}{T}\\I{0}{T}{f(t)sin(n ω_{0}t)}{t}", "")
    val all = pieces(f, t, lo to hi)
    fun inside(e: Expr) = (e - lo).sample().re > 1e-12 && (hi - e).sample().re > 1e-12
    val first = all.cuts.count { (it - lo).sample().re <= 1e-12 }
    val cuts = all.cuts.filter(::inside)
    val values = all.values.subList(first, first + cuts.size + 1)
    val ends = listOf(lo) + cuts + hi
    val hits = all.impulses.filter { inside(it.at) || isZero(it.at - lo) }
    if (hits.any { it.order > 0 }) throw MathError("NO FORMULA FOUND")
    val ws = values.map { waves(it, t) }
    val name = Letters.fresh(f.symbols() + t + lo.symbols() + hi.symbols(), "n", "k", "m")

    /** (1/T)∫ f(t)e^{−inω₀t}dt for a given n. */
    fun coefficient(n: Expr): Expr = sum(ws.flatMapIndexed { k, list ->
        list!!.map { w ->
            val b = simplify(expand(w.a - Num.I * n * w0))
            fun at(p: Expr): Expr = if (isZero(b)) pow(p, num(w.n + 1)) / num(w.n + 1)
                else pow(E, expand(w.a * p)) * pow(E, expand(-(Num.I * n * w0 * p))) * sum((0..w.n).map { j -> num(if (j % 2 == 0) 1 else -1) * factorial(w.n) / factorial(w.n - j) * (if (w.n == j) Num.ONE else pow(p, num(w.n - j))) / pow(b, num(j + 1)) })
            fun safe(p: Expr) = if (isZero(p) && isZero(b)) Num.ZERO else at(p)
            w.c * (safe(ends[k + 1]) - safe(ends[k]))
        }
    } + hits.map { it.weight * pow(E, -(Num.I * n * w0 * it.at)) }) / period
    fun real(c: Expr): Pair<Expr, Expr> {
        val (p, q) = expand(toTrig(c)).parts() ?: throw MathError("NO FORMULA FOUND")
        fun short(e: Expr): Expr { val a = simplify(e); val b = simplify(cancel(expand(e))); return if (score(b) < score(a) && sameWhole(a, b, name)) b else a }
        return short(Num.TWO * p) to short(-(Num.TWO * q))
    }

    val out = ArrayList<Expr>()
    fun add(k: Int, a: Expr, b: Expr) { out += a * fn(F.COS, num(k) * w0 * T); out += b * fn(F.SIN, num(k) * w0 * T) }
    if (ws.any { it == null }) {
        // No formula for the coefficients: each one is an integral done with numbers.
        if ((f.symbols() - t + lo.symbols() + hi.symbols()).isNotEmpty() || hits.isNotEmpty()) throw MathError("NO FORMULA FOUND")
        fun area(g: Expr): Expr = approximate(ends.zipWithNext().withIndex().sumOf { (k, e) -> Quadrature.run({ v -> (values[k] * g).numeric1(t, v) }, emptyList(), e.first.real(), e.second.real()) ?: throw MathError("DOES NOT CONVERGE") }.let { if (kotlin.math.abs(it) < 1e-13) 0.0 else it } * 2 / period.real())
        val a0 = area(Num.ONE)
        out += a0.half
        val each = (1..count).map { k -> Triple(k, area(fn(F.COS, num(k) * w0 * T)), area(fn(F.SIN, num(k) * w0 * T))).also { add(k, it.second, it.third) } }
        trace.add("no formula here: worked out numerically", null, "a_{0}≈${s(decimals(a0))}")
        return Harmonics(period, w0, a0, null, null, name, each, out.filter { !isZero(it) }, true)
    }
    val a0 = real(coefficient(Num.ZERO)).first
    out += a0.half
    trace.add("the mean", "a_{0}=\\f{2}{T}\\I{0}{T}{f(t)}{t}", "a_{0}=${s(a0.forget())}")
    // A wave of the signal that keeps pace with a harmonic needs its own integral.
    val same = ws.flatMap { l -> l!!.map { simplify(it.a / (Num.I * w0)) } }.mapNotNull { (it as? Num)?.takeIf { k -> k.isReal && k.re.isInt }?.re?.intOrNull() }.map { kotlin.math.abs(it) }.filter { it > 0 }.distinct().sorted()
    val (a, b) = real(coefficient(Sym(name, whole = true)))
    trace.add("for any n${if (same.isEmpty()) "" else " but ${same.joinToString(", ")}"}", null, "a_{n}=${s(a.forget())}", "b_{n}=${s(b.forget())}")
    val special = same.map { k -> real(coefficient(num(k))).let { Triple(k, it.first, it.second) } }
    for ((k, p, q) in special) trace.add("the same pace as the signal: n = $k on its own", null, "a_{$k}=${s(p.forget())}", "b_{$k}=${s(q.forget())}")
    for (k in 1..count) special.firstOrNull { it.first == k }?.let { add(k, it.second, it.third) } ?: add(k, simplify(a.at(name, num(k))), simplify(b.at(name, num(k))))
    return Harmonics(period.forget(), w0.forget(), a0.forget(), a.forget(), b.forget(), name, special.map { Triple(it.first, it.second.forget(), it.third.forget()) }, out.map { it.forget() }.filter { !isZero(it) }, false)
}

/** The same for every whole number, which is all n can be. */
private fun sameWhole(a: Expr, b: Expr, n: String): Boolean = listOf(3, 4, 5, 6, 11).all { k -> sameValue(a.at(n, num(k)), b.at(n, num(k))) }
