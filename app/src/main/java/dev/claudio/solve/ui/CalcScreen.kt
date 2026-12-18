package dev.claudio.solve.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.Doto
import dev.claudio.design.SpaceMono
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import kotlinx.coroutines.delay
import dev.claudio.solve.edit.Line
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Box as MathBox
import dev.claudio.solve.edit.Row as MathRow

@Composable
fun CalcScreen(model: CalcModel) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(64)
    val math = remember(measurer, density, model.imaginary) { MathLayout(measurer, density, model.imaginary) }
    var picking by remember { mutableStateOf(false) }
    var functions by remember { mutableStateOf(false) }
    var shift by remember { mutableStateOf(false) }
    var hyp by remember { mutableStateOf(false) }

    val ready = model.answer as? Answer.Ok
    if (model.showSteps && ready != null) {
        BackHandler { model.showSteps = false }
        StepsPanel(ready.result, math) { model.showSteps = false }
        return
    }
    BackHandler(picking || functions) { picking = false; functions = false }
    Column(Modifier.fillMaxSize().background(TeColors.Black).safeDrawingPadding().padding(horizontal = 12.dp)) {
        ModeBar(model)
        if (model.mode == Mode.TOOLS) {
            ToolsScreen(model, math, Modifier.weight(1f).fillMaxWidth())
            return@Column
        }
        Display(model, math, Modifier.weight(1f).fillMaxWidth())
        val pad = Modifier.fillMaxWidth().weight(1.32f).padding(bottom = 8.dp)
        if (picking) {
            SizePicker(pad) { size ->
                picking = false
                size?.let { (r, c) -> model.grid(MathBox.matrix(r, c)) }
            }
            return@Column
        }
        if (functions && model.mode == Mode.SYM) {
            Keypad(remember { functionPad() }, false, math, pad) { key, _ -> key.act(model); functions = false }
            return@Column
        }
        val rows = when (model.mode) {
            Mode.SYM, Mode.TOOLS -> remember { symPad({ shift = !shift }, { picking = true }, { functions = true }) }
            Mode.BASIC -> BasicPad
            Mode.SCI -> remember(hyp, model.degrees) { sciPad(hyp, model.degrees, { shift = !shift }, { hyp = !hyp }) }
        }
        Keypad(rows, shift && model.mode != Mode.BASIC, math, pad) { key, second ->
            if (second) key.second!!.act(model) else key.act(model)
            if (!key.keepsShift) shift = false
        }
    }
}

@Composable
private fun ModeBar(model: CalcModel) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        ModeTab("basic", Ink.Operator, model.mode == Mode.BASIC) { model.show(Mode.BASIC) }
        ModeTab("scientific", Ink.Trig, model.mode == Mode.SCI) { model.show(Mode.SCI) }
        ModeTab("symbolic", Ink.Second, model.mode == Mode.SYM) { model.show(Mode.SYM) }
        ModeTab("tools", Ink.Vector, model.mode == Mode.TOOLS) { model.show(Mode.TOOLS) }
    }
}

@Composable
private fun ModeTab(text: String, color: Color, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxHeight().border(1.dp, if (on) TeColors.White else TeColors.Line, TeShape).quietClickable(onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (on) color else TeColors.Faint))
        Spacer(Modifier.width(6.dp))
        TeLabel(text, color = if (on) TeColors.White else TeColors.Dim)
    }
}

@Composable
private fun Display(model: CalcModel, math: MathLayout, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val room = maxHeight
        Column(Modifier.fillMaxSize()) {
            // The line just finished is still on the display, so the tape leaves it out.
            val past = if (model.done) model.tape.dropLast(1) else model.tape.toList()
            Tape(past, model, math, Modifier.weight(1f).fillMaxWidth())
            Box(Modifier.fillMaxWidth().height(1.dp).background(TeColors.Line))
            TypedLine(model, math, room * .46f)
            AnswerLine(model, math, room * .34f)
        }
    }
}

@Composable
private fun TypedLine(model: CalcModel, math: MathLayout, maxHeight: Dp) {
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        val version = model.version
        val endPad = with(density) { 6.dp.toPx() }
        val room = with(density) { maxWidth.toPx() } - endPad * 2
        val tall = with(density) { maxHeight.toPx() }
        val scene = remember(version, room, tall, math) { fit(math, model.editor.root, 34f, 17f, density, room, tall) }
        val caret = scene.caret(model.editor.row, model.editor.at)
        val live by rememberUpdatedState(scene)

        LaunchedEffect(scene, caret?.first) {
            // Keep the cursor in sight on lines longer than the display.
            val x = (caret?.first ?: 0f) + endPad
            val w = room + endPad * 2
            val margin = w * .12f
            if (x < scroll.value + margin) scroll.scrollTo((x - margin).toInt().coerceAtLeast(0))
            else if (x > scroll.value + w - margin) scroll.scrollTo((x - w + margin).toInt())
        }
        var blink by remember { mutableStateOf(true) }
        LaunchedEffect(version, model.done) {
            blink = true
            while (!model.done) { delay(530); blink = !blink }
        }
        Box(
            Modifier.fillMaxWidth().horizontalScroll(scroll).pointerInput(Unit) {
                detectTapGestures { p -> live.nearest(Offset(p.x - endPad, p.y))?.let { (r, i) -> model.place(r, i) } }
            },
        ) {
            with(density) {
                Canvas(
                    Modifier.size((scene.width + endPad * 2).coerceAtLeast(room).toDp(), scene.height.toDp())
                        .semantics { contentDescription = "Typed: ${model.editor.root}" },
                ) {
                    drawContext.transform.translate(endPad, 0f)
                    scene.draw(this)
                    if (blink && !model.done && caret != null) {
                        val (x, top, bottom) = caret
                        drawRect(TeColors.White, Offset(x - 1.dp.toPx(), top), Size(2.dp.toPx(), bottom - top))
                    }
                }
            }
        }
    }
}

/** The largest size at which the row fits, between [max] and [min] sp. */
private fun fit(math: MathLayout, row: MathRow, max: Float, min: Float, density: Density, w: Float, h: Float, tint: Color? = null): Scene {
    var size = max
    while (true) {
        val s = math.lay(row, with(density) { size.sp.toPx() }, tint)
        if (size <= min || (s.width <= w && s.height <= h)) return s
        size = (size * minOf(.94f, maxOf(minOf(w / s.width, h / s.height), .6f))).coerceAtLeast(min)
    }
}

@Composable
private fun AnswerLine(model: CalcModel, math: MathLayout, maxHeight: Dp) {
    val a = model.answer
    Column(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(top = 4.dp, bottom = 8.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Bottom) {
        when (a) {
            Answer.None -> {}
            is Answer.Bad -> Message(a.message, TeColors.Alert)
            is Answer.Ok -> {
                val r = a.result
                val tint = if (model.done) null else TeColors.Dim
                val bright = if (model.done) TeColors.White else TeColors.Dim
                val exact = r.exact.takeIf { model.mode != Mode.BASIC || r.decimal.isEmpty() }
                val decimal = r.decimal.replace("i", model.imaginary)
                when {
                    r.lines.isNotEmpty() || r.note != null -> {
                        Column(Modifier.heightIn(max = maxHeight * 1.3f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            r.lines.forEach { SolutionLine(it, math, tint, model) }
                        }
                        r.note?.let { Spacer(Modifier.height(4.dp)); Message(it, if (r.lines.isEmpty()) bright else Ink.Second) }
                    }
                    exact != null && decimal.isEmpty() -> MathLine(if (model.exactFirst) exact else r.plain ?: exact, math, tint, 28f, 13f, maxHeight)
                    exact != null && model.exactFirst -> {
                        MathLine(exact, math, tint, 30f, 14f, maxHeight)
                        Spacer(Modifier.height(4.dp))
                        Text((if (r.rounded) "≈ " else "= ") + decimal, color = TeColors.Dim, style = TeType.body, maxLines = 1)
                    }
                    else -> {
                        if (exact != null) {
                            MathLine(exact, math, TeColors.Dim, 15f, 10f, maxHeight)
                            Spacer(Modifier.height(4.dp))
                        }
                        Decimal(decimal, bright, 40f)
                    }
                }
                Extras(r, model)
            }
        }
    }
}

@Composable
private fun Message(text: String, color: Color) =
    TeLabel(text, color = color, style = TeType.label.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))

/** "x = √2", with the decimals on the left when they add something. */
@Composable
private fun SolutionLine(l: Line, math: MathLayout, tint: Color?, model: CalcModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (l.decimal.isNotEmpty()) {
            Text("≈ " + l.decimal.replace("i", model.imaginary), color = TeColors.Dim, style = TeType.body.copy(fontSize = 11.sp), maxLines = 1)
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f)) { MathLine(l.exact, math, tint, 24f, 13f, 90.dp) }
    }
}

/** What else there is to see: the steps, and the other letters the equation could be solved for. */
@Composable
private fun Extras(r: Result, model: CalcModel) {
    if (model.mode == Mode.BASIC || r.steps.isEmpty() && r.forms.isEmpty() && r.choices.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (r.steps.isNotEmpty() || r.forms.isNotEmpty()) {
            Chip(if (r.steps.isNotEmpty()) "steps ${r.steps.size}" else "forms ${r.forms.size}", Ink.Second, true) { model.showSteps = true }
        }
        if (r.choices.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
            TeLabel("solve for")
            r.choices.take(5).forEach { n -> Chip(n, TeColors.White, n == r.variable) { model.solveFor(n) } }
        }
    }
}

@Composable
internal fun Chip(text: String, color: Color, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(32.dp).widthIn(min = 32.dp).background(if (on) color else TeColors.Black, TeShape)
            .border(1.dp, if (on) color else TeColors.Faint, TeShape).quietClickable(onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.let { if (it.length == 1) it else it.uppercase() }, color = if (on) TeColors.Black else TeColors.Dim, style = TeType.label.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp), maxLines = 1)
    }
}

/** Dot-matrix number, shrunk until it fits on one line. */
@Composable
internal fun Decimal(text: String, color: Color, max: Float) {
    // Doto is monospaced: 0.62 of the size per character. "i" and "E" are in the font.
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        val size = minOf(max, maxWidth.value / (text.length * .64f)).coerceAtLeast(12f)
        // Doto's own point is a blob of five dots that reads like a plus, so the point is borrowed.
        val shown = remember(text) {
            buildAnnotatedString {
                text.forEach { c -> if (c == '.') withStyle(SpanStyle(fontFamily = SpaceMono)) { append(c) } else append(c) }
            }
        }
        Text(
            shown, color = color, maxLines = 1, softWrap = false,
            style = TextStyle(fontFamily = Doto, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.1f).sp),
        )
    }
}

@Composable
internal fun MathLine(row: MathRow, math: MathLayout, tint: Color?, max: Float, min: Float, maxHeight: Dp, scroll: ScrollState = rememberScrollState(), end: Boolean = true, wrap: Boolean = false) {
    BoxWithConstraints(if (wrap) Modifier else Modifier.fillMaxWidth(), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val scene = remember(row, tint, w, h, math) { fit(math, row, max, min, density, w, h, tint) }
        with(density) {
            Box(Modifier.horizontalScroll(scroll)) {
                Canvas(Modifier.size(scene.width.toDp(), scene.height.toDp()).semantics { contentDescription = row.toString() }) { scene.draw(this) }
            }
        }
    }
}

/** Everything worked out so far. Tap a question to edit it again, tap an answer to use it. */
@Composable
private fun Tape(past: List<Entry>, model: CalcModel, math: MathLayout, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(past.size) { list.scrollToItem(0) }
    LazyColumn(modifier, state = list, reverseLayout = true) {
        items(past.asReversed(), key = { it.id }) { e ->
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Box(Modifier.fillMaxWidth().quietClickable { model.recall(e) }) {
                    MathLine(e.asked, math, TeColors.Dim, 14f, 10f, 90.dp, end = false)
                }
                Box(Modifier.align(Alignment.End).quietClickable { model.insertValue(e) }.padding(top = 2.dp, start = 24.dp)) {
                    val exact = e.exact.takeIf { e.decimal.isEmpty() || model.exactFirst && model.mode != Mode.BASIC }
                    if (exact != null && exact.items.isNotEmpty()) MathLine(exact, math, TeColors.White, 15f, 10f, 70.dp)
                    else if (e.decimal.isNotEmpty()) Decimal(e.decimal.replace("i", model.imaginary), TeColors.White, 20f)
                    else e.note?.let { TeLabel(it, color = TeColors.White) }
                }
            }
        }
    }
}
