package es.altamirano.monteria.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeselasTest {
    @Test fun indices() {
        // Madrid a z10: la tesela 501, 386 (la fórmula de siempre de OpenStreetMap).
        assertEquals(501, Teselas.x(-3.70, 10))
        assertEquals(386, Teselas.y(40.42, 10))
    }

    @Test fun unaManchaDeCincoKilometros() {
        val caja = Geo.caja(listOf(39.2 to -4.1), 2500.0)!!
        val n = Teselas.cuantas(caja, 10, 16)
        // 5 × 5 km de z10 a z16: 176 teselas (calculado aparte); unos 4,5 MB del topográfico.
        assertTrue("$n", n in 150..200)
    }
}
