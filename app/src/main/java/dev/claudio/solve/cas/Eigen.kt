package dev.claudio.solve.cas

import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.div
import dev.claudio.solve.math.isConst
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.numeric
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.prod
import dev.claudio.solve.math.split
import dev.claudio.solve.math.sum
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus
import java.math.BigInteger

/** A matrix with its columns cleared, and which columns hold the leading ones. */
class Echelon(val table: Mat, val pivots: List<Int>)

fun echelon(m: Mat): Echelon {
    val rows = List(m.rows) { r -> MutableList(m.cols) { c -> simplify(m[r, c]) } }.toMutableList()
    val pivots = mutableListOf<Int>()
    for (c in 0 until m.cols) {
        val r0 = pivots.size
        // Numbers first: dividing by a letter only holds where it isn't zero.
        val p = (r0 until rows.size).filter { !isZero(rows[it][c]) }.minByOrNull { score(rows[it][c]) + if (rows[it][c].isConst()) 0 else 1000 } ?: continue
        rows[r0] = rows[p].also { rows[p] = rows[r0] }
        val k = rows[r0][c]
        for (j in c until m.cols) rows[r0][j] = simplify(rows[r0][j] / k)
        for (r in rows.indices) if (r != r0) {
            val f = rows[r][c]
            if (isZero(f)) { rows[r][c] = Num.ZERO; continue }
            for (j in c until m.cols) rows[r][j] = if (j == c) Num.ZERO else simplify(rows[r][j] - f * rows[r0][j]).let { if (isZero(it)) Num.ZERO else it }
        }
        pivots += c
        if (pivots.size == rows.size) break
    }
    return Echelon(Mat(m.rows, m.cols, rows.flatten()), pivots)
}

/** An eigenvalue, how many times it counts, and its independent eigenvectors. */
class Eigen(val value: Expr, val approx: Boolean, val times: Int, val vectors: List<Mat>)

fun eigen(a: Mat, t: Trace): List<Eigen> {
    val n = Ops.square(a).rows
    if (n == 1) return listOf(Eigen(a[0, 0], false, 1, listOf(Mat.vector(listOf(Num.ONE)))))
    val name = Letters.fresh(a.symbols(), "λ", "μ", "s")
    val values = Letters.alsoComplex(name, true) { eigenvalues(a, name, t) }
    if (values.any { it.first.approx }) t.add("eigenvectors, worked out in decimals", "(A-λ I)v=0")
    return values.map { (v, times) ->
        val vectors = if (v.approx) looseKernel(a, v.value.numeric(), times) else {
            val e = echelon(minusDiagonal(a, v.value))
            kernel(e).also { ks ->
                t.add("eigenvectors for `$name=${s(v.value)}`".takeIf { v.value is Num && v.value.isReal && v.value.re.isInt } ?: "eigenvectors", "(A-λ I)v=0",
                    "$name=${s(v.value)}", "${s(minusDiagonal(a, v.value))}  →  ${s(e.table)}", ks.joinToString(",  ") { "v=${s(it)}" })
            }
        }
        // A defective or rounded case may come up short, never empty: A−λI has no inverse.
        if (vectors.isEmpty()) throw MathError("NO FORMULA FOUND")
        Eigen(v.value, v.approx, times, vectors)
    }
}

private fun minusDiagonal(a: Mat, v: Expr) = Mat.of(a.rows, a.rows) { r, c -> if (r == c) simplify(a[r, c] - v) else a[r, c] }

/** det(λI−A), lowest power first (Faddeev–LeVerrier). */
private fun characteristic(a: Mat): List<Expr> {
    val n = a.rows
    val c = MutableList<Expr>(n + 1) { Num.ONE }
    var m = Mat.of(n, n) { _, _ -> Num.ZERO }
    for (k in 1..n) {
        val last = m
        m = Mat.of(n, n) { r, j -> simplify(sum((0 until n).map { a[r, it] * last[it, j] }) + if (r == j) c[n - k + 1] else Num.ZERO) }
        val now = m
        c[n - k] = simplify(-sum((0 until n).flatMap { r -> (0 until n).map { a[r, it] * now[it, r] } }) / Num.of(k.toLong()))
    }
    return c
}

private fun eigenvalues(a: Mat, name: String, t: Trace): List<Pair<Root, Int>> {
    val n = a.rows
    val x = Sym(name)
    val c = characteristic(a)
    // det(A−λI), as the books write it.
    val shown = expand(fromCoeffs(c, x) * (if (n % 2 == 0) Num.ONE else Num.MINUS))
    t.add("characteristic polynomial", "det(A-λ I)=0", "det(${s(Mat.of(n, n) { r, k -> if (r == k) a[r, k] - x else a[r, k] })})=${s(shown)}")
    val diagonal = (0 until n).map { a[it, it] }
    if ((0 until n).all { r -> (0 until r).all { isZero(a[r, it]) } } || (0 until n).all { r -> (r + 1 until n).all { isZero(a[r, it]) } }) {
        t.add("a triangular matrix has its eigenvalues on the diagonal", null, diagonal.distinct().joinToString(",  ") { "$name=${s(it)}" })
        return tally(diagonal.map { Root(simplify(it)) })
    }
    val p = Poly.of(fromCoeffs(c, x), name)
    if (p != null) {
        val factors = p.factor().second
        val roots = solveEquation(shown, Num.ZERO, name, t).roots
        // Every root belongs to the factor it makes vanish, and counts as often as that factor.
        return roots.map { r ->
            val z = r.value.numeric()
            r to factors.minBy { (q, _) -> q.c.foldRight(Cx.ZERO) { k, acc -> acc * z + Cx(k.toDouble()) }.mod / q.c.sumOf { Math.abs(it.toDouble()) } }.second
        }
    }
    // Letters or roots among the entries: try the values that often work, divide them out, solve what is left.
    val sums = (0 until n).map { r -> simplify(sum((0 until n).map { a[r, it] })) }
    val guesses = (listOf<Expr>(Num.ZERO) + diagonal + (if (sums.all { isZero(it - sums[0]) }) listOf(sums[0]) else emptyList()) +
        (0 until n).flatMap { r -> (0 until n).filter { it != r }.flatMap { k -> listOf(simplify(a[r, r] - a[r, k]), simplify(a[r, r] + a[r, k])) } }).distinct()
    var rest = c
    val found = mutableListOf<Root>()
    while (rest.size > 3) {
        val g = guesses.firstOrNull { isZero(fromCoeffs(rest, it).let(::expand)) } ?: break
        // Synthetic division by λ−g.
        val q = MutableList<Expr>(rest.size - 1) { Num.ZERO }
        var carry: Expr = Num.ZERO
        for (k in rest.indices.reversed().toList().dropLast(1)) { carry = simplify(rest[k] + g * carry); q[k - 1] = carry }
        found += Root(g)
        rest = q
    }
    if (found.isNotEmpty()) t.add("factor", null, found.joinToString("") { "($name-(${s(it.value)}))" } + "(${s(fromCoeffs(rest, x))})=0")
    val last = solveEquation(fromCoeffs(rest, x), Num.ZERO, name, t).roots
    if (last.isEmpty()) throw MathError("NO FORMULA FOUND")
    if (last.any { it.approx }) return tally(found) + cluster(last, rest.size - 1)
    // A lone root of the last quadratic is a double one.
    return tally(found + last + if (last.size < rest.size - 1) List(rest.size - 1 - last.size) { last[0] } else emptyList())
}

private fun tally(roots: List<Root>): List<Pair<Root, Int>> {
    val out = mutableListOf<Pair<Root, Int>>()
    for (r in roots) {
        val i = out.indexOfFirst { isZero(it.first.value - r.value) }
        if (i < 0) out += r to 1 else out[i] = out[i].first to out[i].second + 1
    }
    return out
}

/** Iteration smears a multiple root into a tight ring around it: take the middle. */
private fun cluster(roots: List<Root>, degree: Int): List<Pair<Root, Int>> {
    val rings = mutableListOf<MutableList<Cx>>()
    for (z in roots.map { it.value.numeric() }) {
        rings.firstOrNull { (it[0] - z).mod < 1e-4 * (1 + z.mod) }?.add(z) ?: rings.add(mutableListOf(z))
    }
    return rings.map { r ->
        val mean = r.reduce(Cx::plus) / Cx(r.size.toDouble())
        Root(approximate(if (Math.abs(mean.im) < 1e-9) Cx(mean.re) else mean), approx = true) to if (rings.size == 1) degree else r.size
    }
}

/** One vector per free column, with whole numbers where that is possible. */
private fun kernel(e: Echelon): List<Mat> {
    val n = e.table.cols
    return (0 until n).filter { it !in e.pivots }.map { free ->
        tidy(List(n) { c ->
            val r = e.pivots.indexOf(c)
            if (c == free) Num.ONE else if (r < 0) Num.ZERO else simplify(-e.table[r, free])
        })
    }
}

/** (1/2, 3/4, 1) → (2, 3, 4); any multiple of an eigenvector is one too. */
private fun tidy(v: List<Expr>): Mat {
    var out = v
    if (v.any { !it.isConst() }) {
        val bottom = v.map { together(it).second }.distinct().filter { it !is Num }
        if (bottom.isNotEmpty()) out = out.map { simplify(it * prod(bottom)) }
    }
    fun parts(e: Expr): List<Rat> = ((e as? dev.claudio.solve.math.Sum)?.terms ?: listOf(e)).flatMap { t -> t.split().first.let { listOf(it.re, it.im) } }.filter { !it.isZero }
    val ks = out.flatMap(::parts)
    if (ks.isEmpty()) return Mat.vector(out)
    val k = Rat.of(ks.fold(BigInteger.ONE) { l, q -> l / l.gcd(q.d) * q.d }, ks.fold(BigInteger.ZERO) { g, q -> g.gcd(q.n) })
    return Mat.vector(out.map { simplify(it * Num(k)) })
}

/** The same in floating point, for eigenvalues that are only a number; the largest component becomes 1. */
private fun looseKernel(a: Mat, z: Cx, most: Int): List<Mat> {
    val n = a.rows
    val m = Array(n) { r -> Array(n) { c -> a[r, c].numeric() - if (r == c) z else Cx.ZERO } }
    val size = m.maxOf { r -> r.maxOf { it.mod } }.coerceAtLeast(1e-300)
    val order = (0 until n).toMutableList()
    var rank = 0
    while (rank < n) {
        // Full pivoting, so what is left at the end is all rounding.
        val (r, c) = (rank until n).flatMap { r -> (rank until n).map { r to it } }.maxBy { (r, c) -> m[r][order[c]].mod }
        if (m[r][order[c]].mod < 1e-7 * size || n - rank <= 1) break
        m[rank] = m[r].also { m[r] = m[rank] }
        order[rank] = order[c].also { order[c] = order[rank] }
        val k = m[rank][order[rank]]
        for (i in 0 until n) if (i != rank) {
            val f = m[i][order[rank]] / k
            for (j in 0 until n) m[i][j] = m[i][j] - f * m[rank][j]
        }
        rank++
    }
    return (rank until n).take(most).map { free ->
        val v = Array(n) { Cx.ZERO }
        v[order[free]] = Cx.ONE
        for (r in 0 until rank) v[order[r]] = -(m[r][order[free]] / m[r][order[r]])
        val top = v.maxBy { it.mod }
        Mat.vector(v.map { x -> (x / top).let { approximate(Cx(if (Math.abs(it.re) < 1e-13) 0.0 else it.re, if (Math.abs(it.im) < 1e-13) 0.0 else it.im)) } })
    }
}
