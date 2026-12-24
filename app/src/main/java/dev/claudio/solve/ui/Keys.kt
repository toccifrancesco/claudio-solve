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
import androidx.compose.foundation.layout.wrapContentHeight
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
import dev.claudio.solve.code.Base
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Box as MathBox
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Letters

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
    /** The size of the legend, when the usual one is too much for the key. */
    val size: Float? = null,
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

/**
 * Letters, equations, calculus and vectors. [letters] are the three of the coordinates in use; [onPanel] opens
 * the panels that take the place of the keys.
 */
fun symPad(letters: List<String>, onSecond: () -> Unit, onPanel: (Panel) -> Unit): List<Pair<Float, List<Key>>> {
    fun letter(t: String, second: String) = Key(word(t), t, Ink.Second, filled = true, second = Second(word(second), second) { type(second) }) { type(t) }
    fun calc(code: String, name: String, scale: Float, second: Second, act: CalcModel.() -> Unit) =
        Key(Legend.Math(code, scale = scale), name, Ink.Calculus, filled = true, second = second, act = act)
    fun op2(t: String, name: String, second: Second) = Key(Legend.Word(t), name, Ink.Operator, filled = true, big = true, second = second) { type(t) }
    return listOf(
        0.68f to listOf(
            Key(word("2ND"), "second functions", Ink.Second, keepsShift = true) { onSecond() },
            Key(word("f(x)"), "all functions", Ink.Trig) { onPanel(Panel.FUNCTIONS) },
            Key(Legend.Mark(Marks.LEFT), "cursor left", second = Second(Legend.Mark(Marks.UP), "cursor up") { up() }) { left() },
            Key(Legend.Mark(Marks.RIGHT), "cursor right", second = Second(Legend.Mark(Marks.DOWN), "cursor down") { down() }) { right() },
            Key(word("("), "open parenthesis", second = Second(Legend.Math("\\a{}"), "absolute value") { box(BoxKind.ABS) }) { type("(") },
            Key(word(")"), "close parenthesis") { type(")") },
            Key(word("≈"), "exact or decimal", second = swapUnit) { toggleExact() },
        ),
        0.8f to listOf(
            letter(letters[0], "a"), letter(letters[1], "b"), letter(letters[2], "c"),
            letter("t", "π"),
            Key(word("A…ω"), "all letters", Ink.Second) { onPanel(Panel.LETTERS) },
            Key(Legend.Math("i"), "imaginary unit", Ink.Value, filled = true, second = Second(word("e"), "e") { type("e") }) { type("i") },
            Key(word("="), "equals sign", second = Second(word("∞"), "infinity") { type("∞") }) { type(Tokens.EQUALS) },
        ),
        0.8f to listOf(
            calc("\\d{x}{}", "derivative", .8f, Second(Legend.Math("\\D{x}{}{a}", scale = .8f), "derivative at a point", word("x=a")) { box(BoxKind.SLOPE, 0 to "x") }) { box(BoxKind.DERIVATIVE, 0 to "x") },
            calc("\\i{}{x}", "integral", .85f, Second(Legend.Math("\\I{a}{b}{}{x}", scale = .8f), "definite integral", word("a→b")) { box(BoxKind.AREA, 3 to "x") }) { box(BoxKind.INTEGRAL, 1 to "x") },
            Key(Legend.Math("\\q2{=}{=}", scale = .75f), "system of two equations", Ink.Vector, filled = true,
                second = Second(Legend.Math("\\q3{}{}{}", scale = .5f), "system of up to six equations", word("3–6")) { onPanel(Panel.EQUATIONS) }) { grid(MathBox.system(2)) },
            Key(Legend.Math("\\m3x1{}{}{}", scale = .52f), "vector", Ink.Vector, filled = true,
                second = Second(Legend.Math("\\m2x2{}{}{}{}", scale = .7f), "matrix of any size", word("m×n")) { onPanel(Panel.SIZE) }) { grid(MathBox.matrix(3, 1)) },
            Key(Legend.Math("grad", scale = 1.25f), "gradient, divergence, curl, laplacian", Ink.Vector, filled = true,
                second = Second(word("eig"), "eigenvalues and eigenvectors", call("eig"))) { onPanel(Panel.NABLA) },
            Key(Legend.Math("y′ laplace", scale = .95f), "differential equations, transforms, Bode and Nyquist", Ink.Calculus, filled = true) { onPanel(Panel.SIGNALS) },
            Key(word("lim Σ"), "limits, sums, series, poles, inequalities", Ink.Calculus, filled = true) { onPanel(Panel.ANALYSIS) },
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
        1f to listOf(f("det", Ink.Vector), f("tr", Ink.Vector), f("rank", Ink.Vector), f("eig", Ink.Vector), Key(Legend.Math("ᵀ", "A"), "transpose", Ink.Vector, filled = true) { type(Tokens.TRANSPOSE) }),
        0.8f to listOf(Key(Legend.Mark("M5,5l14,14 M19,5l-14,14"), "close") {}),
    )
}

/** Limits, sums and products, series, poles, and the signs of an inequality. */
fun analysisPad(): List<Pair<Float, List<Key>>> {
    fun calc(code: String, name: String, scale: Float, act: CalcModel.() -> Unit) = Key(Legend.Math(code, scale = scale), name, Ink.Calculus, filled = true, act = act)
    fun sign(t: String, name: String) = Key(word(t), name, Ink.Operator, filled = true, big = true) { type(t) }
    return listOf(
        1f to listOf(
            calc("\\L{x}{a}{}", "limit", 1.55f) { box(BoxKind.LIMIT, 0 to "x") },
            calc("\\L{x}{∞}{}", "limit at infinity", 1.55f) { box(BoxKind.LIMIT, 0 to "x", 1 to "∞") },
            calc("\\L{x}{a⁺}{}", "limit from the right", 1.55f) { box(BoxKind.LIMIT, 0 to "x", 1 to "⁺") },
            calc("\\L{x}{a⁻}{}", "limit from the left", 1.55f) { box(BoxKind.LIMIT, 0 to "x", 1 to "⁻") },
        ),
        1.25f to listOf(
            calc("\\S{k}{1}{n}{}", "sum", 1.55f) { box(BoxKind.SUM, 0 to "k") },
            calc("\\S{k}{1}{∞}{}", "endless sum", 1.55f) { box(BoxKind.SUM, 0 to "k", 2 to "∞") },
            calc("\\P{k}{1}{n}{}", "product", 1.55f) { box(BoxKind.PRODUCT, 0 to "k") },
            calc("\\P{k}{1}{∞}{}", "endless product", 1.55f) { box(BoxKind.PRODUCT, 0 to "k", 2 to "∞") },
        ),
        1.1f to listOf(
            calc("\\T{x}{a}{n}{}", "Taylor series", 1.55f) { box(BoxKind.TAYLOR, 0 to "x") },
            calc("\\R{z}{a}{}", "residue", 1.55f) { box(BoxKind.RESIDUE, 0 to "z") },
            Key(word("poles"), "poles and zeros", Ink.Calculus, filled = true, act = call("poles")),
            Key(word("∞"), "infinity", Ink.Value, filled = true, big = true) { type("∞") },
        ),
        1f to listOf(sign("<", "less than"), sign(">", "greater than"), sign("≤", "at most"), sign("≥", "at least")),
        0.8f to listOf(Key(Legend.Mark("M5,5l14,14 M19,5l-14,14"), "close") {}),
    )
}

/** Differential equations, transforms, and the response of a system. */
fun signalsPad(hertz: Boolean): List<Pair<Float, List<Key>>> {
    fun calc(code: String, name: String, scale: Float, act: CalcModel.() -> Unit) = Key(Legend.Math(code, scale = scale), name, Ink.Calculus, filled = true, act = act)
    fun shape(code: String, name: String, scale: Float, act: CalcModel.() -> Unit) = Key(Legend.Math(code, scale = scale), name, Ink.Vector, filled = true, act = act)
    val time = if (hertz) "f" else "ω"
    return listOf(
        1f to listOf(
            Key(Legend.Math("y′", scale = 1.5f), "first derivative of the unknown", Ink.Second, filled = true) { prime(1) },
            Key(Legend.Math("y′′", scale = 1.5f), "second derivative of the unknown", Ink.Second, filled = true) { prime(2) },
            shape("\\q2{y′=…}{y(0)=}", "differential equation with its starting value", .95f) { starts(1) },
            shape("\\q3{y′′=…}{y(0)=}{y′(0)=}", "differential equation of second order with its starting values", .72f) { starts(2) },
        ),
        1f to listOf(
            calc("laplace", "Laplace transform", 1.6f, call("laplace")), calc("ilaplace", "inverse Laplace transform", 1.6f, call("ilaplace")),
            calc("fourier", "Fourier transform", 1.6f, call("fourier")), calc("ifourier", "inverse Fourier transform", 1.6f, call("ifourier")),
        ),
        1f to listOf(
            calc("step(t)", "unit step", 1.3f, call("step")), calc("delta(t)", "impulse", 1.3f, call("delta")),
            calc("\\F{t}{0}{T}{N}{}", "Fourier series of a periodic signal", 1.3f) { box(BoxKind.HARMONICS, 0 to "t", 1 to "−π", 2 to "π", 3 to "5") },
            Key(Legend.Math("X($time)", scale = 1.2f), if (hertz) "Fourier in hertz; tap for radians per second" else "Fourier in radians per second; tap for hertz", Ink.Second, keepsShift = true) { toggleHertz() },
        ),
        1f to listOf(
            Key(word("bode"), "Bode diagram", Ink.Calculus, filled = true, act = call("bode")), Key(word("nyquist"), "Nyquist diagram", Ink.Calculus, filled = true, act = call("nyquist")),
            shape("\\Z{…}{…}{…}", "transfer function from zeros, poles and gain", .8f) { box(BoxKind.FACTORS, 2 to "1") },
            Key(word("poles"), "poles and zeros", Ink.Calculus, filled = true, act = call("poles")),
        ),
        0.8f to listOf(Key(Legend.Mark("M5,5l14,14 M19,5l-14,14"), "close") {}),
    )
}

/** What can take the place of the symbolic keys for a moment. */
enum class Panel { NONE, FUNCTIONS, ANALYSIS, SIGNALS, LETTERS, NABLA, SIZE, EQUATIONS }

/** Every letter; the complex ones are green. Holding one switches it. */
fun letterPad(page: Int, complex: Set<String>, onClose: () -> Unit): List<Pair<Float, List<Key>>> {
    fun tab(i: Int, text: String, name: String) = Key(word(text), name, TeColors.White, filled = page == i) { openAlphabet(i) }
    fun letter(t: String): Key {
        val on = t in complex
        return Key(word(t), if (on) "$t, complex" else t, if (on) Ink.Value else Ink.Second, filled = true,
            second = Second(word(if (on) "ℂ" else "ℝ"), if (on) "make $t real" else "make $t complex") { toggleComplex(t) }) { type(t); onClose() }
    }
    val rows = when (page) {
        0 -> Letters.latin.sorted().chunked(7)
        1 -> Letters.capitals.sorted().chunked(6)
        else -> (Letters.greek.sorted() + Letters.greekCapitals).chunked(6)
    }
    return listOf(.7f to listOf(tab(0, "a–z", "small letters"), tab(1, "A–Z", "capital letters"), tab(2, "α–ω", "greek letters"), Key(Legend.Mark("M5,5l14,14 M19,5l-14,14"), "close") { onClose() })) +
        rows.map { r -> 1f to r.map(::letter) }
}

/** The programmer's keys; digits the base doesn't have are switched off. */
fun codePad(base: Base): List<Pair<Float, List<Key>>> {
    fun digit(t: String): Key { val on = base.has(t); return Key(Legend.Word(t, dots = t[0].isDigit()), t, if (on) TeColors.White else TeColors.Line, size = if (t[0].isDigit()) 28f else 21f) { if (on) code.type(t) } }
    fun bitwise(t: String, name: String, shown: String = t) = Key(word(shown), name, Ink.Calculus, filled = true) { code.type(t) }
    fun shift(t: String, name: String) = Key(word(t), name, Ink.Shape, filled = true) { code.type(t) }
    fun op(t: String, name: String) = Key(word(t), name, Ink.Operator, filled = true, size = 23f) { code.type(t) }
    return listOf(
        .8f to listOf(bitwise("AND", "and"), bitwise("OR", "or"), bitwise("XOR", "exclusive or"), bitwise("NOT", "not"), bitwise("NAND", "not and"), bitwise("NOR", "not or")),
        .8f to listOf(shift("<<", "shift left"), shift(">>", "shift right, keeping the sign"), shift(">>>", "shift right with zeros"), shift("ROL", "rotate left"), shift("ROR", "rotate right"), Key(word("BSWAP"), "swap the bytes", Ink.Shape, filled = true, size = 11f) { code.type("BSWAP") }),
        1f to listOf(digit("A"), digit("7"), digit("8"), digit("9"), Key(Legend.Mark(Marks.DELETE), "delete", repeats = true, big = true) { code.backspace() }, Key(word("AC"), "clear", Ink.Clear, filled = true, size = 17f, second = Second(Legend.Mark(Marks.TAPE), "clear tape") { code.clearTape() }) { code.clear() }),
        1f to listOf(digit("B"), digit("4"), digit("5"), digit("6"), op("×", "times"), op("÷", "divide")),
        1f to listOf(digit("C"), digit("1"), digit("2"), digit("3"), op("+", "plus"), op("−", "minus")),
        1f to listOf(digit("D"), digit("0"), Key(word("("), "open parenthesis") { code.type("(") }, Key(word(")"), "close parenthesis") { code.type(")") }, Key(word("mod"), "remainder", Ink.Operator, filled = true) { code.type("mod") }, Key(word("ANS"), "last answer", Ink.Value, filled = true) { code.type("ANS") }),
        1f to listOf(digit("E"), digit("F"), Key(Legend.Mark(Marks.LEFT), "cursor left", repeats = true) { code.left() }, Key(Legend.Mark(Marks.RIGHT), "cursor right", repeats = true) { code.right() }, Key(word("="), "equals", TeColors.White, filled = true, size = 23f, weight = 2f) { code.equals() }),
    )
}

/** Numbers for the floating-point page, and what isn't one. */
fun floatPad(): List<Pair<Float, List<Key>>> {
    fun digit(t: String) = Key(Legend.Word(t, dots = true), t, big = true) { code.typeFloat(t) }
    fun special(t: String, name: String) = Key(word(t), name, Ink.Value, filled = true) { code.typeFloat(t) }
    return listOf(
        1f to listOf(digit("7"), digit("8"), digit("9"), Key(Legend.Mark(Marks.DELETE), "delete", repeats = true, big = true) { code.typeFloat("DEL") }, Key(word("AC"), "clear", Ink.Clear, filled = true, big = true) { code.typeFloat("AC") }),
        1f to listOf(digit("4"), digit("5"), digit("6"), Key(word("±"), "change sign", Ink.Operator, filled = true, big = true) { code.typeFloat("±") }, Key(word("EE"), "times ten to the", big = true) { code.typeFloat("E") }),
        1f to listOf(digit("1"), digit("2"), digit("3"), special("∞", "infinity"), special("NaN", "not a number")),
        1f to listOf(digit("0"), Key(word("."), "point", big = true) { code.typeFloat(".") }, Key(word("BITS TO INTEGERS"), "use the bits as an integer", Ink.Operator, filled = true, weight = 3f) { code.asInteger() }),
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
        val size = key.size ?: when {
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
internal fun LegendView(l: Legend, color: Color, size: Float, math: MathLayout) {
    when (l) {
        is Legend.Word -> Text(
            // Taller than its key it spills out equally above and below, not all below.
            l.text, Modifier.wrapContentHeight(unbounded = true), color = color, maxLines = 1, softWrap = false,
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
fun MarkView(path: String, color: Color, size: Float, modifier: Modifier = Modifier) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.requiredSize(size.dp, size.dp)) {
        val k = this.size.width / 24f
        val scaled = Path().apply { addPath(p); transform(Matrix().apply { scale(k, k) }) }
        drawPath(scaled, color, style = Stroke(maxOf(1.dp.toPx(), 2.2f * k), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
