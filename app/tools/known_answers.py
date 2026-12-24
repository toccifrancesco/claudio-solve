#!/usr/bin/env python3
"""Writes the answers the unit tests compare with, worked out by SymPy, mpmath and Pint instead of by the app.

    pip install sympy pint && python known_answers.py ../src/test/resources

Questions are in the tape's notation (see edit/Tree.kt) and are read here by a separate little parser.
"""
import math, re, sys
import mpmath as mp
import pint
import sympy as sp

out = sys.argv[1]
mp.mp.dps = 30
from tape import FUNCTIONS, NAMES, a, b, c, group, num, read, t, x, y, z

rows = []
add = lambda kind, q, *ans: rows.append("\t".join([kind, q, *map(str, ans)]))

# ---- numbers ----
for q in r"""1+2*3
(1+2)*3
\f{1}{2}+\f{1}{3}
\f{1+\f{1}{2}}{3-\f{1}{4}}
\f{1}{1+\f{1}{1+\f{1}{2}}}
2^{10}
2^{0.5}
(-8)^{\f{1}{3}}
\r{3}{27}
\s{-4}
\s{50}-\s{8}
(1+\s{2})^{3}
\f{1}{\s{3}-1}
10!
\f{10!}{4!6!}
200*15%
ln(e^{3})
log(1000)
\l{2}(1024)
\l{3}(5)
e^{iπ}
e^{i\f{π}{3}}
(1+i)^{8}
\f{3+4i}{1-2i}
\a{3+4i}
arg(-1+i)
ln(-1)
i^{i}
\s{i}
sin(\f{π}{12})
cos(\f{π}{5})
tan(\f{π}{8})
asin(\f{1}{2})
acos(-\f{\s{2}}{2})
atan(1)
asin(2)
sinh(1)
atanh(\f{1}{2})
asinh(\f{3}{4})
sin(1+i)
cos(2i)
\s{3+2\s{2}}
\s{2+\s{3}}
1.5E-3*2E5
(2+3i)(2-3i)
conj(2+3i)
e^{\f{1}{2}ln(9)}
\f{2^{100}}{2^{98}}
(\f{2}{3})^{-3}
sin(\f{7π}{6})+cos(\f{5π}{3})""".splitlines():
    add("number", q, num(read(q)))

# ---- derivatives, at two points ----
AT = [sp.Rational(7, 10), sp.Rational(19, 10)]
for f in r"""x^{5}-3x^{2}+7
\f{1}{x^{3}}
\s{x^{2}+1}
\f{x}{x^{2}+1}
x^{2}sin(x)
sin(x)^{3}
sin(x^{3})
e^{-x^{2}}
e^{3x}cos(2x)
ln(x^{2}+1)
ln(sin(x))
x ln(x)
x^{x}
2^{x}
atan(\f{1}{x})
asin(\f{x}{2})
tan(x)^{2}
\f{sin(x)}{1+cos(x)}
cosh(x)sinh(x)
ln(x+\s{x^{2}+1})
\s{1+\s{x}}
\l{2}(x)
e^{sin(x)}
\f{e^{x}-1}{e^{x}+1}
(x^{2}+1)^{x}""".splitlines():
    d = sp.diff(read(f), x)
    add("derivative", f, *[num(d.subs(x, p)) for p in AT])

# ---- antiderivatives: the area between the two points ----
for f in r"""x^{3}-2x+1
\f{1}{x}
\s{x}
\f{1}{2x+3}
x e^{x}
x^{2}e^{-x}
x sin(x)
x^{2}cos(3x)
ln(x)
x^{2}ln(x)
ln(x)^{2}
\f{ln(x)}{x}
e^{x}sin(x)
e^{2x}cos(3x)
sin(x)^{2}
sin(x)^{3}
sin(x)^{2}cos(x)^{3}
sin(x)cos(x)
tan(\f{x}{2})^{2}
\f{1}{1+x^{2}}
\f{1}{x^{2}+4}
\f{1}{x^{2}+2x+5}
\f{x}{x^{2}+1}
\f{x^{3}}{x^{2}+1}
\f{1}{x(x+1)}
\f{2x+3}{(x+1)(x+2)}
\f{1}{x^{3}+x}
\f{1}{x^{3}+1}
\f{1}{x^{2}(x+1)}
\f{1}{\s{4-x^{2}}}
\f{1}{\s{x^{2}+1}}
\s{4-x^{2}}
\s{x^{2}+1}
x\s{1+x^{2}}
\f{x}{\s{1+x}}
\f{e^{x}}{1+e^{x}}
\f{1}{1+e^{x}}
x e^{x^{2}}
atan(x)
x atan(x)
\f{1}{1+cos(x)}
\f{1}{2+cos(x)}
\f{1}{sin(x)}
sin(2x)cos(3x)
\f{sin(x)}{1+cos(x)^{2}}
x cosh(x)
\f{1}{x^{4}+4}
\f{\s{x}}{1+x}
cos(\s{x})
\f{1}{x^{4}+1}""".splitlines():
    g = sp.lambdify(x, read(f), "mpmath")
    add("integral", f, mp.nstr(mp.quad(g, [mp.mpf("0.7"), mp.mpf("1.9")]), 17))

# ---- definite integrals ----
INF = mp.inf
for lo, hi, f, p, q in [
    ("0", "1", r"x^{2}", 0, 1), ("0", "π", r"sin(x)", 0, mp.pi), ("0", "1", r"\s{1-x^{2}}", 0, 1), ("1", "e", r"ln(x)", 1, mp.e),
    ("0", "1", r"\f{4}{1+x^{2}}", 0, 1), ("0", "∞", r"e^{-x}", 0, INF), ("0", "∞", r"x^{3}e^{-2x}", 0, INF), ("-∞", "∞", r"\f{1}{1+x^{2}}", -INF, INF),
    ("-∞", "∞", r"e^{-3x^{2}}", -INF, INF), ("0", "∞", r"e^{-x}sin(x)", 0, INF), ("1", "∞", r"\f{1}{x^{2}}", 1, INF), ("0", "1", r"\f{1}{\s{x}}", 0, 1),
    ("0", "1", r"ln(x)", 0, 1), ("0", "2", r"\a{x-1}", 0, 2), ("-1", "1", r"x^{3}", -1, 1), ("0", r"\f{π}{2}", r"cos(x)^{5}", 0, mp.pi / 2),
    ("0", "1", r"e^{-x^{2}}", 0, 1), ("0", "1", r"\f{sin(x)}{x}", 0, 1), ("0", "1", r"x^{x}", 0, 1), ("0", "π", r"sin(x^{2})", 0, mp.pi),
    ("2", "3", r"\f{1}{ln(x)}", 2, 3), ("0", "1", r"\s{1+x^{3}}", 0, 1), ("0", "2π", r"sin(2x)sin(3x)", 0, 2 * mp.pi),
]:
    g = sp.lambdify(x, read(f), "mpmath")
    cuts = [p, 1, q] if "\\a" in f else [p, q]
    add("area", rf"\I{{{lo}}}{{{hi}}}{{{f}}}{{x}}", mp.nstr(mp.quad(g, cuts), 15))
for q in [r"\I{0}{1}{\f{1}{x}}{x}", r"\I{-1}{1}{\f{1}{x^{2}}}{x}", r"\I{1}{∞}{\f{1}{x}}{x}", r"\I{0}{∞}{e^{x}}{x}", r"\I{1}{∞}{\f{1}{\s{x}}}{x}", r"\I{0}{π}{tan(x)}{x}", r"\I{0}{2}{\f{1}{x-1}}{x}"]:
    add("diverges", q)

# ---- equations: every solution, complex ones too ----
Z = sp.Symbol("x")
for q in r"""2x+3=7
x^{2}-5x+6=0
x^{2}=2
x^{2}+x+1=0
x^{2}-6x+9=0
2x^{2}-3x-2=0
x^{3}-6x^{2}+11x-6=0
x^{3}-3x+1=0
x^{3}=8
x^{4}-5x^{2}+4=0
x^{4}+4=0
x^{5}-x-1=0
x^{3}+x^{2}-x+2=0
\f{1}{x}+\f{1}{x+1}=1
\f{x^{2}-1}{x-1}=0
\f{x}{x-2}=\f{2}{x-2}
x^{6}-1=0""".splitlines():
    l, r = [read(s).subs(x, Z) for s in q.split("=")]
    n, d = sp.fraction(sp.together(l - r))
    p = sp.Poly(n, Z)
    found = [w for w in p.nroots(n=20, maxsteps=200)]
    keep = []
    for w in found:
        if abs(complex(d.subs(Z, w))) > 1e-9 and all(abs(complex(w - k)) > 1e-7 for k in keep):
            keep.append(w)
    add("roots", q, *[num(w) for w in keep]) if keep else add("none", q)
# Real solutions only, found by scanning: these have no polynomial.
for q, lo, hi in [(r"\s{x+1}=x-1", -1, 50), (r"\s{2x+3}-\s{x+1}=1", -1, 50), ("e^{x}=5", -9, 9), ("2^{x}=3^{x-1}", -9, 9), ("e^{2x}-3e^{x}+2=0", -9, 9), ("ln(x)+ln(x-1)=ln(6)", 1.0001, 50),
                  (r"\l{2}(x)=5", .001, 99), (r"\a{x-3}=2", -20, 20), (r"\a{2x+1}=\a{x-4}", -20, 20), ("e^{x}=x+2", -9, 9), ("cos(x)=x", -9, 9), ("x e^{x}=1", -9, 9), ("ln(x)=3-x", .001, 50), ("4^{x}-2^{x}=2", -9, 9)]:
    l, r = map(read, q.split("="))
    g = sp.lambdify(x, l - r, "mpmath")
    grid = [mp.mpf(lo) + (mp.mpf(hi) - lo) * k / 4000 for k in range(4001)]
    vals = [g(p) for p in grid]
    keep = []
    for k in range(4000):
        if mp.im(vals[k]) == 0 == mp.im(vals[k + 1]) and (vals[k] == 0 or vals[k] * vals[k + 1] < 0):
            w = grid[k] if vals[k] == 0 else mp.findroot(g, (grid[k], grid[k + 1]), solver="anderson", tol=1e-22)
            if all(abs(w - h) > 1e-6 for h in keep):
                keep.append(w)
    add("reals", q, *[f"{mp.nstr(w, 17)} 0.0" for w in keep])
for q in ["x+1=x", r"\s{x}=-1", r"\a{x}=-2", "e^{x}=0", r"\f{1}{x}=0"]:
    add("none", q)
for q in ["(x+1)^{2}=x^{2}+2x+1", "2(x+1)=2x+2"]:
    add("always", q)
# All the solutions in one turn.
for q in ["sin(x)=\\f{1}{2}", "cos(x)=-\\f{\\s{3}}{2}", "tan(x)=1", "sin(x)=cos(x)", "sin(2x)=1", "2sin(x)^{2}-3sin(x)+1=0", "sin(2x)=sin(x)", "cos(x)^{2}=\\f{1}{4}", "sin(x)=0.3"]:
    l, r = map(read, q.split("="))
    g = sp.lambdify(x, l - r, "mpmath")
    keep = []
    for k in range(400):
        try:
            w = mp.findroot(g, mp.mpf(k) / 400 * 2 * mp.pi + mp.mpf("0.001"), tol=1e-18)
        except (ValueError, ZeroDivisionError):
            continue
        w = w % (2 * mp.pi)
        if 2 * mp.pi - w < 1e-6:
            w = mp.mpf(0)
        if abs(g(w)) < 1e-9 and all(abs(w - h) > 1e-4 for h in keep):
            keep.append(w)
    add("turn", q, *[f"{mp.nstr(w, 15)} 0.0" for w in sorted(keep)])

# ---- systems ----
for eqs in [["x+y=3", "x-y=1"], ["2x+3y=12", "x-y=1"], ["x+y+z=6", "2x-y+z=3", "x+2y-z=2"], ["x^{2}+y^{2}=25", "x-y=1"], ["x y=6", "x+y=5"], ["y=x^{2}", "y=x+2"], [r"\f{x}{2}+\f{y}{3}=1", "x-y=7"]]:
    us = [x, y, z][:len(eqs)]
    us = [sp.Symbol(u.name) for u in us]
    fs = []
    for q in eqs:
        l, r = map(read, q.split("="))
        fs.append((l - r).subs({x: us[0], y: us[1]} | ({z: us[2]} if len(us) > 2 else {})))
    sols = sp.solve(fs, us, dict=True)
    add("system", rf"\q{len(eqs)}" + "".join("{%s}" % q for q in eqs), *[";".join(num(s[u]) for u in us) for s in sols])
add("none", r"\q2{x+y=1}{x+y=2}")

# ---- vectors and matrices, with x=0.7 y=1.3 z=0.4 ----
P = {x: sp.Rational(7, 10), y: sp.Rational(13, 10), z: sp.Rational(2, 5)}
M = lambda r, cs: sp.Matrix(r, len(cs) // r, [read(s) for s in cs])
W = lambda m: rf"\m{m[0]}x{len(m[1]) // m[0]}" + "".join("{%s}" % s for s in m[1])
cells = lambda m: ";".join(num(sp.sympify(v).subs(P)) for v in (m if hasattr(m, "shape") or isinstance(m, list) else [m]))
A, B = (2, ["1", "2", "3", "4"]), (2, ["0", "-1", r"\f{1}{2}", "5"])
A3, D4 = (3, ["2", "0", "1", "1", "3", "-1", "0", "5", "4"]), (4, "1 2 0 1 0 3 1 2 4 0 1 1 2 1 3 0".split())
U, V = (3, ["1", "2", "3"]), (3, ["4", "-5", "6"])
for q, v in [(W(A) + "*" + W(B), M(*A) * M(*B)), (W(A) + "+" + W(B), M(*A) + M(*B)), (W(A) + "^{-1}", M(*A).inv()), (W(A3) + "^{-1}", M(*A3).inv()), (W(A) + "^{5}", M(*A) ** 5),
             ("det(" + W(A3) + ")", M(*A3).det()), ("det(" + W(D4) + ")", M(*D4).det()), (W(D4) + "^{-1}", M(*D4).inv()), (W(A3) + "ᵀ", M(*A3).T), (W(A3) + "*" + W(U), M(*A3) * M(*U)),
             (W(U) + "*" + W(V), M(*U).cross(M(*V))), (W(U) + "•" + W(V), M(*U).dot(M(*V))), (r"\a{" + W(U) + "}", M(*U).norm())]:
    add("cells", q, cells(v))
grad = lambda f: sp.Matrix([sp.diff(f, v) for v in (x, y, z)])
div = lambda F: sum(sp.diff(F[k], v) for k, v in enumerate((x, y, z)))
curl = lambda F: sp.Matrix([sp.diff(F[2], y) - sp.diff(F[1], z), sp.diff(F[0], z) - sp.diff(F[2], x), sp.diff(F[1], x) - sp.diff(F[0], y)])
for f in ["x^{2}y+z^{3}", "sin(x y)z", r"\f{1}{\s{x^{2}+y^{2}+z^{2}}}", "e^{x}cos(y)"]:
    # Without a z the app answers with a vector in the plane.
    g = grad(read(f))
    add("cells", f"grad({f})", cells(g if "z" in f else g[:2]))
    add("cells", f"lap({f})", cells(div(grad(read(f)))))
for F in [["x y", "y z", "z x"], ["-y", "x", "z^{2}"], ["e^{x y}", "sin(z)", "x^{2}"], [r"\f{x}{x^{2}+y^{2}}", r"\f{y}{x^{2}+y^{2}}", "0"]]:
    add("cells", f"div({W((3, F))})", cells(div(M(3, F))))
    add("cells", f"curl({W((3, F))})", cells(curl(M(3, F))))

# ==== milestone 4 ====
# Letters stand for fixed values, made from their code so that KnownTest can work them out too.
def at(n, cplx=False):
    k = ord(n)
    v = sp.Rational(k * 37 % 101, 60) + sp.Rational(3, 10)
    return v + sp.I * (sp.Rational(k * 53 % 97, 80) - sp.Rational(1, 2)) if cplx else v


def put(v, cplx=""):
    """The value of an expression with every letter at its own."""
    return sp.sympify(v).subs({s: at(s.name, s.name in cplx) for s in sp.sympify(v).free_symbols})


many = lambda vs: ";".join(num(v) for v in vs)

# ---- any letter ----
for q in r"""\f{V}{R}(1-e^{-\f{t}{R C}})
\f{1}{\s{R^{2}+(ω L-\f{1}{ω C})^{2}}}
\d{ω}{\f{1}{\s{R^{2}+(ω L-\f{1}{ω C})^{2}}}}
\d{T}{\f{1}{e^{\f{h f}{k T}}-1}}
\d{θ}{A sin(ω t+θ)cos(θ)}
(m+n)^{3}-(m-n)^{3}
\f{p^{2}-q^{2}}{p+q}
\d{u}{\f{u-v}{u+v}}
α β-β α+γ
\f{1}{\f{1}{R}+\f{1}{S}}
\a{\f{1}{1+iω R C}}
arg(\f{1}{1+iω R C})
Re(\f{1}{1+iω R C})
Im(\f{1}{1+iω R C})
\a{R+iω L}
Re(\f{V}{R+iω L+\f{1}{iω C}})
conj(R+iω L)
\a{e^{-iω t}}
arg(1+iω R C)""".splitlines():
    add("letters", q, "", num(put(read(q))))
# Letters side by side that spell a function's name.
add("letters", "s i n+R e+I m+t a n+d e t+r a n k", "", num(put(read("s*i*n+R*e+I*m+t*a*n+d*e*t+r*a*n*k"))))
QUAD = [("u", "u e^{u}"), ("t", r"\f{1}{2+cos(t)}"), ("u", r"\f{1}{1+e^{u}}"), ("u", r"\f{\s{u}}{1+u}"), ("v", r"\f{v}{v^{2}+u}"), ("k", "k cos(k u)"),
        ("t", "e^{-s t}sin(ω t)"), ("ω", r"\f{1}{R^{2}+ω^{2}L^{2}}"), ("r", r"r^{2}e^{-\f{2r}{a}}"), ("θ", "sin(θ)^{3}"), ("T", r"\f{1}{T(T+u)}"), ("u", r"\s{t^{2}-u^{2}}"), ("w", "ln(u w)")]
for v, f in QUAD:
    lo, hi = (sp.Rational(1, 10), sp.Rational(1, 5)) if "t^{2}-u" in f else (sp.Rational(7, 10), sp.Rational(19, 10))
    g = sp.lambdify(NAMES[v], read(f).subs({s: at(s.name) for s in read(f).free_symbols if s.name != v}), "mpmath")
    add("primitive", f, v, float(lo), float(hi), mp.nstr(mp.quad(g, [mp.mpf(lo.p) / lo.q, mp.mpf(hi.p) / hi.q]), 17))

# ---- letters declared complex ----
real = {n: NAMES[n] for n in "zw"}
for n in "zw":
    NAMES[n] = sp.Symbol(n, complex=True)
for q in r"""conj(z+w)
z conj(z)-\a{z}^{2}
\a{z}^{2}
Re(z^{2})
Im(z w)
\f{z}{conj(z)}
e^{z}
Re(e^{z})
\a{e^{z}}
\s{z^{2}}
\s{z w}
sin(z)
Im(sin(z))
Re(cos(z))
conj(e^{i z})
Re(\f{1}{z})
Im(\f{1}{z+i})
\a{\f{z}{w}}
\a{z-1}^{2}
\f{\a{z}^{2}}{z}
\f{\a{z}^{4}}{conj(z)}
ln(z)
Re(ln(z))
ln(e^{z})
Re(z)+i Im(z)
Re(z)-i Im(z)
Re(z)^{2}+Im(z)^{2}
z^{2}-conj(z)^{2}
Re(z conj(w))
conj(conj(z))
Im(conj(z))
conj(\f{z+i}{w-2i})
cosh(z)^{2}-sinh(z)^{2}
(z+w)^{3}
\f{z^{2}-w^{2}}{z-w}
\a{conj(z)w}
\a{-2z^{3}}
e^{iz}+e^{-iz}
\d{z}{z^{3}sin(z)}
\d{z}{\f{1}{z^{2}+w}}
\d{z}{ln(z)}
arg(z)
\a{z+x}""".splitlines():
    add("letters", q, "z,w", num(put(read(q), "zw")))
# Along a real letter, by differences at high precision.
for f in ["Re(e^{z t})", r"\a{z+t}", "conj(z t^{2})", "Im((z+t)^{3})", "arg(z+t)", r"\a{z}t"]:
    g = lambda v: mp.mpmathify(sp.N(read(f).subs({s: at(s.name, s.name in "zw") for s in read(f).free_symbols if s.name != "t"}).subs(NAMES["t"], v), 30))
    p = mp.mpf(at("t").p) / at("t").q
    w = mp.diff(lambda v: g(sp.Rational(str(mp.nstr(v, 50)))), p, h=mp.mpf(10) ** -9)
    add("letters", rf"\d{{t}}{{{f}}}", "z,w", f"{float(mp.re(w))!r} {float(mp.im(w))!r}")
for q in [r"\d{z}{\a{z}}", r"\d{z}{conj(z)}", r"\d{z}{Re(z)}", r"\I{0}{1}{z}{z}"]:
    add("refused", q, "z")
for v, f in [("z", "z e^{z}"), ("z", r"\f{1}{z}"), ("z", r"\f{1}{z^{2}+1}"), ("t", "e^{z t}"), ("z", "z^{2}sin(z)"), ("t", r"\f{1}{t+z}")]:
    # Along the straight line between two points, whatever the path.
    lo, hi = (sp.Rational(7, 10), sp.Rational(19, 10))
    g = sp.lambdify(NAMES[v], read(f).subs({s: at(s.name, s.name in "zw") for s in read(f).free_symbols if s.name != v}), "mpmath")
    w = mp.quad(g, [mp.mpf(lo.p) / lo.q, mp.mpf(hi.p) / hi.q])
    add("path", f, v, "z,w", f"{float(mp.re(w))!r} {float(mp.im(w))!r}")

# ---- equations with a complex unknown: every solution with |z| < 7, by Newton in the plane from many places ----
def plane(q):
    l, r = [read(s) for s in q.split("=")]
    g = sp.lambdify(NAMES["z"], l - r, [{"conjugate": lambda v: complex(v).conjugate(), "re": lambda v: complex(v).real, "im": lambda v: complex(v).imag, "Abs": abs}, "cmath"])
    keep = []
    for m in range(-14, 15):
        for n in range(-14, 15):
            p = complex(m * .5 + .0123, n * .5 + .0171)
            try:
                for _ in range(60):
                    v, h = complex(g(p)), 1e-6
                    fx, fy = (complex(g(p + h)) - complex(g(p - h))) / (2 * h), (complex(g(p + h * 1j)) - complex(g(p - h * 1j))) / (2 * h)
                    det = fx.real * fy.imag - fy.real * fx.imag
                    step = complex((v.real * fy.imag - fy.real * v.imag) / det, (fx.real * v.imag - v.real * fx.imag) / det)
                    p -= step
                    if abs(step) < 1e-14 * (1 + abs(p)):
                        break
                else:
                    continue
                if abs(complex(g(p))) < 1e-9 and abs(p) < 7 and all(abs(p - k) > 1e-6 for k in keep):
                    keep.append(p)
            except (ZeroDivisionError, OverflowError, ValueError):
                continue
    return keep


for q in r"""z^{2}=-4
z^{2}+2z+5=0
z^{3}=8i
z^{4}=-16
z^{5}=1+i
z^{2}=3+4i
z^{2}=i
z^{2}-(3+i)z+2+2i=0
z^{3}+(1-i)z+2=0
z+2conj(z)=3+i
z^{2}=conj(z)
2z-i conj(z)=1
\f{z-1}{z+1}=i
\a{z}+z=2+i
z conj(z)+2z=3+2i
Re(z)+i z=1
z^{4}+z^{2}+1=0
e^{z}=-1
e^{z}=1+i
sin(z)=2
cos(z)=i
cosh(z)=0
sinh(z)=2
tan(z)=2i
tanh(z)=2
2^{z}=3
e^{2z}-3e^{z}+2=0
ln(z)=1+i
\s{z}=1+i
(z^{2}+1)^{3}=8""".splitlines():
    found = plane(q)
    assert found, q
    add("plane", q, *[f"{w.real!r} {w.imag!r}" for w in found])
for q in ["e^{z}=0", r"\a{z}=-1", "z=z+1", r"z+conj(z)=i", r"\s{z}=-1"]:
    add("noplane", q)
NAMES |= real

# ---- eigenvalues: value, how often it counts, how many independent eigenvectors ----
def spectrum(m):
    n = m.rows
    lam = sp.Symbol("λλ")
    mp.mp.dps = 60
    c = [mp.mpmathify(sp.N(v, 60)) for v in sp.Poly(m.charpoly(lam).as_expr(), lam).all_coeffs()]
    A = mp.matrix(n, n)
    for r in range(n):
        for k in range(n):
            A[r, k] = mp.mpmathify(sp.N(m[r, k], 60))
    rings = []
    for w in mp.polyroots(c, maxsteps=2000, extraprec=2000, error=False):
        ring = next((g for g in rings if abs(g[0] - w) < 1e-7), None)
        ring.append(w) if ring else rings.append([w])
    out = []
    for g in rings:
        w = sum(g) / len(g)
        sv = mp.svd_c(A - w * mp.eye(n), compute_uv=False)
        geo = sum(1 for v in sv if v < mp.mpf(10) ** -12)
        out.append(f"{float(mp.re(w))!r} {float(mp.im(w))!r};{len(g)};{geo}")
    mp.mp.dps = 30
    return out


sq = lambda text: (len(text.split("/")), [c for r in text.split("/") for c in r.split()])
AA = "1 2 3 0 0 0/4 5 6 0 0 0/7 8 10 0 0 0/0 0 0 1 2 3/0 0 0 4 5 6/0 0 0 7 8 10"
for text in ["2 1/1 2", "1 2/3 4", "0 -1/1 0", "5 4/1 2", "1 1/0 1", "0 0/0 0", "1 0 0/0 1 0/0 0 1", "2 0 0/0 3 4/0 4 9", "4 1 -1/2 5 -2/1 1 2", "2 -1 0/-1 2 -1/0 -1 2", "1 2 3/4 5 6/7 8 10", "1 2 3/4 5 6/7 8 9",
             r"1 \f{1}{2} \f{1}{3}/\f{1}{2} \f{1}{3} \f{1}{4}/\f{1}{3} \f{1}{4} \f{1}{5}", "0 1 0 0/0 0 1 0/0 0 0 1/1 0 0 0", "5 4 2 1/0 1 -1 -1/-1 -1 3 0/1 1 -1 2", "2 -1 0 0 0/-1 2 -1 0 0/0 -1 2 -1 0/0 0 -1 2 -1/0 0 0 -1 2",
             "2 -1 0 0 0 0/-1 2 -1 0 0 0/0 -1 2 -1 0 0/0 0 -1 2 -1 0/0 0 0 -1 2 -1/0 0 0 0 -1 2", "3 1 4 1 5 9/2 6 5 3 5 8/9 7 9 3 2 3/8 4 6 2 6 4/3 3 8 3 2 7/9 5 0 2 8 8", AA, "1 i/-i 1", "0 1+i/1-i 1", "i 1/0 -i",
             r"\s{2} 1/1 \s{2}", r"\f{1}{2} \f{1}{3}/\f{1}{4} \f{1}{5}", r"0 \s{2} 0/\s{2} 0 1/0 1 0", "3 1 0 0/0 3 0 0/0 0 3 1/0 0 0 3", "0 1/-6 -5", "0.5 0.25/0.5 0.75",
             "a b/b a", "a 1 0/0 b 1/0 0 c", "a b b/b a b/b b a", "cos(θ) -sin(θ)/sin(θ) cos(θ)", "a b/c d", r"0 1/-ω^{2} -2ζω", "a 0 b/0 c 0/b 0 a", "λ 1/0 λ"]:
    n, cs = sq(text)
    add("eig", f"eig({W((n, cs))})", *spectrum(M(n, cs).applyfunc(put)))

# ---- larger matrices and systems ----
B5 = sq("2 1 0 3 1/1 4 1 0 2/0 1 3 1 1/3 0 1 5 0/1 2 1 0 6")
B6 = sq("3 1 4 1 5 9/2 6 5 3 5 8/9 7 9 3 2 3/8 4 6 2 6 4/3 3 8 3 2 7/9 5 0 2 8 8")
Q5 = sq(r"\f{1}{2} 1 0 0 \s{2}/1 \f{1}{3} 1 0 0/0 1 -1 1 0/0 0 1 2 1/\s{2} 0 0 1 1")
VM = sq("1 a a^{2} a^{3}/1 b b^{2} b^{3}/1 c c^{2} c^{3}/1 d d^{2} d^{3}")
for q, v in [(f"det({W(B5)})", M(*B5).det()), (f"det({W(B6)})", M(*B6).det()), (W(B5) + "^{-1}", M(*B5).inv()), (W(B6) + "^{-1}", M(*B6).inv()), (f"det({W(Q5)})", M(*Q5).det()), (W(Q5) + "^{-1}", M(*Q5).inv()),
             (W(B6) + "*" + W(B6), M(*B6) ** 2), (W(B5) + "^{4}", M(*B5) ** 4), (f"tr({W(B6)})", M(*B6).trace()), (f"rank({W(B6)})", M(*B6).rank()), (f"rank({W(sq('1 2 3/4 5 6/7 8 9'))})", 2), (r"rank(\m2x4{1}{2}{3}{4}{2}{4}{6}{8})", 1),
             (f"rank({W(sq('0 0/0 0'))})", 0), (f"det({W(VM)})", M(*VM).det()), (f"tr({W(VM)})", M(*VM).trace()), (W(sq("a b 0/c d 1/0 1 a")) + "^{-1}", M(*sq("a b 0/c d 1/0 1 a")).inv())]:
    add("letters", q, "", many(put(w) for w in (v if hasattr(v, "shape") else [v])))
for eqs, us in [("w+x+y+z=10|w-x+y-z=-2|2w+x-y+3z=13|w+2x+3y-z=10", "xyzw"), ("x+y=3|y+z=5|z+t=7|t+u=9|u+x=6", "xyztu"), ("2x+y=1|x+2y+z=2|y+2z+t=3|z+2t+u=4|t+2u+v=5|u+2v=6", "xyztuv"),
                ("x+y+z=6|x y+y z+z x=11|x y z=6", "xyz"), (r"\f{x}{2}+y=1|y+\f{z}{3}=2|z-t=\f{1}{2}|x+t=0", "xyzt")]:
    qs = eqs.split("|")
    sols = sp.solve([read(q.split("=")[0]) - read(q.split("=")[1]) for q in qs], [NAMES[u] for u in us], dict=True)
    add("system", rf"\q{len(qs)}" + "".join("{%s}" % q for q in qs), *[many(s_[NAMES[u]] for u in us) for s_ in sols])
# Systems where dividing by an unknown would lose a solution, all real; found by SymPy's Groebner route.
for eqs in ["x y=y|x^{2}+y^{2}=4", "x y=0|x+y=3", "x^{2}-y^{2}-x=0|2x y+y=0", "x(y-1)=0|y(x-2)=0", "x y=x|y^{2}=x+1", "x^{2}y=4y|x+y=5", "x y z=0|x+y=1|y+z=2"]:
    qs = eqs.split("|")
    us = [NAMES[u] for u in "xyz"[:len(qs)]]
    ps = [sp.expand(read(q.split("=")[0]) - read(q.split("=")[1])) for q in qs]
    add("system", rf"\q{len(qs)}" + "".join("{%s}" % q for q in qs), *[many(v) for v in sorted(sp.solve_poly_system(ps, *us), key=str)])
add("none", r"\q4{x+y=1}{y+z=1}{z+t=1}{x+y+z+t=3}")

# ---- ∇ in cylindrical and spherical coordinates: written out in x, y, z, differentiated there, and read along the local directions ----
R, TH, PH, Z = NAMES["r"], NAMES["θ"], NAMES["φ"], NAMES["z"]
rho, big = sp.sqrt(x**2 + y**2), sp.sqrt(x**2 + y**2 + z**2)
SYSTEMS = {
    "cyl": ({R: rho, PH: sp.atan2(y, x)}, lambda p: (p[R] * sp.cos(p[PH]), p[R] * sp.sin(p[PH]), p[Z]),
            [sp.Matrix([x, y, 0]) / rho, sp.Matrix([-y, x, 0]) / rho, sp.Matrix([0, 0, 1])]),
    "sph": ({R: big, TH: sp.acos(z / big), PH: sp.atan2(y, x)}, lambda p: (p[R] * sp.sin(p[TH]) * sp.cos(p[PH]), p[R] * sp.sin(p[TH]) * sp.sin(p[PH]), p[R] * sp.cos(p[TH])),
            [sp.Matrix([x, y, z]) / big, sp.Matrix([x * z, y * z, -rho**2]) / (rho * big), sp.Matrix([-y, x, 0]) / rho]),
}
here = {s: at(s.name) for s in (R, TH, PH, Z)}


def local(sys, v):
    """A number, or a Cartesian vector's parts along the local directions, at the test point."""
    _, place, dirs = SYSTEMS[sys]
    p = dict(zip((x, y, z), place(here)))
    val = lambda e: sp.N(sp.sympify(e).subs(p, simultaneous=True), 25)
    if not hasattr(v, "shape"):
        return many([val(v)])
    w = [val(c) for c in v]
    return many(sum(val(d[k]) * w[k] for k in range(3)) for d in dirs)


for sys, fields in {"cyl": ["r^{2}sin(φ)+z", "r z cos(φ)", "ln(r)", r"\f{1}{r}", "r^{3}cos(3φ)", "e^{-r}z^{2}", r"\s{r^{2}+z^{2}}"],
                    "sph": [r"\f{1}{r}", "r^{2}cos(θ)", "r sin(θ)cos(φ)", r"\f{cos(θ)}{r^{2}}", "e^{-r}sin(θ)sin(φ)", "r^{2}", r"\f{e^{-r}}{r}", "r^{2}sin(θ)^{2}sin(2φ)"]}.items():
    for f in fields:
        g = read(f).subs(SYSTEMS[sys][0], simultaneous=True)
        add("letters", f"grad{sys}({f})", "", local(sys, grad(g)))
        add("letters", f"lap{sys}({f})", "", local(sys, div(grad(g))))
for sys, fields in {"cyl": [["r", "0", "z"], ["0", "r", "0"], ["0", r"\f{1}{r}", "0"], ["r^{2}cos(φ)", "r z sin(φ)", "z^{2}"], ["z", "r φ", "r^{2}"], ["cos(φ)", "-sin(φ)", "0"]],
                    "sph": [["r", "0", "0"], [r"\f{1}{r^{2}}", "0", "0"], ["0", "0", "r sin(θ)"], ["r cos(θ)", "r sin(θ)", "0"], ["sin(φ)", "cos(θ)cos(φ)", "r"], [r"\f{2cos(θ)}{r^{3}}", r"\f{sin(θ)}{r^{3}}", "0"], ["r^{2}", "r θ", "r φ sin(θ)"]]}.items():
    for F in fields:
        G = sp.zeros(3, 1)
        for k, d in enumerate(SYSTEMS[sys][2]):
            G += read(F[k]).subs(SYSTEMS[sys][0], simultaneous=True) * d
        add("letters", f"div{sys}({W((3, F))})", "", local(sys, div(G)))
        add("letters", f"curl{sys}({W((3, F))})", "", local(sys, curl(G)))
        add("letters", f"lap{sys}({W((3, F))})", "", local(sys, sp.Matrix([div(grad(c_)) for c_ in G])))
for q in ["gradsph(x^{2})", "gradcyl(r θ)", r"divsph(\m2x1{r}{θ})", "divcyl(r)"]:
    add("refused", q, "")

open(f"{out}/known.tsv", "w").write("\n".join(rows) + "\n")
print(len(rows), "known answers")

# ---- units: 7 of each in the base unit, by Pint ----
ureg = pint.UnitRegistry()
UNITS = {
    "length": ("m", "cm m mm km inch foot yard mile um nm pm angstrom thou nautical_mile astronomical_unit light_year parsec"),
    "mass": ("kg", "kg g mg ug tonne pound ounce stone short_ton slug unified_atomic_mass_unit"),
    "temperature": ("K", "degC degF K degR"),
    "area": ("m**2", "m**2 cm**2 mm**2 km**2 hectare inch**2 foot**2 yard**2 acres mile**2"),
    "volume": ("m**3", "liter m**3 milliliter mm**3 gallon imperial_gallon fluid_ounce pint inch**3 foot**3 oil_barrel"),
    "speed": ("m/s", "m/s km/hour mile/hour knot foot/s speed_of_light"),
    "pressure": ("Pa", "bar Pa kPa MPa mbar atm psi torr mmHg inHg technical_atmosphere"),
    "force": ("N", "N kN mN kilogram_force pound_force dyne"),
    "energy": ("J", "J kJ MJ Wh kWh calorie kcal eV Btu_it foot_pound erg"),
    "power": ("W", "W mW kW MW horsepower metric_horsepower Btu_it/hour"),
    "torque": ("N*m", "N*m N*cm kilogram_force*m foot*pound_force inch*pound_force"),
    "angle": ("turn", "degree rad mrad turn grade arcminute arcsecond"),
    "time": ("s", "s ms us ns minute hour day week julian_year"),
    "frequency": ("turn/s", "turn/s kiloturn/s megaturn/s gigaturn/s rpm rad/s"),
    "density": ("kg/m**3", "kg/m**3 g/cm**3 pound/foot**3 pound/inch**3"),
    "flow": ("m**3/s", "liter/minute liter/s m**3/hour m**3/s gallon/minute foot**3/minute"),
    "charge": ("C", "C mA*hour A*hour uC nC"),
    "magnetic field": ("T", "T mT uT gauss"),
    "data": ("byte", "megabyte byte kilobyte gigabyte terabyte kibibyte mebibyte gibibyte tebibyte bit kilobit megabit gigabit"),
}
src = open(f"{out}/../../main/java/dev/claudio/solve/tools/Units.kt").read()
lines = []
for part in re.split(r"Quantity\(", src[src.index("val quantities"):])[1:]:
    name = re.match(r'"([^"]+)"', part).group(1)
    symbols = re.findall(r'(?:\bu|Unit)\("([^"]+)",', part)
    base, theirs = UNITS[name][0], UNITS[name][1].split()
    assert len(symbols) == len(theirs), (name, symbols, theirs)
    for s, u in zip(symbols, theirs):
        # Pint keeps the gauss in a system of its own.
        v = 7e-4 if u == "gauss" else ureg.Quantity(7.0, u).to(base).magnitude
        lines.append(f"{name}\t{s}\t{v!r}")
open(f"{out}/units.tsv", "w").write("\n".join(lines) + "\n")
print(len(lines), "units")

# ---- grad, div, curl and laplacian in the tables, against the general formula with scale factors ----
r_, th, ph, zz = sp.symbols("r θ φ z", positive=True)


def field(code, q):
    """A table entry's right side as SymPy, with f and F as unknown functions of the coordinates q."""
    f = sp.Function("f")(*q)
    local = {str(v): v for v in q}
    pos = 0

    def total(stop):
        nonlocal pos
        v, sign = 0, 1
        while pos < len(code) and code[pos] not in stop:
            if code[pos] in "+-":
                sign = 1 if code[pos] == "+" else -1
                pos += 1
            v += sign * term(stop)
        return v

    def slot():
        nonlocal pos
        assert code[pos] == "{"
        pos += 1
        v = total("}")
        pos += 1
        return v

    def term(stop):
        nonlocal pos
        v = 1
        while pos < len(code) and code[pos] not in stop + "+-":
            v *= atom()
        return v

    def atom():
        nonlocal pos
        rest = code[pos:]
        if rest[0] == " ":
            pos += 1
            return 1
        if rest.startswith("\\d{∂"):
            var = local[rest[4]]
            pos += 6
            return sp.diff(slot(), var)
        if rest.startswith("\\f"):
            pos += 2
            n = slot()
            return n / slot()
        if rest.startswith("F_{"):
            pos += 5
            return sp.Function("F" + rest[3])(*q)
        if rest.startswith("sin"):
            pos += 3
            e = 1
            if code[pos] == "^":
                pos += 1
                e = slot()
            pos += 1
            v = total(")")
            pos += 1
            return sp.sin(v) ** e
        if rest[0] == "(":
            pos += 1
            v = total(")")
            pos += 1
        elif rest[0].isdigit():
            pos += 1
            v = sp.Integer(rest[0])
        else:
            pos += 1
            v = f if rest[0] == "f" else local[rest[0]]
        if code[pos:pos + 2] == "^{":
            pos += 1
            v = v ** slot()
        return v

    if code.startswith("\\m3x1"):
        pos = 5
        return [slot() for _ in range(3)]
    return [total("")]


table = open(f"{out}/../../main/java/dev/claudio/solve/tools/Formulas.kt").read()
checked = 0
for title, q, h in [("# Cartesian", (x, y, z), (1, 1, 1)), ("# cylindrical", (r_, ph, zz), (1, r_, 1)), ("# spherical", (r_, th, ph), (1, r_, r_ * sp.sin(th)))]:
    f = sp.Function("f")(*q)
    F = [sp.Function(f"F{v}")(*q) for v in q]
    H = h[0] * h[1] * h[2]
    d = lambda v, k: sp.diff(v, q[k])
    G = [d(f, k) / h[k] for k in range(3)]
    flux = lambda A: [sum(d(A[k] * H / h[k], k) for k in range(3)) / H]
    turn = [(d(F[(k + 2) % 3] * h[(k + 2) % 3], (k + 1) % 3) - d(F[(k + 1) % 3] * h[(k + 1) % 3], (k + 2) % 3)) * h[k] / H for k in range(3)]
    truth = dict(grad=G, div=flux(F), curl=turn, lap=flux(G))
    for line in table[table.index(title):].split("# ")[1].splitlines()[1:]:
        if "=" not in line:
            continue
        name, right = line.strip().split("=", 1)
        want, got = truth[name.split("(")[0]], field(right, q)
        assert len(want) == len(got) and all(sp.simplify(p - g) == 0 for p, g in zip(want, got)), (title, line)
        checked += 1
print(checked, "vector formulas hold")
