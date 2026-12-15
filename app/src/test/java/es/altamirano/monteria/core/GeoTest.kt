package es.altamirano.monteria.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeoTest {
    @Test fun distanciaYRumbo() {
        // 0,001° de latitud ≈ 111 m hacia el norte.
        assertEquals(111.2, Geo.distancia(39.2, -4.1, 39.201, -4.1), 0.5)
        assertEquals(0.0, Geo.rumbo(39.2, -4.1, 39.201, -4.1), 0.01)
        assertEquals(90.0, Geo.rumbo(39.2, -4.1, 39.2, -4.09), 0.1)
        assertEquals(180.0, Geo.rumbo(39.2, -4.1, 39.19, -4.1), 0.01)
        assertEquals(270.0, Geo.rumbo(39.2, -4.1, 39.2, -4.11), 0.1)
    }

    @Test fun textos() {
        assertEquals("NE", Geo.puntoCardinal(40.0))
        assertEquals("N", Geo.puntoCardinal(350.0))
        assertEquals("O", Geo.puntoCardinal(270.0))
        assertEquals("35 m", Geo.texto(33.0))
        assertEquals("1,2 km", Geo.texto(1234.0))
    }

    @Test fun caja() {
        assertNull(Geo.caja(emptyList(), 100.0))
        val c = Geo.caja(listOf(39.2 to -4.1, 39.21 to -4.09), 1000.0)!!
        assertEquals(39.2 - 0.00898, c[0], 0.0001)
        assertEquals(39.21 + 0.00898, c[2], 0.0001)
        assertEquals(-4.1 - 0.0116, c[1], 0.0002)
    }
}
