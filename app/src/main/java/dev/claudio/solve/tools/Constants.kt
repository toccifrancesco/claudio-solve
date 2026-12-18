package dev.claudio.solve.tools

/** [symbol] in the tape's notation; [value] as typed, with E for the power of ten; [exact] when fixed by definition. */
class Constant(val symbol: String, val name: String, val value: String, val unit: String, val exact: Boolean = false) {
    /** For the display: 6.626×10^{−34}. */
    val shown: String = value.replace('-', '−').split("E").let { if (it.size == 1) it[0] else "${it[0]}×10^{${it[1]}}" }
}

/** CODATA 2022. Values that are exact but endless are cut at 12 digits. */
object Constants {
    val groups = listOf(
        "universal" to listOf(
            Constant("c", "speed of light", "299792458", "m/s", true),
            Constant("G", "gravitation", "6.67430E-11", "m³/(kg·s²)"),
            Constant("h", "Planck", "6.62607015E-34", "J·s", true),
            Constant("ħ", "reduced Planck", "1.05457181765E-34", "J·s"),
            Constant("g", "standard gravity", "9.80665", "m/s²", true),
        ),
        "electromagnetism" to listOf(
            Constant("q_{e}", "elementary charge", "1.602176634E-19", "C", true),
            Constant("ε_{0}", "vacuum permittivity", "8.8541878188E-12", "F/m"),
            Constant("μ_{0}", "vacuum permeability", "1.25663706127E-6", "N/A²"),
            Constant("Z_{0}", "impedance of vacuum", "376.730313412", "Ω"),
            Constant("Φ_{0}", "magnetic flux quantum", "2.06783384846E-15", "Wb"),
            Constant("μ_{B}", "Bohr magneton", "9.2740100657E-24", "J/T"),
        ),
        "heat and gases" to listOf(
            Constant("k_{B}", "Boltzmann", "1.380649E-23", "J/K", true),
            Constant("N_{A}", "Avogadro", "6.02214076E23", "1/mol", true),
            Constant("R", "gas constant", "8.31446261815", "J/(mol·K)"),
            Constant("F", "Faraday", "96485.3321233", "C/mol"),
            Constant("σ", "Stefan-Boltzmann", "5.67037441918E-8", "W/(m²·K⁴)"),
            Constant("b", "Wien displacement", "2.89777195519E-3", "m·K"),
            Constant("V_{m}", "molar volume, 0 °C 1 atm", "2.24139695451E-2", "m³/mol"),
            Constant("p_{0}", "standard atmosphere", "101325", "Pa", true),
        ),
        "atoms and particles" to listOf(
            Constant("m_{e}", "electron mass", "9.1093837139E-31", "kg"),
            Constant("m_{p}", "proton mass", "1.67262192595E-27", "kg"),
            Constant("m_{n}", "neutron mass", "1.67492750056E-27", "kg"),
            Constant("m_{u}", "atomic mass unit", "1.66053906892E-27", "kg"),
            Constant("a_{0}", "Bohr radius", "5.29177210544E-11", "m"),
            Constant("R_{∞}", "Rydberg", "10973731.568157", "1/m"),
            Constant("α", "fine structure", "7.2973525643E-3", ""),
        ),
    )
}
