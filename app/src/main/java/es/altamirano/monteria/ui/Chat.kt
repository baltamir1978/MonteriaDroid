package es.altamirano.monteria.ui

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.WhereToVote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Mensaje
import es.altamirano.monteria.data.Catalogo
import es.altamirano.monteria.data.Gps
import es.altamirano.monteria.data.Nube
import es.altamirano.monteria.data.Prefs
import es.altamirano.monteria.data.Salida
import androidx.compose.runtime.collectAsState
import es.altamirano.monteria.data.Visible
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** El icono de Material de un aviso (los del catálogo; los desconocidos, un megáfono). */
internal fun iconoAviso(nombre: String?): ImageVector = when (nombre) {
    "check_circle" -> Icons.Default.CheckCircle
    "healing" -> Icons.Default.Healing
    "pets" -> Icons.Default.Pets
    "sos" -> Icons.Default.Sos
    "flag" -> Icons.Default.Flag
    "where_to_vote" -> Icons.Default.WhereToVote
    "volume_off" -> Icons.Default.VolumeOff
    "gps_fixed" -> Icons.Default.GpsFixed
    "block" -> Icons.Default.Block
    "swap_horiz" -> Icons.Default.SwapHoriz
    "casino" -> Icons.Default.Casino
    else -> Icons.Default.Campaign
}

/** Mi posición para adjuntarla a un aviso, si es reciente (menos de 2 min). */
internal fun miPosicionReciente(): Pair<Double, Double>? = Gps.posicion.value
    ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 120_000_000_000L }
    ?.let { it.latitude to it.longitude }

private val HORA = DateTimeFormatter.ofPattern("HH:mm")

/**
 * El chat: «General» y una pestaña por cada armada en la que estoy. Abajo, los avisos de un toque de
 * esa pestaña (con mi posición) y el campo de texto. «Necesito ayuda» no está aquí: tiene su botón
 * rojo en el mapa.
 */
@Composable
fun ChatHoja(e: EstadoMonteria, ejecutar: (suspend () -> Unit) -> Unit, onVerEnMapa: (Double, Double) -> Unit, onCerrar: () -> Unit) {
    DisposableEffect(Unit) { Visible.chat = true; onDispose { Visible.chat = false } }
    val armadas = e.misArmadas()
    var pestana by remember { mutableIntStateOf(0) }
    val armada = armadas.getOrNull(pestana - 1)
    var texto by remember { mutableStateOf("") }
    val yo = e.yo
    ModalBottomSheet(onDismissRequest = onCerrar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).imePadding()) {
            if (armadas.isNotEmpty()) PrimaryTabRow(pestana) {
                Tab(pestana == 0, { pestana = 0 }, text = { Text("General") })
                armadas.forEachIndexed { i, a -> Tab(pestana == i + 1, { pestana = i + 1 }, text = { Text(a.nombre, maxLines = 1) }) }
            }
            val lista = e.mensajes.filter { it.armada == armada?.n }
            val pendientes = Salida.mensajes.collectAsState().value.filter { it.monteria == e.monteria.id && it.armada == armada?.id }
            val estado = rememberLazyListState()
            LaunchedEffect(lista.size, pendientes.size, pestana) {
                val n = lista.size + pendientes.size
                if (n > 0) estado.scrollToItem(n - 1)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = estado, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (lista.isEmpty()) item {
                    Text(if (armada == null) "Aún no hay mensajes." else "Lo que se escribe aquí sólo lo leen los de ${armada.nombre} y el organizador.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(lista, key = { it.id }) { m -> Burbuja(e, m, m.n == yo?.n, onVerEnMapa) }
                // Lo que aún no ha salido (sin cobertura): se manda solo al volver la red.
                items(pendientes, key = { it.uid }) { p ->
                    Burbuja(e, Mensaje(-1, yo?.n, armada?.n, p.texto, p.aviso, p.lat, p.lon, p.cuando / 1000), true, onVerEnMapa, sinEnviar = true)
                }
            }
            // Avisos de un toque.
            val avisos = Catalogo.avisos.filter { !it.interno && it.id != "ayuda" &&
                (if (armada == null) !it.deArmada else it.deArmada || !it.siempreTodos) }
            if (yo != null) LazyRow(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(avisos, key = { it.id }) { t ->
                    AssistChip({
                        val pos = miPosicionReciente()
                        ejecutar { Salida.mensaje(e.monteria.id, yo.id, armada?.id, null, t.id, pos?.first, pos?.second) }
                    }, { Text(t.texto) }, leadingIcon = { Icon(iconoAviso(t.icono), null, Modifier.size(18.dp)) },
                        colors = if (t.urgente) AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                                 else AssistChipDefaults.assistChipColors())
                }
            }
            if (yo != null) Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(texto, { texto = it.take(1000) }, Modifier.weight(1f),
                    placeholder = { Text(if (armada == null) "Mensaje a todos" else "Mensaje a ${armada.nombre}") }, maxLines = 4)
                IconButton({
                    val t = texto.trim(); texto = ""
                    ejecutar { Salida.mensaje(e.monteria.id, yo.id, armada?.id, t, null) }
                }, enabled = texto.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Enviar") }
            }
        }
    }
}

@Composable
private fun Burbuja(e: EstadoMonteria, m: Mensaje, mio: Boolean, onVerEnMapa: (Double, Double) -> Unit, sinEnviar: Boolean = false) {
    val tipo = Catalogo.de(m.aviso)
    val quien = m.n?.let { e.participantes[it]?.nombre } ?: "?"
    val hora = Instant.ofEpochSecond(m.t).atZone(ZoneId.systemDefault()).format(HORA)
    val fondo = when {
        tipo?.interno == true -> MaterialTheme.colorScheme.surfaceContainerHighest
        tipo?.urgente == true -> MaterialTheme.colorScheme.errorContainer
        tipo != null -> MaterialTheme.colorScheme.tertiaryContainer
        mio -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mio && tipo == null) Arrangement.End else Arrangement.Start) {
        Column(Modifier.background(fondo, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text("$quien · $hora" + if (sinEnviar) " · sin enviar" else "", style = MaterialTheme.typography.labelSmall,
                color = if (sinEnviar) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (tipo != null && !tipo.interno) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(iconoAviso(tipo.icono), null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                Text(tipo.texto, fontWeight = FontWeight.Bold)
            }
            m.texto?.let { Text(it) }
            if (m.lat != null && m.lon != null) TextButton({ onVerEnMapa(m.lat, m.lon) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Icon(Icons.Default.Place, null, Modifier.size(16.dp)); Text("Ver en el mapa")
            }
        }
    }
}

/**
 * «Necesito ayuda»: se confirma, sale a todos con mi posición y, si en 10 s no ha salido por
 * internet, se ofrece mandarlo por SMS al teléfono de SOS de la montería (la app de mensajes con el
 * texto hecho: sin permiso de enviar SMS) o llamar al 112. El SMS pasa con cobertura de voz aunque no
 * haya datos.
 */
@Composable
fun AyudaDialogo(e: EstadoMonteria, onCerrar: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fase by remember { mutableStateOf("confirmar") }
    val pos = remember { miPosicionReciente() }
    val sos = e.monteria.sos ?: Prefs(context).sos(e.monteria.id)
    val texto = buildString {
        append("MONTERÍA «${e.monteria.nombre}»: ${e.yo?.nombre ?: "?"} NECESITA AYUDA")
        e.textoPuesto(e.puestoDe(e.yo))?.let { append(" (${it})") }
        if (pos != null) append(". Posición: %.5f, %.5f https://maps.google.com/?q=%.5f,%.5f".format(java.util.Locale.ROOT, pos.first, pos.second, pos.first, pos.second))
        else append(". Sin posición del GPS")
    }
    // Sin app de mensajes o de teléfono (raro, pero pasa en tabletas), que no se caiga: se dice.
    fun abrir(i: Intent, falta: String) = runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { android.widget.Toast.makeText(context, falta, android.widget.Toast.LENGTH_LONG).show() }
    fun sms() = abrir(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$sos")).putExtra("sms_body", texto), "Este móvil no tiene app de mensajes")
    fun llamar112() = abrir(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")), "Este móvil no puede llamar: marca el 112 desde otro")
    AlertDialog(
        onDismissRequest = { if (fase != "enviando") onCerrar() },
        icon = { Icon(Icons.Default.Sos, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(when (fase) { "enviado" -> "Aviso enviado"; "fallo" -> "No ha salido por internet"; else -> "¿Pedir ayuda?" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (fase) {
                    "confirmar" -> Text("Llega a todos los de la montería, con sonido, y con tu posición" +
                        (if (pos == null) " (ahora no hay posición del GPS)." else "."))
                    "enviando" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)); Text("Enviando…")
                    }
                    "enviado" -> Text("Les ha llegado a todos. Si es grave, llama también al 112.")
                    else -> Text("Se seguirá intentando solo. " + if (sos != null) "Mientras, puedes mandarlo por SMS al teléfono de la montería ($sos): sale aunque no haya datos." +
                        " Si es grave, llama al 112." else "La montería no tiene teléfono de SOS. Si es grave, llama al 112.")
                }
            }
        },
        confirmButton = {
            when (fase) {
                "confirmar" -> TextButton({
                    fase = "enviando"
                    val yo = e.yo ?: return@TextButton
                    scope.launch {
                        // Queda en la cola antes de intentarlo: aunque aquí se dé por perdido a los 10 s
                        // (y se ofrezca el SMS), se seguirá reintentando y llegará al volver la red.
                        fase = runCatching {
                            withTimeout(10_000) { Salida.mensaje(e.monteria.id, yo.id, null, null, "ayuda", pos?.first, pos?.second) }
                        }.fold({ "enviado" }, { "fallo" })
                    }
                }) { Text("Pedir ayuda", color = MaterialTheme.colorScheme.error) }
                "fallo" -> Column(horizontalAlignment = Alignment.End) {
                    if (sos != null) TextButton({ sms() }) { Text("Mandar SMS") }
                    TextButton({ llamar112() }) { Text("Llamar al 112") }
                    TextButton(onCerrar) { Text("Cerrar") }
                }
                "enviado" -> Column(horizontalAlignment = Alignment.End) {
                    TextButton({ llamar112() }) { Text("Llamar al 112") }
                    TextButton(onCerrar) { Text("Cerrar") }
                }
                else -> {}
            }
        },
        dismissButton = { if (fase == "confirmar") TextButton(onCerrar) { Text("Cancelar") } },
    )
}
