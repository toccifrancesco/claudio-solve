package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Ints
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Rat
import java.math.BigInteger

/** Polynomial with rational coefficients, lowest power first, no zero on top. */
class Poly(coeffs: List<Rat>) {
    val c: List<Rat> = coeffs.dropLastWhile { it.isZero }
    val degree get() = c.size - 1
    val isZero get() = c.isEmpty()
    val lead get() = c.last()
    operator fun get(k: Int) = c.getOrElse(k) { Rat.ZERO }

    operator fun plus(o: Poly) = Poly(List(maxOf(c.size, o.c.size)) { this[it] + o[it] })
    operator fun minus(o: Poly) = Poly(List(maxOf(c.size, o.c.size)) { this[it] - o[it] })
    operator fun times(o: Poly): Poly {
        if (isZero || o.isZero) return Poly(emptyList())
        val out = MutableList(c.size + o.c.size - 1) { Rat.ZERO }
        c.forEachIndexed { i, a -> o.c.forEachIndexed { j, b -> out[i + j] += a * b } }
        return Poly(out)
    }
    fun scale(k: Rat) = Poly(c.map { it * k })
    fun monic() = if (isZero) this else scale(lead.inverse())
    fun pow(k: Int) = (1..k).fold(ONE) { acc, _ -> acc * this }

    /** (quotient, remainder) */
    fun divide(d: Poly): Pair<Poly, Poly> {
        val r = c.toMutableList()
        if (degree < d.degree) return Poly(emptyList()) to this
        val q = MutableList(degree - d.degree + 1) { Rat.ZERO }
        for (i in q.indices.reversed()) {
            val k = r[i + d.degree] / d.lead
            q[i] = k
            if (!k.isZero) d.c.forEachIndexed { j, a -> r[i + j] -= k * a }
        }
        return Poly(q) to Poly(r)
    }
    fun gcd(o: Poly): Poly {
        var a = this
        var b = o
        while (!b.isZero) { val r = a.divide(b).second; a = b; b = if (r.isZero) r else r.monic() }
        return a.monic()
    }
    fun derivative() = Poly(c.drop(1).mapIndexed { k, a -> a * Rat.of(k + 1L) })
    fun at(x: Rat) = c.foldRight(Rat.ZERO) { a, acc -> acc * x + a }
    fun expr(x: Expr) = fromCoeffs(c.map { Num(it) }, x)

    /** Factors with multiplicity, each monic, and the number in front. Split over the rationals as far as roots and even quartics go. */
    fun factor(): Pair<Rat, List<Pair<Poly, Int>>> {
        if (degree < 1) return (if (isZero) Rat.ZERO else lead) to emptyList()
        val out = mutableListOf<Pair<Poly, Int>>()
        // Yun: separate by multiplicity first.
        var f = monic()
        var g = f.gcd(f.derivative())
        var w = f.divide(g).first
        var k = 1
        while (w.degree > 0) {
            val y = w.gcd(g)
            val z = w.divide(y).first
            if (z.degree > 0) z.split().forEach { out += it to k }
            w = y
            g = g.divide(y).first
            k++
        }
        return lead to out.sortedWith(compareBy({ it.first.degree }, { it.first[0].abs() }, { it.first[0] }))
    }

    private fun split(): List<Poly> {
        var rest = monic()
        val out = mutableListOf<Poly>()
        rest.rationalRoots().forEach { r ->
            val l = Poly(listOf(-r, Rat.ONE))
            out += l
            rest = rest.divide(l).first
        }
        if (rest.degree == 4) rest.splitQuartic()?.let { (a, b) -> return out + a + b }
        if (rest.degree > 0) out += rest
        return out
    }

    /** x⁴+px²+q = (x²+ax+b)(x²−ax+b) or (x²+m)(x²+n) with rational numbers. */
    private fun splitQuartic(): Pair<Poly, Poly>? {
        if (!this[1].isZero || !this[3].isZero) return null
        val p = this[2]
        val q = this[0]
        root(p * p - Rat.of(4) * q)?.let { d ->
            return Poly(listOf((p - d) * Rat.HALF, Rat.ZERO, Rat.ONE)) to Poly(listOf((p + d) * Rat.HALF, Rat.ZERO, Rat.ONE))
        }
        val b = root(q) ?: return null
        for (s in listOf(b, -b)) root(s * Rat.of(2) - p)?.let { a ->
            return Poly(listOf(s, a, Rat.ONE)) to Poly(listOf(s, -a, Rat.ONE))
        }
        return null
    }

    private fun root(r: Rat): Rat? {
        if (r.sign < 0) return null
        return Rat.of(Ints.root(r.n, 2) ?: return null, Ints.root(r.d, 2) ?: return null)
    }

    private fun rationalRoots(): List<Rat> {
        if (degree == 1) return listOf(-c[0] / c[1])
        val out = mutableListOf<Rat>()
        if (c[0].isZero) out += Rat.ZERO
        val low = c.first { !it.isZero }
        val l = c.fold(BigInteger.ONE) { acc, a -> acc / acc.gcd(a.d) * a.d }
        val ps = divisors((low * Rat.of(l, BigInteger.ONE)).n) ?: return out
        val qs = divisors((lead * Rat.of(l, BigInteger.ONE)).n) ?: return out
        if (ps.size.toLong() * qs.size > 4000) return out
        val tried = HashSet<Rat>()
        for (q in qs) for (p in ps) {
            val r = Rat.of(p, q)
            if (!tried.add(r)) continue
            if (at(r).isZero) out += r
            if (at(-r).isZero) out += -r
            if (out.size == degree) return out
        }
        return out
    }

    private fun divisors(n: BigInteger): List<BigInteger>? {
        if (n.bitLength() > 60) return null
        return Ints.factor(n).fold(listOf(BigInteger.ONE)) { acc, (p, k) -> acc.flatMap { d -> (0..k).map { d * p.pow(it) } } }
    }

    /** For polynomials with no formula. */
    fun numericRoots(): List<Cx> = polyRoots(monic().c.map { Cx(it.toDouble()) })

    companion object {
        val ONE = Poly(listOf(Rat.ONE))
        fun of(e: Expr, x: String): Poly? =
            coeffs(e, x)?.map { (it as? Num)?.takeIf { n -> n.isReal }?.re ?: return null }?.let(::Poly)
    }
}

/** All complex roots at once (Durand–Kerner); coefficients lowest power first. */
fun polyRoots(coefficients: List<Cx>): List<Cx> {
    val a = coefficients.map { it / coefficients.last() }
    val n = a.size - 1
    val radius = 1 + (a.dropLast(1).maxOfOrNull { it.mod } ?: 0.0)
    fun f(z: Cx) = a.foldRight(Cx.ZERO) { k, acc -> acc * z + k }
    var z = List(n) { k -> (Cx(0.0, 2 * Math.PI * k / n + 0.4).exp()) * Cx(minOf(radius, 3.0)) }
    for (turn in 0 until 500) {
        var moved = 0.0
        val next = z.toMutableList()
        for (i in 0 until n) {
            var d = Cx.ONE
            for (j in 0 until n) if (j != i) d *= next[i] - next[j]
            val step = f(next[i]) / d
            next[i] = next[i] - step
            moved = maxOf(moved, step.mod)
        }
        z = next
        if (moved < 1e-15 * radius) break
    }
    return z.map { if (kotlin.math.abs(it.im) < 1e-10 * (1 + it.mod)) Cx(it.re) else it }
        .sortedWith(compareBy({ !it.isReal }, { it.re }, { it.im }))
}

/** Product of its factors over the rationals, or null when nothing splits. */
fun factored(e: Expr): Expr? {
    val x = e.symbols().singleOrNull() ?: return null
    val p = Poly.of(e, x) ?: return null
    val (k, fs) = p.factor()
    if (fs.size < 2 && fs.all { it.second == 1 }) return null
    // Whole coefficients: (2x−1) reads better than 2(x−1/2).
    var front = k
    val parts = fs.map { (f, m) ->
        val l = f.c.fold(BigInteger.ONE) { acc, a -> acc / acc.gcd(a.d) * a.d }
        front = front / Rat.of(l.pow(m), BigInteger.ONE)
        dev.claudio.solve.math.pow(f.scale(Rat.of(l, BigInteger.ONE)).expr(dev.claudio.solve.math.Sym(x)), Num.of(m.toLong()))
    }
    return dev.claudio.solve.math.prod(listOf<Expr>(Num(front)) + parts)
}
