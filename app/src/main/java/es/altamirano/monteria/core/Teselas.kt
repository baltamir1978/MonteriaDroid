package es.altamirano.monteria.core

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlin.math.cos

/** Cuentas de teselas Web Mercator (las del IGN): cuántas hay que bajar para una zona. */
object Teselas {
    fun x(lon: Double, z: Int) = floor((lon + 180) / 360 * (1 shl z)).toInt()
    fun y(lat: Double, z: Int): Int {
        val r = lat * PI / 180
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)).toInt()
    }

    /** Teselas de una caja (sur, oeste, norte, este) entre dos zooms (de 256 px). */
    fun cuantas(caja: DoubleArray, zMin: Int, zMax: Int): Long = (zMin..zMax).sumOf { z ->
        val nx = x(caja[3], z) - x(caja[1], z) + 1
        val ny = y(caja[0], z) - y(caja[2], z) + 1
        nx.toLong() * ny
    }
}
