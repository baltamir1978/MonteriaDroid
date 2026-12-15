package es.altamirano.monteria.map

import es.altamirano.monteria.core.EstadoMonteria
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory as P
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Lo de la montería encima del mapa, como capas GeoJSON (se vuelven a poner tras cambiar de mapa):
 * lindes, rastros, puestos (con su número y el color de su armada), el punto de reunión y la gente
 * que me toca ver (color por rol o armada, su nombre y, si la posición es vieja, desvaída).
 */
class Capas {
    private var estilo: Style? = null
    private var ultimo: EstadoMonteria? = null
    private var ahora: Long = 0

    fun instalar(st: Style) {
        estilo = st
        listOf(LINDES, RASTROS, PUESTOS, GENTE, BORRADOR).forEach { if (st.getSource(it) == null) st.addSource(GeoJsonSource(it)) }
        val blanco = android.graphics.Color.WHITE
        val color = Expression.toColor(Expression.get("color"))
        st.addLayer(LineLayer("$LINDES-l", LINDES).withProperties(
            P.lineColor(Colores.argb(Colores.LINDE)), P.lineWidth(3f), P.lineDasharray(arrayOf(3f, 1.5f)),
            P.lineCap(Property.LINE_CAP_ROUND)))
        st.addLayer(LineLayer("$RASTROS-l", RASTROS).withProperties(
            P.lineColor(color), P.lineWidth(2.5f), P.lineOpacity(0.55f),
            P.lineCap(Property.LINE_CAP_ROUND), P.lineJoin(Property.LINE_JOIN_ROUND)))
        st.addLayer(CircleLayer("$PUESTOS-c", PUESTOS).withProperties(
            P.circleColor(blanco), P.circleRadius(11f), P.circleStrokeColor(color), P.circleStrokeWidth(3f)))
        st.addLayer(SymbolLayer("$PUESTOS-t", PUESTOS).withProperties(
            P.textField(Expression.get("rotulo")), P.textFont(arrayOf(Capa.FUENTE)), P.textSize(11f),
            P.textColor(color), P.textAllowOverlap(true), P.textIgnorePlacement(true)))
        st.addLayer(CircleLayer(GENTE_CAPA, GENTE).withProperties(
            P.circleColor(color), P.circleRadius(Expression.get("r")),
            P.circleOpacity(Expression.get("op")), P.circleStrokeOpacity(Expression.get("op")),
            P.circleStrokeColor(blanco), P.circleStrokeWidth(Expression.get("borde"))))
        st.addLayer(SymbolLayer("$GENTE-t", GENTE).withProperties(
            P.textField(Expression.get("nombre")), P.textFont(arrayOf(Capa.FUENTE)), P.textSize(12f),
            P.textColor(color), P.textHaloColor(blanco), P.textHaloWidth(2f),
            P.textAnchor(Property.TEXT_ANCHOR_TOP), P.textOffset(arrayOf(0f, 1.0f)), P.textOptional(true)))
        // La linde que se está dibujando (puntos tocados y la línea que los une) y la marca elegida.
        st.addLayer(LineLayer("$BORRADOR-l", BORRADOR).withProperties(
            P.lineColor(Colores.argb(Colores.LINDE)), P.lineWidth(3f), P.lineOpacity(0.7f)))
        st.addLayer(CircleLayer("$BORRADOR-c", BORRADOR).withProperties(
            P.circleColor(Colores.argb(Colores.LINDE)), P.circleRadius(5f), P.circleStrokeColor(blanco), P.circleStrokeWidth(2f)))
        ultimo?.let { pintar(it, ahora) }
        pintarBorrador(borrador, elegida)
    }

    private var borrador: List<Pair<Double, Double>> = emptyList()
    private var elegida: Pair<Double, Double>? = null

    /** La linde a medio dibujar (lat, lon) y el punto de la marca elegida (para resaltarla). */
    fun pintarBorrador(puntos: List<Pair<Double, Double>>, elegida: Pair<Double, Double>?) {
        borrador = puntos
        this.elegida = elegida
        val pts = puntos.map { Point.fromLngLat(it.second, it.first) }
        val f = pts.map { Feature.fromGeometry(it) }.toMutableList()
        if (pts.size >= 2) f += Feature.fromGeometry(LineString.fromLngLats(pts))
        elegida?.let { (lat, lon) -> f += Feature.fromGeometry(Point.fromLngLat(lon, lat)) }
        fuente(BORRADOR)?.setGeoJson(FeatureCollection.fromFeatures(f))
    }

    fun soltar() { estilo = null }

    private fun fuente(id: String) = estilo?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>(id)

    /** Pinta el estado; `ahora` en segundos Unix (para desvaír las posiciones viejas). */
    fun pintar(e: EstadoMonteria, ahora: Long) {
        ultimo = e
        this.ahora = ahora
        if (estilo == null) return

        val lindes = e.marcas.values.filter { it.tipo == "linde" }.mapNotNull { m ->
            val c = m.geometria["coordinates"]?.jsonArray ?: return@mapNotNull null
            fun pt(x: kotlinx.serialization.json.JsonElement): Point? {
                val a = x.jsonArray
                val lon = a.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return null
                val lat = a.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return null
                return Point.fromLngLat(lon, lat)
            }
            when (m.geometria["type"]?.jsonPrimitive?.content) {
                "LineString" -> Feature.fromGeometry(LineString.fromLngLats(c.mapNotNull { pt(it) })).apply { addStringProperty("id", m.id) }
                // El polígono se pinta como su contorno.
                "Polygon" -> c.firstOrNull()?.jsonArray?.let { anillo ->
                    Feature.fromGeometry(LineString.fromLngLats(anillo.mapNotNull { pt(it) })).apply { addStringProperty("id", m.id) }
                }
                else -> null
            }
        }
        fuente(LINDES)?.setGeoJson(FeatureCollection.fromFeatures(lindes))

        val puestos = e.marcas.values.filter { it.tipo == "puesto" || it.tipo == "reunion" }.mapNotNull { m ->
            val (lat, lon) = m.punto ?: return@mapNotNull null
            Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
                addStringProperty("color", if (m.tipo == "reunion") Colores.REUNION else e.armadaDe(m)?.color ?: Colores.NARANJA)
                addStringProperty("rotulo", if (m.tipo == "reunion") "R" else m.numero?.toString() ?: m.nombre ?: "")
                addStringProperty("id", m.id)
            }
        }
        fuente(PUESTOS)?.setGeoJson(FeatureCollection.fromFeatures(puestos))

        val visibles = e.participantes.values.filter { e.veo(it) }
        val rastros = visibles.mapNotNull { p ->
            val r = e.rastro[p.n].orEmpty() + listOfNotNull(e.posiciones[p.n])
            val pts = r.distinctBy { it.t }.sortedBy { it.t }.map { Point.fromLngLat(it.lon, it.lat) }
            if (pts.size < 2) null else Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                addStringProperty("color", Colores.de(e, p))
            }
        }
        fuente(RASTROS)?.setGeoJson(FeatureCollection.fromFeatures(rastros))

        val yo = e.yo
        val gente = visibles.mapNotNull { p ->
            val pos = e.posiciones[p.n] ?: return@mapNotNull null
            val esYo = p.id == yo?.id
            val viejo = ahora - pos.t > VIEJO_S
            Feature.fromGeometry(Point.fromLngLat(pos.lon, pos.lat)).apply {
                addStringProperty("color", Colores.de(e, p))
                addStringProperty("nombre", if (esYo) "Tú" else p.nombre)
                addNumberProperty("r", if (esYo) 9f else 7f)
                addNumberProperty("borde", if (esYo) 3.5f else 2f)
                addNumberProperty("op", if (viejo) 0.45f else 1f)
                addStringProperty("id", p.id)
            }
        }
        fuente(GENTE)?.setGeoJson(FeatureCollection.fromFeatures(gente))
    }

    companion object {
        const val LINDES = "lindes"
        const val RASTROS = "rastros"
        const val PUESTOS = "puestos"
        const val GENTE = "gente"
        const val GENTE_CAPA = "gente-c"
        const val BORRADOR = "borrador"
        /** Capas que se pueden tocar (su `id` es el de la marca). */
        val TOCABLES = arrayOf("$PUESTOS-c", "$LINDES-l")
        /** Una posición de hace más de esto se pinta desvaída. */
        const val VIEJO_S = 180L
    }
}
