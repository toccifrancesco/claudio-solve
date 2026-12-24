package dev.claudio.solve.ui

import androidx.compose.ui.graphics.Color
import dev.claudio.design.TeColors
import dev.claudio.solve.edit.Tokens

/** One color per family of symbols, the same on the keys and on the display. */
object Ink {
    val Operator = TeColors.Signal
    val Trig = Color(0xFF2E6BFF)
    val Log = Color(0xFF00B4FF)
    val Shape = Color(0xFFFF2BD6)
    val Value = Color(0xFF00D26A)
    val Second = Color(0xFFFFD400)
    val Clear = TeColors.Alert
    val Calculus = Color(0xFF8A5CFF)
    val Vector = Color(0xFF00D2C8)

    /** Trig blue as thin text on black needs a little more light. */
    private val TrigText = Color(0xFF5C8CFF)

    /** Parentheses and fraction bars take the next color at every level down. */
    private val levels = listOf(Second, Shape, Log, Value, Operator, TrigText)
    fun level(depth: Int) = levels[depth % levels.size]

    private val values = setOf("π", "e", "i", Tokens.ANS)
    private val logs = setOf("ln", "log")
    private val fields = (Tokens.nablas + listOf("det", "tr", "rank", "eig", Tokens.TRANSPOSE)).toSet()
    fun of(token: String): Color = when (token) {
        in Tokens.binary, "!", "%" -> Operator
        "<<", ">>", ">>>", "ROL", "ROR", "BSWAP" -> Shape
        in Tokens.bitwise -> Calculus
        in values -> Value
        in logs -> Log
        in fields -> Vector
        "poles", "bode", "nyquist", "step", "delta", "delta1", "delta2", in Tokens.transforms, in Tokens.sides -> Calculus
        in Tokens.variables -> Second
        in Tokens.functions -> TrigText
        else -> TeColors.White
    }
}
