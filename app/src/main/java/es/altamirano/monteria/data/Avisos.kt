package es.altamirano.monteria.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import es.altamirano.monteria.R
import es.altamirano.monteria.core.Mensaje
import es.altamirano.monteria.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Lo que se está viendo (para no avisar de lo que ya se tiene delante). */
object Visible {
    @Volatile var app = false
    @Volatile var chat = false
}

/**
 * Las notificaciones de la montería: los avisos (pieza abatida, perro suelto…) siempre que no los
 * mande uno mismo; los urgentes («necesito ayuda», «fin de montería», «se puede tirar»…) por un canal
 * propio con sonido de alarma y vibración; los mensajes de texto sólo si no se está mirando el chat;
 * y «te han cambiado de puesto».
 */
object Avisos {
    private const val URGENTES = "urgentes"
    private const val AVISOS = "avisos"
    private const val CHAT = "chat"
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var siguiente = 100

    fun init(context: Context) {
        app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java)
        val alarma = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        nm.createNotificationChannel(NotificationChannel(URGENTES, "Avisos urgentes", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Necesito ayuda, fin de montería, se puede tirar, descargad las armas"
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), alarma)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 250, 600, 250, 600)
        })
        nm.createNotificationChannel(NotificationChannel(AVISOS, "Avisos", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Pieza abatida, perro suelto, armada colocada, cambios de puesto y sorteos"
            enableVibration(true)
        })
        nm.createNotificationChannel(NotificationChannel(CHAT, "Mensajes", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Mensajes del chat de la montería"
        })
        scope.launch { Directo.llegados.collect { avisar(it) } }
        scope.launch { Directo.puestoCambiado.collect { texto -> notificar(AVISOS, "Tu puesto", texto) } }
    }

    private fun avisar(s: Mensaje) {
        val e = Directo.estado.value ?: return
        val yo = e.yo ?: return
        if (s.n == yo.n && s.aviso != "sorteo" && s.aviso != "puesto") return
        val quien = s.n?.let { e.participantes[it]?.nombre } ?: "Montería"
        val armada = s.armada?.let { e.armadas[it]?.nombre }
        val tipo = Catalogo.de(s.aviso)
        val titulo = if (armada != null) "$quien · $armada" else quien
        when {
            tipo != null && !tipo.interno -> notificar(if (tipo.urgente) URGENTES else AVISOS, titulo,
                tipo.texto + (s.texto?.let { ": $it" } ?: "") + (if (s.lat != null) " (con su posición)" else ""))
            tipo != null -> if (!Visible.app) notificar(AVISOS, tipo.texto, s.texto ?: tipo.texto)
            s.texto != null -> if (!(Visible.app && Visible.chat)) notificar(CHAT, titulo, s.texto)
        }
    }

    private fun notificar(canal: String, titulo: String, texto: String) {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val abrir = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_CHAT, canal == CHAT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(app, canal)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setAutoCancel(true)
            .setContentIntent(abrir)
            .setCategory(if (canal == URGENTES) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (canal == CHAT) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { NotificationManagerCompat.from(app).notify(siguiente++, n) }
    }
}
