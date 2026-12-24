package dev.claudio.solve.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.claudio.solve.code.Base
import dev.claudio.solve.code.Format
import dev.claudio.solve.code.Outcome
import dev.claudio.solve.code.Word
import dev.claudio.solve.code.Words
import dev.claudio.solve.edit.Editor
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Row
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Unfinished
import java.math.BigInteger

enum class CodePage(val title: String, val color: Color) {
    INTEGER("integers", Ink.Operator), FLOAT("floats", Ink.Log), TEXT("characters", Ink.Value)
}

/** A finished line: how it was typed, in which base and word, and what came out. */
class CodeEntry(val line: List<String>, val base: Base, val word: Word, val value: BigInteger)

/** "HEX 16u DEAD AND FF": a line with its base and its word. */
class CodeLine(val base: Base, val word: Word, val tokens: List<String>) {
    companion object {
        fun read(s: String): CodeLine {
            val parts = s.split(" ")
            val base = Base.valueOf(parts[0])
            return CodeLine(base, Word(parts[1].dropLast(1).toInt(), parts[1].last() == 's'), parts.drop(2).flatMap { t -> if (t.all { base.has("$it") }) t.map { "$it" } else listOf(t) })
        }
    }
}

/** The programmer's side of the calculator: integers of a given size, the bits of a decimal number, characters. */
class CodeModel(saved: Map<String, String>, private val save: () -> kotlin.Unit) {
    var page by mutableStateOf(CodePage.INTEGER)
        private set

    // ---- integers ----

    val editor = Editor(Row())
    var version by mutableIntStateOf(0)
        private set
    var base by mutableStateOf(Base.DEC)
        private set
    var word by mutableStateOf(Word(32, true))
        private set
    /** The bits in place of the keys. */
    var showBits by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set
    var outcome by mutableStateOf<Outcome?>(null)
        private set
    /** What is wrong with the line; while typing only what more typing won't cure. */
    var trouble by mutableStateOf<String?>(null)
        private set
    val tape = mutableStateListOf<CodeEntry>()
    private var ans = BigInteger.ZERO
    /** What ANS meant in the line just finished: seen in another base or size, it is still the same line. */
    private var before = BigInteger.ZERO

    /** What the four bases show: the result, or 0 before there is one. */
    val value: BigInteger get() = outcome?.value ?: BigInteger.ZERO
    private val line get() = editor.root.items.map { (it as Glyph).t }

    // ---- floats ----

    var format by mutableStateOf(Format.SINGLE)
        private set
    /** The number as typed, or as the bits read. */
    var typed by mutableStateOf("0.1")
        private set
    var pattern: BigInteger by mutableStateOf(BigInteger.ZERO)
        private set
    private var fresh = true

    // ---- characters ----

    var text by mutableStateOf("")
        private set

    init {
        fun <T> pick(key: String, all: List<T>, or: T) = saved["code.$key"]?.toIntOrNull()?.let(all::getOrNull) ?: or
        page = pick("page", CodePage.entries, CodePage.INTEGER)
        base = pick("base", Base.entries, Base.DEC)
        word = Word(saved["code.bits"]?.toIntOrNull()?.takeIf { it in sizes } ?: 32, saved["code.signed"] != "0")
        format = pick("format", Format.entries, Format.SINGLE)
        typed = saved["code.typed"] ?: "0.1"
        text = saved["code.text"].orEmpty()
        ans = saved["code.ans"]?.toBigIntegerOrNull() ?: BigInteger.ZERO
        encode()
        runCatching {
            saved["code.tape"].orEmpty().lines().filter { it.isNotEmpty() }.forEach { l ->
                val (b, bits, sign, value, tokens) = l.split("|")
                tape += CodeEntry(tokens.split(" "), Base.valueOf(b), Word(bits.toInt(), sign == "1"), BigInteger(value))
            }
        }
        set(saved["code.line"].orEmpty().split(" ").filter { it.isNotEmpty() })
        work()
    }

    fun saved(): Map<String, String> = mapOf(
        "code.page" to "${page.ordinal}", "code.base" to "${base.ordinal}", "code.bits" to "${word.bits}", "code.signed" to if (word.signed) "1" else "0", "code.format" to "${format.ordinal}",
        "code.typed" to typed, "code.text" to text, "code.ans" to "$ans", "code.line" to if (done) "" else line.joinToString(" "),
        "code.tape" to tape.joinToString("\n") { "${it.base}|${it.word.bits}|${if (it.word.signed) 1 else 0}|${it.value}|${it.line.joinToString(" ")}" },
    )

    // ---- examples ----

    /** Changes what is shown, and returns how to put it back. */
    fun lend(f: CodeModel.() -> kotlin.Unit): () -> kotlin.Unit {
        val was = CodeLine(base, word, if (done) emptyList() else line); val p = page; val b = showBits; val fm = format; val ty = typed; val bits = pattern; val tx = text
        f()
        return { show(was); page = p; showBits = b; format = fm; typed = ty; pattern = bits; text = tx }
    }
    fun read(s: String) { show(CodeLine.read(s)); page = CodePage.INTEGER; showBits = false }
    fun readFloat(s: String) { typed = s; format = Format.SINGLE; fresh = true; encode(); page = CodePage.FLOAT }
    fun readText(s: String) { text = s; page = CodePage.TEXT }
    private fun show(l: CodeLine) { base = l.base; word = l.word; done = false; set(l.tokens); work() }

    fun open(p: CodePage) { page = p; save() }

    private fun set(tokens: List<String>) = editor.set(Row().also { r -> tokens.forEach { r.add(Glyph(it)) } })

    private fun work() {
        version++
        trouble = null
        outcome = if (line.isEmpty()) null else try { Words(line, base, word, if (done) before else ans).run() } catch (e: MathError) {
            if (done || e !is Unfinished && e.message != "SYNTAX") trouble = e.message
            null
        }
        // What goes on from here goes on from what is shown.
        if (done) outcome?.let { ans = it.value }
    }

    private fun startOver(continues: Boolean) {
        if (!done) return
        set(if (continues) listOf(Words.ANS) else emptyList())
        done = false
    }

    fun type(token: String) {
        val carriesOn = token in Words.infix
        startOver(carriesOn)
        if (carriesOn && token != "−" && editor.isEmpty && tape.isNotEmpty()) editor.type(Words.ANS)
        if (base.has(token) && !Words.room(line, editor.at, token, base, word)) { trouble = "${word.name} END HERE"; return }
        editor.type(token)
        work()
    }

    fun backspace() { done = false; editor.backspace(); work() }
    fun clear() { done = false; set(emptyList()); work() }
    fun clearTape() { tape.clear(); clear(); save() }
    fun left() = move { left() }
    fun right() = move { right() }
    fun place(row: Row, at: Int) = move { place(row, at) }
    private fun move(f: Editor.() -> kotlin.Unit) { editor.f(); if (done) { done = false; work() } else version++ }

    fun equals() {
        if (line.isEmpty() || done) return
        done = true
        before = ans
        // Brackets left open close themselves.
        repeat(line.count { it == "(" } - line.count { it == ")" }) { editor.root.add(Glyph(")")) }
        work()
        outcome?.let { o ->
            tape += CodeEntry(line, base, word, o.value)
            while (tape.size > 50) tape.removeAt(0)
        }
        save()
    }

    fun recall(e: CodeEntry) { base = e.base; word = e.word; done = false; set(e.line); work(); save() }
    fun use(e: CodeEntry) { word = e.word; enter(e.value) }

    fun open(b: Base) {
        if (b == base) return
        set(Words.rebase(line, base, b, word))
        base = b
        work(); save()
    }

    fun size(bits: Int) { word = Word(bits, word.signed); work(); save() }
    /** The same bits read the other way: a plain 255 becomes −1. */
    fun toggleSign() {
        val v = outcome?.value; val plain = line.isNotEmpty() && line.withIndex().all { (i, t) -> base.has(t) || i == 0 && t == "−" }
        word = Word(word.bits, !word.signed)
        if (v != null && plain) enter(v) else work()
        save()
    }
    fun toggleBits() { showBits = !showBits }
    fun flip(bit: Int) = enter(word.flip(value, bit))

    /** Puts a value on the line, as if typed. */
    private fun enter(v: BigInteger) {
        done = false
        set(word.write(word.wrap(v), base).map { "$it" })
        work()
    }

    // ---- floats ----

    private fun encode() {
        pattern = when (typed) { "NaN" -> format.nan; "∞" -> format.infinity; "−∞" -> format.minus(format.infinity); else -> (Format.read(typed) ?: java.math.BigDecimal.ZERO).let(format::encode).let { if (typed.startsWith("−") && it.signum() == 0) format.minus(it) else it } }
    }
    fun open(f: Format) { format = f; encode(); save() }
    fun typeFloat(key: String) {
        typed = when (key) {
            "NaN" -> "NaN"
            "∞" -> if (typed == "∞") "−∞" else "∞"
            "±" -> if (typed == "∞") "−∞" else if (typed == "−∞") "∞" else typeNumber(typed, key, false)
            else -> typeNumber(if (typed == "NaN" || "∞" in typed) "" else typed, key, fresh)
        }
        if (typed.length > 40) typed = typed.take(40)
        fresh = false
        encode(); save()
    }
    fun flipFloat(bit: Int) { read(pattern.flipBit(bit)) }
    private fun read(p: BigInteger) { typed = format.shortest(p); pattern = p; fresh = true; save() }

    /** The same bits, seen from the other page. */
    fun asFloat() {
        format = Format.entries.firstOrNull { it.bits == word.bits } ?: return
        read(word.pattern(value)); page = CodePage.FLOAT; save()
    }
    fun asInteger() { word = Word(format.bits, word.signed); enter(word.wrap(pattern)); base.let { if (it == Base.DEC) open(Base.HEX) }; page = CodePage.INTEGER; save() }

    // ---- characters ----

    fun write(t: String) { text = t.take(200); save() }
    fun useCode(point: Int) { if (point.toBigInteger().bitLength() > word.bits - (if (word.signed) 1 else 0)) word = Word(32, word.signed); enter(point.toBigInteger()); page = CodePage.INTEGER; save() }

    companion object { val sizes = listOf(8, 16, 32, 64) }
}

/** One key of a number pad: digits, a point, E, a sign. */
internal fun typeNumber(t: String, key: String, fresh: Boolean): String = when (key) {
    "AC" -> ""
    "DEL" -> t.dropLast(1)
    // The sign belongs to the power once there is one.
    "±" -> { val at = t.indexOf('E') + 1; if (t.getOrNull(at) == '−') t.removeRange(at, at + 1) else t.substring(0, at) + "−" + t.substring(at) }
    "E" -> if ('E' in t || t.none { it.isDigit() }) t else t + "E"
    "." -> if (fresh) "0." else if ('.' in t || 'E' in t) t else if (t.lastOrNull()?.isDigit() == true) "$t." else t + "0."
    else -> if (fresh || t == "0") key else t + key
}
