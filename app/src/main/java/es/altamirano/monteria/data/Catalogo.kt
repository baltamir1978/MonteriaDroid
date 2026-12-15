package es.altamirano.monteria.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Un tipo de aviso del catálogo (`tipos_aviso`): ampliable desde la base de datos sin tocar la app. */
data class TipoAviso(
    val id: String, val texto: String, val icono: String, val urgente: Boolean,
    val siempreTodos: Boolean, val deArmada: Boolean, val interno: Boolean,
)

/**
 * El catálogo de avisos: se pide al abrir la app y se guarda en el móvil (para tenerlo sin datos);
 * hasta la primera vez, el de serie.
 */
object Catalogo {
    private val SERIE = listOf(
        TipoAviso("abatida", "Pieza abatida", "check_circle", false, false, false, false),
        TipoAviso("herida", "Pieza herida", "healing", false, false, false, false),
        TipoAviso("perro_suelto", "Perro suelto", "pets", false, false, false, false),
        TipoAviso("ayuda", "Necesito ayuda", "sos", true, true, false, false),
        TipoAviso("fin", "Fin de montería", "flag", true, true, false, false),
        TipoAviso("colocada", "Armada colocada", "where_to_vote", false, false, true, false),
        TipoAviso("silencio", "Silencio", "volume_off", false, false, true, false),
        TipoAviso("tirar", "Se puede tirar", "gps_fixed", true, false, true, false),
        TipoAviso("descargar", "Descargad las armas", "block", true, false, true, false),
        TipoAviso("puesto", "Cambio de puesto", "swap_horiz", false, false, false, true),
        TipoAviso("sorteo", "Sorteo de puestos", "casino", false, false, false, true),
    )

    private lateinit var app: Context
    @Volatile var avisos: List<TipoAviso> = SERIE
        private set

    fun init(context: Context) {
        app = context.applicationContext
        app.getSharedPreferences("monteria", Context.MODE_PRIVATE).getString("tipos_aviso", null)
            ?.let { runCatching { leer(Json.parseToJsonElement(it).jsonArray.map { e -> e.jsonObject }) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }?.let { avisos = it }
    }

    suspend fun actualizar() {
        val lista = runCatching { Nube.tiposAviso() }.getOrNull() ?: return
        val leidos = leer(lista).takeIf { it.isNotEmpty() } ?: return
        avisos = leidos
        app.getSharedPreferences("monteria", Context.MODE_PRIVATE).edit { putString("tipos_aviso", JsonArray(lista).toString()) }
    }

    fun de(id: String?) = avisos.firstOrNull { it.id == id }

    private fun leer(l: List<JsonObject>) = l.mapNotNull { o ->
        fun t(k: String) = o[k]?.jsonPrimitive?.content
        fun b(k: String) = o[k]?.jsonPrimitive?.booleanOrNull == true
        TipoAviso(t("id") ?: return@mapNotNull null, t("texto") ?: return@mapNotNull null, t("icono") ?: "campaign",
            b("urgente"), b("siempre_todos"), b("de_armada"), b("interno"))
    }

}
