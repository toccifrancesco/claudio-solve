package dev.claudio.solve.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.claudio.design.TeColors
import dev.claudio.design.TeShape
import dev.claudio.design.TeType
import dev.claudio.design.quietClickable

/** What nobody would find alone, most urgent first. [now] or never: it is about what is on the display at this moment. */
enum class Hint(val text: String, val now: Boolean = false) {
    WELCOME("NEW HERE? TAP FOR HELP WITH EXAMPLES"),
    BOX("> OR A TAP TAKES YOU OUT OF THE BOX", true),
    LETTER("TAP THE x IN dx TO CHANGE THE LETTER", true),
    BASES("TAP HEX, DEC, OCT OR BIN TO TYPE IN IT", true),
    GRAPH("DRAG, PINCH, TAP TO READ A POINT", true),
    HOLD("HOLD A KEY FOR WHAT ITS CORNER SHOWS"),
    TAPE("TAP A PAST LINE OR RESULT TO USE IT AGAIN"),
    UNIT("HOLD ≈ TO WRITE i INSTEAD OF j"),
    CLEAR("HOLD AC TO CLEAR THE WHOLE TAPE"),
}

/** Each hint shows up once, when it is of use, and one at a time: never a tour. */
class Hints(seen: Set<String>) {
    private val seen = HashSet(seen)
    var current by mutableStateOf<Hint?>(null)
        private set
    private var age = 0
    private var quiet = 0
    val names get() = seen.sorted().joinToString(" ")

    /** What fits the moment; [key] when a key was just pressed. A hint goes when its moment does, or after a while. */
    fun look(fitting: List<Hint>, key: Boolean) {
        if (key) { age++; if (quiet > 0) quiet-- }
        current?.let { if (it !in fitting || age > PATIENCE) did(it) }
        // One about this very moment takes the place of one that can wait, which will have its turn.
        val left = fitting.filter { it.name !in seen }
        val next = left.firstOrNull { it.now } ?: left.firstOrNull()?.takeIf { quiet == 0 } ?: return
        if (current == null || next.now && current?.now == false) { current = next; age = 0 }
    }

    /** Done by hand, or waved away: no need to say it again. */
    fun did(h: Hint) {
        seen += h.name
        if (current == h) { current = null; quiet = PAUSE }
    }

    fun again() { seen.clear(); current = null; quiet = 0 }

    companion object { const val PATIENCE = 18; const val PAUSE = 6 }
}

@Composable
fun HintStrip(hints: Hints, only: Hint? = null, onTap: (Hint) -> Unit) {
    val h = hints.current ?: return
    if (only != null && h != only || only == null && h == Hint.GRAPH) return
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).height(38.dp).background(TeColors.Black, TeShape).border(1.dp, Ink.Second, TeShape).quietClickable { onTap(h) }.semantics(mergeDescendants = true) {}.padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(Ink.Second))
        Spacer(Modifier.width(9.dp))
        Text(h.text, color = Ink.Second, style = TeType.label.copy(fontWeight = FontWeight.Bold, letterSpacing = .6.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box(Modifier.size(38.dp).quietClickable { hints.did(h) }.semantics { contentDescription = "hide this hint" }, contentAlignment = Alignment.Center) { MarkView("M5,5l14,14 M19,5l-14,14", Ink.Second, 14f) }
    }
}
