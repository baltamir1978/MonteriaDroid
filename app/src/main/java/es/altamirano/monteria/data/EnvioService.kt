package es.altamirano.monteria.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import es.altamirano.monteria.R
import es.altamirano.monteria.core.Estado
import es.altamirano.monteria.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Comparte mi posición mientras la montería está en curso, también con la pantalla apagada: servicio
 * en primer plano de tipo `location` con su notificación fija. Lo arranca la pantalla de la montería
 * (con la app delante: así no hace falta el permiso de ubicación en segundo plano) y se para solo
 * cuando la montería deja de estar en curso o se cierra.
 *
 * 0.1: una posición cada [INTERVALO_MS] si hay una reciente. El envío adaptativo (casi nada en el
 * puesto) y la cola sin cobertura llegan en la 0.5.
 */
class EnvioService : LifecycleService() {
    private var bucle: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val monteria = intent?.getStringExtra(EXTRA_MONTERIA) ?: Directo.abiertaId
        if (monteria == null) { stopSelf(); return START_NOT_STICKY }
        startForeground(NOTIFICACION, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        Gps.acquire("envio")
        bucle?.cancel()
        bucle = lifecycleScope.launch {
            // Mi posición en mi propio mapa, al momento.
            launch { Gps.posicion.collect { l -> if (l != null) Directo.miPosicion(l) } }
            var ultimaEnviada = 0L
            while (isActive) {
                val e = Directo.estado.value
                if (e == null || e.monteria.id != monteria || e.monteria.estado != Estado.EN_CURSO) {
                    // Montería cerrada o ya no en curso: si al rato sigue igual, se para.
                    delay(10_000)
                    val otra = Directo.estado.value
                    if (otra == null || otra.monteria.id != monteria || otra.monteria.estado != Estado.EN_CURSO) break
                    continue
                }
                val l = Gps.posicion.value
                val reciente = l != null && SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos < 60_000_000_000L
                if (reciente && l!!.elapsedRealtimeNanos != ultimaEnviada) {
                    runCatching {
                        Nube.enviarPosicion(monteria, l.latitude, l.longitude,
                            if (l.hasAccuracy()) l.accuracy else null, Instant.ofEpochMilli(l.time).toString())
                        ultimaEnviada = l.elapsedRealtimeNanos
                    }.onFailure { Log.w("Envio", "enviar_posicion", it) }
                }
                delay(INTERVALO_MS)
            }
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        Gps.release("envio")
        bucle?.cancel()
        super.onDestroy()
    }

    private fun notificacion(): Notification {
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
            .setContentText("Compartiendo tu posición con la montería")
            .setOngoing(true)
            .setContentIntent(abrir)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CANAL = "envio"
        private const val NOTIFICACION = 1
        private const val EXTRA_MONTERIA = "monteria"
        const val INTERVALO_MS = 15_000L

        fun arrancar(context: Context, monteria: String) {
            ContextCompat.startForegroundService(context,
                Intent(context, EnvioService::class.java).putExtra(EXTRA_MONTERIA, monteria))
        }

        fun parar(context: Context) { context.stopService(Intent(context, EnvioService::class.java)) }
    }
}
