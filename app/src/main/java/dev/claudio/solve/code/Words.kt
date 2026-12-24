package dev.claudio.solve.code

import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Unfinished
import java.math.BigInteger

enum class Base(val radix: Int) {
    HEX(16), DEC(10), OCT(8), BIN(2);

    fun has(token: String) = token.length == 1 && Character.digit(token[0], radix) >= 0
}

/** A machine integer: how many bits, and whether the top one is a sign (two's complement). */
data class Word(val bits: Int, val signed: Boolean) {
    private val size = BigInteger.ONE.shiftLeft(bits)
    val min: BigInteger = if (signed) -size.shiftRight(1) else BigInteger.ZERO
    val max: BigInteger = if (signed) size.shiftRight(1) - BigInteger.ONE else size - BigInteger.ONE

    fun fits(v: BigInteger) = v in min..max
    /** The bits as they are, read as a number that is never negative. */
    fun pattern(v: BigInteger): BigInteger = v.mod(size)
    /** What the lowest bits of [v] stand for. */
    fun wrap(v: BigInteger): BigInteger = pattern(v).let { if (it > max) it - size else it }

    /** Decimal shows the number, the other bases show its bits. */
    fun write(v: BigInteger, base: Base): String = (if (base == Base.DEC) v else pattern(v)).toString(base.radix).uppercase().replace('-', '−')

    fun ones(v: BigInteger) = pattern(v).bitCount()
    fun leading(v: BigInteger) = bits - pattern(v).bitLength()
    fun trailing(v: BigInteger) = pattern(v).let { if (it.signum() == 0) bits else it.lowestSetBit }
    fun flip(v: BigInteger, bit: Int) = wrap(pattern(v).flipBit(bit))
    fun swap(v: BigInteger): BigInteger {
        val p = pattern(v); val byte = BigInteger.valueOf(255)
        return wrap((0 until bits / 8).fold(BigInteger.ZERO) { r, k -> r.shiftLeft(8).or(p.shiftRight(8 * k).and(byte)) })
    }
    fun left(v: BigInteger, by: Int) = wrap(pattern(v).shiftLeft(by))
    /** Zeros come in from the left. */
    fun right(v: BigInteger, by: Int) = wrap(pattern(v).shiftRight(by))
    fun rotate(v: BigInteger, by: Int): BigInteger = Math.floorMod(by, bits).let { k -> pattern(v).let { p -> wrap(p.shiftLeft(k).or(p.shiftRight(bits - k))) } }

    val name get() = "$bits BITS ${if (signed) "SIGNED" else "UNSIGNED"}"
}

/** [truth] is what the arithmetic really gives when it doesn't fit; [rest] what an integer division leaves. */
class Outcome(val value: BigInteger, val truth: BigInteger?, val rest: BigInteger?)

/**
 * Integer arithmetic with the precedence of C: × ÷ mod, then + −, shifts, AND, XOR, OR; NAND goes with AND and NOR with OR.
 * A line is a list of tokens, one for every digit.
 */
class Words(private val line: List<String>, private val base: Base, private val word: Word, private val ans: BigInteger) {
    private var i = 0
    private var truth: BigInteger? = null
    private var rest: BigInteger? = null

    fun run(): Outcome {
        val v = level(0)
        if (i < line.size) throw MathError("SYNTAX")
        // A remainder only matters when the division is the whole question.
        return Outcome(v, truth, rest?.takeIf { it.signum() != 0 && line.count { t -> t in infix } == 1 })
    }

    private fun peek() = line.getOrNull(i)

    private fun level(k: Int): BigInteger {
        if (k == levels.size) return unary()
        var a = level(k + 1)
        while (peek() in levels[k]) { val op = line[i++]; a = apply(op, a, level(k + 1)) }
        return a
    }

    private fun kept(v: BigInteger): BigInteger {
        if (!word.fits(v) && truth == null) truth = v
        return word.wrap(v)
    }

    private fun apply(op: String, a: BigInteger, b: BigInteger): BigInteger = when (op) {
        "+" -> kept(a + b); "−" -> kept(a - b); "×" -> kept(a * b)
        // Towards zero, with a remainder of the sign of the first: as C, Java and Rust do.
        "÷", "mod" -> { if (b.signum() == 0) throw MathError("DIVISION BY ZERO"); rest = a.rem(b); if (op == "÷") kept(a / b) else rest!!.also { rest = null } }
        "AND" -> word.wrap(a.and(b)); "OR" -> word.wrap(a.or(b)); "XOR" -> word.wrap(a.xor(b))
        "NAND" -> word.wrap(a.and(b).not()); "NOR" -> word.wrap(a.or(b).not())
        "ROL", "ROR" -> b.mod(BigInteger.valueOf(word.bits.toLong())).toInt().let { word.rotate(a, if (op == "ROL") it else -it) }
        else -> {
            if (b.signum() < 0) throw MathError("CAN'T SHIFT BY A NEGATIVE NUMBER")
            val by = b.min(BigInteger.valueOf(word.bits.toLong())).toInt()
            when (op) { "<<" -> word.left(a, by); ">>" -> word.wrap(a.shiftRight(by)); else -> word.right(a, by) }
        }
    }

    private fun unary(): BigInteger = when (val t = peek()) {
        null -> throw Unfinished()
        // −128 fits in 8 bits although 128 doesn't.
        "−" -> { i++; number()?.let { raw -> if (word.fits(-raw)) -raw else kept(-literal(raw)) } ?: kept(-unary()) }
        "NOT" -> { i++; word.wrap(unary().not()) }
        "BSWAP" -> { i++; word.swap(unary()) }
        "(" -> { i++; level(0).also { if (peek() == ")") i++ else if (peek() != null) throw MathError("SYNTAX") } }
        ANS -> { i++; if (!word.fits(ans) && truth == null) truth = ans; word.wrap(ans) }
        else -> if (base.has(t)) literal(number()!!) else throw MathError("SYNTAX")
    }

    private fun number(): BigInteger? {
        val from = i
        while (peek()?.let(base::has) == true) i++
        return if (i == from) null else BigInteger(line.subList(from, i).joinToString(""), base.radix)
    }

    /** Decimal digits are a number, the others are bits: FF is −1 when there is a sign. */
    private fun literal(raw: BigInteger): BigInteger {
        if (base == Base.DEC && raw > word.max) throw MathError("$raw DOESN'T FIT: ${word.name} STOP AT ${word.max}")
        if (raw.bitLength() > word.bits) throw MathError("${raw.toString(base.radix).uppercase()} NEEDS ${raw.bitLength()} BITS")
        return word.wrap(raw)
    }

    companion object {
        const val ANS = "ANS"
        private val levels = listOf(setOf("OR", "NOR"), setOf("XOR"), setOf("AND", "NAND"), setOf("<<", ">>", ">>>", "ROL", "ROR"), setOf("+", "−"), setOf("×", "÷", "mod"))
        val infix = levels.flatten().toSet()

        /** Is there still room for a [digit] typed at [at]? */
        fun room(line: List<String>, at: Int, digit: String, base: Base, word: Word): Boolean {
            var a = at; var b = at
            while (a > 0 && base.has(line[a - 1])) a--
            while (b < line.size && base.has(line[b])) b++
            val raw = BigInteger((line.subList(a, at) + digit + line.subList(at, b)).joinToString(""), base.radix)
            return if (base == Base.DEC) raw <= word.max || line.getOrNull(a - 1) == "−" && raw == -word.min else raw.bitLength() <= word.bits
        }

        /** The same line with its numbers written in another base. */
        fun rebase(line: List<String>, from: Base, to: Base, word: Word): List<String> {
            val out = ArrayList<String>(); var i = 0
            while (i < line.size) {
                if (!from.has(line[i])) { out += line[i++]; continue }
                val a = i
                while (i < line.size && from.has(line[i])) i++
                val raw = BigInteger(line.subList(a, i).joinToString(""), from.radix)
                // Bits with the sign on become a negative number; what doesn't fit stays what it is.
                val v = if (to == Base.DEC && raw.bitLength() <= word.bits) word.wrap(raw) else raw
                val lone = v.signum() < 0 && a > 0 && line[a - 1] == "−" && word.fits(-raw)
                (if (lone) raw else v).toString(to.radix).uppercase().replace('-', '−').forEach { out += "$it" }
            }
            return out
        }
    }
}
