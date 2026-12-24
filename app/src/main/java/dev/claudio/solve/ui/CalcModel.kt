package dev.claudio.solve.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.claudio.solve.cas.Coords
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
import dev.claudio.solve.graph.Scene2
import dev.claudio.solve.graph.Flat
import dev.claudio.solve.graph.Plot
import dev.claudio.solve.graph.Plots
import dev.claudio.solve.graph.Relief
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Unfinished
import dev.claudio.solve.tools.Formulas
import dev.claudio.solve.tools.Help
import dev.claudio.solve.tools.Notation
import dev.claudio.solve.tools.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** In the order they were added, which is how they are saved. */
enum class Mode { BASIC, SCI, SYM, TOOLS, CODE }

/** The converter: [typed] is in the unit number [source] of its kind. */
class UnitState(val quantity: Int = 0, val source: Int = 0, val typed: String = "1", val notation: Notation = Notation.AUTO, val fresh: Boolean = true)

/** A line of the tape: what was asked, and what came out; [complex] are the letters that were complex then. */
class Entry(val id: Long, val asked: Row, val exact: Row?, val decimal: String, val rounded: Boolean, val value: Row, val note: String?, val complex: Set<String> = emptySet())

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
    /** The unknowns chosen among several letters; empty for the usual ones. */
    private var solveFor: List<String> = emptyList()
    var showSteps by mutableStateOf(false)
    /** What is on the display as a graph, when it can be drawn. */
    var graph by mutableStateOf<Plot?>(null)
        private set
    var showGraph by mutableStateOf(false)
    /** The letters of the graph's line, and whether it can be drawn both as curves and as a surface. */
    var graphLetters by mutableStateOf(emptyList<String>())
        private set
    var canBeBoth by mutableStateOf(false)
        private set
    /** Values given by hand to the letters of a graph; 1 until touched. */
    val sliders = mutableStateMapOf<String, Double>()
    /** Lines whose curves stay for the next graphs, each with how many of them are showing. */
    private val kept = mutableStateListOf<Pair<Row, Int>>()
    private var graphRow = Row()
    private var graphAcross: String? = null
    private var graphSpace: Boolean? = null
    /** Letters declared complex; all the others are real. */
    var complex by mutableStateOf(emptySet<String>())
        private set
    /** Fourier along the frequency f in hertz instead of ω in rad/s. */
    var hertz by mutableStateOf(false)
        private set
    /** The coordinates ∇ was last typed in. */
    var coords by mutableStateOf(Coords.CARTESIAN)
        private set
    /** Which letters the panel shows: small, capital or Greek. */
    var alphabet by mutableIntStateOf(0)
        private set
    var tool by mutableStateOf(Tool.FORMULAS)
        private set
    var chapter by mutableIntStateOf(0)
        private set
    var units by mutableStateOf(UnitState())
        private set
    /** Integers, bits and characters. */
    val code: CodeModel
    /** Where to go back to with something picked from the tools. */
    private var calculator = Mode.SCI
    val hints: Hints
    /** Which page of the help is open. */
    var topic by mutableIntStateOf(0)
        private set
    /** While an example of the help is on the display: puts back what was there before. */
    var leaveExample by mutableStateOf<(() -> Unit)?>(null)
        private set
    private var pressed = 0
    /** "=" was pressed: the result is final and the next key starts over. */
    var done by mutableStateOf(false)
        private set

    init {
        val s = store.load()
        editor = Editor(readRow(s.typed))
        code = CodeModel(s.tools, ::save)
        hints = Hints(s.tools["hints"].orEmpty().split(" ").filter { it.isNotEmpty() }.toSet())
        mode = Mode.entries.firstOrNull { it.name == s.mode } ?: Mode.BASIC
        imaginary = s.imaginary
        fun index(key: String, size: Int) = s.tools[key]?.toIntOrNull()?.takeIf { it in 0 until size } ?: 0
        tool = Tool.entries[index("tool", Tool.entries.size)]
        chapter = index("chapter", Formulas.chapters.size)
        topic = index("topic", Help.topics.size)
        calculator = Mode.entries[index("calculator", 3)]
        val kind = index("quantity", Units.quantities.size)
        units = UnitState(kind, index("source", Units.quantities[kind].units.size), s.tools["typed"] ?: "1", Notation.entries[index("notation", Notation.entries.size)])
        complex = s.tools["complex"].orEmpty().map { "$it" }.toSet()
        coords = Coords.entries[index("coords", Coords.entries.size)]
        alphabet = index("alphabet", 3)
        hertz = s.tools["hertz"] == "1"
        degrees = s.degrees
        exactFirst = s.exactFirst
        ans = readValue(s.ans)
        s.tape.forEach { t ->
            tape += Entry(nextId++, readRow(t.asked), t.exact?.let(::readRow), t.decimal, t.rounded, readRow(t.value), t.note, t.complex.map { "$it" }.toSet())
        }
        preview()
        look()
    }

    private fun readRow(s: String) = runCatching { Tokens.read(s) }.getOrElse { Row() }
    private fun readValue(s: String) = runCatching { Letters.complex(complex) { Parser(readRow(s), Env()).parse() } }.getOrElse { Num.ZERO }

    fun save() = store.save(
        Saved(
            // A finished line lives on the tape; reopened for editing, its ANS would mean something else.
            if (done) "" else editor.root.toString(), mode.name, imaginary, degrees, exactFirst, Show.row(ans).toString(),
            tape.map { Saved.Line(it.asked.toString(), it.exact?.toString(), it.decimal, it.rounded, it.value.toString(), it.note, it.complex.joinToString("")) },
            mapOf(
                "tool" to "${tool.ordinal}", "topic" to "$topic", "hints" to hints.names, "chapter" to "$chapter", "calculator" to "${calculator.ordinal}", "quantity" to "${units.quantity}",
                "source" to "${units.source}", "typed" to units.typed, "notation" to "${units.notation.ordinal}",
                "complex" to complex.joinToString(""), "coords" to "${coords.ordinal}", "alphabet" to "$alphabet", "hertz" to if (hertz) "1" else "0",
            ) + code.saved(),
        ),
    )

    private fun change(f: Editor.() -> Unit) {
        editor.f()
        done = false
        solveFor = emptyList()
        version++
        preview()
    }

    /** After "=", operators carry on from the result and everything else starts a new line. */
    private fun startOver(continues: Boolean) {
        if (!done) return
        leaveExample = null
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
    /** y′: after a letter only the mark is missing. */
    fun prime(count: Int) {
        startOver(false)
        change {
            val before = (row.items.getOrNull(at - 1) as? Glyph)?.t
            if (before != Tokens.PRIME && before !in Tokens.variables) type("y")
            repeat(count) { type(Tokens.PRIME) }
        }
    }

    /** A differential equation with room for what is known at the start. */
    fun starts(count: Int) = grid(Box(BoxKind.SYSTEM, listOf(Row()) + (0 until count).map { k -> Tokens.read("y${Tokens.PRIME.repeat(k)}(0)=") }))

    fun powerOf(base: String) {
        startOver(false)
        change { base.forEach { type("$it") }; box(BoxKind.SUP) }
    }

    /** A matrix, a vector or a system of equations, with the cursor in its first box. */
    fun grid(box: Box) { startOver(false); change { add(box) } }

    fun solveFor(name: String) {
        val now = (answer as? Answer.Ok)?.result?.variables.orEmpty()
        if (name in now) return
        // In a system the letter takes the place of the unknown chosen longest ago.
        solveFor = (solveFor.ifEmpty { now }).drop(1) + name
        val wasDone = done
        preview()
        // Asking for another letter after "=" is a new answer to the same question.
        if (wasDone) { done = false; equals() }
    }

    fun fraction() { startOver(true); change { fraction() } }
    fun inverse() { startOver(true); change { box(BoxKind.SUP, 0 to "−1") } }

    fun backspace() = change { backspace() }
    fun clear() { leaveExample = null; change { set(Row()) } }
    fun clearTape() { tape.clear(); hints.did(Hint.CLEAR) }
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

    /** The question again, with its letters real or complex as they were. */
    fun recall(e: Entry) {
        hints.did(Hint.TAPE)
        leaveExample = null
        declare(complex - Tokens.letters(e.asked) + e.complex)
        change { set(e.asked.copy()) }
    }

    fun toggleComplex(letter: String) {
        declare(if (letter in complex) complex - letter else complex + letter)
        done = false
        preview()
        save()
    }

    private fun declare(letters: Set<String>) {
        if (letters == complex) return
        complex = letters
        // What ANS can be simplified to depends on it.
        ans = readValue(Show.row(ans).toString())
    }

    fun open(c: Coords) { coords = c; save() }
    fun openAlphabet(i: Int) { alphabet = i; save() }

    fun insertValue(e: Entry) {
        // "+∞" or an interval can't be calculated with.
        if (e.value.isEmpty) return
        hints.did(Hint.TAPE)
        startOver(false)
        change {
            val simple = e.value.items.size == 1 || e.value.items.all { it is Glyph && (it.t[0].isDigit() || it.t == ".") }
            if (simple) insert(e.value) else { type("("); insert(e.value); type(")") }
        }
    }

    fun show(m: Mode) { leaveExample = null; mode = m; if (m != Mode.TOOLS && m != Mode.CODE) calculator = m; if (!done) preview(); look(); save() }
    fun toggleImaginary() { hints.did(Hint.UNIT); imaginary = if (imaginary == "j") "i" else "j"; save() }
    fun toggleHertz() { hertz = !hertz; if (!done) preview(); save() }
    fun toggleDegrees() { degrees = !degrees; if (!done) preview(); save() }
    fun toggleExact() { exactFirst = !exactFirst; save() }

    // ---- help ----

    /** A key was pressed, [second] for what is in its corner. */
    fun pressed(second: Boolean) { pressed++; if (second) hints.did(Hint.HOLD); look(true) }

    /** Which hints would be of use now. */
    fun look(key: Boolean = false) {
        if (showGraph) return hints.look(listOf(Hint.GRAPH), key)
        val typing = mode != Mode.TOOLS && mode != Mode.CODE
        val inside = editor.row.owner?.kind
        hints.look(listOfNotNull(
            Hint.WELCOME.takeIf { typing && tape.isEmpty() && leaveExample == null },
            Hint.BOX.takeIf { typing && !done && inside != null && inside != BoxKind.MATRIX && inside != BoxKind.SYSTEM },
            Hint.LETTER.takeIf { typing && !done && Tokens.holds(editor.root, setOf(BoxKind.INTEGRAL, BoxKind.AREA, BoxKind.DERIVATIVE, BoxKind.SLOPE)) },
            Hint.BASES.takeIf { mode == Mode.CODE && code.page == CodePage.INTEGER },
            Hint.HOLD.takeIf { (mode == Mode.SCI || mode == Mode.SYM) && pressed > 7 },
            Hint.TAPE.takeIf { typing && tape.size > 1 },
            Hint.UNIT.takeIf { mode != Mode.BASIC && typing && done && imaginary == "j" && (answer as? Answer.Ok)?.result?.let { r -> 'i' in r.decimal || r.exact?.toString()?.contains(LONELY_I) == true } == true },
            Hint.CLEAR.takeIf { typing && tape.size > 7 },
        ), key)
    }

    fun openHelp() { hints.did(Hint.WELCOME); tool = Tool.HELP; show(Mode.TOOLS) }
    fun openTopic(i: Int) { topic = i; save() }

    /** An example takes the display for a while; what was being typed comes back after it. */
    fun tryOut(e: Help.Entry) {
        hints.did(Hint.WELCOME)
        val last = calculator
        when (e.place) {
            Help.Place.NONE -> return
            Help.Place.CODE -> { val back = code.lend { read(e.line) }; show(Mode.CODE); leaveExample = { back(); show(Mode.TOOLS) } }
            Help.Place.FLOAT -> { val back = code.lend { readFloat(e.line) }; show(Mode.CODE); leaveExample = { back(); show(Mode.TOOLS) } }
            Help.Place.TEXT -> { val back = code.lend { readText(e.line) }; show(Mode.CODE); leaveExample = { back(); show(Mode.TOOLS) } }
            else -> {
                val before = if (done) Row() else editor.root.copy()
                change { set(Tokens.read(e.line)) }
                show(Mode.valueOf(e.place.name))
                leaveExample = { change { set(before) }; show(Mode.TOOLS); calculator = last; save() }
            }
        }
    }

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
        val next = typeNumber(units.typed, key, units.fresh)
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

    // ---- graphs ----

    /** How many of the graph's last curves come from before. */
    val keptCurves get() = kept.sumOf { it.second }
    val isKept get() = kept.any { it.first.toString() == graphRow.toString() }

    fun keep() {
        val i = kept.indexOfFirst { it.first.toString() == graphRow.toString() }
        if (i >= 0) kept.removeAt(i) else { kept += graphRow to 0; while (kept.size > MAX_KEPT) kept.removeAt(0) }
    }

    /** Lets go of the line the [curve]-th kept curve comes from. */
    fun drop(curve: Int) {
        var left = curve
        val i = kept.indexOfFirst { (_, n) -> (left < n).also { left -= n } }
        if (i >= 0) kept.removeAt(i)
        redraw(graphAcross, graphSpace)
    }

    fun openGraph() { showGraph = true; look(); redraw(null, null) }

    /** The same line along another letter, or as a surface. */
    fun redraw(across: String? = null, space: Boolean? = null) {
        graphAcross = across; graphSpace = space
        val row = graphRow
        val before = kept.toList()
        viewModelScope.launch {
            val (plot, counts, both) = withContext(Dispatchers.Default) {
                val first = draw(row, across, space)
                val more = before.map { (r, _) -> if (first !is Flat || r.toString() == row.toString()) null else draw(r, first.across, false) as? Flat ?: draw(r, null, false) as? Flat }
                val used = more.map { m -> m?.takeIf { first is Flat && it.across == first.across && (it.up == first.up || !it.levels) } }
                Triple(if (first is Flat) Plots.together(first, used.filterNotNull()) else first, used.map { it?.curves?.size ?: 0 }, draw(row, null, true) is Relief && draw(row, null, false) is Flat)
            }
            if (row !== graphRow) return@launch
            plot?.let { graph = it }
            (plot as? Flat)?.let { p -> apart(p)?.let { sliders.putAll(it) } }
            canBeBoth = both
            before.forEachIndexed { i, (r, _) -> kept.indexOfFirst { it.first === r }.let { if (it >= 0) kept[it] = r to counts[i] } }
        }
    }

    /** With every letter at 1, 1/(a−b) is nowhere: then they start from 1, 2, 3… */
    private fun apart(p: Flat): Map<String, Double>? {
        if (p.letters.size < 2 || p.letters.any { it in sliders }) return null
        fun empty(v: Map<String, Double>) = Scene2(p, v).let { s -> p.curves.indices.all { i -> !p.curves[i].level && (-8..8).all { k -> !s.function(i)(k * .73 + .1).isFinite() } } }
        if (!empty(p.letters.associateWith { 1.0 })) return null
        return p.letters.withIndex().associate { (i, n) -> n to 1.0 + i }.takeIf { !empty(it) }
    }

    private fun draw(row: Row, across: String?, space: Boolean?): Plot? = try {
        Budget.within(700) { Plots.read(row, Env(false, ans, complex = complex).also { it.hertz = hertz }, across, space) }
    } catch (_: MathError) { null } catch (e: RuntimeException) {
        android.util.Log.w("Solve", "No graph for $row", e)
        null
    }

    private suspend fun sketch(row: Row) {
        val found = if (mode != Mode.SYM) null else withContext(Dispatchers.Default) { draw(row, null, null) }
        graphRow = row
        graphLetters = if (found == null) emptyList() else Tokens.letters(row).toList()
        graph = found
    }

    private fun preview() {
        work?.cancel()
        if (editor.isEmpty) { answer = Answer.None; graph = null; return }
        val row = editor.root.copy()
        work = viewModelScope.launch {
            answer = when (val a = compute(row, 700)) {
                // Errors wait for "=": while typing, half of everything is an error.
                is Answer.Bad -> Answer.None
                else -> a
            }
            sketch(row)
        }
    }

    private suspend fun compute(row: Row, ms: Long): Answer {
        // Derivatives of sin and cos only make sense in radians.
        val env = Env(degrees && mode != Mode.SYM, ans, complex = complex).also { it.hertz = hertz }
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
                if (found && r.usable) ans = r.value
                done = true
                // The current line is on the display; the tape shows it once the next one starts.
                val shown = if (r.lines.isEmpty()) r.exact else Tokens.read(r.lines.joinToString(",  ") { it.exact.toString() })
                tape += Entry(nextId++, row, shown, r.decimal, r.rounded, if (r.usable) Show.row(r.value) else Row(), r.note, Tokens.letters(row).filter { it in complex }.toSet())
                while (tape.size > MAX_TAPE) tape.removeAt(0)
                save()
            }
            sketch(row)
            look()
        }
    }

    private companion object { const val MAX_TAPE = 200; const val MAX_KEPT = 5; val LONELY_I = Regex("(?<![a-zA-Z\\\\])i(?![a-zA-Z{])") }
}
