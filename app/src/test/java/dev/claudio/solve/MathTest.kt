package dev.claudio.solve

import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.numeric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MathTest {
    private fun run(s: String, deg: Boolean = false, ans: Expr = Num.ZERO): Result = Solver.run(Tokens.read(s), Env(deg, ans))
    private fun dec(s: String, deg: Boolean = false) = run(s, deg).decimal.replace('−', '-')
    private fun exact(s: String, deg: Boolean = false) = run(s, deg).exact?.toString()?.replace('−', '-')
    private fun is_(expected: String, s: String, deg: Boolean = false) = assertEquals(s, expected, dec(s, deg))
    private fun fails(message: String, s: String) = assertEquals(message, assertThrows(MathError::class.java) { run(s) }.message)

    @Test fun arithmetic() {
        is_("0.3", "0.1+0.2")
        is_("14", "2+3*4")
        is_("-9", "-3^{2}")
        is_("9", "(-3)^{2}")
        is_("-6", "2*-3")
        is_("0.333333333333", "1/3")
        is_("1500", "1.5E3")
        is_("0.0015", "1.5E-3")
        is_("2", "8/2/2")
        assertEquals("\\f{1}{3}", exact("1/3"))
        assertNull(exact("0.5*3"))
        is_("720", "6!")
        is_("0.886226925453", "(0.5)!")
        is_("10", "5nCr2")
        is_("20", "5nPr2")
        is_("2", "17mod5")
    }

    @Test fun nestedParenthesesAndFractions() {
        is_("45", "((1+2)*(3+(4*(5-2))))")
        is_("21", "(1+2)*(3+4")
        assertEquals("\\f{31}{19}", exact("1+\\f{1}{1+\\f{1}{1+\\f{1}{1+\\f{1}{2+\\f{1}{2}}}}}"))
        assertEquals("\\f{10}{7}", exact("1+\\f{1}{2+\\f{1}{3}}"))
        assertEquals("\\f{3}{4}", exact("\\f{\\f{1}{2}}{\\f{2}{3}}"))
        is_("0.159154943092", "1/2π")
    }

    @Test fun percent() {
        is_("220", "200+10%")
        is_("180", "200-10%")
        is_("20", "200*10%")
        is_("0.5", "50%")
        is_("2000", "200/10%")
        is_("242", "200+10%+10%")
        is_("200.2", "200+2*10%")
    }

    @Test fun radicals() {
        assertEquals("2\\s{2}", exact("\\s{8}"))
        assertEquals("\\f{\\s{2}}{2}", exact("\\f{1}{\\s{2}}"))
        assertEquals("3+2\\s{2}", exact("(1+\\s{2})^{2}"))
        assertEquals("\\s{6}", exact("\\s{2}\\s{3}"))
        is_("3", "\\s{2}\\s{3}\\s{6}/2")
        is_("-1", "(1+\\s{2})(1-\\s{2})")
        assertEquals("-1+\\s{2}", exact("\\f{1}{1+\\s{2}}"))
        is_("-2", "\\r{3}{-8}")
        is_("2", "\\r{5}{32}")
        is_("8", "4^{\\f{3}{2}}")
        assertEquals("\\r{3}{4}", exact("\\r{3}{2}*\\r{3}{2}"))
        is_("5", "\\s{3^{2}+4^{2}}")
    }

    @Test fun complexNumbers() {
        is_("-1", "i^{2}")
        is_("5+i", "(2+3i)(1-i)")
        is_("2i", "\\s{-4}")
        is_("5", "\\a{3+4i}")
        is_("2+i", "\\s{3+4i}")
        is_("-1", "e^{iπ}")
        is_("0", "e^{iπ}+1")
        is_("i", "e^{i\\f{π}{2}}")
        assertEquals("\\f{1}{2}-\\f{i}{2}", exact("\\f{1}{1+i}"))
        assertEquals("\\f{π}{4}", exact("arg(1+i)"))
        is_("45", "arg(1+i)", deg = true)
        assertEquals("-\\f{1}{10}+\\s{6}-\\f{17i}{10}", exact("\\f{(1+2i)^{3}}{3-i}+\\s{12}sin(45)+3", deg = true))
        is_("3-4i", "conj(3+4i)")
        is_("0.207879576351", "i^{i}")
        is_("0.540302305868+0.841470984808i", "e^{i}")
        assertEquals("iπ", exact("ln(-1)"))
        is_("1.31695789692i", "acos(2)")
        is_("4", "Re(4+7i)")
        is_("7", "Im(4+7i)")
    }

    @Test fun trigonometry() {
        is_("0.5", "sin(30)", deg = true)
        is_("30", "asin(0.5)", deg = true)
        is_("0", "sin(π)")
        is_("0", "cos(\\f{π}{2})")
        assertEquals("\\f{\\s{3}}{2}", exact("sin(\\f{π}{3})"))
        assertEquals("-\\f{\\s{2}}{2}", exact("cos(135)", deg = true))
        is_("1", "tan(45)", deg = true)
        assertEquals("\\f{π}{6}", exact("atan(\\f{1}{\\s{3}})"))
        is_("120", "acos(-0.5)", deg = true)
        is_("0.25", "sin^{2}(\\f{π}{6})")
        is_("0.841470984808", "sin(1)")
        is_("1.17520119364", "sinh(1)")
        is_("1", "asinh(sinh(1))")
        fails("TAN IS UNDEFINED HERE", "tan(\\f{π}{2})")
    }

    @Test fun logarithms() {
        is_("3", "log(1000)")
        is_("10", "\\l{2}(1024)")
        is_("0.5", "log(\\s{10})")
        is_("-2", "\\l{3}(\\f{1}{9})")
        is_("1.5", "\\l{4}(8)")
        is_("2.32192809489", "\\l{2}(5)")
        is_("1", "ln(e)")
        is_("5", "ln(e^{5})")
        is_("7", "e^{ln(7)}")
        is_("0", "ln(2)+ln(3)-ln(6)")
        is_("3", "\\l{π}(π^{3})")
        is_("2.71828182846", "e")
    }

    @Test fun bigNumbers() {
        is_("1.07150860719E301", "2^{1000}")
        assertEquals("1267650600228229401496703205376", exact("2^{100}"))
        is_("9.33262154439E157", "100!")
        is_("1E-20", "1E-20")
        fails("TOO LARGE", "9^{9^{9^{9}}}")
    }

    @Test fun errors() {
        fails("DIVISION BY ZERO", "1/0")
        fails("DIVISION BY ZERO", "\\f{1}{1-1}")
        fails("UNFINISHED", "1+")
        fails("UNFINISHED", "\\f{1}{}")
        fails("SYNTAX", "1.2.3")
        fails("LOG OF ZERO", "ln(0)")
    }

    @Test fun ans() {
        assertEquals("\\f{2}{3}", run("2ANS", ans = run("1/3").value).exact.toString())
        assertEquals("3", run("ANS^{2}", ans = run("\\s{3}").value).decimal)
    }

    /** Whatever is shown as an exact result must read back as the same number. */
    @Test fun shownResultsReadBack() {
        listOf(
            "\\f{1}{1+\\s{2}}", "\\f{3}{4}π", "\\s{6}/4-\\s{2}/4", "e^{2}/3", "2*3^{π}", "\\f{1}{1+i}", "ln(5)/ln(2)", "π^{2}\\s{2}/7",
            "(2+3i)π", "\\f{i\\s{3}}{2}", "\\f{1}{2π}", "\\f{e}{π^{2}}", "e^{-2}", "sin(1)^{2}", "\\r{3}{4}/5", "-\\f{π}{4}+1", "\\f{1}{π+1}", "\\s{π+1}",
            "e^{\\f{1}{2}}", "\\f{5}{2\\s{π}}", "π^{\\f{2}{3}}", "\\s{1+i}",
        ).forEach { s ->
            val v = run(s).value
            val text = Show.row(v)
            val back = Parser(text, Env()).parse()
            val (a, b) = v.numeric() to back.numeric()
            assertTrue("$s → $text: $a vs $b", (a - b).mod < 1e-12 * (1 + a.mod))
        }
    }
}
