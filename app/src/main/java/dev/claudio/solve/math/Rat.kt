package dev.claudio.solve.math

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/** Anything the user should read instead of a result: "DIVISION BY ZERO", "SYNTAX"... */
open class MathError(message: String) : Exception(message)

/** The expression still has an empty box or a dangling operator: not wrong, just not finished. */
class Unfinished : MathError("UNFINISHED")

/** Exact fraction in lowest terms, denominator always positive. */
class Rat private constructor(val n: BigInteger, val d: BigInteger) : Comparable<Rat> {
    val isZero get() = n.signum() == 0
    val isInt get() = d == BigInteger.ONE
    val isOne get() = isInt && n == BigInteger.ONE
    val sign get() = n.signum()

    operator fun plus(o: Rat) = of(n * o.d + o.n * d, d * o.d)
    operator fun minus(o: Rat) = of(n * o.d - o.n * d, d * o.d)
    operator fun times(o: Rat) = of(n * o.n, d * o.d)
    operator fun div(o: Rat): Rat {
        if (o.isZero) throw MathError("DIVISION BY ZERO")
        return of(n * o.d, d * o.n)
    }
    operator fun unaryMinus() = Rat(n.negate(), d)
    fun abs() = if (sign < 0) -this else this
    fun inverse() = ONE / this
    fun pow(k: Int): Rat = if (k >= 0) Rat(n.pow(k), d.pow(k)) else inverse().pow(-k)

    /** Largest integer not above this. */
    fun floor(): BigInteger = n.divideAndRemainder(d).let { (q, r) -> if (r.signum() < 0) q - BigInteger.ONE else q }

    fun intOrNull(): Int? = if (isInt && n.bitLength() < 31) n.toInt() else null
    fun decimal(mc: MathContext): BigDecimal = BigDecimal(n).divide(BigDecimal(d), mc)
    fun toDouble(): Double = decimal(MathContext.DECIMAL64).toDouble()

    override fun compareTo(other: Rat) = (n * other.d).compareTo(other.n * d)
    override fun equals(other: Any?) = other is Rat && n == other.n && d == other.d
    override fun hashCode() = n.hashCode() * 31 + d.hashCode()
    override fun toString() = if (isInt) "$n" else "$n/$d"

    companion object {
        val ZERO = Rat(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Rat(BigInteger.ONE, BigInteger.ONE)
        val HALF = Rat(BigInteger.ONE, BigInteger.TWO)

        fun of(n: BigInteger, d: BigInteger): Rat {
            if (d.signum() == 0) throw MathError("DIVISION BY ZERO")
            val g = n.gcd(d).let { if (d.signum() < 0) it.negate() else it }
            return if (g == BigInteger.ONE) Rat(n, d) else Rat(n / g, d / g)
        }
        fun of(n: Long, d: Long = 1) = of(BigInteger.valueOf(n), BigInteger.valueOf(d))
        fun of(x: BigDecimal): Rat =
            if (x.scale() <= 0) Rat(x.toBigIntegerExact(), BigInteger.ONE)
            else of(x.unscaledValue(), BigInteger.TEN.pow(x.scale()))
    }
}

object Ints {
    /**
     * Prime factors with their exponents. Past the trial-division limit whatever is left counts as
     * one prime, after checking that it isn't a perfect power: good enough to simplify radicals.
     */
    fun factor(value: BigInteger): List<Pair<BigInteger, Int>> {
        var n = value.abs()
        if (n <= BigInteger.ONE) return emptyList()
        if (n.bitLength() > 400) return listOf(n to 1)
        val out = mutableListOf<Pair<BigInteger, Int>>()
        var p = 2L
        while (p < 20_000) {
            val bp = BigInteger.valueOf(p)
            if (bp * bp > n) break
            var k = 0
            while (true) {
                val (q, r) = n.divideAndRemainder(bp)
                if (r.signum() != 0) break
                n = q; k++
            }
            if (k > 0) out += bp to k
            p += if (p == 2L) 1 else 2
        }
        if (n > BigInteger.ONE) {
            val power = listOf(2, 3, 5, 7).firstNotNullOfOrNull { k -> root(n, k)?.let { it to k } }
            out += power ?: (n to 1)
        }
        return out
    }

    /** The exact integer k-th root, or null. */
    fun root(n: BigInteger, k: Int): BigInteger? {
        if (n.signum() < 0) return null
        if (k == 2) return n.sqrt().takeIf { it * it == n }
        var lo = BigInteger.ZERO
        var hi = BigInteger.ONE.shiftLeft(n.bitLength() / k + 1)
        while (lo <= hi) {
            val mid = (lo + hi).shiftRight(1)
            val c = mid.pow(k).compareTo(n)
            if (c == 0) return mid
            if (c < 0) lo = mid + BigInteger.ONE else hi = mid - BigInteger.ONE
        }
        return null
    }
}
