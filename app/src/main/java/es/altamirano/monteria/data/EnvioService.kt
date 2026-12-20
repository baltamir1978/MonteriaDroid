package es.altamirano.monteria.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import es.altamirano.monteria.R
import es.altamirano.monteria.core.Envio
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Comparte mi posición mientras la montería está en curso, también con la pantalla apagada: servicio
 * en primer plano de tipo `location` con su notificación fija. Lo arranca la pantalla de la montería
 * (con la app delante: así no hace falta el permiso de ubicación en segundo plano) y se para solo
 * cuando la montería deja de estar en curso o se cierra.
 *
 * Cuándo se manda lo decide [Envio]: quieto, un latido cada 2 min; moviéndose, cada ~20 m. Lo que no
 * sale por falta de cobertura queda en la cola de [Salida] y se manda de una vez al volver la red. La
 * notificación dice cuándo salió la última y cuántas esperan.
 */
class EnvioService : LifecycleService() {
    private var bucle: Job? = null
    private var ultimaEnviada: Envio.Punto? = null
    private var ultimaHora = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Si el sistema mató la app y rearranca el servicio (`START_STICKY`), no hay intent ni
        // montería abierta en memoria: se recupera la guardada. Antes el servicio se paraba aquí y
        // se dejaba de compartir la posición sin que nadie se enterase.
        val monteria = intent?.getStringExtra(EXTRA_MONTERIA) ?: Directo.abiertaId ?: Prefs(this).abierta
        if (monteria == null) { stopSelf(); return START_NOT_STICKY }
        // Rearrancado desde el fondo, Android puede no dejar volver al primer plano con la
        // ubicación: entonces se dice, para que se abra la app y vuelva a compartir.
        val enPrimerPlano = runCatching {
            startForeground(NOTIFICACION, notificacion(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        }.isSuccess
        if (!enPrimerPlano) { avisarParado(); stopSelf(); return START_NOT_STICKY }
        if (Directo.abiertaId != monteria) Directo.abrir(monteria)
        Gps.acquire("envio")
        Datos.empezar(this, monteria)
        bucle?.cancel()
        bucle = lifecycleScope.launch {
            launch {
                Gps.posicion.collect { l ->
                    if (l == null) return@collect
                    Directo.miPosicion(l)
                    val e = Directo.estado.value
                    if (e == null || e.monteria.id != monteria || e.monteria.estado != Estado.EN_CURSO) return@collect
                    val p = Envio.Punto(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else null, l.time / 1000)
                    val ahora = System.currentTimeMillis() / 1000
                    if (!Envio.toca(ultimaEnviada, p, ahora)) return@collect
                    ultimaEnviada = p
                    if (Salida.posicion(monteria, p) == Envio2.ENVIADO) ultimaHora = ahora
                    actualizarNotificacion(monteria)
                }
            }
            // Vigilar que siga en curso (si no, a los 10 s se para) y refrescar la notificación.
            while (isActive) {
                delay(10_000)
                // Sin estado todavía (recién rearrancado y sin cobertura: se está cargando) no se
                // para: sólo cuando se sabe que ya no está en curso o se ha salido de la montería.
                fun fuera(): Boolean {
                    if (Directo.abiertaId != monteria) return true
                    val e = Directo.estado.value ?: return false
                    return e.monteria.id != monteria || e.monteria.estado != Estado.EN_CURSO
                }
                if (fuera()) {
                    delay(10_000)
                    if (fuera()) break
                }
                actualizarNotificacion(monteria)
            }
            stopSelf()
        }
        return START_STICKY
    }

    private fun actualizarNotificacion(monteria: String) {
        val cola = Salida.posiciones.value[monteria].orEmpty().size
        val hace = if (ultimaHora == 0L) null else System.currentTimeMillis() / 1000 - ultimaHora
        val texto = buildString {
            append(if (hace == null) "Esperando al GPS" else "Última posición enviada " + es.altamirano.monteria.ui.hace(hace))
            if (cola > 0) append(" · $cola sin enviar (sin cobertura)")
        }
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICACION, notificacion(texto)) }
    }

    /** El sistema no ha dejado seguir compartiendo: se avisa con una notificación que abre la app. */
    private fun avisarParado() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CANAL_PARADO, "Posición sin compartir", NotificationManager.IMPORTANCE_HIGH))
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(NOTIFICACION_PARADO, NotificationCompat.Builder(this, CANAL_PARADO)
                .setSmallIcon(R.drawable.ic_notificacion)
                .setContentTitle("Ya no se comparte tu posición")
                .setContentText("Abre Montería para volver a compartirla")
                .setAutoCancel(true)
                .setContentIntent(abrir)
                .build())
        }
    }

    override fun onDestroy() {
        Gps.release("envio")
        bucle?.cancel()
        super.onDestroy()
    }

    private fun notificacion(estado: String?): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CANAL, "Compartiendo posición", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Mientras la montería está en curso"
            setShowBadge(false)
        })
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val nombre = Directo.estado.value?.monteria?.nombre ?: "Montería"
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(nombre)
            .setContentText(estado ?: "Compartiendo tu posición con la montería")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(abrir)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CANAL = "envio"
        private const val NOTIFICACION = 1
        private const val CANAL_PARADO = "envio_parado"
        private const val NOTIFICACION_PARADO = 3
        private const val EXTRA_MONTERIA = "monteria"

        fun arrancar(context: Context, monteria: String) {
            ContextCompat.startForegroundService(context,
                Intent(context, EnvioService::class.java).putExtra(EXTRA_MONTERIA, monteria))
        }

        fun parar(context: Context) { context.stopService(Intent(context, EnvioService::class.java)) }
    }
}
