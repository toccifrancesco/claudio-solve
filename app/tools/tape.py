"""The tape's notation (see edit/Tree.kt) read into SymPy, by a parser that shares nothing with the app's."""
import re
import sympy as sp

NAMES = {n: sp.Symbol(n, real=True) for n in "xyztuvwrspqmnkhgfdabcθφλωαβγδεζηκμνξρστχψXYZABCDFGHIJKLMNPQRSTUVWΓΔΦΩ"}
x, y, z, t, a, b, c = (NAMES[n] for n in "xyztabc")
NAMES |= dict(e=sp.E, π=sp.pi, i=sp.I)
FUNCTIONS = {n: getattr(sp, n) for n in "sin cos tan asin acos atan sinh cosh tanh asinh acosh atanh arg".split()}
FUNCTIONS |= {"ln": sp.log, "log": lambda v: sp.log(v, 10), "Re": sp.re, "Im": sp.im, "conj": sp.conjugate}


def group(s, i):
    """The text in the braces that open at i, and where they end."""
    assert s[i] == "{", s[i:]
    depth, j = 0, i
    while True:
        depth += {"{": 1, "}": -1}.get(s[j], 0)
        j += 1
        if depth == 0:
            return s[i + 1:j - 1], j


def read(s):
    """Tape notation to SymPy."""
    s = s.replace(" ", "")
    i = 0

    def total():
        nonlocal i
        sign = 1
        if i < len(s) and s[i] in "+-":
            sign = -1 if s[i] == "-" else 1
            i += 1
        v = sign * term()
        while i < len(s) and s[i] in "+-":
            op = s[i]
            i += 1
            v = v + term() if op == "+" else v - term()
        return v

    def term():
        nonlocal i
        v = atom()
        while i < len(s) and s[i] not in "+-)":
            if s[i] in "*/":
                op = s[i]
                i += 1
                v = v * atom() if op == "*" else v / atom()
            else:
                v = v * atom()
        return v

    def post(v):
        nonlocal i
        while i < len(s) and s[i] in "^!%":
            if s[i] == "^":
                e, i = group(s, i + 1)
                v = v ** read(e)
            else:
                v = sp.factorial(v) if s[i] == "!" else v / 100
                i += 1
        return v

    def atom():
        nonlocal i
        if s[i] == "(":
            i += 1
            v = total()
            i += 1
            return post(v)
        if s[i] == "\\":
            k = s[i + 1]
            g1, i = group(s, i + 2)
            if k in "frd":
                g2, i = group(s, i)
            v = {"f": lambda: read(g1) / read(g2), "s": lambda: sp.sqrt(read(g1)), "a": lambda: sp.Abs(read(g1)),
                 "r": lambda: read(g2) ** (1 / read(g1)), "l": lambda: sp.log(atom(), read(g1)),
                 "d": lambda: sp.diff(read(g2), read(g1))}[k]()
            return post(v)
        m = re.match(r"\d+(\.\d+)?(E-?\d+)?", s[i:])
        if m:
            i += m.end()
            return post(sp.Rational(m.group().replace("E", "e")))
        for n in sorted(FUNCTIONS, key=len, reverse=True):
            if s.startswith(n, i):
                i += len(n)
                assert s[i] == "("
                i += 1
                v = total()
                i += 1
                return post(FUNCTIONS[n](v))
        v = NAMES[s[i]]
        i += 1
        return post(v)

    v = total()
    assert i == len(s), (s, i)
    return v


def num(v):
    w = complex(sp.N(v, 25))
    return f"{w.real!r} {w.imag!r}"
