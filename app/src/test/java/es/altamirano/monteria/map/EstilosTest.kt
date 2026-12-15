package es.altamirano.monteria.map

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Los estilos publicados en el repositorio (`estilos/`, los que usa el descargador de MapLibre)
 * tienen que ser los mismos que pinta la app: si no, las teselas bajadas no sirven sin cobertura.
 */
class EstilosTest {
    @Test fun losPublicadosSonLosDeLaApp() {
        val dir = listOf(File("../estilos"), File("estilos")).first { it.isDirectory }
        Capa.entries.forEach { c ->
            assertEquals("estilos/${c.clave}.json",
                Json.parseToJsonElement(Estilos.json(c)), Json.parseToJsonElement(File(dir, "${c.clave}.json").readText()))
        }
    }
}
