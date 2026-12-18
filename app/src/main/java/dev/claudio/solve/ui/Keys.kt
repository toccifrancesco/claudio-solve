package dev.claudio.solve.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.Doto
import dev.claudio.design.SpaceMono
import dev.claudio.design.TeColors
import dev.claudio.design.TeShape
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Box as MathBox
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Tokens

/** What is printed on a key: text, a piece of math ("x^{2}" in the tape's notation), or a drawn mark. */
sealed interface Legend {
    class Word(val text: String, val dots: Boolean = false) : Legend
    class Math(val code: String, val lead: String = "", val scale: Float = 1f) : Legend
    class Mark(val path: String) : Legend
}

/** [name] is what a screen reader says. Holding a key, or 2ND, gives [second]. */
class Key(
    val legend: Legend,
    val name: String,
    val color: Color = TeColors.White,
    val filled: Boolean = false,
    val weight: Float = 1f,
    val second: Second? = null,
    val repeats: Boolean = false,
    val big: Boolean = false,
    val keepsShift: Boolean = false,
    val act: CalcModel.() -> Unit,
)

/** [corner] is a simpler legend for the small print, when the real one would be a blur. */
class Second(val legend: Legend, val name: String, val corner: Legend, val act: CalcModel.() -> Unit) {
    constructor(legend: Legend, name: String, act: CalcModel.() -> Unit) : this(legend, name, legend, act)
}

private object Marks {
    const val LEFT = "M14.5,5l-7,7l7,7"
    const val RIGHT = "M9.5,5l7,7l-7,7"
    const val UP = "M5,14.5l7,-7l7,7"
    const val DOWN = "M5,9.5l7,7l7,-7"
    const val DELETE = "M8.5,5h12v14h-12l-6,-7z M12,9.5l5,5 M17,9.5l-5,5"
    const val TAPE = "M6,3h12v17l-3,-2l-3,2l-3,-2l-3,2z M9,8h6 M9,12h6"
}

private fun word(t: String) = Legend.Word(t)
private fun digit(d: Int) = Key(Legend.Word("$d", dots = true), "$d", big = true) { type("$d") }
private fun op(t: String, name: String) = Key(Legend.Word(t), name, Ink.Operator, filled = true, big = true) { type(t) }
private fun call(t: String) : CalcModel.() -> Unit = { type(t, "(") }
private fun func(t: String, color: Color, second: Second) = Key(word(t), t, color, filled = true, second = second, act = call(t))

private val allClear = Key(
    word("AC"), "clear", Ink.Clear, filled = true, big = true,
    second = Second(Legend.Mark(Marks.TAPE), "clear tape") { clear(); clearTape() },
) { clear() }
private val delete = Key(Legend.Mark(Marks.DELETE), "delete", repeats = true, big = true) { backspace() }
private val ansKey = Key(word("ANS"), "last answer", Ink.Value, filled = true, big = true) { type(Tokens.ANS) }
private val point = Key(word("."), "point", big = true) { type(".") }
private fun equalsKey(weight: Float = 1f) = Key(Legend.Word("="), "equals", TeColors.White, filled = true, big = true, weight = weight) { equals() }
private val percent = Key(word("%"), "percent", Ink.Operator, filled = true, big = true) { type("%") }
private val goLeft = Key(Legend.Mark(Marks.LEFT), "cursor left", repeats = true) { left() }
private val goRight = Key(Legend.Mark(Marks.RIGHT), "cursor right", repeats = true) { right() }
private val open = Key(word("("), "open parenthesis") { type("(") }
private val close = Key(word(")"), "close parenthesis") { type(")") }

/** Rows of keys, each with its share of the height. */
val BasicPad: List<Pair<Float, List<Key>>> = listOf(
    0.62f to listOf(open, close, goLeft, goRight),
    1f to listOf(allClear, delete, percent, op("÷", "divide")),
    1f to listOf(digit(7), digit(8), digit(9), op("×", "times")),
    1f to listOf(digit(4), digit(5), digit(6), op("−", "minus")),
    1f to listOf(digit(1), digit(2), digit(3), op("+", "plus")),
    1f to listOf(digit(0), point, ansKey, equalsKey()),
)

fun sciPad(hyp: Boolean, degrees: Boolean, onSecond: () -> Unit, onHyp: () -> Unit): List<Pair<Float, List<Key>>> {
    val h = if (hyp) "h" else ""
    fun trig(t: String) = func(t + h, Ink.Trig, Second(Legend.Math("$t$h^{−1}"), "inverse $t$h", call("a$t$h")))
    return listOf(
        0.68f to listOf(
            Key(word("2ND"), "second functions", Ink.Second, keepsShift = true) { onSecond() },
            Key(word("HYP"), "hyperbolic", Ink.Trig, filled = hyp, keepsShift = true) { onHyp() },
            Key(word(if (degrees) "DEG" else "RAD"), "angle unit", Ink.Trig) { toggleDegrees() },
            Key(Legend.Mark(Marks.LEFT), "cursor left", second = Second(Legend.Mark(Marks.UP), "cursor up") { up() }) { left() },
            Key(Legend.Mark(Marks.RIGHT), "cursor right", second = Second(Legend.Mark(Marks.DOWN), "cursor down") { down() }) { right() },
            Key(word("≈"), "exact or decimal", second = swapUnit) { toggleExact() },
        ),
        0.8f to listOf(
            trig("sin"), trig("cos"), trig("tan"),
            func("ln", Ink.Log, Second(Legend.Math("e^{}"), "e to the power") { powerOf("e") }),
            func("log", Ink.Log, Second(Legend.Math("10^{}"), "ten to the power") { powerOf("10") }),
            Key(Legend.Math("\\l{}"), "log with a base", Ink.Log, filled = true, second = Second(Legend.Math("\\l{2}"), "log base 2") { logBase("2") }) { logBase() },
        ),
        0.8f to listOf(
            Key(Legend.Math("\\f{}{}"), "fraction", Ink.Shape, filled = true, second = Second(Legend.Math("^{−1}", "x"), "one over") { inverse() }) { fraction() },
            Key(Legend.Math("^{2}", "x"), "squared", Ink.Shape, filled = true, second = Second(Legend.Math("^{3}", "x"), "cubed") { box(BoxKind.SUP, 0 to "3") }) { box(BoxKind.SUP, 0 to "2") },
            Key(Legend.Math("^{}", "x"), "to the power", Ink.Shape, filled = true, second = Second(Legend.Math("\\r{}{}"), "root of any index") { box(BoxKind.ROOT) }) { box(BoxKind.SUP) },
            Key(Legend.Math("\\s{}"), "square root", Ink.Shape, filled = true, second = Second(Legend.Math("\\r{3}{}"), "cube root") { box(BoxKind.ROOT, 0 to "3") }) { box(BoxKind.SQRT) },
            Key(word("("), "open parenthesis", second = Second(Legend.Math("\\a{}"), "absolute value") { box(BoxKind.ABS) }) { type("(") },
            Key(word(")"), "close parenthesis", second = Second(word("arg"), "argument", call("arg"))) { type(")") },
        ),
        0.8f to listOf(
            Key(word("π"), "pi", Ink.Value, filled = true, second = Second(word("Re"), "real part", call("Re"))) { type("π") },
            Key(word("e"), "e", Ink.Value, filled = true, second = Second(word("Im"), "imaginary part", call("Im"))) { type("e") },
            Key(Legend.Math("i"), "imaginary unit", Ink.Value, filled = true, second = Second(word("conj"), "conjugate", call("conj"))) { type("i") },
            Key(word("EE"), "times ten to the", second = Second(word("mod"), "modulo") { type("mod") }) { type(Tokens.EE) },
            Key(word("!"), "factorial", Ink.Operator, second = Second(word("nCr"), "combinations") { type("nCr") }) { type("!") },
            Key(word("%"), "percent", Ink.Operator, second = Second(word("nPr"), "permutations") { type("nPr") }) { type("%") },
        ),
        1f to listOf(digit(7), digit(8), digit(9), delete, allClear),
        1f to listOf(digit(4), digit(5), digit(6), op("×", "times"), op("÷", "divide")),
        1f to listOf(digit(1), digit(2), digit(3), op("+", "plus"), op("−", "minus")),
        1f to listOf(digit(0), point, ansKey, equalsKey(2f)),
    )
}

private val swapUnit = Second(word("i/j"), "imaginary unit i or j") { toggleImaginary() }

/** Letters, equations, calculus and vectors. [onPick] opens the matrix size picker, [onFunctions] all the functions. */
fun symPad(onSecond: () -> Unit, onPick: () -> Unit, onFunctions: () -> Unit): List<Pair<Float, List<Key>>> {
    fun letter(t: String, second: String) = Key(word(t), t, Ink.Second, filled = true, second = Second(word(second), second) { type(second) }) { type(t) }
    fun calc(code: String, name: String, scale: Float, second: Second, act: CalcModel.() -> Unit) =
        Key(Legend.Math(code, scale = scale), name, Ink.Calculus, filled = true, second = second, act = act)
    fun field(t: String, name: String, second: String, secondName: String) =
        Key(Legend.Math(t), name, Ink.Vector, filled = true, second = Second(Legend.Math(second), secondName, call(second)), act = call(t))
    fun op2(t: String, name: String, second: Second) = Key(Legend.Word(t), name, Ink.Operator, filled = true, big = true, second = second) { type(t) }
    return listOf(
        0.68f to listOf(
            Key(word("2ND"), "second functions", Ink.Second, keepsShift = true) { onSecond() },
            Key(word("f(x)"), "all functions", Ink.Trig) { onFunctions() },
            Key(Legend.Mark(Marks.LEFT), "cursor left", second = Second(Legend.Mark(Marks.UP), "cursor up") { up() }) { left() },
            Key(Legend.Mark(Marks.RIGHT), "cursor right", second = Second(Legend.Mark(Marks.DOWN), "cursor down") { down() }) { right() },
            Key(word("("), "open parenthesis", second = Second(Legend.Math("\\a{}"), "absolute value") { box(BoxKind.ABS) }) { type("(") },
            Key(word(")"), "close parenthesis") { type(")") },
            Key(word("≈"), "exact or decimal", second = swapUnit) { toggleExact() },
        ),
        0.8f to listOf(
            letter("x", "a"), letter("y", "b"), letter("z", "c"),
            letter("t", "π"),
            Key(Legend.Math("i"), "imaginary unit", Ink.Value, filled = true, second = Second(word("e"), "e") { type("e") }) { type("i") },
            Key(word("="), "equals sign", second = Second(word("∞"), "infinity") { type("∞") }) { type(Tokens.EQUALS) },
        ),
        0.8f to listOf(
            calc("\\d{x}{}", "derivative", .8f, Second(Legend.Math("\\D{x}{}{a}", scale = .8f), "derivative at a point", word("x=a")) { box(BoxKind.SLOPE, 0 to "x") }) { box(BoxKind.DERIVATIVE, 0 to "x") },
            calc("\\i{}{x}", "integral", .85f, Second(Legend.Math("\\I{a}{b}{}{x}", scale = .8f), "definite integral", word("a→b")) { box(BoxKind.AREA, 3 to "x") }) { box(BoxKind.INTEGRAL, 1 to "x") },
            Key(Legend.Math("\\q2{=}{=}", scale = .75f), "system of two equations", Ink.Vector, filled = true,
                second = Second(Legend.Math("\\q3{}{}{}", scale = .5f), "system of three equations", word("3 eq")) { grid(MathBox.system(3)) }) { grid(MathBox.system(2)) },
            Key(Legend.Math("\\m3x1{}{}{}", scale = .52f), "vector", Ink.Vector, filled = true,
                second = Second(Legend.Math("\\m2x2{}{}{}{}", scale = .7f), "matrix of any size", word("m×n")) { onPick() }) { grid(MathBox.matrix(3, 1)) },
            field("grad", "gradient", "lap", "laplacian"),
            field("div", "divergence", "curl", "curl"),
        ),
        0.8f to listOf(
            Key(Legend.Math("\\f{}{}"), "fraction", Ink.Shape, filled = true, second = Second(Legend.Math("^{−1}", "x"), "one over") { inverse() }) { fraction() },
            Key(Legend.Math("^{}", "x"), "to the power", Ink.Shape, filled = true, second = Second(Legend.Math("^{2}", "x"), "squared") { box(BoxKind.SUP, 0 to "2") }) { box(BoxKind.SUP) },
            Key(Legend.Math("\\s{}"), "square root", Ink.Shape, filled = true, second = Second(Legend.Math("\\r{}{}"), "root of any index") { box(BoxKind.ROOT) }) { box(BoxKind.SQRT) },
            func("sin", Ink.Trig, Second(word("tan"), "tan", call("tan"))),
            func("cos", Ink.Trig, Second(Legend.Math("tan^{−1}"), "inverse tan", call("atan"))),
            func("ln", Ink.Log, Second(Legend.Math("e^{}"), "e to the power") { powerOf("e") }),
        ),
        1f to listOf(digit(7), digit(8), digit(9), delete, allClear),
        1f to listOf(digit(4), digit(5), digit(6), op2("×", "times", Second(word("•"), "dot product") { type("•") }), op("÷", "divide")),
        1f to listOf(
            digit(1), digit(2), digit(3), op2("+", "plus", Second(word("det"), "determinant", call("det"))),
            op2("−", "minus", Second(Legend.Math("ᵀ", "A"), "transpose") { type(Tokens.TRANSPOSE) }),
        ),
        1f to listOf(digit(0), point, ansKey, Key(Legend.Word("SOLVE"), "solve", TeColors.White, filled = true, big = true, weight = 2f) { equals() }),
    )
}

/** Every function there is, on keys big enough to read. */
fun functionPad(): List<Pair<Float, List<Key>>> {
    fun f(t: String, color: Color) = Key(word(t), t, color, filled = true, act = call(t))
    fun inverse(t: String) = Key(Legend.Math("$t^{−1}"), "inverse $t", Ink.Trig, filled = true, act = call("a$t"))
    fun infix(t: String, name: String) = Key(word(t), name, Ink.Operator) { type(t) }
    return listOf(
        1f to listOf(f("sin", Ink.Trig), f("cos", Ink.Trig), f("tan", Ink.Trig)),
        1f to listOf(inverse("sin"), inverse("cos"), inverse("tan")),
        1f to listOf(f("sinh", Ink.Trig), f("cosh", Ink.Trig), f("tanh", Ink.Trig)),
        1f to listOf(inverse("sinh"), inverse("cosh"), inverse("tanh")),
        1f to listOf(f("ln", Ink.Log), f("log", Ink.Log), Key(Legend.Math("\\l{}"), "log with a base", Ink.Log, filled = true) { logBase() }, Key(Legend.Math("e^{}"), "e to the power", Ink.Log, filled = true) { powerOf("e") }),
        1f to listOf(f("Re", Ink.Value), f("Im", Ink.Value), f("arg", Ink.Value), f("conj", Ink.Value)),
        1f to listOf(Key(Legend.Math("\\a{}"), "absolute value", Ink.Shape, filled = true) { box(BoxKind.ABS) }, infix("!", "factorial"), infix("nCr", "combinations"), infix("mod", "modulo")),
        0.8f to listOf(Key(Legend.Mark("M5,5l14,14 M19,5l-14,14"), "close") {}),
    )
}

/** The converter's own little pad. */
fun unitPad(): List<Pair<Float, List<Key>>> {
    fun digit(t: String) = Key(Legend.Word(t, dots = true), t, big = true) { typeUnit(t) }
    return listOf(
        1f to listOf(digit("7"), digit("8"), digit("9"), Key(Legend.Mark(Marks.DELETE), "delete", repeats = true, big = true) { typeUnit("DEL") }, Key(word("AC"), "clear", Ink.Clear, filled = true, big = true) { typeUnit("AC") }),
        1f to listOf(digit("4"), digit("5"), digit("6"), Key(word("±"), "change sign", Ink.Operator, filled = true, big = true) { typeUnit("±") }, Key(word("EE"), "times ten to the", big = true) { typeUnit("E") }),
        1f to listOf(digit("1"), digit("2"), digit("3"), digit("0"), Key(word("."), "point", big = true) { typeUnit(".") }),
    )
}

@Composable
fun Keypad(rows: List<Pair<Float, List<Key>>>, shift: Boolean, math: MathLayout, modifier: Modifier, onPress: (Key, Boolean) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { (h, keys) ->
            Row(Modifier.fillMaxWidth().weight(h), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                keys.forEach { k -> KeyCap(k, shift, math, Modifier.weight(k.weight).fillMaxHeight()) { second -> onPress(k, second) } }
            }
        }
    }
}

@Composable
private fun KeyCap(key: Key, shift: Boolean, math: MathLayout, modifier: Modifier, onPress: (second: Boolean) -> Unit) {
    val view = LocalView.current
    var down by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onPress)
    val current by rememberUpdatedState(key)
    val shifted by rememberUpdatedState(shift)
    val armed = shift && key.second != null
    val lit = key.filled || key.keepsShift && shift && key.name == "second functions"
    val face = when {
        armed -> TeColors.Black
        lit -> key.color
        else -> TeColors.Black
    }
    val ink = when {
        armed -> Ink.Second
        lit -> TeColors.Black
        else -> key.color
    }
    val line = if (armed) Ink.Second else if (key.color == TeColors.White && !key.filled) TeColors.Faint else key.color

    Box(
        modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    down = true
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    val k = current
                    val hold = viewConfiguration.longPressTimeoutMillis
                    try {
                        // Plain keys act on touch-down: a calculator must keep up with fast typing.
                        val waits = k.second != null && !shifted
                        if (!waits) press(shifted && k.second != null)
                        var first = true
                        while (true) {
                            val up = try {
                                withTimeout(if (first) hold else 55L) { waitForUpOrCancellation(); true }
                            } catch (_: PointerEventTimeoutCancellationException) {
                                false
                            }
                            if (up) {
                                if (waits && first) press(false)
                                break
                            }
                            if (waits && first) {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                press(true)
                            }
                            first = false
                            if (k.repeats) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                press(false)
                            } else {
                                waitForUpOrCancellation()
                                break
                            }
                        }
                    } finally {
                        down = false
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = if (armed) key.second!!.name else key.name
                onClick { press(armed); true }
            }
            // The cap sinks a little, like a real one.
            .offset(y = if (down) 1.5.dp else 0.dp)
            .background(if (down) lerp(face, TeColors.White, if (face == TeColors.Black) .22f else .45f) else face, TeShape)
            .border(1.dp, line, TeShape),
        contentAlignment = Alignment.Center,
    ) {
        val second = key.second
        if (second != null && !shift) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 4.dp)) {
                LegendView(second.corner, if (lit) TeColors.Black else Ink.Second, 10f, math)
            }
        }
        val main = if (armed) second!!.legend else key.legend
        val size = when {
            main is Legend.Word && main.dots -> 36f
            key.big -> if (main is Legend.Word && main.text.length > 1) 19f else 28f
            main is Legend.Word && main.text.length == 1 -> 20f
            else -> 15f
        }
        val lowered = second != null && !shift
        Box(Modifier.fillMaxSize().padding(top = if (lowered) 10.dp else 0.dp), contentAlignment = Alignment.Center) {
            LegendView(main, ink, size, math)
        }
    }
}

@Composable
private fun LegendView(l: Legend, color: Color, size: Float, math: MathLayout) {
    when (l) {
        is Legend.Word -> Text(
            l.text, color = color, maxLines = 1, softWrap = false,
            style = TextStyle(fontFamily = if (l.dots) Doto else SpaceMono, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.1f).sp),
        )
        is Legend.Math -> MathLegend(l, color, size, math)
        is Legend.Mark -> MarkView(l.path, color, if (size <= 10) 11f else size + 5f)
    }
}

@Composable
private fun MathLegend(l: Legend.Math, color: Color, size: Float, math: MathLayout) {
    val density = LocalDensity.current
    val scene = remember(l, color, size, density, math) {
        val row = Tokens.read(l.code)
        l.lead.reversed().forEach { row.add(Glyph("$it"), 0) }
        math.lay(row, with(density) { (size * l.scale).sp.toPx() }, color)
    }
    with(density) { Canvas(Modifier.requiredSize(scene.width.toDp(), scene.height.toDp())) { scene.draw(this) } }
}

@Composable
fun MarkView(path: String, color: Color, size: Float) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(Modifier.requiredSize(size.dp, size.dp)) {
        val k = this.size.width / 24f
        val scaled = Path().apply { addPath(p); transform(Matrix().apply { scale(k, k) }) }
        drawPath(scaled, color, style = Stroke(maxOf(1.dp.toPx(), 2.2f * k), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
