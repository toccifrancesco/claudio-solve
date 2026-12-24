#!/usr/bin/env python3
"""What the graphs must show, worked out by SymPy and mpmath instead of by the app: zeros, turning points, vertical asymptotes, holes,
crossings of curves, and points of curves given by an equation.

    pip install sympy mpmath && python known_graph.py ../src/test/resources
"""
import sys
import mpmath as mp
import sympy as sp
from tape import read

mp.mp.dps = 30
x, y = sp.symbols("x y", real=True)
rows = []


def fix(e):
    return e.subs({s: {"x": x, "y": y}[s.name] for s in e.free_symbols})


def real(g, v):
    """g at v, or None where there is no real value."""
    try:
        r = mp.mpmathify(g(mp.mpf(v)))
    except (ZeroDivisionError, ValueError, OverflowError, TypeError):
        return None
    if not mp.isfinite(r) or abs(mp.im(r)) > mp.mpf(10) ** -20 * (1 + abs(r)):
        return None
    return mp.re(r)


def changes(g, a, b, n=6007):
    """Where g changes sign between a and b, by halving."""
    out = []
    p = None
    for i in range(n + 1):
        v = mp.mpf(a) + (mp.mpf(b) - a) * i / n
        r = real(g, v)
        if r is not None and p is not None and (r > 0) != (p[1] > 0) and r != 0 and p[1] != 0:
            lo, hi, up = p[0], v, p[1] > 0
            for _ in range(80):
                m = (lo + hi) / 2
                s = real(g, m)
                if s is None or s == 0:
                    lo = hi = m
                    break
                if (s > 0) == up:
                    lo = m
                else:
                    hi = m
            out.append((lo + hi) / 2)
        if r == 0:
            out.append(v)
        p = (v, r) if r is not None and r != 0 else (p if r == 0 else None)
    return out


def show(v):
    return mp.nstr(v, 15)


def marks(q, a, b, walls="", holes="", zeros=None):
    """walls and holes come from the textbook; the rest is found here."""
    f = fix(read(q))
    g = sp.lambdify(x, f, "mpmath")
    d = sp.lambdify(x, sp.diff(f, x), "mpmath")
    W = [mp.mpf(sp.N(sp.sympify(w), 30)) for w in walls.split()]
    H = [mp.mpf(sp.N(sp.sympify(w), 30)) for w in holes.split()]
    near = lambda v, l: any(abs(v - w) < mp.mpf(10) ** -12 for w in l)
    Z = [mp.mpf(sp.N(sp.sympify(z), 30)) for z in zeros.split()] if zeros is not None else [v for v in changes(g, a, b) if not near(v, W) and not near(v, H)]
    for z in Z:
        assert abs(real(g, z) or 0) < mp.mpf(10) ** -12, (q, z)
    T = []
    for v in changes(d, a, b):
        if near(v, W) or near(v, H):
            continue
        h = mp.mpf(10) ** -4
        c, l, r = real(g, v), real(g, v - h), real(g, v + h)
        if c is None or l is None or r is None:
            continue
        if c > l and c > r:
            T.append(("max", v, c))
        elif c < l and c < r:
            T.append(("min", v, c))
    # Touching the axis without crossing it.
    Z += [v for _, v, c in T if abs(c) < mp.mpf(10) ** -20 and not near(v, Z)]
    for w in W:
        assert max(abs(real(g, w + mp.mpf(s) * mp.mpf(10) ** -20) or 0) for s in (1, -1)) > 40, (q, "no wall at", w)
    parts = [f"zero {show(z)}" for z in Z] + [f"{k} {show(v)} {show(c)}" for k, v, c in T] + [f"wall {show(w)}" for w in W]
    parts += [f"hole {show(w)} {show(mp.limit(g, w))}" for w in H]
    rows.append("\t".join(["marks", q, str(a), str(b), "; ".join(parts)]))


R = lambda q, a=-10, b=10, *k, **n: marks(q, a, b, *k, **n)
# ---- polynomials ----
R(r"x^{2}-4"); R(r"x^{3}-3x"); R(r"x^{4}-5x^{2}+4"); R(r"x^{2}+1"); R(r"2x-3"); R(r"x^{5}-x-1"); R(r"(x-1)(x-2)(x-3)(x-4)")
R(r"x^{2}", zeros="0"); R(r"(x-2)^{2}(x+1)", zeros="-1 2"); R(r"x^{3}", zeros="0"); R(r"(x-1)^{4}", zeros="1"); R(r"x^{3}-6x^{2}+12x-8", zeros="2")
R(r"\f{x^{2}}{100}-0.3"); R(r"1000x^{2}-1"); R(r"x^{2}-0.0001", -1, 1); R(r"-x^{2}+x+6")
# ---- fractions ----
R(r"\f{1}{x}", walls="0"); R(r"\f{1}{x^{2}}", walls="0"); R(r"\f{x}{x^{2}-1}", walls="-1 1"); R(r"\f{x^{2}-1}{x-1}", holes="1"); R(r"\f{x^{2}+1}{x-2}", walls="2")
R(r"\f{1}{x^{2}+1}"); R(r"\f{x}{x^{2}+1}"); R(r"\f{x^{2}-4}{x^{2}-9}", walls="-3 3"); R(r"\f{1}{(x-1)^{3}}", walls="1"); R(r"\f{x^{3}-1}{x^{2}-1}", walls="-1", holes="1")
R(r"\f{(x-1)(x+2)}{(x+2)(x-3)}", walls="3", holes="-2"); R(r"x+\f{1}{x}", walls="0")
# ---- roots, bars, logarithms ----
R(r"\s{x}", zeros="0"); R(r"\s{4-x^{2}}", zeros="-2 2"); R(r"\s{x}-2"); R(r"\a{x}", zeros="0"); R(r"\a{x-2}-1"); R(r"\a{x^{2}-4}", zeros="-2 2"); R(r"\r{3}{x^{2}+1}-2")
R(r"\f{1}{\s{x}}", walls="0"); R(r"ln(x)", walls="0"); R(r"x ln(x)", zeros="1"); R(r"\f{ln(x)}{x}", walls="0"); R(r"ln(x^{2}-1)", walls="-1 1"); R(r"ln(x)^{2}", walls="0", zeros="1")
R(r"ln(\a{x})", walls="0"); R(r"x-ln(x)", walls="0"); R(r"\s{x^{2}-1}", zeros="-1 1"); R(r"x\s{1-x^{2}}", zeros="-1 0 1")
# ---- exponentials ----
R(r"e^{x}-2"); R(r"x e^{-x}"); R(r"e^{-x^{2}}"); R(r"x^{2}e^{-x}", -5, 12, zeros="0"); R(r"e^{x}-3x"); R(r"\f{1}{1+e^{-x}}"); R(r"\f{x}{e^{x}-1}", holes="0"); R(r"2^{x}-8")
R(r"e^{-\f{x}{5}}cos(2x)"); R(r"1-e^{-x}(cos(x)+sin(x))", -2, 10)
# ---- waves ----
R(r"sin(x)"); R(r"cos(2x)+\f{1}{2}"); R(r"tan(x)", walls="-5*pi/2 -3*pi/2 -pi/2 pi/2 3*pi/2 5*pi/2"); R(r"\f{sin(x)}{x}", holes="0"); R(r"x sin(x)", zeros="-3*pi -2*pi -pi 0 pi 2*pi 3*pi")
R(r"sin(x)+sin(3x)"); R(r"(sin(x))^{2}", zeros="-3*pi -2*pi -pi 0 pi 2*pi 3*pi"); R(r"\f{1}{sin(x)}", walls="-3*pi -2*pi -pi 0 pi 2*pi 3*pi"); R(r"sin(x^{2})", -4, 4, zeros="-sqrt(5*pi) -sqrt(4*pi) -sqrt(3*pi) -sqrt(2*pi) -sqrt(pi) 0 sqrt(pi) sqrt(2*pi) sqrt(3*pi) sqrt(4*pi) sqrt(5*pi)")
R(r"\f{1-cos(x)}{x^{2}}", holes="0", zeros="-2*pi 2*pi"); R(r"sin(x)-\f{x}{3}"); R(r"cos(x)-x"); R(r"sin(20x)", -1, 1); R(r"atan(x)"); R(r"sinh(x)-3"); R(r"x-tanh(3x)"); R(r"asin(x)"); R(r"acos(x)", zeros="1")
R(r"sin(\f{1}{x})", .1, 5)
# ---- small and large ----
R(r"\f{x}{1000}-1", 0, 5000); R(r"10^{6}x^{2}-1", -.01, .01); R(r"sin(314x)", 0, .05, zeros="0 pi/314 2*pi/314 3*pi/314 4*pi/314"); R(r"\f{1}{\s{1+(0.001x)^{2}}}", -5000, 5000)


def crossing(p, q, a=-10, b=10):
    f, g = fix(read(p)), fix(read(q))
    d = sp.lambdify(x, f - g, "mpmath")
    h = sp.lambdify(x, g, "mpmath")
    rows.append("\t".join(["crossing", p, q, str(a), str(b), "; ".join(f"{show(v)} {show(real(h, v))}" for v in changes(d, a, b) if real(h, v) is not None and all(abs(real(d, v + s * mp.mpf(10) ** -15) or 0) < mp.mpf(10) ** -10 for s in (1, -1)))]))


for p, q in [(r"x^{2}", "x+2"), ("sin(x)", "cos(x)"), ("e^{x}", "x+2"), ("ln(x)", "x-2"), (r"x^{3}", "x"), (r"\s{x}", r"\f{x}{2}+0.1"), (r"\f{1}{x}", "x"), (r"x^{2}", "2^{x}"), ("cos(x)", "x"), (r"\a{x}", "2"), ("tan(x)", "x+0.5"), (r"x^{2}", "x-5")]:
    crossing(p, q)


def meeting(p, q, r=10):
    """Two curves given by equations: all real solutions in the square, by SymPy."""
    F = [fix(read(s.split("=")[0]) - read(s.split("=")[1])) for s in (p, q)]
    out = set()
    for s in sp.solve(F, [x, y], dict=True):
        a, b = sp.N(s[x], 25), sp.N(s[y], 25)
        if abs(sp.im(a)) < 1e-15 and abs(sp.im(b)) < 1e-15 and abs(sp.re(a)) < r and abs(sp.re(b)) < r:
            out.add((round(float(sp.re(a)), 12), round(float(sp.re(b)), 12)))
    rows.append("\t".join(["meeting", p, q, str(-r), str(r), "; ".join(f"{a!r} {b!r}" for a, b in sorted(out))]))


for p, q in [("x^{2}+y^{2}=25", "x+y=1"), ("x^{2}+y^{2}=4", "y=x^{2}"), ("x^{2}+y^{2}=4", "x y=1"), ("x^{2}-y^{2}=1", "x^{2}+y^{2}=9"), ("x+y=3", "x-y=1"), ("x^{2}+y^{2}=1", "(x-1)^{2}+y^{2}=1"),
             ("x^{2}+4y^{2}=16", "y^{2}=x"), ("x^{2}+y^{2}=1", "x+y=5"), ("x=3", "y=x^{2}-4"), ("x^{2}+y^{2}=2", "x+y=2"), ("y^{2}=x^{3}-x", "y=x-1")]:
    meeting(p, q)

open(sys.argv[1] + "/known_graph.tsv", "w").write("\n".join(rows) + "\n")
print(len(rows), "graphs")
