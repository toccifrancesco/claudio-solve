package dev.claudio.solve.tools

import dev.claudio.solve.math.Rat
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/** One [symbol] is ([x] + [offset]) × [factor] of the base unit. Only temperatures have an offset. */
class Unit(val symbol: String, val name: String, val factor: Rat, val offset: Rat = Rat.ZERO)

class Quantity(val name: String, val units: List<Unit>)

/** How numbers are written: plain while they are readable, always ×10ⁿ, or with n in threes (kilo, mega...). */
enum class Notation { AUTO, SCI, ENG }

object Units {
    fun convert(x: Rat, from: Unit, to: Unit): Rat = (x + from.offset) * from.factor / to.factor - to.offset

    private const val DIGITS = 10

    /** The number in the tape's notation, "3×10^{−2}", and whether it is the exact value. */
    fun write(x: Rat, notation: Notation): Pair<String, Boolean> {
        if (x.isZero) return "0" to true
        val v = x.decimal(MathContext(DIGITS + 20)).round(MathContext(DIGITS, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val exact = Rat.of(v) == x
        val exp = v.precision() - v.scale() - 1
        val shift = when (notation) {
            Notation.AUTO -> if (exp in -1..5) 0 else exp
            Notation.SCI -> exp
            Notation.ENG -> Math.floorDiv(exp, 3) * 3
        }
        val lead = v.movePointLeft(shift).stripTrailingZeros().toPlainString()
        return (if (shift == 0) lead else "$lead×10^{$shift}").replace('-', '−') to exact
    }

    /** As it would be typed into the calculator. */
    fun typed(x: Rat): String = write(x, Notation.AUTO).first.replace(Regex("×10\\^\\{(.*)\\}"), "E$1")

    /** What was typed, "-1.5E3"; null while it isn't a number yet. */
    fun read(text: String): Rat? = text.replace('−', '-').let { t ->
        val (m, e) = t.split("E").let { it[0] to it.getOrNull(1) }
        val mantissa = m.toBigDecimalOrNull() ?: return null
        val power = if (e == null || e.isEmpty() || e == "-") 0 else e.toIntOrNull()?.takeIf { it in -99..99 } ?: return null
        Rat.of(mantissa) * Rat.of(BigInteger.TEN, BigInteger.ONE).pow(power)
    }

    private fun r(s: String): Rat = s.split("/").map { Rat.of(BigDecimal(it)) }.reduce { a, b -> a / b }
    private fun u(symbol: String, name: String, factor: String) = Unit(symbol, name, r(factor))
    private fun u(symbol: String, name: String, factor: Rat) = Unit(symbol, name, factor)
    private val PI = r("3.14159265358979323846264338327950288419716939937510")
    private val LB = r("0.45359237")
    private val G = r("9.80665")
    private val FT = r("0.3048")
    private val IN = r("0.0254")

    val quantities = listOf(
        Quantity("length", listOf(
            u("cm", "centimetre", "1E-2"), u("m", "metre", "1"), u("mm", "millimetre", "1E-3"), u("km", "kilometre", "1E3"),
            u("in", "inch", IN), u("ft", "foot", FT), u("yd", "yard", "0.9144"), u("mi", "mile", "1609.344"),
            u("µm", "micrometre", "1E-6"), u("nm", "nanometre", "1E-9"), u("pm", "picometre", "1E-12"), u("Å", "ångström", "1E-10"),
            u("mil", "thousandth of an inch", "0.0000254"), u("nmi", "nautical mile", "1852"),
            u("au", "astronomical unit", "149597870700"), u("ly", "light year", "9460730472580800"), u("pc", "parsec", r("648000") / PI * r("149597870700")),
        )),
        Quantity("mass", listOf(
            u("kg", "kilogram", "1"), u("g", "gram", "1E-3"), u("mg", "milligram", "1E-6"), u("µg", "microgram", "1E-9"), u("t", "tonne", "1E3"),
            u("lb", "pound", LB), u("oz", "ounce", LB / r("16")), u("st", "stone", LB * r("14")), u("ton", "US short ton", LB * r("2000")),
            u("slug", "slug", LB * G / FT), u("u", "atomic mass unit", "1.66053906892E-27"),
        )),
        Quantity("temperature", listOf(
            Unit("°C", "Celsius", Rat.ONE, r("273.15")), Unit("°F", "Fahrenheit", r("5/9"), r("459.67")), u("K", "kelvin", "1"), u("°R", "Rankine", "5/9"),
        )),
        Quantity("area", listOf(
            u("m²", "square metre", "1"), u("cm²", "square centimetre", "1E-4"), u("mm²", "square millimetre", "1E-6"), u("km²", "square kilometre", "1E6"),
            u("ha", "hectare", "1E4"), u("in²", "square inch", IN.pow(2)), u("ft²", "square foot", FT.pow(2)), u("yd²", "square yard", r("0.9144").pow(2)),
            u("ac", "acre", "4046.8564224"), u("mi²", "square mile", r("1609.344").pow(2)),
        )),
        Quantity("volume", listOf(
            u("L", "litre", "1E-3"), u("m³", "cubic metre", "1"), u("mL", "millilitre, cm³", "1E-6"), u("mm³", "cubic millimetre", "1E-9"),
            u("gal", "US gallon", "3.785411784E-3"), u("gal UK", "imperial gallon", "4.54609E-3"), u("fl oz", "US fluid ounce", "29.5735295625E-6"),
            u("pt", "US pint", "0.473176473E-3"), u("in³", "cubic inch", IN.pow(3)), u("ft³", "cubic foot", FT.pow(3)), u("bbl", "oil barrel", "0.158987294928"),
        )),
        Quantity("speed", listOf(
            u("m/s", "metres per second", "1"), u("km/h", "kilometres per hour", "1/3.6"), u("mph", "miles per hour", "0.44704"),
            u("kn", "knot", "1852/3600"), u("ft/s", "feet per second", FT), u("c", "speed of light", "299792458"),
        )),
        Quantity("pressure", listOf(
            u("bar", "bar", "1E5"), u("Pa", "pascal, N/m²", "1"), u("kPa", "kilopascal", "1E3"), u("MPa", "megapascal, N/mm²", "1E6"), u("mbar", "millibar, hPa", "100"),
            u("atm", "atmosphere", "101325"), u("psi", "pounds per square inch", LB * G / IN.pow(2)), u("Torr", "torr", "101325/760"),
            u("mmHg", "millimetres of mercury", "133.322387415"), u("inHg", "inches of mercury", r("133.322387415") * r("25.4")), u("at", "kgf/cm²", "98066.5"),
        )),
        Quantity("force", listOf(
            u("N", "newton", "1"), u("kN", "kilonewton", "1E3"), u("mN", "millinewton", "1E-3"), u("kgf", "kilogram-force", G), u("lbf", "pound-force", LB * G), u("dyn", "dyne", "1E-5"),
        )),
        Quantity("energy", listOf(
            u("J", "joule", "1"), u("kJ", "kilojoule", "1E3"), u("MJ", "megajoule", "1E6"), u("Wh", "watt hour", "3600"), u("kWh", "kilowatt hour", "3.6E6"),
            u("cal", "calorie", "4.184"), u("kcal", "kilocalorie", "4184"), u("eV", "electronvolt", "1.602176634E-19"),
            u("BTU", "British thermal unit", "1055.05585262"), u("ft·lbf", "foot-pound", LB * G * FT), u("erg", "erg", "1E-7"),
        )),
        Quantity("power", listOf(
            u("W", "watt", "1"), u("mW", "milliwatt", "1E-3"), u("kW", "kilowatt", "1E3"), u("MW", "megawatt", "1E6"),
            u("hp", "mechanical horsepower", LB * G * FT * r("550")), u("PS", "metric horsepower, CV", G * r("75")), u("BTU/h", "BTU per hour", "1055.05585262/3600"),
        )),
        Quantity("torque", listOf(
            u("N·m", "newton metre", "1"), u("N·cm", "newton centimetre", "1E-2"), u("kgf·m", "kilogram-force metre", G),
            u("lbf·ft", "pound-foot", LB * G * FT), u("lbf·in", "pound-inch", LB * G * IN),
        )),
        Quantity("angle", listOf(
            u("°", "degree", "1/360"), u("rad", "radian", Rat.HALF / PI), u("mrad", "milliradian", r("0.0005") / PI), u("turn", "full turn", "1"),
            u("gon", "gradian", "1/400"), u("′", "minute of arc", "1/21600"), u("″", "second of arc", "1/1296000"),
        )),
        Quantity("time", listOf(
            u("s", "second", "1"), u("ms", "millisecond", "1E-3"), u("µs", "microsecond", "1E-6"), u("ns", "nanosecond", "1E-9"),
            u("min", "minute", "60"), u("h", "hour", "3600"), u("d", "day", "86400"), u("wk", "week", "604800"), u("yr", "year of 365.25 days", "31557600"),
        )),
        Quantity("frequency", listOf(
            u("Hz", "hertz", "1"), u("kHz", "kilohertz", "1E3"), u("MHz", "megahertz", "1E6"), u("GHz", "gigahertz", "1E9"),
            u("rpm", "turns per minute", "1/60"), u("rad/s", "radians per second", Rat.HALF / PI),
        )),
        Quantity("density", listOf(
            u("kg/m³", "kilograms per cubic metre", "1"), u("g/cm³", "grams per cubic centimetre", "1E3"), u("lb/ft³", "pounds per cubic foot", LB / FT.pow(3)), u("lb/in³", "pounds per cubic inch", LB / IN.pow(3)),
        )),
        Quantity("flow", listOf(
            u("L/min", "litres per minute", "1E-3/60"), u("L/s", "litres per second", "1E-3"), u("m³/h", "cubic metres per hour", "1/3600"),
            u("m³/s", "cubic metres per second", "1"), u("gpm", "US gallons per minute", "3.785411784E-3/60"), u("cfm", "cubic feet per minute", FT.pow(3) / r("60")),
        )),
        Quantity("charge", listOf(
            u("C", "coulomb", "1"), u("mAh", "milliampere hour", "3.6"), u("Ah", "ampere hour", "3600"), u("µC", "microcoulomb", "1E-6"), u("nC", "nanocoulomb", "1E-9"),
        )),
        Quantity("magnetic field", listOf(u("T", "tesla", "1"), u("mT", "millitesla", "1E-3"), u("µT", "microtesla", "1E-6"), u("G", "gauss", "1E-4"))),
        Quantity("data", listOf(
            u("MB", "megabyte", "1E6"), u("B", "byte", "1"), u("kB", "kilobyte", "1E3"), u("GB", "gigabyte", "1E9"), u("TB", "terabyte", "1E12"),
            u("KiB", "kibibyte", "1024"), u("MiB", "mebibyte", "1048576"), u("GiB", "gibibyte", "1073741824"), u("TiB", "tebibyte", "1099511627776"),
            u("bit", "bit", "0.125"), u("kbit", "kilobit", "125"), u("Mbit", "megabit", "125E3"), u("Gbit", "gigabit", "125E6"),
        )),
    )
}
