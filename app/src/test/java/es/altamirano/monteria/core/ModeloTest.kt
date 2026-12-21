package es.altamirano.monteria.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeloTest {
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    // Una respuesta de `estado()` como la de la base de datos (nulos quitados), vista por caz1 (n 4),
    // que está en el puesto 1 de la armada 1, la que llevan los postores 2 y 3.
    private val estado = EstadoMonteria.desdeJson(json("""
        {"k": {"id": "m1", "codigo": "ABC234", "nombre": "La Solana", "fecha": "2026-12-20",
               "e": "preparada", "sm": "boton", "sa": false, "yo": "p4"},
         "p": [{"id": "p1", "n": 1, "nombre": "Org", "rol": "organizador"},
               {"id": "p2", "n": 2, "nombre": "Pos", "rol": "postor"},
               {"id": "p3", "n": 3, "nombre": "Pos2", "rol": "postor"},
               {"id": "p4", "n": 4, "nombre": "Caz1", "rol": "cazador", "puesto": "k1", "fijo": 1},
               {"id": "p5", "n": 5, "nombre": "Caz2", "rol": "cazador", "puesto": "k2"},
               {"id": "p6", "n": 6, "nombre": "Per", "rol": "perrero"}],
         "r": [{"id": "a1", "n": 1, "nombre": "Armada del Collado", "color": "#E65100", "postores": [2, 3], "orden": 0},
               {"id": "a2", "n": 2, "nombre": "Armada B", "color": "#1565C0", "postores": [3], "orden": 1}],
         "v": [["cazador", "cazador"], ["organizador", "cazador"], ["perrero", "cazador"]],
         "m": [{"id": "k1", "tipo": "puesto", "num": 1, "ar": 1, "g": {"type": "Point", "coordinates": [-4.1, 39.2]}},
               {"id": "k2", "tipo": "puesto", "num": 2, "ar": 2, "pl": 2, "g": {"type": "Point", "coordinates": [-4.2, 39.3]}}],
         "s": [{"id": 7, "n": 1, "av": "sorteo", "txt": "Sorteo: 2 puestos repartidos", "t": 1765800000}],
         "ra": {"5": [[39.3, -4.2, 1765800000], [39.31, -4.21, 1765800060]]}}
    """))

    @Test fun leeElEstado() {
        assertEquals("ABC234", estado.monteria.codigo)
        assertEquals(Estado.PREPARADA, estado.monteria.estado)
        assertEquals("Caz1", estado.yo?.nombre)
        assertEquals(Roles.CAZADOR, estado.miRol)
        assertTrue(estado.participantes.getValue(4).fijo)
        assertEquals(2, estado.marcas.getValue("k2").plazas)
        assertEquals(39.2 to -4.1, estado.marcas.getValue("k1").punto)
        assertEquals(listOf(2, 3), estado.armadas.getValue(1).postores)
        assertEquals(7L, estado.ultimoMensaje)
        // La última posición sale del rastro.
        assertEquals(1765800060L, estado.posiciones.getValue(5).t)
    }

    @Test fun canalesQueMeTocan() {
        // Cazador: la montería, el directo de los cazadores y su armada (la del puesto), nada más.
        assertEquals(listOf("c:ABC234", "p:ABC234:cazador", "a:ABC234:1"), estado.canales())
    }

    @Test fun veoAMisPostoresYALosDeMiRol() {
        val p = estado.participantes
        assertTrue(estado.veo(p.getValue(4)))     // yo
        assertTrue(estado.veo(p.getValue(5)))     // cazador
        assertTrue(estado.veo(p.getValue(2)))     // postor de mi armada
        assertTrue(estado.veo(p.getValue(3)))     // el otro postor de mi armada
        assertFalse(estado.veo(p.getValue(6)))    // perrero
        assertFalse(estado.veo(p.getValue(1)))    // organizador
    }

    @Test fun elOrganizadorEstaEnTodasLasArmadas() {
        val org = estado.copy(monteria = estado.monteria.copy(yo = "p1"))
        assertEquals(listOf(1, 2), org.misArmadas().map { it.n })
        assertEquals(listOf("c:ABC234", "p:ABC234:cazador", "a:ABC234:1", "a:ABC234:2"), org.canales())
    }

    @Test fun eventos() {
        var e = estado
        e = e.aplicar("k", json("""{"e": "en_curso", "nombre": "La Solana", "fecha": "2026-12-20", "sos": "+34600000000", "sm": "boton", "sa": false}"""))
        assertEquals(Estado.EN_CURSO, e.monteria.estado)
        assertEquals("+34600000000", e.monteria.sos)
        // La entrada: abierta mientras no digan otra cosa (los eventos antiguos no la traen).
        assertEquals(true, e.monteria.entradaAbierta)
        e = e.aplicar("k", json("""{"e": "en_curso", "sos": "+34600000000", "sm": "boton", "sa": false, "ea": false}"""))
        assertEquals(false, e.monteria.entradaAbierta)
        assertEquals("La Solana", e.monteria.nombre)

        // Me cambian de puesto (sin `puesto` = sin puesto) y de rol.
        e = e.aplicar("p", json("""{"id": "p4", "n": 4, "nombre": "Caz1", "rol": "perrero"}"""))
        assertNull(e.yo?.puesto)
        assertEquals(listOf("c:ABC234", "p:ABC234:cazador"), e.canales())

        e = e.aplicar("r", json("""{"id": "a2", "x": 1}"""))
        assertEquals(setOf(1), e.armadas.keys)
        e = e.aplicar("m", json("""{"id": "k3", "tipo": "reunion", "g": {"type": "Point", "coordinates": [-4, 39]}}"""))
        assertEquals(3, e.marcas.size)
        e = e.aplicar("m", json("""{"id": "k3", "x": 1}"""))
        assertEquals(2, e.marcas.size)
        e = e.aplicar("v", json("""{"v": [["perrero", "cazador"], ["perrero", "perrero"]]}"""))
        assertEquals(listOf("cazador", "perrero"), e.rolesVisibles())

        // Mensajes: sin repetir y en orden.
        e = e.aplicar("s", json("""{"id": 9, "n": 2, "ar": 1, "av": "tirar", "t": 1765800300}"""))
        e = e.aplicar("s", json("""{"id": 8, "n": 4, "txt": "Colocado", "t": 1765800200}"""))
        e = e.aplicar("s", json("""{"id": 9, "n": 2, "ar": 1, "av": "tirar", "t": 1765800300}"""))
        assertEquals(listOf(7L, 8L, 9L), e.mensajes.map { it.id })
        assertEquals(1, e.mensajes.last().armada)

        // Un evento que no se conoce no rompe nada.
        assertEquals(e, e.aplicar("zz", json("{}")))
    }

    @Test fun posicionesYRastro() {
        var e = estado
        e = e.aplicar("pos", json("""{"n": 5, "a": 39.32, "o": -4.22, "e": 6, "t": 1765800090}"""))
        assertEquals(39.32, e.posiciones.getValue(5).lat, 0.0)
        assertEquals(2, e.rastro.getValue(5).size)                 // 30 s después: no va al rastro
        e = e.aplicar("pos", json("""{"n": 5, "a": 39.33, "o": -4.23, "t": 1765800120}"""))
        assertEquals(3, e.rastro.getValue(5).size)                 // un minuto después del último: sí
        // Una que llega tarde (más vieja) no pisa la última.
        e = e.aplicar("pos", json("""{"n": 5, "a": 1.0, "o": 1.0, "t": 1765800000}"""))
        assertEquals(39.33, e.posiciones.getValue(5).lat, 0.0)
    }

    @Test fun fusionarAlReconectar() {
        val conDirecto = estado.aplicar("pos", json("""{"n": 5, "a": 39.4, "o": -4.3, "t": 1765800500}"""))
        val nuevo = EstadoMonteria.desdeJson(json("""
            {"k": {"id": "m1", "codigo": "ABC234", "nombre": "La Solana", "fecha": "2026-12-20", "e": "en_curso", "yo": "p4"},
             "p": [{"id": "p4", "n": 4, "nombre": "Caz1", "rol": "cazador"}],
             "s": [{"id": 10, "n": 1, "av": "fin", "t": 1765800400}],
             "ra": {"5": [[39.35, -4.25, 1765800180]]}}
        """))
        val f = conDirecto.fusionar(nuevo)
        assertEquals(Estado.EN_CURSO, f.monteria.estado)
        assertEquals(listOf(7L, 10L), f.mensajes.map { it.id })    // los que tenía y los nuevos
        assertEquals(1765800500L, f.posiciones.getValue(5).t)        // el directo, más nuevo, se queda
        assertEquals(1, f.participantes.size)                        // lo entero se sustituye
    }
}
