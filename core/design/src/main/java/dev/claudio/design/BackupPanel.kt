package dev.claudio.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

/** One thing an app can back up, with its switch. */
class BackupLine(val id: String, val title: String, val text: String, val on: Boolean)

/**
 * What of one app goes in the suite's cloud backup: the same panel in the launcher and in the app. [onChoose] gets a line's id, or null
 * for the whole app.
 */
@Composable
fun BackupPanel(app: String, at: Long, trouble: String?, whole: Boolean, lines: List<BackupLine>, onChoose: (String?, Boolean) -> Unit) {
    fun word(on: Boolean) = if (on) "on" else "off"
    Column {
        val said = if (at == 0L) "Not saved yet" else "Saved " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))
        SettingsRow("Back up $app", if (whole) said else "Left out of the backup", Modifier.semantics { role = Role.Switch }, word(whole), if (whole) TeColors.Clear else TeColors.Dim) { onChoose(null, !whole) }
        if (whole && trouble != null) Text(trouble, Modifier.padding(vertical = 6.dp), style = TeType.body, color = TeColors.Signal)
        Spacer(Modifier.height(16.dp))
        TeLabel("what goes in")
        Spacer(Modifier.height(6.dp))
        for (l in lines) SettingsRow(l.title, l.text, Modifier.semantics { role = Role.Switch }, word(l.on), if (whole && l.on) TeColors.Clear else TeColors.Dim, enabled = whole) { onChoose(l.id, !l.on) }
        Text("What you switch off stays on this phone. Its copy leaves the backup after thirty days.", Modifier.padding(vertical = 8.dp), style = TeType.body, color = TeColors.Dim)
    }
}
