package dev.claudio.solve.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import dev.claudio.solve.cas.s
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.graph.Fit
import dev.claudio.solve.graph.Flat
import dev.claudio.solve.graph.Frame
import dev.claudio.solve.graph.Mark
import dev.claudio.solve.graph.MarkKind
import dev.claudio.solve.graph.Path2
import dev.claudio.solve.graph.Plane
import dev.claudio.solve.graph.PlaneScene
import dev.claudio.solve.graph.Plots
import dev.claudio.solve.graph.Relief
import dev.claudio.solve.graph.Scene2
import dev.claudio.solve.graph.Ticks
import dev.claudio.solve.graph.View
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.numeric
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import dev.claudio.solve.graph.Loop
import dev.claudio.solve.graph.Response
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

private val GainInk = Ink.Second
private val PhaseInk = Ink.Log

/** The same transfer function as a Bode pair or as a Nyquist curve; the choice is on the chips below. */
@Composable
internal fun LoopGraph(plot: Loop, nyquist: Boolean, values: Map<String, Double>, math: MathLayout, letters: Lettering, fits: Int, modifier: Modifier) {
    val r = remember(plot, values) { try { Response(plot, values) } catch (_: MathError) { null } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            MathTag(remember(plot) { Tokens.read("H(${plot.s})=${plot.label.let { t -> if (t.startsWith("(") && t.endsWith(")")) t.drop(1).dropLast(1) else t }}") }, math, null, 15f, 44.dp)
        }
        if (r == null) { Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { TeLabel("no response with these values", color = Ink.Clear) }; return@Column }
        // The frequency under the finger holds on both graphs.
        var pick by remember(plot) { mutableStateOf<Double?>(null) }
        if (nyquist) NyquistCurve(r, pick, { pick = it }, letters, fits, Modifier.weight(1f).fillMaxWidth()) else BodePair(r, pick, { pick = it }, letters, fits, Modifier.weight(1f).fillMaxWidth())
        LoopReadout(r, pick, nyquist) { pick = it }
    }
}

// ---- Bode ----

/** Gain above, phase below, over the same decades. */
@Composable
private fun BodePair(r: Response, pick: Double?, onPick: (Double?) -> Unit, letters: Lettering, fits: Int, modifier: Modifier) {
    val latest by rememberUpdatedState(r)
    var from by remember(r.loop, fits) { mutableStateOf(latest.decades.first) }
    var to by remember(r.loop, fits) { mutableStateOf(latest.decades.second) }
    val view = LocalView.current
    BoxWithConstraints(modifier) {
        val w = with(LocalDensity.current) { maxWidth.toPx() }
        fun u(px: Float) = from + px / w * (to - from)
        val touch = Touch(
            drag = { d -> val k = d.x / w * (to - from); if (abs(from - k) < 30) { from -= k; to -= k } },
            pinch = { kx, _, at -> val c = u(at.x); val a = c - (c - from) / kx; val b = c + (to - c) / kx; if (b - a in .2..24.0) { from = a; to = b } },
            tap = { p -> onPick(10.0.pow(u(p.x))); view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) },
            grab = { p -> pick != null && abs((log10(pick) - from) / (to - from) * w - p.x) < 34.dp.value * view.resources.displayMetrics.density },
            pull = { p ->
                // The crossovers catch the finger.
                val snap = listOfNotNull(r.phaseMargin?.w, r.gainMargin?.w).firstOrNull { abs((log10(it) - from) / (to - from) * w - p.x) < 7.dp.value * view.resources.displayMetrics.density }
                if (snap != null && snap != pick) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onPick(snap ?: 10.0.pow(u(p.x)))
            },
        )
        val n = 700
        val at = remember(r, from, to) { ((0..n).map { from + (to - from) * it / n } + r.corners.map(::log10).filter { it in from..to }.flatMap { listOf(it - 1e-7, it, it + 1e-7) }).sorted() }
        val gains = remember(r, at) { at.map { r.gain(10.0.pow(it)) } }
        val phases = remember(r, at) { at.map { r.phase(10.0.pow(it)) } }
        val bends = remember(r, from, to) { (listOf(from, to) + r.bends.map(::log10).filter { it in from..to } + (if (r.delay > 0) at else emptyList())).sorted() }
        val gainFrame = remember(r, at) { limits(gains, 20.0, 0.0) }
        val phaseFrame = remember(r, at) { limits(phases, 45.0, -180.0) }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LogPaper(from, to, gainFrame, "dB", null, letters, touch, "gain in decibels", Modifier.weight(1f).fillMaxWidth()) { px, py ->
                line(bends.map { px(it) to py(r.gainLine(10.0.pow(it))) }, TeColors.Dim, 1.4.dp.toPx(), true)
                drawLine(TeColors.White, Offset(0f, py(0.0)), Offset(size.width, py(0.0)), 1.2.dp.toPx())
                line(at.indices.map { px(at[it]) to py(gains[it]) }, GainInk, 2.4.dp.toPx(), false)
                r.gainMargin?.let { m -> margin(px(log10(m.w)), py(0.0), py(-m.margin), m.margin > 0) }
                r.phaseMargin?.let { drop(px(log10(it.w)), py(0.0), size.height) }
                pick?.let { cursor(px(log10(it)), py(r.gain(it)), GainInk) }
            }
            LogPaper(from, to, phaseFrame, "°", "ω", letters, touch, "phase in degrees", Modifier.weight(1f).fillMaxWidth()) { px, py ->
                line(bends.map { px(it) to py(r.phaseLine(10.0.pow(it))) }, TeColors.Dim, 1.4.dp.toPx(), true)
                drawLine(TeColors.White, Offset(0f, py(-180.0)), Offset(size.width, py(-180.0)), 1.2.dp.toPx())
                line(at.indices.map { px(at[it]) to py(phases[it]) }, PhaseInk, 2.4.dp.toPx(), false)
                r.phaseMargin?.let { m -> r.phase(m.w).let { p -> margin(px(log10(m.w)), py(p - m.margin), py(p), m.margin > 0) } }
                r.gainMargin?.let { drop(px(log10(it.w)), 0f, py(r.phase(it.w))) }
                pick?.let { cursor(px(log10(it)), py(r.phase(it)), PhaseInk) }
            }
        }
    }
}

/** Heights that hold the curve and [line], on round multiples of [step]. */
private fun limits(ys: List<Double>, step: Double, line: Double): Pair<Double, Double> {
    val good = ys.filter { it.isFinite() }.sorted()
    if (good.isEmpty()) return line - step to line + step
    // A pole on the axis goes up for ever: what is worth seeing is the rest.
    val lo = maxOf(good.first(), good[(good.size * .02).toInt()] - 2 * step); val hi = minOf(good.last(), good[(good.size * .98).toInt()] + 2 * step)
    val a = minOf(lo, line); val b = maxOf(hi, line)
    val pad = maxOf((b - a) * .06, step * .3)
    return a - pad to b + pad
}

/** Decades across, plain numbers up. */
@Composable
private fun LogPaper(from: Double, to: Double, ys: Pair<Double, Double>, unit: String, across: String?, letters: Lettering, touch: Touch, about: String, modifier: Modifier, content: DrawScope.(px: (Double) -> Float, py: (Double) -> Float) -> Unit) {
    Canvas(modifier.clipToBounds().touch(touch).semantics { contentDescription = about }) {
        val px = { u: Double -> ((u - from) / (to - from) * size.width).toFloat() }
        val py = { y: Double -> ((ys.second - y) / (ys.second - ys.first) * size.height).toFloat() }
        val decade = size.width / (to - from)
        for (k in floor(from).toInt()..ceil(to).toInt()) {
            if (decade > 60.dp.toPx()) for (m in 2..9) px(k + log10(m.toDouble())).let { x -> drawLine(Fine, Offset(x, 0f), Offset(x, size.height), 1f) }
            px(k.toDouble()).let { x -> drawLine(Coarse, Offset(x, 0f), Offset(x, size.height), 1f) }
        }
        val high = ys.second - ys.first
        val room = (size.height / 30.dp.toPx()).toInt().coerceAtLeast(2)
        val step = (if (unit == "°") listOf(15.0, 45.0, 90.0, 180.0, 360.0, 720.0, 1800.0, 3600.0) else listOf(1.0, 2.0, 5.0, 10.0, 20.0, 40.0, 60.0, 100.0, 200.0, 400.0)).firstOrNull { high / it <= room } ?: (high / room)
        val rows = (ceil(ys.first / step).toInt()..floor(ys.second / step).toInt()).map { it * step }
        for (y in rows) drawLine(Coarse, Offset(0f, py(y)), Offset(size.width, py(y)), 1f)
        content(px, py)
        val pad = 4.dp.toPx()
        fun put(t: String, x: Float, y: Float, c: Color, sp: Float = 9.5f) { val m = letters.of(t, sp); drawRect(TeColors.Black.copy(alpha = .72f), Offset(x - 1.dp.toPx(), y), Size(m.size.width + 2.dp.toPx(), m.size.height.toFloat())); drawText(m, c, Offset(x, y)) }
        val name = letters.of(unit, 13f)
        for (y in rows) letters.of("0").size.height.let { h -> val at = py(y) - h / 2; if (at > name.size.height + pad && at + h < size.height - (if (across == null) 0f else h + 2 * pad)) put(Ticks.number(BigDecimal(y).setScale(0, RoundingMode.HALF_EVEN)), pad, at, TeColors.Dim) }
        put(unit, pad, 0f, TeColors.White, 13f)
        if (across != null) {
            val w = letters.of(across, 13f)
            for (k in ceil(from).toInt()..floor(to).toInt()) {
                if (decade < 34.dp.toPx() && k % 2 != 0) continue
                val t = if (k in -3..4) Ticks.number(BigDecimal.ONE.scaleByPowerOfTen(k)) else "1E$k".replace('-', '−')
                val m = letters.of(t); val x = px(k.toDouble()) - m.size.width / 2
                if (x > pad && x + m.size.width < size.width - w.size.width - 3 * pad) put(t, x, size.height - m.size.height - pad / 2, TeColors.Dim)
            }
            put(across, size.width - w.size.width - pad, size.height - w.size.height, TeColors.White, 13f)
        }
    }
}

private fun DrawScope.line(points: List<Pair<Float, Float>>, c: Color, width: Float, dashed: Boolean) {
    val p = Path()
    var open = false
    for ((x, y) in points) {
        if (y.isNaN()) { open = false; continue }
        val at = y.coerceIn(-size.height * 4, size.height * 5)
        if (open) p.lineTo(x, at) else p.moveTo(x, at)
        open = true
    }
    drawPath(p, c, style = Stroke(width, join = StrokeJoin.Round, cap = StrokeCap.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null))
}

/** What is left before trouble, as a solid bar: green when there is some, red when it is already gone. */
private fun DrawScope.margin(x: Float, y0: Float, y1: Float, good: Boolean) {
    val c = if (good) Ink.Value else Ink.Clear
    drawLine(c, Offset(x, y0), Offset(x, y1), 5.dp.toPx())
    for (y in listOf(y0, y1)) drawLine(c, Offset(x - 6.dp.toPx(), y), Offset(x + 6.dp.toPx(), y), 2.dp.toPx())
}
private fun DrawScope.drop(x: Float, y0: Float, y1: Float) = drawLine(TeColors.Dim, Offset(x, y0), Offset(x, y1), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))

private fun DrawScope.cursor(x: Float, y: Float, c: Color) {
    drawLine(TeColors.White, Offset(x, 0f), Offset(x, size.height), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
    val p = Offset(x, y)
    drawCircle(TeColors.Black, 9.dp.toPx(), p); drawCircle(TeColors.White, 9.dp.toPx(), p, style = Stroke(2.dp.toPx())); drawCircle(c, 3.5.dp.toPx(), p)
}

// ---- Nyquist ----

@Composable
private fun NyquistCurve(r: Response, pick: Double?, onPick: (Double?) -> Unit, letters: Lettering, fits: Int, modifier: Modifier) {
    val view = LocalView.current
    val latest by rememberUpdatedState(r)
    BoxWithConstraints(modifier) {
        val aspect = maxHeight.value.toDouble() / maxWidth.value
        var frame by remember(r.loop, fits) { mutableStateOf(latest.fit(aspect)) }
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }.toDouble(); val h = with(density) { maxHeight.toPx() }.toDouble()
        val f = frame.square(h / w)
        val v = View(f, w, h)
        val path = remember(r) { r.path }
        fun nearestTo(p: Offset): Pair<Double, Float>? = path.filter { !it.first.isNaN() }.map { (o, z) -> o to minOf((Offset(v.px(z.re).toFloat(), v.py(z.im).toFloat()) - p).getDistance(), (Offset(v.px(z.re).toFloat(), v.py(-z.im).toFloat()) - p).getDistance()) }.minByOrNull { it.second }
        val reach = with(density) { 40.dp.toPx() }
        Paper(f, true, false, "Re", "Im", letters, Modifier.fillMaxSize(), "Nyquist curve", Touch(
            drag = { d -> frame = f.moved(-d.x / w * f.w, d.y / h * f.h) },
            pinch = { kx, ky, at -> val k = (if (kx != 1f && ky != 1f) kotlin.math.sqrt(kx * ky) else kx * ky).toDouble(); frame = f.zoomed(k, k, v.x(at.x.toDouble()), v.y(at.y.toDouble())) },
            tap = { p -> onPick(nearestTo(p)?.takeIf { it.second < reach }?.first?.also { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }) },
            grab = { p -> pick != null && r.at(pick).let { z -> (Offset(v.px(z.re).toFloat(), v.py(z.im).toFloat()) - p).getDistance() < reach } },
            pull = { p -> nearestTo(p)?.let { onPick(it.first) } },
        ), over = { _ ->
            pick?.let { o -> r.at(o).let { z ->
                val p = Offset(v.px(z.re).toFloat(), v.py(z.im).toFloat())
                drawLine(TeColors.White, Offset(v.px(0.0).toFloat(), v.py(0.0).toFloat()), p, 1.2.dp.toPx())
                drawCircle(TeColors.Black, 9.dp.toPx(), p); drawCircle(TeColors.White, 9.dp.toPx(), p, style = Stroke(2.dp.toPx())); drawCircle(GainInk, 3.5.dp.toPx(), p)
            } }
        }) { _ ->
            val o = Offset(v.px(0.0).toFloat(), v.py(0.0).toFloat())
            // The unit circle is where |H| = 1: it meets the curve at the phase margin.
            drawCircle(TeColors.Dim, (v.px(1.0) - v.px(0.0)).toFloat(), o, style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))))
            fun side(k: Int) = path.map { (_, z) -> v.px(z.re).toFloat().coerceIn(-1e6f, 1e6f) to if (z.im.isNaN()) Float.NaN else v.py(k * z.im).toFloat().coerceIn(-1e6f, 1e6f) }
            fun trace(points: List<Pair<Float, Float>>, c: Color, width: Float, dashed: Boolean) {
                val p = Path(); var last: Offset? = null
                // Only what is in sight: dashes all the way to infinity would take for ever.
                for ((a, b) in points.zipWithNext()) {
                    val (from, to) = inSight(a, b, 20.dp.toPx()) ?: continue
                    if (last != from) p.moveTo(from.x, from.y)
                    p.lineTo(to.x, to.y); last = to
                }
                drawPath(p, c, style = Stroke(width, join = StrokeJoin.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null))
            }
            val up = side(1); val down = side(-1)
            trace(down, GainInk.copy(alpha = .55f), 1.6.dp.toPx(), true)
            trace(up, GainInk, 2.4.dp.toPx(), false)
            arrows(up, GainInk, false); arrows(down, GainInk.copy(alpha = .7f), true)
            r.phaseMargin?.let { m -> r.at(m.w).let { z -> drawCircle(PhaseInk, 4.5.dp.toPx(), Offset(v.px(z.re).toFloat(), v.py(z.im).toFloat())) } }
            r.gainMargin?.let { m -> r.at(m.w).let { z -> drawCircle(Ink.Shape, 4.5.dp.toPx(), Offset(v.px(z.re).toFloat(), v.py(z.im).toFloat())) } }
            // The point everything turns around.
            val q = Offset(v.px(-1.0).toFloat(), o.y); val a = 7.dp.toPx()
            drawLine(Ink.Clear, q - Offset(a, 0f), q + Offset(a, 0f), 2.6.dp.toPx()); drawLine(Ink.Clear, q - Offset(0f, a), q + Offset(0f, a), 2.6.dp.toPx())
            letters.of("−1", 11f).let { drawText(it, Ink.Clear, q + Offset(-it.size.width / 2f, -a - it.size.height)) }
        }
    }
}

/** The part of a segment inside the canvas and a [margin] around it. */
private fun DrawScope.inSight(a: Pair<Float, Float>, b: Pair<Float, Float>, margin: Float): Pair<Offset, Offset>? {
    if (a.first.isNaN() || a.second.isNaN() || b.first.isNaN() || b.second.isNaN()) return null
    var t0 = 0f; var t1 = 1f
    val dx = b.first - a.first; val dy = b.second - a.second
    for ((d, q) in listOf(-dx to a.first + margin, dx to size.width + margin - a.first, -dy to a.second + margin, dy to size.height + margin - a.second)) {
        if (d == 0f) { if (q < 0) return null } else if (d < 0) t0 = maxOf(t0, q / d) else t1 = minOf(t1, q / d)
    }
    if (t0 > t1) return null
    fun at(t: Float) = if (t == 0f) Offset(a.first, a.second) else if (t == 1f) Offset(b.first, b.second) else Offset(a.first + dx * t, a.second + dy * t)
    return at(t0) to at(t1)
}

/** Which way ω grows: an arrow now and then along what is in sight. */
private fun DrawScope.arrows(points: List<Pair<Float, Float>>, c: Color, back: Boolean) {
    val seen = points.zipWithNext().filter { (p, q) -> !p.second.isNaN() && !q.second.isNaN() && p.first in 0f..size.width && p.second in 0f..size.height }
    val total = seen.sumOf { (p, q) -> kotlin.math.hypot(q.first - p.first, q.second - p.second).toDouble() }
    if (total < 60.dp.toPx()) return
    var gone = 0.0
    val stops = ArrayDeque(listOf(.3, .7).map { it * total })
    for ((p, q) in seen) {
        val l = kotlin.math.hypot(q.first - p.first, q.second - p.second)
        gone += l
        if (stops.isEmpty() || gone < stops.first() || l == 0f) continue
        stops.removeFirst()
        val k = if (back) -1 else 1
        val d = Offset((q.first - p.first) / l * k, (q.second - p.second) / l * k); val n = Offset(-d.y, d.x)
        val tip = Offset(q.first, q.second) + d * 6.dp.toPx()
        drawPath(Path().apply { moveTo(tip.x, tip.y); (tip - d * 12.dp.toPx() + n * 5.dp.toPx()).let { lineTo(it.x, it.y) }; (tip - d * 12.dp.toPx() - n * 5.dp.toPx()).let { lineTo(it.x, it.y) }; close() }, c)
    }
}

// ---- numbers ----

@Composable
private fun LoopReadout(r: Response, pick: Double?, nyquist: Boolean, onPick: (Double) -> Unit) {
    @Composable fun number(name: String, text: String, c: Color, size: Float = 20f, tap: (() -> Unit)? = null) = Column(if (tap == null) Modifier else Modifier.quietClickable(tap)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(7.dp).background(c)); Spacer(Modifier.width(6.dp))
            // A capital ω is an ohm.
            if (name.length == 1) Text(name, color = TeColors.Dim, style = TeType.label, maxLines = 1) else TeLabel(name) }
        Text(text, color = TeColors.White, style = TeType.title.copy(fontSize = size.sp), maxLines = 1, softWrap = false)
    }
    fun t(x: Double) = Ticks.reading(x, maxOf(abs(x) * 1e-4, 1e-4))
    Column(Modifier.fillMaxWidth().height(82.dp).padding(top = 10.dp)) {
        if (pick != null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val h = r.at(pick)
            number("ω", t(pick), TeColors.White)
            number("gain", "${t(r.gain(pick))} dB", GainInk)
            number("phase", "${t(r.phase(pick))}°", PhaseInk)
            number("H", complex(h.re, h.im), TeColors.Dim)
        } else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val p = r.phaseMargin; val g = r.gainMargin
            number("phase margin", p?.let { "${t(it.margin)}°" } ?: "none", if (p == null) TeColors.Dim else PhaseInk) { p?.let { onPick(it.w) } }
            number("gain margin", g?.let { "${t(it.margin)} dB" } ?: "endless", if (g == null) TeColors.Dim else Ink.Shape) { g?.let { onPick(it.w) } }
            r.encirclements?.let { n -> number("turns round −1", if (n == 0) "0" else "${abs(n)} ${if (n > 0) "↻" else "↺"}", Ink.Clear) }
        }
        val (text, good) = r.verdict
        // Past a pole on the axis the curve comes back from infinity, clockwise.
        val far = if (nyquist && r.poles.any { it.re == 0.0 }) " · CLOSES AT INFINITY, CLOCKWISE" else ""
        Text(text + far, color = when (good) { true -> Ink.Value; false -> Ink.Clear; null -> Ink.Second }, style = TeType.label.copy(lineHeight = 15.sp), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}
