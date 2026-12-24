package dev.claudio.solve.edit

import dev.claudio.solve.cas.diff
import dev.claudio.solve.cas.prime
import dev.claudio.solve.cas.expand
import dev.claudio.solve.math.plus
import dev.claudio.solve.math.prod
import dev.claudio.solve.cas.fourierSeries
import dev.claudio.solve.cas.Harmonics
import dev.claudio.solve.cas.Fourier
import dev.claudio.solve.cas.Laplace
import dev.claudio.solve.cas.Approach
import dev.claudio.solve.cas.Coords
import dev.claudio.solve.cas.Eigen
import dev.claudio.solve.cas.End
import dev.claudio.solve.cas.INFINITY
import dev.claudio.solve.cas.Nabla
import dev.claudio.solve.cas.Ops
import dev.claudio.solve.cas.Series1
import dev.claudio.solve.cas.Side
import dev.claudio.solve.cas.Total
import dev.claudio.solve.cas.Trace
import dev.claudio.solve.cas.approach
import dev.claudio.solve.cas.approximate
import dev.claudio.solve.cas.at
import dev.claudio.solve.cas.definite
import dev.claudio.solve.cas.derive
import dev.claudio.solve.cas.eigen
import dev.claudio.solve.cas.integrate
import dev.claudio.solve.cas.productOf
import dev.claudio.solve.cas.residue
import dev.claudio.solve.cas.s
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.sumOf
import dev.claudio.solve.cas.symbols
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Rat
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.Unfinished
import dev.claudio.solve.math.div
import dev.claudio.solve.math.fn
import dev.claudio.solve.math.log
import dev.claudio.solve.math.minus
import dev.claudio.solve.math.nthRoot
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus
import java.math.BigDecimal
import java.math.BigInteger

/**
 * [complex] are the letters declared complex. [trace] collects the steps; [approximate] is set when some part
 * of the result is only a number, [about] says what the result's components are, [eigen] keeps what eig found.
 */
class Env(val degrees: Boolean = false, val ans: Expr = Num.ZERO, val trace: Trace = Trace(), val complex: Set<String> = emptySet()) {
    var approximate = false
    /** While a differential equation is read: its unknown, y, and what y depends on. */
    var unknown: String? = null
    var along = "x"
    /** Fourier in hertz: X(f) instead of X(ω). */
    var hertz = false
    var about: String? = null
    var eigen: List<Eigen>? = null
    /** Set for a limit, a sum or a series that is all there is on the line: it may end in something that isn't a value. */
    var alone = false
    var limit: Approach? = null
    var total: Total? = null
    var series: Row? = null
    var harmonics: Harmonics? = null
    /** Everything that was divided by, as typed: x/x is 1, but not at 0. */
    val divisors = mutableListOf<Expr>()
}

/**
 * Reads a row. Precedence, loosest first: + −, then × ÷ mod, then nCr nPr, then products written
 * without a sign (so 1÷2π is 1/(2π)), then the minus sign, then exponents, ! and %.
 * A parenthesis left open closes itself at the end.
 */
class Parser(private val row: Row, private val env: Env) {
    private var i = 0

    private fun peek(): Item? = row.items.getOrNull(i)
    private fun peekT(): String? = (peek() as? Glyph)?.t

    fun parse(): Expr {
        val e = additive()
        if (i < row.items.size) throw MathError("SYNTAX")
        return e
    }

    private fun slot(r: Row) = if (r.isEmpty) throw Unfinished() else Parser(r, env).parse()

    private fun additive(): Expr {
        var acc = product().first
        while (true) {
            val op = peekT()
            if (op != "+" && op != "−") return acc
            i++
            val (v, percent) = product()
            // 200 + 10% means 10% of the 200.
            val d = if (percent) Ops.mul(acc, v, env.trace) else v
            acc = if (op == "+") Ops.add(acc, d) else Ops.sub(acc, d)
        }
    }

    /** The value, and whether it is nothing but a percentage. */
    private fun product(): Pair<Expr, Boolean> {
        var (acc, percent) = combination()
        while (true) {
            val op = peekT()
            if (op != "×" && op != "÷" && op != "mod" && op != "•") return acc to percent
            i++
            percent = false
            val v = combination().first
            acc = when (op) {
                "×" -> Ops.mul(acc, v, env.trace)
                "÷" -> Ops.over(acc, v.also(env.divisors::add), env.trace)
                "•" -> Ops.dot(acc, v, env.trace)
                else -> mod(acc, v)
            }
        }
    }

    private fun combination(): Pair<Expr, Boolean> {
        var (acc, percent) = implicit()
        while (true) {
            val op = peekT()
            if (op != "nCr" && op != "nPr") return acc to percent
            i++
            percent = false
            acc = choose(acc, implicit().first, ordered = op == "nPr")
        }
    }

    private fun implicit(): Pair<Expr, Boolean> {
        var (acc, percent) = signed()
        while (true) {
            val next = peek() ?: return acc to percent
            if (next is Glyph && (next.t in Tokens.binary || next.t == ")")) return acc to percent
            percent = false
            acc = Ops.mul(acc, postfix().first, env.trace)
        }
    }

    private fun signed(): Pair<Expr, Boolean> = when (peekT()) {
        "−" -> { i++; signed().let { Ops.neg(it.first) to it.second } }
        "+" -> { i++; signed() }
        else -> postfix()
    }

    private fun postfix(): Pair<Expr, Boolean> {
        // "e" to a power, a number to a power... the base is always the single thing before it.
        var v = primary()
        var percent = false
        while (true) {
            val next = peek()
            when {
                next is Box && next.kind == BoxKind.SUP -> { i++; v = Ops.power(v, slot(next.slots[0]), env.trace); percent = false }
                next is Glyph && next.t == Tokens.TRANSPOSE -> { i++; v = Ops.transpose(v); percent = false }
                next is Glyph && next.t == "!" -> { i++; v = fn(F.FACT, v); percent = false }
                next is Glyph && next.t == "%" -> { i++; v = v / Num.of(100); percent = true }
                else -> return v to percent
            }
        }
    }

    private fun primary(): Expr {
        val it = peek() ?: throw Unfinished()
        if (it is Box) {
            i++
            return when (it.kind) {
                BoxKind.FRAC -> Ops.over(slot(it.slots[0]), slot(it.slots[1]).also(env.divisors::add), env.trace)
                BoxKind.SQRT -> sqrt(scalar(slot(it.slots[0])))
                BoxKind.ROOT -> nthRoot(scalar(slot(it.slots[0])), scalar(slot(it.slots[1])))
                BoxKind.ABS -> Ops.bars(slot(it.slots[0]), env.trace)
                BoxKind.LOG -> scalar(slot(it.slots[0])).let { b -> call { a -> log(b, scalar(a)) } }
                BoxKind.MATRIX -> Mat(it.rows, it.cols, it.slots.map { c -> scalar(slot(c)) })
                BoxKind.SYSTEM -> throw MathError("A SYSTEM STANDS ON ITS OWN")
                BoxKind.INTEGRAL -> integrate(slot(it.slots[0]), variable(it.slots[1]), env.trace) ?: throw MathError("NO FORMULA FOUND")
                BoxKind.AREA -> area(it)
                BoxKind.DERIVATIVE -> {
                    val x = variable(it.slots[0])
                    val f = slot(it.slots[1])
                    if (env.unknown != null && x == env.along) follow(scalar(f), x) else derive(f, x, env.trace)
                }
                BoxKind.SLOPE -> {
                    val x = variable(it.slots[0])
                    val d = derive(slot(it.slots[1]), x, env.trace)
                    val p = slot(it.slots[2])
                    simplify(d.at(x, p)).also { v -> env.trace.add("put in the point", null, "$x=${s(p)}", s(v)) }
                }
                BoxKind.SUP -> throw Unfinished()
                BoxKind.SUM, BoxKind.PRODUCT -> total(it)
                BoxKind.LIMIT -> limit(it)
                BoxKind.TAYLOR -> taylor(it)
                BoxKind.RESIDUE -> {
                    val z = variable(it.slots[0])
                    residue(scalar(slot(it.slots[2])), z, scalar(slot(it.slots[1])), env.trace)
                }
                BoxKind.SUB -> throw MathError("SYNTAX")
                BoxKind.HARMONICS -> harmonics(it)
                BoxKind.FACTORS -> factors(it)
            }
        }
        val t = (it as Glyph).t
        if (t[0].isDigit() || t == "." || t == Tokens.EE) return number()
        i++
        return when (t) {
            "π" -> Pi
            "e" -> E
            "i" -> Num.I
            Tokens.ANS -> env.ans
            in Tokens.variables -> if (t == env.unknown) unknown(t) else Sym(t)
            Tokens.PRIME -> throw MathError("′ GOES RIGHT AFTER THE UNKNOWN, AS IN y′")
            INFINITY -> throw MathError("∞ ONLY WORKS AS A LIMIT")
            "(" -> inside()
            in Tokens.functions -> call { a -> apply(t, a) }
            // C₁, C₂: the constants a differential equation leaves.
            else -> if (t[0] == 'C' && t.length > 1) Sym(t) else throw if (peek() == null) Unfinished() else MathError("SYNTAX")
        }
    }

    /** y, y′, y″…, each a letter of its own; "y(x)" is y as well. */
    private fun unknown(y: String): Expr {
        var k = 0
        while (peekT() == Tokens.PRIME) { k++; i++ }
        val of = row.items.subList(i, minOf(i + 3, row.items.size)).map { (it as? Glyph)?.t }
        if (of == listOf("(", env.along, ")")) i += 3
        return Sym(prime(y, k))
    }

    /** d/dx of something with y in it: y′ comes out wherever y was. */
    private fun follow(f: Expr, x: String): Expr {
        val y = env.unknown!!
        val orders = f.symbols().filter { it.startsWith(y) && it.drop(y.length).all { c -> c == '′' } }.map { it.length - y.length }
        return simplify(diff(f, x) + orders.map { k -> diff(f, prime(y, k)) * Sym(prime(y, k + 1)) }.fold(Num.ZERO as Expr) { a, b -> a + b })
    }

    private fun scalar(e: Expr) = if (e is Mat) throw MathError("NEEDS A NUMBER, NOT A VECTOR") else e

    private fun variable(r: Row): String {
        if (r.isEmpty) throw Unfinished()
        return (r.items.singleOrNull() as? Glyph)?.t?.takeIf { it in Tokens.variables } ?: throw MathError("WHICH VARIABLE?")
    }

    private fun bound(r: Row): Expr {
        val text = r.items.map { (it as? Glyph)?.t }
        return when (text) {
            listOf(INFINITY), listOf("+", INFINITY) -> Sym(INFINITY)
            listOf("−", INFINITY) -> -Sym(INFINITY)
            else -> scalar(slot(r))
        }
    }

    /** Only the outermost box is on its own: what it holds has to have a value. */
    private fun alone() = env.alone.also { env.alone = false }

    private fun limit(b: Box): Expr {
        val alone = alone()
        val x = variable(b.slots[0])
        val p = b.slots[1]
        val mark = (p.items.lastOrNull() as? Glyph)?.t?.takeIf { it in Tokens.sides }
        val point = if (mark == null) p else Row().also { r -> p.items.dropLast(1).forEach { i -> r.add(i.copy()) } }
        val r = approach(slot(b.slots[2]), x, bound(point), Side.entries.first { it.mark == (mark ?: "") }, env.trace)
        env.about = r.note
        if (alone) env.limit = r
        (r.end as? End.At)?.let { return it.value }
        if (alone) return Num.ZERO
        throw MathError(if (r.end is End.Infinite) "THE LIMIT IS INFINITE" else "NO LIMIT")
    }

    private fun total(b: Box): Expr {
        val alone = alone()
        val k = variable(b.slots[0])
        val lo = bound(b.slots[1])
        val hi = bound(b.slots[2])
        val f = slot(b.slots[3])
        val r = if (b.kind == BoxKind.SUM) sumOf(f, k, lo, hi, env.trace) else productOf(f, k, lo, hi, env.trace)
        if (r.approx) env.approximate = true
        env.about = r.note
        if (alone) env.total = r
        return r.value ?: if (alone) Num.ZERO else throw MathError(if (r.converges) "NO VALUE TO GO ON WITH" else "DOES NOT CONVERGE")
    }

    private fun taylor(b: Box): Expr {
        val alone = alone()
        val x = variable(b.slots[0])
        val a = scalar(slot(b.slots[1]))
        val n = (slot(b.slots[2]) as? Num)?.takeIf { it.isReal && it.re.isInt }?.re?.intOrNull()?.takeIf { it in 0..30 } ?: throw MathError("THE ORDER GOES FROM 0 TO 30")
        val (value, text, note) = Series1(scalar(slot(b.slots[3])), x, a, n).run(env.trace)
        env.about = note
        if (alone) env.series = Tokens.read(text)
        return value
    }

    private fun harmonics(b: Box): Expr {
        val alone = alone()
        val t = variable(b.slots[0])
        val lo = scalar(slot(b.slots[1]))
        val hi = scalar(slot(b.slots[2]))
        val n = (slot(b.slots[3]) as? Num)?.takeIf { it.isReal && it.re.isInt }?.re?.intOrNull()?.takeIf { it in 0..50 } ?: throw MathError("FROM 0 TO 50 HARMONICS")
        val r = fourierSeries(scalar(slot(b.slots[4])), t, lo, hi, n, env.trace)
        if (alone) env.harmonics = r
        if (r.approx) env.approximate = true
        return r.partial
    }

    /** K(s−z₁)(s−z₂)…/((s−p₁)(s−p₂)…): the lists may be empty, −1±2i is two at once. */
    private fun factors(b: Box): Expr {
        val s = Sym("s")
        /** The factors s − z, a conjugate pair as one of the second degree. */
        fun list(r: Row): List<Expr> {
            if (r.isEmpty) return emptyList()
            val cuts = listOf(-1) + r.items.indices.filter { (r.items[it] as? Glyph)?.t == "," } + r.items.size
            return cuts.zipWithNext().flatMap { (from, to) ->
                fun one(sign: String?) = Row().also { o -> r.items.subList(from + 1, to).forEach { i -> o.add(if (sign != null && (i as? Glyph)?.t == "±") Glyph(sign) else i.copy()) } }
                val both = r.items.subList(from + 1, to).any { (it as? Glyph)?.t == "±" }
                if (both) scalar(slot(one("+"))).let { p -> scalar(slot(one("−"))).let { q -> listOf(expand((s - p) * (s - q))) } }
                else listOf(s - scalar(slot(one(null))))
            }
        }
        val gain = if (b.slots[2].isEmpty) Num.ONE else scalar(slot(b.slots[2]))
        return gain * prod(list(b.slots[0])) / prod(list(b.slots[1])).also(env.divisors::add)
    }

    private fun area(b: Box): Expr {
        val lo = bound(b.slots[0])
        val hi = bound(b.slots[1])
        val x = variable(b.slots[3])
        val r = definite(scalar(slot(b.slots[2])), x, lo, hi, env.trace)
        return r.exact ?: approximate(r.value!!).also { env.approximate = true }
    }

    private fun inside(): Expr {
        if (peek() == null) throw Unfinished()
        val e = additive()
        if (peekT() == ")") i++ else if (peek() != null) throw MathError("SYNTAX")
        return e
    }

    /** A function's argument: "(...)" or the single thing after it; sin²(x) squares the result. */
    private fun call(f: (Expr) -> Expr): Expr {
        val sup = (peek() as? Box)?.takeIf { it.kind == BoxKind.SUP }?.also { i++ }
        val a = if (peekT() == "(") { i++; inside() } else postfix().first
        val v = f(a)
        return if (sup == null) v else Ops.power(v, slot(sup.slots[0]), env.trace)
    }

    private fun number(): Expr {
        val s = StringBuilder()
        while (true) {
            val t = peekT() ?: break
            if (!t[0].isDigit() && t != ".") break
            s.append(t)
            i++
        }
        if (s.count { it == '.' } > 1) throw MathError("SYNTAX")
        if (s.isEmpty() && peekT() == Tokens.EE) s.append('1')
        if (s.toString() == ".") throw Unfinished()
        var v = Rat.of(BigDecimal(s.toString().let { if (it.endsWith(".")) it + "0" else it }))
        if (peekT() == Tokens.EE) {
            i++
            val negative = peekT() == "−"
            if (negative || peekT() == "+") i++
            val e = StringBuilder()
            while (peekT()?.get(0)?.isDigit() == true) { e.append(peekT()); i++ }
            if (e.isEmpty()) throw Unfinished()
            if (e.length > 4) throw MathError("TOO LARGE")
            v *= Rat.of(BigInteger.TEN, BigInteger.ONE).pow(if (negative) -e.toString().toInt() else e.toString().toInt())
        }
        return Num(v)
    }

    private fun apply(name: String, a: Expr): Expr {
        when (name) {
            "det" -> return Ops.det(a, env.trace)
            "tr" -> return Ops.trace(a, env.trace)
            "rank" -> return Ops.rank(a, env.trace)
            "eig" -> {
                val found = eigen(Ops.square(a), env.trace)
                if (found.any { it.approx }) env.approximate = true
                env.eigen = found
                return Mat.vector(found.flatMap { e -> List(e.times) { e.value } })
            }
            in Tokens.nablas -> return nabla(name, a)
            "poles", "bode", "nyquist" -> throw MathError("${name.uppercase()} STAND${if (name == "poles") "" else "S"} ON ${if (name == "poles") "THEIR" else "ITS"} OWN")
            in Tokens.transforms -> return transform(name, scalar(a))
        }
        scalar(a)
        val unit = if (env.degrees) Pi / Num.of(180) else Num.ONE
        return when (name) {
            "sin" -> fn(F.SIN, a * unit)
            "cos" -> fn(F.COS, a * unit)
            "tan" -> fn(F.TAN, a * unit)
            "asin" -> fn(F.ASIN, a) / unit
            "acos" -> fn(F.ACOS, a) / unit
            "atan" -> fn(F.ATAN, a) / unit
            "arg" -> fn(F.ARG, a) / unit
            "sinh" -> fn(F.SINH, a)
            "cosh" -> fn(F.COSH, a)
            "tanh" -> fn(F.TANH, a)
            "asinh" -> fn(F.ASINH, a)
            "acosh" -> fn(F.ACOSH, a)
            "atanh" -> fn(F.ATANH, a)
            "ln" -> fn(F.LN, a)
            "log" -> log(Num.of(10), a)
            "Re" -> fn(F.RE, a)
            "Im" -> fn(F.IM, a)
            "conj" -> fn(F.CONJ, a)
            "step" -> fn(F.STEP, a)
            "delta" -> fn(F.DELTA, a)
            "delta1" -> fn(F.DELTA1, a)
            "delta2" -> fn(F.DELTA2, a)
            else -> throw MathError("SYNTAX")
        }
    }

    private fun transform(name: String, a: Expr): Expr {
        val names = a.symbols()
        val spectrum = if (env.hertz) "f" else "ω"
        // Time is t, or whatever letter there is when there is no t.
        val time = if ("t" in names) "t" else names.firstOrNull { it != "s" && it != spectrum } ?: "t"
        val r = when (name) {
            "laplace" -> Laplace.forward(a, time, "s", env.trace)
            "ilaplace" -> Laplace.back(a, if ("s" !in names && "p" in names) "p" else "s", "t", env.trace)
            "fourier" -> Fourier.forward(a, time, spectrum, env.hertz, env.trace)
            else -> Fourier.back(a, spectrum, "t", env.hertz, env.trace)
        }
        if (r.approx) env.approximate = true
        env.about = r.note
        return r.value
    }

    private fun nabla(name: String, a: Expr): Expr {
        val coords = Coords.of(name)
        val n = Nabla(coords, env.trace)
        val r = when (name.removeSuffix(coords.suffix)) {
            "grad" -> n.gradient(a)
            "div" -> n.divergence(a)
            "curl" -> n.curl(a)
            else -> n.laplacian(a)
        }
        env.about = when {
            coords != Coords.CARTESIAN -> if (r is Mat) "COMPONENTS ALONG ${coords.letters.joinToString(", ")}" else null
            // r² has no gradient in x, y, z: say why it comes out 0.
            else -> a.symbols().filter { it == "r" || it == "θ" || it == "φ" }.takeIf { it.isNotEmpty() }?.let { "${it.joinToString(", ")} COUNTED AS CONSTANT: ∇ IS IN x, y, z" }
        }
        return r
    }

    private fun mod(a: Expr, b: Expr): Expr {
        if (a !is Num || b !is Num || !a.isReal || !b.isReal) throw MathError("MOD NEEDS NUMBERS")
        return Num(a.re - b.re * Rat.of((a.re / b.re).floor(), BigInteger.ONE))
    }

    private fun choose(n: Expr, k: Expr, ordered: Boolean): Expr {
        if (n !is Mat && k !is Mat && (n.symbols() + k.symbols()).isNotEmpty())
            return fn(F.FACT, n) / fn(F.FACT, n - k) / (if (ordered) Num.ONE else fn(F.FACT, k))
        val a = (n as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
        val b = (k as? Num)?.takeIf { it.isReal }?.re?.intOrNull()
        if (a == null || b == null || a < 0 || b < 0) throw MathError("NEEDS WHOLE NUMBERS")
        if (b > a) return Num.ZERO
        val m = if (ordered) b else minOf(b, a - b)
        if (m > 1000) throw MathError("TOO LARGE")
        var p = BigInteger.ONE
        for (j in 0 until m) {
            p *= BigInteger.valueOf((a - j).toLong())
            if (!ordered) p /= BigInteger.valueOf((j + 1).toLong())
        }
        return Num(Rat.of(p, BigInteger.ONE))
    }
}
