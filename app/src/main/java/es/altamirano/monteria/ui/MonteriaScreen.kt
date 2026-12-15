package es.altamirano.monteria.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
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
import es.altamirano.monteria.core.Roles
import es.altamirano.monteria.data.Directo
import es.altamirano.monteria.data.EnvioService
import es.altamirano.monteria.data.Gps
import es.altamirano.monteria.data.Nube
import es.altamirano.monteria.data.Prefs
import es.altamirano.monteria.data.Red
import es.altamirano.monteria.map.Capa
import es.altamirano.monteria.map.Capas
import es.altamirano.monteria.map.Colores
import es.altamirano.monteria.map.Estilos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * La montería: el mapa con la mancha y la gente que me toca ver, arriba su nombre, estado y red, y
 * abajo lo que puedo hacer (el organizador, empezar y terminar). Mientras está en curso, el servicio
 * de envío comparte mi posición.
 */
@Composable
fun MonteriaScreen(onSalir: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val estado by Directo.estado.collectAsState()
    val red by Directo.red.collectAsState()
    val error by Directo.error.collectAsState()
    var capa by remember { mutableStateOf(Capa.de(prefs.mapa)) }
    var verQr by remember { mutableStateOf(false) }
    var verGente by remember { mutableStateOf(false) }
    var confirmar by remember { mutableStateOf<Estado?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var ahora by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    var permiso by remember { mutableStateOf(Gps.tienePermiso(context)) }

    // Permisos: ubicación (para el mapa y para compartirla) y notificaciones (la del envío).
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
    // El GPS mientras se ve el mapa (para mi punto aunque no esté en curso).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) Gps.acquire("mapa")
            if (e == Lifecycle.Event.ON_STOP) Gps.release("mapa")
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); Gps.release("mapa") }
    }
    // En curso y con permiso: compartir la posición.
    val enCurso = estado?.monteria?.estado == Estado.EN_CURSO
    val idMonteria = estado?.monteria?.id
    LaunchedEffect(enCurso, permiso, idMonteria) {
        if (enCurso && permiso && idMonteria != null) EnvioService.arrancar(context, idMonteria)
    }
    // Mi posición en mi mapa aunque no esté en curso.
    LaunchedEffect(Unit) { Gps.posicion.collect { l -> if (l != null && !enCurso) Directo.miPosicion(l) } }
    // El reloj de «hace 3 min» y de lo desvaído.
    LaunchedEffect(Unit) { while (true) { delay(20_000); ahora = System.currentTimeMillis() / 1000 } }

    Box(Modifier.fillMaxSize()) {
        Mapa(estado, capa, ahora)

        // Arriba: nombre, estado, red y código.
        Row(Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth().glass(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onSalir) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(estado?.monteria?.nombre ?: "Cargando…", style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val e = estado
                val linea = buildList {
                    if (e != null) add(e.monteria.estado.texto)
                    e?.yo?.let { yo ->
                        add(Roles.nombre(yo.rol))
                        e.puestoDe(yo)?.let { p -> add("puesto ${p.numero ?: p.nombre ?: "?"}" + (e.armadaDe(p)?.let { " (${it.nombre})" } ?: "")) }
                    }
                }.joinToString(" · ")
                Text(linea, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (red == Red.SIN_RED) Icon(Icons.Default.CloudOff, "Sin conexión", Modifier.padding(end = 4.dp),
                tint = MaterialTheme.colorScheme.error)
            if (estado != null) IconButton({ verQr = true }) { Icon(Icons.Default.QrCode2, "Invitar") }
        }

        // A la derecha: centrar en mí y cambiar de mapa.
        Column(Modifier.align(Alignment.CenterEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton({ capa = capa.siguiente(); prefs.mapa = capa.clave }) { Icon(Icons.Default.Layers, "Cambiar mapa") }
            FilledTonalIconButton({ centrarEnMi.intValue++ }) { Icon(Icons.Default.MyLocation, "Mi posición") }
        }

        // Abajo: la gente y, para el organizador, empezar o terminar.
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ verGente = true }, Modifier.weight(1f), enabled = estado != null,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) {
                Icon(Icons.Default.Groups, null); Spacer(Modifier.width(8.dp))
                Text("Gente (${estado?.participantes?.size ?: 0})")
            }
            val e = estado
            if (e?.miRol == Roles.ORGANIZADOR) when (e.monteria.estado) {
                Estado.PREPARADA -> Button({ confirmar = Estado.EN_CURSO }, Modifier.weight(1f)) {
                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Empezar")
                }
                Estado.EN_CURSO -> Button({ confirmar = Estado.TERMINADA }, Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)) {
                    Icon(Icons.Default.Flag, null); Spacer(Modifier.width(8.dp)); Text("Terminar")
                }
                Estado.TERMINADA -> {}
            }
        }

        if (estado == null && error != null) {
            Column(Modifier.align(Alignment.Center).padding(24.dp).glass().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error ?: "", style = MaterialTheme.typography.bodyLarge)
                TextButton({ Directo.refrescar() }) { Text("Reintentar") }
            }
        }
    }

    val e = estado
    if (verQr && e != null) QrDialogo(e) { verQr = false }
    if (verGente && e != null) GenteHoja(e, ahora) { verGente = false }
    confirmar?.let { nuevo ->
        AlertDialog(
            onDismissRequest = { confirmar = null },
            title = { Text(if (nuevo == Estado.EN_CURSO) "¿Empezar la montería?" else "¿Terminar la montería?") },
            text = {
                Text(if (nuevo == Estado.EN_CURSO) "Todos empezarán a compartir su posición."
                     else "Se deja de compartir la posición. Podréis repasarla durante 30 días.")
            },
            confirmButton = {
                TextButton({
                    confirmar = null
                    val id = e?.monteria?.id ?: return@TextButton
                    scope.launch {
                        runCatching { Nube.cambiarEstado(id, nuevo.clave) }
                            .onSuccess { Directo.refrescar() }
                            .onFailure { aviso = Nube.explicar(it) }
                    }
                }) { Text(if (nuevo == Estado.EN_CURSO) "Empezar" else "Terminar") }
            },
            dismissButton = { TextButton({ confirmar = null }) { Text("Cancelar") } },
        )
    }
    aviso?.let { a ->
        AlertDialog(onDismissRequest = { aviso = null }, text = { Text(a) },
            confirmButton = { TextButton({ aviso = null }) { Text("Vale") } })
    }
}

/** Cuántas veces se ha pulsado «mi posición» (el mapa centra cuando cambia). */
private val centrarEnMi = mutableIntStateOf(0)

@Composable
private fun Mapa(estado: EstadoMonteria?, capa: Capa, ahora: Long) {
    val context = LocalContext.current
    val capas = remember { Capas() }
    var mapa by remember { mutableStateOf<MapLibreMap?>(null) }
    var encuadrado by remember { mutableStateOf(false) }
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
    LaunchedEffect(vista) { vista.getMapAsync { m -> m.setMinZoomPreference(4.0); m.setMaxZoomPreference(18.0); mapa = m } }
    LaunchedEffect(mapa, capa) {
        val m = mapa ?: return@LaunchedEffect
        capas.soltar()
        m.setStyle(Style.Builder().fromUri(Estilos.uri(capa))) { st -> capas.instalar(st) }
    }
    LaunchedEffect(estado, ahora, mapa) { estado?.let { capas.pintar(it, ahora) } }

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
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(b, 120))
                encuadrado = true
            }
            puntos.size == 1 -> { m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(puntos[0].first, puntos[0].second), 14.0)); encuadrado = true }
            else -> Gps.posicion.value?.let { l ->
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(l.latitude, l.longitude), 14.0)); encuadrado = true
            }
        }
    }
    LaunchedEffect(centrarEnMi.intValue) {
        if (centrarEnMi.intValue == 0) return@LaunchedEffect
        val l = Gps.posicion.value ?: return@LaunchedEffect
        mapa?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(l.latitude, l.longitude), 15.0))
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ vista }, Modifier.fillMaxSize())
        Text(Capa.ATRIBUCION, Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 8.dp, bottom = 76.dp)
            .background(Color.White.copy(alpha = 0.7f)).padding(horizontal = 4.dp), fontSize = 9.sp, color = Color.DarkGray)
    }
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
                Text("Que lo lean con «Unirme» en su Montería, o que escriban el código.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onCerrar) { Text("Cerrar") } },
    )
}

@Composable
private fun GenteHoja(e: EstadoMonteria, ahora: Long, onCerrar: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onCerrar) {
        val orden = Roles.SERIE
        val gente = e.participantes.values.sortedWith(compareBy({ orden.indexOf(it.rol).let { i -> if (i < 0) 99 else i } }, { it.nombre }))
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(gente, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(Colores.argb(Colores.de(e, p)))))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.nombre + if (p.id == e.yo?.id) " (tú)" else "", style = MaterialTheme.typography.bodyLarge)
                        val puesto = e.puestoDe(p)
                        Text(listOfNotNull(Roles.nombre(p.rol),
                            puesto?.let { "puesto ${it.numero ?: it.nombre ?: "?"}" + (e.armadaDe(it)?.let { a -> " (${a.nombre})" } ?: "") },
                            if (p.fijo) "fijo" else null).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val pos = e.posiciones[p.n]
                    if (pos != null && e.veo(p)) Text(hace(ahora - pos.t), style = MaterialTheme.typography.bodySmall,
                        color = if (ahora - pos.t > Capas.VIEJO_S) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** «ahora», «hace 3 min», «hace 2 h». */
internal fun hace(segundos: Long): String = when {
    segundos < 60 -> "ahora"
    segundos < 3600 -> "hace ${segundos / 60} min"
    else -> "hace ${segundos / 3600} h"
}
