package dev.claudio.solve.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import dev.claudio.design.SpaceMono
import dev.claudio.design.TeColors
import dev.claudio.solve.cas.Coords
import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Item
import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Tokens
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Where a row ended up: the x of every cursor position, and its vertical reach. */
class RowPlace(val row: Row, val stops: FloatArray, val top: Float, val bottom: Float)

/** A laid-out expression, ready to draw. Origin is the top-left corner. */
class Scene(val width: Float, val height: Float, val baseline: Float, private val ink: List<DrawScope.() -> Unit>, val places: List<RowPlace>) {
    fun draw(scope: DrawScope) = ink.forEach { scope.it() }

    /** The cursor position closest to a touch, preferring the innermost row under the finger. */
    fun nearest(p: Offset): Pair<Row, Int>? {
        val best = places.minByOrNull { r ->
            val dx = max(0f, max(r.stops.first() - p.x, p.x - r.stops.last()))
            val dy = max(0f, max(r.top - p.y, p.y - r.bottom))
            dx * dx + dy * dy * 4 + (r.bottom - r.top) * 0.01f
        } ?: return null
        return best.row to best.stops.indices.minBy { abs(best.stops[it] - p.x) }
    }

    fun caret(row: Row, at: Int): Triple<Float, Float, Float>? =
        places.firstOrNull { it.row === row }?.let { Triple(it.stops[min(at, it.stops.lastIndex)], it.top, it.bottom) }
}

/**
 * Typesets a [Row]: stacked fractions, raised exponents, roots and parentheses that grow with
 * what they hold. [partials]: write ∂ when a derivative has other letters inside. [tint] prints everything in one color (key legends, dimmed tape).
 */
class MathLayout(private val measurer: TextMeasurer, private val density: Density, internal val imaginary: String = "j", private val partials: Boolean = true, private val digits: Boolean = false) {
    /** A block measured around its baseline; [put] emits the ink at a position. */
    private class Block(val w: Float, val up: Float, val down: Float, val put: Out.(x: Float, y: Float) -> Unit)

    private class Out {
        val ink = mutableListOf<DrawScope.() -> Unit>()
        val places = mutableListOf<RowPlace>()
    }

    private val texts = HashMap<String, TextLayoutResult>()

    private fun text(t: String, em: Float): TextLayoutResult = texts.getOrPut("$t@$em") {
        measurer.measure(t, TextStyle(fontFamily = SpaceMono, fontWeight = FontWeight.Bold, fontSize = with(density) { em.toSp() }), maxLines = 1, softWrap = false)
    }

    fun lay(row: Row, em: Float, tint: Color? = null): Scene {
        if (texts.size > 600) texts.clear()
        val b = line(row, em, em, 0, tint)
        val out = Out()
        b.put(out, 0f, b.up)
        return Scene(b.w, b.up + b.down, b.up, out.ink, out.places)
    }

    private fun line(row: Row, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val small = min(em, base)
        val minUp = small * 0.80f
        val minDown = small * 0.20f
        if (row.isEmpty) {
            // An empty box waiting to be filled; the top row just waits for the cursor.
            val w = if (row.owner == null) 0f else small * 0.56f
            return Block(w, minUp, minDown) { x, y ->
                if (w > 0f) ink += {
                    drawRect(tint ?: TeColors.Dim, Offset(x + w * .06f, y - small * .70f), Size(w * .88f, small * .72f), style = Stroke(max(1f, small * .05f)))
                }
                places += RowPlace(row, floatArrayOf(x + w / 2), y - minUp, y + minDown)
            }
        }

        // Pair the parentheses, so each one knows how tall and how deep it is.
        val match = IntArray(row.items.size) { -1 }
        val level = IntArray(row.items.size)
        val open = ArrayDeque<Int>()
        row.items.forEachIndexed { i, it ->
            if (it !is Glyph) return@forEachIndexed
            if (it.t == "(") { level[i] = depth + open.size; open.addLast(i) }
            if (it.t == ")") open.removeLastOrNull()?.let { o -> match[o] = i; match[i] = o; level[i] = level[o] }
        }

        val blocks = arrayOfNulls<Block>(row.items.size)
        var inside = 0
        row.items.forEachIndexed { i, it ->
            if (it is Glyph && it.t == "(") inside++
            if (it is Glyph && it.t == ")") inside = max(0, inside - 1)
            if (it !is Glyph || !it.isParen()) {
                blocks[i] = if (it is Box && it.kind == BoxKind.SUP) null
                else item(it, row.items.getOrNull(i - 1), small, base, depth + inside, tint)
            }
        }
        // Exponents sit on whatever they follow; parentheses wrap what is between them. Both from the inside out.
        fun settle(i: Int): Block = blocks[i] ?: run {
            val it = row.items[i]
            if (it is Glyph) {
                val (from, to) = when {
                    it.t == "(" -> i + 1 to (if (match[i] >= 0) match[i] else row.items.size)
                    match[i] >= 0 -> match[i] + 1 to i
                    else -> i to i
                }
                var up = minUp; var down = minDown
                for (k in from until to) settle(k).let { b -> up = max(up, b.up); down = max(down, b.down) }
                paren(it.t == "(", up, down, small, tint ?: if (match[i] < 0 && it.t == ")") Ink.Clear else Ink.level(level[i]))
            } else {
                val prev = if (i > 0) settle(i - 1) else null
                sup(it as Box, prev, small, base, depth, tint)
            }.also { blocks[i] = it }
        }
        for (i in row.items.indices) settle(i)

        // Parentheses left open are closed by a ghost at the end.
        val ghosts = if (tint == null && depth == 0) open.reversed().map { o ->
            blocks[o]!!.let { paren(false, it.up, it.down, small, TeColors.Faint) }
        } else emptyList()

        val all = blocks.map { it!! }
        val up = max(minUp, all.maxOf { it.up })
        val down = max(minDown, all.maxOf { it.down })
        return Block(all.sumOf { it.w.toDouble() }.toFloat() + ghosts.sumOf { it.w.toDouble() }.toFloat(), up, down) { x0, y ->
            var x = x0
            val stops = FloatArray(all.size + 1)
            all.forEachIndexed { i, b ->
                stops[i] = x
                b.put(this, x, y)
                x += b.w
            }
            stops[all.size] = x
            places += RowPlace(row, stops, y - minUp, y + minDown)
            ghosts.forEach { it.put(this, x, y); x += it.w }
        }
    }

    private fun Glyph.isParen() = t == "(" || t == ")"

    private fun item(it: Item, prev: Item?, em: Float, base: Float, depth: Int, tint: Color?): Block = when (it) {
        is Glyph -> glyph(it.t, prev, em, tint)
        is Box -> when (it.kind) {
            BoxKind.FRAC -> fraction(it, em, base, depth, tint)
            BoxKind.SQRT -> radical(null, it.slots[0], em, base, depth, tint)
            BoxKind.ROOT -> radical(it.slots[0], it.slots[1], em, base, depth, tint)
            BoxKind.ABS -> bars(it, em, base, depth, tint)
            BoxKind.LOG -> {
                val name = glyph("log", null, em, tint)
                val b = line(it.slots[0], shrink(em, base, .62f), base, depth + 1, tint)
                val drop = em * .26f
                Block(name.w + b.w + em * .05f, name.up, max(name.down, drop + b.down)) { x, y ->
                    name.put(this, x, y)
                    b.put(this, x + name.w, y + drop)
                }
            }
            BoxKind.INTEGRAL -> integral(null, null, it.slots[0], it.slots[1], em, base, depth, tint)
            BoxKind.AREA -> integral(it.slots[0], it.slots[1], it.slots[2], it.slots[3], em, base, depth, tint)
            BoxKind.DERIVATIVE, BoxKind.SLOPE -> derivative(it, em, base, depth, tint)
            BoxKind.MATRIX -> matrix(it, em, base, depth, tint)
            BoxKind.SYSTEM -> system(it, em, base, depth, tint)
            BoxKind.SUB -> line(it.slots[0], shrink(em, base, .58f), base, depth + 1, tint).let { b ->
                val drop = em * .24f
                Block(b.w + em * .04f, em * .5f, drop + b.down) { x, y -> b.put(this, x, y + drop) }
            }
            BoxKind.SUM, BoxKind.PRODUCT -> sum(it, em, base, depth, tint)
            BoxKind.LIMIT -> under("lim", it, "→", null, em, base, depth, tint)
            BoxKind.RESIDUE -> under("Res", it, "=", null, em, base, depth, tint)
            BoxKind.TAYLOR -> under("T", it, "=", it.slots[2], em, base, depth, tint)
            BoxKind.HARMONICS -> harmonics(it, em, base, depth, tint)
            BoxKind.FACTORS -> factors(it, em, base, depth, tint)
            BoxKind.SUP -> error("laid out with its base")
        }
    }

    /** Small print never goes below 45% of the line it belongs to. */
    private fun shrink(em: Float, base: Float, k: Float) = max(em * k, base * .45f)

    /** What signals and transforms are written with, and what stands above it. */
    private val symbols = mapOf("step" to ("u" to null), "delta" to ("δ" to null), "delta1" to ("δ′" to null), "delta2" to ("δ″" to null),
        "laplace" to ("ℒ" to null), "ilaplace" to ("ℒ" to "−1"), "fourier" to ("ℱ" to null), "ifourier" to ("ℱ" to "−1"))

    private fun glyph(t: String, prev: Item?, em: Float, tint: Color?): Block {
        val color = tint ?: if (digits && t.length == 1 && t[0] in 'A'..'F') dev.claudio.design.TeColors.White else Ink.of(t)
        if (t in Tokens.bitwise) return text(t, if (t[0].isLetter()) em * .78f else em).let { r ->
            val lead = if (prev == null || prev is Glyph && prev.t == "(") 0f else em * .3f
            Block(lead + r.size.width + em * .3f, em * .74f, em * .12f) { x, y -> ink += { drawText(r, color, Offset(x + lead, y - r.firstBaseline)) } }
        }
        if (t in Tokens.nablas) return nabla(t, prev != null, em, color)
        if (t == Tokens.TRANSPOSE) return text("T", em * .6f).let { r ->
            Block(r.size.width.toFloat(), em * .95f, em * .12f) { x, y -> ink += { drawText(r, color, Offset(x, y - em * .48f - r.firstBaseline)) } }
        }
        symbols[t]?.let { (name, up) ->
            val r = text(name, em); val high = up?.let { text(it, em * .55f) }
            val lead = if (prev != null && !(prev is Glyph && (prev.t in Tokens.binary || prev.t == "("))) em * .12f else 0f
            val w = r.size.width.toFloat()
            return Block(lead + w + (high?.size?.width ?: 0) + em * .04f, em * (if (high == null) .74f else .95f), em * .12f) { x, y ->
                ink += { drawText(r, color, Offset(x + lead, y - r.firstBaseline)); high?.let { drawText(it, color, Offset(x + lead + w, y - em * .42f - it.firstBaseline)) } }
            }
        }
        // y′′: marks of one sign, not two letters apart.
        if (t == Tokens.PRIME) return text(t, em).let { r -> Block(em * .3f, em * .74f, em * .12f) { x, y -> ink += { drawText(r, color, Offset(x + em * .15f - r.size.width / 2f, y - r.firstBaseline)) } } }
        val shown = if (t == "i") imaginary else t
        val unary = prev == null || prev is Glyph && (prev.t in Tokens.binary || prev.t == "(" || prev.t == ":" || prev.t == Tokens.EE && !digits || prev.t in Tokens.bitwise)
        val pad = when {
            t in Tokens.binary && !unary -> em * .16f
            t == "→" -> em * .6f
            t in setOf("±", "∓", "≈", "≠", "<") && !unary -> em * .16f
            t in Tokens.functions && prev != null && !unary -> em * .12f
            else -> 0f
        }
        val size = if (t == Tokens.ANS || t == Tokens.EE && !digits || t in setOf("mod", "nCr", "nPr")) em * .74f else em
        val r = text(shown, size)
        val after = if (t == ",") em * .55f else if (t == ":") em * .4f else pad
        return Block(r.size.width + pad + after, em * .74f, em * .12f) { x, y ->
            ink += { drawText(r, color, Offset(x + pad, y - r.firstBaseline)) }
        }
    }

    /** ∇, ∇·, ∇×, ∇²: no font of ours has it, so it is drawn. Outside x, y, z it carries its coordinates below. */
    private fun nabla(name: String, spaced: Boolean, em: Float, color: Color): Block {
        val coords = Coords.of(name)
        val t = name.removeSuffix(coords.suffix)
        val under = if (coords == Coords.CARTESIAN) null else text(coords.letters.joinToString(""), em * .46f)
        val drop = if (under == null) 0f else em * .2f
        val side = em * .62f
        val lead = if (spaced) em * .12f else 0f
        val mark = when (t) { "div" -> text("·", em); "curl" -> text("×", em * .8f); "lap" -> text("2", em * .55f); else -> null }
        val low = under?.size?.width ?: 0
        // The 2 of ∇² sits above the coordinates, the dot and the cross come after them.
        val at = if (t == "lap") 0 else low
        val tail = if (t == "lap") maxOf(low, mark!!.size.width) else low + (mark?.size?.width ?: 0)
        return Block(lead + side + em * .1f + tail, em * (if (t == "lap") .95f else .74f), em * .12f + drop) { x0, y ->
            val x = x0 + lead
            ink += {
                drawPath(Path().apply {
                    moveTo(x + em * .05f, y - em * .66f)
                    lineTo(x + side - em * .02f, y - em * .66f)
                    lineTo(x + side * .52f, y - em * .02f)
                    close()
                }, color, style = Stroke(em * .1f, join = StrokeJoin.Round))
                under?.let { drawText(it, color, Offset(x + side - em * .06f, y + drop - it.firstBaseline)) }
                mark?.let { m -> drawText(m, color, Offset(x + side + em * .03f + at, y - m.firstBaseline - if (t == "lap") em * .45f else 0f)) }
            }
        }
    }

    private fun join(a: Block, b: Block): Block =
        Block(a.w + b.w, max(a.up, b.up), max(a.down, b.down)) { x, y -> a.put(this, x, y); b.put(this, x + a.w, y) }

    private fun integral(lo: Row?, hi: Row?, body: Row, v: Row, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val f = line(body, em, base, depth + 1, tint)
        val small = shrink(em, base, .55f)
        val a = lo?.let { line(it, small, base, depth + 1, tint) }
        val b = hi?.let { line(it, small, base, depth + 1, tint) }
        val d = text("d", em)
        val name = line(v, em, base, depth + 1, tint)
        val color = tint ?: Ink.Calculus
        val up = max(f.up, em * .95f) + em * .12f
        val down = max(f.down, em * .35f) + em * .12f
        val sign = em * .62f
        // The sign leans, so the lower limit tucks in closer than the upper one.
        val limits = max((b?.w ?: 0f) + em * .12f, (a?.w ?: 0f) - em * .12f)
        val lead = sign + if (a == null) em * .1f else max(limits, 0f) + em * .12f
        val w = lead + f.w + em * .2f + d.size.width + name.w
        val top = if (b == null) up else max(up, up - em * .3f + b.up + b.down * .4f)
        val bottom = if (a == null) down else max(down, down - em * .2f + a.down + a.up * .55f)
        return Block(w, top, bottom) { x, y ->
            ink += {
                val h = up + down
                val hook = em * .17f
                drawPath(Path().apply {
                    moveTo(x + sign * .98f, y - up + hook * .7f)
                    cubicTo(x + sign * .86f, y - up - hook * .2f, x + sign * .62f, y - up - hook * .1f, x + sign * .56f, y - up + hook * 1.5f)
                    lineTo(x + sign * .44f, y - up + h - hook * 1.5f)
                    cubicTo(x + sign * .38f, y + down + hook * .1f, x + sign * .14f, y + down + hook * .2f, x + sign * .02f, y + down - hook * .7f)
                }, color, style = Stroke(em * .09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            b?.put?.invoke(this, x + sign + em * .1f, y - up + em * .3f - b.down * .4f)
            a?.put?.invoke(this, x + sign * .66f + em * .06f, y + down - em * .2f + a.up * .55f)
            f.put(this, x + lead, y)
            val end = x + lead + f.w + em * .2f
            ink += { drawText(d, color, Offset(end, y - d.firstBaseline)) }
            name.put(this, end + d.size.width, y)
        }
    }

    private fun word(t: String, em: Float, tint: Color?): Block = text(t, em).let { r ->
        Block(r.size.width.toFloat(), em * .74f, em * .12f) { x, y -> ink += { drawText(r, tint ?: Ink.Calculus, Offset(x, y - r.firstBaseline)) } }
    }

    /** What a sum or a limit applies to: in parentheses of its own when a + or a − could read as its end. */
    private fun whole(r: Row, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val f = line(r, em, base, depth + 1, tint)
        var open = 0
        val loose = r.items.withIndex().any { (i, it) ->
            if (it is Glyph && it.t == "(") open++
            if (it is Glyph && it.t == ")") open--
            i > 0 && open == 0 && it is Glyph && it.t in setOf("+", "−", "±", "∓") && (r.items[i - 1] as? Glyph)?.t != Tokens.EE
        }
        if (!loose) return f
        val c = tint ?: Ink.level(depth)
        return join(join(paren(true, f.up, f.down, em, c), f), paren(false, f.up, f.down, em, c))
    }

    /** lim, Res and T: a name with the variable and its point below, and maybe something above. */
    private fun under(name: String, b: Box, sign: String, above: Row?, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val small = shrink(em, base, .52f)
        val n = word(name, em, tint)
        val to = join(join(line(b.slots[0], small, base, depth + 1, tint), word(sign, small, tint)), line(b.slots[1], small, base, depth + 1, tint))
        val top = above?.let { line(it, small, base, depth + 1, tint) }
        val f = whole(b.slots.last(), em, base, depth, tint)
        val w = max(max(n.w, to.w), top?.w ?: 0f)
        val drop = em * .2f + to.up
        val rise = em * .82f + (top?.down ?: 0f)
        return Block(w + em * .22f + f.w, max(f.up, if (top == null) em * .74f else rise + top.up), max(f.down, drop + to.down)) { x, y ->
            n.put(this, x + (w - n.w) / 2, y)
            top?.put?.invoke(this, x + (w - top.w) / 2, y - rise)
            to.put(this, x + (w - to.w) / 2, y + drop)
            f.put(this, x + w + em * .22f, y)
        }
    }

    /** A periodic signal: "F" with the number of harmonics above, one period below, and what it is over that period. */
    private fun harmonics(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val small = shrink(em, base, .52f)
        fun part(k: Int) = line(b.slots[k], small, base, depth + 1, tint)
        val n = word("F", em, tint)
        val low = join(join(join(part(0), word(":", small, tint)), part(1)), join(word("…", small, tint), part(2)))
        val top = part(3)
        val f = whole(b.slots[4], em, base, depth, tint)
        val w = max(max(n.w, low.w), top.w)
        val drop = em * .2f + low.up
        val rise = em * .82f + top.down
        return Block(w + em * .22f + f.w, max(f.up, rise + top.up), max(f.down, drop + low.down)) { x, y ->
            n.put(this, x + (w - n.w) / 2, y)
            top.put(this, x + (w - top.w) / 2, y - rise)
            low.put(this, x + (w - low.w) / 2, y + drop)
            f.put(this, x + w + em * .22f, y)
        }
    }

    /** Zeros, poles and gain one under the other, each with its name. */
    private fun factors(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val inner = shrink(em, base, .8f)
        val names = listOf("○", "×", "K").map { word(it, inner, tint) }
        val rows = b.slots.map { line(it, inner, base, depth + 1, tint) }
        val left = names.maxOf { it.w } + em * .3f
        val gap = em * .2f
        val h = rows.sumOf { (it.up + it.down).toDouble() }.toFloat() + gap * 2
        val up = h / 2 + em * .3f
        val color = tint ?: Ink.Calculus
        return Block(left + rows.maxOf { it.w } + em * .5f, up + em * .08f, h - up + em * .08f) { x, y ->
            ink += { drawLine(color, Offset(x + em * .06f, y - up), Offset(x + em * .06f, y - up + h), em * .07f, StrokeCap.Round) }
            var at = y - up
            rows.forEachIndexed { k, r ->
                at += r.up
                names[k].put(this, x + em * .22f, at)
                r.put(this, x + em * .22f + left, at)
                at += r.down + gap
            }
        }
    }

    private fun sum(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val small = shrink(em, base, .52f)
        val lo = join(join(line(b.slots[0], small, base, depth + 1, tint), word("=", small, tint)), line(b.slots[1], small, base, depth + 1, tint))
        val hi = line(b.slots[2], small, base, depth + 1, tint)
        val f = whole(b.slots[3], em, base, depth, tint)
        val color = tint ?: Ink.Calculus
        val side = em * .8f
        val top = em * .92f
        val bottom = em * .26f
        val w = max(side, max(lo.w, hi.w))
        return Block(w + em * .16f + f.w, max(f.up, top + em * .1f + hi.down + hi.up), max(f.down, bottom + em * .08f + lo.up + lo.down)) { x, y ->
            val l = x + (w - side) / 2
            if (b.kind == BoxKind.PRODUCT) ink += {
                drawPath(Path().apply {
                    moveTo(l + side * .04f, y - top); lineTo(l + side * .96f, y - top)
                    moveTo(l + side * .24f, y - top); lineTo(l + side * .24f, y + bottom)
                    moveTo(l + side * .76f, y - top); lineTo(l + side * .76f, y + bottom)
                }, color, style = Stroke(em * .095f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else ink += {
                drawPath(Path().apply {
                    moveTo(l + side * .94f, y - top + em * .16f)
                    lineTo(l + side * .94f, y - top)
                    lineTo(l + side * .08f, y - top)
                    lineTo(l + side * .56f, y - (top - bottom) / 2)
                    lineTo(l + side * .08f, y + bottom)
                    lineTo(l + side * .94f, y + bottom)
                    lineTo(l + side * .94f, y + bottom - em * .16f)
                }, color, style = Stroke(em * .095f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            hi.put(this, x + (w - hi.w) / 2, y - top - em * .1f - hi.down)
            lo.put(this, x + (w - lo.w) / 2, y + bottom + em * .08f + lo.up)
            f.put(this, x + w + em * .16f, y)
        }
    }

    private fun derivative(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val color = tint ?: Ink.Calculus
        val small = shrink(em, base, .8f)
        // Other letters inside, or a ∂ in the formula tables, make it a partial derivative.
        val marked = (b.slots[0].items.firstOrNull() as? Glyph)?.t == "∂"
        val v = if (marked) Row().also { r -> b.slots[0].items.drop(1).forEach { i -> r.add(i.copy()) } } else b.slots[0]
        val own = v.toString()
        val partial = marked || partials && letters(b.slots[1]).any { it != own }
        val d = text(if (partial) "∂" else "d", small)
        val name = line(v, small, base, depth + 1, tint)
        val axis = em * .33f
        val w = d.size.width + name.w + em * .1f
        val bar = Block(w + em * .12f, axis + em * .1f + small * .8f, em * .1f - axis + small * .95f) { x, y ->
            val left = x + em * .06f
            ink += {
                drawRect(color, Offset(left, y - axis - em * .035f), Size(w, em * .07f))
                drawText(d, color, Offset(left + (w - d.size.width) / 2, y - axis - em * .14f - d.firstBaseline))
                drawText(d, color, Offset(left + em * .05f, y - axis + em * .14f + small * .72f - d.firstBaseline))
            }
            name.put(this, left + em * .05f + d.size.width, y - axis + em * .14f + small * .72f)
        }
        val f = line(b.slots[1], em, base, depth + 1, tint)
        val bare = b.slots[1].items.let { it.size == 1 || it.size == 2 && (it[1] as? Box)?.kind == BoxKind.SUB || wrapped(it) }
        val c = tint ?: Ink.level(depth)
        val body = if (bare) f else join(join(paren(true, f.up, f.down, em, c), f), paren(false, f.up, f.down, em, c))
        val all = join(bar, body)
        if (b.kind == BoxKind.DERIVATIVE) return all
        val at = line(b.slots[2], shrink(em, base, .58f), base, depth + 1, tint)
        val eq = text("$own=", shrink(em, base, .58f))
        val drop = max(all.down, em * .3f)
        return Block(all.w + em * .2f + eq.size.width + at.w, all.up, drop + at.down) { x, y ->
            all.put(this, x, y)
            val l = x + all.w + em * .1f
            ink += {
                drawLine(color, Offset(l, y - all.up), Offset(l, y + drop), em * .07f, StrokeCap.Round)
                drawText(eq, color, Offset(l + em * .08f, y + drop - eq.firstBaseline))
            }
            at.put(this, l + em * .08f + eq.size.width, y + drop)
        }
    }

    /** Already inside one pair of parentheses, from the first glyph to the last. */
    private fun wrapped(items: List<Item>): Boolean {
        var open = 0
        items.forEachIndexed { i, it ->
            if (it is Glyph && it.t == "(") open++
            if (it is Glyph && it.t == ")") open--
            if (open == 0) return i > 0 && i == items.lastIndex
        }
        return false
    }

    private fun letters(r: Row): List<String> = r.items.flatMap { i ->
        if (i is Glyph) listOfNotNull(i.t.takeIf { it in Tokens.variables || it in setOf("P", "Q", "R") }) else (i as Box).slots.flatMap(::letters)
    }

    private fun matrix(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val inner = shrink(em, base, .86f)
        val cells = b.slots.map { line(it, inner, base, depth + 1, tint) }
        val gapX = em * .5f
        val gapY = em * .26f
        val widths = (0 until b.cols).map { c -> (0 until b.rows).maxOf { r -> cells[r * b.cols + c].w } }
        val ups = (0 until b.rows).map { r -> (0 until b.cols).maxOf { c -> cells[r * b.cols + c].up } }
        val downs = (0 until b.rows).map { r -> (0 until b.cols).maxOf { c -> cells[r * b.cols + c].down } }
        val h = ups.sum() + downs.sum() + gapY * (b.rows - 1) + em * .2f
        val up = h / 2 + em * .33f
        val side = em * .34f
        val w = widths.sum() + gapX * (b.cols - 1) + side * 2
        val color = tint ?: Ink.Vector
        return Block(w, up, h - up) { x, y ->
            val top = y - up
            ink += {
                val arm = em * .16f
                for ((e, dir) in listOf(x + em * .1f to 1f, x + w - em * .1f to -1f)) drawPath(Path().apply {
                    moveTo(e + arm * dir, top); lineTo(e, top); lineTo(e, top + h); lineTo(e + arm * dir, top + h)
                }, color, style = Stroke(em * .08f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            var cy = top + em * .1f
            for (r in 0 until b.rows) {
                cy += ups[r]
                var cx = x + side
                for (c in 0 until b.cols) {
                    val cell = cells[r * b.cols + c]
                    cell.put(this, cx + (widths[c] - cell.w) / 2, cy)
                    cx += widths[c] + gapX
                }
                cy += downs[r] + gapY
            }
        }
    }

    private fun system(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val rows = b.slots.map { line(it, em, base, depth + 1, tint) }
        val gap = em * .22f
        val h = rows.sumOf { (it.up + it.down).toDouble() }.toFloat() + gap * (rows.size - 1)
        val up = h / 2 + em * .33f
        val side = em * .5f
        val color = tint ?: Ink.Vector
        return Block(side + rows.maxOf { it.w }, up, h - up) { x, y ->
            val top = y - up
            ink += {
                val r = em * .16f
                val m = x + em * .2f
                drawPath(Path().apply {
                    moveTo(m + r, top)
                    quadraticTo(m, top, m, top + r)
                    lineTo(m, top + h / 2 - r)
                    quadraticTo(m, top + h / 2, m - r * .8f, top + h / 2)
                    quadraticTo(m, top + h / 2, m, top + h / 2 + r)
                    lineTo(m, top + h - r)
                    quadraticTo(m, top + h, m + r, top + h)
                }, color, style = Stroke(em * .08f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            var cy = top
            rows.forEach { cell -> cell.put(this, x + side, cy + cell.up); cy += cell.up + cell.down + gap }
        }
    }

    private fun paren(left: Boolean, up: Float, down: Float, em: Float, color: Color): Block {
        val h = up + down
        val bend = min(em * .30f, h * .22f)
        val w = bend + em * .22f
        val stroke = Stroke(em * .085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        return Block(w, up + em * .03f, down + em * .03f) { x, y ->
            ink += {
                val near = if (left) x + w - em * .08f else x + em * .08f
                val far = if (left) near - bend else near + bend
                val top = y - up
                drawPath(Path().apply {
                    moveTo(near, top)
                    quadraticTo(far, top + min(h * .25f, em * .35f), far, top + min(h * .5f, em * .6f))
                    lineTo(far, top + h - min(h * .5f, em * .6f))
                    quadraticTo(far, top + h - min(h * .25f, em * .35f), near, top + h)
                }, color, style = stroke)
            }
        }
    }

    private fun sup(b: Box, prev: Block?, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val e = line(b.slots[0], shrink(em, base, .62f), base, depth + 1, tint)
        val lift = max(em * .42f, (prev?.up ?: 0f) - e.up * .45f) + max(0f, e.down - em * .16f)
        return Block(e.w + em * .06f, lift + e.up, max(em * .12f, e.down - lift)) { x, y -> e.put(this, x + em * .03f, y - lift) }
    }

    private fun fraction(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val inner = shrink(em, base, .86f)
        val n = line(b.slots[0], inner, base, depth + 1, tint)
        val d = line(b.slots[1], inner, base, depth + 1, tint)
        val axis = em * .33f
        val gap = em * .12f
        val bar = max(em * .075f, 2f)
        val w = max(n.w, d.w) + em * .24f
        val side = em * .08f
        val color = tint ?: Ink.level(depth)
        val lift = axis + bar / 2 + gap + n.down
        val drop = -axis + bar / 2 + gap + d.up
        return Block(w + side * 2, lift + n.up, drop + d.down) { x, y ->
            ink += { drawRect(color, Offset(x + side, y - axis - bar / 2), Size(w, bar)) }
            n.put(this, x + side + (w - n.w) / 2, y - lift)
            d.put(this, x + side + (w - d.w) / 2, y + drop)
        }
    }

    private fun radical(index: Row?, body: Row, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val b = line(body, em, base, depth + 1, tint)
        val k = index?.let { line(it, shrink(em, base, .5f), base, depth + 1, tint) }
        val color = tint ?: Ink.Shape
        val hook = em * .5f
        val lead = max(0f, (k?.w ?: 0f) - hook * .45f)
        val up = b.up + em * .16f
        val w = lead + hook + b.w + em * .12f
        val kUp = k?.let { em * .42f + it.down + it.up } ?: 0f
        return Block(w, max(up + em * .05f, kUp), b.down) { x, y ->
            val s = x + lead
            ink += {
                drawPath(Path().apply {
                    moveTo(s + em * .04f, y - em * .28f)
                    lineTo(s + hook * .32f, y - em * .34f)
                    lineTo(s + hook * .58f, y + b.down - em * .04f)
                    lineTo(s + hook * .92f, y - up)
                    lineTo(x + w - em * .04f, y - up)
                }, color, style = Stroke(em * .075f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            k?.put?.invoke(this, x, y - em * .42f - k.down)
            b.put(this, s + hook + em * .03f, y)
        }
    }

    private fun bars(b: Box, em: Float, base: Float, depth: Int, tint: Color?): Block {
        val v = line(b.slots[0], em, base, depth + 1, tint)
        val side = em * .24f
        val color = tint ?: Ink.Shape
        return Block(v.w + side * 2, v.up + em * .04f, v.down + em * .04f) { x, y ->
            ink += {
                listOf(x + side / 2, x + v.w + side * 1.5f).forEach {
                    drawLine(color, Offset(it, y - v.up), Offset(it, y + v.down), em * .08f, StrokeCap.Round)
                }
            }
            v.put(this, x + side, y)
        }
    }
}
