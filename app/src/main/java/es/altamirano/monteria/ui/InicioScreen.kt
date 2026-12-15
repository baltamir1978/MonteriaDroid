package es.altamirano.monteria.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Forest
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import es.altamirano.common.ui.Header
import es.altamirano.common.ui.TonalCard
import es.altamirano.monteria.core.Codigo
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.data.Nube
import es.altamirano.monteria.data.Prefs
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Mis monterías, crear una y unirme a otra (con su código o su QR). */
@Composable
fun InicioScreen(onAbrir: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val avisos = remember { SnackbarHostState() }
    var nombre by remember { mutableStateOf(prefs.nombre) }
    var lista by remember { mutableStateOf<List<JsonObject>?>(null) }
    var cargando by remember { mutableStateOf(true) }
    var crear by remember { mutableStateOf(false) }
    var unirme by remember { mutableStateOf(false) }
    var codigoLeido by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }

    fun recargar() {
        cargando = true
        scope.launch {
            runCatching { Nube.misMonterias() }
                .onSuccess { lista = it }
                .onFailure { avisos.showSnackbar(Nube.explicar(it)) }
            cargando = false
        }
    }
    LaunchedEffect(Unit) { recargar() }

    val escanear = rememberLauncherForActivityResult(ScanContract()) { r ->
        val c = Codigo.de(r.contents)
        if (c != null) { codigoLeido = c; unirme = true }
        else if (r.contents != null) scope.launch { avisos.showSnackbar("Ese QR no es de una montería") }
    }

    Scaffold(snackbarHost = { SnackbarHost(avisos) }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
            item { Header("Montería", if (nombre.isBlank()) null else "Hola, $nombre", Icons.Default.Forest) }
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button({ crear = true }, Modifier.weight(1f), enabled = !ocupado) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Crear")
                    }
                    FilledTonalButton({ codigoLeido = ""; unirme = true }, Modifier.weight(1f), enabled = !ocupado) {
                        Icon(Icons.Default.GroupAdd, null); Spacer(Modifier.width(8.dp)); Text("Unirme")
                    }
                    FilledTonalButton({
                        escanear.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Apunta al QR de la montería").setBeepEnabled(false).setOrientationLocked(false))
                    }, enabled = !ocupado) { Icon(Icons.Default.QrCodeScanner, "Leer QR") }
                }
            }
            item {
                Text("Mis monterías", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            val l = lista
            when {
                l == null && cargando -> item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() } }
                l.isNullOrEmpty() -> item {
                    Text(if (l == null) "Sin conexión: no se pueden cargar." else "Aún no estás en ninguna. Crea una o únete con el código o el QR que te pase el organizador.",
                        Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> items(l, key = { it["id"]!!.jsonPrimitive.content }) { m ->
                    val estado = Estado.de(m["estado"]?.jsonPrimitive?.content)
                    TonalCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
                        .clickable { onAbrir(m["id"]!!.jsonPrimitive.content) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(m["nombre"]?.jsonPrimitive?.content ?: "", style = MaterialTheme.typography.titleMedium)
                            Text("${fecha(m["fecha"]?.jsonPrimitive?.content)} · ${estado.texto} · ${m["codigo"]?.jsonPrimitive?.content}",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    // Sin nombre no se puede crear ni unirse: se pide una vez.
    if ((crear || unirme) && nombre.isBlank()) {
        PedirNombre(onListo = { prefs.nombre = it; nombre = prefs.nombre }, onCancelar = { crear = false; unirme = false })
    } else if (crear) {
        CrearDialogo(ocupado, onCrear = { n, f ->
            ocupado = true
            scope.launch {
                runCatching { Nube.crear(n, nombre, f) }
                    .onSuccess { crear = false; onAbrir(it) }
                    .onFailure { avisos.showSnackbar(Nube.explicar(it)) }
                ocupado = false
            }
        }, onCancelar = { crear = false })
    } else if (unirme) {
        UnirmeDialogo(codigoLeido, ocupado, onUnirme = { c ->
            ocupado = true
            scope.launch {
                runCatching { Nube.unirse(c, nombre) }
                    .onSuccess { unirme = false; onAbrir(it) }
                    .onFailure { avisos.showSnackbar(Nube.explicar(it)) }
                ocupado = false
            }
        }, onCancelar = { unirme = false })
    }
}

private fun fecha(iso: String?): String = runCatching {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.forLanguageTag("es-ES")))
}.getOrDefault(iso ?: "")

@Composable
private fun PedirNombre(onListo: (String) -> Unit, onCancelar: () -> Unit) {
    var texto by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("¿Cómo te llamas?") },
        text = {
            Column {
                Text("Es el nombre que verán los demás en el mapa y en el chat.")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(texto, { texto = it.take(40) }, singleLine = true, label = { Text("Nombre") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            }
        },
        confirmButton = { TextButton({ onListo(texto) }, enabled = texto.isNotBlank()) { Text("Seguir") } },
        dismissButton = { TextButton(onCancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun CrearDialogo(ocupado: Boolean, onCrear: (String, String) -> Unit, onCancelar: () -> Unit) {
    var nombre by remember { mutableStateOf("") }
    var fecha by remember { mutableStateOf(LocalDate.now().toString()) }
    val fechaOk = runCatching { LocalDate.parse(fecha) }.isSuccess
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("Nueva montería") },
        text = {
            Column {
                OutlinedTextField(nombre, { nombre = it.take(80) }, singleLine = true, label = { Text("Nombre") },
                    placeholder = { Text("La Solana, 20 de diciembre") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(fecha, { fecha = it.take(10) }, singleLine = true, label = { Text("Fecha (aaaa-mm-dd)") },
                    isError = !fechaOk)
                Spacer(Modifier.height(8.dp))
                Text("Serás el organizador. Después invitas a los demás con el código o el QR.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({ onCrear(nombre.trim(), fecha) }, enabled = !ocupado && nombre.isNotBlank() && fechaOk) { Text("Crear") }
        },
        dismissButton = { TextButton(onCancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun UnirmeDialogo(inicial: String, ocupado: Boolean, onUnirme: (String) -> Unit, onCancelar: () -> Unit) {
    var texto by remember { mutableStateOf(inicial) }
    val codigo = Codigo.de(texto)
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("Unirme a una montería") },
        text = {
            OutlinedTextField(texto, { texto = it.take(12) }, singleLine = true, label = { Text("Código de 6 letras") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
        },
        confirmButton = { TextButton({ codigo?.let(onUnirme) }, enabled = !ocupado && codigo != null) { Text("Entrar") } },
        dismissButton = { TextButton(onCancelar) { Text("Cancelar") } },
    )
}
