package dev.claudio.solve.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.SpaceMono
import dev.claudio.design.TeColors
import dev.claudio.solve.graph.Frame
import dev.claudio.solve.graph.Path2
import dev.claudio.solve.graph.Tick
import dev.claudio.solve.graph.Ticks
import dev.claudio.solve.graph.View
import kotlin.math.abs
import kotlin.math.hypot

/** The curves in order, each in its own color. */
internal val curveInks = listOf(Ink.Second, Ink.Log, Ink.Shape, Ink.Value, Ink.Operator, Ink.Calculus)
internal fun curveInk(i: Int) = curveInks[i % curveInks.size]

/** What a finger does on a graph. */
internal class Touch(
    /** One finger, by this much; false from [grab] leaves the paper to be moved. */
    val drag: (Offset) -> Unit,
    /** Two fingers: how much wider and taller they are than before, around where they are. */
    val pinch: (Float, Float, Offset) -> Unit,
    val tap: (Offset) -> Unit,
    /** The finger lands here: true when it takes hold of something. */
    val grab: (Offset) -> Boolean = { false },
    val pull: (Offset) -> Unit = {},
)

/** One finger moves (or pulls what it grabbed), two stretch, a short touch is a tap. */
@Composable
internal fun Modifier.touch(t: Touch): Modifier {
    val now by rememberUpdatedState(t)
    return pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown()
            first.consume()
            val held = now.grab(first.position)
            var moved = false
            var alone = true
            var before = listOf(first.position)
            while (true) {
                val e = awaitPointerEvent()
                val down = e.changes.filter { it.pressed }
                e.changes.forEach { it.consume() }
                if (down.isEmpty()) break
                val at = down.take(2).map { it.position }
                if (at.size == 1 && before.size == 1) {
                    if (!moved && (at[0] - first.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (moved) { if (held) now.pull(at[0]) else now.drag(at[0] - before[0]) }
                } else if (at.size == 2 && before.size == 2) {
                    alone = false; moved = true
                    fun spread(p: List<Offset>, axis: (Offset) -> Float) = abs(axis(p[0]) - axis(p[1]))
                    // Fingers side by side say nothing about the height, and the other way round.
                    val least = 56.dp.toPx()
                    fun ratio(axis: (Offset) -> Float) = if (spread(before, axis) > least && spread(at, axis) > least) spread(at, axis) / spread(before, axis) else 1f
                    val middle = (at[0] + at[1]) / 2f
                    now.pinch(ratio { it.x }, ratio { it.y }, middle)
                    now.drag(middle - (before[0] + before[1]) / 2f)
                }
                before = at
                if (!moved) before = listOf(first.position)
            }
            if (!moved && alone) now.tap(first.position)
        }
    }
}

/** Labels are measured once per text and size. */
internal class Lettering(private val measurer: TextMeasurer) {
    private val known = HashMap<String, TextLayoutResult>()
    fun of(t: String, sp: Float = 9.5f): TextLayoutResult {
        if (known.size > 500) known.clear()
        return known.getOrPut("$t@$sp") { measurer.measure(t, TextStyle(fontFamily = SpaceMono, fontWeight = FontWeight.Bold, fontSize = sp.sp), softWrap = false, maxLines = 1) }
    }
}

/** A plane with its grid, its axes and whatever [content] draws on it, with [over] on top of the numbers too. With [square] a unit is as long up as it is across. */
@Composable
internal fun Paper(frame: Frame, square: Boolean, turns: Boolean, across: String, up: String, letters: Lettering, modifier: Modifier, about: String, touch: Touch, over: DrawScope.(View) -> Unit = {}, content: DrawScope.(View) -> Unit) {
    Canvas(modifier.clipToBounds().touch(touch).semantics { contentDescription = about }) {
        val v = View(frame, size.width.toDouble(), size.height.toDouble())
        val gap = 62.dp.toPx()
        val tx = Ticks.of(frame.x0, frame.x1, (size.width / gap).toInt().coerceAtLeast(2), turns)
        val ty = Ticks.of(frame.y0, frame.y1, (size.height / (if (square) gap else 58.dp.toPx())).toInt().coerceAtLeast(2))
        grid(v, tx, ty)
        content(v)
        labels(v, tx, ty, across, up, letters)
        over(v)
    }
}

internal val Fine = Color(0xFF141414)
internal val Coarse = Color(0xFF2C2C2C)

private fun DrawScope.grid(v: View, tx: List<Tick>, ty: List<Tick>) {
    for (pass in 0..1) {
        for (t in tx) if ((t.label != null) == (pass == 1)) v.px(t.at).toFloat().let { x -> drawLine(if (pass == 1) Coarse else Fine, Offset(x, 0f), Offset(x, size.height), 1f) }
        for (t in ty) if ((t.label != null) == (pass == 1)) v.py(t.at).toFloat().let { y -> drawLine(if (pass == 1) Coarse else Fine, Offset(0f, y), Offset(size.width, y), 1f) }
    }
    val x = v.px(0.0).toFloat(); val y = v.py(0.0).toFloat()
    val w = 1.2.dp.toPx()
    if (x in 0f..size.width) drawLine(TeColors.Dim, Offset(x, 0f), Offset(x, size.height), w)
    if (y in 0f..size.height) drawLine(TeColors.Dim, Offset(0f, y), Offset(size.width, y), w)
}

/** Numbers along the axes, or along the border when the axis is out of sight. */
private fun DrawScope.labels(v: View, tx: List<Tick>, ty: List<Tick>, across: String, up: String, letters: Lettering) {
    val pad = 4.dp.toPx()
    val x0 = v.px(0.0).toFloat(); val y0 = v.py(0.0).toFloat()
    val back = TeColors.Black.copy(alpha = .72f)
    fun put(r: TextLayoutResult, x: Float, y: Float, c: Color) {
        drawRect(back, Offset(x - 1.dp.toPx(), y), androidx.compose.ui.geometry.Size(r.size.width + 2.dp.toPx(), r.size.height.toFloat()))
        drawText(r, c, Offset(x, y))
    }
    val name = letters.of(across, 13f)
    val upName = letters.of(up, 13f)
    val upX = (x0 - upName.size.width - pad).coerceIn(pad, size.width - upName.size.width - pad)
    val rowY = (y0 + pad).coerceIn(pad, size.height - name.size.height - pad)
    for (t in tx) {
        val r = letters.of(t.label ?: continue)
        val x = v.px(t.at).toFloat() - r.size.width / 2
        if (abs(t.at) < v.frame.w * 1e-9 && y0 in 0f..size.height) continue
        if (x < 0 || x + r.size.width > size.width - name.size.width - 3 * pad) continue
        // With the axis at the very top its numbers would run into the other axis' letter.
        if (rowY < upName.size.height && x < upX + upName.size.width + pad && x + r.size.width > upX - pad) continue
        put(r, x, rowY, TeColors.Dim)
    }
    for (t in ty) {
        val r = letters.of(t.label ?: continue)
        val y = v.py(t.at).toFloat() - r.size.height / 2
        if (abs(t.at) < v.frame.h * 1e-9 && x0 in 0f..size.width) continue
        if (y < upName.size.height + pad || y + r.size.height > size.height) continue
        val x = (x0 - r.size.width - pad).coerceIn(pad, size.width - r.size.width - pad)
        if (y0 in 0f..size.height && abs(y + r.size.height / 2 - rowY - r.size.height / 2) < r.size.height * .8f) continue
        put(r, x, y, TeColors.Dim)
    }
    put(name, size.width - name.size.width - pad, rowY - 2.dp.toPx(), TeColors.White)
    put(upName, upX, 0f, TeColors.White)
}

internal fun DrawScope.strokes(all: List<Path2>, color: Color, width: Float) {
    val p = Path()
    for (s in all) for (i in 0 until s.size) if (i == 0) p.moveTo(s.xy[0], s.xy[1]) else p.lineTo(s.xy[2 * i], s.xy[2 * i + 1])
    drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The nearest point of some strokes to a touch: x, y and how far. */
internal fun nearest(all: List<Path2>, p: Offset): Triple<Float, Float, Float>? {
    var best: Triple<Float, Float, Float>? = null
    for (s in all) for (i in 0 until s.size - 1) {
        val a = Offset(s.xy[2 * i], s.xy[2 * i + 1]); val b = Offset(s.xy[2 * i + 2], s.xy[2 * i + 3])
        val d = b - a
        val k = if (d.getDistanceSquared() == 0f) 0f else (((p - a).x * d.x + (p - a).y * d.y) / d.getDistanceSquared()).coerceIn(0f, 1f)
        val q = a + d * k
        val far = hypot(q.x - p.x, q.y - p.y)
        if (best == null || far < best.third) best = Triple(q.x, q.y, far)
    }
    return best
}
