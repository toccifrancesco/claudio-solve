package dev.claudio.solve

import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Editor
import dev.claudio.solve.edit.Tokens
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorTest {
    private fun edit(f: Editor.() -> Unit) = Editor().apply(f).root.toString()

    @Test fun fractionTakesWhatWasTyped() {
        assertEquals("1+\\f{23}{4}", edit { type("1", "+", "2", "3"); fraction(); type("4") })
        assertEquals("\\f{1+2}{3}", edit { type("(", "1", "+", "2", ")"); fraction(); type("3") })
        assertEquals("\\f{(1+2)(3)}{4}", edit { type("(", "1", "+", "2", ")", "(", "3", ")"); fraction(); type("4") })
        assertEquals("(\\f{1}{2}", edit { type("(", "1"); fraction(); type("2") })
        assertEquals("\\f{1}{}", edit { fraction(); type("1") })
        assertEquals("\\f{\\f{1}{2}}{3}", edit { type("1"); fraction(); type("2"); right(); fraction(); type("3") })
        assertEquals("\\f{1}{\\f{2}{3}}", edit { type("1"); fraction(); type("2"); fraction(); type("3") })
    }

    @Test fun openParenthesesCloseOnEquals() {
        fun closed(f: Editor.() -> Unit) = edit { f(); closeParentheses() }
        assertEquals("(1+2)", closed { type("(", "1", "+", "2") })
        assertEquals("sin(cos(x))", closed { type("sin", "(", "cos", "(", "x") })
        assertEquals("(1)+(2)", closed { type("(", "1", ")", "+", "(", "2") })
        assertEquals("1)+2", closed { type("1", ")", "+", "2") })
        // Each slot closes its own, as the parser reads it.
        assertEquals("(\\f{1}{2})", closed { type("(", "1"); fraction(); type("2") })
        assertEquals("\\f{(1)}{2}", closed { box(BoxKind.FRAC); type("(", "1"); down(); type("2") })
        assertEquals("\\s{(2+x)}+(3)", closed { box(BoxKind.SQRT); type("(", "2", "+", "x"); right(); type("+", "(", "3") })
        assertEquals("3", closed { type("3") })
    }

    @Test fun closingKeepsTheMeaning() {
        listOf(
            listOf("(", "1", "+", "2", "×", "(", "3", "−", "1"),
            listOf("2", "×", "(", "5", "−", "sin", "(", "π"),
            listOf("(", "(", "(", "4"),
        ).forEach { keys ->
            val open = Editor().apply { type(*keys.toTypedArray()) }.root
            val shut = Editor().apply { type(*keys.toTypedArray()); closeParentheses() }.root
            assertEquals(
                dev.claudio.solve.edit.Parser(open, dev.claudio.solve.edit.Env()).parse().toString(),
                dev.claudio.solve.edit.Parser(shut, dev.claudio.solve.edit.Env()).parse().toString(),
            )
        }
    }

    @Test fun movingAround() {
        assertEquals("\\f{19}{2}", edit { type("1"); fraction(); type("2"); up(); type("9") })
        assertEquals("\\f{1}{2}+3", edit { type("1"); fraction(); type("2"); right(); type("+", "3") })
        assertEquals("2^{3}+1", edit { type("2"); box(BoxKind.SUP); type("3"); down(); type("+", "1") })
        assertEquals("\\r{3}{8}", edit { box(BoxKind.ROOT); type("3"); right(); type("8") })
    }

    @Test fun logBaseLeadsIntoItsParenthesis() {
        val typed = edit { box(BoxKind.LOG); val base = row; right(); type("("); place(base, 0); type("2"); right(); type("8", ")") }
        assertEquals("\\l{2}(8)", typed)
    }

    @Test fun backspaceNeverSwallowsABlock() {
        assertEquals("\\f{1}{}", edit { type("1"); fraction(); type("2"); right(); backspace(); backspace() })
        assertEquals("1", edit { type("1"); fraction(); backspace() })
        assertEquals("", edit { type("sin", "("); backspace() })
        assertEquals("4", edit { type("4"); box(BoxKind.SUP, 0 to "2"); backspace(); backspace() })
        assertEquals("", edit { box(BoxKind.LOG); right(); type("("); repeat(3) { backspace() } })
        assertEquals("", edit { backspace() })
    }

    @Test fun calculusMatricesAndSystems() {
        assertEquals("\\i{x}{x}+1", edit { box(BoxKind.INTEGRAL, 1 to "x"); type("x"); right(); type("+", "1") })
        // A letter typed on the variable replaces it.
        assertEquals("\\i{}{t}", edit { box(BoxKind.INTEGRAL, 1 to "x"); place((root.items[0] as Box).slots[1], 1); type("t") })
        assertEquals("\\m2x2{1}{2}{3}{4}", edit { add(Box.matrix(2, 2)); type("1"); right(); type("2"); right(); type("3"); right(); type("4") })
        assertEquals("\\q2{x=1}{y=2}", edit { add(Box.system(2)); type("x", "=", "1"); right(); type("y", "=", "2") })
    }

    @Test fun limitsSumsAndInequalities() {
        assertEquals("\\L{x}{0}{\\f{1}{x}}+1", edit { box(BoxKind.LIMIT, 0 to "x"); type("0"); right(); type("1"); fraction(); type("x"); right(); right(); type("+", "1") })
        // The side stays behind the number.
        assertEquals("\\L{x}{2⁺}{x}", edit { box(BoxKind.LIMIT, 0 to "x", 1 to "⁺"); type("2"); right(); type("x") })
        assertEquals("\\S{k}{1}{∞}{k}", edit { box(BoxKind.SUM, 0 to "k", 2 to "∞"); type("1"); right(); type("k") })
        assertEquals("\\S{n}{}{}{}", edit { box(BoxKind.SUM, 0 to "k"); place((root.items[0] as Box).slots[0], 1); type("n") })
        assertEquals("x<3", edit { type("x", "<", "3") })
    }

    @Test fun wordsReadBack() {
        for (q in listOf("\"zero \"z=−3,  \"Res\"=\\f{1}{5}", "\"double pole \"z=0", "\"essential singularity \"z=0", "sin(x)+ANS", "poles(\\f{1}{s})")) {
            val r = Tokens.read(q)
            assertEquals(r.items.map { "${(it as? dev.claudio.solve.edit.Glyph)?.t}" }, Tokens.read(r.toString()).items.map { "${(it as? dev.claudio.solve.edit.Glyph)?.t}" })
        }
    }

    @Test fun rightGoesToWhatIsMissing() {
        assertEquals("\\L{x}{0⁻}{3}", edit { box(BoxKind.LIMIT, 0 to "x", 1 to "⁻"); type("0"); right(); type("3") })
        assertEquals("\\S{k}{1}{∞}{3}", edit { box(BoxKind.SUM, 0 to "k", 2 to "∞"); type("1"); right(); type("3") })
        assertEquals("\\S{k}{1}{5}{3}", edit { box(BoxKind.SUM, 0 to "k"); type("1"); right(); type("5"); right(); type("3") })
        // Once it's complete every place is a stop again.
        assertEquals("\\S{k}{1}{4∞}{3}", edit { box(BoxKind.SUM, 0 to "k", 2 to "∞"); type("1"); right(); type("3"); repeat(4) { left() }; right(); type("4") })
    }
}
