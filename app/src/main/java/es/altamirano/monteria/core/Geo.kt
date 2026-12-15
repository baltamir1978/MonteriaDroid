package es.altamirano.monteria.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Distancias y rumbos sobre la Tierra (lo justo para «tu puesto está a 240 m, al noreste»). */
object Geo {
    private const val R = 6_371_000.0
    private fun rad(g: Double) = g * PI / 180

    /** Metros entre dos puntos (haversine). */
    fun distancia(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = rad(lat2 - lat1)
        val dLon = rad(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * R * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Rumbo inicial de 1 a 2, en grados desde el norte (0-360). */
    fun rumbo(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val y = sin(rad(lon2 - lon1)) * cos(rad(lat2))
        val x = cos(rad(lat1)) * sin(rad(lat2)) - sin(rad(lat1)) * cos(rad(lat2)) * cos(rad(lon2 - lon1))
        return (atan2(y, x) * 180 / PI + 360) % 360
    }

    /** «N», «NE», «E»… */
    fun puntoCardinal(grados: Double): String =
        listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")[((grados + 22.5) / 45).toInt() % 8]

    /** «35 m», «240 m», «1,2 km». */
    fun texto(metros: Double): String = when {
        metros < 1000 -> "${(metros / 5).roundToInt() * 5} m"
        else -> String.format(java.util.Locale.forLanguageTag("es-ES"), "%.1f km", metros / 1000)
    }

    /** El rectángulo que contiene unos puntos, ampliado `margen` metros por cada lado: (sur, oeste, norte, este). */
    fun caja(puntos: List<Pair<Double, Double>>, margen: Double): DoubleArray? {
        if (puntos.isEmpty()) return null
        val s = puntos.minOf { it.first }; val n = puntos.maxOf { it.first }
        val o = puntos.minOf { it.second }; val e = puntos.maxOf { it.second }
        val dLat = margen / 111_320.0
        val dLon = margen / (111_320.0 * cos(rad((s + n) / 2)))
        return doubleArrayOf(s - dLat, o - dLon, n + dLat, e + dLon)
    }
}
