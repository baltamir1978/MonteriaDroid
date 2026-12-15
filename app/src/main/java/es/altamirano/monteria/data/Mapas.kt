package es.altamirano.monteria.data

import android.content.Context
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Geo
import es.altamirano.monteria.core.Teselas
import es.altamirano.monteria.map.Capa
import es.altamirano.monteria.map.Estilos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/** Cómo va la descarga de la mancha. */
data class Descarga(val capa: Capa, val hechas: Long, val total: Long, val bytes: Long, val terminada: Boolean, val error: String? = null)

/**
 * El mapa de la mancha sin cobertura: en el monte, con 2G, no se pide ni una tesela. Antes de salir
 * (mejor con wifi) se baja la zona de la montería —sus marcas y la gente, con 1,5 km de margen— con
 * las regiones sin conexión de MapLibre: topográfico de z10 a z16 y, si se quiere, ortofoto de z12 a
 * z17. Una región por montería y capa; si se repite, se reanuda (lo ya bajado no se vuelve a pedir).
 */
object Mapas {
    const val MARGEN_M = 1500.0
    private val _descarga = MutableStateFlow<Descarga?>(null)
    val descarga: StateFlow<Descarga?> = _descarga.asStateFlow()

    fun zooms(capa: Capa) = if (capa == Capa.TOPO) 10..16 else 12..17

    /** La caja a bajar: (sur, oeste, norte, este), o null si aún no hay nada en el mapa. */
    fun caja(e: EstadoMonteria): DoubleArray? =
        Geo.caja(e.marcas.values.mapNotNull { it.punto } +
            e.marcas.values.filter { it.tipo == "linde" }.flatMap { m -> puntos(m.geometria) } +
            e.posiciones.values.map { it.lat to it.lon }, MARGEN_M)

    private fun puntos(g: kotlinx.serialization.json.JsonObject): List<Pair<Double, Double>> {
        val c = g["coordinates"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        fun par(e: kotlinx.serialization.json.JsonElement): Pair<Double, Double>? {
            val a = e as? kotlinx.serialization.json.JsonArray ?: return null
            val lon = (a.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
            val lat = (a.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
            return lat to lon
        }
        return c.flatMap { e -> par(e)?.let { listOf(it) } ?: (e as? kotlinx.serialization.json.JsonArray)?.mapNotNull { par(it) }.orEmpty() }
    }

    /** Teselas y MB aproximados (con lo medido en GpsDroid: ~26 KB la topográfica y ~19 la ortofoto). */
    fun estimar(caja: DoubleArray, capa: Capa): Pair<Long, Long> {
        val z = zooms(capa)
        val n = Teselas.cuantas(caja, z.first, z.last)
        return n to n * (if (capa == Capa.TOPO) 26 else 19) * 1024L
    }

    fun bajar(context: Context, monteria: String, caja: DoubleArray, capa: Capa) {
        Estilos.preparar(context)
        val om = OfflineManager.getInstance(context.applicationContext)
        om.setOfflineMapboxTileCountLimit(Long.MAX_VALUE)
        val clave = "$monteria:${capa.clave}"
        val z = zooms(capa)
        val total = estimar(caja, capa).first
        _descarga.value = Descarga(capa, 0, total, 0, false)
        om.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val vieja = offlineRegions?.firstOrNull { String(it.metadata) == clave }
                if (vieja != null) seguir(vieja, capa) else {
                    val def = OfflineTilePyramidRegionDefinition(Estilos.uriDescarga(capa),
                        LatLngBounds.from(caja[2], caja[3], caja[0], caja[1]), z.first.toDouble() - 1, z.last.toDouble() - 1,
                        context.resources.displayMetrics.density)
                    om.createOfflineRegion(def, clave.toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                        override fun onCreate(offlineRegion: OfflineRegion) = seguir(offlineRegion, capa)
                        override fun onError(error: String) { _descarga.value = _descarga.value?.copy(error = error) }
                    })
                }
            }
            override fun onError(error: String) { _descarga.value = _descarga.value?.copy(error = error) }
        })
    }

    private fun seguir(r: OfflineRegion, capa: Capa) {
        r.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val fin = status.isComplete
                _descarga.value = Descarga(capa, status.completedResourceCount, status.requiredResourceCount,
                    status.completedResourceSize, fin)
                if (fin) r.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            override fun onError(error: OfflineRegionError) {
                _descarga.value = _descarga.value?.copy(error = error.message)
            }
            override fun mapboxTileCountLimitExceeded(limit: Long) {
                _descarga.value = _descarga.value?.copy(error = "Demasiadas teselas ($limit)")
            }
        })
        r.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    fun olvidar() { _descarga.value = null }
}
