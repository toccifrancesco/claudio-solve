package dev.claudio.solve.math

/**
 * The letters one can type. They stand for real numbers unless declared complex, which holds for
 * everything built inside [complex] (one question at a time, on its own thread).
 */
object Letters {
    /**
     * In the order unknowns are looked for: x before the letters that usually hold data.
     * Missing on purpose: e and i are numbers, j is another name for i, l and o look like 1 and 0,
     * E is the key for powers of ten and O looks like 0.
     */
    val latin = "x y z t u v w r s p q m n k h g f d a b c".split(" ")
    val greek = "θ φ λ ω α β γ δ ε ζ η κ μ ν ξ ρ σ τ χ ψ".split(" ")
    val capitals = "X Y Z A B C D F G H I J K L M N P Q R S T U V W".split(" ")
    val greekCapitals = "Γ Δ Φ Ω".split(" ")
    val all = latin + greek + capitals + greekCapitals

    private val declared = ThreadLocal<Set<String>>()
    fun isComplex(name: String) = declared.get()?.contains(name) == true

    fun <T> complex(names: Set<String>, f: () -> T): T {
        val before = declared.get()
        declared.set(names)
        try { return f() } finally { if (before == null) declared.remove() else declared.set(before) }
    }

    /** The same, on top of what is already declared: for a letter made up along the way. */
    fun <T> alsoComplex(name: String, on: Boolean, f: () -> T): T =
        if (on) complex(declared.get().orEmpty() + name, f) else f()

    /** A letter nobody is using, the preferred ones first. */
    fun fresh(taken: Collection<String>, vararg preferred: String): String =
        (preferred.asSequence() + all.asSequence()).first { it !in taken }
}
