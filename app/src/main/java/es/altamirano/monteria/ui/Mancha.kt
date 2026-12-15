package es.altamirano.monteria.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import es.altamirano.monteria.core.Armada
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Geo
import es.altamirano.monteria.core.Marca
import es.altamirano.monteria.core.Roles
import es.altamirano.monteria.data.Gps
import es.altamirano.monteria.data.Mapas
import es.altamirano.monteria.data.Nube
import es.altamirano.monteria.map.Capa
import es.altamirano.monteria.map.Colores
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Los colores que se ofrecen para las armadas (los de los roles quedan fuera: morado, azul, verde). */
internal val COLORES_ARMADA = listOf("#E65100", "#C62828", "#AD1457", "#F9A825", "#6D4C41", "#00838F", "#37474F", "#558B2F")

internal fun punto(lat: Double, lon: Double) = buildJsonObject {
    put("type", "Point"); putJsonArray("coordinates") { add(lon); add(lat) }
}

internal fun linea(puntos: List<Pair<Double, Double>>, cerrar: Boolean) = buildJsonObject {
    put("type", "LineString")
    put("coordinates", buildJsonArray {
        (if (cerrar && puntos.size >= 3) puntos + puntos.first() else puntos).forEach { (lat, lon) ->
            add(buildJsonArray { add(lon); add(lat) })
        }
    })
}

/** El número que toca para un puesto nuevo. */
internal fun EstadoMonteria.siguienteNumero() = (marcas.values.filter { it.tipo == "puesto" }.mapNotNull { it.numero }.maxOrNull() ?: 0) + 1

/** Al mantener pulsado el mapa: qué poner ahí. */
@Composable
fun AnadirDialogo(e: EstadoMonteria, lat: Double, lon: Double, armadaPorDefecto: String?,
                  ejecutar: (suspend () -> Unit) -> Unit, onLinde: () -> Unit, onCerrar: () -> Unit) {
    var armada by remember { mutableStateOf(armadaPorDefecto ?: e.armadas.values.minByOrNull { it.orden }?.id) }
    val numero = e.siguienteNumero()
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Añadir aquí") },
        text = {
            Column {
                if (e.armadas.isEmpty()) Text("Aún no hay armadas: el puesto quedará sin armada hasta que lo asignes (en «Mancha»).",
                    style = MaterialTheme.typography.bodySmall)
                else {
                    Text("Armada del puesto:", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        e.armadas.values.sortedBy { it.orden }.forEach { a ->
                            androidx.compose.material3.FilterChip(armada == a.id, { armada = a.id }, { Text(a.nombre) },
                                leadingIcon = { Punto(a.color) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton({ onCerrar(); ejecutar { Nube.crearMarca(e.monteria.id, "puesto", punto(lat, lon), numero, armada) } }) {
                    Text("Puesto $numero")
                }
                TextButton({ onCerrar(); ejecutar { Nube.crearMarca(e.monteria.id, "reunion", punto(lat, lon), nombre = "Reunión") } }) {
                    Text("Punto de reunión")
                }
                TextButton({ onCerrar(); onLinde() }) { Text("Empezar una linde aquí") }
                TextButton(onCerrar) { Text("Cancelar") }
            }
        },
    )
}

@Composable
internal fun Punto(color: String, tam: Int = 12) =
    Box(Modifier.size(tam.dp).clip(CircleShape).background(Color(Colores.argb(color))))

/** Un puesto tocado en el mapa: quién está, a qué distancia y, para quien edita, cambiarlo. */
@Composable
fun PuestoDialogo(e: EstadoMonteria, m: Marca, ejecutar: (suspend () -> Unit) -> Unit,
                  onMover: () -> Unit, onCerrar: () -> Unit) {
    val ocupantes = e.ocupantes(m.id)
    val editor = e.editor() && (e.organizador() || e.armadaDe(m)?.postores?.contains(e.yo?.n) == true || m.armada == null)
    var numero by remember(m.id) { mutableStateOf(m.numero?.toString() ?: "") }
    var borrar by remember { mutableStateOf(false) }
    var asignar by remember { mutableStateOf(false) }
    val yo = Gps.posicion.collectAsState().value
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (m.tipo == "reunion") "Punto de reunión" else (e.textoPuesto(m) ?: "Puesto").replaceFirstChar { it.uppercase() }) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val p = m.punto
                if (p != null && yo != null) {
                    val d = Geo.distancia(yo.latitude, yo.longitude, p.first, p.second)
                    Text("A ${Geo.texto(d)} al ${Geo.puntoCardinal(Geo.rumbo(yo.latitude, yo.longitude, p.first, p.second))} de ti",
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (m.tipo == "puesto") {
                    val postores = e.armadaDe(m)?.postores?.mapNotNull { e.participantes[it]?.nombre }.orEmpty()
                    if (postores.isNotEmpty()) Text("Postor: " + postores.joinToString(), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.size(8.dp))
                    Text(if (ocupantes.isEmpty()) "Libre" else ocupantes.joinToString { it.nombre + if (it.fijo) " (fijo)" else "" },
                        fontWeight = FontWeight.Bold)
                }
                if (editor) {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    if (m.tipo == "puesto") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(numero, { numero = it.filter(Char::isDigit).take(4) }, Modifier.width(110.dp),
                                label = { Text("Número") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            TextButton({ numero.toIntOrNull()?.let { n -> ejecutar { Nube.cambiarMarca(m.id, buildJsonObject { put("numero", n) }) } } },
                                enabled = numero.toIntOrNull() != null && numero.toIntOrNull() != m.numero) { Text("Cambiar") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(m.plazas > 1, { ejecutar { Nube.cambiarMarca(m.id, buildJsonObject { put("plazas", if (it) 2 else 1) }) } })
                            Spacer(Modifier.width(8.dp)); Text("Doblado (dos cazadores)")
                        }
                        Spacer(Modifier.size(8.dp))
                        Text("Armada", style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val elegibles = if (e.organizador()) e.armadas.values else e.armadas.values.filter { e.yo?.n in it.postores }
                            elegibles.sortedBy { it.orden }.forEach { a ->
                                androidx.compose.material3.FilterChip(m.armada == a.n, {
                                    ejecutar { Nube.cambiarMarca(m.id, buildJsonObject { put("armada_id", a.id) }) }
                                }, { Text(a.nombre) }, leadingIcon = { Punto(a.color) })
                            }
                        }
                        TextButton({ asignar = true }) { Text("Poner a alguien en este puesto") }
                    }
                    TextButton({ onCerrar(); onMover() }) { Text("Moverlo (toca el sitio nuevo en el mapa)") }
                    TextButton({ borrar = true }) { Text("Borrar", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(onCerrar) { Text("Cerrar") } },
    )
    if (borrar) AlertDialog(
        onDismissRequest = { borrar = false },
        title = { Text("¿Borrar ${if (m.tipo == "reunion") "el punto de reunión" else "el puesto ${m.numero ?: ""}"}?") },
        text = { if (ocupantes.isNotEmpty()) Text("${ocupantes.joinToString { it.nombre }} se quedará sin puesto.") },
        confirmButton = { TextButton({ borrar = false; onCerrar(); ejecutar { Nube.borrarMarca(m.id) } }) { Text("Borrar") } },
        dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } },
    )
    if (asignar) {
        val candidatos = e.participantes.values.filter { it.rol == Roles.CAZADOR || it.puesto == m.id }.sortedBy { it.nombre }
        AlertDialog(
            onDismissRequest = { asignar = false },
            title = { Text("¿Quién va en el puesto ${m.numero ?: ""}?") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(candidatos.size) { i ->
                        val c = candidatos[i]
                        Row(Modifier.fillMaxWidth().clickable {
                            asignar = false; ejecutar { Nube.asignarPuesto(c.id, m.id) }
                        }.padding(vertical = 10.dp)) {
                            Text(c.nombre, Modifier.weight(1f))
                            Text(e.textoPuesto(e.puestoDe(c)) ?: "sin puesto", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ asignar = false }) { Text("Cancelar") } },
        )
    }
}

/**
 * «Mancha»: las armadas con sus postores y sus puestos, el sorteo (organizador, antes de empezar),
 * sacar papeleta (cazador sin puesto) y descargar el mapa para el monte.
 */
@Composable
fun ManchaHoja(e: EstadoMonteria, ejecutar: (suspend () -> Unit) -> Unit, onCerrar: () -> Unit) {
    var editando by remember { mutableStateOf<Armada?>(null) }
    var nueva by remember { mutableStateOf(false) }
    var repetir by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onCerrar) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Mancha", style = MaterialTheme.typography.titleLarge)
            if (e.editor()) Text("Mantén pulsado el mapa para poner un puesto, el punto de reunión o una linde; toca un puesto para cambiarlo.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // ---- Sorteo ----
            val preparada = e.monteria.estado == Estado.PREPARADA
            if (preparada && e.organizador()) {
                Text("Sorteo de puestos", fontWeight = FontWeight.Bold)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("boton" to "De una vez", "papeleta" to "Sacan papeleta").forEachIndexed { i, (modo, texto) ->
                        SegmentedButton(e.monteria.sorteoModo == modo, {
                            ejecutar { Nube.prepararSorteo(e.monteria.id, modo, false) }
                        }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(texto) }
                    }
                }
                val sinPuesto = e.participantes.values.count { it.rol == Roles.CAZADOR && it.puesto == null }
                val libres = e.marcas.values.filter { it.tipo == "puesto" }.sumOf { m -> (m.plazas - e.ocupantes(m.id).size).coerceAtLeast(0) }
                Text("$sinPuesto cazadores sin puesto · $libres plazas libres · los fijos no entran",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (e.monteria.sorteoModo == "boton") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ ejecutar { Nube.sortear(e.monteria.id, false) } }, enabled = sinPuesto > 0 && libres > 0) {
                        Icon(Icons.Default.Casino, null); Spacer(Modifier.width(6.dp)); Text("Sortear")
                    }
                    OutlinedButton({ repetir = true }) { Text("Repetir el sorteo") }
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(e.monteria.sorteoAbierto, { ejecutar { Nube.prepararSorteo(e.monteria.id, "papeleta", it) } })
                    Spacer(Modifier.width(8.dp))
                    Text(if (e.monteria.sorteoAbierto) "Abierto: cada cazador saca su puesto en su móvil" else "Abrir el sorteo")
                }
                HorizontalDivider()
            }

            // ---- Armadas ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Armadas", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (e.editor()) TextButton({ nueva = true }) { Icon(Icons.Default.Add, null); Text("Nueva") }
            }
            if (e.armadas.isEmpty()) Text("Ninguna todavía.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            e.armadas.values.sortedWith(compareBy({ it.orden }, { it.n })).forEach { a ->
                val puestos = e.marcas.values.filter { it.tipo == "puesto" && it.armada == a.n }.sortedBy { it.numero ?: 9999 }
                Column(Modifier.fillMaxWidth().border(1.dp, Color(Colores.argb(a.color)).copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                    .padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Punto(a.color, 16); Spacer(Modifier.width(8.dp))
                        Text(a.nombre, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (e.editor()) IconButton({ editando = a }) { Icon(Icons.Default.Edit, "Cambiar la armada") }
                    }
                    val postores = a.postores.mapNotNull { e.participantes[it]?.nombre }
                    Text(if (postores.isEmpty()) "Sin postor (la montería no puede empezar)" else "Postor: " + postores.joinToString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (postores.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    puestos.forEach { m ->
                        Text("${m.numero ?: m.nombre ?: "?"}${if (m.plazas > 1) " (doblado)" else ""}: " +
                            e.ocupantes(m.id).joinToString { it.nombre + if (it.fijo) " (fijo)" else "" }.ifEmpty { "libre" },
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (puestos.isEmpty()) Text("Sin puestos", style = MaterialTheme.typography.bodySmall)
                }
            }
            val sueltos = e.marcas.values.filter { it.tipo == "puesto" && it.armada == null }
            if (sueltos.isNotEmpty()) Text("Puestos sin armada: " + sueltos.joinToString { (it.numero ?: "?").toString() } +
                " (tócalos en el mapa para darles armada)", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            DescargaMapa(e)
        }
    }
    if (repetir) AlertDialog(
        onDismissRequest = { repetir = false },
        title = { Text("¿Repetir el sorteo?") },
        text = { Text("Se quitan los puestos que no son fijos y se vuelven a sortear. Queda anotado en el chat.") },
        confirmButton = { TextButton({ repetir = false; ejecutar { Nube.sortear(e.monteria.id, true) } }) { Text("Repetir") } },
        dismissButton = { TextButton({ repetir = false }) { Text("Cancelar") } },
    )
    if (nueva) ArmadaDialogo(e, null, ejecutar) { nueva = false }
    editando?.let { a -> ArmadaDialogo(e, e.armadas[a.n] ?: a, ejecutar) { editando = null } }
}

/** Nombre, color y postores de una armada (nueva si `a` es null). */
@Composable
private fun ArmadaDialogo(e: EstadoMonteria, a: Armada?, ejecutar: (suspend () -> Unit) -> Unit, onCerrar: () -> Unit) {
    var nombre by remember { mutableStateOf(a?.nombre ?: "Armada ${e.armadas.size + 1}") }
    var color by remember { mutableStateOf(a?.color ?: COLORES_ARMADA[e.armadas.size % COLORES_ARMADA.size]) }
    var borrar by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (a == null) "Nueva armada" else a.nombre) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(nombre, { nombre = it.take(60) }, label = { Text("Nombre") }, singleLine = true)
                Spacer(Modifier.size(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLORES_ARMADA.forEach { c ->
                        Box(Modifier.size(32.dp).clip(CircleShape).background(Color(Colores.argb(c)))
                            .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            .clickable { color = c })
                    }
                }
                if (a != null && e.organizador()) {
                    Spacer(Modifier.size(12.dp))
                    Text("Postores", fontWeight = FontWeight.Bold)
                    val posibles = e.participantes.values.filter { it.rol == Roles.POSTOR || it.rol == Roles.ORGANIZADOR }.sortedBy { it.nombre }
                    if (posibles.isEmpty()) Text("Nadie es postor aún: cámbiale el rol a alguien en «Gente».",
                        style = MaterialTheme.typography.bodySmall)
                    posibles.forEach { p ->
                        val lleva = p.n in a.postores
                        Row(Modifier.fillMaxWidth().clickable { ejecutar { Nube.nombrarPostor(a.id, p.id, !lleva) } },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(lleva, { ejecutar { Nube.nombrarPostor(a.id, p.id, it) } })
                            Text(p.nombre)
                        }
                    }
                }
                if (a != null) TextButton({ borrar = true }) { Text("Borrar la armada", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                onCerrar()
                if (a == null) ejecutar { Nube.crearArmada(e.monteria.id, nombre.trim(), color) }
                else if (nombre.trim() != a.nombre || color != a.color) ejecutar { Nube.cambiarArmada(a.id, nombre.trim(), color) }
            }, enabled = nombre.isNotBlank()) { Text(if (a == null) "Crear" else "Guardar") }
        },
        dismissButton = { TextButton(onCerrar) { Text("Cancelar") } },
    )
    if (borrar && a != null) AlertDialog(
        onDismissRequest = { borrar = false },
        title = { Text("¿Borrar ${a.nombre}?") },
        text = { Text("Sus puestos se quedan sin armada (no se borran).") },
        confirmButton = { TextButton({ borrar = false; onCerrar(); ejecutar { Nube.borrarArmada(a.id) } }) { Text("Borrar") } },
        dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } },
    )
}

/** Bajar el mapa de la mancha para el monte (mejor con wifi). */
@Composable
private fun DescargaMapa(e: EstadoMonteria) {
    val context = LocalContext.current
    val descarga by Mapas.descarga.collectAsState()
    val caja = remember(e.marcas, e.posiciones.keys) { Mapas.caja(e) }
    Text("Mapa sin cobertura", fontWeight = FontWeight.Bold)
    if (caja == null) {
        Text("Pon primero algún puesto: se baja la zona de la mancha con 1,5 km alrededor.", style = MaterialTheme.typography.bodySmall)
        return
    }
    Text("En el monte puede no haber datos: baja antes el mapa de la zona, mejor con wifi.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Capa.entries.forEach { capa ->
        val (_, bytes) = Mapas.estimar(caja, capa)
        val d = descarga?.takeIf { it.capa == capa }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${capa.nombre} · unos ${bytes / 1_048_576 + 1} MB")
                when {
                    d?.error != null -> Text("Error: ${d.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    d?.terminada == true -> Text("Descargado (${d.bytes / 1_048_576} MB)", style = MaterialTheme.typography.bodySmall)
                    d != null -> LinearProgressIndicator({ if (d.total > 0) d.hechas.toFloat() / d.total else 0f }, Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            FilledTonalButton({ Mapas.bajar(context, e.monteria.id, caja, capa) }, enabled = d == null || d.terminada || d.error != null) {
                Icon(Icons.Default.CloudDownload, "Descargar ${capa.nombre}")
            }
        }
    }
}
