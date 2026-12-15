package es.altamirano.monteria.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.data.Directo
import es.altamirano.monteria.data.EnvioService
import es.altamirano.monteria.data.Prefs

/**
 * Dos pantallas: el inicio (mis monterías, crear, unirme) y la montería abierta. Al abrir la app se
 * vuelve a la montería en la que se estaba.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        if (Directo.abiertaId == null) prefs.abierta?.let { Directo.abrir(it) }
        setContent {
            MonteriaTheme {
                val context = LocalContext.current
                val estado by Directo.estado.collectAsState()
                var abierta by remember { mutableStateOf(Directo.abiertaId) }
                var confirmarSalir by remember { mutableStateOf(false) }

                fun salir() {
                    EnvioService.parar(context)
                    Directo.cerrar()
                    prefs.abierta = null
                    abierta = null
                }

                val id = abierta
                if (id == null) {
                    InicioScreen(onAbrir = { nuevo -> Directo.abrir(nuevo); abierta = nuevo })
                } else {
                    BackHandler {
                        // Con la montería en curso, salir deja de compartir la posición: preguntar.
                        if (estado?.monteria?.estado == Estado.EN_CURSO) confirmarSalir = true else salir()
                    }
                    MonteriaScreen(onSalir = {
                        if (estado?.monteria?.estado == Estado.EN_CURSO) confirmarSalir = true else salir()
                    })
                }
                if (confirmarSalir) AlertDialog(
                    onDismissRequest = { confirmarSalir = false },
                    title = { Text("¿Salir de la montería?") },
                    text = { Text("Está en curso: si sales, dejas de compartir tu posición y de recibir la de los demás.") },
                    confirmButton = { TextButton({ confirmarSalir = false; salir() }) { Text("Salir") } },
                    dismissButton = { TextButton({ confirmarSalir = false }) { Text("Seguir") } },
                )
            }
        }
    }
}
