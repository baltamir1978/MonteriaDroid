package es.altamirano.monteria.data

import android.content.Context
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.Realtime
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.seconds

/**
 * Supabase: el proyecto de Montería (URL y llave publicable: públicas por diseño, lo que protege los
 * datos son las reglas de la base de datos). Cada móvil entra de forma anónima, sin correo; la sesión
 * se guarda en el móvil y se renueva sola.
 *
 * Todas las llamadas pasan por OkHttp (HTTP/2 y una conexión que se reutiliza: con 2G importa) y las
 * funciones de la base de datos (`rpc`), que devuelven lo justo.
 */
object Nube {
    const val URL = "https://dsspbupsjjnubznmonrn.supabase.co"
    const val LLAVE = "sb_publishable_W1i4fTKQCtBUtM-epE9N4g_tMnXPNd4"

    lateinit var cliente: SupabaseClient
        private set

    fun init(context: Context) {
        cliente = createSupabaseClient(URL, LLAVE) {
            httpEngine = OkHttp.create()
            install(Auth)
            install(Postgrest)
            install(Realtime) {
                // Latido del WebSocket cada 30 s (lo de serie, 15 s, gasta el doble en 2G).
                heartbeatInterval = 30.seconds
                reconnectDelay = 5.seconds
            }
        }
    }

    /** Asegura una sesión (anónima la primera vez). */
    suspend fun sesion() {
        val auth = cliente.auth
        auth.sessionStatus.first { it !is SessionStatus.Initializing }
        if (auth.currentSessionOrNull() == null) auth.signInAnonymously()
    }

    suspend fun rpc(funcion: String, parametros: JsonObject = JsonObject(emptyMap())): String {
        sesion()
        return cliente.postgrest.rpc(funcion, parametros).data
    }

    private fun objeto(s: String) = kotlinx.serialization.json.Json.parseToJsonElement(s).jsonObject

    /** Crea una montería y devuelve su id. */
    suspend fun crear(nombre: String, miNombre: String, fecha: String): String =
        objeto(rpc("crear_monteria", buildJsonObject {
            put("nombre", nombre); put("mi_nombre", miNombre); put("fecha", fecha)
        })).getValue("id").let { (it as JsonPrimitive).content }

    /** Entra en una montería con su código y devuelve su id. */
    suspend fun unirse(codigo: String, miNombre: String): String =
        objeto(rpc("unirse", buildJsonObject { put("codigo", codigo); put("mi_nombre", miNombre) }))
            .getValue("id").let { (it as JsonPrimitive).content }

    /** Mis monterías (las reglas sólo dejan ver aquellas en las que estoy). */
    suspend fun misMonterias(): List<JsonObject> {
        sesion()
        return cliente.postgrest.from("monterias")
            .select(Columns.list("id", "codigo", "nombre", "fecha", "estado")) {
                order("fecha", Order.DESCENDING)
            }.decodeList<JsonObject>()
    }

    /** Todo lo de una montería, o lo cambiado desde el último mensaje y la hora dados. */
    suspend fun estado(monteria: String, desdeMensaje: Long = 0, desde: String? = null): JsonObject =
        objeto(rpc("estado", buildJsonObject {
            put("monteria", monteria); put("desde_mensaje", desdeMensaje)
            if (desde != null) put("desde", desde)
        }))

    suspend fun cambiarEstado(monteria: String, estado: String) {
        rpc("cambiar_estado", buildJsonObject { put("monteria", monteria); put("estado", estado) })
    }

    suspend fun enviarPosicion(monteria: String, lat: Double, lon: Double, error: Float?, t: String) {
        rpc("enviar_posicion", buildJsonObject {
            put("monteria", monteria); put("lat", lat); put("lon", lon)
            if (error != null) put("precision_m", error); put("t", t)
        })
    }

    suspend fun quitarParticipante(participante: String) {
        rpc("quitar_participante", buildJsonObject { put("participante", participante) })
    }

    /** El mensaje de un error de la base de datos, para enseñarlo («código no válido»…). */
    fun explicar(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            "código no válido" in m -> "Ese código no es de ninguna montería abierta"
            "sólo el organizador" in m -> "Sólo puede hacerlo el organizador"
            "sin armada o sin postor" in m -> Regex("""(\d+) puestos sin armada o sin postor""").find(m)
                ?.let { "Hay ${it.groupValues[1]} puestos sin armada o sin postor" } ?: "Hay puestos sin armada o sin postor"
            "tiene que quedar un organizador" in m -> "Tiene que quedar un organizador"
            "Unable to resolve host" in m || "UnknownHost" in m || "timeout" in m.lowercase() ->
                "Sin conexión con el servidor"
            else -> m.lineSequence().firstOrNull()?.take(160) ?: "Error"
        }
    }
}
