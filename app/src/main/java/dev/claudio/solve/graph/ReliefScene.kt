package dev.claudio.solve.graph

/** Surfaces with a value for each of their loose letters. */
class ReliefScene(val plot: Relief, values: Map<String, Double> = emptyMap()) {
    private val free = plot.letters.map { values[it] ?: 1.0 }.toDoubleArray()
    private val fs: List<(Double, Double) -> Double> = plot.sheets.map { c -> val f = Real(c.f, listOf(plot.x, plot.y) + plot.letters); { x: Double, y: Double -> f(x, y, *free) } }

    fun height(sheet: Int, x: Double, y: Double) = fs[sheet](x, y)
    fun mesh(reach: Double) = Mesh.of(fs, 0.0, 0.0, reach)

    /** Half the side of the square to look at: 5, or less when most of it would be empty. */
    fun reach(): Double {
        fun full(r: Double) = (0 until 400).count { k -> fs.any { !it((k % 20 - 9.6) / 10 * r, (k / 20 - 9.4) / 10 * r).isNaN() } }
        return listOf(5.0, 2.0, 1.0, .5, .2, .1, 10.0, 20.0, 50.0, 100.0).firstOrNull { full(it) > 70 } ?: 5.0
    }
}
