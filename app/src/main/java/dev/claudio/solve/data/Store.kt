package dev.claudio.solve.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Saved(
    val typed: String = "",
    val mode: String = "BASIC",
    val imaginary: String = "j",
    val degrees: Boolean = false,
    val exactFirst: Boolean = true,
    val ans: String = "0",
    val tape: List<Line> = emptyList(),
    /** What the tools page was showing, by name. */
    val tools: Map<String, String> = emptyMap(),
) {
    class Line(val asked: String, val exact: String?, val decimal: String, val rounded: Boolean, val value: String, val note: String?, val complex: String = "")
}

/** The tape and the line being typed, in one small file. */
class Store(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "solve.json"))

    fun load(): Saved = runCatching {
        val o = JSONObject(String(file.readFully()))
        val t = o.getJSONArray("tape")
        Saved(
            o.getString("typed"), o.optString("mode").ifEmpty { if (o.optBoolean("sci")) "SCI" else "BASIC" }, o.optString("imaginary", "j"), o.getBoolean("degrees"), o.getBoolean("exactFirst"), o.getString("ans"),
            (0 until t.length()).map { i ->
                t.getJSONObject(i).let { Saved.Line(it.getString("q"), it.optString("x").ifEmpty { null }, it.getString("d"), it.getBoolean("r"), it.getString("v"), it.optString("n").ifEmpty { null }, it.optString("c")) }
            },
            o.optJSONObject("tools")?.let { m -> m.keys().asSequence().associateWith { m.getString(it) } } ?: emptyMap(),
        )
    }.getOrElse { Saved() }

    fun save(s: Saved) {
        val o = JSONObject()
            .put("typed", s.typed).put("mode", s.mode).put("imaginary", s.imaginary).put("degrees", s.degrees).put("exactFirst", s.exactFirst).put("ans", s.ans)
            .put("tape", JSONArray(s.tape.map { JSONObject().put("q", it.asked).put("x", it.exact ?: "").put("d", it.decimal).put("r", it.rounded).put("v", it.value).put("n", it.note ?: "").put("c", it.complex) }))
            .put("tools", JSONObject(s.tools))
        val out = file.startWrite()
        try {
            out.write(o.toString().toByteArray())
            file.finishWrite(out)
        } catch (e: java.io.IOException) {
            file.failWrite(out)
        }
    }
}
