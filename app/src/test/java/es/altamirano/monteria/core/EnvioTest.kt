package es.altamirano.monteria.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvioTest {
    private val base = Envio.Punto(39.2, -4.1, 5f, 1000)
    private fun norte(m: Double, t: Long, error: Float? = 5f) = Envio.Punto(39.2 + m / 111_195.0, -4.1, error, t)

    @Test fun laPrimeraSiempre() = assertTrue(Envio.toca(null, base, 1000))

    @Test fun quietoSoloElLatido() {
        assertFalse(Envio.toca(base, norte(3.0, 1060), 1060))     // el GPS baila 3 m: nada
        assertFalse(Envio.toca(base, norte(3.0, 1119), 1119))
        assertTrue(Envio.toca(base, norte(3.0, 1120), 1120))      // a los 2 min, el latido
    }

    @Test fun andando() {
        assertFalse(Envio.toca(base, norte(40.0, 1005), 1005))    // demasiado pronto
        assertTrue(Envio.toca(base, norte(40.0, 1012), 1012))     // 40 m en 12 s
        assertFalse(Envio.toca(base, norte(22.0, 1012), 1012))    // 22 m: no supera 20 m + el error
        assertTrue(Envio.toca(base, norte(26.0, 1012), 1012))
    }

    @Test fun unPuntoMaloNoEsMoverse() {
        assertFalse(Envio.toca(base, norte(80.0, 1030, error = 60f), 1030))
        assertTrue(Envio.toca(base, norte(80.0, 1130, error = 60f), 1130))  // pero vale para el latido
    }

    @Test fun laColaSeAclara() {
        var cola = emptyList<Envio.Punto>()
        for (t in 0L until 600L step 10) cola = Envio.encolar(cola, norte(t.toDouble(), 1000 + t))
        // Diez minutos con un punto cada 10 s: se queda uno cada 30 s.
        assertEquals(20, cola.size)
        var larga = emptyList<Envio.Punto>()
        for (i in 0 until 2000) larga = Envio.encolar(larga, norte(0.0, 1000L + i * 30))
        assertEquals(Envio.MAX, larga.size)
        assertEquals(1000L + 1999 * 30, larga.last().t)
    }
}
