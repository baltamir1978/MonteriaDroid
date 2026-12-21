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

    // ---- La mancha: marcas y armadas (tablas que la app escribe directamente; las reglas dejan sólo a
    // organizador y postores) ----

    /** Una marca nueva: `geometria` en GeoJSON (lon, lat). Devuelve su id. */
    suspend fun crearMarca(monteria: String, tipo: String, geometria: JsonObject, numero: Int? = null,
                           armada: String? = null, nombre: String? = null): String {
        sesion()
        return cliente.postgrest.from("marcas").insert(buildJsonObject {
            put("monteria_id", monteria); put("tipo", tipo); put("geometria", geometria)
            if (numero != null) put("numero", numero)
            if (armada != null) put("armada_id", armada)
            if (nombre != null) put("nombre", nombre)
        }) { select(Columns.list("id")) }.decodeSingle<JsonObject>().getValue("id").let { (it as JsonPrimitive).content }
    }

    /** Cambia campos de una marca (`cambios` con los nombres de columna: numero, armada_id, plazas, geometria…). */
    suspend fun cambiarMarca(id: String, cambios: JsonObject) {
        sesion()
        cliente.postgrest.from("marcas").update(cambios) { filter { eq("id", id) } }
    }

    suspend fun borrarMarca(id: String) {
        sesion()
        cliente.postgrest.from("marcas").delete { filter { eq("id", id) } }
    }

    suspend fun crearArmada(monteria: String, nombre: String, color: String) {
        sesion()
        cliente.postgrest.from("armadas").insert(buildJsonObject {
            put("monteria_id", monteria); put("nombre", nombre); put("color", color)
        })
    }

    suspend fun cambiarArmada(id: String, nombre: String, color: String) {
        sesion()
        cliente.postgrest.from("armadas").update(buildJsonObject { put("nombre", nombre); put("color", color) }) {
            filter { eq("id", id) }
        }
    }

    suspend fun borrarArmada(id: String) {
        sesion()
        cliente.postgrest.from("armadas").delete { filter { eq("id", id) } }
    }

    suspend fun nombrarPostor(armada: String, participante: String, postor: Boolean) {
        rpc("nombrar_postor", buildJsonObject { put("armada", armada); put("participante", participante); put("postor", postor) })
    }

    // ---- Gente y puestos ----

    suspend fun asignarRol(participante: String, rol: String) {
        rpc("asignar_rol", buildJsonObject { put("participante", participante); put("rol", rol) })
    }

    /** Pone a alguien en un puesto (o se lo quita con `puesto` null). */
    suspend fun asignarPuesto(participante: String, puesto: String?, fijo: Boolean = false) {
        rpc("asignar_puesto", buildJsonObject {
            put("participante", participante); put("puesto", puesto); put("fijo", fijo)
        })
    }

    /** Sorteo de una vez; devuelve cuántos puestos ha repartido. */
    suspend fun sortear(monteria: String, rehacer: Boolean): Int =
        rpc("sortear", buildJsonObject { put("monteria", monteria); put("rehacer", rehacer) }).trim().toIntOrNull() ?: 0

    suspend fun prepararSorteo(monteria: String, modo: String, abierto: Boolean) {
        rpc("preparar_sorteo", buildJsonObject { put("monteria", monteria); put("modo", modo); put("abierto", abierto) })
    }

    /** Saca mi papeleta: devuelve el puesto que me ha tocado. */
    suspend fun sacarPuesto(monteria: String): String =
        rpc("sacar_puesto", buildJsonObject { put("monteria", monteria) }).trim().trim('"')

    suspend fun cambiarTelefonoSos(monteria: String, telefono: String?) {
        rpc("cambiar_telefono_sos", buildJsonObject { put("monteria", monteria); put("telefono", telefono) })
    }

    suspend fun cambiarEntrada(monteria: String, abierta: Boolean) {
        rpc("cambiar_entrada", buildJsonObject { put("monteria", monteria); put("abierta", abierta) })
    }

    // ---- Quién ve a quién ----

    suspend fun cambiarVisibilidad(monteria: String, rolQueVe: String, rolVisto: String, visible: Boolean) {
        rpc("cambiar_visibilidad", buildJsonObject {
            put("monteria", monteria); put("rol_que_ve", rolQueVe); put("rol_visto", rolVisto); put("visible", visible)
        })
    }

    suspend fun guardarVisibilidadComoMia(monteria: String) {
        rpc("guardar_visibilidad_como_mia", buildJsonObject { put("monteria", monteria) })
    }

    // ---- Chat ----

    /**
     * Un mensaje o un aviso, al general (`armada` null) o a una armada; con mi posición si la hay.
     * `uid` lo pone el móvil: si se reintenta (sin cobertura, ver [Salida]), el servidor no lo repite.
     */
    suspend fun enviarMensaje(monteria: String, yo: String, armada: String?, texto: String?, aviso: String?,
                              lat: Double? = null, lon: Double? = null, uid: String = java.util.UUID.randomUUID().toString()) {
        sesion()
        cliente.postgrest.from("mensajes").upsert(buildJsonObject {
            put("monteria_id", monteria); put("participante_id", yo); put("uid", uid)
            if (armada != null) put("armada_id", armada)
            if (texto != null) put("texto", texto)
            if (aviso != null) put("aviso", aviso)
            if (lat != null && lon != null) { put("lat", lat); put("lon", lon) }
        }) { onConflict = "uid"; ignoreDuplicates = true }
    }

    /** Lo que se quedó sin mandar, de una vez: sólo el último punto va al directo; todos, al rastro. */
    suspend fun enviarPosiciones(monteria: String, puntos: List<es.altamirano.monteria.core.Envio.Punto>) {
        rpc("enviar_posiciones", buildJsonObject {
            put("monteria", monteria)
            put("puntos", kotlinx.serialization.json.buildJsonArray {
                puntos.forEach { p ->
                    add(kotlinx.serialization.json.buildJsonArray {
                        add(JsonPrimitive(p.lat)); add(JsonPrimitive(p.lon)); add(JsonPrimitive(p.error)); add(JsonPrimitive(p.t))
                    })
                }
            })
        })
    }

    /** ¿Ha fallado por la red (y vale la pena reintentar) o ha contestado el servidor que no? */
    fun esDeRed(e: Throwable): Boolean = e !is io.github.jan.supabase.exceptions.RestException

    /** El catálogo de avisos (botones de un toque), en orden. */
    suspend fun tiposAviso(): List<JsonObject> {
        sesion()
        return cliente.postgrest.from("tipos_aviso").select { order("orden", Order.ASCENDING) }.decodeList<JsonObject>()
    }

    /** El mensaje de un error de la base de datos, para enseñarlo («código no válido»…). */
    fun explicar(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            e is EnCola -> m
            "código no válido" in m -> "Ese código no es de ninguna montería abierta, o el organizador ha cerrado la entrada"
            "sólo el organizador" in m -> "Sólo puede hacerlo el organizador"
            "sin armada o sin postor" in m -> Regex("""(\d+) puestos sin armada o sin postor""").find(m)
                ?.let { "Hay ${it.groupValues[1]} puestos sin armada o sin postor" } ?: "Hay puestos sin armada o sin postor"
            "tiene que quedar un organizador" in m -> "Tiene que quedar un organizador"
            "el sorteo es antes de empezar" in m -> "El sorteo es antes de empezar la montería"
            "el sorteo no está abierto" in m -> "El organizador aún no ha abierto el sorteo"
            "no quedan puestos libres" in m -> "No quedan puestos libres"
            "ya tienes puesto" in m -> "Ya tienes puesto"
            "no es un puesto de esta montería" in m -> "Ese puesto no es de esta montería"
            "tiene que ser postor u organizador" in m -> "Para llevar una armada tiene que ser postor u organizador"
            "row-level security" in m || "no permitido" in m || "42501" in m -> "No tienes permiso para hacer eso"
            "Unable to resolve host" in m || "UnknownHost" in m || "timeout" in m.lowercase() ->
                "Sin conexión con el servidor"
            else -> m.lineSequence().firstOrNull()?.take(160) ?: "Error"
        }
    }
}
