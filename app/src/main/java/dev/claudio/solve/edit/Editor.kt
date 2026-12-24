package dev.claudio.solve.edit

/** The expression being typed, and the cursor in it. */
class Editor(root: Row = Row()) {
    var root = root
        private set
    var row = root
        private set
    var at = root.items.size
        private set

    val isEmpty get() = root.isEmpty

    fun set(r: Row) {
        root = r
        row = r
        at = r.items.size
    }

    fun place(r: Row, index: Int) {
        row = r
        at = index.coerceIn(0, r.items.size)
    }

    fun type(vararg tokens: String) {
        // "d x": a letter typed on the variable takes its place.
        if (row.owner?.variable === row && tokens[0] in Tokens.variables) { row.items.clear(); at = 0 }
        tokens.forEach { put(Glyph(it)) }
    }

    /** Types a whole ready-made row, e.g. a result from the tape. */
    fun insert(r: Row) = r.copy().items.toList().forEach(::put)

    private fun put(i: Item) {
        row.add(i, at)
        at++
    }

    /** Adds a box and steps into its first empty slot. */
    fun box(kind: BoxKind, vararg filled: Pair<Int, String>) {
        val b = Box(kind)
        filled.forEach { (slot, text) -> Tokens.read(text).items.forEach { b.slots[slot].add(it) } }
        put(b)
        // The point of a one-sided limit comes with its sign: the number goes before it.
        b.slots.firstOrNull { s -> s.items.all { it is Glyph && it.t in Tokens.sides } }?.let { place(it, 0) }
    }

    fun add(b: Box) {
        put(b)
        place(b.slots[0], 0)
    }

    /** A fraction over whatever was just typed: "12 [a/b]" puts 12 on top and waits below. */
    fun fraction() {
        var from = at
        var depth = 0
        while (from > 0) {
            val g = row.items[from - 1]
            if (g is Glyph) {
                if (g.t == ")") depth++
                if (g.t == "(") { if (depth == 0) break; depth-- }
                if (depth == 0 && g.t in Tokens.binary) break
            }
            from--
        }
        // An exponent can't leave its base behind, and a lone function name can't go on top.
        val taken = row.items.subList(from, at).toList()
        val b = Box(BoxKind.FRAC)
        if (depth == 0 && taken.isNotEmpty() && (taken.last() as? Glyph)?.t !in Tokens.functions) {
            repeat(taken.size) { row.items.removeAt(from) }
            at = from
            unwrap(taken).forEach { b.slots[0].add(it) }
        }
        put(b)
        place(b.slots.first { it.isEmpty }, 0)
    }

    /**
     * Writes out the parentheses left open, in every row and slot, as the parser reads them anyway:
     * each one closes at the end of its own row. Extra closing ones are left alone. The cursor stays put.
     */
    fun closeParentheses() = close(root)

    private fun close(r: Row) {
        var open = 0
        r.items.forEach {
            if (it is Box) it.slots.forEach(::close)
            if (it is Glyph && it.t == "(") open++
            if (it is Glyph && it.t == ")" && open > 0) open--
        }
        repeat(open) { r.add(Glyph(")")) }
    }

    /** "(a+b)" → "a+b" when the parentheses wrap everything. */
    private fun unwrap(items: List<Item>): List<Item> {
        if ((items.first() as? Glyph)?.t != "(" || (items.last() as? Glyph)?.t != ")") return items
        var depth = 0
        items.forEachIndexed { i, it ->
            if (it is Glyph && it.t == "(") depth++
            if (it is Glyph && it.t == ")") depth--
            if (depth == 0 && i < items.lastIndex) return items
        }
        return items.subList(1, items.lastIndex).ifEmpty { items }
    }

    fun backspace() {
        if (at > 0) {
            val prev = row.items[at - 1]
            if (prev is Box && prev.typed.any { !it.isEmpty }) {
                // Step inside first; nothing disappears in one blow.
                prev.typed.last { !it.isEmpty }.let { place(it, it.items.size) }
                if (prev.kind == BoxKind.SUP || prev.kind == BoxKind.LOG) backspace()
                return
            }
            row.items.removeAt(--at)
            if (prev is Glyph && prev.t == "(" && at > 0) {
                val name = row.items[at - 1]
                if (name is Glyph && name.t in Tokens.functions) row.items.removeAt(--at)
                else if (name is Box && name.kind == BoxKind.LOG) backspace()
            }
            return
        }
        // At the start of a slot: the box opens up and its content stays.
        val b = row.owner ?: return
        if (b.kind == BoxKind.MATRIX || b.kind == BoxKind.SYSTEM) {
            val k = b.slots.indexOf(row)
            if (b.slots.any { !it.isEmpty }) { if (k > 0) place(b.slots[k - 1], b.slots[k - 1].items.size); return }
        }
        if (row === b.variable) return left()
        val parent = b.row ?: return
        val i = parent.items.indexOf(b)
        parent.items.removeAt(i)
        var n = i
        var caret = i
        b.typed.forEach { s ->
            if (s === row) caret = n
            s.items.forEach { parent.add(it, n++) }
        }
        place(parent, caret)
    }

    private val Box.variable get() = slots.getOrNull(kind.variable)
    /** The slots meant for typing: all but the variable's. */
    private val Box.typed get() = slots.filter { it !== variable }

    fun left() {
        if (at > 0) {
            val prev = row.items[at - 1]
            if (prev is Box) prev.typed.last().let { place(it, it.items.size) } else at--
            return
        }
        val b = row.owner ?: return
        val stops = if (row === b.variable) b.slots else b.typed
        val k = stops.indexOf(row)
        if (k > 0) place(stops[k - 1], stops[k - 1].items.size) else place(b.row!!, b.row!!.items.indexOf(b))
    }

    fun right() {
        val b = row.owner
        // While the rest is still empty, what the key wrote by itself is not a stop: the side in 0⁻, the ∞ of an endless sum.
        val filling = b != null && b.typed.last() !== row && b.typed.last().items.isEmpty()
        val side = filling && at > 0 && at == row.items.lastIndex && (row.items[at] as? Glyph)?.t in Tokens.sides
        if (at < row.items.size && !side) {
            val next = row.items[at]
            if (next is Box) place(next.typed.first(), 0) else at++
            return
        }
        if (b == null) return
        val k = b.typed.indexOf(row)
        if (k >= 0 && k < b.typed.lastIndex) {
            val next = b.typed.drop(k + 1)
            return place(next.firstOrNull { !filling || (it.items.singleOrNull() as? Glyph)?.t != "∞" } ?: next.last(), 0)
        }
        place(b.row!!, b.row!!.items.indexOf(b) + 1)
        // The base of a log leads straight into its parenthesis.
        if (b.kind == BoxKind.LOG && (row.items.getOrNull(at) as? Glyph)?.t == "(") at++
    }

    /** Between numerator and denominator, or out of an exponent. */
    fun up() = vertical(-1)
    fun down() = vertical(1)

    private fun vertical(step: Int) {
        var r: Row? = row
        while (r != null) {
            val b = r.owner ?: break
            val k = b.slots.indexOf(r) + step
            if (b.kind == BoxKind.FRAC && k in 0..1) {
                val target = b.slots[k]
                return place(target, if (r === row) minOf(at, target.items.size) else target.items.size)
            }
            val target = when (b.kind) {
                BoxKind.MATRIX -> k - step + step * b.cols
                BoxKind.SYSTEM, BoxKind.FACTORS -> k
                // The number of harmonics above, the period below.
                BoxKind.HARMONICS -> when { step < 0 && k - step != 3 -> 3; step > 0 && k - step >= 3 -> 1; else -> -1 }
                BoxKind.AREA -> if (k - step <= 1 && (step < 0) == (k - step == 0)) 1 - (k - step) else -1
                // The end above, the start below, what is added up beside them.
                BoxKind.SUM, BoxKind.PRODUCT, BoxKind.TAYLOR -> (if (step < 0) 2 else 1).takeIf { it != k - step } ?: -1
                BoxKind.LIMIT, BoxKind.RESIDUE -> if (step > 0 && k - step == 2) 1 else if (step < 0 && k - step == 1) 2 else -1
                else -> -1
            }
            if (target in b.slots.indices) return place(b.slots[target], minOf(at, b.slots[target].items.size))
            if (b.kind == BoxKind.SUP && step > 0) return place(b.row!!, b.row!!.items.indexOf(b) + 1)
            r = b.row
        }
        if (step < 0) (row.items.getOrNull(at - 1) as? Box)?.let { place(it.slots[0], it.slots[0].items.size) }
    }
}
