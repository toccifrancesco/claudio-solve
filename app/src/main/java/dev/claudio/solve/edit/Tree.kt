package dev.claudio.solve.edit

/*
 * What is on the display: rows of glyphs, where some glyphs (a fraction, a root, an exponent) hold
 * rows of their own. A row can be written out as plain text and read back, for storage and tests:
 * \f{1}{2} fraction, ^{2} exponent, \s{x} square root, \r{3}{x} root, \l{2} log with a base, \a{x} |x|,
 * \i{f}{x} integral, \I{a}{b}{f}{x} definite integral, \d{x}{f} derivative, \D{x}{f}{2} derivative at a point,
 * \m2x3{..}x6 matrix, \q2{..}{..} system of equations.
 * Only in the formula tables: _{1} subscript, \S{k=1}{n}{f} sum, \L{x→0}{f} limit, "cot" a word in one piece.
 */

class Row(val items: MutableList<Item> = mutableListOf()) {
    /** The glyph this row is a slot of; null for the top row. */
    var owner: Box? = null
    val isEmpty get() = items.isEmpty()

    fun add(i: Item, at: Int = items.size) {
        items.add(at, i)
        i.row = this
    }

    fun copy(): Row = Row().also { r -> items.forEach { r.add(it.copy()) } }

    override fun toString() = buildString {
        items.forEachIndexed { i, it ->
            // "a" before "sinh" must not read back as "asinh".
            val before = (items.getOrNull(i - 1) as? Glyph)?.t
            if (before != null && it is Glyph && it.t.length > 1 && before.length == 1 && before[0] in 'a'..'z') append(' ')
            append(it)
        }
    }
}

sealed class Item {
    var row: Row? = null
    abstract fun copy(): Item
}

/** One printed symbol: a digit, an operator, "sin", "ANS". */
class Glyph(val t: String) : Item() {
    override fun copy() = Glyph(t)
    override fun toString() = t
}

/** [variable] is the slot naming the variable: it comes filled in, and the cursor passes it by. */
enum class BoxKind(val code: String, val slots: Int, val variable: Int = -1) {
    FRAC("\\f", 2), SUP("^", 1), SQRT("\\s", 1), ROOT("\\r", 2), LOG("\\l", 1), ABS("\\a", 1),
    INTEGRAL("\\i", 2, 1), AREA("\\I", 4, 3), DERIVATIVE("\\d", 2, 0), SLOPE("\\D", 3, 0),
    MATRIX("\\m", 0), SYSTEM("\\q", 0), SUB("_", 1), SUM("\\S", 3), LIMIT("\\L", 2),
}

/** [cols] only matters for a matrix, whose slots run row by row. */
class Box(val kind: BoxKind, val slots: List<Row> = List(kind.slots) { Row() }, val cols: Int = 1) : Item() {
    init { slots.forEach { it.owner = this } }
    val rows get() = slots.size / cols
    override fun copy() = Box(kind, slots.map { it.copy() }, cols)
    override fun toString() = kind.code + size() + slots.joinToString("") { "{$it}" }
    private fun size() = when (kind) {
        BoxKind.MATRIX -> "${rows}x$cols"
        BoxKind.SYSTEM -> "${slots.size}"
        else -> ""
    }

    companion object {
        fun matrix(rows: Int, cols: Int) = Box(BoxKind.MATRIX, List(rows * cols) { Row() }, cols)
        fun system(n: Int) = Box(BoxKind.SYSTEM, List(n) { Row() })
    }
}

object Tokens {
    const val ANS = "ANS"
    const val EE = "E"
    val functions = listOf(
        "asinh", "acosh", "atanh", "asin", "acos", "atan", "sinh", "cosh", "tanh",
        "sin", "cos", "tan", "conj", "ln", "log", "Re", "Im", "arg", "det", "grad", "div", "curl", "lap",
    )
    val variables = listOf("x", "y", "z", "t", "a", "b", "c")
    const val EQUALS = "="
    const val TRANSPOSE = "ᵀ"
    val binary = setOf("+", "−", "×", "÷", "mod", "nCr", "nPr", "•", EQUALS)
    private val all = (functions + binary + listOf(ANS, EE, "π", "e", "i", "(", ")", "!", "%", ".", "∞", TRANSPOSE) + variables + ('0'..'9').map { "$it" })
        .sortedByDescending { it.length }
    private val ascii = mapOf('-' to "−", '*' to "×", '/' to "÷", '·' to "×")

    fun read(text: String): Row {
        var i = 0
        fun row(top: Boolean): Row {
            val out = Row()
            while (i < text.length) {
                if (text[i] == '}') { if (top) throw IllegalArgumentException(text); break }
                if (text[i] == ' ') { i++; continue }
                val kind = BoxKind.entries.firstOrNull { text.startsWith(it.code, i) }
                if (kind != null) {
                    i += kind.code.length
                    var cols = 1
                    val count = when (kind) {
                        BoxKind.MATRIX -> { val r = text[i].digitToInt(); cols = text[i + 2].digitToInt(); i += 3; r * cols }
                        BoxKind.SYSTEM -> text[i++].digitToInt()
                        else -> kind.slots
                    }
                    out.add(Box(kind, List(count) {
                        require(text.getOrNull(i) == '{') { text }
                        i++
                        row(false).also {
                            require(text.getOrNull(i) == '}') { text }
                            i++
                        }
                    }, cols))
                    continue
                }
                if (text[i] == '"') {
                    val end = text.indexOf('"', i + 1)
                    require(end > 0) { text }
                    out.add(Glyph(text.substring(i + 1, end)))
                    i = end + 1
                    continue
                }
                val mapped = ascii[text[i]]
                if (mapped != null) { out.add(Glyph(mapped)); i++; continue }
                // Letters that only formulas use (f, g, n...) stand for themselves.
                val t = all.firstOrNull { text.startsWith(it, i) } ?: text[i].toString()
                out.add(Glyph(t))
                i += t.length
            }
            return out
        }
        return row(true)
    }
}
