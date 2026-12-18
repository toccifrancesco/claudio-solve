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

/** Arithmetic that also knows vectors and matrices, and the vector derivatives. */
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
        if (a !is Mat || a.rows != a.cols) throw MathError("NEEDS A SQUARE MATRIX")
        val d = simplify(minor(a))
        t.add("determinant", if (a.rows == 2) "det(\\m2x2{a}{b}{c}{d})=a d-b c" else "det(\\m3x3{a}{b}{c}{d}{e}{f}{g}{h}{k})=a(e k-f h)-b(d k-f g)+c(d h-e g)", "det(${s(a)})=${s(d)}")
        return d
    }

    private fun minor(a: Mat): Expr = when (a.rows) {
        1 -> a.cells[0]
        2 -> a[0, 0] * a[1, 1] - a[0, 1] * a[1, 0]
        else -> sum((0 until a.cols).filter { !isZero(a[0, it]) }.map { c ->
            val m = minor(Mat.of(a.rows - 1, a.cols - 1) { r, k -> a[r + 1, if (k < c) k else k + 1] })
            (if (c % 2 == 0) a[0, c] else -a[0, c]) * m
        }).let(::expand)
    }

    fun inverse(a: Mat, t: Trace): Mat {
        if (a.rows != a.cols) throw MathError("NEEDS A SQUARE MATRIX")
        val n = a.rows
        if (isZero(det(a, t))) throw MathError("NO INVERSE: DETERMINANT IS 0")
        val columns = (0 until n).map { k ->
            solveSquare(List(n) { r -> MutableList(n + 1) { c -> if (c < n) a[r, c] else if (r == k) Num.ONE else Num.ZERO } }) ?: throw MathError("NO INVERSE")
        }
        val m = Mat.of(n, n) { r, c -> columns[c][r] }
        t.add("inverse", if (n == 2) "\\m2x2{a}{b}{c}{d}^{-1}=\\f{1}{a d-b c}\\m2x2{d}{-b}{-c}{a}" else "A A^{-1}=I", "${s(a)}^{-1}=${s(m)}")
        return m
    }

    fun transpose(a: Expr): Expr = if (a is Mat) Mat.of(a.cols, a.rows) { r, c -> a[c, r] } else a

    // ---- ∇, in Cartesian coordinates ----

    private val axes = listOf("x", "y", "z")
    private fun d(x: String, e: Expr) = "\\d{$x}{${s(e)}}"

    fun gradient(f: Expr, t: Trace): Expr {
        if (f is Mat) throw MathError("GRADIENT NEEDS A SCALAR FIELD")
        val used = if (f.has("z")) axes else axes.take(2)
        val m = Mat.vector(used.map { simplify(diff(f, it)) })
        t.add("gradient", "grad f=\\m3x1{\\d{x}{f}}{\\d{y}{f}}{\\d{z}{f}}", *used.mapIndexed { i, x -> "${d(x, f)}=${s(m.cells[i])}" }.toTypedArray())
        return m
    }

    private fun field(f: Expr): Mat = (f as? Mat)?.takeIf { it.isVector && it.rows in 2..3 } ?: throw MathError("NEEDS A VECTOR FIELD")

    fun divergence(f: Expr, t: Trace): Expr {
        val v = field(f)
        val parts = v.cells.mapIndexed { i, c -> simplify(diff(c, axes[i])) }
        val r = simplify(sum(parts))
        t.add("divergence", "div F=\\d{x}{P}+\\d{y}{Q}+\\d{z}{R}", *v.cells.mapIndexed { i, c -> "${d(axes[i], c)}=${s(parts[i])}" }.toTypedArray(), "div F=${s(r)}")
        return r
    }

    fun curl(f: Expr, t: Trace): Expr {
        val v = field(f)
        val (p, q, r) = v.cells + listOfNotNull(Num.ZERO.takeIf { v.rows == 2 })
        val pairs = listOf(Triple(r, "y", q) to "z", Triple(p, "z", r) to "x", Triple(q, "x", p) to "y")
        val m = Mat.vector(pairs.map { (a, w) -> simplify(diff(a.first, a.second) - diff(a.third, w)) })
        t.add("curl", "curl F=\\m3x1{\\d{y}{R}-\\d{z}{Q}}{\\d{z}{P}-\\d{x}{R}}{\\d{x}{Q}-\\d{y}{P}}",
            *pairs.mapIndexed { i, (a, w) -> "${d(a.second, a.first)}-${d(w, a.third)}=${s(m.cells[i])}" }.toTypedArray())
        return m
    }

    fun laplacian(f: Expr, t: Trace): Expr {
        if (f is Mat) return f.map { laplacian(it, t) }
        val parts = axes.map { simplify(diff(diff(f, it), it)) }
        val r = simplify(sum(parts))
        t.add("laplacian", "lap f=\\d{x}{\\d{x}{f}}+\\d{y}{\\d{y}{f}}+\\d{z}{\\d{z}{f}}", "${parts.joinToString("+") { s(it).let { p -> if (p.startsWith("−")) "($p)" else p } }}=${s(r)}")
        return r
    }
}
