package es.altamirano.monteria.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.core.EstadoMonteria
import es.altamirano.monteria.core.Marca
import es.altamirano.monteria.core.Participante
import es.altamirano.monteria.core.Roles
import es.altamirano.monteria.data.Nube
import es.altamirano.monteria.map.Capas
import es.altamirano.monteria.map.Colores

/** Lo que puede hacer quien mira con la mancha y la gente. */
internal fun EstadoMonteria.editor() = monteria.estado != Estado.TERMINADA && (miRol == Roles.ORGANIZADOR || miRol == Roles.POSTOR)
internal fun EstadoMonteria.organizador() = miRol == Roles.ORGANIZADOR

/** «puesto 3 (Armada del Collado)». */
internal fun EstadoMonteria.textoPuesto(m: Marca?): String? = m?.let {
    "puesto ${it.numero ?: it.nombre ?: "?"}" + (armadaDe(it)?.let { a -> " (${a.nombre})" } ?: "")
}

/** Los puestos en los que quien mira puede colocar gente: todos (organizador) o los de sus armadas (postor). */
internal fun EstadoMonteria.puestosColocables(): List<Marca> {
    val todos = marcas.values.filter { it.tipo == "puesto" }.sortedWith(compareBy({ it.numero ?: 9999 }, { it.nombre }))
    val yo = yo ?: return emptyList()
    return if (organizador()) todos else todos.filter { p -> armadaDe(p)?.postores?.contains(yo.n) == true }
}

internal fun EstadoMonteria.ocupantes(puesto: String) = participantes.values.filter { it.puesto == puesto }

@Composable
fun GenteHoja(e: EstadoMonteria, ahora: Long, ejecutar: (suspend () -> Unit) -> Unit, onCerrar: () -> Unit) {
    var elegido by remember { mutableStateOf<Participante?>(null) }
    ModalBottomSheet(onDismissRequest = onCerrar) {
        val orden = Roles.SERIE
        val gente = e.participantes.values.sortedWith(compareBy({ orden.indexOf(it.rol).let { i -> if (i < 0) 99 else i } }, { it.nombre }))
        Text("Gente (${gente.size})", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        if (e.editor()) Text("Toca a alguien para cambiar su rol o su puesto.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(gente, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().clickable(enabled = e.editor()) { elegido = p }
                    .padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(Colores.argb(Colores.de(e, p)))))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.nombre + if (p.id == e.yo?.id) " (tú)" else "", style = MaterialTheme.typography.bodyLarge)
                        val armadas = e.armadas.values.filter { p.n in it.postores }.joinToString { it.nombre }
                        Text(listOfNotNull(Roles.nombre(p.rol), e.textoPuesto(e.puestoDe(p)), if (p.fijo) "fijo" else null,
                            armadas.takeIf { it.isNotEmpty() }?.let { "lleva: $it" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val pos = e.posiciones[p.n]
                    if (pos != null && e.veo(p)) Text(hace(ahora - pos.t), style = MaterialTheme.typography.bodySmall,
                        color = if (ahora - pos.t > Capas.VIEJO_S) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    elegido?.let { p -> PersonaDialogo(e, e.participantes[p.n] ?: p, ejecutar) { elegido = null } }
}

/** Rol, puesto (fijo o no) y echar de la montería. */
@Composable
private fun PersonaDialogo(e: EstadoMonteria, p: Participante, ejecutar: (suspend () -> Unit) -> Unit, onCerrar: () -> Unit) {
    var fijo by remember(p.id) { mutableStateOf(p.fijo) }
    var echar by remember { mutableStateOf(false) }
    val puestos = e.puestosColocables()
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(p.nombre) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("Rol", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Roles.SERIE.forEach { r ->
                        // Organizadores y postores los hace el organizador.
                        val puede = e.organizador() || (r !in listOf(Roles.ORGANIZADOR, Roles.POSTOR) &&
                            p.rol !in listOf(Roles.ORGANIZADOR, Roles.POSTOR))
                        FilterChip(selected = p.rol == r, enabled = puede && p.rol != r,
                            onClick = { ejecutar { Nube.asignarRol(p.id, r) } }, label = { Text(Roles.nombre(r)) })
                    }
                }
                if (puestos.isNotEmpty()) {
                    Spacer(Modifier.size(12.dp))
                    Text("Puesto", fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(fijo, { fijo = it; p.puesto?.let { pu -> ejecutar { Nube.asignarPuesto(p.id, pu, it) } } })
                        Text("Fijo (el sorteo no lo toca)")
                    }
                    Row(Modifier.fillMaxWidth().clickable { ejecutar { Nube.asignarPuesto(p.id, null) } },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(p.puesto == null, { ejecutar { Nube.asignarPuesto(p.id, null) } })
                        Text("Sin puesto")
                    }
                    puestos.forEach { m ->
                        val otros = e.ocupantes(m.id).filter { it.id != p.id }
                        Row(Modifier.fillMaxWidth().clickable { ejecutar { Nube.asignarPuesto(p.id, m.id, fijo) } },
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(p.puesto == m.id, { ejecutar { Nube.asignarPuesto(p.id, m.id, fijo) } })
                            Column {
                                Text(e.textoPuesto(m)!!.replaceFirstChar { it.uppercase() } + if (m.plazas > 1) " · doblado" else "")
                                if (otros.isNotEmpty()) Text("ahora: " + otros.joinToString { it.nombre } +
                                    if (otros.size >= m.plazas) " (se intercambian)" else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (e.organizador() && p.id != e.yo?.id) {
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    TextButton({ echar = true }) { Text("Quitar de la montería", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(onCerrar) { Text("Cerrar") } },
    )
    if (echar) AlertDialog(
        onDismissRequest = { echar = false },
        title = { Text("¿Quitar a ${p.nombre}?") },
        text = { Text("Deja de estar en la montería. Puede volver a entrar con el código.") },
        confirmButton = { TextButton({ echar = false; onCerrar(); ejecutar { Nube.quitarParticipante(p.id) } }) { Text("Quitar") } },
        dismissButton = { TextButton({ echar = false }) { Text("Cancelar") } },
    )
}
