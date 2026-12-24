package dev.claudio.solve.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.SpaceMono
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import dev.claudio.solve.cas.Coords
import kotlin.math.cos
import kotlin.math.sin

/** ∇: first the coordinates, each with its picture, then what to do with it. */
@Composable
fun NablaPanel(coords: Coords, math: MathLayout, modifier: Modifier, onCoords: (Coords) -> Unit, onClose: () -> Unit, onPick: (String) -> Unit) {
    val view = LocalView.current
    fun tick() = view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    Column(modifier) {
        PanelHead("coordinates", onClose)
        Row(Modifier.fillMaxWidth().weight(1.25f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Coords.entries.forEach { c ->
                val on = c == coords
                Column(
                    Modifier.weight(1f).fillMaxHeight().border(if (on) 2.dp else 1.dp, if (on) Ink.Vector else TeColors.Faint, TeShape).quietClickable { tick(); onCoords(c) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AxesView(c, Modifier.weight(1f).fillMaxWidth(), lit = on)
                    Text(c.letters.joinToString(" "), color = if (on) Ink.Second else TeColors.Dim, style = TeType.title)
                    TeLabel(c.title, color = if (on) TeColors.White else TeColors.Dim, style = TeType.label.copy(letterSpacing = .5.sp))
                }
            }
        }
        Text(
            coords.angles.ifEmpty { "THREE STRAIGHT AXES" }, color = TeColors.Dim, style = TeType.label, maxLines = 1,
            modifier = Modifier.padding(vertical = 9.dp),
        )
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((t, name) in listOf("grad" to "gradient", "div" to "diverg.", "curl" to "curl", "lap" to "laplacian")) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(Ink.Vector, TeShape).quietClickable { tick(); onPick(t + coords.suffix) }
                        .semantics(mergeDescendants = true) { contentDescription = "$name, ${coords.title}" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    LegendView(Legend.Math(t), TeColors.Black, 26f, math)
                    Spacer(Modifier.height(8.dp))
                    TeLabel(name, color = TeColors.Black, style = TeType.label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
                }
            }
        }
    }
}

@Composable
internal fun PanelHead(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        TeLabel(title)
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(44.dp).quietClickable(onClose).semantics { contentDescription = "close" }, contentAlignment = Alignment.Center) { MarkView("M5,5l14,14 M19,5l-14,14", TeColors.White, 20f) }
    }
}

/** How many equations the system has. */
@Composable
fun EquationsPicker(math: MathLayout, modifier: Modifier, onPick: (Int?) -> Unit) {
    val view = LocalView.current
    Column(modifier) {
        PanelHead("how many equations") { onPick(null) }
        (2..6).chunked(3).forEach { line ->
            Row(Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { n ->
                    Row(
                        Modifier.weight(1f).fillMaxHeight().background(Ink.Vector, TeShape)
                            .quietClickable { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onPick(n) }.semantics(mergeDescendants = true) { contentDescription = "$n equations" },
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("$n", color = TeColors.Black, style = TeType.displayLarge)
                    }
                }
            }
        }
    }
}

/**
 * The axes with a point P, and how each coordinate reaches it: lengths as full lines, angles as arcs,
 * every one in the color of its letter.
 */
@Composable
fun AxesView(coords: Coords, modifier: Modifier, lit: Boolean = true) {
    val measurer = rememberTextMeasurer(16)
    Canvas(modifier.semantics { contentDescription = "${coords.title} coordinates: ${coords.angles.lowercase()}" }) { axes(coords, measurer, lit) }
}

private fun DrawScope.axes(coords: Coords, measurer: TextMeasurer, lit: Boolean) {
    val s = minOf(size.width, size.height)
    val o = Offset(size.width / 2 - s * .06f, size.height / 2 + s * .16f)
    val unit = s * .56f
    // x comes towards the reader, y goes right, z up.
    fun at(x: Float, y: Float, z: Float) = o + Offset(-.50f * x + .86f * y, .40f * x + .16f * y - z) * unit
    fun shade(c: Color) = if (lit) c else TeColors.Dim
    val first = shade(Ink.Operator)
    val theta = shade(Ink.Shape)
    val phi = shade(Ink.Value)
    val third = shade(Ink.Log)
    val thin = s * .012f
    val thick = s * .026f

    fun label(t: String, p: Offset, c: Color, k: Float = .105f) {
        val r = measurer.measure(t, TextStyle(fontFamily = SpaceMono, fontWeight = FontWeight.Bold, fontSize = (s * k).toSp()))
        drawText(r, c, p - Offset(r.size.width / 2f, r.size.height / 2f))
    }
    fun line(a: Offset, b: Offset, c: Color, w: Float = thick, dashed: Boolean = false) =
        drawLine(c, a, b, w, StrokeCap.Round, if (dashed) PathEffect.dashPathEffect(floatArrayOf(s * .025f, s * .03f)) else null)
    fun arc(c: Color, point: (Float) -> Offset) = drawPath(Path().apply {
        for (i in 0..24) point(i / 24f).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
    }, c, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))

    val axis = TeColors.Dim
    line(o, at(1.0f, 0f, 0f), axis, thin); label("x", at(1.16f, 0f, 0f), axis)
    line(o, at(0f, .92f, 0f), axis, thin); label("y", at(0f, 1.04f, 0f), axis)
    line(o, at(0f, 0f, 1.0f), axis, thin)
    if (coords != Coords.CYLINDRICAL) label("z", at(0f, 0f, 1.12f), axis)

    val p = .98f   // φ of the point
    val rho = .74f
    val h = .74f
    val foot = at(rho * cos(p), rho * sin(p), 0f)
    val top = at(rho * cos(p), rho * sin(p), h)
    val round = .42f
    when (coords) {
        Coords.CARTESIAN -> {
            val (px, py) = rho * cos(p) to rho * sin(p)
            line(o, at(px, 0f, 0f), first); label("x", at(px * .5f, -.16f, 0f), first)
            line(at(px, 0f, 0f), foot, phi); label("y", at(px + .24f, py * .55f, 0f), phi)
            line(foot, top, third); label("z", at(px, py + .15f, h * .5f), third)
        }
        Coords.CYLINDRICAL -> {
            line(o, foot, TeColors.Dim, thin, dashed = true)
            line(at(0f, 0f, h), top, first); label("r", at(rho * cos(p) * .5f, rho * sin(p) * .5f, h + .13f), first)
            arc(phi) { k -> at(round * cos(p * k), round * sin(p * k), 0f) }; label("φ", at((round + .2f) * cos(p * .5f), (round + .2f) * sin(p * .5f), 0f), phi)
            line(foot, top, third); label("z", at(rho * cos(p), rho * sin(p) + .15f, h * .5f), third)
        }
        Coords.SPHERICAL -> {
            val tilt = kotlin.math.atan2(rho, h)
            line(o, foot, TeColors.Dim, thin, dashed = true)
            line(foot, top, TeColors.Dim, thin, dashed = true)
            line(o, top, first); (tilt + .27f).let { t -> label("r", at(.6f * sin(t) * cos(p), .6f * sin(t) * sin(p), .6f * cos(t)), first) }
            arc(theta) { k -> (tilt * k).let { t -> at(round * 1.15f * sin(t) * cos(p), round * 1.15f * sin(t) * sin(p), round * 1.15f * cos(t)) } }
            (tilt * .45f).let { t -> label("θ", at(.68f * sin(t) * cos(p), .68f * sin(t) * sin(p), .68f * cos(t)), theta) }
            arc(phi) { k -> at(round * cos(p * k), round * sin(p * k), 0f) }; label("φ", at((round + .2f) * cos(p * .5f), (round + .2f) * sin(p * .5f), 0f), phi)
        }
    }
    drawCircle(shade(TeColors.White), s * .032f, top)
}
