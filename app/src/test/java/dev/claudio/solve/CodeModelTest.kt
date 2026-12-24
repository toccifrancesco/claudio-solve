package dev.claudio.solve

import dev.claudio.solve.code.Base
import dev.claudio.solve.code.Format
import dev.claudio.solve.code.Word
import dev.claudio.solve.code.Words
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.ui.CodeModel
import dev.claudio.solve.ui.CodePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** The programmer's keys, pressed on purpose and at random. */
class CodeModelTest {
    private fun fresh() = CodeModel(emptyMap()) {}
    private fun CodeModel.press(s: String) = apply { s.split(" ").forEach { if (it == "=") equals() else type(it) } }
    private val CodeModel.line get() = editor.root.items.joinToString(" ") { (it as Glyph).t }

    @Test fun keys() {
        val m = fresh().press("1 7 ÷ 5 =")
        assertEquals("3", "${m.value}"); assertEquals("2", "${m.outcome!!.rest}")
        m.press("× 3 ="); assertEquals("ANS × 3", m.line); assertEquals("9", "${m.value}")
        m.open(Base.HEX); assertEquals("9", "${m.value}"); m.open(Base.DEC); assertEquals("9", "${m.value}")
        m.clear(); m.size(8); m.toggleSign(); m.press("2 0 0 + 1 0 0 ="); assertEquals("44", "${m.value}"); m.size(16); m.press("× 2 ="); assertEquals("600", "${m.value}")
        m.clearTape(); m.size(32); m.toggleSign(); m.press("1 = 2 =")
        m.press("7 ÷ 0 ="); assertEquals("DIVISION BY ZERO", m.trouble); assertEquals(2, m.tape.size)
        m.clear(); m.open(Base.HEX); m.size(8); m.press("NOT C 8"); assertEquals("55", "${m.value}")
        m.clear(); m.press("C 8"); assertEquals("-56", "${m.value}"); m.press("0"); assertEquals("C 8", m.line); assertTrue("END HERE" in m.trouble!!)
        m.open(Base.DEC); assertEquals("− 5 6", m.line); m.toggleSign(); assertEquals("2 0 0", m.line); m.toggleSign(); assertEquals("− 5 6", m.line)
        m.flip(7); assertEquals("72", "${m.value}")
        m.size(32); m.open(Base.HEX); m.clear(); m.press("3 F 8 0 0 0 0 0"); m.asFloat()
        assertEquals(CodePage.FLOAT, m.page); assertEquals("1", m.typed); m.flipFloat(31); assertEquals("−1", m.typed); m.asInteger(); assertEquals("B F 8 0 0 0 0 0", m.line)
        m.useCode(0x1F600); assertEquals("1 F 6 0 0", m.line)
        listOf("AC", "1", ".", "5", "E", "±", "3").forEach(m::typeFloat); assertEquals("1.5E−3", m.typed)
        listOf("AC", "±", "0").forEach(m::typeFloat); m.open(Format.HALF); assertEquals(BigInteger("8000", 16), m.pattern)
    }

    @Test fun mashing() {
        val r = java.util.Random(11)
        val keys = Base.HEX.let { b -> "0123456789ABCDEF".map { "$it" } } + Words.infix + listOf("NOT", "BSWAP", "(", ")", "ANS", "−")
        var m = fresh(); var answers = 0
        repeat(60_000) { n ->
            when (r.nextInt(40)) {
                0 -> m.open(Base.entries[r.nextInt(4)]); 1 -> m.size(CodeModel.sizes[r.nextInt(4)]); 2 -> m.toggleSign(); 3 -> m.flip(r.nextInt(m.word.bits)); 4, 5 -> m.equals(); 6 -> m.clear(); 7 -> m.left(); 8 -> m.right(); 9, 10 -> m.backspace()
                11 -> m.asFloat(); 12 -> m.asInteger(); 13 -> m.flipFloat(r.nextInt(m.format.bits)); 14 -> m.typeFloat(listOf("1", "9", ".", "E", "±", "∞", "NaN", "DEL", "AC")[r.nextInt(9)])
                15 -> if (m.tape.isNotEmpty()) m.tape[r.nextInt(m.tape.size)].let { if (r.nextBoolean()) m.recall(it) else m.use(it) }
                else -> keys[r.nextInt(keys.size)].let { k -> if (k.length > 1 || k !in "0123456789ABCDEF" || m.base.has(k)) m.type(k) }
            }
            m.outcome?.let { o ->
                answers++
                assertTrue("${m.line} in ${m.word.name}: ${o.value}", o.value in m.word.min..m.word.max)
                // Another base, same value and same bits.
                if (n % 10 == 0) { val v = o.value; val from = m.base; m.open(Base.entries[r.nextInt(4)]); assertEquals("$from ${m.line}", v, m.value); m.open(from); assertEquals(v, m.value) }
            }
            // Closed and opened again.
            if (n % 500 == 0) { val s = m.saved(); val done = m.done; m = CodeModel(s) {}; if (!done) assertEquals(s, m.saved()) }
        }
        println("mashing: $answers answers"); assertTrue(answers > 5000)
    }
}
