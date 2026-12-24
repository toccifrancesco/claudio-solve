package dev.claudio.solve.edit

/** Where books and calculators disagree, what this one means by the line on the display. */
object Facts {
    private val angles = setOf("sin", "cos", "tan", "asin", "acos", "atan", "arg")
    private val manyValued = setOf("ln", "log", "asin", "acos", "atan", "asinh", "acosh", "atanh")

    /** [degrees] is null where a key already says it; [symbolic] is the mode without a key for it. */
    fun of(row: Row, symbolic: Boolean, degrees: Boolean?, result: Result?): List<String> = listOfNotNull(
        when {
            !holds(row) { it is Glyph && it.t in angles } -> null
            symbolic -> "ANGLES IN RADIANS"
            degrees != null -> if (degrees) "ANGLES IN DEGREES" else "ANGLES IN RADIANS"
            else -> null
        },
        "log IS IN BASE 10, ln IN BASE e".takeIf { symbolic && holds(row) { it is Glyph && it.t == "log" } },
        divided(row),
        "THE PRINCIPAL VALUE, ONE OF MANY".takeIf { result != null && principal(row, result) },
    )

    private fun holds(r: Row, what: (Item) -> Boolean): Boolean = r.items.any { what(it) || it is Box && it.slots.any { s -> holds(s, what) } }

    /** 1 ÷ 2π: the product without its sign is done first. Not everyone reads it that way. */
    fun divided(r: Row): String? {
        val all = r.items
        for (at in all.indices) {
            if ((all[at] as? Glyph)?.t != "÷") continue
            val (end, factors) = run(all, at + 1)
            if (factors < 2) continue
            val run = all.subList(at + 1, end)
            // Boxes have no short way to be written down here.
            val text = if (run.all { it is Glyph }) run.joinToString("") { (it as Glyph).t } else ""
            return if (text.length in 1..14) "READ AS ÷($text)" else "WITHOUT ITS ×, A PRODUCT COMES BEFORE ÷"
        }
        return all.firstNotNullOfOrNull { i -> (i as? Box)?.slots?.firstNotNullOfOrNull(::divided) }
    }

    /** Where the product that begins at [from] ends, and how many factors it has. */
    private fun run(all: List<Item>, from: Int): Pair<Int, Int> {
        var i = from; var factors = 0
        while ((all.getOrNull(i) as? Glyph)?.t.let { it == "−" || it == "+" }) i++
        while (i < all.size) {
            val g = all[i]
            if (g is Box) { if (g.kind != BoxKind.SUP && g.kind != BoxKind.SUB) factors++; i++; if (g.kind == BoxKind.LOG) i = past(all, i); continue }
            val t = (g as Glyph).t
            when {
                t in Tokens.binary || t == ")" || t == "," -> return i to factors
                t == "!" || t == "%" || t == Tokens.TRANSPOSE || t == Tokens.PRIME -> i++
                t[0].isDigit() || t == "." -> {
                    factors++
                    while (i < all.size) { val d = (all[i] as? Glyph)?.t ?: break; if (d[0].isDigit() || d == ".") i++ else if (d == Tokens.EE) { i++; if ((all.getOrNull(i) as? Glyph)?.t.let { it == "−" || it == "+" }) i++ } else break }
                }
                t in Tokens.functions -> { factors++; i++; if ((all.getOrNull(i) as? Box)?.kind == BoxKind.SUP) i++; i = past(all, i) }
                t == "(" -> { factors++; i = past(all, i) }
                else -> { factors++; i++ }
            }
        }
        return i to factors
    }

    /** After the parenthesis that opens at [at], if one does. */
    private fun past(all: List<Item>, at: Int): Int {
        if ((all.getOrNull(at) as? Glyph)?.t != "(") return at
        var depth = 0
        for (k in at until all.size) when ((all[k] as? Glyph)?.t) { "(" -> depth++; ")" -> if (--depth == 0) return k + 1 }
        return all.size
    }

    /** ln(−1) = jπ, but also 3jπ, −jπ…: worth saying when such a function brought in the complex numbers. */
    private fun principal(row: Row, r: Result): Boolean {
        if (r.lines.isNotEmpty() || r.note != null || holds(row) { it is Glyph && (it.t == Tokens.EQUALS || it.t in Tokens.relations || it.t in Tokens.variables) }) return false
        val i = { x: Item -> x is Glyph && x.t == "i" }
        if (r.exact?.let { holds(it, i) } != true && 'i' !in r.decimal) return false
        val given = holds(row, i)
        return holds(row) { x ->
            when {
                x is Glyph -> x.t in manyValued
                x !is Box -> false
                x.kind == BoxKind.LOG -> true
                x.kind == BoxKind.SQRT || x.kind == BoxKind.ROOT -> !given || holds(x.slots.last(), i)
                x.kind == BoxKind.SUP -> holds(x.slots[0]) { it is Box && it.kind == BoxKind.FRAC || it is Glyph && (it.t == "÷" || it.t == ".") } && (!given || holds(row, i))
                else -> false
            }
        }
    }
}
