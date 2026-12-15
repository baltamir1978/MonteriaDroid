package es.altamirano.monteria.data

import android.content.Context
import android.location.Location
import android.util.Log
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Mensaje
import es.altamirano.monteria.core.Posicion
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.time.Instant

/** Cómo está la conexión con el servidor, para enseñarlo en la pantalla. */
enum class Red { CONECTANDO, EN_LINEA, SIN_RED }

/**
 * La montería abierta, en directo: se carga con una llamada a `estado()` y se mantiene al día con los
 * canales de Realtime que le tocan ([EstadoMonteria.canales]). Al volver la conexión, otra llamada a
 * `estado()` con sólo lo cambiado (último mensaje y última hora conocidos), nunca recargarlo todo:
 * en 2G cada kilobyte cuenta.
 *
 * Vive en la aplicación (no en una pantalla): la usan el mapa y el servicio que manda la posición.
 */
object Directo {
    private const val TAG = "Directo"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: Prefs

    private val _estado = MutableStateFlow<EstadoMonteria?>(null)
    val estado: StateFlow<EstadoMonteria?> = _estado.asStateFlow()

    private val _red = MutableStateFlow(Red.CONECTANDO)
    val red: StateFlow<Red> = _red.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    /** El último error al cargar (para enseñarlo); null si fue bien. */
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _llegados = MutableSharedFlow<Mensaje>(extraBufferCapacity = 32)
    /** Los mensajes que llegan en directo (no los de la carga): para avisar. */
    val llegados: SharedFlow<Mensaje> = _llegados

    private val _puestoCambiado = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** «Ahora estás en el puesto 12 (Armada del Collado)» cuando me cambian de puesto. */
    val puestoCambiado: SharedFlow<String> = _puestoCambiado

    private var abierta: String? = null
    private var trabajo: Job? = null
    private val canales = mutableMapOf<String, Pair<RealtimeChannel, List<Job>>>()
    private val cerrojo = Mutex()

    fun init(context: Context) { prefs = Prefs(context) }

    val abiertaId: String? get() = abierta

    /** Abre una montería (si ya es la abierta, no hace nada). */
    fun abrir(id: String) {
        if (abierta == id && trabajo?.isActive == true) return
        cerrar()
        abierta = id
        prefs.abierta = id
        _error.value = null
        scope.launch { Catalogo.actualizar() }
        trabajo = scope.launch { bucle(id) }
    }

    fun cerrar() {
        trabajo?.cancel()
        trabajo = null
        abierta = null
        val viejos = canales.toMap()
        canales.clear()
        scope.launch { viejos.values.forEach { (c, jobs) -> jobs.forEach { it.cancel() }; runCatching { Nube.cliente.realtime.removeChannel(c) } } }
        _estado.value = null
    }

    /** Vuelve a pedir lo cambiado (al tirar hacia abajo, o tras un error). */
    fun refrescar() { abierta?.let { id -> scope.launch { cargar(id, completo = _estado.value == null) } } }

    private suspend fun bucle(id: String) {
        // Carga inicial, con reintentos espaciados si no hay red.
        var espera = 3_000L
        while (!cargar(id, completo = true)) {
            delay(espera)
            espera = (espera * 2).coerceAtMost(60_000L)
        }
        // Los canales que tocan, cada vez que cambian (rol, visibilidad, armadas).
        scope.launch {
            _estado.map { it?.canales() }.distinctUntilChanged().collect { temas ->
                if (abierta == id && temas != null) sincronizarCanales(temas)
            }
        }
        // Al reconectar el WebSocket, pedir lo que se haya perdido.
        scope.launch {
            var estuvoCaido = false
            Nube.cliente.realtime.status.collect { s ->
                when (s) {
                    Realtime.Status.CONNECTED -> {
                        _red.value = Red.EN_LINEA
                        // Lo perdido se pide cuando el canal de la montería vuelve a estar suscrito
                        // (ver `unir`); si no hay canal todavía, aquí.
                        if (estuvoCaido && canales.keys.none { it.startsWith("c:") }) cargar(id, completo = false)
                        estuvoCaido = false
                    }
                    Realtime.Status.DISCONNECTED -> { _red.value = Red.SIN_RED; estuvoCaido = true }
                    else -> if (_red.value != Red.EN_LINEA) _red.value = Red.CONECTANDO
                }
            }
        }
    }

    /** Pide `estado()` y lo junta con lo que hay. Devuelve si fue bien. */
    private suspend fun cargar(id: String, completo: Boolean): Boolean = cerrojo.withLock {
        val actual = _estado.value
        runCatching {
            val desdeMensaje = if (completo || actual == null) 0L else actual.ultimoMensaje
            val ultimoPunto = actual?.rastro?.values?.mapNotNull { it.lastOrNull()?.t }?.maxOrNull()
            val desde = if (completo || ultimoPunto == null) null else Instant.ofEpochSecond(ultimoPunto).toString()
            var nuevo = EstadoMonteria.desdeJson(Nube.estado(id, desdeMensaje, desde))
            // Una montería terminada se repasa entera: todo su rastro desde que empezó.
            val empezada = nuevo.monteria.empezada
            if (completo && nuevo.monteria.estado == Estado.TERMINADA && empezada != null) {
                nuevo = EstadoMonteria.desdeJson(Nube.estado(id, 0, Instant.ofEpochSecond(empezada - 60).toString()))
            }
            if (abierta != id) return@runCatching
            _estado.value = if (actual == null || completo) nuevo else actual.fusionar(nuevo)
            prefs.guardarSos(id, nuevo.monteria.sos)
            _error.value = null
            if (_red.value == Red.SIN_RED) _red.value = Red.CONECTANDO
        }.onFailure {
            Log.w(TAG, "estado()", it)
            _error.value = Nube.explicar(it)
            _red.value = Red.SIN_RED
        }.isSuccess
    }

    private suspend fun sincronizarCanales(temas: List<String>) {
        val sobran = canales.keys - temas.toSet()
        sobran.forEach { t ->
            canales.remove(t)?.let { (c, jobs) -> jobs.forEach { it.cancel() }; runCatching { Nube.cliente.realtime.removeChannel(c) } }
        }
        (temas - canales.keys).forEach { t -> runCatching { unir(t) }.onFailure { Log.w(TAG, "canal $t", it) } }
    }

    private suspend fun unir(tema: String) {
        val canal = Nube.cliente.channel(tema) { isPrivate = true }
        val eventos = when (tema[0]) {
            'c' -> listOf("k", "p", "v", "m", "r", "s")
            'a' -> listOf("s", "pos")
            else -> listOf("pos")
        }
        val jobs = eventos.map { ev ->
            scope.launch {
                canal.broadcastFlow<JsonObject>(ev).collect { d -> recibir(ev, d) }
            }
        }
        // El canal de la montería: cada vez que vuelve a quedar suscrito tras un corte (el WebSocket se
        // reconecta antes y los canales se vuelven a unir después), pedir lo que haya cambiado en medio.
        val seguimiento = if (tema[0] == 'c') scope.launch {
            var veces = 0
            canal.status.collect { st ->
                if (st == RealtimeChannel.Status.SUBSCRIBED && veces++ > 0) abierta?.let { cargar(it, completo = false) }
            }
        } else null
        canales[tema] = canal to (jobs + listOfNotNull(seguimiento))
        canal.subscribe()
    }

    private fun recibir(ev: String, d: JsonObject) {
        val antes = _estado.value ?: return
        val despues = antes.aplicar(ev, d)
        _estado.value = despues
        if (ev == "s") EstadoMonteria.mensajeDe(d)?.let { m ->
            if (antes.mensajes.none { it.id == m.id }) _llegados.tryEmit(m)
        }
        if (ev == "p") {
            val yoAntes = antes.yo
            val yo = despues.yo
            if (yoAntes != null && yo != null && yoAntes.puesto != yo.puesto) {
                val p = despues.puestoDe(yo)
                _puestoCambiado.tryEmit(if (p == null) "Te han quitado el puesto" else
                    "Ahora estás en el puesto ${p.numero ?: p.nombre ?: "?"}" + (despues.armadaDe(p)?.let { " (${it.nombre})" } ?: ""))
            }
        }
    }

    /** Mi posición, al momento en mi mapa (a los demás les llega por el servidor). */
    fun miPosicion(l: Location) {
        _estado.update { e ->
            val n = e?.yo?.n ?: return@update e
            e.conPosicion(Posicion(n, l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy.toInt() else null, l.time / 1000))
        }
    }

    /** Lo que se cambia desde la app y vuelve por el canal: además se aplica ya (no esperar al eco). */
    fun aplicar(evento: String, d: JsonObject) = _estado.update { it?.aplicar(evento, d) }

    fun apagar() = scope.cancel()
}
