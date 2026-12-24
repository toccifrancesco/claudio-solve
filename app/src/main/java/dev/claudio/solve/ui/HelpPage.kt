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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.TeColors
import dev.claudio.design.TeLabel
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.edit.Row as MathRow
import dev.claudio.solve.tools.Help

private fun colorOf(p: Help.Place): Color = when (p) {
    Help.Place.BASIC -> Ink.Operator; Help.Place.SCI -> Ink.Trig; Help.Place.SYM -> Ink.Second; else -> Ink.Value
}

/** Everything worth knowing, with lines to open and try. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelpPage(model: CalcModel, math: MathLayout, codeMath: MathLayout, modifier: Modifier) {
    Column(modifier.fillMaxWidth()) {
        FlowRow(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Help.topics.forEachIndexed { i, t -> Chip(t.name, TeColors.White, i == model.topic) { model.openTopic(i) } }
        }
        TeLabel("tap an example to open it, back to return", modifier = Modifier.padding(bottom = 8.dp))
        val topic = Help.topics[model.topic]
        val list = rememberLazyListState()
        LaunchedEffect(topic) { list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)) {
            items(topic.entries) { e ->
                if (e.place == Help.Place.NONE) Row(Modifier.fillMaxWidth()) {
                    Text(e.key!!, color = Ink.Second, style = TeType.body.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 17.sp), modifier = Modifier.width(118.dp).padding(end = 10.dp))
                    Text(e.text, color = TeColors.White, style = TeType.body.copy(lineHeight = 17.sp), modifier = Modifier.weight(1f))
                } else Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 50.dp).border(1.dp, TeColors.Faint, TeShape).quietClickable { model.tryOut(e) }.semantics(mergeDescendants = true) { contentDescription = "try ${e.line}" }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            when (e.place) {
                                Help.Place.FLOAT, Help.Place.TEXT -> Text(e.line, color = TeColors.White, style = TeType.title.copy(fontSize = 19.sp, lineHeight = 24.sp), maxLines = 1)
                                Help.Place.CODE -> MathLine(remember(e) { MathRow().also { r -> CodeLine.read(e.line).tokens.forEach { r.add(Glyph(it)) } } }, codeMath, null, 19f, 12f, 70.dp, end = false)
                                else -> MathLine(remember(e) { Tokens.read(e.line) }, math, null, 19f, 12f, 90.dp, end = false)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(if (e.place > Help.Place.CODE) "CODE" else e.place.name, color = TeColors.Black, style = TeType.label.copy(fontWeight = FontWeight.Bold), maxLines = 1, modifier = Modifier.background(colorOf(e.place), TeShape).padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                    Text(e.text, color = TeColors.White, style = TeType.body.copy(lineHeight = 17.sp), modifier = Modifier.padding(top = 6.dp))
                }
            }
            item { Row { Chip("show the hints again", Ink.Second, false) { model.hints.again(); model.look(); model.save() } } }
        }
    }
}
