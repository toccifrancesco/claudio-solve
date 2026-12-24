#!/usr/bin/env python3
"""Integers, floating-point bits and characters worked out without the app.

    python known_code.py ../src/test/resources

Two judges for the integers. Lines in C's own operators are compiled with gcc and run, on int8_t to uint64_t: what comes out settles
precedence, wrap-around and shifts. The others (NAND, rotations, byte swap…) are random trees worked out with Python's endless integers and
only then written down, with no more brackets than the precedence asks for. The bits of a number come from struct (NumPy for halves),
the bytes of a character from str.encode.
"""
import random, struct, subprocess, sys, tempfile
from decimal import Decimal
from fractions import Fraction
import numpy as np

R = random.Random(8)
LEVEL = {"OR": 0, "NOR": 0, "XOR": 1, "AND": 2, "NAND": 2, "<<": 3, ">>": 3, ">>>": 3, "ROL": 3, "ROR": 3, "+": 4, "−": 4, "×": 5, "÷": 5, "mod": 5}
RADIX = dict(HEX=16, DEC=10, OCT=8, BIN=2)


def text(v, radix):
    digits = ""
    while True:
        digits = "0123456789ABCDEF"[v % radix] + digits
        v //= radix
        if not v:
            return digits


class Word:
    def __init__(self, bits, signed):
        self.bits, self.signed, self.size = bits, signed, 1 << bits
        self.min, self.max = (-(self.size >> 1), (self.size >> 1) - 1) if signed else (0, self.size - 1)

    def wrap(self, v):
        v %= self.size
        return v - self.size if v > self.max else v


class Skip(Exception):
    pass


def tree(depth, w, ops, base):
    """(what it is worth, its tokens, the level it binds at, the first true value that didn't fit)"""
    if depth == 0 or R.random() < .15:
        v = R.choice([R.randrange(w.min, w.max + 1), R.randrange(0, min(w.max, 300) + 1), R.randrange(0, 10), w.max, 1])
        if v >= 0:
            return v, [text(v, RADIX[base])], 9, None
        # Below zero: with its sign in decimal, as bits elsewhere.
        return (v, ["−", text(-v, 10)], 6, None) if base == "DEC" else (v, [text(v % w.size, RADIX[base])], 9, None)
    if R.random() < .15:
        op = R.choice([o for o in ("−", "NOT", "BSWAP") if o in ops or o == "−"])
        a, t, level, lost = tree(depth - 1, w, ops, base)
        if level < 6 or op == "−":
            t = ["("] + t + [")"]
        v = {"−": -a, "NOT": ~a, "BSWAP": int.from_bytes((a % w.size).to_bytes(w.bits // 8, "little"), "big")}[op]
        if lost is None and op == "−" and not w.min <= v <= w.max:
            lost = v
        return w.wrap(v), [op] + t, 6, lost
    op = R.choice([o for o in LEVEL if o in ops])
    a, s, la, lost = tree(depth - 1, w, ops, base)
    if op in ("<<", ">>", ">>>", "ROL", "ROR"):
        b = R.randrange(0, w.bits)
        t, lb, other = [text(b, RADIX[base])], 9, None
    else:
        b, t, lb, other = tree(depth - 1, w, ops, base)
    lost = other if lost is None else lost
    if la < LEVEL[op]:
        s = ["("] + s + [")"]
    if lb <= LEVEL[op]:
        t = ["("] + t + [")"]
    u, z = a % w.size, b % w.size
    if op in ("÷", "mod"):
        if b == 0:
            raise Skip
        q = abs(a) // abs(b) * (1 if (a < 0) == (b < 0) else -1)
        v = q if op == "÷" else a - q * b
    else:
        v = {"+": lambda: a + b, "−": lambda: a - b, "×": lambda: a * b, "AND": lambda: u & z, "OR": lambda: u | z, "XOR": lambda: u ^ z, "NAND": lambda: ~(u & z), "NOR": lambda: ~(u | z),
             "<<": lambda: u << b, ">>": lambda: a >> b, ">>>": lambda: u >> b, "ROL": lambda: u << b | u >> (w.bits - b), "ROR": lambda: u >> b | u << (w.bits - b)}[op]()
    if lost is None and op in "+−×÷" and not w.min <= v <= w.max:
        lost = v
    return w.wrap(v), s + [op] + t, LEVEL[op], lost


def integers(count, ops):
    out = []
    while len(out) < count:
        w = Word(R.choice((8, 16, 32, 64)), R.random() < .5)
        base = R.choice(list(RADIX))
        try:
            v, t, _, lost = tree(R.choice((1, 2, 3)), w, ops, base)
        except Skip:
            continue
        if 1 < len(t) < 40:
            out.append([base, str(w.bits), "signed" if w.signed else "unsigned", " ".join(t), str(v), "" if lost is None else str(lost)])
    return out


def compiled(rows):
    """The same lines, as gcc understands them."""
    names = {"×": "*", "÷": "/", "mod": "%", "AND": "&", "OR": "|", "XOR": "^", "NOT": "~", "−": "-", "+": "+", "<<": "<<", ">>": ">>", "(": "(", ")": ")"}
    code = ["#include <stdint.h>", "#include <stdio.h>", "int main(void) {"]
    for base, bits, signed, line, *_ in rows:
        kind = ("" if signed == "signed" else "u") + f"int{bits}_t"
        words = []
        for t in line.split():
            words.append(names.get(t) or f"({kind})0x{int(t, RADIX[base]):x}ull")
        shown = "%lld" if signed == "signed" else "%llu"
        code.append(f'  printf("{shown}\\n", ({"long long" if signed == "signed" else "unsigned long long"})({kind})({" ".join(words)}));')
    with tempfile.TemporaryDirectory() as d:
        open(d + "/a.c", "w").write("\n".join(code + ["  return 0;", "}"]))
        subprocess.run(["gcc", "-w", "-O0", "-fwrapv", "-o", d + "/a", d + "/a.c"], check=True)
        return subprocess.run([d + "/a"], capture_output=True, text=True, check=True).stdout.split()


BY_HAND = """DEC|8|unsigned|200 + 100|44|300
DEC|8|unsigned|5 − 10|251|-5
DEC|8|signed|127 + 1|-128|128
DEC|8|signed|− 128|-128|
DEC|8|signed|− 128 ÷ − 1|-128|128
DEC|8|signed|− 7 ÷ 2|-3|
DEC|8|signed|− 7 mod 2|-1|
DEC|8|signed|7 mod − 2|1|
HEX|8|signed|FF|-1|
HEX|8|unsigned|FF|255|
HEX|8|signed|80 >> 1|-64|
HEX|8|signed|80 >>> 1|64|
HEX|8|unsigned|80 >> 7|1|
HEX|8|unsigned|81 ROL 1|3|
HEX|8|unsigned|81 ROR 1|192|
HEX|8|unsigned|81 ROL 9|3|
HEX|8|unsigned|1 << 8|0|
HEX|8|signed|80 >> 8|-1|
HEX|32|unsigned|BSWAP 12345678|2018915346|
HEX|16|unsigned|BSWAP ( AB CD )||
HEX|16|unsigned|NOT 0|65535|
HEX|64|unsigned|NOT 0|18446744073709551615|
DEC|64|signed|9223372036854775807 + 1|-9223372036854775808|9223372036854775808
BIN|8|unsigned|1100 AND 1010|8|
BIN|8|unsigned|1100 OR 1010|14|
BIN|8|unsigned|1100 XOR 1010|6|
BIN|8|unsigned|1100 NAND 1010|247|
BIN|8|unsigned|1100 NOR 1010|241|
DEC|32|signed|1 + 2 × 3|7|
DEC|32|signed|1 OR 2 AND 4|1|
DEC|32|signed|1 << 2 + 1|8|
OCT|16|unsigned|755|493|
DEC|8|unsigned|256|DOESN'T FIT|
DEC|8|signed|128|DOESN'T FIT|
HEX|8|unsigned|1FF|NEEDS 9 BITS|
DEC|32|signed|5 ÷ 0|DIVISION BY ZERO|
DEC|32|signed|5 mod 0|DIVISION BY ZERO|
DEC|32|signed|1 << − 1|NEGATIVE|
DEC|32|signed|5 +|UNFINISHED|
DEC|32|signed|5 × ÷ 3|SYNTAX|
BIN|8|unsigned|1 0 2|SYNTAX|"""

NUMBERS = """0 1 -1 2 0.5 0.1 0.2 0.3 -0.1 1.5 3.14159265358979 100 1000 65504 65519 65520 65536 1E5 0.00006103515625 6.1E-5 5.9604644775390625E-8 2.98E-8 2.9802322387695312E-8 2.9802322387695313E-8
16777216 16777217 16777219 3.4028235E38 3.4028236E38 3.5E38 1.17549435E-38 1.1754942E-38 1E-45 7E-46 1.4E-45 9007199254740992 9007199254740993 9007199254740995 1.7976931348623157E308 1.7976931348623159E308 1E309
2.2250738585072014E-308 2.2250738585072011E-308 5E-324 2E-324 3E-324 4.9406564584124654E-324 1E400 1E-400 -1E400 123456789 0.333333333333333333333 6.02214076E23 1.602176634E-19 299792458 1E999999999 1E-999999999 1E22 1E23""".split()
FORMATS = dict(HALF=(np.float16, "H", 2), SINGLE=(np.float32, "I", 4), DOUBLE=(np.float64, "Q", 8))


def nearest(x, name):
    """The bits nearest to x, by comparing x exactly with its neighbours: struct rounds twice for halves and singles."""
    kind, code, size = FORMATS[name]
    big = {"HALF": Fraction(65520), "SINGLE": Fraction(2) ** 128 - Fraction(2) ** 103, "DOUBLE": Fraction(2) ** 1024 - Fraction(2) ** 970}[name]
    exact = Fraction(Decimal(x)) if abs(Decimal(x).adjusted()) < 5000 else None
    top = {"HALF": 0x7C00, "SINGLE": 0x7F800000, "DOUBLE": 0x7FF0000000000000}[name]
    sign = 1 << (size * 8 - 1) if x.startswith("-") else 0
    if exact is None:
        return sign | (top if Decimal(x).adjusted() > 0 else 0)
    a = abs(exact)
    if a >= big:
        return sign | top
    lo, hi = 0, top - 1
    value = lambda p: Fraction(float(np.frombuffer(struct.pack("<" + code, p), kind)[0]))
    while lo < hi:
        m = (lo + hi + 1) // 2
        lo, hi = (m, hi) if value(m) <= a else (lo, m - 1)
    if lo < top - 1:
        down, up = a - value(lo), value(lo + 1) - a
        if up < down or up == down and lo & 1:
            lo += 1
    return sign | lo


def floats():
    out = []
    more = [f"{R.uniform(-10, 10):.{R.randrange(1, 18)}g}E{R.randrange(-45, 40)}".replace("e", "E") for _ in range(120)]
    for x in NUMBERS + [m for m in more if m.count("E") == 1]:
        for name, (kind, code, size) in FORMATS.items():
            p = nearest(x, name)
            if name == "DOUBLE" and abs(Decimal(x).adjusted()) < 5000:
                assert struct.unpack("<Q", struct.pack("<d", float(x)))[0] == p, x
            v = np.frombuffer(struct.pack("<" + code, p), kind)[0]
            exact = "" if np.isinf(v) else format(Decimal(float(v)), "f")
            short = str(np.format_float_scientific(v, unique=True, trim="-", exp_digits=1)) if np.isfinite(v) else str(v)
            out.append(["float", name, x, format(p, "X"), exact, short])
    return out


CHARACTERS = "A a 0 ~ é ß € Ω ω √ 中 あ א 😀 🇮 𝄞 \u0301 \u200d \ufeff \uffff \U0010ffff ß ÿ Ā \u07ff \u0800".split(" ")

if __name__ == "__main__":
    c = integers(400, {"+", "−", "×", "÷", "mod", "AND", "OR", "XOR", "NOT", "<<", ">>"})
    # 8 and 16 bits are promoted to int halfway through a line in C: there only one operation at a time is the same arithmetic.
    ran = compiled(c)
    agreed = [r for r, v in zip(c, ran) if r[4] == v]
    odd = [(r, v) for r, v in zip(c, ran) if r[4] != v]
    assert all(int(r[1]) < 32 for r, _ in odd), [o for o in odd if int(o[0][1]) >= 32][:5]
    print(len(agreed), "lines on which gcc agrees with the tree,", len(odd), "of 8 or 16 bits set aside: C works them out in 32")
    out = [["int", *r] for r in agreed + integers(500, set(LEVEL) | {"NOT", "BSWAP"})]
    for line in BY_HAND.splitlines():
        r = line.split("|")
        if r[4]:
            out.append(["int", *r])
    out += floats()
    for ch in CHARACTERS:
        b = ch.encode("utf-16-be")
        out.append(["char", str(ord(ch)), " ".join(f"{x:02X}" for x in ch.encode("utf-8")), " ".join(f"{b[i]:02X}{b[i + 1]:02X}" for i in range(0, len(b), 2))])
    with open(sys.argv[1] + "/known_code.tsv", "w") as f:
        f.write("\n".join("\t".join(r) for r in out) + "\n")
    print(len(out), "answers")
