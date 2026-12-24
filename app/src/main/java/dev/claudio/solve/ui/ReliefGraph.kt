package dev.claudio.solve.ui

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.graph.Mesh
import dev.claudio.solve.graph.Relief
import dev.claudio.solve.graph.ReliefScene
import dev.claudio.solve.graph.Tick
import dev.claudio.solve.graph.Ticks
import dev.claudio.solve.graph.Tile
import dev.claudio.solve.graph.Turntable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/** Low to high: the suite's own colors, from the coldest to the warmest. */
private val heat = listOf(Color(0xFF5A2BD6), Ink.Trig, Ink.Vector, Ink.Second, Ink.Operator)
private val table = IntArray(256 * 32).also { t ->
    for (h in 0..255) for (l in 0..31) {
        val at = h / 255f * (heat.size - 1)
        val i = at.toInt().coerceAtMost(heat.size - 2)
        // The side in the shade keeps half of its light.
        t[h * 32 + l] = lerp(Color.Black, lerp(heat[i], heat[i + 1], at - i), .5f + .5f * l / 31).toArgb()
    }
}
private fun shade(z: Double, light: Double) = table[((z + 1) * 127.5).toInt().coerceIn(0, 255) * 32 + (light * 31).toInt().coerceIn(0, 31)]

@Composable
internal fun ReliefGraph(plot: Relief, values: Map<String, Double>, math: MathLayout, letters: Lettering, fits: Int, modifier: Modifier) {
    val scene = remember(plot, values) { ReliefScene(plot, values) }
    var reach by remember(plot) { mutableStateOf<Double?>(null) }
    var mesh by remember(plot) { mutableStateOf<Mesh?>(null) }
    var yaw by remember(plot) { mutableStateOf(-.62) }
    var pitch by remember(plot) { mutableStateOf(.52) }
    // Where the finger touched, in x and y.
    var pick by remember(plot) { mutableStateOf<Triple<Double, Double, Int>?>(null) }
    val view = LocalView.current
    val painter = remember { SurfacePainter() }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            plot.sheets.distinctBy { it.label.toString() }.forEach { MathTag(it.label, math, null, 15f, 44.dp) }
        }
        LaunchedEffect(plot, fits) { reach = withContext(Dispatchers.Default) { scene.reach() }; if (fits > 0) { yaw = -.62; pitch = .52; pick = null } }
        LaunchedEffect(scene, reach) { val r = reach ?: return@LaunchedEffect; mesh = withContext(Dispatchers.Default) { scene.mesh(r) } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val w = with(density) { maxWidth.toPx() }; val h = with(density) { maxHeight.toPx() }
            val m = mesh
            val turn = Turntable(yaw, pitch, minOf(w * .315, h * .36), w * .52, h * .52, m?.tall ?: .85)
            Canvas(Modifier.fillMaxSize().clipToBounds().touch(Touch(
                drag = { d -> yaw += d.x * .0075; pitch = (pitch + d.y * .0055).coerceIn(.06, 1.5) },
                pinch = { kx, ky, _ -> val k = maxOf(kx, ky).let { if (it > 1f) it else minOf(kx, ky) }; reach = reach?.let { (it / k).coerceIn(1e-4, 1e5) }; pick = null },
                tap = { p ->
                    pick = m?.let { painter.find(it, turn, p, with(density) { 26.dp.toPx() }) }
                    if (pick != null) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                },
            )).semantics { contentDescription = "surface ${plot.sheets.joinToString { it.label.toString() }}" }) {
                if (m == null) return@Canvas
                box(m, turn, plot, letters)
                drawIntoCanvas { painter.paint(it.nativeCanvas, m, turn, density.density) }
                pick?.let { (x, y, sheet) ->
                    val z = scene.height(sheet, x, y)
                    if (!z.isNaN()) {
                        val (a, b) = (x - m.cx) / m.reach to (y - m.cy) / m.reach
                        val p = Offset(turn.px(a, b).toFloat(), turn.py(a, b, m.height(z).coerceIn(-1.0, 1.0)).toFloat())
                        val foot = Offset(p.x, turn.py(a, b, -1.0).toFloat())
                        drawLine(TeColors.White, p, foot, 1.dp.toPx())
                        drawCircle(TeColors.Black, 8.dp.toPx(), p); drawCircle(TeColors.White, 8.dp.toPx(), p, style = Stroke(2.dp.toPx())); drawCircle(TeColors.White, 3.dp.toPx(), p)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().height(70.dp).padding(top = 10.dp)) {
            val p = pick
            val m = mesh
            if (p == null || m == null) {
                TeLabel("drag to turn · pinch for more or less · tap to read")
                if (m != null) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TeLabel(Ticks.reading(m.z0, (m.z1 - m.z0) / 500), color = TeColors.White)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.width(150.dp).height(6.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(heat)))
                    Spacer(Modifier.width(8.dp))
                    TeLabel(Ticks.reading(m.z1, (m.z1 - m.z0) / 500), color = TeColors.White)
                }
            } else {
                TeLabel("on the surface", color = Ink.Second)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    val r = m.reach / 400
                    val z = scene.height(p.third, p.first, p.second)
                    for ((n, v, e) in listOf(Triple(plot.x, p.first, r), Triple(plot.y, p.second, r), Triple(plot.up, z, (m.z1 - m.z0) / 1000)))
                        MathTag(Tokens.read("$n=" + Ticks.reading(v, e).let { t -> if ("E" in t) t.replace("E", "×10^{") + "}" else t }), math, null, 20f, 34.dp)
                }
            }
        }
    }
}

/** The floor with its numbers and the two walls behind the surface. */
private fun DrawScope.box(m: Mesh, t: Turntable, plot: Relief, letters: Lettering) {
    fun at(x: Double, y: Double, z: Double) = Offset(t.px(x, y).toFloat(), t.py(x, y, z).toFloat())
    val thin = 1.dp.toPx()
    val dim = Color(0xFF3A3A3A)
    // The corner farthest from the eye is where the walls meet.
    val bx = if (t.near(1.0, 0.0, 0.0) < t.near(-1.0, 0.0, 0.0)) 1.0 else -1.0
    val by = if (t.near(0.0, 1.0, 0.0) < t.near(0.0, -1.0, 0.0)) 1.0 else -1.0
    val tx = Ticks.of(m.cx - m.reach, m.cx + m.reach, 5).filter { it.label != null }
    val ty = Ticks.of(m.cy - m.reach, m.cy + m.reach, 5).filter { it.label != null }
    val tz = Ticks.of(m.z0, m.z1, 4).filter { it.label != null }
    fun u(k: Tick, c: Double) = (k.at - c) / m.reach
    for (k in tx) { drawLine(dim, at(u(k, m.cx), -1.0, -1.0), at(u(k, m.cx), 1.0, -1.0), 1f); drawLine(dim, at(u(k, m.cx), by, -1.0), at(u(k, m.cx), by, 1.0), 1f) }
    for (k in ty) { drawLine(dim, at(-1.0, u(k, m.cy), -1.0), at(1.0, u(k, m.cy), -1.0), 1f); drawLine(dim, at(bx, u(k, m.cy), -1.0), at(bx, u(k, m.cy), 1.0), 1f) }
    for (k in tz) m.height(k.at).let { z -> drawLine(dim, at(-1.0, by, z), at(1.0, by, z), 1f); drawLine(dim, at(bx, -1.0, z), at(bx, 1.0, z), 1f) }
    val edges = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)
    for (i in 0..3) drawLine(TeColors.Dim, at(edges[i].first, edges[i].second, -1.0), at(edges[(i + 1) % 4].first, edges[(i + 1) % 4].second, -1.0), thin)
    drawLine(TeColors.Dim, at(-1.0, by, 1.0), at(1.0, by, 1.0), thin); drawLine(TeColors.Dim, at(bx, -1.0, 1.0), at(bx, 1.0, 1.0), thin)
    for ((x, y) in edges) if (x == bx || y == by) drawLine(TeColors.Dim, at(x, y, -1.0), at(x, y, 1.0), thin)

    fun put(s: String, p: Offset, away: Offset, c: Color, sp: Float = 9.5f, more: Float = 0f) {
        val r = letters.of(s, sp)
        val d = away / away.getDistance().coerceAtLeast(1e-3f)
        val q = p + d * ((8 + more).dp.toPx() + hypot(r.size.width * d.x, r.size.height * d.y) / 2)
        drawText(r, c, q - Offset(r.size.width / 2f, r.size.height / 2f))
    }
    val o = at(0.0, 0.0, -1.0)
    // Numbers on the two edges nearest to the eye.
    val downX = at(0.0, -by, -1.0) - o; val downY = at(-bx, 0.0, -1.0) - o
    for (k in tx) if (kotlin.math.abs(u(k, m.cx)) < .93) put(k.label!!, at(u(k, m.cx), -by, -1.0), downX, TeColors.Dim)
    for (k in ty) if (kotlin.math.abs(u(k, m.cy)) < .93) put(k.label!!, at(-bx, u(k, m.cy), -1.0), downY, TeColors.Dim)
    put(plot.x, at(0.0, -by, -1.0), downX, TeColors.White, 13f, 17f)
    put(plot.y, at(-bx, 0.0, -1.0), downY, TeColors.White, 13f, 17f)
    val left = edges.minByOrNull { (x, y) -> t.px(x, y) }!!
    for (k in tz) put(k.label!!, at(left.first, left.second, m.height(k.at)), Offset(-1f, 0f), TeColors.Dim)
    put(plot.up, at(left.first, left.second, 1.0) + Offset(0f, -10.dp.toPx()), Offset(-1f, 0f), TeColors.White, 13f)
}

/** Fills and lines of a surface, one diagonal of tiles after the other from the back. */
private class SurfacePainter {
    private val fill = Paint()
    private val line = Paint().apply { isAntiAlias = true; color = 0x73000000; style = Paint.Style.STROKE }
    private var xy = FloatArray(4096)
    private var colors = IntArray(2048)
    private var edges = FloatArray(4096)

    fun paint(c: AndroidCanvas, m: Mesh, t: Turntable, density: Float) {
        line.strokeWidth = .8f * density
        for (row in t.ordered(m)) {
            var n = 0; var e = 0
            val most = row.sumOf { (it.p.size / 3 - 2) * 3 }
            if (xy.size < most * 2) { xy = FloatArray(most * 2); colors = IntArray(most) }
            val lines = row.sumOf { it.p.size / 3 } * 4
            if (edges.size < lines) edges = FloatArray(lines)
            for (tile in row) {
                val p = tile.p
                val k = p.size / 3
                fun corner(i: Int) { xy[2 * n] = t.px(p[3 * i], p[3 * i + 1]).toFloat(); xy[2 * n + 1] = t.py(p[3 * i], p[3 * i + 1], p[3 * i + 2]).toFloat(); colors[n] = shade(p[3 * i + 2], tile.light); n++ }
                for (i in 1 until k - 1) { corner(0); corner(i); corner(i + 1) }
                for (i in 0 until k) if (tile.rim[i]) {
                    val j = (i + 1) % k
                    edges[e++] = t.px(p[3 * i], p[3 * i + 1]).toFloat(); edges[e++] = t.py(p[3 * i], p[3 * i + 1], p[3 * i + 2]).toFloat()
                    edges[e++] = t.px(p[3 * j], p[3 * j + 1]).toFloat(); edges[e++] = t.py(p[3 * j], p[3 * j + 1], p[3 * j + 2]).toFloat()
                }
            }
            c.drawVertices(AndroidCanvas.VertexMode.TRIANGLES, n * 2, xy, 0, null, 0, colors, 0, null, 0, 0, fill)
            c.drawLines(edges, 0, e, line)
        }
    }

    /** The nearest visible point under a touch: x, y and which sheet. */
    fun find(m: Mesh, t: Turntable, at: Offset, reach: Float): Triple<Double, Double, Int>? {
        var best: Triple<Double, Double, Int>? = null
        // What is painted last is what the finger touches.
        for (tile in t.ordered(m).flatten()) hit(tile, t, at)?.let { (x, y) -> best = Triple(m.cx + x * m.reach, m.cy + y * m.reach, tile.sheet) }
        if (best != null) return best
        val near = m.tiles.minByOrNull { hypot(t.px(it.p[0], it.p[1]) - at.x, t.py(it.p[0], it.p[1], it.p[2]) - at.y) } ?: return null
        return if (hypot(t.px(near.p[0], near.p[1]) - at.x, t.py(near.p[0], near.p[1], near.p[2]) - at.y) > reach) null else Triple(m.cx + near.p[0] * m.reach, m.cy + near.p[1] * m.reach, near.sheet)
    }

    private fun hit(tile: Tile, t: Turntable, at: Offset): Pair<Double, Double>? {
        val p = tile.p
        fun x(i: Int) = t.px(p[3 * i], p[3 * i + 1])
        fun y(i: Int) = t.py(p[3 * i], p[3 * i + 1], p[3 * i + 2])
        for (i in 1 until p.size / 3 - 1) {
            val j = i + 1
            val det = (x(i) - x(0)) * (y(j) - y(0)) - (x(j) - x(0)) * (y(i) - y(0))
            if (kotlin.math.abs(det) < 1e-9) continue
            val a = ((at.x - x(0)) * (y(j) - y(0)) - (x(j) - x(0)) * (at.y - y(0))) / det
            val b = ((x(i) - x(0)) * (at.y - y(0)) - (at.x - x(0)) * (y(i) - y(0))) / det
            if (a >= 0 && b >= 0 && a + b <= 1) return p[0] + a * (p[3 * i] - p[0]) + b * (p[3 * j] - p[0]) to p[1] + a * (p[3 * i + 1] - p[1]) + b * (p[3 * j + 1] - p[1])
        }
        return null
    }
}
