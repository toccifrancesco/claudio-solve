#!/usr/bin/env python3
"""Limits, sums, products, series, residues, poles and inequalities worked out by SymPy and mpmath instead of by the app.

    python known_analysis.py ../src/test/resources

Whatever can be is worked out by brute force: sums term by term, residues as integrals around a circle,
inequalities by trying numbers. SymPy's limits are only kept if the function's own values agree.
"""
import signal, sys
from concurrent.futures import ProcessPoolExecutor
import mpmath as mp
import sympy as sp
from tape import NAMES, num, read, x

mp.mp.dps = 30
k = NAMES["k"]
WHOLE = {k: sp.Symbol("k", integer=True)}


def at(n):
    """The fixed value of a letter, the same as in KnownTest."""
    return sp.Rational(ord(n) * 37 % 101, 60) + sp.Rational(3, 10)


def put(e, but=()):
    return sp.sympify(e).subs({s: at(s.name) for s in sp.sympify(e).free_symbols if s.name not in but})


def fast(e, v):
    return sp.lambdify(v, e, "mpmath")


LIMITS = r"""x|0|\f{sin(x)}{x}
x|0|\f{1-cos(x)}{x^{2}}
x|0|\f{tan(x)-sin(x)}{x^{3}}
x|0|\f{e^{x}-1-x}{x^{2}}
x|0|\f{ln(1+x)}{x}
x|0|\f{sin(5x)}{sin(3x)}
x|0|\f{x-sin(x)}{x^{3}}
x|0|\f{\s{1+x}-1}{x}
x|0|\f{e^{x}-e^{-x}}{sin(x)}
x|0|\f{1}{x^{2}}-\f{1}{sin(x)^{2}}
x|0|\f{1}{x}-\f{1}{e^{x}-1}
x|0|(1+x)^{\f{1}{x}}
x|0|cos(x)^{\f{1}{x^{2}}}
x|0|\f{atan(x)}{x}
x|0|\f{asin(x)-x}{x^{3}}
x|0|\f{\f{sin(x)}{x}-1}{x^{2}}
x|0|\f{ln(cos(x))}{x^{2}}
x|0|\f{2^{x}-3^{x}}{x}
x|0|\f{sinh(x)}{x}
x|0|\f{x^{2}}{1-cos(3x)}
x|1|\f{x^{2}-1}{x-1}
x|1|\f{x^{5}-1}{x^{3}-1}
x|1|\f{ln(x)}{x-1}
x|1|x^{\f{1}{x-1}}
x|2|\f{x^{2}-4}{x^{2}-5x+6}
x|4|\f{\s{x}-2}{x-4}
x|-1|\f{x^{3}+1}{x+1}
x|π|\f{sin(x)}{x-π}
x|\f{π}{2}|\f{cos(x)}{x-\f{π}{2}}
x|e|\f{ln(x)-1}{x-e}
x|3|x^{2}+1
x|∞|\f{3x^{2}+1}{2x^{2}-x}
x|∞|\f{x}{x^{2}+1}
x|∞|\f{x^{3}}{x+1}
x|∞|\s{x^{2}+x}-x
x|∞|\s{x^{2}+3x+1}-\s{x^{2}+1}
x|∞|(1+\f{1}{x})^{x}
x|∞|(1-\f{2}{x})^{3x}
x|∞|(\f{x+1}{x-1})^{x}
x|∞|\f{ln(x)}{x}
x|∞|\f{ln(x)^{3}}{\s{x}}
x|∞|x^{2}e^{-x}
x|∞|\f{e^{x}}{x^{5}}
x|∞|x^{\f{1}{x}}
x|∞|x sin(\f{1}{x})
x|∞|\f{sin(x)}{x}
x|∞|\f{x+sin(x)}{x}
x|∞|atan(x)
x|∞|x(\f{π}{2}-atan(x))
x|∞|tanh(x)
x|∞|ln(x+1)-ln(x)
x|∞|x(ln(x+1)-ln(x))
x|∞|\f{e^{x}+x}{e^{x}-x}
x|∞|\f{2^{x}}{3^{x}}
x|∞|\f{\s{4x^{2}+1}}{x+3}
x|∞|e^{x}-x^{10}
x|∞|\f{ln(x+e^{x})}{x}
x|∞|(e^{x}+x)^{\f{1}{x}}
x|∞|\r{3}{x^{3}+x^{2}}-x
x|-∞|e^{x}
x|-∞|x e^{x}
x|-∞|\f{\s{x^{2}+1}}{x}
x|-∞|\f{2x^{3}+1}{x^{3}-x}
x|-∞|atan(x)
x|0+|\f{1}{x}
x|0-|\f{1}{x}
x|0+|x ln(x)
x|0+|x^{x}
x|0+|\f{ln(x)}{x}
x|0+|e^{-\f{1}{x}}
x|0-|e^{\f{1}{x}}
x|0+|\s{x}ln(x)
x|0-|\f{\a{x}}{x}
x|0+|sin(x)ln(x)
x|0+|\f{\s{x}}{sin(\s{x})}
x|1-|\f{x}{ln(x)}
x|2+|\f{x}{x-2}
x|2-|\f{x}{x-2}
x|2+|\f{\a{x-2}}{x^{2}-4}
x|\f{π}{2}-|tan(x)
x|\f{π}{2}-|(π-2x)tan(x)
x|1-|atanh(x)
x|0|\f{x^{2}sin(\f{1}{x})}{x}
x|0|\a{x}
x|∞|\f{x^{100}}{1.01^{x}}
x|∞|cosh(x)-sinh(x)
x|∞|ln(2x+1)-ln(x+3)
x|0|\f{x}{tan(2x)}
x|0|\f{e^{x^{2}}-cos(x)}{x^{2}}""".splitlines()
# lim n→∞ with factorials: SymPy is slow here, these are Stirling and Wallis.
FACTORIALS = [(r"\f{n^{n}}{n!e^{n}}", 0), (r"\f{\r{n}{n!}}{n}", 1 / mp.e), (r"\f{(n!)^{2}4^{n}}{(2n)!\s{n}}", mp.sqrt(mp.pi)), (r"\f{(n+2)!}{n!n^{2}}", 1), (r"\f{n!}{100^{n}}", mp.inf),
              (r"\f{2^{4n}(n!)^{4}}{((2n)!)^{2}(2n+1)}", mp.pi / 2), (r"\f{n!}{n^{n}e^{-n}\s{n}}", mp.sqrt(2 * mp.pi)), (r"\f{(2n)!}{(n!)^{2}}", mp.inf), (r"\f{2^{n}}{n!}", 0)]
# With letters: at the fixed values, which are all positive.
LETTERS = r"""x|0|\f{sin(a x)}{b x}
x|∞|(1+\f{a}{x})^{b x}
x|0|\f{a^{x}-b^{x}}{x}
h|0|\f{(x+h)^{3}-x^{3}}{h}
h|0|\f{sin(x+h)-sin(x)}{h}
h|0|\f{\f{1}{x+h}-\f{1}{x}}{h}
x|a|\f{x^{3}-a^{3}}{x-a}
x|a|\f{\s{x}-\s{a}}{x-a}
x|∞|\f{a x^{2}+b x}{c x^{2}+1}
x|∞|e^{-a x}
t|∞|V(1-e^{-\f{t}{R C}})
s|0|s\f{K}{s(τ s+1)}
s|∞|s\f{K}{s(τ s+1)}
R|0|\f{V}{R}(1-e^{-\f{R t}{L}})
n|∞|n(a^{\f{1}{n}}-1)""".splitlines()
NO_LIMIT = [("x", "0", r"\f{1}{x}"), ("x", "0", r"\f{\a{x}}{x}"), ("x", "0", r"sin(\f{1}{x})"), ("x", "∞", "sin(x)"), ("x", "∞", "x sin(x)"), ("x", "∞", "cos(x)^{2}"), ("x", r"\f{π}{2}", "tan(x)"),
            ("x", "1", r"\f{1}{ln(x)}"), ("x", "0", r"e^{\f{1}{x}}"), ("x", "0", r"atan(\f{1}{x})"), ("x", "0", r"\f{\s{1-cos(x)}}{x}"), ("k", "∞", "(-1)^{k}")]


def limit(line):
    v, p, f = line.split("|")
    side = p[-1] if p[-1] in "+-" else ""
    p = p.removesuffix(side) if side else p
    X = sp.Symbol(v, real=True)
    e = read(f)
    e = put(e, (v,)) if e.free_symbols - {X} else e
    q = {"∞": sp.oo, "-∞": -sp.oo}.get(p)
    if q is None:
        q = put(read(p))
    signal.alarm(20)
    try:
        r = sp.limit(e, X, q, side or "+")
        if not side and q not in (sp.oo, -sp.oo) and sp.simplify(sp.limit(e, X, q, "-") - r) != 0:
            return "ERR", line, "sides"
        signal.alarm(0)
    except Exception as err:
        signal.alarm(0)
        r = None
    # The function itself, closer and closer.
    mp.mp.dps = 60
    g = fast(e, X)
    try:
        if q in (sp.oo, -sp.oo):
            s = 1 if q == sp.oo else -1
            pts = [s * mp.mpf(10) ** j for j in ((2, 3) if "e^" in f or "!" in f else (12, 14))]
        else:
            d = -1 if side == "-" else 1
            pts = [mp.mpf(sp.N(q, 60)) + d * mp.mpf(10) ** -j for j in (8, 10)]
        near = [g(w) for w in pts]
    except Exception:
        near = None
    return line, (None if r is None else str(r) if r in (sp.oo, -sp.oo) else num(r)), None if near is None else [mp.nstr(w, 12) for w in near]


# Up to n: added up one by one at n = 6 and n = 9, with the other letters at their values.
UPTO = r"""S|1|k
S|1|k^{2}
S|1|k^{3}
S|0|k^{5}-k
S|3|k
S|1|(2k-1)
S|1|(2k-1)^{2}
S|0|r^{k}
S|1|r^{k}
S|0|2^{k}
S|1|k 2^{k}
S|1|k^{2}3^{k}
S|0|k r^{k}
S|0|(a+k d)
S|0|(a+k d)r^{k}
S|1|\f{k}{2^{k}}
S|1|(\f{1}{3})^{k}
S|1|(-1)^{k}
S|1|(-1)^{k}k
S|1|(-1)^{k}k^{2}
S|1|\f{1}{k(k+1)}
S|1|\f{1}{k(k+2)}
S|1|\f{1}{(2k-1)(2k+1)}
S|2|\f{1}{k^{2}-1}
S|1|\f{1}{k(k+1)(k+2)}
S|1|\f{2k+1}{k^{2}(k+1)^{2}}
S|1|k k!
S|1|\f{k}{(k+1)!}
S|1|\f{k 2^{k}}{(k+2)!}
S|1|(k^{2}+1)k!
S|1|sin(k)
S|0|cos(k x)
S|1|sin(k x+a)
S|1|ln(k)
S|1|ln(\f{k+1}{k})
S|0|e^{-a k}
S|1|k(k+1)
S|0|n nCr k
S|0|(n nCr k)a^{k}
S|1|a
S|1|(\s{k+1}-\s{k}+k)
P|1|k
P|1|2k
P|1|(2k-1)
P|1|k^{2}
P|1|(k+3)
P|1|\f{k}{k+1}
P|2|(1-\f{1}{k^{2}})
P|1|(1+\f{2}{k})
P|1|2^{k}
P|1|a
P|1|a^{k}
P|1|k a
P|1|e^{\f{k}{2}}
P|1|(4k^{2}-1)""".splitlines()

INFINITE = r"""S|1|\f{1}{k^{2}}
S|1|\f{1}{k^{3}}
S|1|\f{1}{k^{4}}
S|3|\f{1}{k^{2}}
S|1|\f{1}{k^{\f{3}{2}}}
S|0|\f{1}{2^{k}}
S|1|\f{k}{3^{k}}
S|1|\f{k^{2}}{2^{k}}
S|0|\f{1}{k!}
S|0|\f{k^{3}}{k!}
S|1|\f{2^{k}}{(k+1)!}
S|0|\f{(-1)^{k}}{(2k+1)!}
S|0|\f{(-1)^{k}π^{2k}}{(2k)!}
S|0|\f{1}{(2k)!}
S|0|\f{k}{(2k+1)!}
S|1|\f{(-1)^{k+1}}{k}
S|0|\f{(-1)^{k}}{2k+1}
S|1|\f{(-1)^{k+1}}{k^{2}}
S|0|\f{(-1)^{k}}{(2k+1)^{3}}
S|0|\f{1}{(2k+1)^{2}}
S|0|\f{(-1)^{k}}{3k+1}
S|0|\f{(-1)^{k}}{(2k+1)^{2}}
S|1|\f{1}{k(k+1)}
S|1|\f{1}{k(k+3)}
S|1|\f{1}{4k^{2}-1}
S|1|\f{1}{k^{2}(k+1)}
S|1|\f{1}{k(2k-1)}
S|0|\f{1}{(3k+1)(3k+2)}
S|0|\f{1}{(4k+1)(4k+3)}
S|1|\f{1}{k^{2}+1}
S|0|\f{1}{k^{2}+4}
S|0|\f{1}{4k^{2}+1}
S|0|\f{(-1)^{k}}{k^{2}+1}
S|1|\f{1}{k^{2}-\f{1}{4}}
S|0|\f{1}{k^{2}+k+1}
S|1|\f{1}{k 2^{k}}
S|0|\f{1}{(2k+1)4^{k}}
S|0|\f{(-1)^{k}}{(2k+1)3^{k}}
S|1|\f{1}{k(k+1)2^{k}}
S|1|(\f{1}{2^{k}}+\f{1}{k^{2}})
S|1|\f{2^{k}+3^{k}}{6^{k}}
S|0|e^{-k}
S|0|e^{-k^{2}}
S|1|\f{k!}{k^{k}}
S|1|\f{(k!)^{2}}{(2k)!}
S|1|\f{(-1)^{k}}{\s{k}}
S|1|\f{(-1)^{k}ln(k)}{k}
S|1|\f{ln(k)}{k^{2}}
S|1|sin(\f{1}{k^{2}})
S|1|(\f{1}{k}-ln(1+\f{1}{k}))
S|1|\f{1}{k^{k}}
S|2|(-1)^{k}\f{1}{ln(k)}
S|1|\f{1}{k\s{k+1}}
S|1|\f{sin(k)}{k}
S|1|\f{cos(k)}{k}
S|1|\f{cos(3k)}{k^{2}}
S|1|\f{(-1)^{k}sin(k)}{k}
S|1|\f{sin(2k)}{k^{3}}
S|1|\f{sin(k)}{2^{k}}
P|2|(1-\f{1}{k^{2}})
P|1|(1+\f{1}{k^{2}})
P|1|(1-\f{1}{4k^{2}})
P|1|\f{4k^{2}}{4k^{2}-1}
P|1|e^{\f{1}{k^{2}}}
P|1|(1+\f{1}{2^{k}})
P|1|cos(\f{1}{k})
P|1|(1+\f{1}{k^{3}})
P|2|\f{k^{3}-1}{k^{3}+1}
P|1|2^{\f{1}{2^{k}}}
P|3|(1-\f{4}{k^{2}})
P|1|(1+\f{1}{k(k+2)})""".splitlines()
ENDLESS = r"""S|1|\f{1}{k}|+
S|1|\f{1}{\s{k}}|+
S|1|k|+
S|0|(-1)^{k}|
S|1|\f{k}{k+1}|+
S|1|(1+\f{1}{k})^{k}|+
S|2|\f{1}{k ln(k)}|+
S|1|\f{1}{2k-1}|+
S|1|-\f{1}{k}|-
S|0|2^{k}|+
S|1|\f{k!}{2^{k}}|+
S|1|\f{k^{k}}{k!3^{k}}|
S|1|\f{k^{k}}{k!2^{k}}|+
S|1|ln(1+\f{1}{k})|+
S|1|\f{k^{2}}{k^{3}+1}|+
S|1|sin(\f{1}{k})|+
S|1|sin(k)|
S|1|(\s{k+1}-\s{k})|+
S|1|\f{(-1)^{k}k}{k+1}|
S|1|\f{(-3)^{k}}{k^{2}}|
P|1|(1+\f{1}{k})|+
P|1|2|+""".splitlines()
# With letters: x = 0.3 is inside every circle of convergence here.
POWER = r"""0|x^{k}
1|k x^{k}
0|(k+1)(k+2)x^{k}
1|\f{x^{k}}{k}
0|\f{x^{k}}{k!}
0|\f{(-1)^{k}x^{2k}}{(2k)!}
0|\f{(-1)^{k}x^{2k+1}}{(2k+1)!}
0|\f{x^{2k+1}}{2k+1}
0|\f{(-1)^{k}x^{2k+1}}{2k+1}
0|\f{k x^{k}}{k!}
0|\f{x^{k}}{2^{k}}
0|\f{x^{k}}{(k+2)!}
0|(-x)^{k}
1|\f{sin(k x)}{k}
1|\f{cos(k x)}{k^{2}}
1|\f{(-1)^{k}cos(k x)}{k^{2}}
0|\f{1}{k^{2}+x^{2}}
0|e^{-k x}
2|\f{x^{k}}{k(k-1)}
0|x^{2k}""".splitlines()

TAYLOR = r"""0|5|sin(x)
0|6|cos(x)
0|5|e^{x}
0|4|ln(1+x)
0|5|\f{1}{1-x}
0|3|\s{1+x}
0|7|tan(x)
0|5|atan(x)
0|5|asin(x)
0|6|e^{x}sin(x)
0|6|\f{1}{cos(x)}
0|4|e^{sin(x)}
0|5|\f{x}{e^{x}-1}
0|4|ln(cos(x))
0|4|(1+x)^{x}
0|3|\s{4+x^{2}+x}
0|6|sinh(x)
1|3|ln(x)
1|4|\f{1}{x}
4|3|\s{x}
2|3|x^{4}
\f{π}{4}|3|sin(x)
\f{π}{2}|4|cos(x)
0|4|\f{sin(x)}{x}
0|3|\f{1}{x(1-x)}
0|3|\f{1}{sin(x)}
0|2|\f{e^{x}}{x^{3}}
1|2|\f{1}{x^{2}-1}
0|2|\f{1}{x^{2}(x+2)}
0|3|tanh(x)
-1|3|\f{x}{x+3}
0|0|cos(x)""".splitlines()

RESIDUES = r"""0|\f{1}{z}
0|\f{e^{z}}{z^{3}}
i|\f{1}{z^{2}+1}
-i|\f{z}{z^{2}+1}
2|\f{z^{2}}{(z-2)^{2}}
1|\f{e^{2z}}{(z-1)^{3}}
0|\f{sin(z)}{z^{4}}
0|\f{1}{sin(z)}
π|\f{1}{sin(z)}
\f{π}{2}|tan(z)
0|\f{cos(z)}{sin(z)}
0|e^{\f{1}{z}}
0|z^{2}e^{\f{1}{z}}
0|sin(\f{1}{z})
0|\f{1}{z(e^{z}-1)}
2iπ|\f{1}{e^{z}-1}
-1|\f{z^{2}+3}{(z+1)(z-2)}
0|\f{1-cos(z)}{z^{3}}
1+i|\f{1}{z^{4}+4}
0|\f{sin(z)}{z}
1|\f{ln(z)}{(z-1)^{2}}
3|z^{2}
0|\f{1}{z^{2}sinh(z)}""".splitlines()

POLES = r"""\f{s+1}{s^{2}+5s+6}
\f{1}{s^{2}+1}
\f{s+3}{s(s+2)^{2}}
\f{10}{s(s+1)(s+5)}
\f{s^{2}+4}{s^{3}+2s^{2}+2s}
\f{(s+1)^{2}}{(s+2)^{3}(s-1)}
\f{s^{2}-1}{s-1}
\f{s-2}{s^{2}-4}
\f{2s+1}{s^{2}+2s+5}
s^{2}+s
\f{1}{s}+\f{1}{s+1}
\f{1}{s^{3}+s+1}
\f{1}{s^{4}+1}
\f{s}{(s^{2}+1)^{2}}
\f{100(s+10)}{s^{2}(s+100)}""".splitlines()

INEQUALITIES = r"""x^{2}<4
x^{2}≥4
x^{2}-5x+6>0
x^{2}+x+1>0
x^{2}+1<0
x^{2}≤0
x^{2}>0
2x-3<5x+1
x^{3}-x≥0
(x-1)^{2}(x-3)≤0
x^{4}-5x^{2}+4<0
x^{5}-x-1>0
x^{2}-2x-1<0
\f{1}{x}<1
\f{x-1}{x+2}≥0
\f{x^{2}-4}{x-1}≤0
\f{1}{x-1}≥\f{1}{x+1}
\f{x}{x}>0
\f{x(x+1)}{x}≥0
\f{x^{2}-1}{x-1}>0
\f{2x+1}{x-3}<2
\a{x}>x
\a{x-1}<2
\a{x-1}≥\f{1}{2}
\a{2x-1}≤\a{x+3}
\a{x}+\a{x-2}<4
\a{x^{2}-4}>3
\s{x}<x-2
\s{x+3}≥x+1
\s{x^{2}-1}>2
\s{x-1}≥0
\s{x}+\s{x+5}<5
ln(x)<1
ln(x-1)>0
ln(x)+ln(x+1)≤ln(6)
x ln(x)<0
e^{x}>2
e^{2x}-3e^{x}+2<0
2^{x}≤8
(\f{1}{2})^{x}≥8
x e^{x}>1
sin(x)>\f{1}{2}
cos(x)≤0
tan(x)>1
tan(x)≤0
sin(x)≤1
sin(x)<1
sin(x)>1
sin(2x)<cos(x)
sin(x)^{2}≥\f{1}{2}
2cos(x)^{2}+cos(x)-1>0
sin(x)>cos(x)
\f{1}{sin(x)}>2
atan(x)>1
sin(x)>\f{x}{10}
1<x+1≤3
0<x^{2}-1<8
-1≤\f{x+1}{2}≤1
\q2{x>1}{x^{2}<9}
\q3{x>0}{x<5}{x^{2}≥4}
\q2{x>3}{x<2}
\q2{x^{2}=4}{x>0}
\f{1}{x^{2}}>4
x^{\f{1}{3}}>2
\f{\s{x}}{x-2}>0
\f{x+1}{x^{2}+1}≤1""".splitlines()
# A grid that no answer can sit on, and then the round numbers where answers do.
GRID = [sp.Rational(-9871, 1000) + sp.Rational(k * 97, 1000) for k in range(204)] + [sp.Integer(k) for k in range(-10, 11)] + [sp.Rational(k, 2) for k in range(-9, 10, 2)] + [sp.pi * k / 4 for k in range(-8, 9)]
OPS = {"<": lambda p: p < 0, ">": lambda p: p > 0, "≤": lambda p: p <= 0, "≥": lambda p: p >= 0, "=": lambda p: p == 0}


def truth(q):
    rows = [q]
    if q.startswith("\\q"):
        from tape import group
        rows, i = [], 3
        while i < len(q):
            g, i = group(q, i)
            rows.append(g)
    out = ""
    import re as r
    for p in GRID:
        ok = True
        for row in rows:
            parts = r.split("([<>≤≥=])", row)
            vals = []
            for s in parts[::2]:
                try:
                    v = read(s.replace("x", "(%s)" % point(p)))
                    v = sp.nsimplify(v) if v.is_Rational else sp.sympify(v)
                    w = sp.N(v, 40)
                    if v.has(sp.zoo, sp.nan, sp.oo) or abs(sp.im(w)) > 1e-25 or not w.is_finite:
                        v = None
                    else:
                        v = sp.re(w)
                except (ZeroDivisionError, TypeError):
                    v = None
                vals.append(v)
            for i, op in enumerate(parts[1::2]):
                a, b = vals[i], vals[i + 1]
                if a is None or b is None:
                    ok = False
                    continue
                d = a - b
                if abs(d) < sp.Float("1e-30"):
                    d = 0
                ok = ok and bool(OPS[op](d))
        out += "1" if ok else "0"
    return q, out


def point(p):
    """A number in the tape's notation."""
    if p.has(sp.pi):
        c = p / sp.pi
        return rf"\f{{{c.p}}}{{{c.q}}}*π" if c != 0 else "0"
    return rf"\f{{{p.p}}}{{{p.q}}}"


def upto(line):
    kind, lo, f = line.split("|")
    out = []
    for n in (6, 9):
        e = f.replace("n nCr k", "B")
        v = sp.Integer(0 if kind == "S" else 1)
        for j in range(int(lo), n + 1):
            if "B" in e:
                w = sp.binomial(n, j) * (at("a") ** j if "a^" in e else 1)
            else:
                w = put(read(f).subs(k, j))
            v = v + w if kind == "S" else v * w
        out.append(num(v))
    return line, out


def endless(line):
    kind, lo, f = line.split("|")
    e = read(f).subs(WHOLE)
    g = sp.lambdify(WHOLE[k], e, "mpmath")
    if "sin(" in f and "\\f{1}{k^{2}}" not in f or "cos(k" in f or "cos(3k" in f:
        # As the real part of a polylogarithm, or straight: these are slow to settle.
        q = {r"\f{sin(k)}{k}": mp.im(mp.polylog(1, mp.expj(1))), r"\f{cos(k)}{k}": mp.re(mp.polylog(1, mp.expj(1))), r"\f{cos(3k)}{k^{2}}": mp.re(mp.polylog(2, mp.expj(3))),
             r"\f{(-1)^{k}sin(k)}{k}": mp.im(mp.polylog(1, -mp.expj(1))), r"\f{sin(2k)}{k^{3}}": mp.im(mp.polylog(3, mp.expj(2))), r"\f{sin(k)}{2^{k}}": mp.im(mp.expj(1) / 2 / (1 - mp.expj(1) / 2))}[f]
        return line, mp.nstr(q, 17), None
    by_hand = kind == "S" and ("\\s{k+" in f or "{3}{2}" in f or "+\\f{1}{k^{2}}" in f)
    if f in (r"\f{ln(k)}{k^{2}}",):
        return line, mp.nstr(-mp.zeta(2, derivative=1), 17), None
    if f == r"\f{(-1)^{k}ln(k)}{k}":
        return line, mp.nstr(mp.euler * mp.log(2) - mp.log(2) ** 2 / 2, 17), None
    with mp.workdps(40):
        G = lambda j: mp.mpf(1) * g(mp.mpf(int(j)) if "!" not in f else int(j))
        if "(-1)" in f:
            v = mp.nsum(G, [int(lo), mp.inf], method="a")
        elif by_hand:
            # mpmath's own guesses are off by a few percent here: add 80 terms, then Euler and Maclaurin.
            n = mp.mpf(80)
            v = mp.fsum(G(j) for j in range(int(lo), 80)) + mp.quad(g, [n, 10 * n, 1000 * n, mp.inf]) + g(n) / 2 - mp.diff(g, n) / 12 + mp.diff(g, n, 3) / 720 - mp.diff(g, n, 5) / 30240
        elif kind == "P":
            v = mp.exp(mp.nsum(lambda j: mp.log(G(j)), [int(lo), mp.inf], method="r+s"))
        else:
            v = mp.nsum(G, [int(lo), mp.inf], method="r+s")
    # Added up as far as possible, to see that nobody is far off.
    s = mp.mpf(0 if kind == "S" else 1)
    for j in range(int(lo), int(lo) + 4000):
        v1 = g(j if "!" in f else mp.mpf(j))
        s = s + mp.mpf(v1) if kind == "S" else s * mp.mpf(v1)
    return line, mp.nstr(v, 17), mp.nstr(s, 8)


def power(line):
    lo, f = line.split("|")
    e = read(f).subs(x, sp.Rational(3, 10)).subs(WHOLE)
    g = sp.lambdify(WHOLE[k], e, "mpmath")
    q = {r"\f{cos(k x)}{k^{2}}": lambda: mp.re(mp.polylog(2, mp.expj(mp.mpf("0.3")))), r"\f{(-1)^{k}cos(k x)}{k^{2}}": lambda: mp.re(mp.polylog(2, -mp.expj(mp.mpf("0.3")))),
         r"\f{sin(k x)}{k}": lambda: mp.im(mp.polylog(1, mp.expj(mp.mpf("0.3")))), r"\f{1}{k^{2}+x^{2}}": lambda: mp.nsum(lambda j: 1 / (j * j + mp.mpf("0.09")), [0, mp.inf])}.get(f)
    return line, mp.nstr(q() if q else mp.fsum(mp.mpf(g(j)) for j in range(int(lo), 400)), 17)


def around(f, p, r):
    """1/2πi times the integral around p."""
    g = fast(f, sp.Symbol("w"))
    n = 400
    return mp.fsum(g(p + r * mp.expjpi(mp.mpf(2 * j + 1) / n)) * r * mp.expjpi(mp.mpf(2 * j + 1) / n) for j in range(n)) / n


W = sp.Symbol("w")


def residue(line):
    p, f = line.split("|")
    q = mp.mpmathify(complex(sp.N(read(p), 30))) if "π" not in p else mp.mpmathify(sp.N(read(p), 30))
    return line, num(sp.N(around(read(f).subs(NAMES["z"], W), q, mp.mpf("0.4")), 20))


def poles(f):
    n, d = sp.fraction(sp.cancel(sp.together(read(f).subs(NAMES["s"], W))))
    out = []
    for name, p in (("zero", n), ("pole", d)):
        for q, m in sp.factor_list(sp.Poly(p, W))[1] if p.has(W) else []:
            for r in q.nroots(n=25):
                w = mp.mpmathify(r)
                out.append(f"{name};{num(r)};{m}" + (f";{num(sp.N(around(n / d, w, mp.mpf('0.2')), 20))}" if name == "pole" else ""))
    return f, out


def series(line):
    p, n, f = line.split("|")
    q, e = sp.N(read(p), 40), read(f)
    # Times enough powers of x−p to be smooth, then plain derivatives by contour: the coefficients.
    g = fast(e.subs(x, W), W)
    c0, r, m = mp.mpmathify(q), mp.mpf("0.3"), 512
    vals = [g(c0 + r * mp.expjpi(mp.mpf(2 * j) / m)) for j in range(m)]
    c = lambda i: mp.re(mp.fsum(v * mp.expjpi(-mp.mpf(2 * j * i) / m) for j, v in enumerate(vals)) / m / r ** i)
    out = []
    for w in (mp.mpf("0.2"), mp.mpf("0.7")):
        out.append(mp.nstr(mp.fsum(c(i) * w ** i for i in range(-5, int(n) + 1)), 17))
    return line, out


if __name__ == "__main__":
    rows = []
    add = lambda kind, q, *ans: rows.append("\t".join([kind, q, *map(str, ans)]))
    with ProcessPoolExecutor(12) as pool:
        lim, let, fin, inf, pw, res, pol, tay, ine = (pool.map(f, l, chunksize=1) for f, l in
            [(limit, LIMITS), (limit, LETTERS), (upto, UPTO), (endless, INFINITE), (power, POWER), (residue, RESIDUES), (poles, POLES), (series, TAYLOR), (truth, INEQUALITIES)])
        box = lambda v, p, f: rf"\L{{{v}}}{{{p.replace('+', '⁺') if p[-1] in '+' else p[:-1] + '⁻' if p[-1] == '-' else p}}}{{{f}}}"
        for kind, results in (("limit", lim), ("limitletters", let)):
            for line, r, near in results:
                if line == "ERR":
                    print("SIDES DIFFER", r); continue
                close = None
                if r and near:
                    try:
                        w = [mp.mpmathify(s.replace(" ", "")) for s in near]
                        close = all(abs(v) > 1 for v in w) and abs(w[1]) >= abs(w[0]) if "oo" in r else abs(w[1] - mp.mpc(*map(float, r.split()))) < 2e-2
                    except Exception as err:
                        close = err
                if close is not True:
                    print("LOOK AT", line, r, near)
                    if r is None or close is False:
                        continue
                add(kind, box(*line.split("|")), {"oo": "+inf", "-oo": "-inf"}.get(r, r))
        for f, v in FACTORIALS:
            add("limit", rf"\L{{n}}{{∞}}{{{f}}}", "+inf" if v == mp.inf else num(sp.N(v, 25)))
        for v, p, f in NO_LIMIT:
            add("nolimit", rf"\L{{{v}}}{{{p}}}{{{f}}}")
        for line, v in fin:
            kind, lo, f = line.split("|")
            add("upto", rf"\{kind}{{k}}{{{lo}}}{{n}}{{{f}}}", *v)
        for line, v, s in inf:
            kind, lo, f = line.split("|")
            if s is not None and abs(mp.mpf(v) - mp.mpf(s)) > 3e-2 * (1 + abs(mp.mpf(v))):
                print("FAR OFF", line, v, s)
            add("endless", rf"\{kind}{{k}}{{{lo}}}{{∞}}{{{f}}}", v)
        for line in ENDLESS:
            kind, lo, f, sign = line.split("|")
            if sign or "3^{k}" not in f or "(-3)" in f:
                add("divergent", rf"\{kind}{{k}}{{{lo}}}{{∞}}{{{f}}}", sign)
        for line, v in pw:
            lo, f = line.split("|")
            add("power", rf"\S{{k}}{{{lo}}}{{∞}}{{{f}}}", v)
        for line, v in tay:
            p, n, f = line.split("|")
            add("taylor", rf"\T{{x}}{{{p}}}{{{n}}}{{{f}}}", *v, mp.nstr(mp.mpmathify(sp.N(read(p), 20)), 17))
        for line, v in res:
            p, f = line.split("|")
            add("number", rf"\R{{z}}{{{p}}}{{{f}}}", v)
        for f, v in pol:
            add("poles", f"poles({f})", *v)
        for q, v in ine:
            add("inequality", q, v)
    open(sys.argv[1] + "/known_analysis.tsv", "w").write("\n".join(rows) + "\n")
    print(len(rows), "answers")
