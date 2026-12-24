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
import dev.claudio.solve.graph.Loop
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

/** What is on the display, drawn. Letters without a value of their own get a ruler each. */
@Composable
fun GraphScreen(model: CalcModel, math: MathLayout, onClose: () -> Unit) {
    val plot = model.graph ?: return
    val values = model.sliders
    val measurer = rememberTextMeasurer(256)
    val letters = remember(measurer) { Lettering(measurer) }
    // Bumped to ask for the first look again.
    var fits by remember { mutableStateOf(0) }
    val names = remember(model.graphLetters) { model.graphLetters }
    var nyquist by remember(plot) { mutableStateOf((plot as? Loop)?.nyquist == true) }

    Column(Modifier.fillMaxSize().background(TeColors.Black).safeDrawingPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(Ink.Value))
            Spacer(Modifier.width(8.dp))
            TeLabel(when (plot) { is Plane -> "poles and zeros"; is Relief -> "surface"; is Loop -> if (nyquist) "nyquist" else "bode"; else -> "graph" }, color = TeColors.White)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).quietClickable(onClose).semantics { contentDescription = "close" }, contentAlignment = Alignment.Center) { MarkView("M5,5l14,14 M19,5l-14,14", TeColors.White, 22f) }
        }
        HintStrip(model.hints, Hint.GRAPH) { model.hints.did(it) }
        val loose = plot.letters
        val given = loose.associateWith { values[it] ?: 1.0 }
        when (plot) {
            is Flat -> FlatGraph(model, plot, given, math, letters, fits, Modifier.weight(1f).fillMaxWidth())
            is Relief -> ReliefGraph(plot, given, math, letters, fits, Modifier.weight(1f).fillMaxWidth())
            is Loop -> LoopGraph(plot, nyquist, given, math, letters, fits, Modifier.weight(1f).fillMaxWidth())
            is Plane -> PlaneGraph(plot, given, math, letters, fits, Modifier.weight(1f).fillMaxWidth())
        }
        if (loose.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(max = 150.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            loose.sortedBy { names.indexOf(it) }.forEach { n -> Ruler(n, given.getValue(n)) { values[n] = it } }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("fit", TeColors.White, true) { fits++ }
            if (plot is Loop) {
                Chip("bode", Ink.Calculus, !nyquist) { nyquist = false }
                Chip("nyquist", Ink.Calculus, nyquist) { nyquist = true }
            }
            if (plot !is Plane && plot !is Loop && names.size > 1 && model.canBeBoth) {
                Chip("2D", Ink.Calculus, plot is Flat) { model.redraw(space = false) }
                Chip("3D", Ink.Calculus, plot is Relief) { model.redraw(space = true) }
            }
            if (plot is Flat && !plot.levels && names.count { it == plot.across || it in loose } > 1) {
                Spacer(Modifier.width(4.dp)); TeLabel("along")
                names.filter { it == plot.across || it in loose }.forEach { n -> Chip(n, Ink.Second, n == plot.across) { model.redraw(across = n) } }
            }
            if (plot is Flat) {
                Spacer(Modifier.width(4.dp))
                Chip(if (model.isKept) "kept" else "keep curve", Ink.Value, model.isKept) { model.keep() }
            }
        }
    }
}

// ---- curves ----

/** What was touched: a named point, or anywhere along a curve. */
private sealed interface Pick {
    class Named(val mark: Mark) : Pick
    class Along(val curve: Int, val x: Double, val y: Double) : Pick
}

@Composable
private fun FlatGraph(model: CalcModel, plot: Flat, values: Map<String, Double>, math: MathLayout, letters: Lettering, fits: Int, modifier: Modifier) {
    val scene = remember(plot, values) { Scene2(plot, values) }
    var frame by remember(plot) { mutableStateOf<Frame?>(null) }
    var marks by remember(plot) { mutableStateOf(emptyList<Mark>()) }
    var pick by remember(plot) { mutableStateOf<Pick?>(null) }
    val view = LocalView.current
    val latest by rememberUpdatedState(scene)

    Column(modifier) {
        Legend(model, plot, math)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val aspect = maxHeight.value.toDouble() / maxWidth.value
            LaunchedEffect(plot, fits) { frame = withContext(Dispatchers.Default) { latest.fit(aspect).let { if (plot.levels) it.square(aspect) else it } }; if (fits > 0) pick = null }
            LaunchedEffect(scene, frame) {
                val f = frame ?: return@LaunchedEffect
                // While a finger moves the paper there is no hurry.
                if (marks.isNotEmpty()) delay(90)
                val found = withContext(Dispatchers.Default) { scene.marks(f) }
                marks = found
                if (found.size <= MANY) withContext(Dispatchers.Default) { try { Budget.within(2500) { Plots.exact(plot, found, f) } } catch (_: MathError) { null } }?.let { marks = it }
            }
            // The value at the chosen x follows the rulers.
            LaunchedEffect(scene) { (pick as? Pick.Along)?.let { p -> pick = if (plot.curves[p.curve].level) null else Pick.Along(p.curve, p.x, scene.function(p.curve)(p.x)) }; if (pick is Pick.Named) pick = null }
            val density = LocalDensity.current
            val w = with(density) { maxWidth.toPx() }.toDouble(); val h = with(density) { maxHeight.toPx() }.toDouble()
            // A circle stays round whatever else is on the screen.
            val f = (frame ?: return@BoxWithConstraints).let { if (plot.levels) it.square(h / w) else it }
            val v = remember(f, w, h) { View(f, w, h) }
            val curves = remember(scene, v) { plot.curves.indices.map { scene.strokes(it, v) } }
            val shade = remember(scene, v) { if (scene.shaded) shading(scene, v, with(density) { 7.dp.toPx() }) else null }
            val lit = remember(scene, f) { scene.stretches(f) }
            val reach = with(density) { 26.dp.toPx() }

            fun along(i: Int, x: Double): Pick? = scene.function(i)(x).let { if (it.isNaN()) null else Pick.Along(i, x, it) }
            fun spot(p: Pick?) = when (p) { is Pick.Named -> Offset(v.px(p.mark.x).toFloat(), v.py(p.mark.y).toFloat()); is Pick.Along -> Offset(v.px(p.x).toFloat(), v.py(p.y).toFloat()); null -> null }
            fun snap(i: Int, px: Float): Pick? {
                val near = marks.filter { !it.y.isNaN() && (it.curve % 100 == i || it.curve / 100 == i) && it.kind != MarkKind.HOLE }.minByOrNull { abs(v.px(it.x) - px) }
                return if (near != null && abs(v.px(near.x) - px) < reach * .3) Pick.Named(near) else along(i, v.x(px.toDouble()))
            }
            Paper(f, plot.levels, plot.turns, plot.across, plot.up, letters, Modifier.fillMaxSize(), "graph of ${plot.curves.joinToString { it.label.toString() }}", Touch(
                drag = { d -> frame = frame?.moved(-d.x / w * f.w, d.y / h * f.h) },
                pinch = { kx, ky, at ->
                    val (a, b) = if (plot.levels) { val k = if (kx != 1f && ky != 1f) kotlin.math.sqrt(kx * ky) else kx * ky; k to k } else kx to ky
                    frame = frame?.zoomed(a.toDouble(), b.toDouble(), v.x(at.x.toDouble()), v.y(at.y.toDouble()))
                },
                tap = { p ->
                    val mark = marks.filter { !it.y.isNaN() }.map { it to (Offset(v.px(it.x).toFloat(), v.py(it.y).toFloat()) - p).getDistance() }.filter { it.second < reach }.minByOrNull { it.second }
                    val near = curves.mapIndexedNotNull { i, c -> nearest(c, p)?.let { i to it } }.minByOrNull { it.second.third }
                    pick = when {
                        mark != null -> Pick.Named(mark.first)
                        near == null || near.second.third > reach * 1.6f -> null
                        plot.curves[near.first].level -> Pick.Along(near.first, v.x(near.second.first.toDouble()), v.y(near.second.second.toDouble()))
                        else -> along(near.first, v.x(near.second.first.toDouble()))
                    }
                    if (pick != null) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                },
                grab = { p -> spot(pick)?.let { (it - p).getDistance() < reach * 1.3f } == true && !plot.curves[pick!!.let { q -> if (q is Pick.Named) q.mark.curve % 100 else (q as Pick.Along).curve }].level },
                pull = { p ->
                    val i = pick!!.let { q -> if (q is Pick.Named) q.mark.curve % 100 else (q as Pick.Along).curve }
                    val next = snap(i, p.x)
                    if (next is Pick.Named && (pick as? Pick.Named)?.mark != next.mark) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    if (next != null) pick = next
                },
            ), over = { _ ->
                if (marks.size <= MANY) for (m in marks) if (!m.y.isNaN()) dot(Offset(v.px(m.x).toFloat(), v.py(m.y).toFloat()), if (m.kind == MarkKind.CROSSING) TeColors.White else curveInk(m.curve), m.kind == MarkKind.HOLE)
                for ((x, y) in scene.points) dot(Offset(v.px(x).toFloat(), v.py(y).toFloat()), TeColors.White, false)
                spot(pick)?.let { p ->
                    val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
                    drawLine(TeColors.White, Offset(p.x, 0f), Offset(p.x, size.height), 1f, pathEffect = dash)
                    drawLine(TeColors.White, Offset(0f, p.y), Offset(size.width, p.y), 1f, pathEffect = dash)
                    drawCircle(TeColors.Black, 9.dp.toPx(), p); drawCircle(TeColors.White, 9.dp.toPx(), p, style = Stroke(2.dp.toPx())); drawCircle(TeColors.White, 3.dp.toPx(), p)
                }
            }) { _ ->
                shade?.let { drawPath(it, Ink.Value.copy(alpha = .2f)) }
                scene.span(f)?.let { (a, b) -> area(curves[0], v, a, b) }
                val wide = 2.4.dp.toPx()
                for (m in marks) if (m.kind == MarkKind.ASYMPTOTE) v.px(m.x).toFloat().let { x -> drawLine(TeColors.Dim, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))) }
                curves.forEachIndexed { i, c -> strokes(c, curveInk(i), wide) }
                // An impulse is an arrow as tall as it is strong.
                for ((x, y) in scene.spikes) {
                    val a = Offset(v.px(x).toFloat(), v.py(0.0).toFloat()); val b = Offset(a.x, v.py(y).toFloat())
                    val k = if (y < 0) -1 else 1; val r = 6.dp.toPx()
                    drawLine(curveInk(0), a, b, wide)
                    drawPath(Path().apply { moveTo(b.x, b.y - k * r * .4f); lineTo(b.x - r, b.y + k * r * 1.6f); lineTo(b.x + r, b.y + k * r * 1.6f); close() }, curveInk(0))
                }
                val y0 = v.py(0.0).toFloat().coerceIn(0f, size.height - 3.dp.toPx())
                for ((a, b) in lit) drawLine(Ink.Value, Offset(v.px(a).toFloat(), y0), Offset(v.px(b).toFloat(), y0), 6.dp.toPx())
            }
        }
        val f = frame
        if (f == null) Spacer(Modifier.height(82.dp)) else Readout(plot, scene, f, marks, pick, math) { m ->
            pick = Pick.Named(m)
            // Bring it into sight if it is above or below.
            if (!m.y.isNaN() && m.y !in f.y0..f.y1) frame = f.moved(0.0, m.y - (f.y0 + f.y1) / 2)
        }
    }
}

/** More named points than this and the graph would be all dots. */
private const val MANY = 40

private fun DrawScope.dot(p: Offset, c: Color, open: Boolean) {
    val r = 4.dp.toPx()
    drawCircle(TeColors.Black, r + 2.dp.toPx(), p)
    if (open) drawCircle(c, r, p, style = Stroke(1.8.dp.toPx())) else drawCircle(c, r, p)
}

/** The area under a curve, down to the axis. */
private fun DrawScope.area(curve: List<Path2>, v: View, a: Double, b: Double) {
    val base = v.py(0.0).toFloat()
    val (pa, pb) = v.px(a).toFloat() to v.px(b).toFloat()
    val p = Path()
    for (s in curve) {
        var open = false
        var last = 0f
        for (i in 0 until s.size) {
            val x = s.xy[2 * i]; val y = s.xy[2 * i + 1]
            if (x < pa || x > pb) continue
            if (!open) { p.moveTo(x, base); open = true }
            p.lineTo(x, y); last = x
        }
        if (open) { p.lineTo(last, base); p.close() }
    }
    drawPath(p, Ink.Calculus.copy(alpha = .45f))
    for (x in listOf(pa, pb)) drawLine(Ink.Calculus, Offset(x, base - 6.dp.toPx()), Offset(x, base + 6.dp.toPx()), 2.dp.toPx())
}

/** Slanted lines over the part of the plane where every condition holds. */
private fun shading(scene: Scene2, v: View, gap: Float): Path {
    val p = Path()
    val step = gap / 2
    var y = 0f
    while (y < v.h) {
        var x = 0f; var from = -1f
        while (x <= v.w + step) {
            val on = x <= v.w && scene.holds(v.x(x + step / 2.0), v.y(y + step / 2.0))
            if (on && from < 0) from = x
            if (!on && from >= 0) { p.addRect(androidx.compose.ui.geometry.Rect(from, y, x, y + step)); from = -1f }
            x += step
        }
        y += step
    }
    return p
}

/** Which color is which; the ones kept from before can be let go. */
@Composable
private fun Legend(model: CalcModel, plot: Flat, math: MathLayout) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        plot.curves.forEachIndexed { i, c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp, 4.dp).background(curveInk(i)))
                Spacer(Modifier.width(7.dp))
                MathTag(c.label, math, null, 15f, 44.dp)
                if (i == 0) plot.span?.let { a ->
                    Spacer(Modifier.width(16.dp)); Box(Modifier.size(14.dp).background(Ink.Calculus.copy(alpha = .6f)))
                    Spacer(Modifier.width(7.dp)); TeLabel("integral"); Spacer(Modifier.width(7.dp))
                    MathTag(remember(a) { Show.row(a.total).let { r -> if (r.toString().length < 24) r else Tokens.read(Ticks.reading(a.total.numeric().re, 1e-9)) } }, math, null, 15f, 44.dp)
                }
                if (i >= plot.curves.size - model.keptCurves) Box(Modifier.size(30.dp).quietClickable { model.drop(i - (plot.curves.size - model.keptCurves)) }.semantics { contentDescription = "remove $i" }, contentAlignment = Alignment.Center) { MarkView("M5,5l14,14 M19,5l-14,14", TeColors.Dim, 11f) }
            }
        }
    }
}

/** What was touched, in numbers, or else everything there is to touch. */
@Composable
private fun Readout(plot: Flat, scene: Scene2, f: Frame, marks: List<Mark>, pick: Pick?, math: MathLayout, onPick: (Mark) -> Unit) {
    val rx = f.w / 1000; val ry = f.h / 1000
    Column(Modifier.fillMaxWidth().height(82.dp).padding(top = 10.dp)) {
        when (pick) {
            null -> {
                val shown = marks.filter { it.kind != MarkKind.POINT || plot.levels }
                TeLabel(if (shown.isEmpty()) "drag to move · pinch to stretch · tap a curve" else if (marks.size > MANY) "${marks.size} points: pinch to see them" else "in sight")
                if (shown.isNotEmpty() && marks.size <= MANY) Row(Modifier.fillMaxWidth().padding(top = 9.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { m ->
                        Row(Modifier.height(38.dp).border(1.dp, TeColors.Faint, TeShape).quietClickable { if (!m.y.isNaN()) onPick(m) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).background(if (m.kind == MarkKind.CROSSING) TeColors.White else if (m.kind == MarkKind.ASYMPTOTE) TeColors.Dim else curveInk(m.curve)))
                            Spacer(Modifier.width(7.dp))
                            TeLabel(m.kind.title)
                            Spacer(Modifier.width(8.dp))
                            // On the vertical axis it is the height that says something.
                            val name = if (m.kind == MarkKind.POINT) plot.up else plot.across
                            Coordinate(name, if (m.kind == MarkKind.POINT) m.y else m.x, rx, m.exact, math, 14f)
                        }
                    }
                }
            }
            is Pick.Named -> {
                val m = pick.mark
                TeLabel(if (m.kind == MarkKind.POINT) "on the axis" else if (m.kind == MarkKind.ZERO && plot.levels) "on the axis" else m.kind.title, color = Ink.Second)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Coordinate(plot.across, m.x, rx * 1e-3, m.exact, math, 22f)
                    Coordinate(plot.up, m.y, ry * 1e-3, m.exactY, math, 22f)
                }
            }
            is Pick.Along -> {
                TeLabel("on the curve", color = Ink.Second)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Coordinate(plot.across, pick.x, rx, null, math, 22f)
                    Coordinate(plot.up, pick.y, ry, null, math, 22f)
                    val slope = remember(scene, pick) { scene.slope(pick.curve, pick.x) }
                    if (slope != null) Column { TeLabel("slope"); Text(Ticks.reading(slope, maxOf(abs(slope) * 1e-4, 1e-6)), color = TeColors.White, style = TeType.title) }
                }
            }
        }
    }
}

/** "x = √2", with the decimals under it, or only the decimals. */
@Composable
private fun Coordinate(name: String, v: Double, resolution: Double, exact: dev.claudio.solve.math.Expr?, math: MathLayout, size: Float) {
    val digits = Ticks.reading(v, resolution)
    val formula = remember(exact, size) { exact?.let(::s)?.takeIf { it.length < if (size > 20f) 40 else 18 } }
    // A whole number needs no formula beside it.
    val row = remember(name, digits, formula) { Tokens.read("$name=" + (formula ?: digits.replace("E", "×10^{").let { if ("^{" in it) "$it}" else it })) }
    Column {
        MathTag(row, math, null, size, 34.dp)
        if (formula != null && size > 20 && formula != digits) Text("≈ $digits", color = TeColors.Dim, style = TeType.body.copy(fontSize = 11.sp))
    }
}

// ---- poles and zeros ----

@Composable
private fun PlaneGraph(plot: Plane, values: Map<String, Double>, math: MathLayout, letters: Lettering, fits: Int, modifier: Modifier) {
    var frame by remember(plot) { mutableStateOf<Frame?>(null) }
    val f0 = frame
    val scene = remember(plot, values) { PlaneScene(plot, values) }
    val latest by rememberUpdatedState(scene)
    val dots = remember(scene, f0) { scene.dots(f0) }
    var pick by remember(plot) { mutableStateOf<Int?>(null) }
    val view = LocalView.current
    Column(modifier) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val aspect = maxHeight.value.toDouble() / maxWidth.value
            LaunchedEffect(plot, fits) { frame = Fit.plane(latest.dots(null).map { it.re to it.im }, aspect, latest.circle); pick = null }
            val f = frame ?: return@BoxWithConstraints
            val density = LocalDensity.current
            val w = with(density) { maxWidth.toPx() }.toDouble(); val h = with(density) { maxHeight.toPx() }.toDouble()
            val v = View(f, w, h)
            Paper(f, true, false, "Re", "Im", letters, Modifier.fillMaxSize(), "poles and zeros of a function of ${plot.z}", Touch(
                drag = { d -> frame = frame?.moved(-d.x / w * f.w, d.y / h * f.h) },
                pinch = { kx, ky, at -> val k = (if (kx != 1f && ky != 1f) kotlin.math.sqrt(kx * ky) else kx * ky).toDouble(); frame = frame?.zoomed(k, k, v.x(at.x.toDouble()), v.y(at.y.toDouble())) },
                tap = { p ->
                    pick = dots.indices.map { it to (Offset(v.px(dots[it].re).toFloat(), v.py(dots[it].im).toFloat()) - p).getDistance() }.filter { it.second < 30.dp.value * density.density }.minByOrNull { it.second }?.first
                    if (pick != null) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                },
            )) { _ ->
                // Where the poles of something stable are.
                if (scene.halfPlane) v.px(0.0).toFloat().let { x -> if (x > 0) drawRect(Ink.Value.copy(alpha = .10f), Offset.Zero, Size(minOf(x, size.width), size.height)) }
                if (scene.circle) {
                    val o = Offset(v.px(0.0).toFloat(), v.py(0.0).toFloat()); val r = (v.px(1.0) - v.px(0.0)).toFloat()
                    drawCircle(Ink.Value.copy(alpha = .10f), r, o); drawCircle(Ink.Value, r, o, style = Stroke(1.2.dp.toPx()))
                }
                dots.forEachIndexed { i, d ->
                    val p = Offset(v.px(d.re).toFloat(), v.py(d.im).toFloat())
                    val r = 7.dp.toPx(); val t = 2.6.dp.toPx()
                    val c = if (d.zero) Ink.Log else if (d.other) TeColors.White else Ink.Operator
                    if (d.zero) { drawCircle(TeColors.Black, r, p); drawCircle(c, r, p, style = Stroke(t)) }
                    else if (d.other) drawRect(c, p - Offset(r * .7f, r * .7f), Size(r * 1.4f, r * 1.4f), style = Stroke(t))
                    else { drawLine(c, p - Offset(r, r), p + Offset(r, r), t, StrokeCap.Round); drawLine(c, p + Offset(-r, r), p + Offset(r, -r), t, StrokeCap.Round) }
                    if (d.order > 1) letters.of("${d.order}", 11f).let { drawText(it, c, p + Offset(r + 3.dp.toPx(), -r - it.size.height * .6f)) }
                    if (i == pick) drawCircle(TeColors.White, r * 2, p, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
        Column(Modifier.fillMaxWidth().height(82.dp).padding(top = 10.dp)) {
            val d = pick?.let(dots::getOrNull)
            if (d == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { MarkView("M5,5l14,14 M19,5l-14,14", Ink.Operator, 11f); Spacer(Modifier.width(6.dp)); TeLabel("poles ${dots.filter { !it.zero && !it.other }.sumOf { it.order }}") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).border(2.dp, Ink.Log, androidx.compose.foundation.shape.CircleShape)); Spacer(Modifier.width(6.dp)); TeLabel("zeros ${dots.filter { it.zero }.sumOf { it.order }}") }
                }
                scene.verdict?.let { (text, good) -> Text(text, color = when (good) { true -> Ink.Value; false -> Ink.Clear; null -> Ink.Second }, style = TeType.label.copy(lineHeight = 15.sp), modifier = Modifier.padding(top = 9.dp)) }
                (plot.note ?: "TAP ONE TO READ IT").let { Text(it, color = TeColors.Dim, style = TeType.label.copy(lineHeight = 15.sp), maxLines = 1, modifier = Modifier.padding(top = 5.dp)) }
            } else {
                TeLabel((if (d.order > 1) "order ${d.order} · " else "") + d.name, color = Ink.Second)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    val exact = d.exact
                    val digits = complex(d.re, d.im)
                    Column {
                        MathTag(Tokens.read("${plot.z}=" + (exact ?: digits)), math, null, 21f, 34.dp)
                        if (exact != null && exact != digits) Text("≈ ${digits.replace("i", model(math))}", color = TeColors.Dim, style = TeType.body.copy(fontSize = 11.sp))
                    }
                    if (scene.halfPlane && !d.zero && !d.other && Math.hypot(d.re, d.im) > 1e-9) {
                        val wn = Math.hypot(d.re, d.im)
                        MathTag(Tokens.read("ω_{n}=" + Ticks.reading(wn, wn * 1e-4)), math, null, 16f, 34.dp)
                        MathTag(Tokens.read("ζ=" + Ticks.reading(-d.re / wn, 1e-4)), math, null, 16f, 34.dp)
                    }
                }
            }
        }
    }
}

private fun model(math: MathLayout) = math.imaginary

internal fun complex(re: Double, im: Double): String {
    val r = maxOf(abs(re), abs(im)) * 1e-5
    fun t(x: Double) = Ticks.reading(x, r.coerceAtLeast(1e-300))
    if (abs(im) <= r * 1e-4) return t(re)
    val b = t(abs(im)).let { if (it == "1") "i" else "${it}i" }
    return (if (abs(re) <= r * 1e-4) "" else t(re)) + (if (im < 0) "−" else if (abs(re) <= r * 1e-4) "" else "+") + b
}

// ---- rulers ----

/** A letter's value on an endless ruler: slide it. The step on the right says how fine it is. */
@Composable
private fun Ruler(name: String, value: Double, onValue: (Double) -> Unit) {
    val view = LocalView.current
    var step by remember(name) { mutableStateOf(-1) }
    var rest by remember(name) { mutableFloatStateOf(0f) }
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValue)
    val unit = BigDecimal.ONE.scaleByPowerOfTen(step)
    Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Ink.Second, style = TeType.title.copy(fontSize = 18.sp, lineHeight = 22.sp), modifier = Modifier.width(22.dp))
        Text(Ticks.number(BigDecimal(value).setScale(6, RoundingMode.HALF_EVEN)), color = TeColors.White, style = TeType.display.copy(fontSize = 20.sp), maxLines = 1, softWrap = false, modifier = Modifier.width(82.dp).quietClickable { change(1.0) })
        Canvas(
            Modifier.weight(1f).fillMaxHeight().border(1.dp, TeColors.Faint, TeShape).clipToBounds().semantics { contentDescription = "$name ruler" }.pointerInput(name, step) {
                val gap = 11.dp.toPx()
                detectHorizontalDragGestures(onDragStart = { rest = 0f }) { c, d ->
                    c.consume()
                    rest -= d
                    val n = (rest / gap).toInt()
                    if (n != 0) {
                        rest -= n * gap
                        change((BigDecimal(now).setScale(maxOf(0, -step), RoundingMode.HALF_EVEN) + BigDecimal(n) * BigDecimal.ONE.scaleByPowerOfTen(step)).toDouble().coerceIn(-1e6, 1e6))
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            },
        ) {
            val gap = 11.dp.toPx()
            val at = value / unit.toDouble()
            val first = Math.floor(at - size.width / 2 / gap).toLong(); val last = Math.ceil(at + size.width / 2 / gap).toLong()
            for (k in first..last) {
                val x = size.width / 2 + ((k - at) * gap).toFloat() - rest
                val tall = if (k % 10 == 0L) .62f else if (k % 5 == 0L) .42f else .24f
                drawLine(if (k == 0L) TeColors.White else TeColors.Dim, Offset(x, size.height), Offset(x, size.height * (1 - tall)), if (k % 10 == 0L) 1.6.dp.toPx() else 1.dp.toPx())
            }
            drawLine(Ink.Operator, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2.dp.toPx())
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.width(58.dp).fillMaxHeight().border(1.dp, TeColors.Faint, TeShape).quietClickable { step = if (step >= 2) -2 else step + 1 }.semantics { contentDescription = "$name step" }, contentAlignment = Alignment.Center) {
            Text("±${Ticks.number(unit)}", color = TeColors.Dim, style = TeType.label.copy(letterSpacing = 0.sp, fontSize = 12.sp))
        }
    }
}
