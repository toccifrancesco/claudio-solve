<p align="center"><img src="docs/icon.png" width="96" alt="Solve icon: a graphing calculator with a green curve on its screen, on orange"></p>

# Solve

**A calculator for engineers that keeps the exact answer.** Fractions, roots, π, e
and complex numbers stay exact, with the decimals next to them. A symbolic mode
solves equations, derivatives and integrals, and shows the steps when you ask.
Formula tables, a unit converter and the physical constants come with it.

Solve is part of **claudio**, a suite of vibe-coded Android apps with a black
theme and a bold look inspired by [Teenage Engineering](https://teenage.engineering)
hardware. All claudio apps are open source and free.

**Private and offline.** Solve asks for no permissions at all, not even the
network. Everything is worked out on the phone. No accounts, no ads, no analytics.

<p align="center">
  <img src="docs/screenshots/sci.png" width="200" alt="Scientific mode: √12 + 1/3 gives 1/3 + 2√3 and its decimals">
  <img src="docs/screenshots/sym.png" width="200" alt="Symbolic mode: the integral of x sin(x)">
  <img src="docs/screenshots/steps.png" width="200" alt="The steps of that integral: by parts, then a known form">
  <img src="docs/screenshots/formulas.png" width="200" alt="The derivatives formula table">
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
  exponentials, logarithms, trigonometric equations with all their solutions.
  Solutions are put back into the equation and the false ones dropped. With no
  formula, real solutions are searched for numerically;
- **systems** of 2 or 3 equations;
- **derivatives**, also partial and at a point;
- **integrals**: known forms, substitution, by parts, partial fractions, powers of
  sines and cosines, and more. Every antiderivative is differentiated back and
  checked before it is shown. Definite integrals accept ∞ and refuse divergent ones;
- **complex numbers**: e^(jx) and cos x + j sin x are the same thing. Results in
  exponential and polar form. j by default, i by holding `≈`;
- **vectors and matrices** up to 4×4: cross and dot product, determinant,
  transpose, inverse; **∇** gradient, divergence, curl and laplacian.

**Tools.**
- **Formulas**: trigonometry, derivatives, integrals, series, limits, algebra,
  complex numbers, hyperbolic functions, vectors.
- **Units**: type a number and read it in every unit of its kind at once, with
  exact factors.
- **Constants**: CODATA 2022 values, one tap to use them.

Conventions that change from book to book (radians or degrees, j or i, which angle
is θ in spherical coordinates) are stated on screen where they matter.

## Tested against known answers

The engine is checked against answers it didn't compute itself: textbook results
and an independent program. `tools/known_answers.py` works them out with SymPy,
mpmath and Pint and writes them to `app/src/test/resources`. The unit tests
compare the app with them, and compute both sides of the formulas in the tables.
The constants are checked against the NIST table.

## Coming next

Solve is still growing. Planned, roughly in this order: more letters and complex
variables, eigenvalues, ∇ in cylindrical and spherical coordinates; limits, Taylor
series, sums and products, residues; 2D and 3D graphs and pole-zero maps;
differential equations, Laplace and Fourier transforms, Bode and Nyquist
diagrams; a programmer mode (hex, binary, bitwise operations, IEEE 754); a help
page.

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
app/tools/     the script that writes the known answers (Python, SymPy)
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
