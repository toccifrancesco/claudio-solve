package dev.claudio.solve

import dev.claudio.solve.code.Code
import dev.claudio.solve.code.Words
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Facts
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.graph.Plots
import dev.claudio.solve.math.numeric
import dev.claudio.solve.tools.Help
import dev.claudio.solve.tools.Help.Place
import dev.claudio.solve.ui.CodeLine
import dev.claudio.solve.ui.CodeModel
import dev.claudio.solve.ui.Hint
import dev.claudio.solve.ui.Hints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** The help keeps its promises: every example works, every convention on screen is the one the engine follows. */
class HelpTest {
    private fun solve(line: String, degrees: Boolean = false): Result = Solver.run(Tokens.read(line), Env(degrees))
    private fun num(r: Result) = r.value.numeric()
    private fun Result.said() = if (lines.isNotEmpty()) lines.joinToString("; ") { "${it.exact}" } else exact?.toString() ?: decimal
    private val examples = Help.topics.flatMap { it.entries }.filter { it.place != Place.NONE }

    /** Worked out by hand or with SymPy, never copied from the app. */
    private val known = mapOf(
        "(2+3)×4" to 20.0, "200+10%" to 220.0, "\\f{1}{3}+\\f{1}{6}" to .5, "\\d{x}{x^{2}sin(x)}" to null, "\\I{0}{∞}{e^{-x^{2}}}{x}" to .886226925452758,
        "\\L{x}{0}{\\f{sin(x)}{x}}" to 1.0, "\\S{k}{1}{∞}{\\f{1}{k^{2}}}" to 1.6449340668482264, "1÷2π" to .15915494309189535, "log(1000)" to 3.0, "\\r{3}{-8}" to -2.0,
    )

    @Test fun examples() {
        for (e in examples) when (e.place) {
            Place.CODE -> CodeLine.read(e.line).let { l -> assertNotNull(e.line, Words(l.tokens, l.base, l.word, BigInteger.ZERO).run().value) }
            Place.FLOAT -> assertEquals("3dcccccd", CodeModel(emptyMap()) {}.also { it.readFloat(e.line) }.pattern.toString(16))
            Place.TEXT -> assertEquals(4, Code.of(e.line).size)
            else -> {
                val r = solve(e.line)
                println("${e.line}  →  ${r.said()}  ${r.decimal}  ${r.note ?: ""} ${r.about ?: ""}")
                assertTrue(e.line, r.said().isNotEmpty())
                known[e.line]?.let { assertEquals(e.line, it, num(r).re, 1e-9) }
                // The keys can write it, and it reads back the same.
                assertEquals(e.line, Tokens.read(Tokens.read(e.line).toString()).toString(), Tokens.read(e.line).toString())
            }
        }
        assertEquals(3, solve("x^{3}=8").lines.size)
        assertEquals("65280", Words(CodeLine.read("HEX 16u DEAD AND FF00").tokens, CodeLine.read("HEX 16u 0").base, CodeLine.read("HEX 16u 0").word, BigInteger.ZERO).run().value.let { "${it.or(BigInteger.valueOf(0x2100))}" })
        for (l in listOf("bode(\\f{10}{s(s+2)})", "nyquist(\\f{5}{(s+1)^{3}})", "\\T{x}{0}{5}{sin(x)}", "\\F{t}{-π}{π}{5}{t}")) assertNotNull(l, Plots.read(Tokens.read(l), Env(), null, null))
    }

    @Test fun conventions() {
        fun facts(l: String, symbolic: Boolean = true, degrees: Boolean? = null) = Facts.of(Tokens.read(l), symbolic, degrees, runCatching { solve(l) }.getOrNull())
        // What is said about ÷ is true: written with its parenthesis the line is worth the same, with a × it isn't.
        for ((l, run) in listOf("1÷2π" to "2π", "6÷2(1+2)" to "2(1+2)", "1÷2sin(3)" to "2sin(3)", "5+8÷4e×3" to "4e", "7÷−2π" to "−2π", "1÷3!5" to "3!5", "2÷1.5E3π" to "1.5E3π")) {
            assertEquals(l, "READ AS ÷($run)", Facts.divided(Tokens.read(l)))
            assertEquals(l, solve(l).value, solve(l.replace(run, "($run)")).value)
        }
        assertTrue(solve("1÷2π").value != solve("1÷2×π").value)
        assertEquals("WITHOUT ITS ×, A PRODUCT COMES BEFORE ÷", Facts.divided(Tokens.read("1÷2\\s{3}")))
        for (l in listOf("1÷2×π", "1÷2", "12÷34+5π", "1÷sin(2)", "1÷(2π)", "1÷x^{2}", "2π÷3", "1÷3!", "1÷2E−3")) assertNull(l, Facts.divided(Tokens.read(l)))
        assertEquals(listOf("ANGLES IN RADIANS"), facts("sin(30)")); assertEquals(listOf("ANGLES IN DEGREES"), facts("sin(30)", false, true)); assertEquals(emptyList<String>(), facts("sin(30)", false))
        assertEquals(1, facts("log(5)").size); assertEquals(emptyList<String>(), facts("sinh(1)"))
        for (l in listOf("ln(-1)", "(-8)^{\\f{1}{3}}", "\\s{-4}", "ln(1+i)", "asin(2)", "\\s{3+4i}")) assertTrue(l, "THE PRINCIPAL VALUE, ONE OF MANY" in facts(l, false))
        for (l in listOf("ln(2)", "2+3i", "\\s{2}+i", "\\r{3}{-8}", "(1+i)^{2}", "x^{2}=-1", "\\s{4}", "e^{iπ}")) assertTrue(l, "THE PRINCIPAL VALUE, ONE OF MANY" !in facts(l, false))
        // Radians and base 10, as said.
        assertEquals(-.9880316240928618, num(solve("sin(30)")).re, 1e-12)
        assertEquals(Math.PI, num(solve("ln(-1)")).im, 1e-12)
        // Hints and facts stay on one line of the phone.
        Hint.entries.forEach { assertTrue(it.text, it.text.length <= 42) }
    }

    @Test fun hints() {
        val h = Hints(emptySet())
        h.look(listOf(Hint.WELCOME), false); assertEquals(Hint.WELCOME, h.current)
        // Its moment passes, and the next one waits a little.
        h.look(listOf(Hint.HOLD), true); assertNull(h.current)
        repeat(Hints.PAUSE - 1) { h.look(listOf(Hint.HOLD), true); assertNull(h.current) }
        h.look(listOf(Hint.HOLD), true); assertEquals(Hint.HOLD, h.current)
        // Ignored, it leaves on its own and never comes back.
        repeat(Hints.PATIENCE + 1) { h.look(listOf(Hint.HOLD), true) }; assertNull(h.current)
        repeat(100) { h.look(listOf(Hint.HOLD, Hint.WELCOME), true) }; assertNull(h.current)
        // What is about this very moment doesn't wait, and the one it replaces comes back.
        val now = Hints(emptySet()); now.look(listOf(Hint.WELCOME, Hint.HOLD), true); assertEquals(Hint.WELCOME, now.current); now.look(listOf(Hint.WELCOME, Hint.BOX, Hint.HOLD), true); assertEquals(Hint.BOX, now.current)
        now.look(listOf(Hint.LETTER, Hint.HOLD), true); assertEquals(Hint.LETTER, now.current); assertTrue("HOLD" !in now.names)
        repeat(Hints.PAUSE + 1) { now.look(listOf(Hint.HOLD), true) }; assertEquals(Hint.HOLD, now.current)
        // Closed and opened again it still remembers; what was done by hand is never explained.
        val again = Hints(h.names.split(" ").toSet()); again.did(Hint.TAPE)
        repeat(50) { again.look(listOf(Hint.HOLD, Hint.TAPE), true) }; assertNull(again.current)
        again.look(listOf(Hint.CLEAR), true); assertEquals(Hint.CLEAR, again.current)
        again.again(); again.look(listOf(Hint.HOLD), false); assertEquals(Hint.HOLD, again.current)
    }

    /** An example borrows the programmer's line and gives it back. */
    @Test fun lending() {
        val m = CodeModel(emptyMap()) {}
        listOf("1", "2", "+", "3").forEach(m::type); val was = m.saved()
        val back = m.lend { read("HEX 16u DEAD AND FF00") }
        assertEquals("56832", "${m.value}"); m.equals(); back()
        assertEquals(was - "code.tape" - "code.ans", m.saved() - "code.tape" - "code.ans"); assertEquals("15", "${m.value}")
    }
}
