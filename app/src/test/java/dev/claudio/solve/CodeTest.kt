package dev.claudio.solve

import dev.claudio.solve.code.Base
import dev.claudio.solve.code.Code
import dev.claudio.solve.code.Format
import dev.claudio.solve.code.Word
import dev.claudio.solve.code.Words
import dev.claudio.solve.math.MathError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

/** Integers, floating-point bits and characters against known_code.tsv: gcc, Python, struct and NumPy (see tools/known_code.py). */
class CodeTest {
    private val rows = javaClass.getResource("/known_code.tsv")!!.readText().trim('\n').lines().map { it.split("\t") }
    private val words = setOf("AND", "OR", "XOR", "NAND", "NOR", "NOT", "BSWAP", "ROL", "ROR", "mod", "ANS", "<<", ">>", ">>>")
    private fun line(s: String) = s.split(" ").flatMap { t -> if (t in words) listOf(t) else t.map { "$it" } }
    private fun each(kind: String, check: (List<String>) -> String?) {
        val bad = ArrayList<String>(); var n = 0
        for (r in rows.filter { it[0] == kind }) { n++; try { check(r)?.let { bad += "$r: $it" } } catch (e: Exception) { bad += "$r: $e" } }
        println("$kind: ${n - bad.size} of $n")
        assertTrue(bad.joinToString("\n", "\n"), bad.isEmpty() && n > 0)
    }

    @Test fun integers() = each("int") { r ->
        val base = Base.valueOf(r[1]); val word = Word(r[2].toInt(), r[3] == "signed"); val l = line(r[4])
        val want = r[5].toBigIntegerOrNull()
        val got = try { Words(l, base, word, BigInteger.ZERO).run() } catch (e: MathError) { return@each if (want == null && r[5] in e.message!!) null else "${e.message}" }
        // The same line in every other base is still the same question.
        val others = Base.entries.map { b -> b to Words.rebase(l, base, b, word) }
        val wrong = others.firstOrNull { (b, o) -> Words(o, b, word, BigInteger.ZERO).run().value != got.value }
        when {
            got.value != want -> "${got.value}"
            (got.truth?.toString() ?: "") != r[6] -> "true value ${got.truth}"
            wrong != null -> "in ${wrong.first}: ${wrong.second.joinToString("")}"
            else -> null
        }
    }

    @Test fun bits() {
        val r = java.util.Random(3)
        for (bits in listOf(8, 16, 32, 64)) for (signed in listOf(true, false)) {
            val w = Word(bits, signed)
            repeat(300) {
                // Java's own integers are the judge.
                val x = if (it == 0) 0L else r.nextLong() shr r.nextInt(64)
                val v = w.wrap(BigInteger.valueOf(x)); val p = if (bits == 64) x else x and ((1L shl bits) - 1)
                assertEquals(java.lang.Long.bitCount(p), w.ones(v))
                assertEquals(java.lang.Long.numberOfLeadingZeros(p) - (64 - bits), w.leading(v))
                assertEquals(minOf(bits, java.lang.Long.numberOfTrailingZeros(p)), w.trailing(v))
                assertEquals(w.wrap(BigInteger.valueOf(java.lang.Long.reverseBytes(p) ushr 64 - bits)), w.swap(v))
                assertEquals(v, w.swap(w.swap(v)))
                val k = r.nextInt(bits)
                assertEquals(w.wrap(BigInteger.valueOf(p xor (1L shl k))), w.flip(v, k))
                assertEquals(java.lang.Long.toUnsignedString(p, 16).uppercase(), w.write(v, Base.HEX))
            }
        }
        // Digits stop where the word is full.
        val byte = Word(8, false)
        assertTrue(Words.room(line("25"), 2, "5", Base.DEC, byte)); assertTrue(!Words.room(line("25"), 2, "6", Base.DEC, byte)); assertTrue(!Words.room(line("FF"), 1, "0", Base.HEX, byte))
        assertTrue(Words.room(line("− 12"), 3, "8", Base.DEC, Word(8, true))); assertTrue(!Words.room(line("12"), 2, "8", Base.DEC, Word(8, true)))
        assertEquals(BigInteger.valueOf(44), Words(line("ANS"), Base.DEC, byte, BigInteger.valueOf(300)).run().value)
        assertEquals(BigInteger.valueOf(2), Words(line("17 ÷ 5"), Base.DEC, byte, BigInteger.ZERO).run().rest)
    }

    @Test fun floats() = each("float") { (_, name, x, bits, exact, short) ->
        val f = Format.valueOf(name); val p = f.encode(BigDecimal(x)); val want = BigInteger(bits, 16)
        val v = f.decode(p); val s = f.shortest(p)
        when {
            p != want -> p.toString(16)
            exact.isEmpty() -> if (v == null && s.endsWith("∞")) null else "$v $s"
            v!!.compareTo(BigDecimal(exact)) != 0 -> "exactly $v"
            v.signum() != 0 && f.encode(v) != p -> "goes back to ${f.encode(v)}"
            // As short as NumPy's, and leading back to the same bits.
            v.signum() != 0 && (Floats(s).precision() > BigDecimal(short).stripTrailingZeros().precision() || f.encode(Floats(s)) != p) -> "$s, not $short"
            else -> null
        }
    }
    private fun Floats(s: String) = Format.read(s)!!.stripTrailingZeros()
    private operator fun <T> List<T>.component6() = this[5]

    @Test fun specials() {
        for (f in Format.entries) {
            assertEquals("NOT A NUMBER", f.kind(f.nan)); assertEquals("INFINITY", f.kind(f.infinity)); assertEquals("−∞", f.shortest(f.minus(f.infinity)))
            assertEquals("ZERO", f.kind(BigInteger.ZERO)); assertEquals("−0", f.shortest(f.minus(BigInteger.ZERO))); assertEquals("SUBNORMAL", f.kind(BigInteger.ONE))
            assertEquals(null, f.decode(f.nan)); assertEquals("NaN", f.shortest(f.nan))
        }
        // Every half there is, there and back.
        for (k in 0 until 65536) { val p = BigInteger.valueOf(k.toLong()); val v = Format.HALF.decode(p) ?: continue; if (v.signum() != 0) assertEquals(p, Format.HALF.encode(Format.read(Format.HALF.shortest(p))!!)) }
        val r = java.util.Random(5)
        repeat(3000) {
            val d = r.nextLong(); val p = BigInteger.valueOf(d).mod(BigInteger.ONE.shiftLeft(64)); val x = java.lang.Double.longBitsToDouble(d)
            if (x.isFinite()) { assertEquals(0, Format.DOUBLE.decode(p)!!.compareTo(BigDecimal(x))); assertEquals(BigDecimal(Math.ulp(x)).stripTrailingZeros(), Format.DOUBLE.gap(p)!!.stripTrailingZeros()) }
        }
    }

    @Test fun characters() = each("char") { (_, point, utf8, utf16) ->
        val c = Code(point.toInt())
        val a = c.utf8.joinToString(" ") { "%02X".format(it) }; val b = c.utf16.joinToString(" ") { "%04X".format(it) }
        if (a != utf8 || b != utf16 || Code.of(c.text).single().point != c.point) "$a / $b" else null
    }
}
