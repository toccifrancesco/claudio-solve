package dev.claudio.solve.code

/** One Unicode code point and how it is stored. */
class Code(val point: Int) {
    val text: String = String(Character.toChars(point))
    val hex get() = "U+%04X".format(point)
    val utf8: List<Int> get() = when {
        point < 0x80 -> listOf(point)
        point < 0x800 -> listOf(0xC0 or (point shr 6), tail(0))
        point < 0x10000 -> listOf(0xE0 or (point shr 12), tail(6), tail(0))
        else -> listOf(0xF0 or (point shr 18), tail(12), tail(6), tail(0))
    }
    private fun tail(at: Int) = 0x80 or (point shr at and 0x3F)
    val utf16: List<Int> get() = if (point < 0x10000) listOf(point) else (point - 0x10000).let { listOf(0xD800 or (it shr 10), 0xDC00 or (it and 0x3FF)) }
    /** What to print for those that print nothing. */
    val shown get() = controls.getOrNull(point) ?: when (point) { 0x20 -> "SP"; 0x7F -> "DEL"; 0xA0 -> "NBSP"; in 0x80..0x9F -> "—"; else -> text }

    companion object {
        val controls = "NUL SOH STX ETX EOT ENQ ACK BEL BS HT LF VT FF CR SO SI DLE DC1 DC2 DC3 DC4 NAK SYN ETB CAN EM SUB ESC FS GS RS US".split(" ")
        fun of(text: String): List<Code> = text.codePoints().toArray().map(::Code)
        /** Half of a pair stands for nothing by itself. */
        fun valid(point: Long) = point in 0..0x10FFFF && point !in 0xD800..0xDFFF
    }
}
