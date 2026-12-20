package es.altamirano.monteria.data

import android.content.Context
import android.util.Log
import es.altamirano.monteria.core.Envio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Un mensaje que aún no ha llegado al servidor. */
@Serializable
data class Pendiente(
    val uid: String, val monteria: String, val yo: String, val armada: String? = null,
    val texto: String? = null, val aviso: String? = null, val lat: Double? = null, val lon: Double? = null,
    /** Milisegundos Unix de cuando se escribió. */
    val cuando: Long,
)

/** Resultado de mandar algo. */
enum class Envio2 { ENVIADO, EN_COLA, RECHAZADO }

/** Se lanza cuando un mensaje se ha quedado en la cola por falta de cobertura (para decirlo). */
class EnCola : Exception("Sin cobertura: se mandará solo al volver la red")

/**
 * Lo que sale del móvil cuando puede: los mensajes y las posiciones que no han podido mandarse (sin
 * cobertura) se guardan en ficheros y se reintentan solos —al volver la red y cada 30 s—, en orden.
 * Los mensajes llevan su `uid`, así que un reintento nunca los repite. Si el servidor contesta que no
 * (no permitido, montería terminada…), se descartan: reintentar no lo arreglaría.
 */
object Salida {
    private const val TAG = "Salida"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var dir: File
    private val cerrojo = Mutex()

    private val _mensajes = MutableStateFlow<List<Pendiente>>(emptyList())
    /** Los mensajes sin enviar (el chat los enseña como «sin enviar»). */
    val mensajes: StateFlow<List<Pendiente>> = _mensajes.asStateFlow()

    private val _posiciones = MutableStateFlow<Map<String, List<Envio.Punto>>>(emptyMap())
    /** Las posiciones sin enviar de cada montería. */
    val posiciones: StateFlow<Map<String, List<Envio.Punto>>> = _posiciones.asStateFlow()

    fun init(context: Context) {
        dir = File(context.applicationContext.filesDir, "salida").apply { mkdirs() }
        _mensajes.value = runCatching { json.decodeFromString<List<Pendiente>>(File(dir, "mensajes.json").readText()) }.getOrDefault(emptyList())
        _posiciones.value = dir.listFiles { f -> f.name.startsWith("pos-") }.orEmpty().associate { f ->
            f.name.removePrefix("pos-").removeSuffix(".json") to runCatching {
                json.decodeFromString<List<List<Double>>>(f.readText()).map { Envio.Punto(it[0], it[1], it[2].toFloat().takeIf { e -> e >= 0 }, it[3].toLong()) }
            }.getOrDefault(emptyList())
        }.filterValues { it.isNotEmpty() }
        // Reintentos: al volver la red y, por si acaso, cada 30 s.
        scope.launch { Directo.red.collect { if (it == Red.EN_LINEA) vaciar() } }
        scope.launch { while (true) { delay(30_000); vaciar() } }
    }

    private fun guardarMensajes() = runCatching {
        File(dir, "mensajes.json").writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Pendiente.serializer()), _mensajes.value))
    }

    private fun guardarPosiciones(monteria: String) = runCatching {
        val f = File(dir, "pos-$monteria.json")
        val l = _posiciones.value[monteria].orEmpty()
        if (l.isEmpty()) f.delete() else f.writeText(json.encodeToString(l.map { listOf(it.lat, it.lon, (it.error ?: -1f).toDouble(), it.t.toDouble()) }))
    }

    /**
     * Manda un mensaje. Primero se guarda (si el móvil se queda sin red o se cierra la app a medias,
     * sigue en la cola) y luego se intenta.
     */
    /**
     * Para la interfaz: lanza [EnCola] si se ha quedado en la cola y el error del servidor si lo ha
     * rechazado (para decirlo); no lanza nada si ha llegado.
     */
    suspend fun mensaje(monteria: String, yo: String, armada: String?, texto: String?, aviso: String?,
                        lat: Double? = null, lon: Double? = null) {
        val p = Pendiente(UUID.randomUUID().toString(), monteria, yo, armada, texto, aviso, lat, lon, System.currentTimeMillis())
        cerrojo.withLock { _mensajes.update { it + p }; guardarMensajes() }
        val (r, error) = intentar(p)
        if (r == Envio2.EN_COLA) throw EnCola()
        if (r == Envio2.RECHAZADO && error != null) throw error
    }

    private suspend fun intentar(p: Pendiente): Pair<Envio2, Throwable?> = runCatching {
        Nube.enviarMensaje(p.monteria, p.yo, p.armada, p.texto, p.aviso, p.lat, p.lon, p.uid)
    }.fold(
        onSuccess = { quitar(p); Envio2.ENVIADO to null },
        onFailure = { e ->
            if (Nube.esDeRed(e)) Envio2.EN_COLA to e
            else { Log.w(TAG, "rechazado", e); quitar(p); Envio2.RECHAZADO to e }
        },
    )

    private suspend fun quitar(p: Pendiente) = cerrojo.withLock {
        _mensajes.update { l -> l.filter { it.uid != p.uid } }; guardarMensajes()
    }

    /** Guarda una posición que no ha podido salir. */
    suspend fun encolarPosicion(monteria: String, p: Envio.Punto) = cerrojo.withLock {
        _posiciones.update { m -> m + (monteria to Envio.encolar(m[monteria].orEmpty(), p)) }
        guardarPosiciones(monteria)
    }

    /**
     * Manda una posición; si hay cola, va con ella de una vez (la última, al directo). Devuelve si ha
     * llegado; si es por la red, queda en la cola.
     */
    suspend fun posicion(monteria: String, p: Envio.Punto): Envio2 {
        val cola = _posiciones.value[monteria].orEmpty()
        val r = runCatching {
            if (cola.isEmpty()) Nube.enviarPosicion(monteria, p.lat, p.lon, p.error, java.time.Instant.ofEpochSecond(p.t).toString())
            else Nube.enviarPosiciones(monteria, (cola + p).takeLast(2000))
        }
        return r.fold(
            onSuccess = {
                if (cola.isNotEmpty()) cerrojo.withLock { _posiciones.update { it - monteria }; guardarPosiciones(monteria) }
                Envio2.ENVIADO
            },
            onFailure = { e ->
                if (Nube.esDeRed(e)) { encolarPosicion(monteria, p); Envio2.EN_COLA }
                else {
                    // La montería ya no está en curso u otra cosa del servidor: la cola no sirve.
                    Log.w(TAG, "posición rechazada", e)
                    cerrojo.withLock { _posiciones.update { it - monteria }; guardarPosiciones(monteria) }
                    Envio2.RECHAZADO
                }
            },
        )
    }

    /** Reintenta lo pendiente: los mensajes en orden; las posiciones, de una vez por montería. */
    suspend fun vaciar() {
        for (p in _mensajes.value.sortedBy { it.cuando }) {
            if (intentar(p).first == Envio2.EN_COLA) return   // sigue sin red: ya se reintentará
        }
        for ((monteria, cola) in _posiciones.value) {
            if (cola.isEmpty()) continue
            runCatching { Nube.enviarPosiciones(monteria, cola) }.fold(
                // Sólo se quitan las que han salido: un punto que entró en la cola mientras se
                // mandaba el lote se borraba con él sin haberse enviado.
                onSuccess = {
                    cerrojo.withLock {
                        val enviadas = cola.toSet()
                        _posiciones.update { m ->
                            val quedan = m[monteria].orEmpty().filterNot { it in enviadas }
                            if (quedan.isEmpty()) m - monteria else m + (monteria to quedan)
                        }
                        guardarPosiciones(monteria)
                    }
                },
                onFailure = { e ->
                    if (!Nube.esDeRed(e)) cerrojo.withLock { _posiciones.update { it - monteria }; guardarPosiciones(monteria) }
                },
            )
        }
    }
}
