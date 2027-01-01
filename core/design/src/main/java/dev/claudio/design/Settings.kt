package dev.claudio.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

/*
 * Settings in the suite: the first page is a short list of categories (SettingsRow with [into]), each with a line that says what is
 * inside. Tapping one opens its own page; back goes up one page at a time.
 */

/** One framed row: a category to go [into], or a single thing to set. [value] is its state, if it has one worth seeing. */
@Composable
fun SettingsRow(title: String, text: String, modifier: Modifier = Modifier, value: String? = null, color: Color = TeColors.White, into: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.padding(vertical = 5.dp).fillMaxWidth().border(1.dp, TeColors.Line, TeShape)
            .then(if (enabled) Modifier.quietClickable(onClick) else Modifier).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = if (enabled) TeColors.White else TeColors.Dim, style = TeType.title)
            Text(text, color = TeColors.Dim, style = TeType.body)
        }
        if (value != null) TeLabel(value, color = color)
        if (into) Canvas(Modifier.size(6.dp, 12.dp)) {
            val s = 1.5.dp.toPx()
            val tip = Offset(size.width, size.height / 2)
            drawLine(TeColors.Dim, Offset(0f, 0f), tip, s, StrokeCap.Round)
            drawLine(TeColors.Dim, tip, Offset(0f, size.height), s, StrokeCap.Round)
        }
    }
}
