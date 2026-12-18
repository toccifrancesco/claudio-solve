package dev.claudio.solve.edit

import dev.claudio.solve.cas.INFINITY
import dev.claudio.solve.cas.Ops
import dev.claudio.solve.cas.Trace
import dev.claudio.solve.cas.approximate
import dev.claudio.solve.cas.at
import dev.claudio.solve.cas.definite
import dev.claudio.solve.cas.derive
import dev.claudio.solve.cas.integrate
import dev.claudio.solve.cas.s
import dev.claudio.solve.cas.simplify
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
import dev.claudio.solve.math.nthRoot
import dev.claudio.solve.math.pow
import dev.claudio.solve.math.sqrt
import dev.claudio.solve.math.times
import dev.claudio.solve.math.unaryMinus
import java.math.BigDecimal
import java.math.BigInteger

/** [trace] collects the steps; [approximate] is set when some part of the result is only a number. */
class Env(val degrees: Boolean = false, val ans: Expr = Num.ZERO, val trace: Trace = Trace()) {
    var approximate = false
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
                "÷" -> Ops.over(acc, v, env.trace)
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
                BoxKind.FRAC -> Ops.over(slot(it.slots[0]), slot(it.slots[1]), env.trace)
                BoxKind.SQRT -> sqrt(scalar(slot(it.slots[0])))
                BoxKind.ROOT -> nthRoot(scalar(slot(it.slots[0])), scalar(slot(it.slots[1])))
                BoxKind.ABS -> Ops.bars(slot(it.slots[0]), env.trace)
                BoxKind.LOG -> scalar(slot(it.slots[0])).let { b -> call { a -> log(b, scalar(a)) } }
                BoxKind.MATRIX -> Mat(it.rows, it.cols, it.slots.map { c -> scalar(slot(c)) })
                BoxKind.SYSTEM -> throw MathError("A SYSTEM STANDS ON ITS OWN")
                BoxKind.INTEGRAL -> integrate(slot(it.slots[0]), variable(it.slots[1]), env.trace) ?: throw MathError("NO FORMULA FOUND")
                BoxKind.AREA -> area(it)
                BoxKind.DERIVATIVE -> derive(slot(it.slots[1]), variable(it.slots[0]), env.trace)
                BoxKind.SLOPE -> {
                    val x = variable(it.slots[0])
                    val d = derive(slot(it.slots[1]), x, env.trace)
                    val p = slot(it.slots[2])
                    simplify(d.at(x, p)).also { v -> env.trace.add("put in the point", null, "$x=${s(p)}", s(v)) }
                }
                BoxKind.SUP -> throw Unfinished()
                BoxKind.SUB, BoxKind.SUM, BoxKind.LIMIT -> throw MathError("SYNTAX")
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
            in Tokens.variables -> Sym(t)
            INFINITY -> throw MathError("∞ ONLY WORKS AS A LIMIT")
            "(" -> inside()
            in Tokens.functions -> call { a -> apply(t, a) }
            else -> throw if (peek() == null) Unfinished() else MathError("SYNTAX")
        }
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
            "grad" -> return Ops.gradient(a, env.trace)
            "div" -> return Ops.divergence(a, env.trace)
            "curl" -> return Ops.curl(a, env.trace)
            "lap" -> return Ops.laplacian(a, env.trace)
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
            else -> throw MathError("SYNTAX")
        }
    }

    private fun mod(a: Expr, b: Expr): Expr {
        if (a !is Num || b !is Num || !a.isReal || !b.isReal) throw MathError("MOD NEEDS NUMBERS")
        return Num(a.re - b.re * Rat.of((a.re / b.re).floor(), BigInteger.ONE))
    }

    private fun choose(n: Expr, k: Expr, ordered: Boolean): Expr {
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
