package dev.claudio.solve.tools

import dev.claudio.solve.edit.Row
import dev.claudio.solve.edit.Tokens

/** A line of the tables, in the tape's notation; [note] says when it holds. FormulaTest works them all out numerically. */
class Formula(val math: String, val note: String?) {
    val row: Row by lazy { Tokens.read(math) }
}

class Section(val title: String, val formulas: List<Formula>)

/** One formula per line, "# " starts a section, " | " starts a note. */
class Chapter(val name: String, text: String) {
    val sections: List<Section> by lazy {
        val out = mutableListOf<Pair<String, MutableList<Formula>>>()
        text.trimIndent().lines().filter { it.isNotBlank() }.forEach { l ->
            if (l.startsWith("# ")) out += l.drop(2) to mutableListOf()
            else l.split(" | ").let { out.last().second += Formula(it[0].trim(), it.getOrNull(1)?.trim()) }
        }
        out.map { Section(it.first, it.second) }
    }
}

object Formulas {
    val chapters = listOf(
        Chapter("trigonometry", """
            # basics
            sin^{2}(x)+cos^{2}(x)=1
            tan(x)=\f{sin(x)}{cos(x)}
            1+tan^{2}(x)=\f{1}{cos^{2}(x)}
            "sec"(x)=\f{1}{cos(x)}
            "csc"(x)=\f{1}{sin(x)}
            "cot"(x)=\f{cos(x)}{sin(x)}
            # values
            sin(\f{π}{6})=cos(\f{π}{3})=\f{1}{2}
            sin(\f{π}{4})=cos(\f{π}{4})=\f{\s{2}}{2}
            sin(\f{π}{3})=cos(\f{π}{6})=\f{\s{3}}{2}
            tan(\f{π}{6})=\f{\s{3}}{3}
            tan(\f{π}{4})=1
            tan(\f{π}{3})=\s{3}
            sin(\f{π}{12})=\f{\s{6}-\s{2}}{4}
            cos(\f{π}{12})=\f{\s{6}+\s{2}}{4}
            # shifts
            sin(-x)=-sin(x)
            cos(-x)=cos(x)
            sin(\f{π}{2}-x)=cos(x)
            cos(\f{π}{2}-x)=sin(x)
            sin(x+\f{π}{2})=cos(x)
            cos(x+\f{π}{2})=-sin(x)
            sin(π-x)=sin(x)
            cos(π-x)=-cos(x)
            tan(x+π)=tan(x)
            # sum and difference
            sin(α±β)=sin(α)cos(β)±cos(α)sin(β)
            cos(α±β)=cos(α)cos(β)∓sin(α)sin(β)
            tan(α±β)=\f{tan(α)±tan(β)}{1∓tan(α)tan(β)}
            # double and triple angle
            sin(2x)=2sin(x)cos(x)
            cos(2x)=cos^{2}(x)-sin^{2}(x)
            cos(2x)=2cos^{2}(x)-1=1-2sin^{2}(x)
            tan(2x)=\f{2tan(x)}{1-tan^{2}(x)}
            sin(3x)=3sin(x)-4sin^{3}(x)
            cos(3x)=4cos^{3}(x)-3cos(x)
            # lowering powers
            sin^{2}(x)=\f{1-cos(2x)}{2}
            cos^{2}(x)=\f{1+cos(2x)}{2}
            tan^{2}(x)=\f{1-cos(2x)}{1+cos(2x)}
            sin^{3}(x)=\f{3sin(x)-sin(3x)}{4}
            cos^{3}(x)=\f{3cos(x)+cos(3x)}{4}
            # half angle
            sin^{2}(\f{x}{2})=\f{1-cos(x)}{2}
            cos^{2}(\f{x}{2})=\f{1+cos(x)}{2}
            tan(\f{x}{2})=\f{sin(x)}{1+cos(x)}=\f{1-cos(x)}{sin(x)}
            # with t = tan(x/2)
            sin(x)=\f{2t}{1+t^{2}}
            cos(x)=\f{1-t^{2}}{1+t^{2}}
            tan(x)=\f{2t}{1-t^{2}}
            "dx"=\f{2}{1+t^{2}}"dt"
            # product to sum
            sin(α)sin(β)=\f{cos(α-β)-cos(α+β)}{2}
            cos(α)cos(β)=\f{cos(α-β)+cos(α+β)}{2}
            sin(α)cos(β)=\f{sin(α+β)+sin(α-β)}{2}
            # sum to product
            sin(α)+sin(β)=2sin(\f{α+β}{2})cos(\f{α-β}{2})
            sin(α)-sin(β)=2cos(\f{α+β}{2})sin(\f{α-β}{2})
            cos(α)+cos(β)=2cos(\f{α+β}{2})cos(\f{α-β}{2})
            cos(α)-cos(β)=-2sin(\f{α+β}{2})sin(\f{α-β}{2})
            a sin(x)+b cos(x)=\s{a^{2}+b^{2}}sin(x+φ) | tan φ = b/a, with a > 0
            # inverse
            asin(x)+acos(x)=\f{π}{2}
            atan(x)+atan(\f{1}{x})=\f{π}{2} | x > 0
            sin(acos(x))=cos(asin(x))=\s{1-x^{2}}
            cos(atan(x))=\f{1}{\s{1+x^{2}}}
            sin(atan(x))=\f{x}{\s{1+x^{2}}}
            # triangles
            \f{a}{sin(α)}=\f{b}{sin(β)}=\f{c}{sin(γ)} | law of sines; α faces a, β faces b, γ faces c
            c^{2}=a^{2}+b^{2}-2a b cos(γ) | law of cosines
            S=\f{1}{2}a b sin(γ) | S is the area
            S=\s{p(p-a)(p-b)(p-c)} | p is half the perimeter
        """),
        Chapter("derivatives", """
            # rules
            \d{x}{(a f+b g)}=a f′+b g′
            \d{x}{(f g)}=f′g+f g′
            \d{x}{\f{f}{g}}=\f{f′g-f g′}{g^{2}}
            \d{x}{f(g(x))}=f′(g(x))g′(x)
            \d{x}{f^{n}}=n f^{n-1}f′
            \d{x}{\f{1}{f}}=-\f{f′}{f^{2}}
            \d{x}{f^{g}}=f^{g}(g′ln(f)+\f{g f′}{f}) | f > 0
            \d{x}{\I{a}{g}{f(t)}{t}}=f(g)g′
            # powers, exponentials, logarithms
            \d{x}{x^{n}}=n x^{n-1}
            \d{x}{\f{1}{x}}=-\f{1}{x^{2}}
            \d{x}{\s{x}}=\f{1}{2\s{x}}
            \d{x}{e^{x}}=e^{x}
            \d{x}{a^{x}}=a^{x}ln(a)
            \d{x}{x^{x}}=x^{x}(ln(x)+1)
            \d{x}{ln\a{x}}=\f{1}{x}
            \d{x}{\l{a}(x)}=\f{1}{x ln(a)}
            \d{x}{\a{x}}=\f{x}{\a{x}} | x ≠ 0
            # trigonometric
            \d{x}{sin(x)}=cos(x)
            \d{x}{cos(x)}=-sin(x)
            \d{x}{tan(x)}=\f{1}{cos^{2}(x)}=1+tan^{2}(x)
            \d{x}{"cot"(x)}=-\f{1}{sin^{2}(x)}
            \d{x}{"sec"(x)}="sec"(x)tan(x)
            \d{x}{"csc"(x)}=-"csc"(x)"cot"(x)
            # inverse trigonometric
            \d{x}{asin(x)}=\f{1}{\s{1-x^{2}}}
            \d{x}{acos(x)}=-\f{1}{\s{1-x^{2}}}
            \d{x}{atan(x)}=\f{1}{1+x^{2}}
            # hyperbolic
            \d{x}{sinh(x)}=cosh(x)
            \d{x}{cosh(x)}=sinh(x)
            \d{x}{tanh(x)}=\f{1}{cosh^{2}(x)}=1-tanh^{2}(x)
            \d{x}{asinh(x)}=\f{1}{\s{x^{2}+1}}
            \d{x}{acosh(x)}=\f{1}{\s{x^{2}-1}} | x > 1
            \d{x}{atanh(x)}=\f{1}{1-x^{2}} | |x| < 1
        """),
        Chapter("integrals", """
            # methods, add C to every indefinite one
            \i{f g′}{x}=f g-\i{f′g}{x} | by parts
            \i{f(g(x))g′(x)}{x}=\i{f(u)}{u} | substitution, u = g(x)
            \i{\f{f′}{f}}{x}=ln\a{f}
            \i{f^{n}f′}{x}=\f{f^{n+1}}{n+1} | n ≠ −1
            # powers, exponentials, logarithms
            \i{x^{n}}{x}=\f{x^{n+1}}{n+1} | n ≠ −1
            \i{\f{1}{x}}{x}=ln\a{x}
            \i{\f{1}{a x+b}}{x}=\f{1}{a}ln\a{a x+b}
            \i{e^{a x}}{x}=\f{e^{a x}}{a}
            \i{a^{x}}{x}=\f{a^{x}}{ln(a)}
            \i{ln(x)}{x}=x ln(x)-x
            \i{x^{n}ln(x)}{x}=x^{n+1}(\f{ln(x)}{n+1}-\f{1}{(n+1)^{2}}) | n ≠ −1
            \i{x e^{a x}}{x}=\f{a x-1}{a^{2}}e^{a x}
            # trigonometric
            \i{sin(x)}{x}=-cos(x)
            \i{cos(x)}{x}=sin(x)
            \i{tan(x)}{x}=-ln\a{cos(x)}
            \i{"cot"(x)}{x}=ln\a{sin(x)}
            \i{\f{1}{cos(x)}}{x}=ln\a{\f{1}{cos(x)}+tan(x)}
            \i{\f{1}{sin(x)}}{x}=ln\a{tan(\f{x}{2})}
            \i{sin^{2}(x)}{x}=\f{x}{2}-\f{sin(2x)}{4}
            \i{cos^{2}(x)}{x}=\f{x}{2}+\f{sin(2x)}{4}
            \i{tan^{2}(x)}{x}=tan(x)-x
            \i{\f{1}{cos^{2}(x)}}{x}=tan(x)
            \i{\f{1}{sin^{2}(x)}}{x}=-"cot"(x)
            \i{x sin(a x)}{x}=\f{sin(a x)}{a^{2}}-\f{x cos(a x)}{a}
            \i{x cos(a x)}{x}=\f{cos(a x)}{a^{2}}+\f{x sin(a x)}{a}
            \i{e^{a x}sin(b x)}{x}=\f{e^{a x}(a sin(b x)-b cos(b x))}{a^{2}+b^{2}}
            \i{e^{a x}cos(b x)}{x}=\f{e^{a x}(a cos(b x)+b sin(b x))}{a^{2}+b^{2}}
            # inverse functions
            \i{asin(x)}{x}=x asin(x)+\s{1-x^{2}}
            \i{acos(x)}{x}=x acos(x)-\s{1-x^{2}}
            \i{atan(x)}{x}=x atan(x)-\f{1}{2}ln(1+x^{2})
            # hyperbolic
            \i{sinh(x)}{x}=cosh(x)
            \i{cosh(x)}{x}=sinh(x)
            \i{tanh(x)}{x}=ln(cosh(x))
            # squares and roots, a > 0
            \i{\f{1}{x^{2}+a^{2}}}{x}=\f{1}{a}atan(\f{x}{a})
            \i{\f{1}{x^{2}-a^{2}}}{x}=\f{1}{2a}ln\a{\f{x-a}{x+a}}
            \i{\f{x}{x^{2}±a^{2}}}{x}=\f{1}{2}ln\a{x^{2}±a^{2}}
            \i{\f{1}{\s{a^{2}-x^{2}}}}{x}=asin(\f{x}{a})
            \i{\f{1}{\s{x^{2}±a^{2}}}}{x}=ln\a{x+\s{x^{2}±a^{2}}}
            \i{\s{a^{2}-x^{2}}}{x}=\f{x}{2}\s{a^{2}-x^{2}}+\f{a^{2}}{2}asin(\f{x}{a})
            \i{\s{x^{2}±a^{2}}}{x}=\f{x}{2}\s{x^{2}±a^{2}}±\f{a^{2}}{2}ln\a{x+\s{x^{2}±a^{2}}}
            # definite
            \I{-∞}{∞}{e^{-a x^{2}}}{x}=\s{\f{π}{a}} | a > 0
            \I{0}{∞}{x^{n}e^{-a x}}{x}=\f{n!}{a^{n+1}} | a > 0
            \I{0}{∞}{\f{1}{1+x^{2}}}{x}=\f{π}{2}
            \I{0}{∞}{\f{sin(x)}{x}}{x}=\f{π}{2}
            \I{0}{2π}{sin^{2}(n x)}{x}=\I{0}{2π}{cos^{2}(n x)}{x}=π | n = 1, 2, 3…
            \I{0}{2π}{sin(m x)sin(n x)}{x}=0 | m ≠ n whole; the same for cosines
            \I{0}{2π}{sin(m x)cos(n x)}{x}=0
        """),
        Chapter("series", """
            # power series
            e^{x}=\S{k}{0}{∞}{\f{x^{k}}{k!}}
            sin(x)=\S{k}{0}{∞}{\f{(-1)^{k}x^{2k+1}}{(2k+1)!}}
            cos(x)=\S{k}{0}{∞}{\f{(-1)^{k}x^{2k}}{(2k)!}}
            sinh(x)=\S{k}{0}{∞}{\f{x^{2k+1}}{(2k+1)!}}
            cosh(x)=\S{k}{0}{∞}{\f{x^{2k}}{(2k)!}}
            \f{1}{1-x}=\S{k}{0}{∞}{x^{k}} | |x| < 1
            \f{1}{1+x}=\S{k}{0}{∞}{(-1)^{k}x^{k}} | |x| < 1
            ln(1+x)=\S{k}{1}{∞}{\f{(-1)^{k+1}x^{k}}{k}} | −1 < x ≤ 1
            atan(x)=\S{k}{0}{∞}{\f{(-1)^{k}x^{2k+1}}{2k+1}} | |x| ≤ 1
            atanh(x)=\S{k}{0}{∞}{\f{x^{2k+1}}{2k+1}} | |x| < 1
            f(x)=\S{k}{0}{∞}{\f{f^{(k)}(a)}{k!}(x-a)^{k}} | Taylor series around a
            # first terms, near x = 0
            e^{x}=1+x+\f{x^{2}}{2}+\f{x^{3}}{6}+…
            sin(x)=x-\f{x^{3}}{6}+\f{x^{5}}{120}-…
            cos(x)=1-\f{x^{2}}{2}+\f{x^{4}}{24}-…
            tan(x)=x+\f{x^{3}}{3}+\f{2x^{5}}{15}+…
            asin(x)=x+\f{x^{3}}{6}+\f{3x^{5}}{40}+…
            ln(1+x)=x-\f{x^{2}}{2}+\f{x^{3}}{3}-…
            (1+x)^{a}=1+a x+\f{a(a-1)}{2}x^{2}+…
            \s{1+x}=1+\f{x}{2}-\f{x^{2}}{8}+…
            \f{1}{\s{1+x}}=1-\f{x}{2}+\f{3x^{2}}{8}-…
            # finite sums
            \S{k}{1}{n}{k}=\f{n(n+1)}{2}
            \S{k}{1}{n}{k^{2}}=\f{n(n+1)(2n+1)}{6}
            \S{k}{1}{n}{k^{3}}=\f{n^{2}(n+1)^{2}}{4}
            \S{k}{1}{n}{(2k-1)}=n^{2}
            \S{k}{0}{n}{q^{k}}=\f{1-q^{n+1}}{1-q} | q ≠ 1
            # infinite sums
            \S{k}{0}{∞}{q^{k}}=\f{1}{1-q} | |q| < 1
            \S{k}{1}{∞}{k q^{k}}=\f{q}{(1-q)^{2}} | |q| < 1
            \S{k}{1}{∞}{\f{1}{k^{2}}}=\f{π^{2}}{6}
            \S{k}{1}{∞}{\f{1}{k^{4}}}=\f{π^{4}}{90}
            \S{k}{1}{∞}{\f{(-1)^{k+1}}{k}}=ln(2)
            \S{k}{0}{∞}{\f{(-1)^{k}}{2k+1}}=\f{π}{4}
            \S{k}{0}{∞}{\f{1}{k!}}=e
            \S{k}{1}{∞}{\f{1}{k(k+1)}}=1
            # does it converge?
            \S{k}{1}{∞}{\f{1}{k^{p}}} | converges only for p > 1
            \L{k}{∞}{\a{\f{a_{k+1}}{a_{k}}}}<1 | ratio test: the sum of aₖ converges; above 1 it does not
            \L{k}{∞}{\r{k}{\a{a_{k}}}}<1 | root test, the same way
            # Fourier series, period T, ω = 2π/T
            f(t)=\f{a_{0}}{2}+\S{n}{1}{∞}{(a_{n}cos(n ω t)+b_{n}sin(n ω t))}
            a_{n}=\f{2}{T}\I{0}{T}{f(t)cos(n ω t)}{t}
            b_{n}=\f{2}{T}\I{0}{T}{f(t)sin(n ω t)}{t}
        """),
        Chapter("limits", """
            # at zero
            \L{x}{0}{\f{sin(x)}{x}}=1
            \L{x}{0}{\f{tan(x)}{x}}=1
            \L{x}{0}{\f{1-cos(x)}{x^{2}}}=\f{1}{2}
            \L{x}{0}{\f{e^{x}-1}{x}}=1
            \L{x}{0}{\f{a^{x}-1}{x}}=ln(a)
            \L{x}{0}{\f{ln(1+x)}{x}}=1
            \L{x}{0}{\f{(1+x)^{a}-1}{x}}=a
            \L{x}{0}{x^{a}ln(x)}=0 | a > 0, from the right
            # at infinity
            \L{x}{∞}{(1+\f{1}{x})^{x}}=e
            \L{x}{∞}{(1+\f{a}{x})^{x}}=e^{a}
            \L{x}{∞}{\f{ln(x)}{x^{a}}}=0 | a > 0
            \L{x}{∞}{\f{x^{n}}{e^{x}}}=0
            \L{x}{∞}{\r{x}{x}}=1
            # l'Hôpital
            \L{x}{a}{\f{f}{g}}=\L{x}{a}{\f{f′}{g′}} | when f/g tends to 0/0 or ∞/∞
        """),
        Chapter("algebra", """
            # products
            (a±b)^{2}=a^{2}±2a b+b^{2}
            (a±b)^{3}=a^{3}±3a^{2}b+3a b^{2}±b^{3}
            a^{2}-b^{2}=(a-b)(a+b)
            a^{3}±b^{3}=(a±b)(a^{2}∓a b+b^{2})
            a^{n}-b^{n}=(a-b)\S{k}{0}{n-1}{a^{n-1-k}b^{k}}
            (a+b)^{n}=\S{k}{0}{n}{\f{n!}{k!(n-k)!}a^{n-k}b^{k}}
            # quadratics, a x² + b x + c = 0
            x_{"1,2"}=\f{-b±\s{b^{2}-4a c}}{2a}
            x_{1}+x_{2}=-\f{b}{a}
            x_{1}x_{2}=\f{c}{a}
            a x^{2}+b x+c=a(x-x_{1})(x-x_{2})
            x^{2}+b x+c=(x+\f{b}{2})^{2}+c-\f{b^{2}}{4}
            # powers and roots
            a^{m}a^{n}=a^{m+n}
            \f{a^{m}}{a^{n}}=a^{m-n}
            (a^{m})^{n}=a^{m n}
            a^{-n}=\f{1}{a^{n}}
            a^{\f{m}{n}}=\r{n}{a^{m}} | a > 0
            \s{a b}=\s{a}\s{b} | a, b ≥ 0
            \f{1}{\s{a}+\s{b}}=\f{\s{a}-\s{b}}{a-b}
            # logarithms
            ln(x y)=ln(x)+ln(y)
            ln(\f{x}{y})=ln(x)-ln(y)
            ln(x^{n})=n ln(x) | x > 0
            \l{b}(x)=\f{ln(x)}{ln(b)}
            \l{b}(a)=\f{1}{\l{a}(b)}
            b^{\l{b}(x)}=x
            a^{x}=e^{x ln(a)}
            # 2×2 matrices
            det(\m2x2{a}{b}{c}{d})=a d-b c
            \m2x2{a}{b}{c}{d}^{-1}=\f{1}{a d-b c}\m2x2{d}{-b}{-c}{a}
        """),
        Chapter("complex", """
            # Euler
            e^{i x}=cos(x)+i sin(x)
            e^{i π}+1=0
            cos(x)=\f{e^{i x}+e^{-i x}}{2}
            sin(x)=\f{e^{i x}-e^{-i x}}{2i}
            (cos(x)+i sin(x))^{n}=cos(n x)+i sin(n x) | de Moivre, n whole
            # z = a + jb
            z=a+i b=r e^{i φ}
            r=\a{z}=\s{a^{2}+b^{2}}
            φ=arg(z)
            conj(z)=a-i b=r e^{-i φ}
            z conj(z)=\a{z}^{2}
            \f{1}{z}=\f{a-i b}{a^{2}+b^{2}}
            z^{n}=r^{n}e^{i n φ}
            ln(z)=ln(r)+i φ
            \r{n}{z}=\r{n}{r}e^{\f{i(φ+2π k)}{n}} | n roots, k = 0 … n−1
            # handy
            \f{1}{i}=-i
            \s{i}=\f{1+i}{\s{2}}
            i^{i}=e^{-\f{π}{2}}
        """),
        Chapter("hyperbolic", """
            # definitions
            sinh(x)=\f{e^{x}-e^{-x}}{2}
            cosh(x)=\f{e^{x}+e^{-x}}{2}
            tanh(x)=\f{sinh(x)}{cosh(x)}
            # identities
            cosh^{2}(x)-sinh^{2}(x)=1
            1-tanh^{2}(x)=\f{1}{cosh^{2}(x)}
            sinh(x±y)=sinh(x)cosh(y)±cosh(x)sinh(y)
            cosh(x±y)=cosh(x)cosh(y)±sinh(x)sinh(y)
            tanh(x±y)=\f{tanh(x)±tanh(y)}{1±tanh(x)tanh(y)}
            sinh(2x)=2sinh(x)cosh(x)
            cosh(2x)=cosh^{2}(x)+sinh^{2}(x)
            sinh^{2}(x)=\f{cosh(2x)-1}{2}
            cosh^{2}(x)=\f{cosh(2x)+1}{2}
            # inverse
            asinh(x)=ln(x+\s{x^{2}+1})
            acosh(x)=ln(x+\s{x^{2}-1}) | x ≥ 1
            atanh(x)=\f{1}{2}ln(\f{1+x}{1-x}) | |x| < 1
            # and the circular ones
            sin(i x)=i sinh(x)
            cos(i x)=cosh(x)
            sinh(i x)=i sin(x)
            cosh(i x)=cos(x)
        """),
        Chapter("vectors", """
            # products
            u•v=u_{x}v_{x}+u_{y}v_{y}+u_{z}v_{z}=\a{u}\a{v}cos(θ)
            \a{u×v}=\a{u}\a{v}sin(θ)
            u×v=\m3x1{u_{y}v_{z}-u_{z}v_{y}}{u_{z}v_{x}-u_{x}v_{z}}{u_{x}v_{y}-u_{y}v_{x}}
            u•(v×w)=v•(w×u)=w•(u×v)
            u×(v×w)=(u•w)v-(u•v)w
            # Cartesian (x, y, z)
            grad(f)=\m3x1{\d{∂x}{f}}{\d{∂y}{f}}{\d{∂z}{f}}
            div(F)=\d{∂x}{F_{x}}+\d{∂y}{F_{y}}+\d{∂z}{F_{z}}
            curl(F)=\m3x1{\d{∂y}{F_{z}}-\d{∂z}{F_{y}}}{\d{∂z}{F_{x}}-\d{∂x}{F_{z}}}{\d{∂x}{F_{y}}-\d{∂y}{F_{x}}}
            # cylindrical (r, φ, z)
            grad(f)=\m3x1{\d{∂r}{f}}{\f{1}{r}\d{∂φ}{f}}{\d{∂z}{f}}
            div(F)=\f{1}{r}\d{∂r}{(r F_{r})}+\f{1}{r}\d{∂φ}{F_{φ}}+\d{∂z}{F_{z}}
            curl(F)=\m3x1{\f{1}{r}\d{∂φ}{F_{z}}-\d{∂z}{F_{φ}}}{\d{∂z}{F_{r}}-\d{∂r}{F_{z}}}{\f{1}{r}(\d{∂r}{(r F_{φ})}-\d{∂φ}{F_{r}})}
            lap(f)=\f{1}{r}\d{∂r}{(r\d{∂r}{f})}+\f{1}{r^{2}}\d{∂φ}{\d{∂φ}{f}}+\d{∂z}{\d{∂z}{f}}
            # spherical (r, θ, φ), θ from the z axis
            grad(f)=\m3x1{\d{∂r}{f}}{\f{1}{r}\d{∂θ}{f}}{\f{1}{r sin(θ)}\d{∂φ}{f}}
            div(F)=\f{1}{r^{2}}\d{∂r}{(r^{2}F_{r})}+\f{1}{r sin(θ)}\d{∂θ}{(F_{θ}sin(θ))}+\f{1}{r sin(θ)}\d{∂φ}{F_{φ}}
            curl(F)=\m3x1{\f{1}{r sin(θ)}(\d{∂θ}{(F_{φ}sin(θ))}-\d{∂φ}{F_{θ}})}{\f{1}{r}(\f{1}{sin(θ)}\d{∂φ}{F_{r}}-\d{∂r}{(r F_{φ})})}{\f{1}{r}(\d{∂r}{(r F_{θ})}-\d{∂θ}{F_{r}})}
            lap(f)=\f{1}{r^{2}}\d{∂r}{(r^{2}\d{∂r}{f})}+\f{1}{r^{2}sin(θ)}\d{∂θ}{(sin(θ)\d{∂θ}{f})}+\f{1}{r^{2}sin^{2}(θ)}\d{∂φ}{\d{∂φ}{f}}
            # identities
            curl(grad(f))=0
            div(curl(F))=0
            lap(f)=div(grad(f))
            div(f F)=grad(f)•F+f div(F)
            curl(f F)=grad(f)×F+f curl(F)
            curl(curl(F))=grad(div(F))-lap(F)
        """),
    )
}
