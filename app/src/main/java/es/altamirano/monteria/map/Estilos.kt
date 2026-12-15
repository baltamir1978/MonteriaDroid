package es.altamirano.monteria.map

import android.content.Context
import org.maplibre.android.MapLibre
import java.io.File

/**
 * Los mapas del IGN (copiados de GpsDroid, `core/MapLayers` y `map/MapStyles`): el MTN topográfico y
 * la ortofoto PNOA, por WMTS con {z}/{x}/{y}. Licencia CC-BY 4.0: la atribución tiene que verse. Cada
 * estilo es un fichero propio (`file://`), mínimo: fondo, la capa raster y las letras del Mapa Base
 * del CNIG para los rótulos de la app.
 */
enum class Capa(val clave: String, val nombre: String, val zoomMax: Int, private val servicio: String, private val capaWmts: String) {
    TOPO("topo", "Topográfico", 17, "mapa-raster", "MTN"),
    ORTO("pnoa", "Satélite", 19, "pnoa-ma", "OI.OrthoimageCoverage");

    fun plantilla() = "https://www.ign.es/wmts/$servicio?service=WMTS&request=GetTile&version=1.0.0" +
        "&layer=$capaWmts&style=default&format=image/jpeg&tilematrixset=GoogleMapsCompatible" +
        "&tilematrix={z}&tilerow={y}&tilecol={x}"

    fun siguiente() = entries[(ordinal + 1) % entries.size]

    companion object {
        const val ATRIBUCION = "© Instituto Geográfico Nacional de España"
        const val LETRAS = "https://vt-mapabase.idee.es/files/styles/fonts/pbf/{fontstack}/{range}.pbf"
        const val FUENTE = "Noto Sans Bold"
        fun de(clave: String?) = entries.firstOrNull { it.clave == clave } ?: TOPO
    }
}

object Estilos {
    private var listo = false
    private lateinit var dir: File

    fun preparar(context: Context) {
        if (listo) return
        listo = true
        val app = context.applicationContext
        MapLibre.getInstance(app)
        dir = File(app.filesDir, "estilos").apply { mkdirs() }
        // Se reescriben siempre: si cambia la plantilla en una versión nueva, que se use.
        Capa.entries.forEach { File(dir, "${it.clave}.json").writeText(json(it)) }
    }

    fun uri(capa: Capa) = "file://" + File(dir, "${capa.clave}.json").absolutePath

    /**
     * El estilo para las descargas: el descargador de MapLibre sólo pide los estilos por HTTP (con
     * `file://` se queda en «0 de 1», visto en GpsDroid). Los publicados en el repositorio
     * (`estilos/<capa>.json`) son iguales a [json] (lo vigila `EstilosTest`); las teselas se guardan
     * por su URL, así que sirven al pintar con el fichero local.
     */
    fun uriDescarga(capa: Capa) = "https://raw.githubusercontent.com/baltamir1978/MonteriaDroid/main/estilos/${capa.clave}.json"

    internal fun json(capa: Capa): String {
        val id = "ign-${capa.clave}"
        val fondo = if (capa == Capa.ORTO) "#5a6250" else "#ece9df"
        return """
        {"version": 8, "name": "${capa.nombre}", "glyphs": "${Capa.LETRAS}",
         "sources": {"$id": {"type": "raster", "tiles": ["${capa.plantilla()}"], "tileSize": 256,
                             "minzoom": 0, "maxzoom": ${capa.zoomMax}, "attribution": "${Capa.ATRIBUCION}"}},
         "layers": [{"id": "fondo", "type": "background", "paint": {"background-color": "$fondo"}},
                    {"id": "$id", "type": "raster", "source": "$id"}]}
        """.trimIndent()
    }
}
