package dev.claudio.solve

import dev.claudio.solve.cas.Trace
import dev.claudio.solve.cas.diff
import dev.claudio.solve.cas.integrate
import dev.claudio.solve.cas.sameValue
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.MathError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CasTest {
    private fun expr(t: String): Expr = Parser(Tokens.read(t), Env()).parse()
    private fun run(t: String, x: String? = null): Result = Budget.within(8000) { Solver.run(Tokens.read(t), Env(), listOfNotNull(x)) }
    private fun out(t: String, x: String? = null): String = try {
        run(t, x).let { r ->
            if (r.lines.isNotEmpty() || r.note != null) r.lines.joinToString(" ; ") { it.exact.toString() } + (r.note?.let { " [$it]" } ?: "")
            else r.exact?.toString() ?: r.decimal
        }
    } catch (e: MathError) { "!" + e.message }
    private fun plain(t: String) = t.replace('−', '-').trim()

    /** Collects every mismatch, so one run shows them all. */
    private fun table(vararg rows: Pair<String, String>) {
        val bad = rows.mapNotNull { (q, a) -> plain(out(q)).let { if (it == a) null else "$q\n      want $a\n      got  $it" } }
        assertTrue("\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun simplifies() = table(
        "x+x" to "2x",
        "(x+1)^{2}-x^{2}-2x" to "1",
        "\\f{x^{2}-1}{x-1}" to "x+1",
        "\\f{x^{2}-y^{2}}{x-y}" to "x+y",
        "sin^{2}(x)+cos^{2}(x)" to "1",
        "\\s{x^{2}}" to "\\a{x}",
        "e^{x}e^{2x}" to "e^{3x}",
        "ln(e^{x})" to "x",
        "\\f{1}{x}+\\f{1}{x+1}-\\f{2x+1}{x^{2}+x}" to "0",
        "a sinh(x)" to "a sinh(x)",
    )

    @Test fun moreLetters() = table(
        "V=R I" to "I=\\f{V}{R}",
        "ln(\\a{x})ln(\\a{x})" to "ln^{2}\\a{x}",
        "\\a{\\f{1}{1+iω R C}}" to "\\f{1}{\\s{C^{2}R^{2}ω^{2}+1}}",
        "sin(k)=1" to "k=\\f{π}{2}+2πn [n IS ANY WHOLE NUMBER]",
        "\\q2{x y=y}{x^{2}+y^{2}=4}" to "x=-2,y=0 ; x=2,y=0 ; x=1,y=-\\s{3} ; x=1,y=\\s{3}",
    )

    @Test fun curvedCoordinates() = table(
        "gradsph(r^{2}cos(θ))" to "\\m3x1{2r cos(θ)}{-r sin(θ)}{0}",
        "lapsph(\\f{1}{r})" to "0",
        "divcyl(\\m3x1{r}{0}{z})" to "3",
        "curlcyl(\\m3x1{0}{r}{0})" to "\\m3x1{0}{0}{2}",
        "gradcyl(\\s{r^{2}})" to "\\m3x1{1}{0}{0}",
        "gradsph(x)" to "!USE r, θ, φ HERE, NOT x",
        "divsph(\\m2x1{r}{θ})" to "!NEEDS 3 COMPONENTS: r, θ, φ",
    )

    @Test fun euler() = table(
        "e^{ix}-cos(x)-i sin(x)" to "0",
        "e^{ix}" to "cos(x)+i sin(x)",
        "cos(x)+i sin(x)" to "e^{ix}",
        "\\f{e^{ix}+e^{-ix}}{2}" to "cos(x)",
        "\\a{e^{ix}}" to "1",
        "Re(e^{ix})" to "cos(x)",
        "Im(e^{2+ix})" to "e^{2}sin(x)",
        "e^{ix}e^{-ix}" to "1",
        "\\s{2}e^{i\\f{π}{4}}" to "1+i",
    )

    @Test fun derivatives() = table(
        "\\d{x}{x^{3}}" to "3x^{2}",
        "\\d{x}{sin(x)cos(x)}" to "2cos^{2}(x)-1",
        "\\d{x}{x^{x}}" to "x^{x}(ln(x)+1)",
        "\\d{x}{ln(x^{2}+1)}" to "\\f{2x}{x^{2}+1}",
        "\\d{x}{\\d{x}{x^{4}}}" to "12x^{2}",
        "\\d{y}{x^{2}y^{3}}" to "3x^{2}y^{2}",
        "\\D{x}{x^{2}}{3}" to "6",
        "\\d{x}{\\f{x}{x+1}}" to "\\f{1}{(x+1)^{2}}",
        "\\d{x}{e^{-x^{2}}}" to "-2xe^{-x^{2}}",
    )

    /** Every one must be found, and must differentiate back to the question. */
    @Test fun integrals() {
        val list = listOf(
            "x^{2}", "3x^{2}+2x+1", "\\f{1}{x}", "\\s{x}", "\\f{1}{2x+3}", "(2x+1)^{5}", "e^{-3x}", "2^{x}", "sin(2x)", "cos(3x+1)", "tan(x)",
            "\\f{1}{cos(x)}", "\\f{1}{sin(x)}", "tan^{2}(x)", "\\f{1}{x^{2}+1}", "\\f{1}{x^{2}+4x+13}", "\\f{1}{x^{2}-4}", "\\f{1}{x^{2}+a^{2}}", "\\f{x}{x^{2}+a^{2}}",
            "x e^{x}", "x^{2}e^{-x}", "x sin(x)", "x^{2}cos(2x)", "ln(x)", "x ln(x)", "ln^{2}(x)", "atan(x)", "x atan(x)", "asin(x)", "e^{x}sin(x)", "e^{-2x}cos(3x)",
            "x e^{x^{2}}", "x^{2}\\s{x^{3}+1}", "\\f{ln(x)}{x}", "\\f{1}{x ln(x)}", "\\f{e^{x}}{1+e^{x}}", "\\f{1}{1+e^{x}}", "\\f{e^{x}}{1+e^{2x}}", "sin(x)cos(x)", "\\f{cos(x)}{1+sin^{2}(x)}",
            "sin^{2}(x)", "cos^{2}(x)", "sin^{3}(x)", "cos^{4}(x)", "sin^{2}(x)cos^{3}(x)", "sin(3x)cos(2x)", "tan^{3}(x)", "\\f{1}{cos^{4}(x)}", "\\f{sin(x)}{cos^{2}(x)}",
            "\\f{x^{3}}{x^{2}+1}", "\\f{x+1}{x^{2}+x+1}", "\\f{1}{x^{3}-x}", "\\f{1}{x^{3}+1}", "\\f{1}{x^{4}+1}", "\\f{1}{(x^{2}+1)^{2}}", "\\f{x^{2}+3}{(x-1)^{2}(x+2)}", "\\f{1}{x^{4}-1}",
            "\\s{1-x^{2}}", "\\s{x^{2}+1}", "\\s{x^{2}-9}", "\\f{1}{\\s{4-x^{2}}}", "\\f{1}{\\s{x^{2}+9}}", "\\f{x^{2}}{\\s{1-x^{2}}}", "x\\s{x+1}", "\\f{x}{\\s{x+1}}", "\\f{1}{1+\\s{x}}", "\\f{1}{\\s{x^{2}+2x+5}}",
            "\\s{a^{2}-x^{2}}", "\\f{1}{(x^{2}+1)^{\\f{3}{2}}}", "\\f{1}{1+cos(x)}", "\\f{1}{2+sin(x)}", "\\f{1}{sin(x)+cos(x)}", "e^{\\s{x}}", "x^{3}e^{x^{2}}", "\\f{sin(\\s{x})}{\\s{x}}", "cosh(x)sinh(x)", "x cosh(x)",
            "e^{ix}", "sin(a x)", "e^{a x}", "x^{n}".replace("n", "a"), "\\f{x}{cos^{2}(x)}", "cos(ln(x))".let { "\\f{cos(ln(x))}{x}" }, "\\a{x}", "\\f{1}{x^{2}}", "(x+1)^{2}e^{x}", "x\\s{1-x^{2}}",
        )
        val bad = ArrayList<String>()
        for (q in list) {
            val f = expr(q)
            val t0 = System.nanoTime()
            val t = Trace()
            val r = try { Budget.within(8000) { integrate(f, "x", t) } } catch (e: MathError) { bad += "$q: ${e.message}"; continue }
            val ms = (System.nanoTime() - t0) / 1_000_000
            if (r == null) { bad += "$q: not found"; continue }
            if (!sameValue(diff(r, "x"), f)) bad += "$q: wrong: ${Show.row(r)}"
            if (ms > 1500) bad += "$q: $ms ms"
            t.steps.forEach { st -> (st.math + listOfNotNull(st.formula)).forEach { Tokens.read(it) } }
            println("INT $q  →  ${Show.row(r)}   [${t.steps.size} steps, $ms ms]")
        }
        assertTrue("\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun definiteIntegrals() = table(
        "\\I{0}{1}{x^{2}}{x}" to "\\f{1}{3}",
        "\\I{0}{π}{sin(x)}{x}" to "2",
        "\\I{0}{∞}{e^{-x}}{x}" to "1",
        "\\I{-∞}{∞}{\\f{1}{1+x^{2}}}{x}" to "π",
        "\\I{1}{∞}{\\f{1}{x^{2}}}{x}" to "1",
        "\\I{-1}{1}{\\f{1}{x}}{x}" to "!DOES NOT CONVERGE",
        "\\I{0}{1}{\\f{1}{x}}{x}" to "!DOES NOT CONVERGE",
        "\\I{-1}{1}{\\f{1}{x^{2}}}{x}" to "!DOES NOT CONVERGE",
        "\\I{1}{∞}{\\f{1}{x}}{x}" to "!DOES NOT CONVERGE",
        "\\I{0}{1}{\\f{1}{\\s{x}}}{x}" to "2",
        "\\I{0}{1}{ln(x)}{x}" to "-1",
        "\\I{0}{∞}{x e^{-2x}}{x}" to "\\f{1}{4}",
        "\\I{-∞}{∞}{e^{-x^{2}}}{x}" to "\\s{π}",
        "\\I{0}{∞}{e^{-x^{2}}}{x}" to "\\f{\\s{π}}{2}",
        "\\I{0}{∞}{\\f{sin(x)}{x}}{x}" to "\\f{π}{2}",
        "\\I{0}{1}{e^{-x^{2}}}{x}" to "0.746824132812",
        "\\I{0}{2π}{\\f{1}{2+sin(x)}}{x}" to "3.62759872847",
        "\\I{0}{t}{x}{x}" to "\\f{t^{2}}{2}",
        "\\I{0}{2}{\\a{x-1}}{x}" to "1",
        "\\I{0}{π}{sin^{2}(x)}{x}" to "\\f{π}{2}",
        "2\\I{0}{1}{x}{x}+1" to "2",
    )

    @Test fun equations() = table(
        "2x+3=7" to "x=2",
        "x^{2}-5x+6=0" to "x=2 ; x=3",
        "x^{2}=2" to "x=-\\s{2} ; x=\\s{2}",
        "x^{2}+2x+5=0" to "x=-1-2i ; x=-1+2i",
        "x^{3}=8" to "x=2 ; x=-1-i\\s{3} ; x=-1+i\\s{3}",
        "x^{3}-6x^{2}+11x-6=0" to "x=1 ; x=2 ; x=3",
        "x^{4}-5x^{2}+4=0" to "x=-2 ; x=-1 ; x=1 ; x=2",
        "a x^{2}+b x+c=0" to "x=-\\f{b+\\s{b^{2}-4ac}}{2a} ; x=\\f{-b+\\s{b^{2}-4ac}}{2a}",
        "\\f{1}{x}+\\f{1}{x+1}=1" to "x=\\f{1-\\s{5}}{2} ; x=\\f{1+\\s{5}}{2}",
        "\\f{x^{2}-1}{x-1}=2" to " [NO SOLUTION]".trim(),
        "\\s{x+1}=x-1" to "x=3",
        "\\s{x}+\\s{x+5}=5" to "x=4",
        "e^{x}=5" to "x=ln(5)",
        "e^{2x}-3e^{x}+2=0" to "x=0 ; x=ln(2)",
        "2^{x}=8" to "x=3",
        "4^{x}-2^{x}=2" to "x=1",
        "ln(x)+ln(x+1)=ln(6)" to "x=2",
        "log(x)=2" to "x=100",
        "sin(x)=\\f{1}{2}" to "x=\\f{π}{6}+2πk ; x=\\f{5π}{6}+2πk [k IS ANY WHOLE NUMBER]",
        "cos(x)=0" to "x=\\f{π}{2}+πk [k IS ANY WHOLE NUMBER]",
        "sin(x)=2" to "[NO REAL SOLUTION]",
        "2sin^{2}(x)+sin(x)-1=0" to "x=-\\f{π}{2}+2πk ; x=\\f{π}{6}+2πk ; x=\\f{5π}{6}+2πk [k IS ANY WHOLE NUMBER]",
        "sin(x)+cos(x)=1" to "x=\\f{π}{2}+2πk ; x=2πk [k IS ANY WHOLE NUMBER]",
        "\\a{x-1}=3" to "x=-2 ; x=4",
        "cos(x)=x" to "x≈0.739085133",
        "x^{5}-x-1=0" to "x≈1.16730398 ; x≈-0.764884434-0.352471546i ; x≈-0.764884434+0.352471546i ; x≈0.181232444-1.0839541i ; x≈0.181232444+1.0839541i",
        "e^{x}=-1" to "[NO REAL SOLUTION]",
        "x=x" to "[TRUE FOR EVERY x]",
        "x=x+1" to "[NO SOLUTION]",
        "2+2=4" to "[TRUE]",
        "x y=3" to "x=\\f{3}{y}",
        "x e^{x}=1" to "x≈0.56714329",
    )

    @Test fun systems() = table(
        "\\q2{x+y=3}{x-y=1}" to "x=2 ; y=1",
        "\\q3{x+y+z=6}{2x-y+z=3}{x+2y-z=2}" to "x=1 ; y=2 ; z=3",
        "\\q2{x+y=1}{x+y=2}" to "[NO SOLUTION]",
        "\\q2{x+y=1}{2x+2y=2}" to "x=1-y ; y=y [ENDLESS SOLUTIONS: y FREE]",
        "\\q2{x^{2}+y^{2}=25}{x+y=7}" to "x=4,y=3 ; x=3,y=4",
        "\\q2{x y=12}{x+y=7}" to "x=4,y=3 ; x=3,y=4",
        "\\q2{a x+y=1}{x-y=2}" to "x=\\f{3}{a+1} ; y=\\f{1-2a}{a+1}",
    )

    @Test fun vectorsAndMatrices() = table(
        "\\m3x1{1}{2}{3}×\\m3x1{4}{5}{6}" to "\\m3x1{-3}{6}{-3}",
        "\\m3x1{1}{2}{3}•\\m3x1{4}{5}{6}" to "32",
        "\\a{\\m2x1{3}{4}}" to "5",
        "\\m2x2{1}{2}{3}{4}\\m2x1{5}{6}" to "\\m2x1{17}{39}",
        "\\m2x2{1}{2}{3}{4}^{-1}" to "\\m2x2{-2}{1}{\\f{3}{2}}{-\\f{1}{2}}",
        "det(\\m3x3{2}{0}{1}{1}{3}{2}{1}{1}{1})" to "0",
        "\\m2x3{1}{2}{3}{4}{5}{6}ᵀ" to "\\m3x2{1}{4}{2}{5}{3}{6}",
        "2\\m2x1{x}{1}+\\m2x1{x}{1}" to "\\m2x1{3x}{3}",
        "\\m2x1{1}{2}+1" to "!THE SIZES DON'T MATCH",
        "grad(x^{2}y+z)" to "\\m3x1{2xy}{x^{2}}{1}",
        "div(\\m3x1{x^{2}}{x y}{z})" to "3x+1",
        "curl(\\m3x1{-y}{x}{0})" to "\\m3x1{0}{0}{2}",
        "curl(grad(x^{2}y z+sin(x y)))" to "\\m3x1{0}{0}{0}",
        "div(curl(\\m3x1{x y}{y z^{2}}{e^{x}z}))" to "0",
        "lap(x^{2}+y^{2}+z^{2})" to "6",
        "\\d{t}{\\m2x1{cos(t)}{sin(t)}}" to "\\m2x1{-sin(t)}{cos(t)}",
    )

    @Test fun stepsAreReadable() {
        for (q in listOf("x^{2}-5x+6=0", "\\i{x^{2}e^{x}}{x}", "\\d{x}{\\f{sin(x)}{x^{2}+1}}", "\\q2{x+y=3}{x-y=1}", "curl(\\m3x1{y z}{x}{x^{2}})")) {
            val r = run(q)
            println("== $q")
            r.steps.forEach { st -> println("  ${st.title}   {${st.formula}}"); st.math.forEach { println("      $it"); Tokens.read(it) } }
            assertTrue(q, r.steps.isNotEmpty())
        }
    }

    /** Not a check: what the new things look like, to be read by a person. */
    /** How the answers look; whether they are right is checked in KnownTest. */
    @Test fun analysis() = table(
        "\\L{x}{0}{\\f{sin(x)}{x}}" to "1",
        "\\L{n}{∞}{(1+\\f{1}{n})^{n}}" to "e",
        "\\S{k}{1}{n}{k^{2}}" to "\\f{n(n+1)(2n+1)}{6}",
        "\\S{k}{1}{∞}{\\f{1}{k^{2}}}" to "\\f{π^{2}}{6}",
        "\\S{k}{0}{n}{2^{k}}" to "2^{n+1}-1",
        "\\P{k}{1}{n}{k}" to "n!",
        "\\R{z}{0}{\\f{e^{z}}{z^{2}}}" to "1",
        "x^{2}-5x+6>0" to "x<2 ; x>3",
        "x^{2}-5x+6≤0" to "2≤x≤3",
        "x^{2}+1<0" to "[NO SOLUTION]",
        "s^{2}+2ζ ω s+ω^{2}=0" to "s=-ω(ζ+\\s{ζ^{2}-1}) ; s=ω(-ζ+\\s{ζ^{2}-1})",
        "poles(\\f{s+1}{(s+1)(s+2)})" to "\"pole \"s=-2,\"Res\"=1 [s = -1: A ZERO AND A POLE CANCEL OUT]",
        "poles(\\f{sin(z)}{z})" to "\"zero \"z=πk [k IS ANY WHOLE NUMBER BUT 0]",
    )

    @Test fun gallery() {
        fun see(q: String, complex: String = "") = try {
            val r = Budget.within(6000) { Solver.run(Tokens.read(q), Env(complex = complex.split(",").toSet() - "")) }
            println("GAL $q" + (if (complex.isEmpty()) "" else "   [$complex complex]"))
            r.lines.forEach { println("GAL      ${it.exact}   ≈ ${it.decimal}   ${it.plain ?: ""}") }
            println("GAL    = ${r.exact} ${r.decimal} note=${r.note} about=${r.about} forms=${r.forms.map { "${it.first}: ${it.second}" }}")
            r.steps.forEach { st -> println("GAL        · ${st.title} {${st.formula}} ${st.math}") }
        } catch (e: MathError) { println("GAL $q → !${e.message}") }
        for (q in listOf("eig(\\m2x2{2}{1}{1}{2})", "eig(\\m2x2{1}{2}{3}{4})", "eig(\\m3x3{4}{1}{-1}{2}{5}{-2}{1}{1}{2})", "eig(\\m2x2{1}{1}{0}{1})", "eig(\\m3x3{1}{2}{3}{4}{5}{6}{7}{8}{10})", "eig(\\m2x2{a}{b}{c}{d})", "eig(\\m2x2{0}{-1}{1}{0})",
            "gradsph(r^{2}cos(θ))", "curlcyl(\\m3x1{0}{r}{0})", "lapsph(\\f{1}{r})", "divsph(\\m3x1{\\f{1}{r^{2}}}{0}{0})", "grad(r^{2})", "\\q2{x y=y}{x^{2}+y^{2}=4}", "\\a{\\f{1}{1+iω R C}}", "arg(\\f{1}{1+iω R C})", "Re(\\f{1}{1+iω R C})", "V=R I", "rank(\\m2x2{1}{2}{2}{4})", "sin(k)=\\f{1}{2}")) see(q)
        for (q in listOf("z+2conj(z)=3+i", "e^{z}=-1", "sin(z)=2", "z^{3}=8i", "z conj(z)", "e^{z}", "\\a{z}=2", "\\d{z}{\\a{z}}", "\\i{\\f{1}{z}}{z}", "Re(z^{2})", "\\s{z^{2}}", "z e^{z}=1")) see(q, "z")
    }

    @Test fun readsBackWhatItWrites() {
        assertEquals("a sinh(x)", Tokens.read("a sinh(x)").toString())
        val m = "\\m2x2{1}{x}{\\f{1}{2}}{0}"
        assertEquals(m, Tokens.read(m).toString())
        assertEquals("\\q2{x=1}{y=2}", Tokens.read("\\q2{x=1}{y=2}").toString())
    }
}
