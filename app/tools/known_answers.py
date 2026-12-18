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
x, y, z, t, a, b, c = sp.symbols("x y z t a b c", real=True)
NAMES = dict(x=x, y=y, z=z, t=t, a=a, b=b, c=c, e=sp.E, π=sp.pi, i=sp.I)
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
            if k in "fr":
                g2, i = group(s, i)
            v = {"f": lambda: read(g1) / read(g2), "s": lambda: sp.sqrt(read(g1)), "a": lambda: sp.Abs(read(g1)),
                 "r": lambda: read(g2) ** (1 / read(g1)), "l": lambda: sp.log(atom(), read(g1))}[k]()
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
