package es.altamirano.monteria.core

/**
 * Cuándo mandar mi posición (para gastar lo mínimo en 2G y en batería):
 * - Moviéndome (perreros, ojeadores, postores colocando): cuando me he desplazado [MOVIMIENTO_M]
 *   desde la última enviada, y no más a menudo que cada [MINIMO_S].
 * - Quieto (un cazador en su puesto): sólo un latido cada [LATIDO_S], para que los demás sepan que
 *   sigo ahí (la posición no se pinta desvaída hasta los 3 min).
 * Un punto con más error que [ERROR_MAX_M] no cuenta como movimiento (el GPS bailando bajo los
 * árboles no es andar), salvo si es lo único que hay para el latido.
 */
object Envio {
    const val MOVIMIENTO_M = 20.0
    const val MINIMO_S = 10L
    const val LATIDO_S = 120L
    const val ERROR_MAX_M = 40f

    /** Un punto: lat, lon, error en m (o null) y hora del GPS en segundos Unix. */
    data class Punto(val lat: Double, val lon: Double, val error: Float?, val t: Long)

    fun toca(ultima: Punto?, actual: Punto, ahora: Long): Boolean {
        if (ultima == null) return true
        val pasado = ahora - ultima.t
        if (pasado >= LATIDO_S) return true
        if (pasado < MINIMO_S) return false
        if ((actual.error ?: 0f) > ERROR_MAX_M) return false
        val d = Geo.distancia(ultima.lat, ultima.lon, actual.lat, actual.lon)
        // El margen: lo que me he movido tiene que superar también el error de los dos puntos.
        return d >= MOVIMIENTO_M + ((actual.error ?: 0f) + (ultima.error ?: 0f)) / 2
    }

    /**
     * La cola de lo no enviado, aclarada: un punto cada [CADA_S] como mucho (al servidor sólo le
     * hace falta uno por minuto para el rastro) y como mucho [MAX] (lo más reciente).
     */
    const val CADA_S = 30L
    const val MAX = 1500

    fun encolar(cola: List<Punto>, p: Punto): List<Punto> {
        val ultimo = cola.lastOrNull()
        val nueva = if (ultimo != null && p.t - ultimo.t < CADA_S) cola else cola + p
        return if (nueva.size > MAX) nueva.takeLast(MAX) else nueva
    }
}
