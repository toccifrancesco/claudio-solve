package dev.claudio.solve.code

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/** IEEE 754 binary formats: one sign bit, [exp] bits of exponent, [frac] of fraction. */
enum class Format(val exp: Int, val frac: Int) {
    HALF(5, 10), SINGLE(8, 23), DOUBLE(11, 52);

    val bits get() = 1 + exp + frac
    val bias get() = (1 shl exp - 1) - 1
    private val top get() = (1 shl exp) - 1

    fun negative(p: BigInteger) = p.testBit(bits - 1)
    fun exponent(p: BigInteger) = p.shiftRight(frac).toInt() and top
    fun fraction(p: BigInteger): BigInteger = p.mod(BigInteger.ONE.shiftLeft(frac))
    val infinity: BigInteger get() = BigInteger.valueOf(top.toLong()).shiftLeft(frac)
    /** The quiet one everybody uses: only the first bit of the fraction. */
    val nan: BigInteger get() = infinity.setBit(frac - 1)
    fun minus(p: BigInteger): BigInteger = p.flipBit(bits - 1)

    fun kind(p: BigInteger): String {
        val e = exponent(p); val none = fraction(p).signum() == 0
        return when { e == top -> if (none) "INFINITY" else "NOT A NUMBER"; e == 0 -> if (none) "ZERO" else "SUBNORMAL"; else -> "NORMAL" }
    }

    /** The nearest one to [x]; halfway between two, the one that ends in 0. */
    fun encode(x: BigDecimal): BigInteger {
        val sign = if (x.signum() < 0) BigInteger.ONE.shiftLeft(bits - 1) else BigInteger.ZERO
        if (x.signum() == 0) return sign
        // Far out of reach either way: nothing to work out, and no numbers with a billion digits.
        val size = x.precision().toLong() - x.scale()
        if (size > 400) return sign + infinity
        if (size < -400) return sign
        val a = x.abs()
        val n = if (a.scale() > 0) a.unscaledValue() else a.toBigIntegerExact()
        val d = if (a.scale() > 0) BigInteger.TEN.pow(a.scale()) else BigInteger.ONE
        // 2^e ≤ a < 2^(e+1)
        var e = n.bitLength() - d.bitLength()
        fun atLeast(k: Int) = if (k >= 0) n >= d.shiftLeft(k) else n.shiftLeft(-k) >= d
        if (!atLeast(e)) e-- else if (atLeast(e + 1)) e++
        val unit = maxOf(e, 1 - bias) - frac
        val (q, r) = (if (unit >= 0) n.divideAndRemainder(d.shiftLeft(unit)) else n.shiftLeft(-unit).divideAndRemainder(d)).let { it[0] to it[1] }
        val half = r.shiftLeft(1).compareTo(if (unit >= 0) d.shiftLeft(unit) else d)
        val m = if (half > 0 || half == 0 && q.testBit(0)) q + BigInteger.ONE else q
        // A carry out of the fraction lands in the exponent by itself, up to infinity.
        val p = m + BigInteger.valueOf((maxOf(e, 1 - bias) + bias - 1).toLong()).shiftLeft(frac)
        return sign + p.min(infinity)
    }

    /** The exact value; null for infinity and what is not a number. */
    fun decode(p: BigInteger): BigDecimal? {
        val e = exponent(p)
        if (e == top) return null
        val m = if (e == 0) fraction(p) else fraction(p).setBit(frac)
        val unit = maxOf(e, 1) - bias - frac
        val v = if (unit >= 0) BigDecimal(m.shiftLeft(unit)) else BigDecimal(m * BigInteger.valueOf(5).pow(-unit), -unit)
        return (if (negative(p)) v.negate() else v).let { if (it.signum() == 0) BigDecimal.ZERO else it.stripTrailingZeros() }
    }

    /** The fewest digits that lead back to the same bits. */
    fun shortest(p: BigInteger): String {
        val v = decode(p) ?: return if (kind(p) == "INFINITY") (if (negative(p)) "−∞" else "∞") else "NaN"
        if (v.signum() == 0) return if (negative(p)) "−0" else "0"
        return plain((1..17).asSequence().flatMap { k ->
            // Just above a power of two the nearest short number may miss, and its neighbour not.
            listOf(RoundingMode.HALF_EVEN, RoundingMode.CEILING, RoundingMode.FLOOR).map { v.round(MathContext(k, it)) }
        }.firstOrNull { encode(it) == p } ?: v)
    }

    /** How far the next number up is. */
    fun gap(p: BigInteger): BigDecimal? = if (exponent(p) == top) null else (maxOf(exponent(p), 1) - bias - frac).let { u -> if (u >= 0) BigDecimal(BigInteger.ONE.shiftLeft(u)) else BigDecimal(BigInteger.valueOf(5).pow(-u), -u) }

    companion object {
        /** Plain up to a million and down to a thousandth, then with E; the same way it is typed. */
        fun plain(d: BigDecimal, digits: Int = 0): String {
            val v = (if (digits > 0) d.round(MathContext(digits, RoundingMode.HALF_EVEN)) else d).stripTrailingZeros()
            if (v.signum() == 0) return "0"
            val e = v.precision() - v.scale() - 1
            return (if (e in -4..16) v.toPlainString() else v.movePointLeft(e).stripTrailingZeros().toPlainString() + "E$e").replace('-', '−')
        }
        fun read(t: String): BigDecimal? = t.replace('−', '-').removeSuffix("E-").removeSuffix("E").removeSuffix(".").toBigDecimalOrNull()
    }
}
