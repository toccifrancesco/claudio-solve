package dev.claudio.solve.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.claudio.solve.data.Saved
import dev.claudio.solve.data.Store
import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Editor
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Result
import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Unfinished
import dev.claudio.solve.tools.Formulas
import dev.claudio.solve.tools.Notation
import dev.claudio.solve.tools.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Mode { BASIC, SCI, SYM, TOOLS }

/** The converter: [typed] is in the unit number [source] of its kind. */
class UnitState(val quantity: Int = 0, val source: Int = 0, val typed: String = "1", val notation: Notation = Notation.AUTO, val fresh: Boolean = true)

/** A line of the tape: what was asked, and what came out. */
class Entry(val id: Long, val asked: Row, val exact: Row?, val decimal: String, val rounded: Boolean, val value: Row, val note: String?)

sealed interface Answer {
    data object None : Answer
    class Ok(val result: Result) : Answer
    class Bad(val message: String) : Answer
}

class CalcModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private var nextId = 0L
    private var ans: Expr = Num.ZERO
    private var work: Job? = null

    val editor: Editor
    val tape = mutableStateListOf<Entry>()

    /** Bumped at every change to the (plain, mutable) editor. */
    var version by mutableIntStateOf(0)
        private set
    var mode by mutableStateOf(Mode.BASIC)
        private set
    var degrees by mutableStateOf(false)
        private set
    /** Show roots and fractions as the main result, or the decimals. */
    var exactFirst by mutableStateOf(true)
        private set
    var answer by mutableStateOf<Answer>(Answer.None)
        private set
    /** How the imaginary unit is printed: engineers write j. */
    var imaginary by mutableStateOf("j")
        private set
    /** The unknown chosen among several letters; null for the first one. */
    private var solveFor: String? = null
    var showSteps by mutableStateOf(false)
    var tool by mutableStateOf(Tool.FORMULAS)
        private set
    var chapter by mutableIntStateOf(0)
        private set
    var units by mutableStateOf(UnitState())
        private set
    /** Where to go back to with something picked from the tools. */
    private var calculator = Mode.SCI
    /** "=" was pressed: the result is final and the next key starts over. */
    var done by mutableStateOf(false)
        private set

    init {
        val s = store.load()
        editor = Editor(readRow(s.typed))
        mode = Mode.entries.firstOrNull { it.name == s.mode } ?: Mode.BASIC
        imaginary = s.imaginary
        fun index(key: String, size: Int) = s.tools[key]?.toIntOrNull()?.takeIf { it in 0 until size } ?: 0
        tool = Tool.entries[index("tool", Tool.entries.size)]
        chapter = index("chapter", Formulas.chapters.size)
        calculator = Mode.entries[index("calculator", 3)]
        val kind = index("quantity", Units.quantities.size)
        units = UnitState(kind, index("source", Units.quantities[kind].units.size), s.tools["typed"] ?: "1", Notation.entries[index("notation", Notation.entries.size)])
        degrees = s.degrees
        exactFirst = s.exactFirst
        ans = readValue(s.ans)
        s.tape.forEach { t ->
            tape += Entry(nextId++, readRow(t.asked), t.exact?.let(::readRow), t.decimal, t.rounded, readRow(t.value), t.note)
        }
        preview()
    }

    private fun readRow(s: String) = runCatching { Tokens.read(s) }.getOrElse { Row() }
    private fun readValue(s: String) = runCatching { Parser(readRow(s), Env()).parse() }.getOrElse { Num.ZERO }

    fun save() = store.save(
        Saved(
            // A finished line lives on the tape; reopened for editing, its ANS would mean something else.
            if (done) "" else editor.root.toString(), mode.name, imaginary, degrees, exactFirst, Show.row(ans).toString(),
            tape.map { Saved.Line(it.asked.toString(), it.exact?.toString(), it.decimal, it.rounded, it.value.toString(), it.note) },
            mapOf(
                "tool" to "${tool.ordinal}", "chapter" to "$chapter", "calculator" to "${calculator.ordinal}", "quantity" to "${units.quantity}",
                "source" to "${units.source}", "typed" to units.typed, "notation" to "${units.notation.ordinal}",
            ),
        ),
    )

    private fun change(f: Editor.() -> Unit) {
        editor.f()
        done = false
        solveFor = null
        version++
        preview()
    }

    /** After "=", operators carry on from the result and everything else starts a new line. */
    private fun startOver(continues: Boolean) {
        if (!done) return
        editor.set(Row())
        if (continues) editor.type(Tokens.ANS)
    }

    fun type(vararg tokens: String) {
        val carriesOn = tokens[0] in Tokens.binary || tokens[0] == "!" || tokens[0] == "%"
        startOver(carriesOn)
        // After AC too, "× 2" means the last result times two. A minus may just be a sign.
        if (carriesOn && tokens[0] != "−" && editor.isEmpty && tape.isNotEmpty()) editor.type(Tokens.ANS)
        change { type(*tokens) }
    }

    fun box(kind: BoxKind, vararg filled: Pair<Int, String>) {
        startOver(kind == BoxKind.SUP)
        change { box(kind, *filled) }
    }

    /** log with a base needs its parenthesis too; the cursor waits in the base. */
    fun logBase(base: String? = null) {
        startOver(false)
        change {
            if (base != null) { box(BoxKind.LOG, 0 to base); type("(") }
            else {
                box(BoxKind.LOG)
                val slot = row
                right()
                type("(")
                place(slot, 0)
            }
        }
    }

    /** e^, 10^, 2^: the base and an open exponent. */
    fun powerOf(base: String) {
        startOver(false)
        change { base.forEach { type("$it") }; box(BoxKind.SUP) }
    }

    /** A matrix, a vector or a system of equations, with the cursor in its first box. */
    fun grid(box: Box) { startOver(false); change { add(box) } }

    fun solveFor(name: String) {
        solveFor = name
        val wasDone = done
        preview()
        // Asking for another letter after "=" is a new answer to the same question.
        if (wasDone) { done = false; equals() }
    }

    fun fraction() { startOver(true); change { fraction() } }
    fun inverse() { startOver(true); change { box(BoxKind.SUP, 0 to "−1") } }

    fun backspace() = change { backspace() }
    fun clear() = change { set(Row()) }
    fun clearTape() = tape.clear()
    fun left() = move { left() }
    fun right() = move { right() }
    fun up() = move { up() }
    fun down() = move { down() }
    fun place(row: Row, at: Int) = move { place(row, at) }

    /** Moving the cursor turns a finished line back into one being edited. */
    private fun move(f: Editor.() -> Unit) {
        editor.f()
        done = false
        version++
    }

    fun recall(e: Entry) = change { set(e.asked.copy()) }

    fun insertValue(e: Entry) {
        startOver(false)
        change {
            val simple = e.value.items.size == 1 || e.value.items.all { it is Glyph && (it.t[0].isDigit() || it.t == ".") }
            if (simple) insert(e.value) else { type("("); insert(e.value); type(")") }
        }
    }

    fun show(m: Mode) { mode = m; if (m != Mode.TOOLS) calculator = m; if (!done) preview(); save() }
    fun toggleImaginary() { imaginary = if (imaginary == "j") "i" else "j"; save() }
    fun toggleDegrees() { degrees = !degrees; if (!done) preview(); save() }
    fun toggleExact() { exactFirst = !exactFirst; save() }

    // ---- tools ----

    fun open(t: Tool) { tool = t; save() }
    fun openChapter(i: Int) { chapter = i; save() }
    private fun units(quantity: Int = units.quantity, source: Int = units.source, typed: String = units.typed, notation: Notation = units.notation, fresh: Boolean = true) {
        units = UnitState(quantity, source, typed, notation, fresh)
    }
    fun openUnits(quantity: Int) { if (quantity != units.quantity) units(quantity, 0); save() }
    /** The same number, now in another unit; the next digit starts a new one. */
    fun typeIn(source: Int) { units(source = source); save() }
    fun nextNotation() { units(notation = Notation.entries[(units.notation.ordinal + 1) % Notation.entries.size], fresh = units.fresh); save() }

    fun typeUnit(key: String) {
        val t = units.typed
        val next = when (key) {
            "AC" -> ""
            "DEL" -> t.dropLast(1)
            // The sign belongs to the power once there is one.
            "±" -> { val at = t.indexOf('E') + 1; if (t.getOrNull(at) == '−') t.removeRange(at, at + 1) else t.substring(0, at) + "−" + t.substring(at) }
            "E" -> if ('E' in t || t.none { it.isDigit() }) t else t + "E"
            "." -> if (units.fresh) "0." else if ('.' in t || 'E' in t) t else if (t.lastOrNull()?.isDigit() == true) "$t." else t + "0."
            else -> if (units.fresh || t == "0") key else t + key
        }
        if (next.length <= 18) units(typed = next, fresh = false)
    }

    /** A value picked from the tools goes where the cursor is, on the calculator last used. */
    fun use(value: String) {
        show(calculator)
        startOver(false)
        change {
            val before = (row.items.getOrNull(at - 1) as? Glyph)?.t
            if (before != null && (before[0].isDigit() || before == ".")) type("×")
            insert(Tokens.read(value))
        }
        save()
    }

    private fun preview() {
        work?.cancel()
        if (editor.isEmpty) { answer = Answer.None; return }
        val row = editor.root.copy()
        work = viewModelScope.launch {
            answer = when (val a = compute(row, 700)) {
                // Errors wait for "=": while typing, half of everything is an error.
                is Answer.Bad -> Answer.None
                else -> a
            }
        }
    }

    private suspend fun compute(row: Row, ms: Long): Answer {
        // Derivatives of sin and cos only make sense in radians.
        val env = Env(degrees && mode != Mode.SYM, ans)
        val x = solveFor
        return withContext(Dispatchers.Default) {
            try {
                Answer.Ok(Budget.within(ms) { Solver.run(row, env, x) })
            } catch (e: Unfinished) {
                Answer.Bad(e.message!!)
            } catch (e: MathError) {
                Answer.Bad(e.message!!)
            } catch (e: RuntimeException) {
                // A corner the engine didn't foresee must never take the app down.
                android.util.Log.w("Solve", "Unexpected for $row", e)
                Answer.Bad("CAN'T WORK THIS OUT")
            }
        }
    }

    fun equals() {
        if (editor.isEmpty || done) return
        work?.cancel()
        // What the ghosts promised: the display and the tape keep the line with its parentheses closed.
        editor.closeParentheses()
        version++
        val row = editor.root.copy()
        work = viewModelScope.launch {
            val a = compute(row, 6000)
            answer = a
            if (a is Answer.Ok) {
                val r = a.result
                val found = r.lines.isNotEmpty() || r.note == null
                if (found) ans = r.value
                done = true
                // The current line is on the display; the tape shows it once the next one starts.
                val shown = if (r.lines.isEmpty()) r.exact else Tokens.read(r.lines.joinToString(",  ") { it.exact.toString() })
                tape += Entry(nextId++, row, shown, r.decimal, r.rounded, Show.row(r.value), r.note)
                while (tape.size > MAX_TAPE) tape.removeAt(0)
                save()
            }
        }
    }

    private companion object { const val MAX_TAPE = 200 }
}
