package dev.claudio.solve

import dev.claudio.solve.math.Rat
import dev.claudio.solve.tools.Constants
import dev.claudio.solve.tools.Notation
import dev.claudio.solve.tools.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ToolsTest {
    private fun unit(s: String) = Units.quantities.flatMap { q -> q.units.map { q to it } }.first { it.second.symbol == s }
    private fun convert(x: String, from: String, to: String, n: Notation = Notation.AUTO): String {
        val (q, a) = unit(from)
        return Units.write(Units.convert(Units.read(x)!!, a, q.units.first { it.symbol == to }), n).let { (t, exact) -> (if (exact) "" else "≈") + t }
    }

    @Test fun knownConversions() {
        listOf(
            listOf("1", "in", "cm", "2.54"), listOf("10", "cm", "in", "≈3.937007874"), listOf("3", "cm", "m", "3×10^{−2}"), listOf("1", "mi", "km", "1.609344"),
            listOf("100", "°C", "°F", "212"), listOf("−40", "°C", "°F", "−40"), listOf("98.6", "°F", "°C", "37"), listOf("0", "K", "°C", "−273.15"),
            listOf("1", "lb", "kg", "0.45359237"), listOf("1", "atm", "Torr", "760"), listOf("1", "atm", "psi", "≈14.69594878"), listOf("1", "bar", "kPa", "100"),
            listOf("36", "km/h", "m/s", "10"), listOf("1", "hp", "W", "≈745.6998716"), listOf("1", "kWh", "MJ", "3.6"), listOf("180", "°", "rad", "≈3.141592654"),
            listOf("1", "turn", "°", "360"), listOf("60", "rpm", "Hz", "1"), listOf("1", "GiB", "MB", "≈1073.741824".drop(1)), listOf("8", "bit", "B", "1"),
            listOf("1", "g/cm³", "kg/m³", "1000"), listOf("1", "T", "G", "10000"), listOf("1", "gal", "L", "3.785411784"), listOf("1", "ha", "m²", "10000"),
            listOf("1.5E3", "m", "km", "1.5"), listOf("1", "pc", "ly", "≈3.261563777"), listOf("5", "N·m", "lbf·ft", "≈3.687810746"),
        ).forEach { (x, a, b, want) -> assertEquals("$x $a → $b", want, convert(x, a, b)) }
    }

    @Test fun notations() {
        assertEquals("1.5×10^{4}", convert("15000", "m", "m", Notation.SCI))
        assertEquals("15×10^{3}", convert("15000", "m", "m", Notation.ENG))
        assertEquals("15000", convert("15000", "m", "m"))
        assertEquals("20×10^{−3}", convert("2", "cm", "m", Notation.ENG))
        assertEquals("3E−2", Units.typed(Units.read("0.03")!!))
        assertEquals("0", convert("0", "m", "km", Notation.SCI))
    }

    /** Factors worked out by another program (Pint), see tools/known_answers.py. */
    @Test fun unitsAgreeWithPint() {
        val lines = javaClass.getResource("/units.tsv")!!.readText().lines().filter { it.isNotBlank() }
        assertEquals(Units.quantities.sumOf { it.units.size }, lines.size)
        lines.forEach { l ->
            val (q, s, want) = l.split("\t")
            val units = Units.quantities.first { it.name == q }.units
            val base = units.first { it.factor == Rat.ONE && it.offset.isZero }
            val got = Units.convert(Rat.of(7), units.first { it.symbol == s }, base).toDouble()
            assertEquals("7 $s", want.toDouble(), got, Math.abs(want.toDouble()) * 1e-9)
        }
    }

    @Test fun constantsAgreeWithNist() {
        val table = javaClass.getResource("/codata2022.txt")!!.readText().lines().filter { it.length > 85 }.associate { l ->
            l.take(60).trim() to l.substring(60, 85).replace(" ", "").replace("...", "")
        }
        val names = mapOf(
            "c" to "speed of light in vacuum", "G" to "Newtonian constant of gravitation", "h" to "Planck constant", "ħ" to "reduced Planck constant", "g" to "standard acceleration of gravity",
            "q_{e}" to "elementary charge", "ε_{0}" to "vacuum electric permittivity", "μ_{0}" to "vacuum mag. permeability", "Z_{0}" to "characteristic impedance of vacuum",
            "Φ_{0}" to "mag. flux quantum", "μ_{B}" to "Bohr magneton", "k_{B}" to "Boltzmann constant", "N_{A}" to "Avogadro constant", "R" to "molar gas constant", "F" to "Faraday constant",
            "σ" to "Stefan-Boltzmann constant", "b" to "Wien wavelength displacement law constant", "V_{m}" to "molar volume of ideal gas (273.15 K, 101.325 kPa)", "p_{0}" to "standard atmosphere",
            "m_{e}" to "electron mass", "m_{p}" to "proton mass", "m_{n}" to "neutron mass", "m_{u}" to "atomic mass constant", "a_{0}" to "Bohr radius", "R_{∞}" to "Rydberg constant", "α" to "fine-structure constant",
        )
        val all = Constants.groups.flatMap { it.second }
        assertEquals(names.size, all.size)
        all.forEach { c ->
            val want = BigDecimal(table[names.getValue(c.symbol)] ?: error("not in the NIST table: ${c.name}"))
            val got = BigDecimal(c.value)
            // Never fewer digits than NIST; endless ones may have more.
            assertTrue("${c.name}: $got vs $want", (got - want).abs() < want.ulp() && got.precision() >= want.precision())
        }
    }
}
