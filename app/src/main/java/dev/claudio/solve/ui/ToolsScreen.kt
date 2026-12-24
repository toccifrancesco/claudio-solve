package dev.claudio.solve.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.tools.Constants
import dev.claudio.solve.tools.Formulas
import dev.claudio.solve.tools.Notation
import dev.claudio.solve.tools.Unit as Measure
import dev.claudio.solve.tools.Units

enum class Tool(val title: String, val color: Color) {
    FORMULAS("formulas", Ink.Calculus), UNITS("units", Ink.Operator), CONSTANTS("constants", Ink.Value), HELP("help", Ink.Second)
}

/** Things to look up. Whatever is tapped here lands on the calculator's line. */
@Composable
fun ToolsScreen(model: CalcModel, math: MathLayout, codeMath: MathLayout, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tool.entries.forEach { t ->
                val on = model.tool == t
                Box(
                    Modifier.weight(1f).fillMaxHeight().background(if (on) t.color else TeColors.Black, TeShape).border(1.dp, t.color, TeShape)
                        .quietClickable { model.open(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(t.title.uppercase(), color = if (on) TeColors.Black else t.color, style = TeType.label.copy(fontSize = 11.sp, letterSpacing = .8.sp, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
                }
            }
        }
        when (model.tool) {
            Tool.FORMULAS -> FormulasPage(model, Modifier.weight(1f))
            Tool.UNITS -> UnitsPage(model, math, Modifier.weight(1f))
            Tool.CONSTANTS -> ConstantsPage(model, math, Modifier.weight(1f))
            Tool.HELP -> HelpPage(model, math, codeMath, Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormulasPage(model: CalcModel, modifier: Modifier) {
    val density = LocalDensity.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(64)
    // The tables say themselves where a derivative is partial.
    val math = remember(measurer, density, model.imaginary) { MathLayout(measurer, density, model.imaginary, partials = false) }
    Column(modifier.fillMaxWidth()) {
        FlowRow(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Formulas.chapters.forEachIndexed { i, c -> Chip(c.name, TeColors.White, i == model.chapter) { model.openChapter(i) } }
        }
        Rule()
        val chapter = Formulas.chapters[model.chapter]
        val list = rememberLazyListState()
        LaunchedEffect(chapter) { list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = 28.dp)) {
            chapter.sections.forEach { s ->
                item { Heading(s.title, Ink.Calculus) }
                items(s.formulas) { f ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        MathLine(f.row, math, null, 18f, 11.5f, 190.dp, end = false)
                        f.note?.let { Text(it, color = TeColors.Dim, style = TeType.body.copy(fontSize = 11.sp, lineHeight = 14.sp), modifier = Modifier.padding(top = 5.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConstantsPage(model: CalcModel, math: MathLayout, modifier: Modifier) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item { TeLabel("tap one to use it. CODATA 2022, SI units", modifier = Modifier.padding(vertical = 4.dp)) }
        Constants.groups.forEach { (name, all) ->
            item { Heading(name, Ink.Value) }
            items(all) { c ->
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).quietClickable { model.use(c.value.replace('-', '−')) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(58.dp)) { MathLine(remember(c) { Tokens.read(c.symbol) }, math, Ink.Value, 22f, 14f, 44.dp, end = false) }
                    Column(Modifier.weight(1f)) {
                        Text(c.name, color = TeColors.Dim, style = TeType.body.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f, fill = false)) { MathLine(remember(c) { Tokens.read(c.shown) }, math, TeColors.White, 16f, 11f, 40.dp, end = false, wrap = true) }
                            Spacer(Modifier.width(8.dp))
                            Text(c.unit, color = Ink.Operator, style = TeType.body.copy(fontSize = 12.sp), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** One number, seen in every unit of its kind at once. */
@Composable
private fun UnitsPage(model: CalcModel, math: MathLayout, modifier: Modifier) {
    val u = model.units
    val quantity = Units.quantities[u.quantity]
    val source = quantity.units[u.source]
    Column(modifier.fillMaxWidth()) {
        val kinds = rememberLazyListState(u.quantity)
        LazyRow(Modifier.fillMaxWidth().padding(bottom = 8.dp), state = kinds, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(Units.quantities) { i, q -> Chip(q.name, TeColors.White, i == u.quantity) { model.openUnits(i) } }
        }
        Rule()
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(when (u.notation) { Notation.AUTO -> "auto"; Notation.SCI -> "×10ⁿ"; Notation.ENG -> "eng" }, Ink.Second, false) { model.nextNotation() }
            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) { Decimal(u.typed.ifEmpty { "0" }, TeColors.White, 40f) }
            Text(source.symbol, color = Ink.Operator, style = TeType.title.copy(fontSize = 22.sp, lineHeight = 26.sp), maxLines = 1)
        }
        Rule()
        val value = remember(u.typed) { Units.read(u.typed) }
        val list = rememberLazyListState()
        LaunchedEffect(u.quantity) { list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
            itemsIndexed(quantity.units, key = { _, it -> quantity.name + it.symbol }) { i, to ->
                UnitRow(to, i == u.source, value?.let { v -> Units.convert(v, source, to) }, u.notation, math, { model.typeIn(i) }) { x ->
                    model.use(Units.typed(x))
                }
            }
            item { TeLabel("tap a unit to type in it, a value to use it", modifier = Modifier.padding(vertical = 12.dp)) }
        }
        Keypad(remember { unitPad() }, false, math, Modifier.fillMaxWidth().height(186.dp).padding(top = 8.dp, bottom = 8.dp)) { key, _ -> key.act(model) }
    }
}

@Composable
private fun UnitRow(unit: Measure, on: Boolean, value: dev.claudio.solve.math.Rat?, notation: Notation, math: MathLayout, onPick: () -> Unit, onUse: (dev.claudio.solve.math.Rat) -> Unit) {
    Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxHeight().quietClickable(onPick), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (on) Ink.Operator else TeColors.Faint))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(unit.symbol, color = if (on) Ink.Operator else TeColors.White, style = TeType.title.copy(fontSize = 15.sp), maxLines = 1)
                Text(unit.name, color = TeColors.Dim, style = TeType.body.copy(fontSize = 10.sp, lineHeight = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (value != null) {
            val (text, exact) = remember(value, notation) { Units.write(value, notation) }
            Box(Modifier.weight(1.15f).fillMaxHeight().quietClickable { onUse(value) }, contentAlignment = Alignment.CenterEnd) {
                MathLine(remember(text, exact) { Tokens.read(if (exact) text else "≈$text") }, math, if (on) TeColors.Dim else TeColors.White, 17f, 11f, 44.dp)
            }
        }
    }
}

@Composable
private fun Heading(text: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color))
        Spacer(Modifier.width(8.dp))
        // Capitals for words only: ω must not turn into Ω, nor x into X.
        Text(WORDS.replace(text) { it.value.uppercase() }, color = TeColors.White, style = TeType.label)
    }
}

private val WORDS = Regex("\\p{L}{2,}")

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(TeColors.Line))
