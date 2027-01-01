<p align="center"><img src="docs/icon.png" width="96" alt="Solve icon: a graphing calculator from edge to edge, a green curve on its screen above, six keys below"></p>

# Solve

**A calculator for engineers that keeps the exact answer.** Fractions, roots, π, e
and complex numbers stay exact, with the decimals next to them. A symbolic mode
solves equations, integrals, differential equations, limits and transforms, shows the
steps when you ask, and draws graphs, surfaces, Bode and Nyquist diagrams. There is a
mode for programmers too, with formula tables, a unit converter and physical constants.

Solve is part of **claudio**, a suite of vibe-coded Android apps with a black
theme and a bold look inspired by [Teenage Engineering](https://teenage.engineering)
hardware. All claudio apps are open source and free.

**Private and offline.** Solve asks for no permissions at all, not even the
network. Everything is worked out on the phone. No accounts, no ads, no analytics.

<p align="center">
  <img src="docs/screenshots/sci.png" width="200" alt="Scientific mode: √12 + 1/3 gives 1/3 + 2√3 and its decimals">
  <img src="docs/screenshots/sym.png" width="200" alt="Symbolic mode: the integral of x sin(x)">
  <img src="docs/screenshots/steps.png" width="200" alt="The steps of that integral: by parts, then a known form">
  <img src="docs/screenshots/surface.png" width="200" alt="The surface z = sin(x) cos(y)">
</p>
<p align="center">
  <img src="docs/screenshots/bode.png" width="200" alt="The Bode diagram of 10/(s(s+2)) with its phase margin">
  <img src="docs/screenshots/code.png" width="200" alt="Programmer mode: DEAD AND FF00 in four bases">
  <img src="docs/screenshots/formulas.png" width="200" alt="The derivatives formula table">
  <img src="docs/screenshots/help.png" width="200" alt="The help page, with examples to open">
</p>

## Install

Download the APK from the [latest release](../../releases/latest) and open it on
your phone (you may need to allow installs from your browser or file manager).
Android 10 or newer is required.

The release APK is signed with a debug key, so Android may show a warning, and
future versions install over it only if they are signed with the same key.

## What it does

**Basic and scientific modes.** Fractions, roots and exponents are typed in place,
as they look on paper; tap anywhere to move the cursor. The result shows in grey
while you type, and `=` makes it final. `≈` swaps which is bigger: the exact value
or the decimals. `ANS` keeps the exact value, so ⅓ × 3 is 1. Parentheses left open
are drawn as grey ghosts and close themselves on `=`.

**One color per family**, on the keys and on the display: orange operators, blue
trigonometry, light blue logs and exponentials, magenta shapes (fraction, power,
root), green values, yellow letters, violet calculus, teal vectors and matrices.
Nested parentheses change color at every level.

**Symbolic mode** (always in radians). `SOLVE` works out whatever is on the
display, and **STEPS** shows each rule with its general formula:
- **equations**: polynomials (complex roots included), fractions, roots,
  exponentials, logarithms, trigonometric equations with all their solutions, a
  complex unknown, inequalities. Solutions are put back into the equation and the
  false ones dropped. With no formula, real solutions are searched for numerically;
- **systems** of up to 6 equations;
- **derivatives**, also partial and at a point;
- **integrals**: known forms, substitution, by parts, partial fractions, powers of
  sines and cosines, and more. Every antiderivative is differentiated back and
  checked before it is shown. Definite integrals accept ∞ and refuse divergent ones;
- **limits**, sums Σ and products Π (closed forms, endless ones with their
  convergence test), **Taylor series**, poles, zeros and residues;
- **differential equations** by their known methods, with or without starting values,
  and by numbers when there is no formula;
- **Laplace and Fourier transforms** both ways, with the step and the impulse, and the
  **Fourier series** of a periodic signal;
- **complex numbers**: e^(jx) and cos x + j sin x are the same thing. Results in
  exponential and polar form. j by default, i by holding `≈`;
- **vectors and matrices** up to 6×6: cross and dot product, determinant, transpose,
  inverse, eigenvalues and eigenvectors; **∇** gradient, divergence, curl and
  laplacian in Cartesian, cylindrical and spherical coordinates.

**Graphs.** Curves with their zeros, maxima, asymptotes and intersections, regions,
the area of an integral, 3D surfaces to turn with a finger, pole-zero maps. Letters
get a ruler to change their value. **Bode and Nyquist** diagrams of a transfer
function, with gain and phase margins and the stability of the closed loop.

**Programmer mode.** Integers of 8 to 64 bits, signed or not, in HEX, DEC, OCT and BIN
at once; bitwise operations, shifts and rotations with the precedence of C; overflow
is shown, not hidden; every bit is a key to flip. The bits of a half, single or double,
with what is really stored. Code points, UTF-8 and UTF-16 of any character.

**Tools.**
- **Formulas**: trigonometry, derivatives, integrals, series, limits, algebra,
  complex numbers, hyperbolic functions, vectors.
- **Units**: type a number and read it in every unit of its kind at once, with
  exact factors.
- **Constants**: CODATA 2022 values, one tap to use them.

**Help** is in the app, with examples to open and try. Conventions that change from
book to book (radians or degrees, j or i, which angle is θ in spherical coordinates,
where the 1/2π of Fourier goes, 1÷2π read as 1÷(2π)) are stated on screen where they
matter.

## Tested against known answers

The engine is checked against about 3,000 answers it didn't compute itself: textbook
results and independent programs. The scripts in `app/tools` work them out with SymPy,
mpmath, SciPy, NumPy, Pint and a C compiler, and write them to `app/src/test/resources`.
The unit tests compare the app with them, put solutions back into their equations, and
compute both sides of the formulas in the tables. The constants are checked against the
NIST table. It can still be wrong: if you find a mistake, please open an issue.

## Build from source

Requirements: JDK 17 or newer and the Android SDK (set `ANDROID_HOME`, or
`sdk.dir` in `local.properties`).

```bash
./gradlew :app:assembleDebug         # debug build
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest     # engine, editor, formula and known-answer tests
```

`./gradlew :app:assembleRelease` makes a minified release build, signed with the
debug key so it can be sideloaded without a keystore.

## Project layout

```
app/           the Solve app: Kotlin, Jetpack Compose, its own exact math engine
app/tools/     the scripts that write the known answers (Python)
core/design/   the claudio design system: theme, fonts, glyphs, components
```

`core/design` is shared by every claudio app; this repository carries its own
copy so it builds on its own.

## License

Solve is released under the [MIT License](LICENSE).

It bundles two fonts under the SIL Open Font License 1.1:
[Space Mono](https://fonts.google.com/specimen/Space+Mono) and
[Doto](https://fonts.google.com/specimen/Doto). Their license files are in
[`core/design/licenses`](core/design/licenses).

Teenage Engineering is named only as a design inspiration. claudio is not
affiliated with or endorsed by Teenage Engineering.
