package es.altamirano.monteria.map

import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Participante
import es.altamirano.monteria.core.Roles

/**
 * Colores del mapa (decididos por Bruno el 15-dic-2026): los cazadores, con el de su armada;
 * organizador y postores, morado; perreros, azul; ojeadores, verde.
 */
object Colores {
    const val MORADO = "#6A1B9A"
    const val AZUL = "#1565C0"
    const val VERDE = "#2E7D32"
    /** Cazador sin puesto o con un puesto sin armada. */
    const val NARANJA = "#E65100"
    const val LINDE = "#B71C1C"
    const val REUNION = "#37474F"

    fun de(e: EstadoMonteria, p: Participante): String = when (p.rol) {
        Roles.ORGANIZADOR, Roles.POSTOR -> MORADO
        Roles.PERRERO -> AZUL
        Roles.OJEADOR -> VERDE
        else -> e.armadaDe(e.puestoDe(p))?.color ?: NARANJA
    }

    fun argb(hex: String): Int = runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(0xFFE65100.toInt())
}
