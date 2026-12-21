package es.altamirano.monteria.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Roles
import es.altamirano.monteria.data.Nube

/**
 * Quién ve la posición de quién (sólo el organizador): una fila por rol con los roles que ve. Lo
 * aplica el servidor (el móvil de quien no debe ver a alguien ni recibe su posición). Además, cada
 * cazador ve siempre a los postores de su armada, y cada uno a sí mismo.
 */
@Composable
private fun Visibilidad(e: EstadoMonteria, ejecutar: (suspend () -> Unit) -> Unit) {
    Text("Quién ve a quién en el mapa", fontWeight = FontWeight.Bold)
    Text("Toca para cambiarlo. Los avisos y el chat general llegan a todos igualmente.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Roles.SERIE.forEach { q ->
        Text("${Roles.nombre(q)}${if (q.endsWith("r")) "es" else "s"} ven a:", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Roles.SERIE.forEach { v ->
                val si = (q to v) in e.visibilidad
                FilterChip(si, { ejecutar { Nube.cambiarVisibilidad(e.monteria.id, q, v, !si) } },
                    { Text(Roles.nombre(v) + if (v.endsWith("r")) "es" else "s") })
            }
        }
    }
    TextButton({ ejecutar { Nube.guardarVisibilidadComoMia(e.monteria.id) } }) {
        Text("Usar esta tabla en mis próximas monterías")
    }
}

/** La montería: invitar, empezar y terminar, teléfono de SOS, quién ve a quién y salirse. */
@Composable
fun MonteriaHoja(e: EstadoMonteria, ejecutar: (suspend () -> Unit) -> Unit, onQr: () -> Unit,
                 onSalida: () -> Unit, onCerrar: () -> Unit) {
    var confirmar by remember { mutableStateOf<Estado?>(null) }
    var salir by remember { mutableStateOf(false) }
    var telefono by remember(e.monteria.sos) { mutableStateOf(e.monteria.sos ?: "") }
    ModalBottomSheet(onDismissRequest = onCerrar) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(e.monteria.nombre, style = MaterialTheme.typography.titleLarge)
            Text("${e.monteria.fecha} · ${e.monteria.estado.texto} · código ${e.monteria.codigo}",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val unicoOrganizador = e.miRol == Roles.ORGANIZADOR && e.participantes.values.count { it.rol == Roles.ORGANIZADOR } == 1
            val abierta = e.monteria.estado != Estado.TERMINADA
            if (e.monteria.entradaAbierta || !abierta) {
                FilledTonalButton(onQr) { Icon(Icons.Default.QrCode2, null); Spacer(Modifier.width(8.dp)); Text("Invitar (QR y código)") }
            } else Text("La entrada está cerrada: el código no deja entrar a nadie nuevo.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (e.organizador() && abierta) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Entrada abierta", fontWeight = FontWeight.Bold)
                        Text("Cuando estéis todos, ciérrala: nadie más podrá entrar con el código.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(e.monteria.entradaAbierta, { ejecutar { Nube.cambiarEntrada(e.monteria.id, it) } })
                }
                if (unicoOrganizador && e.participantes.size > 1) Text(
                    "Eres el único organizador: si te quedas sin móvil o sin cobertura nadie puede empezar ni terminar la montería. Nombra a otro en «Gente».",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }

            if (e.organizador()) {
                HorizontalDivider()
                when (e.monteria.estado) {
                    Estado.PREPARADA -> {
                        val sinPostor = e.marcas.values.count { m -> m.tipo == "puesto" && e.armadaDe(m)?.postores.isNullOrEmpty() }
                        if (sinPostor > 0) Text("Hay $sinPostor puestos sin armada o sin postor: arréglalo en «Mancha» antes de empezar.",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        Button({ confirmar = Estado.EN_CURSO }, enabled = sinPostor == 0) {
                            Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Empezar la montería")
                        }
                    }
                    Estado.EN_CURSO -> Button({ confirmar = Estado.TERMINADA },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)) {
                        Icon(Icons.Default.Flag, null); Spacer(Modifier.width(8.dp)); Text("Terminar la montería")
                    }
                    Estado.TERMINADA -> Text("Terminada: se puede repasar 30 días y después se borra sola.")
                }
                if (e.monteria.estado != Estado.TERMINADA) {
                    HorizontalDivider()
                    Text("Teléfono de SOS", fontWeight = FontWeight.Bold)
                    Text("Si «Necesito ayuda» no sale por internet, el móvil ofrece mandarlo por SMS a este teléfono (el tuyo o el de quien se quede en el coche).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        OutlinedTextField(telefono, { telefono = it.filter { c -> c.isDigit() || c in "+ " }.take(20) }, Modifier.weight(1f),
                            label = { Text("+34 600 000 000") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        TextButton({ ejecutar { Nube.cambiarTelefonoSos(e.monteria.id, telefono.ifBlank { null }) } },
                            enabled = telefono.filter { it.isDigit() } != (e.monteria.sos ?: "").filter { it.isDigit() }) { Text("Guardar") }
                    }
                }
            }

            if (e.organizador() && e.monteria.estado != Estado.TERMINADA) {
                HorizontalDivider()
                Visibilidad(e, ejecutar)
            }

            HorizontalDivider()
            val gastados = es.altamirano.monteria.data.Datos.gastados(LocalContext.current, e.monteria.id)
            if (gastados != null) Text("Datos gastados desde que empezaste a compartir: " +
                if (gastados < 1_048_576) "${gastados / 1024} KB" else String.format(java.util.Locale.forLanguageTag("es-ES"), "%.1f MB", gastados / 1_048_576.0),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val sinEnviar = es.altamirano.monteria.data.Salida.posiciones.collectAsState().value[e.monteria.id].orEmpty().size +
                es.altamirano.monteria.data.Salida.mensajes.collectAsState().value.count { it.monteria == e.monteria.id }
            if (sinEnviar > 0) Text("$sinEnviar cosas sin enviar por falta de cobertura: saldrán solas al volver la red.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (!unicoOrganizador) TextButton({ salir = true }) { Text("Salirme de esta montería", color = MaterialTheme.colorScheme.error) }
        }
    }
    confirmar?.let { nuevo ->
        AlertDialog(
            onDismissRequest = { confirmar = null },
            title = { Text(if (nuevo == Estado.EN_CURSO) "¿Empezar la montería?" else "¿Terminar la montería?") },
            text = { Text(if (nuevo == Estado.EN_CURSO) "Todos empezarán a compartir su posición. Después ya no se puede sortear." else "Se deja de compartir la posición. Podréis repasarla durante 30 días.") },
            confirmButton = { TextButton({ confirmar = null; ejecutar { Nube.cambiarEstado(e.monteria.id, nuevo.clave) } }) {
                Text(if (nuevo == Estado.EN_CURSO) "Empezar" else "Terminar") } },
            dismissButton = { TextButton({ confirmar = null }) { Text("Cancelar") } },
        )
    }
    if (salir) AlertDialog(
        onDismissRequest = { salir = false },
        title = { Text("¿Salirte de la montería?") },
        text = { Text("Dejas de estar en ella. Puedes volver a entrar con el código.") },
        confirmButton = { TextButton({
            salir = false
            val yo = e.yo ?: return@TextButton
            ejecutar { Nube.quitarParticipante(yo.id); onSalida() }
        }) { Text("Salirme") } },
        dismissButton = { TextButton({ salir = false }) { Text("Cancelar") } },
    )
}
