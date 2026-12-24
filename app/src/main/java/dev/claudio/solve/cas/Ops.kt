package dev.claudio.solve.cas

import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus

/** Arithmetic that also knows vectors and matrices. */
object Ops {
    private fun sizes(): Nothing = throw MathError("THE SIZES DON'T MATCH")

    fun add(a: Expr, b: Expr): Expr = join(a, b) { x, y -> x + y }
    fun sub(a: Expr, b: Expr): Expr = join(a, b) { x, y -> x - y }
    private fun join(a: Expr, b: Expr, f: (Expr, Expr) -> Expr): Expr {
        if (a !is Mat && b !is Mat) return f(a, b)
        if (a !is Mat || b !is Mat || a.rows != b.rows || a.cols != b.cols) sizes()
        return Mat(a.rows, a.cols, a.cells.zip(b.cells, f)).map(::simplify)
    }
    fun neg(a: Expr): Expr = if (a is Mat) a.map { -it } else -a

    /** Row by column; between two upright vectors × is the cross product. */
    fun mul(a: Expr, b: Expr, t: Trace): Expr = when {
        a is Mat && b is Mat -> when {
            a.cols == b.rows -> {
                val m = Mat.of(a.rows, b.cols) { r, c -> simplify(sum((0 until a.cols).map { a[r, it] * b[it, c] })) }
                t.add("rows times columns", "\\m2x2{a}{b}{c}{d}\\m2x1{x}{y}=\\m2x1{a x+b y}{c x+d y}", "${s(a)}${s(b)}=${s(m)}")
                if (m.cells.size == 1) m.cells[0] else m
            }
            a.isVector && b.isVector -> cross(a, b, t)
            else -> sizes()
        }
        a is Mat -> a.map { simplify(it * b) }
        b is Mat -> b.map { simplify(a * it) }
        else -> a * b
    }

    fun over(a: Expr, b: Expr, t: Trace): Expr = when {
        b is Mat -> if (a is Mat && b.rows == b.cols) mul(a, inverse(b, t), t) else if (b.rows == b.cols) mul(a, inverse(b, t), t) else throw MathError("CAN'T DIVIDE BY A VECTOR")
        a is Mat -> a.map { simplify(it / b) }
        else -> a / b
    }

    fun power(a: Expr, e: Expr, t: Trace): Expr {
        if (e is Mat) throw MathError("THE EXPONENT MUST BE A NUMBER")
        if (a !is Mat) return pow(a, e)
        val k = (e as? Num)?.takeIf { it.isReal }?.re?.intOrNull() ?: throw MathError("NEEDS A WHOLE POWER")
        if (a.isVector && k == 2) return dot(a, a, t)
        if (a.rows != a.cols) sizes()
        if (k == 0) return Mat.of(a.rows, a.rows) { r, c -> if (r == c) Num.ONE else Num.ZERO }
        if (kotlin.math.abs(k) > 40) throw MathError("TOO LARGE")
        val b = if (k < 0) inverse(a, t) else a
        val quiet = Trace()
        return (2..kotlin.math.abs(k)).fold(b as Expr) { acc, _ -> mul(acc, b, quiet) }
    }

    fun cross(a: Mat, b: Mat, t: Trace): Expr {
        if (a.rows != 3 || b.rows != 3) throw MathError("CROSS PRODUCT NEEDS 3 COMPONENTS")
        val (p, q, r) = a.cells
        val (u, v, w) = b.cells
        val m = Mat.vector(listOf(q * w - r * v, r * u - p * w, p * v - q * u).map(::simplify))
        t.add("cross product", "\\m3x1{a}{b}{c}×\\m3x1{u}{v}{w}=\\m3x1{b w-c v}{c u-a w}{a v-b u}", "${s(a)}×${s(b)}=${s(m)}")
        return m
    }

    fun dot(a: Expr, b: Expr, t: Trace): Expr {
        if (a !is Mat && b !is Mat) return a * b
        if (a !is Mat || b !is Mat || !a.isVector || !b.isVector || a.rows != b.rows) sizes()
        val r = simplify(sum(a.cells.zip(b.cells) { x, y -> x * y }))
        t.add("dot product", "\\m3x1{a}{b}{c}•\\m3x1{u}{v}{w}=a u+b v+c w", "${s(a)}•${s(b)}=${s(r)}")
        return r
    }

    /** |v| is a length, |A| a determinant. */
    fun bars(a: Expr, t: Trace): Expr = when {
        a !is Mat -> fn(F.ABS, a)
        a.isVector -> simplify(sqrt(sum(a.cells.map { pow(fn(F.ABS, it), Num.TWO) }))).also {
            t.add("length", "\\a{v}=\\s{a^{2}+b^{2}+c^{2}}", "\\a{${s(a)}}=${s(it)}")
        }
        else -> det(a, t)
    }

    fun det(a: Expr, t: Trace): Expr {
        val d = simplify(determinant(square(a)))
        if ((a as Mat).rows > 3) t.add("determinant", "det(A)=a_{11}M_{11}-a_{12}M_{12}+a_{13}M_{13}-…", "det(${s(a)})=${s(d)}")
        else t.add("determinant", if (a.rows == 2) "det(\\m2x2{a}{b}{c}{d})=a d-b c" else "det(\\m3x3{a}{b}{c}{d}{e}{f}{g}{h}{k})=a(e k-f h)-b(d k-f g)+c(d h-e g)", "det(${s(a)})=${s(d)}")
        return d
    }

    fun square(a: Expr): Mat = (a as? Mat)?.takeIf { it.rows == it.cols } ?: throw MathError("NEEDS A SQUARE MATRIX")

    private fun determinant(a: Mat): Expr = if (a.cells.all { it is Num }) numberDeterminant(a) else {
        // Along the first row, then the second... remembering every smaller determinant met on the way.
        val known = HashMap<Int, Expr>()
        fun minor(r: Int, free: Int): Expr = if (r == a.rows) Num.ONE else known.getOrPut(free) {
            val cols = (0 until a.cols).filter { free shr it and 1 == 1 }
            expand(sum(cols.mapIndexedNotNull { i, c ->
                if (isZero(a[r, c])) null else (if (i % 2 == 0) a[r, c] else -a[r, c]) * minor(r + 1, free and (1 shl c).inv())
            }))
        }
        minor(0, (1 shl a.cols) - 1)
    }

    /** Down to a triangle: the product of what is left on the diagonal. */
    private fun numberDeterminant(a: Mat): Num {
        val m = Array(a.rows) { r -> Array(a.cols) { c -> a[r, c] as Num } }
        var d = Num.ONE
        for (c in m.indices) {
            val p = (c until m.size).firstOrNull { !m[it][c].isZero } ?: return Num.ZERO
            if (p != c) { m[c] = m[p].also { m[p] = m[c] }; d = -d }
            d *= m[c][c]
            val k = m[c][c].inverse()
            for (r in c + 1 until m.size) {
                val f = m[r][c] * k
                if (!f.isZero) for (j in c until m.size) m[r][j] = m[r][j] + -(f * m[c][j])
            }
        }
        return d
    }

    fun inverse(a: Mat, t: Trace): Mat {
        val n = square(a).rows
        if (isZero(det(a, t))) throw MathError("NO INVERSE: DETERMINANT IS 0")
        val side = reduceSquare(List(n) { r -> MutableList(2 * n) { c -> if (c < n) a[r, c] else if (r == c - n) Num.ONE else Num.ZERO } }) ?: throw MathError("NO INVERSE")
        val m = Mat.of(n, n) { r, c -> side[r][c + n] }
        if (n == 2) t.add("inverse", "\\m2x2{a}{b}{c}{d}^{-1}=\\f{1}{a d-b c}\\m2x2{d}{-b}{-c}{a}", "${s(a)}^{-1}=${s(m)}")
        else t.add("inverse: clear A down to the identity, doing the same to I beside it", "(A,I)  →  (I,A^{-1})", "${s(a)}^{-1}=${s(m)}")
        return m
    }

    fun transpose(a: Expr): Expr = if (a is Mat) Mat.of(a.cols, a.rows) { r, c -> a[c, r] } else a

    fun trace(a: Expr, t: Trace): Expr {
        val m = square(a)
        return simplify(sum((0 until m.rows).map { m[it, it] })).also { t.add("trace", "tr(\\m2x2{a}{b}{c}{d})=a+d", "tr(${s(a)})=${s(it)}") }
    }

    fun rank(a: Expr, t: Trace): Expr {
        val m = a as? Mat ?: throw MathError("NEEDS A MATRIX")
        val e = echelon(m)
        t.add("clear the columns, count the rows left", null, "${s(m)}  →  ${s(e.table)}", "rank=${e.pivots.size}")
        return Num.of(e.pivots.size.toLong())
    }
}
