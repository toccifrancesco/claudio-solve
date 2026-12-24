package dev.claudio.solve.edit

import dev.claudio.solve.math.Letters

/*
 * What is on the display: rows of glyphs, where some glyphs (a fraction, a root, an exponent) hold
 * rows of their own. A row can be written out as plain text and read back, for storage and tests:
 * \f{1}{2} fraction, ^{2} exponent, \s{x} square root, \r{3}{x} root, \l{2} log with a base, \a{x} |x|,
 * \i{f}{x} integral, \I{a}{b}{f}{x} definite integral, \d{x}{f} derivative, \D{x}{f}{2} derivative at a point,
 * \m2x3{..}x6 matrix, \q2{..}{..} system of equations.
 * \S{k}{1}{n}{f} sum, \P{k}{1}{n}{f} product, \L{x}{0}{f} limit (0⁺ and 0⁻ from one side), \T{x}{a}{n}{f} Taylor series up to n,
 * \R{z}{a}{f} residue. Only in the formula tables: _{1} subscript, "cot" a word in one piece.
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
            val before = (items.getOrNull(i - 1) as? Glyph)?.t
            if (before != null && it is Glyph && it.t.length > 1 && before.length == 1 && before[0] in 'a'..'z' && !endsWith(" ")) append(' ')
            append(it)
            // "a" before "sinh" must not read back as "asinh", nor s·i·n as a sine.
            if (it is Glyph && it.t.length == 1 && it.t[0].isLetter()) {
                val ahead = buildString { for (k in i until minOf(items.size, i + 8)) append((items[k] as? Glyph ?: break).t) }
                if (Tokens.startsWord(ahead)) append(' ')
            }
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
    /** A word of an answer ("double pole ") keeps its quotes, or it would read back as single letters. */
    override fun toString() = if (t.length > 1 && !Tokens.isToken(t)) "\"$t\"" else t
}

/** [variable] is the slot naming the variable: it comes filled in, and the cursor passes it by. */
enum class BoxKind(val code: String, val slots: Int, val variable: Int = -1) {
    FRAC("\\f", 2), SUP("^", 1), SQRT("\\s", 1), ROOT("\\r", 2), LOG("\\l", 1), ABS("\\a", 1),
    INTEGRAL("\\i", 2, 1), AREA("\\I", 4, 3), DERIVATIVE("\\d", 2, 0), SLOPE("\\D", 3, 0),
    MATRIX("\\m", 0), SYSTEM("\\q", 0), SUB("_", 1), SUM("\\S", 4, 0), LIMIT("\\L", 3, 0),
    PRODUCT("\\P", 4, 0), TAYLOR("\\T", 4, 0), RESIDUE("\\R", 3, 0),
    /** A periodic signal: its letter, from, to, how many harmonics, and what it is over that stretch. */
    HARMONICS("\\F", 5, 0),
    /** A transfer function from its zeros, its poles and its gain. */
    FACTORS("\\Z", 3),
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
    /** ∇ in the coordinates its name ends with: "div" is Cartesian, "divcyl" and "divsph" are not. */
    val nablas = listOf("", "cyl", "sph").flatMap { c -> listOf("grad", "div", "curl", "lap").map { it + c } }
    /** The first ∇ of a row that isn't Cartesian, if any. */
    fun curved(r: Row): String? = r.items.firstNotNullOfOrNull { i ->
        if (i is Glyph) i.t.takeIf { it in nablas && (it.endsWith("cyl") || it.endsWith("sph")) } else (i as Box).slots.firstNotNullOfOrNull(::curved)
    }
    /** Whether a box of these kinds, or a word like "poles", is anywhere in the row. */
    fun holds(r: Row, kinds: Set<BoxKind>, vararg words: String): Boolean = r.items.any { i ->
        if (i is Glyph) i.t in words else i is Box && (i.kind in kinds || i.slots.any { holds(it, kinds, *words) })
    }
    /** To the other side and back. */
    val transforms = listOf("laplace", "ilaplace", "fourier", "ifourier")
    const val ANS = "ANS"
    /** y′: only after the unknown of a differential equation. */
    const val PRIME = "′"
    const val EE = "E"
    val functions = listOf(
        "asinh", "acosh", "atanh", "asin", "acos", "atan", "sinh", "cosh", "tanh",
        "sin", "cos", "tan", "conj", "ln", "log", "Re", "Im", "arg", "det", "tr", "rank", "eig", "poles",
        "step", "delta1", "delta2", "delta", "bode", "nyquist",
    ) + transforms + nablas
    val variables = Letters.all
    const val EQUALS = "="
    const val TRANSPOSE = "ᵀ"
    /** What programmers write between and before integers. */
    val bitwise = setOf("AND", "OR", "XOR", "NAND", "NOR", "NOT", "BSWAP", "<<", ">>", ">>>", "ROL", "ROR")
    val relations = setOf("<", ">", "≤", "≥")
    /** A limit's point approached from one side only. */
    val sides = setOf("⁺", "⁻")
    val binary = setOf("+", "−", "×", "÷", "mod", "nCr", "nPr", "•", EQUALS) + relations
    private val all = (functions + binary + listOf(ANS, EE, "π", "e", "i", "(", ")", "!", "%", ".", "∞", TRANSPOSE, PRIME) + variables + ('0'..'9').map { "$it" })
        .sortedByDescending { it.length }
    private val known = all.toSet()
    fun isToken(t: String) = t in known
    private val words = all.filter { it.length > 1 }.groupBy { it[0] }
    fun startsWord(text: String) = words[text[0]]?.any { text.startsWith(it) } == true

    /** The letters in a row, each once. */
    fun letters(r: Row): Set<String> = r.items.flatMapTo(LinkedHashSet()) { i ->
        if (i is Glyph) setOf(i.t).filter { it in variables } else (i as Box).slots.flatMap(::letters)
    }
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
