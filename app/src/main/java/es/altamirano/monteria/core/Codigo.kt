package es.altamirano.monteria.core

/**
 * El código de una montería: 6 caracteres sin los que se confunden (ni 0/O ni 1/I). El QR lleva
 * `MONTERIA:<código>`; al leerlo se acepta también el código suelto, escrito a mano con espacios,
 * guiones o en minúsculas.
 */
object Codigo {
    private val QR = Regex("""MONTERIA:([A-HJ-NP-Z2-9]{6})""", RegexOption.IGNORE_CASE)
    private val SUELTO = Regex("""[A-HJ-NP-Z2-9]{6}""")

    fun texto(codigo: String) = "MONTERIA:$codigo"

    /** El código de un QR leído o de lo escrito; null si no lo parece. */
    fun de(leido: String?): String? {
        val s = leido?.trim() ?: return null
        QR.matchEntire(s)?.let { return it.groupValues[1].uppercase() }
        val limpio = s.uppercase().filter { it.isLetterOrDigit() }
        return limpio.takeIf { SUELTO.matches(it) }
    }
}
