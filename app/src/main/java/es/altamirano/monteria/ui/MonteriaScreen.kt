package es.altamirano.monteria.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import es.altamirano.common.ui.glass
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Geo
import es.altamirano.monteria.core.Roles
import es.altamirano.monteria.data.Catalogo
import es.altamirano.monteria.data.Directo
import es.altamirano.monteria.data.EnvioService
import es.altamirano.monteria.data.Gps
import es.altamirano.monteria.data.Nube
import es.altamirano.monteria.data.Prefs
import es.altamirano.monteria.data.Red
import es.altamirano.monteria.data.Salida
import es.altamirano.monteria.map.Capa
import es.altamirano.monteria.map.Capas
import es.altamirano.monteria.map.Estilos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private enum class Hoja { GENTE, CHAT, MANCHA, MONTERIA }

/**
 * La montería: el mapa con la mancha y la gente que me toca ver; arriba su nombre, mi puesto (con
 * distancia y flecha) y la red; abajo los avisos de un toque, «Necesito ayuda» y las hojas (gente,
 * chat, mancha, montería). Quien edita (organizador y postores) pone puestos, la reunión y lindes
 * manteniendo pulsado el mapa, y toca un puesto para cambiarlo.
 */
@Composable
fun MonteriaScreen(abrirChat: Boolean, onChatAbierto: () -> Unit, onSalir: () -> Unit, onSalida: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val avisos = remember { SnackbarHostState() }
    val estado by Directo.estado.collectAsState()
    val red by Directo.red.collectAsState()
    val error by Directo.error.collectAsState()
    val gps by Gps.posicion.collectAsState()
    var capa by remember { mutableStateOf(Capa.de(prefs.mapa)) }
    var hoja by remember { mutableStateOf<Hoja?>(null) }
    var verQr by remember { mutableStateOf(false) }
    var ayuda by remember { mutableStateOf(false) }
    var anadir by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var linde by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    var moviendo by remember { mutableStateOf<String?>(null) }
    var elegida by remember { mutableStateOf<String?>(null) }
    var borrarLinde by remember { mutableStateOf<String?>(null) }
    var ultimaArmada by remember { mutableStateOf<String?>(null) }
    var objetivo by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var centrar by remember { mutableIntStateOf(0) }
    var ahora by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    var permiso by remember { mutableStateOf(Gps.tienePermiso(context)) }
    var visto by remember(estado?.monteria?.id) { mutableLongStateOf(estado?.monteria?.id?.let { prefs.visto(it) } ?: 0L) }

    /** Hace algo contra el servidor; si falla, lo dice. Lo cambiado vuelve por el canal en directo. */
    val ejecutar: (suspend () -> Unit) -> Unit = { accion ->
        scope.launch {
            runCatching { accion() }
                .onSuccess { if (Directo.red.value != Red.EN_LINEA) Directo.refrescar() }
                .onFailure { avisos.showSnackbar(Nube.explicar(it)) }
        }
    }

    LaunchedEffect(abrirChat) { if (abrirChat) { hoja = Hoja.CHAT; onChatAbierto() } }

    // Permisos: ubicación (para el mapa y para compartirla) y notificaciones (avisos y envío).
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permiso = Gps.tienePermiso(context)
        Gps.permisoCambiado()
    }
    LaunchedEffect(Unit) {
        val faltan = (listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) +
            if (android.os.Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList())
            .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isNotEmpty()) pedir.launch(faltan.toTypedArray())
    }
    // El GPS mientras se ve el mapa.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_START) Gps.acquire("mapa")
            if (ev == Lifecycle.Event.ON_STOP) Gps.release("mapa")
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); Gps.release("mapa") }
    }
    val enCurso = estado?.monteria?.estado == Estado.EN_CURSO
    val idMonteria = estado?.monteria?.id
    LaunchedEffect(enCurso, permiso, idMonteria) {
        if (enCurso && permiso && idMonteria != null) EnvioService.arrancar(context, idMonteria)
    }
    LaunchedEffect(gps, enCurso) { gps?.let { if (!enCurso) Directo.miPosicion(it) } }
    LaunchedEffect(Unit) { while (true) { delay(20_000); ahora = System.currentTimeMillis() / 1000 } }
    // Lo leído del chat: al abrirlo.
    LaunchedEffect(hoja, estado?.ultimoMensaje) {
        val e = estado ?: return@LaunchedEffect
        if (hoja == Hoja.CHAT) { visto = e.ultimoMensaje; prefs.guardarVisto(e.monteria.id, visto) }
    }

    val e = estado
    val marcaElegida = elegida?.let { e?.marcas?.get(it) }
    Box(Modifier.fillMaxSize()) {
        Mapa(e, capa, ahora, linde.orEmpty(), (moviendo?.let { e?.marcas?.get(it) } ?: marcaElegida)?.punto, objetivo, centrar,
            onToque = { lat, lon, id ->
                val l = linde
                val mov = moviendo
                when {
                    l != null -> linde = l + (lat to lon)
                    mov != null -> { moviendo = null; ejecutar { Nube.cambiarMarca(mov, buildJsonObject { put("geometria", punto(lat, lon)) }) } }
                    id != null && e != null -> {
                        val m = e.marcas[id]
                        if (m?.tipo == "linde") { if (e.editor()) borrarLinde = id } else if (m != null) elegida = id
                    }
                }
            },
            onPulsacion = { lat, lon -> if (e?.editor() == true && linde == null && moviendo == null) anadir = lat to lon })

        Column(Modifier.statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Arriba: nombre, estado, mi rol y la red.
            Row(Modifier.fillMaxWidth().glass(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onSalir) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(e?.monteria?.nombre ?: "Cargando…", style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val linea = buildList {
                        if (e != null) add(e.monteria.estado.texto)
                        e?.yo?.let { yo -> add(Roles.nombre(yo.rol)) }
                    }.joinToString(" · ")
                    Text(linea, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                if (red == Red.SIN_RED) Icon(Icons.Default.CloudOff, "Sin conexión", Modifier.padding(end = 4.dp), tint = MaterialTheme.colorScheme.error)
                if (e != null) IconButton({ verQr = true }) { Icon(Icons.Default.QrCode2, "Invitar") }
            }
            if (e != null) MiPuesto(e, gps) { objetivo = it }
            // Sorteo con papeleta abierto y yo sin puesto: a sacarla.
            if (e != null && e.miRol == Roles.CAZADOR && e.yo?.puesto == null && e.monteria.estado == Estado.PREPARADA &&
                e.monteria.sorteoModo == "papeleta" && e.monteria.sorteoAbierto) {
                Row(Modifier.fillMaxWidth().glass(tint = MaterialTheme.colorScheme.tertiaryContainer).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("El sorteo está abierto", Modifier.weight(1f))
                    Button({ ejecutar { Nube.sacarPuesto(e.monteria.id) } }) { Text("Sacar mi puesto") }
                }
            }
            // Dibujando una linde o moviendo una marca.
            linde?.let { l ->
                Row(Modifier.fillMaxWidth().glass().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Linde: ${l.size} puntos · toca el mapa", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton({ linde = l.dropLast(1).ifEmpty { null } }) { Text("Deshacer") }
                    TextButton({ linde = null }) { Text("Cancelar") }
                    TextButton({
                        linde = null
                        if (e != null && l.size >= 2) ejecutar { Nube.crearMarca(e.monteria.id, "linde", linea(l, cerrar = l.size >= 3)) }
                    }, enabled = l.size >= 2) { Text("Guardar") }
                }
            }
            if (moviendo != null) Row(Modifier.fillMaxWidth().glass().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Toca el sitio nuevo en el mapa", Modifier.weight(1f))
                TextButton({ moviendo = null }) { Text("Cancelar") }
            }
        }

        Column(Modifier.align(Alignment.CenterEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton({ capa = capa.siguiente(); prefs.mapa = capa.clave }) { Icon(Icons.Default.Layers, "Cambiar mapa") }
            FilledTonalIconButton({ centrar++ }) { Icon(Icons.Default.MyLocation, "Mi posición") }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            // Avisos de un toque (en curso) y «Necesito ayuda» (siempre).
            if (e != null && e.yo != null && e.monteria.estado != Estado.TERMINADA) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (enCurso) items(Catalogo.avisos.filter { !it.interno && !it.deArmada && it.id != "ayuda" && it.id != "fin" }, key = { it.id }) { t ->
                        AssistChip({
                            val pos = miPosicionReciente()
                            ejecutar {
                                Salida.mensaje(e.monteria.id, e.yo!!.id, null, null, t.id, pos?.first, pos?.second)
                                avisos.showSnackbar("«${t.texto}» enviado")
                            }
                        }, { Text(t.texto) }, leadingIcon = { Icon(iconoAviso(t.icono), null, Modifier.size(18.dp)) },
                            modifier = Modifier.glass(alpha = 0.9f))
                    }
                }
                Button({ ayuda = true }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Default.Sos, null); Spacer(Modifier.width(4.dp)); Text("Ayuda")
                }
            }
            Text(Capa.ATRIBUCION, Modifier.padding(start = 8.dp).background(Color.White.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
                fontSize = 9.sp, color = Color.DarkGray)
            val sinLeer = e?.mensajes?.count { it.id > visto && it.n != e.yo?.n } ?: 0
            NavigationBar {
                NavigationBarItem(hoja == Hoja.GENTE, { hoja = Hoja.GENTE }, { Icon(Icons.Default.Groups, null) },
                    label = { Text("Gente (${e?.participantes?.size ?: 0})") }, enabled = e != null)
                NavigationBarItem(hoja == Hoja.CHAT, { hoja = Hoja.CHAT }, {
                    BadgedBox({ if (sinLeer > 0) Badge { Text(if (sinLeer > 99) "99+" else "$sinLeer") } }) {
                        Icon(Icons.AutoMirrored.Filled.Chat, null)
                    }
                }, label = { Text("Chat") }, enabled = e != null)
                NavigationBarItem(hoja == Hoja.MANCHA, { hoja = Hoja.MANCHA }, { Icon(Icons.Default.Map, null) },
                    label = { Text("Mancha") }, enabled = e != null)
                NavigationBarItem(hoja == Hoja.MONTERIA, { hoja = Hoja.MONTERIA }, { Icon(Icons.Default.MoreHoriz, null) },
                    label = { Text("Montería") }, enabled = e != null)
            }
        }

        SnackbarHost(avisos, Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp))

        if (e == null && error != null) {
            Column(Modifier.align(Alignment.Center).padding(24.dp).glass().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error ?: "", style = MaterialTheme.typography.bodyLarge)
                TextButton({ Directo.refrescar() }) { Text("Reintentar") }
            }
        }
    }

    if (e != null) {
        when (hoja) {
            Hoja.GENTE -> GenteHoja(e, ahora, ejecutar) { hoja = null }
            Hoja.CHAT -> ChatHoja(e, ejecutar, onVerEnMapa = { lat, lon -> hoja = null; objetivo = lat to lon }) { hoja = null }
            Hoja.MANCHA -> ManchaHoja(e, ejecutar) { hoja = null }
            Hoja.MONTERIA -> MonteriaHoja(e, ejecutar, onQr = { hoja = null; verQr = true }, onSalida = onSalida) { hoja = null }
            null -> {}
        }
        if (verQr) QrDialogo(e) { verQr = false }
        if (ayuda) AyudaDialogo(e) { ayuda = false }
        anadir?.let { (lat, lon) ->
            AnadirDialogo(e, lat, lon, ultimaArmada, { a -> ejecutar(a) }, onLinde = { linde = listOf(lat to lon) }) { anadir = null }
        }
        marcaElegida?.let { m ->
            PuestoDialogo(e, m, ejecutar, onMover = { moviendo = m.id }) { m.armada?.let { n -> ultimaArmada = e.armadas[n]?.id }; elegida = null }
        }
        borrarLinde?.let { id ->
            AlertDialog(onDismissRequest = { borrarLinde = null }, title = { Text("¿Borrar esta linde?") },
                confirmButton = { TextButton({ borrarLinde = null; ejecutar { Nube.borrarMarca(id) } }) { Text("Borrar") } },
                dismissButton = { TextButton({ borrarLinde = null }) { Text("Cancelar") } })
        }
    }
}

/** Mi puesto, a qué distancia y hacia dónde (el mapa va con el norte arriba). Tocarlo lo centra. */
@Composable
private fun MiPuesto(e: EstadoMonteria, gps: android.location.Location?, onIr: (Pair<Double, Double>) -> Unit) {
    val m = e.puestoDe(e.yo) ?: return
    val p = m.punto ?: return
    Row(Modifier.fillMaxWidth().glass().clickable { onIr(p) }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Punto(e.armadaDe(m)?.color ?: "#E65100", 14)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Tu " + (e.textoPuesto(m) ?: "puesto"), fontWeight = FontWeight.Bold)
            val postores = e.armadaDe(m)?.postores?.mapNotNull { e.participantes[it]?.nombre }.orEmpty()
            if (postores.isNotEmpty()) Text("Postor: " + postores.joinToString(), style = MaterialTheme.typography.bodySmall)
        }
        if (gps != null) {
            val d = Geo.distancia(gps.latitude, gps.longitude, p.first, p.second)
            val r = Geo.rumbo(gps.latitude, gps.longitude, p.first, p.second)
            if (d < 15) Text("Estás en él", fontWeight = FontWeight.Bold)
            else {
                Text(Geo.texto(d), fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Default.Navigation, Geo.puntoCardinal(r), Modifier.size(28.dp).rotate(r.toFloat()),
                    tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun Mapa(estado: EstadoMonteria?, capa: Capa, ahora: Long, borrador: List<Pair<Double, Double>>,
                 resaltada: Pair<Double, Double>?, objetivo: Pair<Double, Double>?, centrar: Int,
                 onToque: (Double, Double, String?) -> Unit, onPulsacion: (Double, Double) -> Unit) {
    val context = LocalContext.current
    val densidad = LocalDensity.current.density
    val capas = remember { Capas() }
    var mapa by remember { mutableStateOf<MapLibreMap?>(null) }
    var encuadrado by remember { mutableStateOf(false) }
    val toque by rememberUpdatedState(onToque)
    val pulsacion by rememberUpdatedState(onPulsacion)
    val vista = remember {
        Estilos.preparar(context)
        val opts = MapLibreMapOptions.createFromAttributes(context)
            .compassEnabled(false).logoEnabled(false).attributionEnabled(false)
            .rotateGesturesEnabled(false).tiltGesturesEnabled(false)
            .camera(CameraPosition.Builder().target(LatLng(40.2, -3.7)).zoom(5.0).build())
        MapView(context, opts).apply { onCreate(null) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_START -> vista.onStart()
                Lifecycle.Event.ON_RESUME -> vista.onResume()
                Lifecycle.Event.ON_PAUSE -> vista.onPause()
                Lifecycle.Event.ON_STOP -> vista.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); capas.soltar(); vista.onPause(); vista.onStop(); vista.onDestroy() }
    }
    LaunchedEffect(vista) {
        vista.getMapAsync { m ->
            m.setMinZoomPreference(4.0); m.setMaxZoomPreference(18.0)
            m.addOnMapClickListener { ll ->
                val p = m.projection.toScreenLocation(ll)
                val r = 20 * densidad
                val id = m.queryRenderedFeatures(android.graphics.RectF(p.x - r, p.y - r, p.x + r, p.y + r), *Capas.TOCABLES)
                    .firstNotNullOfOrNull { it.getStringProperty("id") }
                toque(ll.latitude, ll.longitude, id)
                true
            }
            m.addOnMapLongClickListener { ll -> pulsacion(ll.latitude, ll.longitude); true }
            mapa = m
        }
    }
    LaunchedEffect(mapa, capa) {
        val m = mapa ?: return@LaunchedEffect
        capas.soltar()
        m.setStyle(Style.Builder().fromUri(Estilos.uri(capa))) { st -> capas.instalar(st) }
    }
    LaunchedEffect(estado, ahora, mapa) { estado?.let { capas.pintar(it, ahora) } }
    LaunchedEffect(borrador, resaltada, mapa) { capas.pintarBorrador(borrador, resaltada) }

    // Encuadre inicial: la mancha (puestos y gente) o, si no hay nada, mi posición.
    LaunchedEffect(mapa, estado?.monteria?.id) { encuadrado = false }
    LaunchedEffect(mapa, estado) {
        val m = mapa ?: return@LaunchedEffect
        val e = estado ?: return@LaunchedEffect
        if (encuadrado) return@LaunchedEffect
        val puntos = e.marcas.values.mapNotNull { it.punto } + e.posiciones.values.map { it.lat to it.lon }
        when {
            puntos.size >= 2 -> {
                val b = LatLngBounds.Builder().apply { puntos.forEach { include(LatLng(it.first, it.second)) } }.build()
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(b, 160))
                encuadrado = true
            }
            puntos.size == 1 -> { m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(puntos[0].first, puntos[0].second), 14.0)); encuadrado = true }
            else -> Gps.posicion.value?.let { l ->
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(l.latitude, l.longitude), 14.0)); encuadrado = true
            }
        }
    }
    LaunchedEffect(centrar) {
        if (centrar == 0) return@LaunchedEffect
        val l = Gps.posicion.value ?: return@LaunchedEffect
        mapa?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(l.latitude, l.longitude), 15.0))
    }
    LaunchedEffect(objetivo) {
        val o = objetivo ?: return@LaunchedEffect
        mapa?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(o.first, o.second), 15.5))
    }

    AndroidView({ vista }, Modifier.fillMaxSize())
}

@Composable
private fun QrDialogo(e: EstadoMonteria, onCerrar: () -> Unit) {
    val qr = remember(e.monteria.codigo) { Qr.imagen(e.monteria.codigo) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Invitar a la montería") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(qr.asImageBitmap(), "QR de la montería", Modifier.size(240.dp))
                Spacer(Modifier.size(12.dp))
                Text(e.monteria.codigo, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                Text("Que lo lean con el lector de QR del inicio de su Montería, o que escriban el código en «Unirme».",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onCerrar) { Text("Cerrar") } },
    )
}

/** «ahora», «hace 3 min», «hace 2 h». */
internal fun hace(segundos: Long): String = when {
    segundos < 60 -> "ahora"
    segundos < 3600 -> "hace ${segundos / 60} min"
    else -> "hace ${segundos / 3600} h"
}
