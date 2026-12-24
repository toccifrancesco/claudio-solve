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
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isPositive
import dev.claudio.solve.math.isRealExpr
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** Where something is heading. */
sealed interface End {
    class At(val value: Expr) : End
    /** [sign] is 0 when it grows without a direction, as complex values do. */
    class Infinite(val sign: Int) : End
    data object Never : End
}

fun sameEnd(a: End, b: End) = when {
    a is End.At && b is End.At -> isZero(simplify(a.value - b.value))
    a is End.Infinite && b is End.Infinite -> a.sign == b.sign
    else -> a is End.Never && b is End.Never
}

fun s(e: End): String = when (e) {
    is End.At -> s(e.value)
    is End.Infinite -> when (e.sign) { 1 -> "+∞"; -1 -> "-∞"; else -> "∞" }
    End.Never -> "\"no limit\""
}

enum class Side(val mark: String) { BOTH(""), RIGHT("⁺"), LEFT("⁻") }

/** [end] is null when the two sides disagree. [note] says what was taken for granted. */
class Approach(val end: End?, val right: End?, val left: End?, val note: String?)

/** A sine that never settles gets in the way. */
private class Wavers : MathError("NO LIMIT: IT KEEPS OSCILLATING")

internal fun Expr.isPositiveForm() = isPositive() || simplify(this).isPositive()
internal fun Expr.numeric0(): Cx = numeric(emptyMap())

fun isInfinity(e: Expr): Int = if (e is Sym && e.name == INFINITY) 1 else if ((-e).let { it is Sym && it.name == INFINITY }) -1 else 0

/**
 * Limits for X → +∞ by Gruntz's method: find what grows fastest, write everything in powers of it, and look at the
 * first term. With [assume], letters are positive, and those that mattered end up in [assumed].
 */
private class Far(private val assume: Boolean) {
    val X = Sym("›", positive = true)
    val assumed = sortedSetOf<String>()
    private val seen = HashMap<Expr, End>()
    /** Sines and cosines of something that grows: all that is known is that they stay between −1 and 1. */
    val waves = LinkedHashMap<Expr, Sym>()

    private fun Expr.isWavy() = waves.values.any { has(it.name) }

    fun sign(e: Expr): Int {
        if (e is Num && e.isReal) return e.re.sign
        // 1/(1−cos x) has no upper end, but it is never negative.
        if (e.isWavy()) return waveValues(e, endless = true).let { v -> if (v.all { it > 1e-9 }) 1 else if (v.all { it < -1e-9 }) -1 else throw Wavers() }
        if (isZero(e)) return 0
        val letters = e.symbols()
        if (letters.isEmpty()) return constantSign(e)
        val honest = letters.fold(e) { a, n -> a.at(n, Sym(n)) }
        if (honest.isPositiveForm()) return 1
        if ((-honest).isPositiveForm()) return -1
        if (assume) {
            val r = if (e.isPositiveForm()) 1 else if ((-e).isPositiveForm()) -1 else 0
            if (r != 0) { assumed += letters; return r }
        }
        throw NoSign(honest)
    }

    /** Values of [e] with the waves anywhere between −1 and 1. */
    fun waveValues(e: Expr, endless: Boolean = false): List<Double> {
        val names = waves.values.map { it.name }.filter { e.has(it) }
        if (names.size > 3) throw Wavers()
        if (e.symbols().any { it !in names && it != X.name }) throw MathError("NO FORMULA FOUND")
        val n = if (names.size < 3) 20 else 8
        var points = listOf(mapOf(X.name to Cx(60.0)))
        names.forEach { w -> points = points.flatMap { p -> (0..n).map { p + (w to Cx(2.0 * it / n - 1)) } } }
        return points.mapNotNull { p -> (try { e.numeric(p) } catch (_: MathError) { Cx(Double.NaN) }).let { if (!it.mod.isFinite() && endless) null else if (!it.mod.isFinite() || Math.abs(it.im) > 1e-9 * (1 + it.mod)) throw Wavers() else it.re } }
    }

    fun eventually(c: Expr): Int = if (c.has(X.name)) eventually(lead(c).first) else sign(c)

    fun limit(e: Expr): End {
        if (e == X) return End.Infinite(1)
        if (!e.has(X.name)) return End.At(e)
        return seen.getOrPut(e) {
            val (c, p) = lead(e)
            when (sign(p)) {
                1 -> { if (c.isWavy()) waveValues(c); End.At(Num.ZERO) }
                -1 -> End.Infinite(if (!c.isRealExpr() && c.isConst()) 0 else eventually(c))
                else -> limit(c)
            }
        }
    }

    /** First term c·w^p in powers of the fastest thing there is, w → 0. */
    private fun lead(e0: Expr): Pair<Expr, Expr> {
        var e = e0
        var fast = fastest(e)
        if (fast.isEmpty()) return e to Num.ZERO
        // x itself is the fastest: look at e^x instead, the limit is the same. Every power of x is then an e^cx.
        val lifted = X in fast
        if (lifted) { e = e.at(X.name, pow(E, X)); fast = setOf(pow(E, X)) }
        val up = (fast.minBy(::score) as Pow).exp
        val logW = if (lifted) -X else when ((limit(up) as? End.Infinite)?.sign) { 1 -> -up; -1 -> up; else -> throw MathError("NO FORMULA FOUND") }
        val w = Sym("¤", positive = true)
        val known = HashMap<Expr, Expr>()
        fun rewrite(q: Expr): Expr {
            if (!q.has(X.name)) return q
            if (lifted && q is Pow && q.base == E) {
                // x·e^(1/x) has become one power, e^(X+e^(−X)): take out the part that was x.
                val (powers, rest) = ((expand(q.exp) as? Sum)?.terms ?: listOf(q.exp)).partition { linear(it, X.name)?.second?.let(::isZero) == true }
                if (powers.isNotEmpty()) return pow(E, rewrite(sum(rest))) * pow(w, simplify(-sum(powers) / X))
            }
            if (q in fast) return known.getOrPut(q) {
                val u = (q as Pow).exp
                val c = (limit(u / logW) as? End.At)?.value?.takeIf { !isZero(it) } ?: throw MathError("NO FORMULA FOUND")
                pow(E, rewrite(expand(u - c * logW))) * pow(w, simplify(c))
            }
            return q.children(::rewrite)
        }
        val r = rewrite(e)
        for (reach in listOf(3, 6, 12, 24)) try {
            val q = Expander(w, reach, logW, false, ::sign, ::eventually).of(r)
            if (q.terms.isNotEmpty()) return q.terms[0].c to q.terms[0].e
            if (q.order == null) return Num.ZERO to Num.ZERO
        } catch (_: NeedMore) { }
        throw MathError("NO FORMULA FOUND")
    }

    /** The parts of [e] that grow or shrink fastest, all of the same class. */
    private fun fastest(e: Expr): Set<Expr> = when {
        !e.has(X.name) -> emptySet()
        e is Sym -> setOf(e)
        e is Sum -> e.terms.map(::fastest).reduce(::faster)
        e is Prod -> e.factors.map(::fastest).reduce(::faster)
        e is Pow && e.base == E -> fastest(e.exp).let { if (limit(e.exp) is End.Infinite) faster(setOf(e), it) else it }
        e is Pow && !e.exp.has(X.name) -> fastest(e.base)
        e is Fn -> fastest(e.arg)
        else -> throw MathError("NO FORMULA FOUND")
    }

    private fun faster(a: Set<Expr>, b: Set<Expr>): Set<Expr> {
        if (a.isEmpty() || a == b) return b
        if (b.isEmpty()) return a
        fun log(e: Expr) = if (e == X) fn(F.LN, X) else (e as Pow).exp
        return when (val l = limit(log(a.first()) / log(b.first()))) {
            is End.Infinite -> a
            is End.At -> if (isZero(l.value)) b else a + b
            End.Never -> throw Wavers()
        }
    }

    /** Puts waves in place of the sines that keep turning, and Stirling's formula in place of growing factorials. */
    fun settle(e: Expr): Expr {
        if (!e.has(X.name)) return e
        val k = e.children(::settle)
        if (k !is Fn || !k.has(X.name)) return k
        if (k.f == F.SIN || k.f == F.COS) {
            val still = try { limit(k.arg).let { it is End.At && !it.value.isWavy() } } catch (_: Wavers) { false }
            return if (still) k else waves.getOrPut(k) { Sym("~${waves.size}") }
        }
        if (k.f == F.FACT) {
            val u = k.arg
            if ((limit(u) as? End.Infinite)?.sign != 1) throw MathError("NO FORMULA FOUND")
            val tail = Num.of(1, 12) / u - Num.of(1, 360) / pow(u, Num.of(3)) + Num.of(1, 1260) / pow(u, Num.of(5))
            return pow(E, u * fn(F.LN, u) - u + tail) * pow(Num.TWO * Pi * u, Num.HALF)
        }
        return k
    }
}

/** (n+3)! as n!·(n+1)(n+2)(n+3), so that factorials next to each other cancel. */
internal fun gatherFactorials(e: Expr): Expr {
    val all = e.nodes().filter { it is Fn && it.f == F.FACT && it.arg.symbols().isNotEmpty() }.map { (it as Fn).arg }.distinct().toList()
    if (all.size < 2) return e
    var out = e
    val done = HashSet<Expr>()
    for (a in all) {
        if (a in done) continue
        val near = all.mapNotNull { b -> ((expand(b - a)) as? Num)?.takeIf { it.isReal && it.re.isInt }?.re?.intOrNull()?.let { b to it } }.filter { Math.abs(it.second) <= 40 }
        done += near.map { it.first }
        val (low, shift) = near.minBy { it.second }
        for ((b, k) in near) if (b != low) out = out.replace(fn(F.FACT, b), (1..k - shift).fold(fn(F.FACT, low)) { p, j -> p * expand(low + Num.of(j.toLong())) })
    }
    return out
}

/** The limit from one side: [direction] is +1 for x just above [to], or on the way to +∞. */
private fun oneSide(f: Expr, x: String, to: Expr, direction: Int): Pair<End, Set<String>> {
    fun attempt(assume: Boolean): Pair<End, Set<String>> {
        val far = Far(assume)
        val X = far.X
        val place = when (isInfinity(to)) {
            1 -> X
            -1 -> -X
            else -> if (direction > 0) to + pow(X, Num.MINUS) else to - pow(X, Num.MINUS)
        }
        var g = f.at(x, place)
        if (assume) g.symbols().filter { it != X.name && !Letters.isComplex(it) }.forEach { n -> g = g.at(n, Sym(n, positive = true)) }
        g = gatherFactorials(g)
        g = plain(g, X.name)
        if (g.nodes().any { it is Num && !it.isReal }) g = toTrig(g)
        g = far.settle(g)
        val end = try { far.limit(g) } catch (_: Wavers) { End.Never }
        if (end is End.At && far.waves.values.any { end.value.has(it.name) }) {
            val v = try { far.waveValues(end.value) } catch (_: Wavers) { null }
            // Equal whatever the waves do, and yet not written so: better not to say.
            if (v != null && v.max() - v.min() < 1e-9) throw MathError("NO FORMULA FOUND")
            return End.Never to emptySet()
        }
        val letters = far.assumed.toSet()
        if (end !is End.At) return end to letters
        return End.At(letters.fold(tidyLimit(end.value)) { a, n -> a.at(n, Sym(n)) }) to letters
    }
    return try { attempt(false) } catch (_: NoSign) { attempt(true) }
}

private fun tidyLimit(e: Expr) = e.symbols().fold(simplify(e)) { a, n -> if (Letters.isComplex(n)) a else a.at(n, Sym(n)) }

/** Where [f] goes for x → +∞, with letters counted as positive if need be; null when that can't be told. */
internal fun towards(f: Expr, x: String): End? = try { oneSide(simplify(f), x, Sym(INFINITY), 1).first } catch (e: OutOfTime) { throw e } catch (_: MathError) { null }

/** Nothing is divided by zero, and no logarithm falls on it: then the value is the limit. */
internal fun valueAt(f: Expr, x: String, a: Expr): Expr? {
    for (n in f.nodes()) {
        val risky = when {
            n is Pow && n.base.has(x) && !(n.exp is Num && n.exp.isReal && n.exp.re.sign > 0) -> n.base
            n is Fn && n.f == F.LN -> n.arg
            n is Fn && n.f == F.TAN -> fn(F.COS, n.arg)
            n is Fn && n.f == F.FACT && n.has(x) -> return null
            else -> continue
        }
        try { if (risky.has(x) && isZero(risky.at(x, a))) return null } catch (e: OutOfTime) { throw e } catch (_: MathError) { return null }
    }
    return try { simplify(f.at(x, a)).takeIf { v -> !v.isConst() || v.numeric0().mod.let { it.isFinite() && it < 1e14 } } } catch (e: OutOfTime) { throw e } catch (_: MathError) { null }
}

/** Numbers to look at on the way to [to] from one side. */
internal fun wayTo(to: Expr, direction: Int): List<Double> = when (isInfinity(to)) {
    1 -> listOf(8.0, 21.0, 55.0, 144.0)
    -1 -> listOf(-8.0, -21.0, -55.0, -144.0)
    else -> to.numeric0().re.let { p -> listOf(1e-1, 1e-2, 1e-3, 1e-4).map { p + direction * it * (1 + Math.abs(p)) } }
}

fun approach(f0: Expr, x: String, to: Expr, side: Side, t: Trace): Approach {
    if (f0 is Mat) throw MathError("NEEDS A NUMBER, NOT A VECTOR")
    if (Letters.isComplex(x)) throw MathError("$x IS COMPLEX: IT CAN COME FROM ANY DIRECTION")
    val f = simplify(f0)
    if (!f.has(x)) return Approach(End.At(f), null, null, null)
    val far = isInfinity(to) != 0
    if (!far && !to.isRealExpr()) throw MathError("THE POINT MUST BE REAL")
    // Where the function isn't real there is nothing to come from.
    val testable = f.symbols() == listOf(x) && to.isConst() || f.symbols() == listOf(x) && far
    val imaginary = f.nodes().any { it is Num && !it.isReal }
    fun exists(d: Int) = !testable || imaginary || wayTo(to, d).any { v -> try { f.numeric(mapOf(x to Cx(v))).let { !it.re.isNaN() && Math.abs(it.im) <= 1e-9 * (1 + Math.abs(it.re)) } } catch (_: MathError) { false } }
    val right = (far || side != Side.LEFT) && exists(1)
    val left = !far && side != Side.RIGHT && exists(-1)
    if (!right && !left) throw MathError("NOT DEFINED ON THE WAY THERE")

    val half = if (side == Side.BOTH && !far && right != left) (if (right) "ONLY FROM THE RIGHT: ON THE LEFT IT ISN'T REAL" else "ONLY FROM THE LEFT: ON THE RIGHT IT ISN'T REAL") else null
    if (!far) valueAt(f, x, to)?.let { v ->
        t.add("nothing in the way: put in the point", null, "$x=${s(to)}", "${s(f)}=${s(v)}")
        return Approach(End.At(v), null, null, half)
    }
    val given = sortedSetOf<String>()
    fun from(d: Int): End = oneSide(f, x, to, d).let { (e, letters) -> given += letters; checked(f, x, to, d, e, testable) }
    val r = if (right) from(1) else null
    val l = if (left) from(-1) else null
    val end = if (r != null && l != null) r.takeIf { sameEnd(r, l) } else r ?: l
    LimitSteps(f, x, to, if (r != null && l != null || far) Side.BOTH else if (r != null) Side.RIGHT else Side.LEFT, t).let { steps ->
        // The way there is a courtesy: if it can't be told, the answer stands.
        try { steps.run(end, r, l) } catch (e: OutOfTime) { throw e } catch (_: MathError) { }
    }
    val note = half ?: given.takeIf { it.isNotEmpty() }?.let { "FOR " + it.joinToString(", ") { n -> "$n > 0" } }
    return Approach(end, r, l, note)
}

/** The function itself has the last word: if its values clearly settle elsewhere, there is no answer. */
private fun checked(f: Expr, x: String, to: Expr, d: Int, end: End, testable: Boolean): End {
    if (!testable) return end
    val v = wayTo(to, d).map { p -> try { f.numeric(mapOf(x to Cx(p))) } catch (_: MathError) { Cx(Double.NaN) } }
    val (a, b) = v.takeLast(2)
    if (!a.mod.isFinite() || !b.mod.isFinite() || (a - b).mod > 1e-9 * (1 + b.mod)) return end
    val wrong = when (end) {
        is End.At -> (end.value.numeric0() - b).mod > 1e-2 * (1 + b.mod)
        // n!/100ⁿ looks like zero until n is well past 200.
        is End.Infinite -> b.mod < 1e3 && f.nodes().none { it is Fn && it.f == F.FACT }
        End.Never -> true
    }
    if (wrong) throw MathError("NO FORMULA FOUND")
    return end
}

/** The road a textbook takes to a limit already known: every step on it is checked against the answer. */
private class LimitSteps(private val f: Expr, private val x: String, private val to: Expr, private val side: Side, private val t: Trace) {
    private val far = isInfinity(to)
    private val point = (if (far > 0) "∞" else if (far < 0) "-∞" else s(to)) + side.mark
    private fun L(e: String) = "\\L{$x}{$point}{$e}"

    fun run(end: End?, right: End?, left: End?) {
        if (end == null) {
            t.add("one side at a time", null, "\\L{$x}{${s(to)}⁺}{${s(f)}}=${s(right!!)}", "\\L{$x}{${s(to)}⁻}{${s(f)}}=${s(left!!)}")
            return
        }
        if (end == End.Never) { t.add("sine and cosine never settle on a value", null, L(s(f))); return }
        power(end) || quotient(end) || wave(end) || leading(end)
    }

    private fun end(e: Expr): End? = try {
        if (far == 0) valueAt(e, x, to)?.let { return End.At(it) }
        val a = if (side != Side.LEFT) oneSide(e, x, to, 1).first else null
        val b = if (far == 0 && side != Side.RIGHT) oneSide(e, x, to, -1).first else null
        if (a != null && b != null) a.takeIf { sameEnd(a, b) } ?: End.Infinite(0).takeIf { a is End.Infinite && b is End.Infinite } else a ?: b
    } catch (e: OutOfTime) { throw e } catch (_: MathError) { null }

    private fun isZeroEnd(e: End?) = e is End.At && isZero(e.value)

    /** f^g: 1^∞, 0⁰, ∞⁰. */
    private fun power(end: End): Boolean {
        val p = f as? Pow ?: return false
        if (p.base == E || !p.base.has(x) || !p.exp.has(x)) return false
        val u = p.exp * fn(F.LN, p.base)
        val l = end(u) ?: return false
        val b = end(p.base)
        val k = end(p.exp)
        if (b != null && k != null) t.add("the form alone decides nothing", null, "${s(b)}^{${s(k)}}")
        t.add("write it as a power of e", "f^{g}=e^{g ln(f)}", "${L(s(f))}=e^{${L(s(u))}}")
        LimitSteps(simplify(u), x, to, side, t).run(l, null, null)
        t.add("back to the power", null, "e^{${s(l)}}=${s(end)}")
        return true
    }

    private fun quotient(end: End): Boolean {
        var (n, d) = together(f)
        if (!d.has(x)) {
            // x·ln(x) is ln(x)/(1/x).
            val g = f as? Prod ?: return false
            val (zero, big) = g.factors.filter { it.has(x) }.partition { isZeroEnd(end(it)) }
            if (zero.isEmpty() || big.isEmpty() || big.any { end(it) !is End.Infinite }) return false
            val still = g.factors.filter { !it.has(x) }
            n = big.fold(still.fold(Num.ONE as Expr) { a, b -> a * b }) { a, b -> a * b }
            d = zero.fold(Num.ONE as Expr) { a, b -> a / b }
            t.add("the form alone decides nothing", null, "0×∞")
            t.add("write it as a fraction", "f g=\\f{f}{\\f{1}{g}}", "${s(f)}=\\f{${s(n)}}{${s(d)}}")
        }
        val a = end(n)
        val b = end(d)
        val zeros = isZeroEnd(a) && isZeroEnd(b)
        val giants = a is End.Infinite && b is End.Infinite
        if (!zeros && !giants) {
            if (a is End.At && b is End.Infinite) { t.add("something finite over something endless", null, "\\f{${s(a)}}{∞}=0"); return true }
            if (a is End.At && isZeroEnd(b) && end is End.Infinite) { t.add("something finite over something that vanishes", null, "\\f{${s(a)}}{0}  →  ${s(end)}"); return true }
            return false
        }
        val form = if (zeros) "\\f{0}{0}" else "\\f{∞}{∞}"
        t.add("the form alone decides nothing", null, "${L("\\f{${s(n)}}{${s(d)}}")}  →  $form")
        val p = coeffs(n, x)
        val q = coeffs(d, x)
        if (giants && p != null && q != null) {
            val X = Sym(x)
            val top = p.last() * pow(X, Num.of(p.size - 1L))
            val low = q.last() * pow(X, Num.of(q.size - 1L))
            t.add("only the highest powers count", null, "${L("\\f{${s(top)}}{${s(low)}}")}=${s(end)}")
            return true
        }
        if (zeros && p != null && q != null) {
            val r = cancel(n / d)
            if (valueAt(r, x, to) != null) { t.add("cancel what vanishes in both", null, "\\f{${s(n)}}{${s(d)}}=${s(r)}", "${L(s(r))}=${s(end)}"); return true }
        }
        return t.attempt { hospital(n, d, end, score(f)) } == true || leading(end)
    }

    private fun hospital(n0: Expr, d0: Expr, end: End, size: Int): Boolean? {
        var n = n0
        var d = d0
        for (turn in 1..4) {
            n = simplify(diff(n, x)); d = simplify(diff(d, x))
            if (score(n) + score(d) > size * 2 + 16 || isZero(d)) return null
            val q = simplify(n / d)
            val now = end(q) ?: return null
            if (!sameEnd(now, end)) return null
            val done = far == 0 && valueAt(q, x, to) != null
            val (a, b) = end(n) to end(d)
            val again = isZeroEnd(a) && isZeroEnd(b) || a is End.Infinite && b is End.Infinite
            t.add(if (turn == 1) "L'Hôpital: differentiate above and below" else "still undecided: again", "\\L{x}{a}{\\f{f}{g}}=\\L{x}{a}{\\f{f'}{g'}}",
                L("\\f{${s(n)}}{${s(d)}}") + if (done || !again) "=${s(end)}" else "")
            if (done || !again) return true
            val (p, r) = together(q)
            if (score(p) + score(r) < score(n) + score(d)) { n = p; d = r }
        }
        return null
    }

    private fun wave(end: End): Boolean {
        if (f.nodes().none { it is Fn && (it.f == F.SIN || it.f == F.COS) && it.has(x) && end(it.arg).let { l -> l is End.Infinite || l == null } }) return false
        t.add("sine and cosine stay between −1 and 1: the rest decides", null, "${L(s(f))}=${s(end)}")
        return true
    }

    /** Whatever is left: the first term of the expansion, or which part grows faster. */
    private fun leading(end: End): Boolean {
        val lead = try {
            val w = Sym("¤", positive = true)
            val g = plain(f.at(x, if (far > 0) pow(w, Num.MINUS) else if (far < 0) -pow(w, Num.MINUS) else if (side == Side.LEFT) to - w else to + w), w.name)
            val e = Expander(w, 6, null, false, ::constantSign, ::constantSign).of(g).terms.take(2)
            val back = if (far != 0) Num.of(far.toLong()) / Sym(x) else if (side == Side.LEFT) to - Sym(x) else Sym(x) - to
            e.joinToString("") { q -> s(simplify(q.c) * pow(back, q.e)).let { if (it.startsWith("−")) it else "+$it" } }.removePrefix("+")
        } catch (e: OutOfTime) { throw e } catch (_: MathError) { "" }
        if (lead.isNotEmpty()) t.add("the first terms of the expansion there", null, "${s(f)}=$lead+…", "${L(s(f))}=${s(end)}")
        else t.add("what grows faster decides", if (far != 0) "ln(x)<x^{a}<e^{x}<x!" else null, "${L(s(f))}=${s(end)}")
        return true
    }
}
