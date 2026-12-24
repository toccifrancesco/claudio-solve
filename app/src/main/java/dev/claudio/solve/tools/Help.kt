package dev.claudio.solve.tools

/** The help page: what there is to know, each thing with something to try. */
object Help {
    enum class Place { NONE, BASIC, SCI, SYM, CODE, FLOAT, TEXT }

    /** [line] opens on the display of [place]; on the programmer's it starts with base and size, as in "HEX 16u FF AND F". */
    class Entry(val text: String, val line: String = "", val place: Place = Place.NONE, val key: String? = null)
    class Topic(val name: String, val entries: List<Entry>)

    private fun basic(line: String, text: String) = Entry(text, line, Place.BASIC)
    private fun sci(line: String, text: String) = Entry(text, line, Place.SCI)
    private fun sym(line: String, text: String) = Entry(text, line, Place.SYM)
    private fun code(line: String, text: String) = Entry(text, line, Place.CODE)
    private fun tip(key: String, text: String) = Entry(text, key = key)

    val topics = listOf(
        Topic("start", listOf(
            basic("(2+3)×4", "The grey result follows what you type. = keeps it and moves it to the tape above."),
            basic("200+10%", "A percentage after + or − is taken of what comes before it: 220. After × it is just a hundredth."),
            sci("\\f{1}{3}+\\f{1}{6}", "Results are exact: fractions, roots, π and e stay as they are. ≈ shows the decimals large instead."),
            sci("\\s{-9}+2", "Complex numbers come by themselves. The imaginary unit is j, or i if you hold ≈."),
            sym("x^{2}-5x+6=0", "SYM solves. Type an equation with its = and press SOLVE. Yellow keys are letters."),
            sym("\\i{x cos(x)}{x}", "STEPS, under a result, shows how it was found. GRAPH appears when there is something to draw."),
            tip("TOOLS", "Tables of formulas, units and constants. Tap a unit's value or a constant to use it in the line you were writing."),
        )),
        Topic("keys", listOf(
            tip("HOLD A KEY", "types what its corner shows. 2ND does the same for one tap."),
            tip("TAP THE LINE", "moves the cursor there. > and < move it too, also out of a fraction, a root or a power."),
            tip("TAP THE TAPE", "brings back a question to edit it, or a result to use it."),
            tip("HOLD AC", "clears the tape. AC alone clears the line."),
            tip("ANS", "is the last result, exact. Starting a line with + × ÷ goes on from it."),
            tip("TAP THE x IN dx", "in derivatives, integrals, sums and limits, then type another letter."),
            tip("A…ω", "opens all the letters, Greek too. They are real numbers: hold one to make it complex."),
            tip("HOLD ≈", "to write i instead of j."),
            tip("GRAPH", "drag to move, pinch to zoom, tap a curve and drag to read it. FIT goes back. Letters get a ruler: drag it."),
        )),
        Topic("equations", listOf(
            sym("x^{3}=8", "All the solutions, complex ones included."),
            sym("sin(x)=\\f{1}{2}", "Endless solutions are written with k, any whole number."),
            sym("a x^{2}+b x+c=0", "With several letters, SOLVE FOR picks the unknown."),
            sym("\\q2{x+y=5}{x-y=1}", "Systems have their own key. Hold it for up to 6 equations."),
            sym("\\f{x-1}{x+2}≥0", "Inequalities: the signs are behind the lim Σ key."),
        )),
        Topic("calculus", listOf(
            sym("\\d{x}{x^{2}sin(x)}", "A derivative. Hold its key for the value at a point."),
            sym("\\i{x e^{x}}{x}", "An integral. Hold its key for the one between two limits."),
            sym("\\I{0}{∞}{e^{-x^{2}}}{x}", "∞ is allowed. When there is no formula you get the number, with ≈."),
            sym("\\L{x}{0}{\\f{sin(x)}{x}}", "Limits, sums, products and series are behind the lim Σ key."),
            sym("\\S{k}{1}{∞}{\\f{1}{k^{2}}}", "An endless sum. The steps say why it converges."),
            sym("\\T{x}{0}{5}{sin(x)}", "A Taylor series: the order on top, the point below. Its graph lies over the function."),
        )),
        Topic("vectors", listOf(
            sym("\\m3x1{1}{2}{3}×\\m3x1{4}{5}{6}", "× between vectors is the cross product. Hold × for the dot product."),
            sym("\\m2x2{1}{2}{3}{4}^{-1}", "Matrices up to 6×6: hold the vector key for the size. To the power −1, the inverse."),
            sym("eig(\\m2x2{2}{1}{1}{2})", "Eigenvalues with their eigenvectors: hold the ∇ key."),
            sym("div(\\m3x1{x y}{y z}{z x})", "The ∇ key asks for the coordinates, then gradient, divergence, curl or laplacian."),
        )),
        Topic("signals", listOf(
            sym("\\q2{y′+2y=1}{y(0)=0}", "A differential equation with its starting value, from the y′ ℒ key."),
            sym("laplace(e^{-t}sin(2t))", "Laplace and Fourier transforms, both ways, with the step u(t) and the impulse δ(t)."),
            sym("\\F{t}{-π}{π}{5}{t}", "The Fourier series of a periodic signal: 5 harmonics, one period from −π to π."),
            sym("bode(\\f{10}{s(s+2)})", "The Bode and Nyquist diagrams of H(s), with the margins of the loop. Open GRAPH."),
        )),
        Topic("code", listOf(
            code("HEX 16u DEAD AND FF 0 0", "Whole numbers in HEX, DEC, OCT and BIN at once: tap one to type in it. BITS turns the keys into bits."),
            code("DEC 8u 200 + 100", "Every size has an end. When a result doesn't fit, a line says what it should have been."),
            code("DEC 32s 1 << 4 OR 3", "What comes first is as in C: × ÷, + −, shifts, AND, XOR, OR."),
            Entry("How a number is really stored, bit by bit, and how far that is from what you typed.", "0.1", Place.FLOAT),
            Entry("The codes behind any character, emoji included.", "aé€😀", Place.TEXT),
        )),
        Topic("conventions", listOf(
            tip("ANGLES", "DEG or RAD in SCI, on its key. Always radians in SYM: calculus only works in them."),
            sym("1÷2π", "A product without its × is done before ÷: this is 1÷(2π). Type 1÷2×π for the other one."),
            sci("log(1000)", "log is in base 10, ln in base e. The key beside log takes any base."),
            sci("ln(-1)", "Many complex answers are possible: this gives the principal one, with its angle between −π and π."),
            sci("\\r{3}{-8}", "Odd roots of negative numbers are the real ones: −2. The power 1/3 gives the principal complex value."),
            tip("j OR i", "j, as engineers write it. Hold ≈ for i."),
            tip("SPHERICAL", "θ is measured down from the z axis, φ around it. Many books swap the two."),
            sym("fourier(e^{-t}step(t))", "In ω, with no factor in front and 1/2π on the way back. X(ω), behind the y′ ℒ key, changes to hertz."),
            tip("u(0)", "is ½. An impulse at 0 counts in full for Laplace."),
            sym("nyquist(\\f{5}{(s+1)^{3}})", "Stability and margins are of the loop closed with unit negative feedback."),
            tip("CONSTANTS", "CODATA 2022, in SI units."),
        )),
    )
}
