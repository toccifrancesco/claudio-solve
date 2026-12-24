package dev.claudio.solve.math

import java.math.BigInteger

/**
 * An exact expression. Nodes are only built through [sum], [prod], [pow], [fn] and [log], which keep
 * them in one canonical form, so two equal expressions have the same [key].
 */
sealed class Expr {
    abstract val key: String
    override fun equals(other: Any?) = other is Expr && key == other.key
    override fun hashCode() = key.hashCode()
    override fun toString() = key
}

/** Exact complex number with rational parts. */
class Num(val re: Rat, val im: Rat = Rat.ZERO) : Expr() {
    override val key = if (im.isZero) "$re" else "($re,$im)"
    val isReal get() = im.isZero
    val isZero get() = re.isZero && im.isZero
    val isOne get() = im.isZero && re.isOne

    operator fun plus(o: Num) = Num(re + o.re, im + o.im)
    operator fun times(o: Num) =
        if (isReal && o.isReal) Num(re * o.re) else Num(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun unaryMinus() = Num(-re, -im)
    fun inverse(): Num {
        val m = re * re + im * im
        return Num(re / m, -im / m)
    }
    fun pow(k: Int): Num {
        if (isReal) return Num(re.pow(k))
        var base = if (k < 0) inverse() else this
        var e = kotlin.math.abs(k)
        var out = ONE
        while (e > 0) {
            if (e and 1 == 1) out *= base
            base *= base
            e = e shr 1
        }
        return out
    }

    companion object {
        val ZERO = Num(Rat.ZERO)
        val ONE = Num(Rat.ONE)
        val TWO = Num(Rat.of(2))
        val MINUS = Num(Rat.of(-1))
        val HALF = Num(Rat.HALF)
        val I = Num(Rat.ZERO, Rat.ONE)
        fun of(n: Long, d: Long = 1) = Num(Rat.of(n, d))
    }
}

/** A variable. [positive] is set on ones introduced by a substitution, [whole] on the "any whole number" of periodic solutions. */
class Sym(val name: String, val positive: Boolean = false, val whole: Boolean = false) : Expr() {
    override val key = name
    /** False for a letter declared complex. */
    val real = !Letters.isComplex(name)
}
data object Pi : Expr() { override val key = "pi"; override fun toString() = key }
data object E : Expr() { override val key = "e"; override fun toString() = key }
class Sum internal constructor(val terms: List<Expr>) : Expr() { override val key = terms.joinToString("+", "(", ")") { it.key } }
class Prod internal constructor(val factors: List<Expr>) : Expr() { override val key = factors.joinToString("*", "[", "]") { it.key } }
class Pow internal constructor(val base: Expr, val exp: Expr) : Expr() { override val key = "{${base.key}^${exp.key}}" }
class Fn internal constructor(val f: F, val arg: Expr) : Expr() { override val key = "${f.label}<${arg.key}>" }

/** Vectors (one column) and matrices, row by row. Only [Ops] knows how to combine them. */
class Mat(val rows: Int, val cols: Int, val cells: List<Expr>) : Expr() {
    override val key = cells.joinToString(",", "<$rows:$cols|", ">") { it.key }
    val isVector get() = cols == 1
    operator fun get(r: Int, c: Int) = cells[r * cols + c]
    fun map(f: (Expr) -> Expr) = Mat(rows, cols, cells.map(f))

    companion object {
        fun of(rows: Int, cols: Int, f: (Int, Int) -> Expr) = Mat(rows, cols, List(rows * cols) { f(it / cols, it % cols) })
        fun vector(v: List<Expr>) = Mat(v.size, 1, v)
    }
}

/** Keeps symbolic work from running forever: past the deadline, building an expression fails. */
object Budget {
    private val deadline = ThreadLocal<Long>()
    fun <T> within(ms: Long, f: () -> T): T {
        deadline.set(System.nanoTime() + ms * 1_000_000)
        try { return f() } finally { deadline.remove() }
    }
    fun check() {
        val d = deadline.get() ?: return
        if (System.nanoTime() > d) throw OutOfTime()
    }
}
class OutOfTime : MathError("TOO COMPLEX")

enum class F(val label: String, val odd: Boolean = false, val even: Boolean = false) {
    SIN("sin", odd = true), COS("cos", even = true), TAN("tan", odd = true),
    ASIN("asin", odd = true), ACOS("acos"), ATAN("atan", odd = true),
    SINH("sinh", odd = true), COSH("cosh", even = true), TANH("tanh", odd = true),
    ASINH("asinh", odd = true), ACOSH("acosh"), ATANH("atanh", odd = true),
    LN("ln"), ABS("abs", even = true), RE("re"), IM("im"), ARG("arg"), CONJ("conj"), FACT("fact"),
    /** The unit step, the impulse and the impulse's derivatives. */
    STEP("step"), DELTA("delta", even = true), DELTA1("delta1", odd = true), DELTA2("delta2", even = true),
}

operator fun Expr.plus(o: Expr) = sum(listOf(this, o))
operator fun Expr.minus(o: Expr) = sum(listOf(this, prod(listOf(Num.MINUS, o))))
operator fun Expr.times(o: Expr) = prod(listOf(this, o))
operator fun Expr.div(o: Expr) = prod(listOf(this, pow(o, Num.MINUS)))
operator fun Expr.unaryMinus() = prod(listOf(Num.MINUS, this))
fun sqrt(e: Expr) = pow(e, Num.HALF)

fun Expr.isConst(): Boolean = when (this) {
    is Num, Pi, E -> true
    is Sym -> false
    is Sum -> terms.all { it.isConst() }
    is Prod -> factors.all { it.isConst() }
    is Pow -> base.isConst() && exp.isConst()
    is Fn -> arg.isConst()
    is Mat -> cells.all { it.isConst() }
}

/** Built only from numbers and roots of numbers. */
private fun Expr.isAlgebraic(): Boolean = when (this) {
    is Num -> true
    is Sum -> terms.all { it.isAlgebraic() }
    is Prod -> factors.all { it.isAlgebraic() }
    is Pow -> base.isAlgebraic() && exp is Num
    else -> false
}

/** Number in front, and what it multiplies. */
fun Expr.split(): Pair<Num, Expr> = when {
    this is Num -> this to Num.ONE
    this is Prod && factors[0] is Num ->
        (factors[0] as Num) to (if (factors.size == 2) factors[1] else Prod(factors.drop(1)))
    else -> Num.ONE to this
}

// ---- sums ----

fun sum(terms: List<Expr>): Expr {
    Budget.check()
    var c = Num.ZERO
    val acc = LinkedHashMap<Expr, Num>()
    fun add(t: Expr) {
        when (t) {
            is Num -> c += t
            is Sum -> t.terms.forEach(::add)
            else -> {
                val (k, rest) = t.split()
                acc[rest] = (acc[rest] ?: Num.ZERO) + k
            }
        }
    }
    terms.forEach(::add)
    val out = acc.filter { !it.value.isZero }.map { (rest, k) -> scaled(k, rest) }.sortedBy { it.key }.toMutableList()
    if (!c.isZero) out.add(0, c)
    return when (out.size) {
        0 -> Num.ZERO
        1 -> out[0]
        else -> Sum(out)
    }
}

/** k·rest where rest has no number in front of it. */
private fun scaled(k: Num, rest: Expr): Expr = when {
    k.isZero -> Num.ZERO
    k.isOne -> rest
    rest is Num -> k * rest
    rest is Prod -> Prod(listOf<Expr>(k) + rest.factors)
    rest is Sum -> sum(rest.terms.map { t -> t.split().let { (a, r) -> scaled(k * a, r) } })
    else -> Prod(listOf(k, rest))
}

/** A sum as (common rational factor, what's left), so 2x+2 and x+1 are seen as the same base. */
private fun Sum.primitive(): Pair<Num, Expr> {
    val ks = terms.map { it.split().first }
    if (ks.any { !it.isReal }) return Num.ONE to this
    val n = ks.fold(BigInteger.ZERO) { g, k -> g.gcd(k.re.n) }
    val d = ks.fold(BigInteger.ONE) { l, k -> l / l.gcd(k.re.d) * k.re.d }
    var g = Rat.of(n, d)
    if (!isConst() && ks.last().re.sign < 0) g = -g
    return if (g.isOne) Num.ONE to this else Num(g) to scaled(Num(g.inverse()), this)
}

// ---- products ----

private const val MAX_EXPANSION = 200

fun prod(factors: List<Expr>): Expr = prod(factors, 0)

private fun prod(factors: List<Expr>, depth: Int): Expr {
    Budget.check()
    var c = Num.ONE
    val bases = LinkedHashMap<Expr, MutableList<Expr>>()
    fun add(f: Expr) {
        when (f) {
            is Num -> c *= f
            is Prod -> f.factors.forEach(::add)
            is Pow -> bases.getOrPut(f.base) { mutableListOf() } += f.exp
            else -> bases.getOrPut(f) { mutableListOf() } += Num.ONE
        }
    }
    factors.forEach(::add)
    if (c.isZero) return Num.ZERO
    if (bases.size > 1 || bases.values.any { it.size > 1 }) {
        // Bring sums to primitive form first, so equal bases meet.
        bases.keys.filterIsInstance<Sum>().forEach { s ->
            val (g, p) = s.primitive()
            val es = bases.getValue(s)
            if (!g.isOne && es.all { it is Num && it.isReal && it.re.isInt }) {
                bases.remove(s)
                es.forEach { e -> c *= g.pow((e as Num).re.intOrNull() ?: throw MathError("TOO LARGE")) }
                bases.getOrPut(p) { mutableListOf() } += es
            }
        }
    }
    if (bases.values.any { it.size > 1 } && depth < 12) {
        return prod(bases.map { (b, es) -> if (es.size == 1) rawPow(b, es[0]) else pow(b, sum(es)) } + c, depth + 1)
    }
    mirrored(bases)?.let { return prod(it + c, depth + 1) }
    val list = bases.map { (b, es) -> rawPow(b, es[0]) }
    if (list.isEmpty()) return c

    val sums = list.filterIsInstance<Sum>()
    if (sums.isNotEmpty() && list.all { it.isConst() } && (sums.size > 1 || (list.size > 1 && list.all { it.isAlgebraic() }))) {
        if (sums.fold(1) { n, s -> n * s.terms.size } <= MAX_EXPANSION) {
            val others = list.filter { it !is Sum } + c
            return sums.fold(listOf<Expr>(Num.ONE)) { acc, s -> acc.flatMap { a -> s.terms.map { prod(listOf(a, it)) } } }
                .let { ts -> sum(ts.map { prod(others + it) }) }
        }
    }
    if (list.size == 1) return scaled(c, list[0])
    val sorted = list.sortedBy { it.key }
    return Prod(if (c.isOne) sorted else listOf<Expr>(c) + sorted)
}

/** z·conj(z) = |z|², and |z|²/z = conj(z). */
private fun mirrored(bases: Map<Expr, List<Expr>>): List<Expr>? {
    fun whole(b: Expr) = (bases[b]?.singleOrNull() as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
    fun rest(vararg gone: Expr) = bases.filter { it.key !in gone }.map { (b, es) -> rawPow(b, es[0]) }
    for (b in bases.keys) {
        if (b !is Fn || b.f != F.CONJ && b.f != F.ABS) continue
        val z = b.arg
        if (b.f == F.CONJ) {
            val m = whole(b) ?: continue
            val n = whole(z) ?: continue
            if (m > 0 != n > 0) continue
            val k = if (m > 0) minOf(m, n) else maxOf(m, n)
            return rest(b, z) + pow(b, Num.of((m - k).toLong())) + pow(z, Num.of((n - k).toLong())) + pow(fn(F.ABS, z), Num.of(2L * k))
        }
        val m = whole(b)?.takeIf { it >= 2 } ?: continue
        val other = Fn(F.CONJ, z)
        for ((w, twin) in listOf(z to other, other to z)) {
            val n = whole(w)?.takeIf { it < 0 } ?: continue
            val k = minOf(m / 2, -n)
            return rest(b, w) + pow(b, Num.of(m - 2L * k)) + pow(w, Num.of((n + k).toLong())) + pow(twin, Num.of(k.toLong()))
        }
    }
    return null
}

private fun rawPow(b: Expr, e: Expr): Expr = if (e is Num && e.isOne) b else Pow(b, e)

// ---- powers ----

private const val MAX_BITS = 12_000

fun pow(b: Expr, e: Expr): Expr {
    Budget.check()
    if (e is Num) {
        if (e.isZero) return if (b is Num && b.isZero) throw MathError("0^0 IS UNDEFINED") else Num.ONE
        if (e.isOne) return b
    }
    if (b is Num) {
        if (b.isZero) {
            if (e !is Num) {
                // 0^(1/π) is 0 as well.
                val v = if (e.isConst()) try { e.numeric() } catch (_: MathError) { null } else null
                return if (v != null && v.im == 0.0 && v.re > 1e-12) Num.ZERO else Pow(b, e)
            }
            if (e.re.sign > 0) return Num.ZERO
            throw MathError("DIVISION BY ZERO")
        }
        if (b.isOne) return Num.ONE
        if (e is Num && e.isReal) return numPow(b, e.re)
        // 4^x is 2^(2x), so powers of the same number recognise each other.
        if (b.isReal && b.re.isInt && b.re > Rat.ONE) {
            val f = Ints.factor(b.re.n)
            val g = f.fold(0) { a, (_, k) -> java.math.BigInteger.valueOf(a.toLong()).gcd(BigInteger.valueOf(k.toLong())).toInt() }
            if (g > 1) return pow(Num(Rat.of(f.fold(BigInteger.ONE) { a, (p, k) -> a * p.pow(k / g) }, BigInteger.ONE)), e * Num.of(g.toLong()))
        }
    }
    if (b == Num.MINUS) parity(e)?.let { return it }
    val k = (e as? Num)?.takeIf { it.isReal }?.re
    val whole = k?.isInt == true
    when (b) {
        is Fn -> if (b.f == F.ABS && whole && !k!!.n.testBit(0) && b.arg.isRealExpr()) return pow(b.arg, e)
            else if (b.f == F.STEP && k != null && k.sign > 0) return b
        E -> { fullTurns(e)?.let { return it }; euler(e)?.let { return it } }
        is Pow -> {
            if (whole) return pow(b.base, b.exp * e)
            val inner = (b.exp as? Num)?.takeIf { it.isReal }?.re
            if (b.base.isPositive() && b.exp.isRealExpr()) return pow(b.base, b.exp * e)
            if (inner != null && inner.isInt && !inner.n.testBit(0) && k != null && b.base.isRealExpr())
                return pow(fn(F.ABS, b.base), b.exp * e)
        }
        is Prod -> {
            if (whole) return prod(b.factors.map { pow(it, e) })
            val (pos, rest) = b.factors.partition { it.isPositive() }
            if (pos.isNotEmpty()) return prod(pos.map { pow(it, e) } + pow(prod(rest), e))
        }
        is Sum -> if (whole) {
            val n = k!!.intOrNull() ?: return Pow(b, e)
            if (b.isConst() && b.isAlgebraic()) {
                if (n in 2..12 && b.terms.size <= 6) return (2..n).fold(b as Expr) { acc, _ ->
                    // Term by term: multiplying the sums as such would fold them back into this power.
                    sum((if (acc is Sum) acc.terms else listOf(acc)).flatMap { x -> b.terms.map { prod(listOf(x, it)) } })
                }
                if (n < 0) conjugateInverse(b)?.let { inv -> return pow(inv, Num(Rat.of(-n.toLong()))) }
            }
            val (g, p) = b.primitive()
            if (!g.isOne) return prod(listOf(g.pow(n), Pow(p, e)))
        }
        else -> {}
    }
    return Pow(b, e)
}

/** (−1)^(2k+1) = −1 for a whole k: only odd multiples count. */
private fun parity(e: Expr): Expr? {
    val odd = ArrayList<Expr>()
    var sign = Num.ONE
    for (t in (e as? Sum)?.terms ?: listOf(e)) {
        val (k, r) = t.split()
        if (!k.isReal || !k.re.isInt || !(r is Sym && r.whole || r is Num)) return null
        if (!k.re.n.testBit(0)) continue
        if (r is Sym) odd += Pow(Num.MINUS, r) else sign = -sign
    }
    return if (odd.size == 1 && sign.isOne) odd[0] else prod(odd + sign)
}

/** e^(a+iπk) = (−1)^k·e^a for a whole k; null when there is no such part. */
private fun fullTurns(e: Expr): Expr? {
    var turns: Expr = Num.ZERO
    val rest = ArrayList<Expr>()
    for (t in (e as? Sum)?.terms ?: listOf(e)) {
        val (k, r) = t.split()
        val w = (r as? Prod)?.factors?.takeIf { it.size == 2 && Pi in it }?.firstOrNull { it is Sym && it.whole }
        if (w != null && !k.isReal && k.re.isZero && k.im.isInt) turns += Num(k.im) * w else rest += t
    }
    if (turns is Num) return null
    return pow(Num.MINUS, turns) * pow(E, sum(rest))
}

/** sin(a+πk) = (−1)^k·sin(a) for a whole k; null when there is no such part. */
private fun halfTurns(f: F, a: Expr): Expr? {
    var turns: Expr = Num.ZERO
    val rest = ArrayList<Expr>()
    for (t in (a as? Sum)?.terms ?: listOf(a)) {
        val (k, r) = t.split()
        val w = (r as? Prod)?.factors?.takeIf { it.size == 2 && Pi in it }?.firstOrNull { it is Sym && it.whole }
        if (w != null && k.isReal && k.re.isInt) turns += k * w else rest += t
    }
    if (turns is Num) return null
    val v = fn(f, sum(rest))
    return if (f == F.TAN) v else pow(Num.MINUS, turns) * v
}

/** 1/(a+b) = (a-b)/(a²-b²) when that clears the roots from the denominator. */
private fun conjugateInverse(s: Sum): Expr? {
    if (s.terms.size != 2) return null
    val (a, b) = s.terms
    val d = a * a - b * b
    if (d !is Num) return null
    if (d.isZero) throw MathError("DIVISION BY ZERO")
    return prod(listOf(d.inverse(), a - b))
}

private fun numPow(b: Num, e: Rat): Expr {
    if (e.isInt) {
        val k = e.intOrNull() ?: return if (b == Num.MINUS) (if (e.n.testBit(0)) b else Num.ONE) else Pow(b, Num(e))
        val bits = maxOf(b.re.n.bitLength(), b.re.d.bitLength(), b.im.n.bitLength(), b.im.d.bitLength())
        if (bits.toLong() * kotlin.math.abs(k.toLong()) > MAX_BITS && b != Num.MINUS) return Pow(b, Num(e))
        return b.pow(k)
    }
    if (!b.isReal) {
        if (e == Rat.HALF) gaussSqrt(b)?.let { return it }
        return Pow(b, Num(e))
    }
    if (b.re.sign < 0) {
        val a = Num(e) * Pi
        val turn = if (e == Rat.HALF) Num.I else fn(F.COS, a) + Num.I * fn(F.SIN, a)
        return prod(listOf(numPow(-b, e), turn))
    }
    // Positive rational: pull every whole power out of the root, leave primes under it.
    val whole = e.floor()
    if (whole.bitLength() > 20) return Pow(b, Num(e))
    if (maxOf(b.re.n.bitLength(), b.re.d.bitLength()) > 400) return Pow(b, Num(e))
    var out = Num.ONE
    val roots = mutableListOf<Expr>()
    fun take(p: BigInteger, k: Rat) {
        val fl = k.floor()
        out *= Num(Rat.of(p, BigInteger.ONE).pow(fl.toInt()))
        val rest = k - Rat.of(fl, BigInteger.ONE)
        if (!rest.isZero) roots += Pow(Num(Rat.of(p, BigInteger.ONE)), Num(rest))
    }
    val exps = (Ints.factor(b.re.n) + Ints.factor(b.re.d).map { (p, k) -> p to -k }).map { (p, k) -> p to Rat.of(k.toLong()) * e }
    if (exps.sumOf { (p, k) -> p.bitLength().toLong() * k.abs().floor().toLong() } > MAX_BITS) return Pow(b, Num(e))
    exps.forEach { (p, k) -> take(p, k) }
    return if (roots.isEmpty()) out else if (roots.size == 1) scaled(out, roots[0])
    else roots.sortedBy { it.key }.let { Prod(if (out.isOne) it else listOf<Expr>(out) + it) }
}

/** Square root of a+bi when its modulus is rational. */
private fun gaussSqrt(z: Num): Expr? {
    val m = numPow(Num(z.re * z.re + z.im * z.im), Rat.HALF) as? Num ?: return null
    val a = sqrt(Num((m.re + z.re) * Rat.HALF))
    val b = sqrt(Num((m.re - z.re) * Rat.HALF))
    return a + (if (z.im.sign < 0) -Num.I else Num.I) * b
}

/** e^x when it has a better form: logs cancel, and imaginary multiples of π become a+bi. */
private fun euler(x: Expr): Expr? {
    if (x is Fn && x.f == F.LN) return x.arg
    if (x is Prod) {
        val (k, rest) = x.split()
        if (rest is Fn && rest.f == F.LN) return pow(rest.arg, k)
        if (rest == Pi && k.re.isZero) {
            val a = Num(k.im) * Pi
            return fn(F.COS, a) + Num.I * fn(F.SIN, a)
        }
    }
    if (x is Sum) {
        val (special, plain) = x.terms.partition { euler(it) != null }
        if (special.isNotEmpty()) return prod(special.map { euler(it)!! } + pow(E, sum(plain)))
    }
    return null
}

// ---- what we know about signs ----

/** A complex letter shows through, not wrapped in Re, Im, | | or arg, which make it real. */
fun Expr.isComplexLettered(): Boolean = when (this) {
    is Sym -> !real
    is Num, Pi, E -> false
    is Sum -> terms.any { it.isComplexLettered() }
    is Prod -> factors.any { it.isComplexLettered() }
    is Pow -> base.isComplexLettered() || exp.isComplexLettered()
    is Fn -> f !in REAL_VALUED && arg.isComplexLettered()
    is Mat -> cells.any { it.isComplexLettered() }
}
val REAL_VALUED = setOf(F.ABS, F.RE, F.IM, F.ARG)

fun Expr.isRealExpr(): Boolean = when (this) {
    is Num -> isReal
    is Sym -> real
    Pi, E -> true
    is Sum -> terms.all { it.isRealExpr() }
    is Prod -> factors.all { it.isRealExpr() }
    is Pow -> base.isRealExpr() && ((exp is Num && exp.isReal && exp.re.isInt) || exp is Sym && exp.whole || (base.isPositive() && exp.isRealExpr()) ||
        exp is Num && exp.isReal && exp.re.sign > 0 && !base.isConst() && base.isNonNegative())
    is Fn -> when (f) {
        F.ABS, F.RE, F.IM, F.ARG -> true
        F.LN -> arg.isPositive()
        F.ASIN, F.ACOS, F.ATANH -> arg.isConst() && arg.isRealExpr() && kotlin.math.abs(arg.numeric().re) <= 1
        F.ACOSH -> arg.isConst() && arg.isRealExpr() && arg.numeric().re >= 1
        else -> arg.isRealExpr()
    }
    is Mat -> false
}

fun Expr.isPositive(): Boolean = when (this) {
    is Num -> isReal && re.sign > 0
    Pi, E -> true
    is Sym -> positive
    is Pow -> if (base.isPositive()) exp.isRealExpr() else isConst() && constSign() > 0
    is Mat -> false
    else -> if (isConst()) constSign() > 0 else when (this) {
        is Sum -> terms.all { it.isNonNegative() } && terms.any { it.isPositive() }
        is Prod -> factors.all { it.isPositive() }
        is Fn -> f == F.COSH && arg.isRealExpr()
        else -> false
    }
}

fun Expr.isNonNegative(): Boolean = isPositive() || when (this) {
    is Num -> isZero
    is Sum -> !isConst() && terms.all { it.isNonNegative() }
    is Pow -> exp is Num && exp.isReal && exp.re.isInt && !exp.re.n.testBit(0) && base.isRealExpr()
    is Prod -> factors.all { it.isNonNegative() }
    is Fn -> f == F.ABS || f == F.STEP
    else -> false
}

/** Sign of a real constant, 0 when unknown or not real. */
private fun Expr.constSign(): Int {
    if (!isRealExpr()) return 0
    val v = runCatching { numeric() }.getOrNull() ?: return 0
    return if (v.re > 1e-12) 1 else if (v.re < -1e-12) -1 else 0
}

/** Real and imaginary part, when they can be told apart exactly. */
fun Expr.parts(): Pair<Expr, Expr>? {
    if (this is Num) return Num(re) to Num(im)
    if (isRealExpr()) return this to Num.ZERO
    return when (this) {
        is Sum -> terms.map { it.parts() ?: return null }.let { ps -> sum(ps.map { it.first }) to sum(ps.map { it.second }) }
        is Prod -> factors.map { it.parts() ?: return null }.reduce { (a, b), (c, d) -> (a * c - b * d) to (a * d + b * c) }
        is Pow -> {
            val n = (exp as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
            if (base == E) exp.parts()?.let { (p, q) -> pow(E, p).let { r -> r * fn(F.COS, q) to r * fn(F.SIN, q) } }
            else if (n != null && (n in 2..8 || n in -8..-1 && !isConst())) base.parts()?.let { (x, y) ->
                // 1/(x+iy) = (x−iy)/(x²+y²)
                val m = x * x + y * y
                val p = if (n > 0) x to y else x / m to -(y / m)
                (2..kotlin.math.abs(n)).fold(p) { (a, b), _ -> (a * p.first - b * p.second) to (a * p.second + b * p.first) }
            } else null
        }
        is Sym -> Fn(F.RE, this) to Fn(F.IM, this)
        is Fn -> if (isConst()) null else arg.parts()?.let { (x, y) ->
            when (f) {
                F.CONJ -> x to -y
                F.SIN -> fn(F.SIN, x) * fn(F.COSH, y) to fn(F.COS, x) * fn(F.SINH, y)
                F.COS -> fn(F.COS, x) * fn(F.COSH, y) to -(fn(F.SIN, x) * fn(F.SINH, y))
                F.SINH -> fn(F.SINH, x) * fn(F.COS, y) to fn(F.COSH, x) * fn(F.SIN, y)
                F.COSH -> fn(F.COSH, x) * fn(F.COS, y) to fn(F.SINH, x) * fn(F.SIN, y)
                F.LN -> if (arg.isComplexLettered()) fn(F.LN, fn(F.ABS, arg)) to fn(F.ARG, arg) else null
                else -> null
            }
        }
        else -> null
    }
}

// ---- functions ----

fun fn(f: F, a: Expr): Expr {
    if (f.odd || f.even) {
        val (k, _) = a.split()
        val negative = k.isReal && k.re.sign < 0 && a !is Sum ||
            a is Sum && a.terms.all { t -> t.split().first.let { it.isReal && it.re.sign < 0 } }
        if (negative) return if (f.odd) -fn(f, -a) else fn(f, -a)
    }
    if (f == F.SIN || f == F.COS || f == F.TAN) halfTurns(f, a)?.let { return it }
    exact(f, a)?.let { return it }
    return Fn(f, a)
}

private fun exact(f: F, a: Expr): Expr? {
    val zero = a is Num && a.isZero
    val one = a is Num && a.isOne
    return when (f) {
        F.SIN -> a.turns()?.let { sinPi(it) } ?: inverseOf(a, F.ASIN)
        F.COS -> a.turns()?.let { sinPi(it + Rat.HALF) } ?: inverseOf(a, F.ACOS)
        F.TAN -> a.turns()?.let { q ->
            val c = sinPi(q + Rat.HALF)
            if (c is Num && c.isZero) throw MathError("TAN IS UNDEFINED HERE")
            val s = sinPi(q)
            if (c != null && s != null) s / c else null
        } ?: inverseOf(a, F.ATAN)
        F.ASIN -> arcTable(a)?.let { Num(it) * Pi }
        F.ACOS -> {
            val (k, _) = a.split()
            if (k.isReal && k.re.sign < 0 && a !is Sum) arcTable(-a)?.let { Num(Rat.HALF + it) * Pi }
            else arcTable(a)?.let { Num(Rat.HALF - it) * Pi }
        }
        F.ATAN -> ATANS.firstOrNull { it.first == a }?.let { Num(it.second) * Pi }
        F.SINH -> if (zero) Num.ZERO else inverseOf(a, F.ASINH)
        F.COSH -> if (zero) Num.ONE else inverseOf(a, F.ACOSH)
        F.TANH -> if (zero) Num.ZERO else inverseOf(a, F.ATANH)
        F.ASINH -> if (zero) Num.ZERO else null
        F.ACOSH -> if (one) Num.ZERO else if (zero) Num.I * Pi * Num.HALF else null
        F.ATANH -> if (zero) Num.ZERO else if (one) throw MathError("ATANH(1) IS INFINITE") else null
        F.LN -> ln(a)
        F.ABS -> when {
            a.isPositive() -> a
            a is Pow && a.base == Num.MINUS && a.exp.isRealExpr() -> Num.ONE
            a.isConst() && a.isRealExpr() -> if (a.constSign() < 0) -a else null
            a.isNonNegative() -> a
            a is Prod && a.isRealExpr() && a.factors.any { it.isNonNegative() } ->
                a.factors.partition { it.isNonNegative() }.let { (p, r) -> prod(p + fn(F.ABS, prod(r))) }
            a.isRealExpr() -> null
            a.isConst() -> a.parts()?.let { (x, y) -> sqrt(x * x + y * y) }
            else -> size(a)
        }
        F.RE -> a.parts()?.first
        F.IM -> a.parts()?.second
        F.CONJ -> if (a.isConst()) a.parts()?.let { (x, y) -> x - Num.I * y } else mirror(a)
        F.ARG -> if (a.isComplexLettered()) null else a.parts()?.let { (x, y) -> angle(x, y) }
        F.FACT -> (a as? Num)?.takeIf { it.isReal && it.re.isInt }?.let { n ->
            if (n.re.sign < 0) throw MathError("FACTORIAL OF A NEGATIVE")
            val k = n.re.intOrNull()
            if (k != null && k <= 1000) Num(Rat.of((2..k).fold(BigInteger.ONE) { p, i -> p * BigInteger.valueOf(i.toLong()) }, BigInteger.ONE))
            else null
        }
        F.STEP -> if (a.isConst()) (if (zero) Num.HALF else when (a.constSign()) { 1 -> Num.ONE; -1 -> Num.ZERO; else -> null })
            else narrowed(a)?.let { (k, r) -> if (k.re.sign > 0) Fn(F.STEP, r) else null }
        F.DELTA, F.DELTA1, F.DELTA2 -> when {
            zero -> throw MathError("δ(0) IS INFINITE")
            a.isConst() -> if (a.constSign() != 0) Num.ZERO else null
            // δ(kt) = δ(t)/|k|, and one more k for every derivative.
            else -> narrowed(a)?.let { (k, r) -> Num(k.re.abs() * k.re.pow(f.ordinal - F.DELTA.ordinal)).inverse() * fn(f, r) }
        }
    }
}

/** k·r, for a rational k that isn't 1. */
private fun narrowed(a: Expr): Pair<Num, Expr>? = (if (a is Sum) a.primitive() else a.split()).takeIf { (k, _) -> k.isReal && !k.isOne && !k.isZero }

/** |a| with letters in it: products and powers come apart, |e^w| = e^Re(w). */
private fun size(a: Expr): Expr? {
    if (a is Prod) return prod(a.factors.map { fn(F.ABS, it) })
    if (a is Fn && a.f == F.CONJ) return fn(F.ABS, a.arg)
    if (a is Pow) {
        if (a.exp is Num && a.exp.isReal && a.exp.re.isInt) return pow(fn(F.ABS, a.base), a.exp)
        if (a.base.isPositive()) a.exp.parts()?.let { return pow(a.base, it.first) }
    }
    if (a.isComplexLettered()) return null
    return a.parts()?.let { (x, y) -> sqrt(x * x + y * y) }
}

/** The conjugate, carried in as far as it goes; null where it stops. */
private fun mirror(a: Expr): Expr? = when {
    a.isRealExpr() -> a
    a is Sum -> sum(a.terms.map { fn(F.CONJ, it) })
    a is Prod -> prod(a.factors.map { fn(F.CONJ, it) })
    a is Pow && a.exp is Num && a.exp.isReal && a.exp.re.isInt -> pow(fn(F.CONJ, a.base), a.exp)
    a is Pow && a.base.isPositive() -> pow(a.base, fn(F.CONJ, a.exp))
    a is Fn && a.f == F.CONJ -> a.arg
    a is Fn && a.f in setOf(F.SIN, F.COS, F.TAN, F.SINH, F.COSH, F.TANH) -> fn(a.f, fn(F.CONJ, a.arg))
    else -> null
}

private fun inverseOf(a: Expr, inv: F): Expr? = if (a is Fn && a.f == inv) a.arg else null

private fun angle(x: Expr, y: Expr): Expr? {
    fun side(e: Expr) = if (e is Num && e.isZero) 0 else if (e.isConst()) e.constSign() else if (e.isPositive()) 1 else if ((-e).isPositive()) -1 else 0
    val sx = side(x)
    val sy = side(y)
    if (sx == 0 && !(x is Num && x.isZero)) return null
    if (sx < 0 && sy == 0 && !(y is Num && y.isZero)) return null
    return when {
        sx == 0 && sy == 0 -> if (x is Num && y is Num) throw MathError("ARG(0) IS UNDEFINED") else null
        sx == 0 -> Num.of(sy.toLong(), 2) * Pi
        sx > 0 -> fn(F.ATAN, y / x)
        else -> fn(F.ATAN, y / x) + (if (sy < 0) -Pi else Pi)
    }
}

/** q when the expression is q·π. */
private fun Expr.turns(): Rat? = when {
    this is Num -> if (isZero) Rat.ZERO else null
    this == Pi -> Rat.ONE
    this is Prod -> split().let { (k, r) -> if (r == Pi && k.isReal) k.re else null }
    else -> null
}

private fun root(n: Long, d: Long) = prod(listOf(Num.of(1, d), sqrt(Num.of(n))))

/** sin(qπ) for the first quarter turn, in twelfths; null where there is no short form. */
private val SINES: Map<Rat, Expr> by lazy {
    mapOf(
        Rat.ZERO to Num.ZERO,
        Rat.of(1, 12) to root(6, 4) - root(2, 4),
        Rat.of(1, 6) to Num.HALF,
        Rat.of(1, 4) to root(2, 2),
        Rat.of(1, 3) to root(3, 2),
        Rat.of(5, 12) to root(6, 4) + root(2, 4),
        Rat.HALF to Num.ONE,
    )
}

private val ATANS: List<Pair<Expr, Rat>> by lazy {
    listOf(
        Num.ZERO to Rat.ZERO, root(3, 3) to Rat.of(1, 6), Num.ONE to Rat.of(1, 4), sqrt(Num.of(3)) to Rat.of(1, 3),
        Num.TWO - sqrt(Num.of(3)) to Rat.of(1, 12), Num.TWO + sqrt(Num.of(3)) to Rat.of(5, 12),
    )
}

private fun sinPi(q: Rat): Expr? {
    val two = Rat.of(2)
    var t = q - two * Rat.of((q / two).floor(), BigInteger.ONE)
    var sign = Num.ONE
    if (t >= Rat.ONE) { t -= Rat.ONE; sign = Num.MINUS }
    if (t > Rat.HALF) t = Rat.ONE - t
    return SINES[t]?.let { sign * it }
}

private fun arcTable(a: Expr): Rat? = SINES.entries.firstOrNull { it.value == a }?.key

// ---- logarithms ----

private fun ln(a: Expr): Expr? {
    if (a == E) return Num.ONE
    if (a is Num) {
        if (a.isZero) throw MathError("LOG OF ZERO")
        if (!a.isReal) return null
        if (a.re.sign < 0) return fn(F.LN, -a) + Num.I * Pi
        if (a.isOne) return Num.ZERO
        if (a.re < Rat.ONE) return -fn(F.LN, a.inverse())
        val v = primes(a) ?: return null
        val g = v.values.fold(BigInteger.ZERO) { acc, k -> acc.gcd(k.n) }
        if (g <= BigInteger.ONE) return null
        val inner = v.entries.fold(Rat.ONE) { acc, (p, k) -> acc * Rat.of(p, BigInteger.ONE).pow((k.n / g).toInt()) }
        return Num(Rat.of(g, BigInteger.ONE)) * Fn(F.LN, Num(inner))
    }
    if (a is Pow && (a.base == E && a.exp.isRealExpr() || a.base.isPositive() && a.exp.isRealExpr()))
        return a.exp * fn(F.LN, a.base)
    return null
}

/** Exponent of every prime in a positive number or a product of roots of numbers. */
private fun primes(e: Expr): Map<BigInteger, Rat>? {
    val out = LinkedHashMap<BigInteger, Rat>()
    fun put(n: Num, k: Rat): Boolean {
        if (!n.isReal || n.re.sign <= 0) return false
        Ints.factor(n.re.n).forEach { (p, m) -> out[p] = (out[p] ?: Rat.ZERO) + Rat.of(m.toLong()) * k }
        Ints.factor(n.re.d).forEach { (p, m) -> out[p] = (out[p] ?: Rat.ZERO) - Rat.of(m.toLong()) * k }
        return true
    }
    for (f in (e as? Prod)?.factors ?: listOf(e)) {
        val ok = when {
            f is Num -> put(f, Rat.ONE)
            f is Pow && f.base is Num && f.exp is Num && f.exp.isReal -> put(f.base, f.exp.re)
            else -> false
        }
        if (!ok) return null
    }
    return out.filter { !it.value.isZero }
}

fun log(base: Expr, a: Expr): Expr {
    if (base is Num && (base.isOne || base.isZero)) throw MathError("LOG BASE ${base.key} IS UNDEFINED")
    if (a is Num && a.isZero) throw MathError("LOG OF ZERO")
    val vb = primes(base)
    val va = primes(a)
    if (va != null && vb != null && va.isNotEmpty() && va.keys == vb.keys) {
        val ratios = va.map { (p, k) -> k / vb.getValue(p) }.distinct()
        if (ratios.size == 1) return Num(ratios[0])
    }
    return fn(F.LN, a) / fn(F.LN, base)
}

/** The n-th root as calculators mean it: odd roots of negative numbers stay real. */
fun nthRoot(n: Expr, x: Expr): Expr {
    if (n is Num && n.isZero) throw MathError("ROOT OF INDEX ZERO")
    val odd = n is Num && n.isReal && n.re.isInt && n.re.n.testBit(0)
    if (odd && x.isConst() && x.isRealExpr() && (-x).isPositive()) return -pow(-x, pow(n, Num.MINUS))
    return pow(x, pow(n, Num.MINUS))
}
