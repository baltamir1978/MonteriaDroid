package es.altamirano.monteria.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodigoTest {
    @Test fun leeElQrYLoEscritoAMano() {
        assertEquals("ABC234", Codigo.de("MONTERIA:ABC234"))
        assertEquals("ABC234", Codigo.de("monteria:abc234"))
        assertEquals("ABC234", Codigo.de(" abc 234 "))
        assertEquals("ABC234", Codigo.de("ABC-234"))
        assertEquals("MONTERIA:XYZ789", Codigo.texto("XYZ789"))
    }

    @Test fun rechazaLoQueNoEsUnCodigo() {
        assertNull(Codigo.de(null))
        assertNull(Codigo.de("ABC23"))          // corto
        assertNull(Codigo.de("ABC2345"))        // largo
        assertNull(Codigo.de("ABO234"))         // la O no se usa
        assertNull(Codigo.de("AB1234"))         // ni el 1
        assertNull(Codigo.de("https://ejemplo.com"))
    }
}
