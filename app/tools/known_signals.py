#!/usr/bin/env python3
"""Differential equations, transforms, Fourier series and stability margins worked out without the app, and without formulas.

    python known_signals.py ../src/test/resources

Differential equations are integrated step by step from the equation as it is typed (SciPy, DOP853); transforms are the
integrals that define them (mpmath), going back is Talbot's method or the integral again; margins are looked for on a fine
grid, and stability is read off the roots of the closed loop (NumPy) and by following the angle of 1+H along the axis.
What no integral can give (impulses) comes from the tables, written here by hand.
"""
import sys
from concurrent.futures import ProcessPoolExecutor
import mpmath as mp
import numpy as np
import sympy as sp
from scipy.integrate import solve_ivp
from scipy.optimize import brentq
from tape import NAMES, read
from known_analysis import at, put

mp.mp.dps = 25
S, T, W = NAMES["s"], NAMES["t"], NAMES["w"]

# equation | x0 | y(x0);y'(x0)… | where to look; y written y, A = y′, B = y′′, D = y′′′, H = y′′′′
ODES = r"""y′=y|0|1.5|0.5;1;2
y′=x|0|1|0.5;1;2
y′+2y=e^{x}|0|1|0.5;1;2
y′+2y=e^{-2x}|0|1|0.5;1;2
y′+2y=sin(3x)|0|1|0.5;1;2
y′=2x y|0|1|0.5;1;1.5
y′=x+y|0|1|0.5;1;2
y′+\f{y}{x}=x^{2}|1|1|0.5;2;3
y′-\f{2y}{x}=x^{3}|1|1|0.5;2;3
x y′-y=x^{2}cos(x)|1|1|0.5;2;3
x y′+2y=\f{sin(x)}{x}|1|1|0.5;2;3
(x+1)y′+y=ln(x)|1|1|0.5;2;3
(1+x^{2})y′+2x y=1|0|1|0.5;1;2
y′+y tan(x)=cos(x)|0|1|0.5;1;-1
y′+y cos(x)=cos(x)|0|2|0.5;1;2
y′=\f{x}{y}|0|2|0.5;1;2
y′=-\f{x}{y}|0|2|0.5;1;-1
y′=\f{x}{y}|0|-2|0.5;1;2
y′=y^{2}|0|1|0.5;0.8;-1
y′=x y^{2}|0|1|0.5;1;-1
y′=cos(x)y^{2}|0|0.5|0.5;1;2
y′=y(1-y)|0|0.5|0.5;1;2
y′=y(1-y)|0|2|0.5;1;2
y′=2y(3-y)|0|1|0.5;1;2
y′=1+y^{2}|0|0.2|0.5;1;-0.5
y′=1-y^{2}|0|0.2|0.5;1;2
y′=\f{y^{2}+1}{x}|1|0.3|0.6;1.5;2
y′=e^{x-y}|0|1|0.5;1;2
y′=x e^{-y}|0|1|0.5;1;2
y′=\s{y}|0|1|0.5;1;2
y′=\f{\s{y}}{x}|1|1|1.5;2;3
x y′=y ln(y)|1|2|0.5;1.5;2
y′=(1+x)(1+y)|0|1|0.5;1;-1
y′+y=y^{2}e^{x}|0|0.3|0.5;1;2
y′=x y^{3}-y|0|0.7|0.5;1;2
y′+\f{y}{x}=x y^{2}|1|0.4|0.5;1.5;2
y′=\f{y}{x}+\f{x}{y}|1|1|0.8;2;3
y′=\f{x^{2}+y^{2}}{x y}|1|2|0.8;2;3
y′=\f{y}{x}|1|2|0.5;2;3
y′=\f{x+y}{x}|1|2|0.5;2;3
y′=\f{y-x}{y+x}|1|2|0.8;1.2;1.5
y′=\f{y^{2}}{x^{2}}+\f{y}{x}|1|1|0.5;1.5;2
y′=(x+y)^{2}|0|0.2|0.3;0.6;-0.5
y′=(x+y+1)^{2}|0|-0.5|0.3;0.6;-0.5
y′=sin(x+y)|0|0.2|0.5;1;2
(2x y+1)+(x^{2}+2y)y′=0|0|2|0.5;1;-0.5
3x^{2}y+(x^{3}+cos(y))y′=0|0|0.5|0.3;0.6;-0.5
y+(2x-y e^{y})y′=0|0|0.5|0.1;-0.2;-0.5
(y cos(x)+2x)+(sin(x)+1)y′=0|0|1|0.5;1;2
y y′=x|0|1.5|0.5;1;2
y′′=x|0|1;0.5|0.5;1;2
y′′=-9.81|0|10;2|0.5;1;2
y′′+3y′+2y=0|0|1;0.5|0.5;1;2
y′′+4y=0|0|1;0.5|0.5;1;2
y′′-4y=0|0|1;0.5|0.5;1;2
y′′+2y′+5y=0|0|1;0.5|0.5;1;2
y′′-2y′+y=0|0|1;0.5|0.5;1;2
y′′+4y′+4y=0|0|1;0.5|0.5;1;2
2y′′+3y′+7y=0|0|1;0.5|0.5;1;2
y′′+0.5y′+4y=0|0|1;0|0.5;1;2
y′′+y′=1|0|1;0.5|0.5;1;2
y′′+y=sin(x)|0|1;0.5|0.5;1;2
y′′+4y=sin(2x)|0|1;0.5|0.5;1;2
y′′+4y=x sin(2x)|0|1;0.5|0.5;1;2
y′′+9y=cos(x)|0|1;0.5|0.5;1;2
y′′-y=e^{x}|0|1;0.5|0.5;1;2
y′′-y=e^{2x}|0|1;0.5|0.5;1;2
y′′-2y′+y=e^{x}|0|1;0.5|0.5;1;2
y′′-2y′+y=x e^{x}|0|1;0.5|0.5;1;2
y′′+2y′+2y=e^{-x}sin(x)|0|1;0.5|0.5;1;2
y′′+3y′+2y=x^{2}|0|1;0.5|0.5;1;2
y′′+3y′+2y=e^{-x}|0|1;0.5|0.5;1;2
y′′+y=e^{x}cos(x)|0|1;0.5|0.5;1;2
y′′+2y′=x|0|1;0.5|0.5;1;2
y′′+y=x^{3}+cosh(x)|0|1;0.5|0.5;1;2
y′′+y=sin(x)^{2}|0|1;0.5|0.5;1;2
y′′+0.2y′+y=cos(x)|0|0;0|0.5;1;5
y′′+y=\f{1}{cos(x)}|0|1;0.5|0.5;1;-1
y′′+y=tan(x)|0|1;0.5|0.5;1;-1
y′′+4y=\f{1}{sin(2x)}|1|1;0.5|0.5;1.2;1.4
y′′-2y′+y=\f{e^{x}}{x}|1|1;0.5|0.5;2;3
y′′+2y′+y=e^{-x}ln(x)|1|1;0.5|0.5;2;3
x^{2}y′′+x y′-y=0|1|1;0.5|0.5;2;3
x^{2}y′′-3x y′+4y=0|1|1;0.5|0.5;2;3
x^{2}y′′+x y′+y=0|1|1;0.5|0.5;2;3
x^{2}y′′-2y=0|1|1;0.5|0.5;2;3
x^{2}y′′+x y′+y=x|1|1;0.5|0.5;2;3
x^{2}y′′-3x y′+4y=x^{2}|1|1;0.5|0.5;2;3
x^{2}y′′+x y′-y=ln(x)|1|1;0.5|0.5;2;3
x^{2}y′′+4x y′+2y=\f{1}{x}|1|1;0.5|0.5;2;3
x y′′+y′=0|1|1;0.5|0.5;2;3
x y′′+y′=x|1|1;0.5|0.5;2;3
y′′=y′^{2}|0|1;0.5|0.5;1;-1
y′′=\s{1+y′^{2}}|0|1;0.5|0.5;1;-1
y′ y′′=1|0|1;0.5|0.5;1;2
y y′′=y′^{2}|0|1;0.5|0.5;1;2
2y y′′=y′^{2}|0|1;0.5|0.5;1;2
y′′′-y=0|0|1;0.5;0.2|0.5;1;2
y′′′-3y′′+3y′-y=e^{x}|0|1;0.5;0.2|0.5;1;2
y′′′+y′=x|0|1;0.5;0.2|0.5;1;2
y′′′-6y′′+11y′-6y=0|0|1;0.5;0.2|0.5;1;2
y′′′′-y=0|0|1;0.5;0.2;-0.3|0.5;1;2
y′′′′+2y′′+y=0|0|1;0.5;0.2;-0.3|0.5;1;2
y′′′′+4y=0|0|1;0.5;0.2;-0.3|0.5;1;2""".splitlines()

# No formula: the app goes by numbers and must agree with SciPy.
NUMBERS = r"""y′=x^{2}+y^{2}|0|0|1;1.5;-1
y′′+sin(y)=0|0|1;0|1;2;5;10
y′′+(y^{2}-1)y′+y=0|0|2;0|1;5;10
y′=sin(x y)|0|1|1;2;5
y′=e^{-x y}|0|1|1;2;5
y′′=x y+y^{2}|0|0.2;0.1|0.5;1;-1
y′′+0.3y′+y+y^{3}=cos(x)|0|0;0|1;5;10
y′′-x y=0|0|1;0|1;2;-3
y′′+\f{y′}{x}+y=0|1|1;0|0.5;3;6
y′′+x y′+y^{2}=0|0|1;0|0.5;1;2""".splitlines()

MARKS = [("y′′′′", "H"), ("y′′′", "D"), ("y′′", "B"), ("y′", "A")]


def ode(line):
    q, x0, start, points = line.split("|")
    text, order = q, 0
    for k, (mark, name) in enumerate(MARKS):
        if mark in text:
            order = order or 4 - k
            text = text.replace(mark, name)
    l, r = text.split("=")
    top = NAMES[dict((4 - k, n) for k, (_, n) in enumerate(MARKS))[order]]
    x0, y0 = float(x0), [float(v) for v in start.split(";")]
    names = [NAMES[n] for n in ("x", "y", "A", "B", "D")][:order + 1]
    first = dict(zip(names, [x0] + y0))
    e = read(l) - read(r)
    ways = sp.solve(e, top)
    f = [w for w in ways if sp.N(w.subs(first)).is_real][0]
    rhs = sp.lambdify(names, f, "numpy")
    out = []
    for p in map(float, points.split(";")):
        s = solve_ivp(lambda x, y: list(y[1:]) + [rhs(x, *y)], (x0, p), y0, method="DOP853", rtol=1e-13, atol=1e-14)
        assert s.success, (q, p, s.message)
        out.append(float(s.y[0, -1]))
    return [q, str(x0), start, points, ";".join(map(repr, out))]


# Laplace: the integral from 0 to ∞, at s = 3.1 and s = 4.7 + 1.3i.
LAPLACE = r"""1
t
t^{3}
e^{-2t}
e^{2t}
t e^{-t}
t^{2}e^{t}
sin(3t)
cos(3t)
t sin(2t)
t cos(2t)
e^{-t}sin(2t)
e^{-t}cos(2t)
sinh(t)
cosh(2t)
sin(t)^{2}
sin(t)cos(2t)
(1-e^{-t})^{2}
\s{t}
\f{1}{\s{t}}
sin(2t+\f{π}{3})
3-2t+5e^{-4t}
t^{2}sin(t)
a t+b
e^{-a t}
sin(ω t)
e^{-a t}cos(ω t)
t^{\f{5}{2}}
2^{-t}""".splitlines()
# With steps: (as typed, a plain function of t, breaks)
STEPPED = [
    (r"step(t-2)", lambda t: t > 2, [2]), (r"t step(t-1)", lambda t: t * (t > 1), [1]), (r"step(t)-step(t-1)", lambda t: t < 1, [1]),
    (r"(t-1)^{2}step(t-1)", lambda t: (t - 1) ** 2 * (t > 1), [1]), (r"e^{-t}step(t-1)", lambda t: mp.exp(-t) * (t > 1), [1]),
    (r"sin(t)step(t-π)", lambda t: mp.sin(t) * (t > mp.pi), [mp.pi]), (r"t(step(t)-step(t-2))+2step(t-2)", lambda t: t if t < 2 else 2, [2]),
    (r"sin(π t)(step(t)-step(t-1))", lambda t: mp.sin(mp.pi * t) * (t < 1), [1]), (r"step(t+3)", lambda t: 1, []),
    (r"\a{t-1}", lambda t: abs(t - 1), [1]), (r"step(2-t)", lambda t: t < 2, [2]),
]


def laplace(row):
    if isinstance(row, str):
        q, f, breaks = row, sp.lambdify(T, put(read(row), "t"), "mpmath"), []
    else:
        q, f, breaks = row
    out = []
    for s in (mp.mpf("3.1"), mp.mpc("4.7", "1.3")):
        stops = sorted({mp.mpf(0), *breaks, *map(mp.mpf, (1, 3, 6, 12, 25, 60))})
        # Square roots at 0: t = u² makes them harmless.
        head = mp.quad(lambda u: 2 * u * f(u * u) * mp.exp(-s * u * u), [0, mp.sqrt(stops[1])])
        out.append(head + mp.quad(lambda t: f(t) * mp.exp(-s * t), stops[1:]))
    return [q] + [f"{complex(v).real!r} {complex(v).imag!r}" for v in out]


# And back: (delay, F) stands for e^{-delay s}F(s), at t = 0.8, 1.9 and 3.3.
BACK = r"""\f{1}{s}
\f{1}{s^{3}}
\f{1}{s+2}
\f{1}{(s+2)^{3}}
\f{3}{s^{2}+9}
\f{s}{s^{2}+9}
\f{s+3}{s^{2}+2s+5}
\f{1}{s(s+1)}
\f{1}{s^{2}(s+1)}
\f{1}{(s+1)(s+2)(s+3)}
\f{s^{2}+1}{s(s+1)^{2}}
\f{1}{s(s^{2}+4)}
\f{1}{(s^{2}+1)^{2}}
\f{s}{(s^{2}+4)^{2}}
\f{2s+3}{s^{2}+4s+13}
\f{1}{s^{4}-1}
\f{1}{s^{3}+1}
\f{1}{s^{2}+3s+1}
\f{1}{\s{s}}
\f{1}{s\s{s}}
\f{1}{\s{s+1}}
\f{1}{s^{3}+2s+1}
\f{1}{s^{2}+a^{2}}
\f{ω}{(s+a)^{2}+ω^{2}}
\f{1}{(s+a)(s+b)}
\f{10}{s(s^{2}+0.4s+1)}""".splitlines()
LATE = [(1, r"\f{1}{s}"), (2, r"\f{1}{s^{2}}"), (1, r"\f{1}{s^{2}+1}"), (2, r"\f{1}{(s+1)^{2}}"), (3, r"\f{s}{s^{2}+4}")]


def back(row):
    late, q = (0, row) if isinstance(row, str) else row
    f = sp.lambdify(S, put(read(q), "s"), "mpmath")
    out = [mp.invertlaplace(f, t - late, method="talbot", degree=40) if t > late else mp.mpf(0) for t in map(mp.mpf, ("0.8", "1.9", "3.3"))]
    return [(f"e^{{-{late}s}}" if late else "") + q] + [repr(float(v)) for v in out]


# Fourier: the integral over the whole line, at ω = 0.7 and −2.3; (as typed, function, breaks)
FOURIER = [
    (r"e^{-t}step(t)", lambda t: mp.exp(-t) * (t > 0), [0]), (r"e^{-2t}step(t)", lambda t: mp.exp(-2 * t) * (t > 0), [0]),
    (r"t e^{-t}step(t)", lambda t: t * mp.exp(-t) * (t > 0), [0]), (r"e^{-\a{t}}", lambda t: mp.exp(-abs(t)), [0]),
    (r"e^{-3\a{t}}", lambda t: mp.exp(-3 * abs(t)), [0]), (r"e^{-t^{2}}", lambda t: mp.exp(-t * t), [0]),
    (r"e^{-\f{t^{2}}{2}}", lambda t: mp.exp(-t * t / 2), [0]), (r"t e^{-t^{2}}", lambda t: t * mp.exp(-t * t), [0]),
    (r"step(t+1)-step(t-1)", lambda t: abs(t) < 1, [-1, 1]), (r"step(t)-step(t-2)", lambda t: 0 < t < 2, [0, 2]),
    (r"(1-\a{t})(step(t+1)-step(t-1))", lambda t: max(0, 1 - abs(t)), [-1, 0, 1]), (r"e^{-t}sin(3t)step(t)", lambda t: mp.exp(-t) * mp.sin(3 * t) * (t > 0), [0]),
    (r"e^{-t}cos(3t)step(t)", lambda t: mp.exp(-t) * mp.cos(3 * t) * (t > 0), [0]), (r"e^{t}step(-t)", lambda t: mp.exp(t) * (t < 0), [0]),
    (r"e^{-\a{t}}cos(2t)", lambda t: mp.exp(-abs(t)) * mp.cos(2 * t), [0]), (r"e^{-(t-1)^{2}}", lambda t: mp.exp(-(t - 1) ** 2), [0, 1]),
    (r"e^{-t^{2}}cos(4t)", lambda t: mp.exp(-t * t) * mp.cos(4 * t), [0]), (r"cos(π t)(step(t+0.5)-step(t-0.5))", lambda t: mp.cos(mp.pi * t) * (abs(t) < .5), [-.5, .5]),
    (r"e^{-t}step(t-1)", lambda t: mp.exp(-t) * (t > 1), [1]), (r"t^{2}e^{-\a{t}}", lambda t: t * t * mp.exp(-abs(t)), [0]),
]


def fourier(row):
    q, f, breaks = row
    stops = sorted({-60, -30, -12, -5, -2, *breaks, 2, 5, 12, 30, 60})
    out = []
    for hertz in (False, True):
        for w in (mp.mpf("0.7"), mp.mpf("-2.3")):
            k = w * (2 * mp.pi if hertz else 1)
            out.append(mp.quad(lambda t: f(t) * mp.expj(-k * t), stops))
    return [q] + [f"{complex(v).real!r} {complex(v).imag!r}" for v in out]


# Back again: x(t) = 1/2π ∫X(ω)e^{iωt}dω for what fades fast enough, at t = 0.6 and −1.7.
FOURIER_BACK = [
    (r"e^{-ω^{2}}", lambda w: mp.exp(-w * w)), (r"e^{-\a{ω}}", lambda w: mp.exp(-abs(w))), (r"ω e^{-ω^{2}}", lambda w: w * mp.exp(-w * w)),
    (r"e^{-2iω-ω^{2}}", lambda w: mp.exp(-2j * w - w * w)), (r"step(ω+1)-step(ω-1)", lambda w: abs(w) < 1), (r"e^{-3\a{ω}}cos(ω)", lambda w: mp.exp(-3 * abs(w)) * mp.cos(w)),
]
# These fade slowly: the residues, by hand, checked against the forward integral above and in the tables.
FOURIER_TABLE = [
    (r"\f{1}{1+iω}", lambda t: np.exp(-t) * (t > 0)), (r"\f{2}{1+ω^{2}}", lambda t: np.exp(-abs(t))), (r"\f{1}{(2+iω)^{2}}", lambda t: t * np.exp(-2 * t) * (t > 0)),
    (r"\f{1}{4+ω^{2}}", lambda t: np.exp(-2 * abs(t)) / 4), (r"\f{e^{-iω}}{1+iω}", lambda t: np.exp(-(t - 1)) * (t > 1)), (r"\f{2sin(ω)}{ω}", lambda t: 1.0 * (abs(t) < 1)),
    (r"\f{iω}{(1+iω)(2+iω)}", lambda t: (2 * np.exp(-2 * t) - np.exp(-t)) * (t > 0)), (r"\f{1}{1-iω}", lambda t: np.exp(t) * (t < 0)),
]


def fourier_back(row):
    q, f = row
    out = [mp.quad(lambda w: f(w) * mp.expj(w * t), [-60, -20, -5, -1, 0, 1, 5, 20, 60]) / (2 * mp.pi) for t in (mp.mpf("0.6"), mp.mpf("-1.7"))]
    return [q] + [f"{complex(v).real!r} {complex(v).imag!r}" for v in out]


# Impulses can't be integrated: straight from the tables. The answer must be equal to this, letter by letter.
TABLES = r"""laplace(delta(t))|1
laplace(delta(t-3))|e^{-3s}
laplace(delta1(t))|s
laplace(2delta(t)+step(t))|2+\f{1}{s}
ilaplace(1)|delta(t)
ilaplace(\f{s}{s+1})|delta(t)-e^{-t}
ilaplace(e^{-2s})|delta(t-2)
ilaplace(s)|delta1(t)
ilaplace(\f{s^{2}}{s^{2}+1})|delta(t)-sin(t)
fourier(1)|2π delta(ω)
fourier(delta(t))|1
fourier(delta(t-2))|e^{-2iω}
fourier(cos(3t))|π delta(ω-3)+π delta(ω+3)
fourier(sin(3t))|-iπ delta(ω-3)+iπ delta(ω+3)
fourier(e^{2it})|2π delta(ω-2)
fourier(step(t))|\f{1}{iω}+π delta(ω)
fourier(cos(t)^{2})|π delta(ω)+\f{π}{2}delta(ω-2)+\f{π}{2}delta(ω+2)
fourier(\f{1}{1+t^{2}})|π e^{-\a{ω}}
fourier(\f{sin(t)}{t})|π(step(ω+1)-step(ω-1))
ifourier(delta(ω))|\f{1}{2π}
ifourier(1)|delta(t)
ifourier(2π delta(ω-3))|e^{3it}
ifourier(π delta(ω-1)+π delta(ω+1))|cos(t)
ifourier(\f{1}{iω}+π delta(ω))|step(t)
ifourier(e^{-3iω})|delta(t-3)""".splitlines()

# One period from lo to hi, N harmonics: the partial sum at t = 0.35 and 1.45. (as typed, lo, hi, N, function, breaks)
SERIES = [
    ("t", "-π", "π", 5, lambda t: t, []), ("t^{2}", "-π", "π", 4, lambda t: t * t, []), (r"\a{t}", "-π", "π", 5, abs, [0]), ("t", "0", "1", 6, lambda t: t, []),
    ("step(t)", "-π", "π", 7, lambda t: t > 0, [0]), ("e^{t}", "-π", "π", 3, mp.exp, []), ("sin(t)step(t)", "-π", "π", 4, lambda t: mp.sin(t) * (t > 0), [0]),
    (r"\a{sin(t)}", "-π", "π", 6, lambda t: abs(mp.sin(t)), [0]), ("t(2-t)", "0", "2", 4, lambda t: t * (2 - t), []), ("cos(t)^{2}", "-π", "π", 3, lambda t: mp.cos(t) ** 2, []),
    ("step(t+0.5)-step(t-0.5)", "-2", "2", 6, lambda t: abs(t) < .5, [-.5, .5]), ("sin(t)", "0", "π", 4, mp.sin, []), ("t^{3}-t", "-1", "1", 4, lambda t: t ** 3 - t, []),
    ("1", "-1", "1", 3, lambda t: 1, []), ("cos(3t)+2sin(t)", "-π", "π", 5, lambda t: mp.cos(3 * t) + 2 * mp.sin(t), []),
]


def series(row):
    q, lo, hi, n, f, breaks = row
    a, b = (mp.mpf(sp.N(read(v), 25)) for v in (lo, hi))
    stops, l = [a, *breaks, b], b - a
    w = 2 * mp.pi / l

    def c(g):
        return 2 / l * mp.quad(lambda t: f(t) * g(t), stops)
    ab = [(c(lambda t: mp.cos(k * w * t)), c(lambda t: mp.sin(k * w * t))) for k in range(n + 1)]
    out = [ab[0][0] / 2 + sum(p * mp.cos(k * w * t) + r * mp.sin(k * w * t) for k, (p, r) in enumerate(ab) if k) for t in map(mp.mpf, ("0.35", "1.45"))]
    return [rf"\F{{t}}{{{lo}}}{{{hi}}}{{{n}}}{{{q}}}"] + [repr(float(v)) for v in out]


# Open loops: numerator, denominator (highest power first), delay, and how it is typed.
LOOPS = [
    ([1], [1, 3, 2, 0], 0, r"\f{1}{s(s+1)(s+2)}"), ([10], [1, 3, 2, 0], 0, r"\f{10}{s(s+1)(s+2)}"), ([100], [1, 1], 0, r"\f{100}{s+1}"),
    ([4], [1, 3, 3, 1], 0, r"\f{4}{(s+1)^{3}}"), ([12], [1, 3, 3, 1], 0, r"\f{12}{(s+1)^{3}}"), ([2], [1, -1], 0, r"\f{2}{s-1}"), ([.5], [1, -1], 0, r"\f{0.5}{s-1}"),
    ([1], [1, .1, 1], 0, r"\f{1}{s^{2}+0.1s+1}"), ([100, 100], [1, 10, 0, 0], 0, r"\Z{-1}{0,0,-10}{100}"), ([1], [1, 1], 1, r"\f{e^{-s}}{s+1}"),
    ([5], [1, 1], 1, r"\f{5e^{-s}}{s+1}"), ([2], [1, 0], .5, r"\f{2e^{-0.5s}}{s}"), ([-1, 2], [1, 3, 2], 0, r"\f{2-s}{(s+1)(s+2)}"), ([-3], [1, 1], 0, r"-\f{3}{s+1}"),
    ([-.5], [1, 1], 0, r"-\f{0.5}{s+1}"), ([3, 6], [1, 0, -1], 0, r"\f{3(s+2)}{s^{2}-1}"), ([20, 20], [1, 4, -5, 0], 0, r"\f{20(s+1)}{s(s-1)(s+5)}"),
    ([1000], [1, 111, 1110, 1000], 0, r"\f{1000}{(s+1)(s+10)(s+100)}"), ([1e5], [1, 111, 1110, 1000], 0, r"\f{100000}{(s+1)(s+10)(s+100)}"), ([40, 80, 40], [1, 1, 0, 0, 0], 0, r"\f{40(s+1)^{2}}{s^{3}(s+1)}"),
    ([1], [1, 0], 0, r"\f{1}{s}"), ([5], [1, 2, 0, 0], 0, r"\f{5}{s^{2}(s+2)}"), ([25], [1, 2, 25], 0, r"\f{25}{s^{2}+2s+25}"), ([1, 0, 4], [1, 3, 3, 1], 0, r"\f{s^{2}+4}{(s+1)^{3}}"),
]


def loop(row):
    """Gain and phase margins nearest to 0 (on the side of trouble if it is unstable), and the closed-loop poles on the right."""
    n, d, late, q = row

    def h(w):
        s = 1j * np.asarray(w, float)
        return np.polyval(n, s) / np.polyval(d, s) * np.exp(-late * s)
    w = np.unique(np.concatenate([np.logspace(-4, 5 if not late else 2.2, 400001)]))
    v = h(w)
    g = np.log(np.abs(v))
    pm = []
    for i in np.where(np.sign(g[:-1]) * np.sign(g[1:]) < 0)[0]:
        u = brentq(lambda u: np.log(abs(h(u))), w[i], w[i + 1], xtol=1e-14, rtol=1e-14)
        a = np.degrees(np.angle(h(u))) + 180
        pm.append((u, a - 360 if a > 180 + 1e-9 else a))
    gm = []
    for i in np.where((np.sign(v.imag[:-1]) * np.sign(v.imag[1:]) < 0) & (v.real[:-1] < 0) & (v.real[1:] < 0))[0]:
        u = brentq(lambda u: float(h(u).imag), w[i], w[i + 1], xtol=1e-14, rtol=1e-14)
        gm.append((u, -20 * np.log10(abs(h(u)))))
    open_right = int((np.roots(d).real > 1e-9).sum())
    if late:
        # A long delay, as many small ones: e^{-Ts} ≈ (1+Ts/2m)^{-m}(1-Ts/2m)^{m}.
        m = 12
        up, down = np.poly1d([-late / 2 / m, 1]) ** m, np.poly1d([late / 2 / m, 1]) ** m
        z = (np.poly1d(n) * up + np.poly1d(d) * down).roots
    else:
        z = (np.poly1d(n) + np.poly1d(d)).roots
    right = int((z.real > 1e-9).sum())
    assert (abs(z.real) > 1e-6).all(), q

    def worst(l):
        bad = [c for c in l if c[1] < 0]
        l = bad if bad and right else l
        return min(l, key=lambda c: abs(c[1])) if l else None
    return [q] + ["none" if c is None else f"{float(c[0])!r} {float(c[1])!r}" for c in (worst(pm), worst(gm))] + [str(open_right), str(right)]


JOBS = [("ode", ode, ODES), ("numbers", ode, NUMBERS), ("laplace", laplace, LAPLACE + STEPPED), ("ilaplace", back, BACK + LATE), ("fourier", fourier, FOURIER),
        ("ifourier", fourier_back, FOURIER_BACK), ("series", series, SERIES), ("loop", loop, LOOPS)]


def job(at_):
    j, k = at_
    kind, f, rows = JOBS[j]
    try:
        return [kind] + f(rows[k])
    except Exception as e:
        return ["FAILED", str(rows[k]), repr(e)]


if __name__ == "__main__":
    work = [(j, k) for j, (_, _, rows) in enumerate(JOBS) for k in range(len(rows))]
    with ProcessPoolExecutor(8) as pool:
        out = list(pool.map(job, work, chunksize=2))
    for r in out:
        if r[0] == "FAILED":
            print(*r, file=sys.stderr)
    out = [r for r in out if r[0] != "FAILED"]
    out += [["ifourier", q] + [f"{float(f(t))!r} 0.0" for t in (.6, -1.7)] for q, f in FOURIER_TABLE]
    out += [["table", *line.split("|")] for line in TABLES]
    with open(sys.argv[1] + "/known_signals.tsv", "w") as file:
        file.write("\n".join("\t".join(r) for r in out) + "\n")
    print(len(out), "answers")
