package dev.claudio.solve.edit

import dev.claudio.solve.cas.nodes
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Fn
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Pow
import dev.claudio.solve.math.Prod
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sum
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.isPositive
import dev.claudio.solve.math.split
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus
import java.math.BigInteger

/** Writes an expression the way one would on paper. */
object Show {
    fun row(e: Expr): Row = Row().also { it.expr(e) }

    private fun Row.put(t: String) = add(Glyph(t))
    private fun Row.digits(n: BigInteger) = n.toString().forEach { put(if (it == '-') "−" else "$it") }
    private fun Row.box(kind: BoxKind, vararg fill: Row.() -> Unit) =
        add(Box(kind, fill.map { f -> Row().also(f) }))
    private fun Row.paren(e: Expr) { put("("); expr(e); put(")") }

    private fun Row.expr(e: Expr) {
        if (e is Sum) {
            // A complex number in a sum is two terms of it: 1/2 + √3 − 2i, not 1/2 − 2i + √3.
            val terms = e.terms.flatMap { t ->
                if (t is Num && !t.isReal && !t.re.isZero) listOf(Num(t.re), Num(Rat.ZERO, t.im)) else listOf(t)
            }
            // (1+√5)/2 rather than 1/2 + √5/2.
            val d = e.terms.map { it.split().first }.let { ks -> if (e.isConst() && ks.all { it.isReal }) ks.map { it.re.d }.distinct().singleOrNull() else null }
            if (d != null && d != BigInteger.ONE) return box(BoxKind.FRAC, { expr(e * Num(Rat.of(d, BigInteger.ONE))) }, { digits(d) })
            positiveFirst(terms.sortedWith(order)).forEachIndexed { k, t ->
                val (neg, v) = t.unsigned()
                val flip = if (neg && k == 0) flippable(v) else null
                if (flip != null) return@forEachIndexed product(v, flip)
                if (neg) put("−") else if (k > 0) put("+")
                term(v)
            }
        } else {
            val (neg, v) = e.unsigned()
            val flip = if (neg) flippable(v) else null
            if (flip != null) return product(v, flip)
            if (neg) put("−")
            term(v)
        }
    }

    /** −(2a−1) is better said (1−2a): the bracket that takes the minus sign in, if that saves one. */
    private fun flippable(v: Expr): Sum? {
        val factors = (v as? Prod)?.factors ?: listOf(v)
        // −1/(x−1) is 1/(1−x).
        val sum = factors.filterIsInstance<Sum>().let { if (it.size > 1 || v is Sum) return null else it.singleOrNull() }
            ?: factors.filter { it is Pow && it.base is Sum && it.exp is Num && it.exp.isRealOne(-1) }.map { (it as Pow).base as Sum }.singleOrNull() ?: return null
        val minuses = sum.terms.count { it.unsigned().first }
        return sum.takeIf { minuses > 0 && sum.terms.size - minuses < minuses + 1 }
    }

    /** Highest power first; among constants plain numbers, then π and roots; imaginary things last. */
    private val order = compareBy<Expr>(
        { it.split().first.let { k -> !k.isReal && k.re.isZero } }, { -degree(it) }, { it !is Num }, { it.split().second.key.length }, { it.key },
    )

    /** 1−x² and b²−4ac rather than −x²+1; longer polynomials in one letter keep their order. */
    private fun positiveFirst(list: List<Expr>): List<Expr> {
        if (list.isEmpty() || !list[0].unsigned().first) return list
        // π−1, but −1+2i stays as complex numbers are written.
        if (list.all { it.isConst() }) return if (list.any { t -> t.nodes().any { it is Num && !it.isReal } }) list else list.indexOfFirst { !it.unsigned().first }.let { i -> if (i < 0) list else listOf(list[i]) + list.filterIndexed { k, _ -> k != i } }
        val letters = list.flatMap { it.symbols() }.distinct().size
        if (list.size > 2 && letters < 2) return list
        val i = list.indexOfFirst { t -> !t.unsigned().first && t.nodes().none { it is Sym && it.whole || it is Pow && it.exp is Num && !it.exp.re.isInt } }
        return if (i < 0) list else listOf(list[i]) + list.filterIndexed { k, _ -> k != i }
    }

    private fun degree(e: Expr): Double = when (e) {
        // The "any whole number" of periodic solutions comes last.
        is Sym -> if (e.whole) -1.0 else 1.0
        is Pow -> if (e.exp is Num && e.exp.isReal) degree(e.base) * e.exp.re.toDouble() else if (e.isConst()) 0.0 else 0.5
        is Prod -> e.factors.sumOf(::degree)
        is Sum -> e.terms.maxOf(::degree)
        is Fn -> if (e.isConst()) 0.0 else 0.4
        else -> 0.0
    }

    /** Letters, then brackets, then exponentials, then functions: x(x+1)eˣsin(x). */
    private fun rank(e: Expr): Int {
        val b = if (e is Pow) e.base else e
        return when {
            e.isConst() || b == Num.MINUS -> 0
            b is Sym -> 1
            b is Sum -> 2
            e is Pow && !(e.exp is Num) -> 3
            else -> 4
        }
    }

    /** Pulls the minus sign out front. */
    private fun Expr.unsigned(): Pair<Boolean, Expr> {
        val (k, _) = split()
        val neg = if (k.re.isZero) k.im.sign < 0 else k.im.isZero && k.re.sign < 0
        return if (neg) true to -this else false to this
    }

    /** Something without a leading minus sign. */
    private fun Row.term(e: Expr) {
        when (e) {
            is Num -> number(e)
            is Prod, is Pow -> product(e)
            is Sum -> paren(e)
            else -> atom(e)
        }
    }

    private fun Row.rat(r: Rat) {
        if (r.sign < 0) put("−")
        val m = r.abs()
        if (m.isInt) digits(m.n) else box(BoxKind.FRAC, { digits(m.n) }, { digits(m.d) })
    }

    private fun Row.number(n: Num) {
        if (n.isReal) return rat(n.re)
        if (!n.re.isZero) {
            rat(n.re)
            put(if (n.im.sign < 0) "−" else "+")
        }
        val m = n.im.abs()
        if (m.isInt) { if (!m.isOne) digits(m.n); put("i") }
        else box(BoxKind.FRAC, { if (!m.n.equals(BigInteger.ONE)) digits(m.n); put("i") }, { digits(m.d) })
    }

    private fun Row.product(e: Expr, flip: Sum? = null) {
        val (k, rest) = e.split()
        val factors = if (rest is Prod) rest.factors else listOf(rest)
        val (below, above) = factors.partition { it is Pow && (it.base != E && it.exp is Num && it.exp.isReal && it.exp.re.sign < 0 || it.base is Num && it !== e && it.exp !is Num && it.exp.unsigned().first) }
        val pureNumber = k.isReal || k.re.isZero
        val mag = if (k.isReal) k.re else if (k.re.isZero) k.im else Rat.ONE
        val down = below.map { (it as Pow).let { p -> if (p.exp.let { x -> x is Num && x.isRealOne(-1) }) (if (p.base === flip) -p.base else p.base) else Power(p.base, -p.exp) } }
        val top: Row.() -> Unit = {
            if (!pureNumber) paren(k)
            else if (mag.n != BigInteger.ONE) digits(mag.n)
            // j goes right after the number, as engineers write it: 2jπ, jωt.
            if (pureNumber && !k.isReal) put("i")
            if (isEmpty && above.size == 1 && above[0] is Sum && (down.isNotEmpty() || !mag.isInt)) expr(if (above[0] === flip) -above[0] else above[0])
            else factors(above, flip)
            if (isEmpty) put("1")
        }
        if (down.isEmpty() && mag.isInt) top()
        else box(BoxKind.FRAC, top, {
            if (!mag.isInt) digits(mag.d)
            if (down.size == 1 && isEmpty && down[0] is Expr) expr(down[0] as Expr)
            else down.forEach { d ->
                if (d is Power) { gap(d.base); power(d.base, d.exp) } else factor(d as Expr)
            }
        })
    }

    private class Power(val base: Expr, val exp: Expr)
    private fun Num.isRealOne(v: Long) = isReal && re == Rat.of(v)

    /** Roots of the same index share one root sign: √2·√3 is written √6. */
    private fun Row.factors(list: List<Expr>, flip: Sum? = null) {
        val (roots, others) = list.partition { it is Pow && it.base is Num && it.base.isReal && it.base.re.isInt && it.exp is Num && it.exp.isReal && !it.exp.re.isInt }
        roots.groupBy { ((it as Pow).exp as Num).re.d }.toSortedMap().forEach { (d, group) ->
            val under = group.fold(BigInteger.ONE) { p, f -> (f as Pow).let { p * (it.base as Num).re.n.pow((it.exp as Num).re.n.toInt()) } }
            if (d == BigInteger.TWO) box(BoxKind.SQRT, { digits(under) }) else box(BoxKind.ROOT, { digits(d) }, { digits(under) })
        }
        others.sortedWith(compareBy({ rank(it) }, { if (it is Sum) it.terms.size else 0 }, { if (it is Sum) size(it) else 0.0 }, { it.key })).forEach { if (it === flip) paren(-it) else factor(it) }
    }

    /** n(n+1)(2n+1): the plainest bracket first. */
    private fun size(e: Sum): Double = e.terms.minBy { -degree(it) }.split().first.let { if (it.isReal) it.re.abs().toDouble() else 0.0 }

    /** A dot where two things would otherwise read as one: 2·3ˣ, not 23ˣ. */
    private fun Row.gap(next: Expr) {
        val startsWithDigit = next is Num || next is Pow && next.base is Num && next.base.isReal && next.base.re.sign > 0 && (next.exp as? Num)?.re != Rat.HALF
        if (!isEmpty && startsWithDigit) put("×")
    }

    private fun Row.factor(e: Expr) {
        gap(e)
        when (e) {
            is Sum -> paren(e)
            is Pow -> power(e.base, e.exp)
            else -> atom(e)
        }
    }

    private fun Row.power(b: Expr, e: Expr) {
        if (e is Num && e.isReal && !e.re.isInt && b != E && !b.isPositive()) {
            // √(x³) is not x√x when x is negative: take the whole powers out, never put them in.
            val whole = Rat.of(e.re.floor(), BigInteger.ONE)
            val rest = e.re - whole
            if (!whole.isZero) { power(b, Num(whole)); return power(b, Num(rest)) }
            if (rest.n != BigInteger.ONE) {
                if (b is Sym || b is Fn) atom(b) else paren(b)
                return box(BoxKind.SUP, { rat(rest) })
            }
        }
        if (e is Num && e.isReal && !e.re.isInt && b != E) {
            val inner: Row.() -> Unit = { if (e.re.n == BigInteger.ONE) expr(b) else power(b, Num(Rat.of(e.re.n, BigInteger.ONE))) }
            return if (e.re.d == BigInteger.TWO) box(BoxKind.SQRT, inner) else box(BoxKind.ROOT, { digits(e.re.d) }, inner)
        }
        // sin²(x), not sin(x)².
        if (b is Fn && b.f.ordinal <= F.TANH.ordinal && e is Num && e.isReal && e.re.sign > 0 && !e.isOne) {
            put(b.f.label)
            box(BoxKind.SUP, { expr(e) })
            return paren(b.arg)
        }
        // ln²|x|: written after the bars, the square would belong to them.
        if (b is Fn && b.arg is Fn && b.arg.f == F.ABS && b.f !in listOf(F.ABS, F.FACT, F.RE, F.IM) && !(e is Num && e.isOne)) {
            if (e !is Num || e.re.sign <= 0) { paren(b); box(BoxKind.SUP, { expr(e) }); return }
            put(b.f.label)
            box(BoxKind.SUP, { expr(e) })
            return atom(b.arg)
        }
        if (b is Sum || b is Prod || b is Pow || b is Num && !(b.isReal && b.re.isInt && b.re.sign > 0)) paren(b) else atom(b)
        if (!(e is Num && e.isOne)) box(BoxKind.SUP, { expr(e) })
    }

    private fun Row.atom(e: Expr) {
        when (e) {
            is Num -> number(e)
            is Sym -> put(e.name)
            Pi -> put("π")
            E -> put("e")
            is Fn -> when (e.f) {
                F.ABS -> box(BoxKind.ABS, { expr(e.arg) })
                F.FACT -> { if (e.arg is Sym) put(e.arg.name) else paren(e.arg); put("!") }
                F.RE -> { put("Re"); paren(e.arg) }
                F.IM -> { put("Im"); paren(e.arg) }
                else -> {
                    put(e.f.label)
                    if (e.arg is Fn && e.arg.f == F.ABS) atom(e.arg) else paren(e.arg)
                }
            }
            is Sum -> paren(e)
            is Prod, is Pow -> product(e)
            is Mat -> add(Box(BoxKind.MATRIX, e.cells.map { c -> Row().also { it.expr(c) } }, e.cols))
        }
    }
}
