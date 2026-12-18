package dev.claudio.solve.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import dev.claudio.solve.cas.Step
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Row as MathRow
import dev.claudio.solve.edit.Tokens

/** How the result came about: every rule with its general formula, then other ways to write the result. */
@Composable
fun StepsPanel(result: Result, math: MathLayout, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(TeColors.Black).safeDrawingPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(Ink.Second))
            Spacer(Modifier.width(8.dp))
            TeLabel(if (result.steps.isEmpty()) "other forms" else "steps", color = TeColors.White)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).quietClickable(onClose), contentAlignment = Alignment.Center) { MarkView("M5,5l14,14 M19,5l-14,14", TeColors.White, 22f) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(TeColors.Line))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            itemsIndexed(result.steps) { i, step -> StepCard(i + 1, step, math) }
            result.exact?.takeIf { result.steps.isNotEmpty() }?.let { item { Outcome("result", it, math) } }
            itemsIndexed(result.forms) { _, (name, row) -> Outcome(name, row, math) }
        }
    }
}

@Composable
private fun StepCard(number: Int, step: Step, math: MathLayout) {
    Row(Modifier.fillMaxWidth()) {
        Text("$number", color = Ink.Second, style = TeType.display, modifier = Modifier.width(34.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TeLabel(step.title, color = TeColors.White, modifier = Modifier.padding(top = 6.dp))
            step.formula?.let { f ->
                Box(Modifier.fillMaxWidth().border(1.dp, TeColors.Faint, TeShape).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    MathLine(row(f), math, Ink.Log, 15f, 11f, 110.dp, end = false)
                }
            }
            step.math.filter { it.isNotBlank() }.forEach { MathLine(row(it), math, null, 18f, 12f, 160.dp, end = false) }
        }
    }
}

@Composable
private fun Outcome(name: String, row: MathRow, math: MathLayout) {
    Column(Modifier.fillMaxWidth().padding(start = 34.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TeLabel(name, color = Ink.Value)
        MathLine(row, math, null, 22f, 12f, 180.dp, end = false)
    }
}

@Composable
private fun row(text: String): MathRow = remember(text) { runCatching { Tokens.read(text) }.getOrElse { MathRow() } }

/** Slide over the squares to choose rows × columns; let go to insert. */
@Composable
fun SizePicker(modifier: Modifier, onPick: (Pair<Int, Int>?) -> Unit) {
    var size by remember { mutableStateOf(2 to 2) }
    val view = LocalView.current
    val pick by rememberUpdatedState(onPick)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            TeLabel("rows × columns")
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).quietClickable { pick(null) }, contentAlignment = Alignment.Center) { MarkView("M5,5l14,14 M19,5l-14,14", TeColors.White, 20f) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).pointerInput(Unit) {
                    awaitEachGesture {
                        fun at(x: Float, y: Float) = ((y / this@pointerInput.size.height * 4).toInt().coerceIn(0, 3) + 1) to ((x / this@pointerInput.size.width * 4).toInt().coerceIn(0, 3) + 1)
                        val d = awaitFirstDown()
                        size = at(d.position.x, d.position.y)
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        while (true) {
                            val c = awaitPointerEvent().changes.first()
                            val now = at(c.position.x, c.position.y)
                            if (now != size) { size = now; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                            if (c.changedToUp()) break
                            c.consume()
                        }
                        pick(size)
                    }
                },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (r in 1..4) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in 1..4) {
                        val on = r <= size.first && c <= size.second
                        Box(Modifier.weight(1f).fillMaxHeight().background(if (on) Ink.Vector else Color.Black, TeShape).border(1.dp, if (on) Ink.Vector else TeColors.Faint, TeShape))
                    }
                }
            }
        }
        Text("${size.first} × ${size.second}", color = TeColors.White, style = TeType.displayLarge, modifier = Modifier.padding(top = 10.dp))
    }
}
