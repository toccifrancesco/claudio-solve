package dev.claudio.solve.cas

import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** Everything cancelled as far as the expansion went: it has to go further. */
internal class NeedMore : MathError("NO FORMULA FOUND")
/** e^(1/x) at 0: infinitely many negative powers. */
internal class Essential : MathError("ESSENTIAL SINGULARITY HERE")
/** ln(x), √x or |x| at 0: no series in whole powers. */
internal class NotSmooth : MathError("NO TAYLOR SERIES AT THIS POINT")

/** c·w^e */
internal class Term(val e: Expr, val c: Expr)

/** Terms by rising power, then O(w^[order]); null when nothing was left out. */
internal class Series(val terms: List<Term>, val order: Expr?) {
    val isZero get() = terms.isEmpty() && order == null
    fun at(e: Expr): Expr = terms.firstOrNull { it.e == e }?.c ?: Num.ZERO
}

/**
 * Expands expressions in powers of [w] → 0, keeping terms up to [reach] powers past the first. [w] comes from the
 * positive side unless [both], where things that differ on the two sides are refused. [logW] is what ln(w) is written as.
 * [sign] tells the sign of an exponent, [eventually] that of a coefficient. Expects what [plain] returns.
 */
internal class Expander(
    private val w: Sym, private val reach: Int, private val logW: Expr?, private val both: Boolean,
    private val sign: (Expr) -> Int, private val eventually: (Expr) -> Int,
) {
    private val R = Num.of(reach.toLong())

    private fun less(a: Expr, b: Expr) = sign(a - b) < 0
    private fun lower(a: Expr?, b: Expr?): Expr? = if (a == null) b else if (b == null || less(a, b)) a else b
    private fun clean(c: Expr): Expr = (if (c is Num) c else expand(c)).let { if (isZero(it)) Num.ZERO else it }

    private fun make(terms: List<Term>, order: Expr?): Series {
        val groups = LinkedHashMap<Expr, MutableList<Expr>>()
        terms.forEach { groups.getOrPut(it.e) { mutableListOf() } += it.c }
        val sorted = groups.keys.sortedWith { a, b -> if (a == b) 0 else sign(a - b) }
        val out = ArrayList<Term>()
        var end = order
        for (e in sorted) {
            if (order != null && !less(e, order)) break
            if (out.isNotEmpty() && !less(e, out[0].e + R)) { end = lower(order, out[0].e + R); break }
            val c = clean(sum(groups.getValue(e)))
            if (c is Num && c.isZero) continue
            // ln4/ln2 and 2 are the same power.
            if (out.isNotEmpty() && sign(e - out.last().e) == 0) out[out.lastIndex] = Term(out.last().e, clean(out.last().c + c))
            else out += Term(e, c)
        }
        return Series(out, end)
    }

    private fun const(c: Expr) = make(listOf(Term(Num.ZERO, c)), null)
    private fun add(a: Series, b: Series) = make(a.terms + b.terms, lower(a.order, b.order))
    private fun scale(a: Series, c: Expr) = make(a.terms.map { Term(it.e, c * it.c) }, a.order)
    private fun start(a: Series): Expr = a.terms.firstOrNull()?.e ?: a.order!!

    private fun mul(a: Series, b: Series): Series {
        if (a.isZero || b.isZero) return Series(emptyList(), null)
        val order = lower(a.order?.let { it + start(b) }, b.order?.let { it + start(a) })
        return make(a.terms.flatMap { p -> b.terms.map { q -> Term(p.e + q.e, prod(listOf(p.c, q.c))) } }, order)
    }

    /** Σ c(k)·d^k for a [d] that goes to zero. */
    private fun powers(d: Series, c: (Int) -> Expr): Series {
        var out = const(c(0))
        if (d.isZero) return out
        val step = start(d)
        if (sign(step) <= 0) throw NeedMore()
        var p = const(Num.ONE)
        var k = 1
        while (true) {
            val reached = step * Num.of(k.toLong())
            if (k > 80 || !less(reached, R)) return make(out.terms, lower(out.order, reached))
            p = mul(p, d)
            val f = c(k)
            if (!(f is Num && f.isZero)) out = add(out, scale(p, f))
            if (p.terms.isEmpty()) return out
            k++
        }
    }

    /** The constant part, and the rest, which goes to zero. */
    private fun around(a: Series): Pair<Expr, Series> {
        if (a.terms.isNotEmpty() && sign(a.terms[0].e) < 0) throw Essential()
        if (a.order != null && sign(a.order) <= 0) throw NeedMore()
        val zero = a.terms.filter { sign(it.e) == 0 }
        return sum(zero.map { it.c }) to Series(a.terms.filter { it !in zero }, a.order)
    }

    /** a = c·w^e·(1+d) */
    private fun lead(a: Series): Pair<Term, Series> {
        val t = a.terms.firstOrNull() ?: if (a.order == null) throw MathError("DIVISION BY ZERO") else throw NeedMore()
        return t to Series(a.terms.drop(1).map { Term(it.e - t.e, it.c / t.c) }, a.order?.let { it - t.e })
    }

    private fun power(a: Series, r: Expr): Series {
        if (a.isZero && sign(r) > 0) return a
        val n = (r as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
        if (n != null && n in 1..4) return (2..n).fold(a) { acc, _ -> mul(acc, a) }
        val (t, d) = lead(a)
        if (both && n == null && sign(t.e) != 0) throw NotSmooth()
        val front = Series(listOf(Term(t.e * r, pow(t.c, r))), null)
        var b: Expr = Num.ONE
        return mul(front, powers(d) { k -> if (k > 0) b = b * (r - Num.of(k - 1L)) / Num.of(k.toLong()); b })
    }

    private fun factorial(k: Int) = (2..k).fold(Rat.ONE) { a, i -> a * Rat.of(i.toLong()) }
    private fun exp(a: Series): Series = around(a).let { (c, d) -> scale(powers(d) { Num(factorial(it).inverse()) }, pow(E, c)) }
    private fun sine(d: Series) = powers(d) { k -> if (k % 2 == 0) Num.ZERO else Num(factorial(k).inverse() * Rat.of(if (k % 4 == 1) 1L else -1L)) }
    private fun cosine(d: Series) = powers(d) { k -> if (k % 2 == 1) Num.ZERO else Num(factorial(k).inverse() * Rat.of(if (k % 4 == 0) 1L else -1L)) }

    private fun ln(a: Series): Series {
        val (t, d) = lead(a)
        val front = if (sign(t.e) == 0) fn(F.LN, t.c) else fn(F.LN, t.c) + t.e * (logW ?: throw NotSmooth())
        return add(const(front), powers(d) { k -> if (k == 0) Num.ZERO else Num.of(if (k % 2 == 1) 1L else -1L, k.toLong()) })
    }

    private fun atan(a: Series): Series {
        if (a.isZero) return a
        if (a.terms.isEmpty()) throw NeedMore()
        if (sign(a.terms[0].e) < 0) {
            if (both) throw NotSmooth()
            return add(const(Num.of(eventually(a.terms[0].c).toLong(), 2) * Pi), scale(atan(power(a, Num.MINUS)), Num.MINUS))
        }
        val (c, d) = around(a)
        // atan(c+d) = atan(c) + atan(d/(1+c²+cd))
        val small = if (d.isZero) d else mul(d, power(add(const(Num.ONE + c * c), scale(d, c)), Num.MINUS))
        return add(const(fn(F.ATAN, c)), powers(small) { k -> if (k % 2 == 0) Num.ZERO else Num.of(if (k % 4 == 1) 1L else -1L, k.toLong()) })
    }

    fun of(e: Expr): Series = when {
        !e.has(w.name) -> const(e)
        e is Sym -> Series(listOf(Term(Num.ONE, Num.ONE)), null)
        e is Sum -> e.terms.map(::of).reduce(::add)
        e is Prod -> e.factors.map(::of).reduce(::mul)
        e is Pow && !e.exp.has(w.name) -> power(of(e.base), e.exp)
        e is Pow && e.base == E -> exp(of(e.exp))
        e is Pow -> exp(mul(of(e.exp), ln(of(e.base))))
        e is Fn -> {
            val a = of(e.arg)
            when (e.f) {
                F.SIN -> around(a).let { (c, d) -> add(scale(cosine(d), fn(F.SIN, c)), scale(sine(d), fn(F.COS, c))) }
                F.COS -> around(a).let { (c, d) -> add(scale(cosine(d), fn(F.COS, c)), scale(sine(d), -fn(F.SIN, c))) }
                F.LN -> ln(a)
                F.ATAN -> atan(a)
                F.ABS -> if (a.isZero) a else {
                    val t = a.terms.firstOrNull() ?: throw NeedMore()
                    if (both && sign(t.e) != 0) throw NotSmooth()
                    if (eventually(t.c) < 0) scale(a, Num.MINUS) else a
                }
                else -> throw MathError("NO FORMULA FOUND FOR ${e.f.label.uppercase()}")
            }
        }
        else -> throw MathError("NEEDS A NUMBER, NOT A VECTOR")
    }
}

/** The same thing with only powers of e, ln, sin, cos, atan and | |, where [x] is involved. */
internal fun plain(e: Expr, x: String): Expr {
    if (!e.has(x)) return e
    val k = e.children { plain(it, x) }
    if (k is Pow && k.exp.has(x) && k.base != E) return pow(E, k.exp * fn(F.LN, k.base))
    if (k !is Fn) return k
    val u = k.arg
    val one = Num.ONE
    fun up() = pow(E, u)
    fun down() = pow(E, -u)
    return when (k.f) {
        F.TAN -> fn(F.SIN, u) / fn(F.COS, u)
        F.SINH -> (up() - down()) / Num.TWO
        F.COSH -> (up() + down()) / Num.TWO
        F.TANH -> (up() - down()) / (up() + down())
        F.ASIN -> Num.TWO * fn(F.ATAN, u / (one + sqrt(one - u * u)))
        F.ACOS -> Pi / Num.TWO - Num.TWO * fn(F.ATAN, u / (one + sqrt(one - u * u)))
        F.ASINH -> fn(F.LN, u + sqrt(u * u + one))
        F.ACOSH -> fn(F.LN, u + sqrt(u * u - one))
        F.ATANH -> (fn(F.LN, one + u) - fn(F.LN, one - u)) / Num.TWO
        else -> k
    }
}

/** Sign of a number that is known to be real; anything else is refused. */
internal fun constantSign(e: Expr): Int {
    if (e is Num && e.isReal) return e.re.sign
    if (isZero(e)) return 0
    if (e.symbols().isNotEmpty()) return if (e.isPositiveForm()) 1 else if ((-e).isPositiveForm()) -1 else throw NoSign(e)
    val v = e.numeric0()
    if (Math.abs(v.im) > 1e-9 * v.mod) throw NoSign(e)
    return if (v.re > 0) 1 else -1
}

/** The answer hangs on the sign of [about], which holds letters. */
internal class NoSign(val about: Expr) : MathError("DEPENDS ON THE SIGN OF ${s(about)}")

/**
 * The terms of f around x = a, by rising power of (x−a), all those up to [upTo] included.
 * Negative powers come out where f has a pole.
 */
internal fun expandAround(f: Expr, x: String, a: Expr, upTo: Int): Series {
    val w = Sym("¤")
    val g = plain(f.at(x, a + w), w.name)
    var last: MathError = NeedMore()
    var reach = maxOf(upTo + 2, 3)
    while (reach <= maxOf(4 * upTo, 0) + 48) {
        try {
            val r = Expander(w, reach, null, true, ::constantSign, ::constantSign).of(g)
            val order = r.order
            if (order == null || constantSign(order - Num.of(upTo.toLong())) > 0) return Series(r.terms.filter { constantSign(it.e - Num.of(upTo.toLong())) <= 0 }, r.order)
        } catch (e: NeedMore) { last = e }
        reach = reach * 3 / 2 + 1
    }
    throw last
}

/** f as a polynomial in (x−a), its terms by rising power. */
class Expansion(val terms: List<Pair<Int, Expr>>, val exact: Boolean) {
    val lowest get() = terms.firstOrNull()?.first ?: 0
}

fun taylor(f: Expr, x: String, a: Expr, n: Int): Expansion {
    if (!f.has(x)) return Expansion(if (isZero(f)) emptyList() else listOf(0 to f), true)
    val r = expandAround(f, x, a, n)
    return Expansion(r.terms.map { t -> ((t.e as? Num)?.re?.intOrNull() ?: throw NotSmooth()) to simplify(t.c) }, r.order == null)
}
