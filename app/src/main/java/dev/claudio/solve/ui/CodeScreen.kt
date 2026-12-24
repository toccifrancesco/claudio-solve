package dev.claudio.solve.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import dev.claudio.solve.code.Base
import dev.claudio.solve.code.Code
import dev.claudio.solve.code.Format
import dev.claudio.solve.code.Word
import dev.claudio.solve.code.Words
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Tokens
import java.math.BigDecimal
import java.math.BigInteger
import dev.claudio.solve.edit.Row as MathRow

/** For who writes programs: integers and their bits, floating point, characters. */
@Composable
fun CodeScreen(model: CalcModel, math: MathLayout, modifier: Modifier) {
    val code = model.code
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CodePage.entries.forEach { p -> Tab(p.title, p.color, code.page == p, 1f) { code.open(p) } }
        }
        when (code.page) {
            CodePage.INTEGER -> IntegerPage(model, math, Modifier.weight(1f).fillMaxWidth())
            CodePage.FLOAT -> FloatPage(model, math, Modifier.weight(1f).fillMaxWidth())
            CodePage.TEXT -> TextPage(code, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun RowScope.Tab(text: String, color: Color, on: Boolean, weight: Float, onClick: () -> Unit) {
    Box(
        Modifier.weight(weight).fillMaxHeight().background(if (on) color else TeColors.Black, TeShape).border(1.dp, if (on || color != TeColors.White) color else TeColors.Faint, TeShape).quietClickable(onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text.uppercase(), color = if (on) TeColors.Black else if (color == TeColors.White) TeColors.Dim else color, style = TeType.label.copy(fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false) }
}

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(TeColors.Line))

/** In groups from the right, the zeros in front in grey. */
internal fun grouped(digits: String, by: Int, dim: Boolean, all: Boolean = false): AnnotatedString = buildAnnotatedString {
    val sign = if (digits.startsWith("−")) 1 else 0
    val n = digits.length
    val zeros = if (dim) digits.indexOfFirst { it != '0' }.let { if (it < 0) n - 1 else it } else 0
    digits.forEachIndexed { i, c ->
        if (i > sign && (n - i) % by == 0) append(' ')
        if (i < zeros || all) withStyle(SpanStyle(TeColors.Faint)) { append(c) } else append(c)
    }
}

// ---- integers ----

@Composable
private fun IntegerPage(model: CalcModel, math: MathLayout, modifier: Modifier) {
    val code = model.code
    val value = code.value; val word = code.word
    Column(modifier) {
        Column(Modifier.weight(1f).fillMaxWidth()) {
            HintStrip(model.hints) { model.hints.did(it) }
            CodeTape(code, math, Modifier.weight(1f).fillMaxWidth())
        }
        Rule()
        TypedLine(code.editor, code.version, code.done, code::place, math, 60.dp)
        Remark(code)
        for (b in Base.entries) BaseRow(b, value, word, b == code.base) { model.hints.did(Hint.BASES); code.open(b) }
        Facts(code)
        Row(Modifier.fillMaxWidth().height(44.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CodeModel.sizes.forEach { n -> Tab("$n", TeColors.White, word.bits == n, 1f) { code.size(n) } }
            Tab(if (word.signed) "signed" else "unsigned", Ink.Second, word.signed, 2f) { code.toggleSign() }
            Tab("bits", Ink.Shape, code.showBits, 1.3f) { code.toggleBits() }
        }
        val pad = Modifier.fillMaxWidth().weight(1.75f).padding(bottom = 8.dp)
        if (code.showBits) Column(pad) {
            BitRows(word.pattern(value), word.bits, { k -> if (word.signed && k == word.bits - 1) Ink.Clear else Ink.Second }, 64.dp, Modifier.weight(1f).fillMaxWidth()) { code.flip(it) }
            Text(if (word.signed) "TAP A BIT TO FLIP IT · RED IS THE SIGN" else "TAP A BIT TO FLIP IT", color = TeColors.Dim, style = TeType.label, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
        } else Keypad(remember(code.base) { codePad(code.base) }, false, math, pad) { key, second -> if (second) key.second!!.act(model) else key.act(model); model.pressed(second) }
    }
}

/** One line under what is typed: what went wrong, what was lost, or how the line is read. */
@Composable
private fun Remark(code: CodeModel) {
    val o = code.outcome
    val tokens = remember(code.version) { code.editor.root.items.mapNotNull { (it as? Glyph)?.t } }
    val (text, color) = when {
        code.trouble != null -> code.trouble!! to TeColors.Alert
        o?.truth != null -> "OVERFLOW: IT SHOULD BE ${o.truth.toString().replace('-', '−')}" to Ink.Operator
        o?.rest != null -> "REMAINDER ${o.rest.toString().replace('-', '−')}" to Ink.Second
        code.word.signed && (">>" in tokens || ">>>" in tokens) -> ">> KEEPS THE SIGN, >>> BRINGS IN ZEROS" to TeColors.Dim
        "(" !in tokens && tokens.filter { it in Words.infix }.distinct().size > 1 -> "AS IN C: × ÷, + −, SHIFTS, AND, XOR, OR" to TeColors.Dim
        else -> "" to TeColors.Dim
    }
    Text(text, color = color, style = TeType.label.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
}

@Composable
private fun BaseRow(b: Base, value: BigInteger, word: Word, on: Boolean, onPick: () -> Unit) {
    val s = remember(value, word) { word.write(value, b) }
    val lines = if (b == Base.BIN) s.padStart(word.bits, '0').let { t -> if (word.bits == 64) listOf(t.take(32), t.drop(32)) else listOf(t) } else listOf(if (b == Base.HEX) s.padStart(word.bits / 4, '0') else s)
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).quietClickable(onPick).semantics { contentDescription = "${b.name} $s" }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(44.dp).height(24.dp).background(if (on) Ink.Operator else TeColors.Black, TeShape).border(1.dp, if (on) Ink.Operator else TeColors.Faint, TeShape), contentAlignment = Alignment.Center) {
            Text(b.name, color = if (on) TeColors.Black else TeColors.Dim, style = TeType.label.copy(fontWeight = FontWeight.Bold), maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
            // The upper half of 64 bits on its own line: its zeros are grey only as far as the number hasn't begun.
            val begun = lines.size == 2 && '1' in lines[0]
            lines.forEachIndexed { i, t -> Shrunk(grouped(t, if (b == Base.HEX || b == Base.BIN) 4 else 3, (b == Base.HEX || b == Base.BIN) && !(i == 1 && begun), lines.size == 2 && i == 0 && !begun), if (on) TeColors.White else TeColors.White.copy(alpha = .82f), if (b == Base.BIN) 15f else 19f) }
        }
    }
}

/** On one line, as large as fits. */
@Composable
private fun Shrunk(text: AnnotatedString, color: Color, max: Float) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
    val scale = LocalDensity.current.fontScale
    val size = minOf(max, maxWidth.value / (text.length * .615f) / scale)
    Text(text, color = color, style = TeType.title.copy(fontSize = size.sp, lineHeight = (size * 1.25f).sp), maxLines = 1, softWrap = false)
}

@Composable
private fun Facts(code: CodeModel) {
    val v = code.value; val w = code.word
    val point = w.pattern(v).takeIf { it.bitLength() < 32 }?.toLong()?.takeIf(Code::valid)?.toInt()
    Row(Modifier.fillMaxWidth().height(38.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        @Composable fun fact(name: String, x: String, said: String) = Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$said: $x" }, verticalAlignment = Alignment.CenterVertically) { TeLabel(name); Spacer(Modifier.width(5.dp)); Text(x, color = TeColors.White, style = TeType.title.copy(fontSize = 12.sp), maxLines = 1) }
        fact("ones", "${w.ones(v)}", "bits at 1"); fact("clz", "${w.leading(v)}", "zeros in front"); fact("ctz", "${w.trailing(v)}", "zeros at the end")
        fact("char", point?.let { Code(it).shown } ?: "—", "character")
        Box(Modifier.width(66.dp), contentAlignment = Alignment.CenterEnd) { if (w.bits > 8) Chip("float", Ink.Log, false) { code.asFloat() } }
    }
}

@Composable
private fun CodeTape(code: CodeModel, math: MathLayout, modifier: Modifier) {
    val past = if (code.done && code.outcome != null) code.tape.dropLast(1) else code.tape.toList()
    val list = rememberLazyListState()
    LaunchedEffect(past.size) { list.scrollToItem(0) }
    LazyColumn(modifier, state = list, reverseLayout = true) {
        items(past.asReversed()) { e ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TeLabel("${e.base.name.first()}${e.word.bits}${if (e.word.signed) "s" else "u"}", color = TeColors.Faint, modifier = Modifier.width(40.dp))
                Box(Modifier.weight(1f).quietClickable { code.recall(e) }) { MathLine(remember(e) { MathRow().also { r -> e.line.forEach { r.add(Glyph(it)) } } }, math, TeColors.Dim, 14f, 10f, 40.dp, end = false) }
                Text(e.word.write(e.value, e.base), color = TeColors.White, style = TeType.title, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f).quietClickable { code.use(e) })
            }
        }
    }
}

/** Every bit is a key: a byte to a row, its value in hexadecimal at the end. */
@Composable
private fun BitRows(pattern: BigInteger, bits: Int, color: (Int) -> Color, tallest: Dp, modifier: Modifier, numbers: Boolean = true, onFlip: (Int) -> Unit) {
    val view = LocalView.current
    BoxWithConstraints(modifier) {
        val rows = bits / 8
        val h = minOf(tallest, (maxHeight - 5.dp * (rows - 1)) / rows)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (r in rows - 1 downTo 0) Row(Modifier.fillMaxWidth().height(h), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                for (k in 7 downTo 0) {
                    val bit = r * 8 + k; val on = pattern.testBit(bit); val c = color(bit)
                    Box(
                        Modifier.weight(1f).fillMaxHeight().background(if (on) c else TeColors.Black, TeShape).border(1.dp, if (on) c else c.copy(alpha = .4f), TeShape)
                            .semantics { contentDescription = "bit $bit, ${if (on) 1 else 0}" }
                            .quietClickable { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onFlip(bit) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (numbers && h > 34.dp) {
                            Text(if (on) "1" else "0", color = if (on) TeColors.Black else TeColors.Dim, style = TeType.title.copy(fontSize = 16.sp), modifier = Modifier.padding(top = 9.dp))
                            Text("$bit", color = if (on) TeColors.Black else TeColors.Dim, style = TeType.label.copy(fontSize = 8.sp, letterSpacing = 0.sp, lineHeight = 9.sp), modifier = Modifier.align(Alignment.TopStart).padding(start = 3.dp, top = 2.dp))
                        } else Text(if (on) "1" else "0", color = if (on) TeColors.Black else TeColors.Dim, style = TeType.title.copy(fontSize = 13.sp))
                    }
                    if (k == 4) Spacer(Modifier.width(4.dp))
                }
                Text("%02X".format(pattern.shiftRight(8 * r).toInt() and 255), color = TeColors.Dim, style = TeType.title, textAlign = TextAlign.End, modifier = Modifier.width(26.dp))
            }
        }
    }
}

// ---- floats ----

private val SignInk = Ink.Clear
private val ExponentInk = Ink.Log
private val FractionInk = Ink.Second

@Composable
private fun FloatPage(model: CalcModel, math: MathLayout, modifier: Modifier) {
    val code = model.code
    val f = code.format; val p = code.pattern
    val exact = remember(f, p) { f.decode(p) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Format.entries.forEach { x -> Tab("${x.name.lowercase()} ${x.bits}", TeColors.White, f == x, 1f) { code.open(x) } }
        }
        Rule()
        Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.CenterEnd) { if (code.typed == "∞" || code.typed == "−∞" || code.typed == "NaN") Text(code.typed, color = TeColors.White, style = TeType.title.copy(fontSize = 34.sp, lineHeight = 40.sp)) else Decimal(code.typed.ifEmpty { "0" }, TeColors.White, 40f) }
        Rule()
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            @Composable fun line(name: String, content: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) { TeLabel(name, modifier = Modifier.width(74.dp)); Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { content() } }
            // Hundreds of digits slide under the finger; the power of ten stays in sight.
            @Composable fun long(t: String, c: Color = TeColors.White) = Row {
                val at = t.indexOf('E').let { if (it < 0) t.length else it }
                Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) { Text(t.take(at), color = c, style = TeType.title, maxLines = 1, softWrap = false) }
                if (at < t.length) Text((if (at > 28) "…" else "") + t.drop(at), color = c, style = TeType.title, maxLines = 1, softWrap = false)
            }
            line("stored") { long(exact?.let { Format.plain(it).ifEmpty { "0" } } ?: f.shortest(p)) }
            val asked = Format.read(code.typed)
            val off = if (asked == null || exact == null) null else exact.subtract(asked)
            line("off by") { long(if (off == null) "—" else if (off.signum() == 0) "0, exact" else Format.plain(off, 6), if (off == null || off.signum() == 0) TeColors.Dim else Ink.Operator) }
            line("next one") { long(f.gap(p)?.let { "+" + Format.plain(it, 6) } ?: "—", TeColors.Dim) }
            line("made of") { MathTag(remember(f, p) { recipe(f, p) }, math, null, 14f, 30.dp) }
            line("hex") { Text(grouped(p.toString(16).uppercase().padStart(f.bits / 4, '0'), 4, false), color = TeColors.White, style = TeType.title.copy(fontSize = 16.sp), maxLines = 1) }
        }
        BitRows(p, f.bits, { k -> if (k == f.bits - 1) SignInk else if (k >= f.frac) ExponentInk else FractionInk }, 46.dp, Modifier.weight(1f).fillMaxWidth(), numbers = false) { code.flipFloat(it) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TeLabel("sign", color = SignInk); TeLabel("exponent", color = ExponentInk); TeLabel("fraction", color = FractionInk)
            Spacer(Modifier.weight(1f)); TeLabel(f.kind(p))
        }
        Keypad(remember { floatPad() }, false, math, Modifier.fillMaxWidth().height(214.dp).padding(top = 8.dp, bottom = 8.dp)) { key, _ -> key.act(model) }
    }
}

/** (−1)^s × 2^e × 1.f, with its numbers. */
private fun recipe(f: Format, p: BigInteger): MathRow {
    val sign = if (f.negative(p)) "−" else ""
    val e = f.exponent(p)
    return Tokens.read(when (f.kind(p)) {
        "ZERO" -> "${sign}0"; "INFINITY" -> "$sign∞"; "NOT A NUMBER" -> "\"every exponent bit on, fraction not 0\""
        else -> {
            val m = BigDecimal(f.fraction(p)).divide(BigDecimal(BigInteger.ONE.shiftLeft(f.frac))).let { if (e == 0) it else it + BigDecimal.ONE }
            // 1.6000000238: enough digits to recognise it.
            "$sign${m.round(java.math.MathContext(10)).stripTrailingZeros().toPlainString().let { if (e == 0 && it.length > 14) Format.plain(BigDecimal(it), 6).replace("E", "×10^{") + "}" else it }}×2^{${(maxOf(e, 1) - f.bias).toString().replace('-', '−')}}"
        }
    })
}

// ---- characters ----

@Composable
private fun TextPage(code: CodeModel, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 52.dp).border(1.dp, TeColors.Faint, TeShape).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                code.text, code::write, Modifier.weight(1f).semantics { contentDescription = "text to take apart" }, textStyle = TeType.title.copy(color = TeColors.White, fontSize = 20.sp, lineHeight = 28.sp), cursorBrush = SolidColor(TeColors.White), maxLines = 3,
                decorationBox = { inner -> Box { if (code.text.isEmpty()) TeLabel("type or paste any character", modifier = Modifier.align(Alignment.CenterStart)); inner() } },
            )
            if (code.text.isNotEmpty()) MarkView("M5,5l14,14 M19,5l-14,14", TeColors.Dim, 20f, Modifier.quietClickable { code.write("") }.semantics { contentDescription = "clear text" })
        }
        val all = remember(code.text) { Code.of(code.text) }
        if (all.isEmpty()) {
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(128) { k ->
                    val c = Code(k); val prints = k in 33..126
                    Row(Modifier.height(38.dp).border(1.dp, if (prints) TeColors.Faint else TeColors.Line, TeShape).quietClickable { code.write(c.text) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("%02X".format(k), color = TeColors.Dim, style = TeType.body.copy(fontSize = 11.sp), maxLines = 1)
                        Spacer(Modifier.weight(1f))
                        Text(c.shown, color = if (prints) TeColors.White else Ink.Value, style = TeType.title.copy(fontSize = if (prints) 17.sp else 11.sp), maxLines = 1, softWrap = false)
                    }
                }
            }
        } else {
            TeLabel("${all.size} code point${if (all.size == 1) "" else "s"} · ${all.sumOf { it.utf8.size }} bytes in utf-8 · tap to use", modifier = Modifier.padding(bottom = 6.dp))
            Rule()
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp)) {
                itemsIndexed(all) { _, c ->
                    Row(Modifier.fillMaxWidth().quietClickable { code.useCode(c.point) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(58.dp), contentAlignment = Alignment.Center) { Text(c.shown, color = Ink.Value, style = TeType.title.copy(fontSize = if (c.shown == c.text) 28.sp else 15.sp, lineHeight = 34.sp), maxLines = 1, softWrap = false) }
                        Column(Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(Character.getName(c.point) ?: "NOT ASSIGNED", color = TeColors.Dim, style = TeType.body.copy(fontSize = 11.sp, lineHeight = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(c.hex, color = TeColors.White, style = TeType.title, maxLines = 1)
                                Text("${c.point}", color = TeColors.White, style = TeType.title, maxLines = 1)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TeLabel("utf-8 "); Text(c.utf8.joinToString(" ") { "%02X".format(it) }, color = Ink.Log, style = TeType.title.copy(fontSize = 13.sp), maxLines = 1)
                                Spacer(Modifier.width(14.dp))
                                TeLabel("utf-16 "); Text(c.utf16.joinToString(" ") { "%04X".format(it) }, color = Ink.Second, style = TeType.title.copy(fontSize = 13.sp), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
