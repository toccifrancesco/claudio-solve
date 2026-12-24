package dev.claudio.solve

import dev.claudio.solve.cas.Coords
import dev.claudio.solve.cas.Ops
import dev.claudio.solve.cas.Trace
import dev.claudio.solve.cas.definite
import dev.claudio.solve.cas.diff
import dev.claudio.solve.cas.eigen
import dev.claudio.solve.cas.integrate
import dev.claudio.solve.cas.sameValue
import dev.claudio.solve.cas.simplify
import dev.claudio.solve.cas.solveEquation
import dev.claudio.solve.edit.Box
import dev.claudio.solve.edit.BoxKind
import dev.claudio.solve.edit.Editor
import dev.claudio.solve.edit.Env
import dev.claudio.solve.edit.Glyph
import dev.claudio.solve.edit.Parser
import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Show
import dev.claudio.solve.edit.Solver
import dev.claudio.solve.edit.Tokens
import dev.claudio.solve.math.Budget
import dev.claudio.solve.math.Cx
import dev.claudio.solve.math.E
import dev.claudio.solve.math.Expr
import dev.claudio.solve.math.F
import dev.claudio.solve.math.Letters
import dev.claudio.solve.math.Mat
import dev.claudio.solve.math.MathError
import dev.claudio.solve.math.Num
import dev.claudio.solve.math.OutOfTime
import dev.claudio.solve.math.Pi
import dev.claudio.solve.math.Sym
import dev.claudio.solve.math.numeric
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Random questions, checked against plain floating point. */
class FuzzTest {
    private val bad = LinkedHashMap<String, String>()
    private fun report() = assertTrue("${bad.size} wrong\n" + bad.entries.take(25).joinToString("\n") { "${it.key}  →  ${it.value}" }, bad.isEmpty())

    /** Random formula text, so what is tested is what can be typed. */
    private fun text(r: Random, depth: Int, vars: List<String>, j: Boolean = false): String {
        if (depth == 0 || r.nextInt(6) == 0) return when (r.nextInt(if (j) 7 else 6)) {
            0, 1, 2 -> if (vars.isEmpty()) "${r.nextInt(1, 10)}" else vars.random(r)
            3, 4 -> "${r.nextInt(1, 10)}"
            5 -> if (vars.isEmpty()) listOf("π", "e").random(r) else "${r.nextInt(1, 4)}"
            else -> "i"
        }
        fun t() = text(r, depth - 1, vars, j)
        return when (r.nextInt(11)) {
            0, 1 -> "(${t()}+${t()})"
            2 -> "(${t()}-${t()})"
            3, 4 -> "(${t()})(${t()})"
            5 -> "\\f{${t()}}{${t()}}"
            6 -> "(${t()})^{${r.nextInt(2, 4)}}"
            7 -> "\\s{${t()}}"
            8 -> listOf("sin", "cos", "ln", "atan", "tan").random(r) + "(${t()})"
            9 -> "e^{${t()}}"
            else -> "\\a{${t()}}"
        }
    }

    private fun parse(q: String): Expr? = try { Parser(Tokens.read(q), Env()).parse() } catch (_: MathError) { null }

    /** Plain evaluation of the text, without any of the exact engine's rewriting. */
    private fun naive(q: String, v: Map<String, Cx>): Cx? {
        val row = Tokens.read(q)
        fun F.of(z: Cx): Cx {
            // Sines of astronomic angles are noise, and atan jumps along the imaginary axis.
            if (z.mod > 1e5 && this != F.LN && this != F.ATAN || this == F.ATAN && Math.abs(z.re) < 1e-12 && z.im != 0.0) throw MathError("noise")
            return numeric(z)
        }
        fun row(r: dev.claudio.solve.edit.Row): Cx {
            var i = 0
            fun t() = (r.items.getOrNull(i) as? dev.claudio.solve.edit.Glyph)?.t
            lateinit var sum: () -> Cx
            fun atom(): Cx {
                val it = r.items[i++]
                val x = if (it is dev.claudio.solve.edit.Box) when (it.kind) {
                    dev.claudio.solve.edit.BoxKind.FRAC -> row(it.slots[0]) / row(it.slots[1])
                    dev.claudio.solve.edit.BoxKind.SQRT -> row(it.slots[0]).sqrt()
                    else -> Cx(row(it.slots[0]).mod)
                } else when (val g = (it as dev.claudio.solve.edit.Glyph).t) {
                    "(" -> sum().also { i++ }
                    "π" -> Cx(Math.PI); "e" -> Cx(Math.E); "i" -> Cx.I
                    "sin" -> { i++; F.SIN.of(sum().also { i++ }) }
                    "cos" -> { i++; F.COS.of(sum().also { i++ }) }
                    "tan" -> { i++; F.TAN.of(sum().also { i++ }) }
                    "ln" -> { i++; F.LN.of(sum().also { i++ }) }
                    "atan" -> { i++; F.ATAN.of(sum().also { i++ }) }
                    "Re" -> { i++; F.RE.of(sum().also { i++ }) }
                    "Im" -> { i++; F.IM.of(sum().also { i++ }) }
                    "conj" -> { i++; F.CONJ.of(sum().also { i++ }) }
                    "arg" -> { i++; F.ARG.of(sum().also { i++ }) }
                    else -> v[g] ?: Cx(g.toDouble())
                }
                val up = r.items.getOrNull(i)
                return if (up is dev.claudio.solve.edit.Box && up.kind == dev.claudio.solve.edit.BoxKind.SUP) { i++; x.pow(row(up.slots[0])) } else x
            }
            fun term(): Cx { var a = atom(); while (i < r.items.size && t() != "+" && t() != "−" && t() != ")") a *= atom(); return a }
            sum = { var a = term(); while (t() == "+" || t() == "−") { val op = t(); i++; val b = term(); a = if (op == "+") a + b else a - b }; a }
            return sum()
        }
        return row(row).takeIf { it.mod.isFinite() && it.mod < 1e8 }
    }

    private fun close(a: Cx, b: Cx) = (a - b).mod <= 1e-6 * (1 + a.mod)

    private fun values(vars: List<String>, vararg at: Double) = vars.mapIndexed { i, n -> n to Cx(at[i % at.size] + i * .31) }.toMap()

    @Test fun numbers() {
        val r = Random(11)
        repeat(6000) { k ->
            val q = text(r, 3, emptyList(), j = k % 2 == 0)
            val want = try { naive(q, emptyMap()) } catch (_: MathError) { null } ?: return@repeat
            try {
                Budget.within(4000) {
                    val e = parse(q) ?: return@within
                    if (!close(want, e.numeric())) bad[q] = "$want vs ${e.numeric()} = ${Show.row(e)}"
                    val back = Parser(Show.row(e), Env()).parse().numeric()
                    if (!close(want, back)) bad[q] = "reads back as $back from ${Show.row(e)}"
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        report()
    }

    @Test fun simplifying() {
        val r = Random(5)
        repeat(2500) { k ->
            val vars = if (k % 3 == 0) listOf("x", "y") else listOf("x")
            val q = text(r, 3, vars, j = k % 4 == 0)
            try {
                Budget.within(5000) {
                    val e = simplify(parse(q) ?: return@within)
                    val back = Parser(Show.row(e), Env()).parse()
                    for (at in listOf(0.73, 1.91, -1.37)) {
                        val v = values(vars, at)
                        val want = try { naive(q, v) } catch (_: MathError) { null } ?: continue
                        val got = try { e.numeric(v) } catch (_: MathError) { continue }
                        if (got.mod.isFinite() && !close(want, got)) { bad[q] = "at $at $want vs $got = ${Show.row(e)}"; break }
                        val again = try { back.numeric(v) } catch (_: MathError) { continue }
                        if (again.mod.isFinite() && !close(want, again)) { bad[q] = "at $at reads back wrong: ${Show.row(e)}"; break }
                    }
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        report()
    }

    @Test fun calculusAndEquations() {
        val r = Random(23)
        var found = 0; var asked = 0; var slow = 0
        repeat(1500) {
            val q = text(r, 2, listOf("x"))
            try {
                Budget.within(6000) {
                    val f = parse(q) ?: return@within
                    // Derivative against a difference quotient.
                    val d = try { simplify(diff(f, "x")) } catch (_: MathError) { return@within }
                    for (at in listOf(0.83, 2.17)) {
                        val h = 1e-5
                        val (a, b) = try { f.numeric(mapOf("x" to Cx(at + h))) to f.numeric(mapOf("x" to Cx(at - h))) } catch (_: MathError) { continue }
                        val want = (a - b) / Cx(2 * h)
                        val got = try { d.numeric(mapOf("x" to Cx(at))) } catch (_: MathError) { continue }
                        // Where the function jumps or explodes the quotient says nothing.
                        if (!want.isReal || want.mod > 1e4 || a.mod > 1e5 || !got.mod.isFinite()) continue
                        if ((want - got).mod > 1e-3 * (1 + want.mod)) bad["d $q"] = "at $at $want vs $got = ${Show.row(d)}"
                    }
                    asked++
                    val F = integrate(f, "x", Trace())
                    if (F != null) { found++; if (!sameValue(diff(F, "x"), f)) bad["∫ $q"] = Show.row(F).toString() }
                }
                Budget.within(6000) {
                    val f = parse(q) ?: return@within
                    val s = try { solveEquation(f, Num.TWO, "x", Trace()) } catch (_: MathError) { return@within }
                    for (root in s.roots) {
                        val v = root.value.numeric(mapOf("k" to Cx(2.0)))
                        val y = try { f.numeric(mapOf("x" to v)) } catch (_: MathError) { continue }
                        if ((y - Cx(2.0)).mod > 1e-5 * (1 + v.mod)) bad["$q=2"] = "x=${Show.row(root.value)} gives $y"
                    }
                }
                // No area may be off from a plain midpoint sum.
                Budget.within(6000) {
                    val f = parse(q) ?: return@within
                    val ys = (0 until 4000).map { k -> try { f.numeric(mapOf("x" to Cx(1 + (k + .5) / 4000))) } catch (_: MathError) { return@within } }
                    if (ys.any { !it.isReal || !(it.mod < 1e3) }) return@within
                    if (ys.zipWithNext().any { (a, b) -> (a - b).mod > 1 }) return@within
                    val want = ys.sumOf { it.re } / 4000
                    val got = definite(f, "x", Num.ONE, Num.TWO, Trace()).let { it.exact?.numeric()?.re ?: it.value!! }
                    if (Math.abs(want - got) > 1e-3 * (1 + Math.abs(want))) bad["∫₁² $q"] = "$want vs $got"
                }
            } catch (x: OutOfTime) { slow++; println("SLOW $q") } catch (x: MathError) { if (x.message != "NO FORMULA FOUND") bad["area $q"] = x.message!! } catch (x: RuntimeException) { bad[q] = x.toString() + x.stackTrace.take(3) }
        }
        println("FUZZ integrals found $found of $asked, slow $slow")
        if (slow > 15) bad["slow"] = "$slow"
        report()
    }

    /** Letters declared complex, among conj, Re, Im and | |. */
    @Test fun complexLetters() {
        val r = Random(41)
        val names = setOf("z", "w")
        repeat(3000) {
            fun part(depth: Int): String = when (r.nextInt(9)) {
                0 -> "conj(${text(r, depth, listOf("z", "w", "x"), j = true)})"
                1 -> "Re(${text(r, depth, listOf("z", "w"), j = true)})"
                2 -> "Im(${text(r, depth, listOf("z", "x"), j = true)})"
                3 -> "\\a{${text(r, depth, listOf("z", "w"), j = true)}}"
                4 -> "(${part(depth)})(${part(depth)})"
                5 -> "(${part(depth)}+${part(depth)})"
                6 -> "\\f{${part(depth)}}{${part(depth)}}"
                else -> text(r, depth, listOf("z", "w", "x"), j = true)
            }
            val q = part(2)
            try {
                Budget.within(5000) {
                    Letters.complex(names) {
                        val e = simplify(parse(q) ?: return@complex)
                        val back = Parser(Tokens.read(Show.row(e).toString()), Env()).parse()
                        for (v in listOf(mapOf("z" to Cx(.73, .41), "w" to Cx(-1.2, .66), "x" to Cx(1.3)), mapOf("z" to Cx(-.51, -1.27), "w" to Cx(.9, -.35), "x" to Cx(-.8)))) {
                            val want = try { naive(q, v) } catch (_: MathError) { null } ?: continue
                            // Next to a branch cut the two sides may round apart.
                            for ((who, x) in listOf("" to e, "back " to back)) {
                                val got = try { x.numeric(v) } catch (_: MathError) { continue }
                                if (got.mod.isFinite() && !close(want, got) && !close(want, got.let { Cx(it.re, -it.im) }.takeIf { Math.abs(want.re) < 1e-9 } ?: got)) bad[q] = "$who$want vs $got = ${Show.row(e)}"
                            }
                        }
                    }
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" } catch (x: RuntimeException) { bad[q] = "$x ${x.stackTrace.take(3)}" }
        }
        report()
    }

    /** A·v = λ·v for every pair found, the counts add up to the size, and trace and determinant come out right. */
    @Test fun eigenvalues() {
        val r = Random(77)
        var worst = 0L
        repeat(500) { turn ->
            val n = r.nextInt(2, 7)
            val spread = if (turn % 3 == 0) 1 else 6
            val cells = MutableList(n * n) { r.nextInt(-spread, spread + 1) }
            if (turn % 2 == 0) for (i in 0 until n) for (k in 0 until i) cells[i * n + k] = cells[k * n + i]
            val m = Mat(n, n, cells.map { Num.of(it.toLong()) })
            val t0 = System.nanoTime()
            try {
                val es = Budget.within(6000) { eigen(m, Trace()) }
                worst = maxOf(worst, (System.nanoTime() - t0) / 1_000_000)
                if (es.sumOf { it.times } != n) bad["$m"] = "${es.map { it.times }} don't make $n"
                val tr = es.fold(Cx.ZERO) { a, e -> a + e.value.numeric() * Cx(e.times.toDouble()) }
                val want = (0 until n).sumOf { cells[it * n + it] }.toDouble()
                if ((tr - Cx(want)).mod > 1e-6 * (1 + Math.abs(want))) bad["$m"] = "trace $want, eigenvalues add up to $tr"
                val det = es.fold(Cx.ONE) { a, e -> (1..e.times).fold(a) { p, _ -> p * e.value.numeric() } }
                val d = Ops.det(m, Trace()).numeric()
                if ((det - d).mod > 1e-5 * (1 + d.mod)) bad["$m"] = "determinant $d, eigenvalues give $det"
                for (e in es) {
                    if (e.vectors.size > e.times) bad["$m"] = "too many vectors"
                    for (v in e.vectors) for (i in 0 until n) {
                        val left = (0 until n).fold(Cx.ZERO) { a, k -> a + m[i, k].numeric() * v.cells[k].numeric() }
                        val right = e.value.numeric() * v.cells[i].numeric()
                        if ((left - right).mod > 1e-6 * (1 + v.cells.maxOf { it.numeric().mod } * (1 + e.value.numeric().mod))) bad["$m"] = "λ=${e.value} v=$v"
                    }
                }
            } catch (x: MathError) { bad["$m"] = x.message!! } catch (x: RuntimeException) { bad["$m"] = "$x ${x.stackTrace.take(3)}" }
        }
        println("FUZZ slowest eigenvalues $worst ms")
        report()
    }

    /** curl grad = 0, div curl = 0 and lap = div grad, whatever the coordinates. */
    @Test fun nablaIdentities() {
        val r = Random(8)
        for (c in Coords.entries) repeat(120) {
            val atoms = when (c) {
                Coords.CARTESIAN -> listOf("x", "y", "z", "x^{2}", "sin(y)", "e^{z}", "x y", "\\f{1}{x}")
                Coords.CYLINDRICAL -> listOf("r", "z", "φ", "r^{2}", "sin(φ)", "cos(2φ)", "\\f{1}{r}", "e^{z}", "ln(r)", "\\s{r^{2}+z^{2}}")
                Coords.SPHERICAL -> listOf("r", "θ", "φ", "r^{2}", "sin(θ)", "cos(θ)", "sin(φ)", "\\f{1}{r}", "e^{-r}")
            }
            fun field() = List(r.nextInt(1, 3)) { List(r.nextInt(1, 4)) { atoms.random(r) }.joinToString(" ") }.joinToString("+")
            val f = field()
            val F = "\\m3x1{${field()}}{${field()}}{${field()}}"
            val s = c.suffix
            for (q in listOf("curl$s(grad$s($f))", "div$s(curl$s($F))", "lap$s($f)-div$s(grad$s($f))")) try {
                val v = Budget.within(4000) { Parser(Tokens.read(q), Env()).parse() }
                val at = mapOf("x" to Cx(.7), "y" to Cx(1.3), "z" to Cx(.4), "r" to Cx(1.7), "θ" to Cx(.9), "φ" to Cx(.6))
                for (e in (v as? Mat)?.cells ?: listOf(v)) if (e.numeric(at).mod > 1e-7) bad[q] = Show.row(v).toString()
            } catch (x: MathError) { bad[q] = x.message!! } catch (x: RuntimeException) { bad[q] = "$x ${x.stackTrace.take(3)}" }
        }
        report()
    }

    /** Keys mashed at random: an answer or a message, never a crash. */
    @Test fun garbage() {
        val r = Random(3)
        val keys = listOf("1", "2", "0", ".", "E", "+", "−", "×", "÷", "(", ")", "x", "y", "i", "π", "e", "=", "!", "%", "∞", "ᵀ", "•", "sin", "ln", "det", "curl", "grad", "div", "mod", "nCr", "ANS",
            "eig", "tr", "rank", "gradsph", "divcyl", "curlsph", "lapcyl", "lapsph", "r", "θ", "φ", "k", "u", "λ", "R", "conj", "Re", "\\m3x1{r}{θ}{φ}", "\\m3x3{1}{2}{3}{4}{5}{6}{7}{8}{k}",
            "\\f{1}{x}", "\\f{}{2}", "^{2}", "^{−1}", "^{x}", "\\s{x}", "\\r{3}{x}", "\\r{}{2}", "\\l{2}", "\\a{x}", "\\i{x}{x}", "\\i{}{x}", "\\I{0}{∞}{x}{x}", "\\d{x}{x^{2}}", "\\d{2}{x}", "\\D{x}{x}{}",
            "\\L{x}{0}{x}", "\\L{x}{∞}{}", "\\S{k}{1}{∞}{k}", "\\S{k}{1}{n}{x}", "\\P{k}{1}{n}{k}", "\\T{x}{0}{3}{x}", "\\R{z}{0}{x}", "poles", "<", "≥",
            "\\m2x2{1}{2}{3}{4}", "\\m3x1{x}{y}{z}", "\\m2x1{}{1}", "\\q2{x=1}{y=2}", "\\q2{x}{y=2}", "\\m1x2{1}{x}")
        repeat(20000) {
            val q = List(r.nextInt(1, 7)) { keys.random(r) }.joinToString(" ")
            try { Budget.within(1500) { Solver.run(Tokens.read(q), Env(complex = if (it % 3 == 0) setOf("x", "z") else emptySet())) } } catch (_: MathError) { } catch (x: RuntimeException) { bad[q] = "$x ${x.stackTrace.take(3)}" }
        }
        report()
    }

    private fun ask(q: String) = Solver.run(Tokens.read(q), Env())
    private fun value(q: String, x: String, v: Double): Double = try { Parser(Tokens.read(q), Env()).parse().numeric(mapOf(x to Cx(v))).let { if (Math.abs(it.im) > 1e-9 * (1 + it.mod)) Double.NaN else it.re } } catch (_: MathError) { Double.NaN }

    /** Any keys in any order, the analysis ones above all: an answer or a message, never a crash. */
    @Test fun keys() {
        val r = Random(53)
        val typed = listOf("x", "k", "n", "s", "1", "2", "3", "+", "−", "×", "(", ")", "∞", "<", ">", "≤", "≥", "=", "!", "sin", "ln", "e", "π", "poles", ",")
        var answered = 0
        // Half of the rows get their empty boxes filled, or almost none would be a question at all.
        fun fill(row: Row) { if (row.items.none { it is Glyph && it.t !in Tokens.sides || it is Box }) row.add(Glyph(listOf("x", "k", "n", "1", "2").random(r)), 0); row.items.toList().forEach { if (it is Box) it.slots.forEach(::fill) } }
        repeat(6000) { turn ->
            val e = Editor()
            try {
                repeat(r.nextInt(2, 16)) {
                    when (r.nextInt(16)) {
                        0 -> e.box(BoxKind.LIMIT, 0 to "x"); 1 -> e.box(BoxKind.LIMIT, 0 to "x", 1 to listOf("∞", "⁺", "⁻").random(r))
                        2 -> e.box(BoxKind.SUM, 0 to "k", 2 to "∞"); 3 -> e.box(BoxKind.PRODUCT, 0 to "k"); 4 -> e.box(BoxKind.TAYLOR, 0 to "x"); 5 -> e.box(BoxKind.RESIDUE, 0 to "s")
                        6 -> e.fraction(); 7 -> e.box(BoxKind.SUP); 8 -> e.right(); 9 -> if (r.nextBoolean()) e.up() else e.down(); 10 -> if (r.nextBoolean()) e.left() else e.backspace()
                        else -> e.type(typed.random(r))
                    }
                }
                if (turn % 2 == 0) { fill(e.root); e.closeParentheses() }
                val q = e.root.toString()
                if (Tokens.read(q).toString() != q) bad[q] = "reads back as ${Tokens.read(q)}"
                Budget.within(6000) { Solver.run(e.root, Env()) }
                answered++
            } catch (x: MathError) { if (x is OutOfTime) bad[e.root.toString()] = "slow" } catch (x: Throwable) { bad[e.root.toString()] = "$x ${x.stackTrace.take(3)}" }
        }
        println("KEYS $answered answered")
        assertTrue("only $answered", answered > 200)
        report()
    }

    /** Limits of sums, series of products, inequalities with limits inside: well typed, however odd. */
    @Test fun nested() {
        val r = Random(59)
        var answered = 0; var asked = 0
        val refused = HashMap<String, Int>()
        fun f(d: Int): String = if (d == 0) listOf("x", "k", "n", "s", "2", "3", "x^{2}", "\\f{1}{k}", "π").random(r) else when (r.nextInt(16)) {
            0 -> "\\L{x}{${listOf("0", "1", "∞", "0⁺", "2⁻", "n").random(r)}}{${f(d - 1)}}"
            1 -> "\\S{k}{1}{${listOf("n", "∞", "4", "2n").random(r)}}{${f(d - 1)}}"
            2 -> "\\P{k}{1}{${listOf("n", "∞", "4").random(r)}}{${f(d - 1)}}"
            3 -> "\\T{x}{${listOf("0", "1", "n").random(r)}}{${r.nextInt(0, 5)}}{${f(d - 1)}}"
            4 -> "\\R{s}{${listOf("0", "1", "−i", "n").random(r)}}{${f(d - 1)}}"
            5, 6 -> "\\f{${f(d - 1)}}{${f(d - 1)}}"; 7 -> "(${f(d - 1)})^{${listOf("2", "−1", "k", "x", "\\f{1}{2}").random(r)}}"
            8 -> "${listOf("sin", "cos", "ln", "atan", "sinh").random(r)}(${f(d - 1)})"; 9 -> "e^{${f(d - 1)}}"; 10 -> "\\a{${f(d - 1)}}"; 11 -> "(${f(d - 1)})!"
            12, 13 -> "(${f(d - 1)}+${f(d - 1)})"; else -> "(${f(d - 1)})(${f(d - 1)})"
        }
        repeat(2500) {
            val q = when (it % 5) { 0 -> "${f(2)}${listOf("<", "≥").random(r)}${f(1)}"; 1 -> "poles(${f(2)})"; else -> f(3) }
            asked++
            try { Budget.within(3000) { Solver.run(Tokens.read(q), Env()) }; answered++ } catch (x: MathError) { refused.merge(x.message ?: "", 1, Int::plus) } catch (x: Throwable) { bad[q] = "$x ${x.stackTrace.take(4)}" }
        }
        println("NESTED $answered of $asked answered, refused: ${refused.entries.sortedByDescending { it.value }.take(12)}")
        report()
    }

    /** Limits against the function's own values, closer and closer to the point. */
    @Test fun limits() {
        val r = Random(31)
        var told = 0; var silent = 0
        repeat(1200) { k ->
            fun piece(): String = when (r.nextInt(9)) {
                0 -> "x"; 1 -> "x^{2}"; 2 -> "sin(${r.nextInt(1, 4)}x)"; 3 -> "(1-cos(x))"; 4 -> "ln(1+${r.nextInt(1, 4)}x)"; 5 -> "(e^{${r.nextInt(1, 4)}x}-1)"; 6 -> "atan(x)"; 7 -> "(\\s{1+x}-1)"; else -> "(x+${r.nextInt(1, 4)})"
            }
            val f = if (r.nextBoolean()) "\\f{${piece()}${piece()}}{${piece()}${piece()}}" else "\\f{${piece()}+${piece()}}{${piece()}-${piece()}}"
            val far = k % 3 == 0
            val q = if (far) "\\L{x}{∞}{$f}" else "\\L{x}{0⁺}{$f}"
            try {
                Budget.within(4000) {
                    val a = ask(q)
                    val near = (if (far) (if ("e^" in f) listOf(60.0, 90.0, 120.0) else listOf(1.01e4, 1.03e7, 1.07e10)) else listOf(1e-3, 1e-4, 1e-5)).map { value(f, "x", it) }
                    if (near.any { !it.isFinite() }) return@within
                    told++
                    val said = a.exact.toString()
                    if (far && a.note?.contains("OSCILLATING") == true && ("sin" in f || "cos" in f)) { if (near[0] * near[1] > 0 && near[1] * near[2] > 0 && Math.abs(near[2]) > 1e4 * Math.abs(near[0]) && "sin" !in f && "cos" !in f.substringBefore("}{")) bad[q] = "${a.note} but $near" }
                    else if (!a.usable) { if (said.contains("∞") && !(Math.abs(near[2]) > Math.abs(near[0]) && (near[2] > 0) == (said == "+∞"))) bad[q] = "$said but $near" else if (!said.contains("∞")) bad[q] = "${a.note} but $near" }
                    else {
                        val v = a.value.numeric().re
                        val steps = near.map { Math.abs(it - v) }
                        // Getting closer, or already there.
                        if (!(steps[2] < steps[0] || steps[2] < 1e-6 * (1 + Math.abs(v)) || far && ("ln" in f || "e^" in f) && steps[2] < .4 * (1 + Math.abs(v)))) bad[q] = "$v but $near"
                        if (!far && steps[2] > 1e-3 * (1 + Math.abs(v))) bad[q] = "$v but $near"
                    }
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" else silent++ } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        println("LIMITS $told compared, $silent without an answer")
        report()
    }

    /** Sums up to n against adding, endless ones against adding for long. */
    @Test fun sums() {
        val r = Random(37)
        var told = 0; var silent = 0
        repeat(700) { k ->
            fun p() = "(${r.nextInt(1, 5)}k^{${r.nextInt(0, 4)}}${listOf("+", "-").random(r)}${r.nextInt(0, 6)})"
            fun line() = "(k+${r.nextInt(0, 5)})"
            val f = when (r.nextInt(7)) {
                0 -> p() + p()
                1 -> "${p()}${r.nextInt(2, 4)}^{k}"
                2 -> "\\f{${p()}}{${r.nextInt(2, 5)}^{k}}"
                3 -> "\\f{${r.nextInt(1, 5)}}{${line()}${line()}}"
                4 -> "\\f{${r.nextInt(1, 5)}}{${line()}${line()}${line()}}"
                5 -> "\\f{(-1)^{k}}{${r.nextInt(1, 4)}k+${r.nextInt(1, 4)}}"
                else -> "\\f{${p()}}{(k+${r.nextInt(0, 3)})!}"
            }
            val endless = k % 2 == 0
            val q = "\\S{k}{1}{${if (endless) "∞" else "n"}}{$f}"
            try {
                Budget.within(5000) {
                    val a = ask(q)
                    fun added(n: Int): Double { var s = 0.0; for (j in 1..n) { val v = value(f, "k", j.toDouble()); if (v.isNaN()) break; s += v }; return s }
                    if (endless) {
                        val s = added(150)
                        if (!a.usable) { if (Math.abs(s) < 3 && Math.abs(value(f, "k", 150.0)) < 1e-3) bad[q] = "${a.exact} ${a.note} but $s" }
                        else { told++; val v = a.value.numeric().re; if (Math.abs(v - s) > .06 * (1 + Math.abs(v))) bad[q] = "$v but $s" }
                    } else for (n in listOf(4, 7)) {
                        told++
                        val v = a.value.numeric(mapOf("n" to Cx(n.toDouble()))).re
                        if (Math.abs(v - added(n)) > 1e-7 * (1 + Math.abs(v))) bad[q] = "at $n: $v but ${added(n)} from ${a.exact}"
                    }
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" else silent++ } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        println("SUMS $told compared, $silent without an answer")
        report()
    }

    /** Inequalities against trying numbers. */
    @Test fun inequalities() {
        val r = Random(41)
        var told = 0; var silent = 0
        repeat(900) { _ ->
            fun line() = "(x${listOf("+", "-").random(r)}${r.nextInt(0, 5)})"
            val f = when (r.nextInt(8)) {
                0 -> line() + line() + line()
                1 -> "\\f{${line()}}{${line()}${line()}}"
                2 -> "\\a{${line()}}-\\a{2x-${r.nextInt(0, 5)}}"
                3 -> "x^{2}${listOf("+", "-").random(r)}${r.nextInt(0, 6)}x${listOf("+", "-").random(r)}${r.nextInt(0, 9)}"
                4 -> "\\s{x+${r.nextInt(0, 6)}}-${line()}"
                5 -> "ln(x+${r.nextInt(0, 4)})-${r.nextInt(0, 3)}"
                6 -> "\\f{1}{${line()}}-\\f{${r.nextInt(1, 4)}}{${line()}}"
                else -> "\\a{x^{2}-${r.nextInt(1, 9)}}-${r.nextInt(1, 6)}"
            }
            val op = listOf("<", ">", "≤", "≥").random(r)
            val q = "$f${op}0"
            try {
                Budget.within(5000) {
                    val a = ask(q)
                    told++
                    val always = a.note?.startsWith("TRUE") == true
                    for (k in 0..160) {
                        val x = -8.0137 + k * .10013
                        val v = value(f, "x", x)
                        val want = v.isFinite() && if (op == "<" || op == "≤") v < 0 else v > 0
                        val lines = a.lines.map { it.exact.toString() }
                        val got = always || if (lines.any { "≠" in it }) true else lines.any { l -> holds(l, x) }
                        if (got != want && Math.abs(v) > 1e-9) { bad[q] = "wrong at $x: $lines ${a.note}"; break }
                    }
                }
            } catch (x: MathError) { if (x is OutOfTime) bad[q] = "slow" else silent++ } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        println("INEQUALITIES $told compared, $silent without an answer")
        report()
    }

    /** "1<x≤3" at a number. */
    private fun holds(line: String, x: Double): Boolean {
        val ops = Regex("[<>≤≥=≈]").findAll(line).map { it.value }.toList()
        val sides = line.split(Regex("[<>≤≥=≈]")).map { if (it.trim() == "x") x else value(it, "x", 0.0) }
        return ops.indices.all { i -> when (ops[i]) { "<", "≤" -> sides[i] < sides[i + 1]; ">", "≥" -> sides[i] > sides[i + 1]; else -> false } }
    }

    /** Residues of random fractions add up to the one at infinity, and poles are where the bottom vanishes. */
    @Test fun residues() {
        val r = Random(43)
        repeat(250) { _ ->
            val roots = List(r.nextInt(1, 4)) { r.nextInt(-4, 5) }
            val quad = if (r.nextBoolean()) "(s^{2}+${r.nextInt(1, 4)}s+${r.nextInt(3, 9)})" else ""
            val top = "(${r.nextInt(1, 5)}s+${r.nextInt(0, 6)})"
            val q = "poles(\\f{$top}{${roots.joinToString("") { "(s-($it))" }}$quad})"
            try {
                Budget.within(5000) {
                    val a = ask(q)
                    val degree = roots.size + if (quad.isEmpty()) 0 else 2
                    val lead = top.drop(1).takeWhile { it.isDigit() }.toDouble()
                    val sum = a.lines.filter { "Res" in it.exact.toString() }.fold(Cx.ZERO) { s, l -> s + Parser(Tokens.read(l.exact.toString().substringAfterLast(if ("Res≈" in l.exact.toString()) "≈" else "=")), Env()).parse().numeric() }
                    val want = if (degree == 2) lead else if (degree > 2) 0.0 else return@within
                    if (!close(Cx(want), sum)) bad[q] = "residues add up to $sum, not $want: ${a.lines.map { it.exact }}"
                }
            } catch (x: MathError) { bad[q] = x.message ?: "" } catch (x: RuntimeException) { bad[q] = x.toString() }
        }
        report()
    }
}
