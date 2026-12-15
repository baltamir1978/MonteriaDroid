package es.altamirano.monteria.data

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import androidx.core.content.edit

/**
 * Cuántos datos ha gastado la app desde que empezó a compartir en una montería (lo que pagaría un
 * móvil en 2G). `TrafficStats` cuenta todo lo de la app (también bajar el mapa) desde que arrancó el
 * móvil: se guarda el contador al empezar y se resta. Si el móvil se reinicia por medio, se empieza a
 * contar de nuevo.
 */
object Datos {
    private fun total(): Long {
        val uid = Process.myUid()
        val rx = TrafficStats.getUidRxBytes(uid); val tx = TrafficStats.getUidTxBytes(uid)
        return if (rx < 0 || tx < 0) -1 else rx + tx
    }

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("monteria", Context.MODE_PRIVATE)

    /** Apunta el contador al empezar a compartir (sólo la primera vez de cada montería y arranque). */
    fun empezar(c: Context, monteria: String) {
        val ahora = total()
        val inicio = sp(c).getLong("datos:$monteria", -1)
        if (ahora >= 0 && (inicio < 0 || inicio > ahora)) sp(c).edit { putLong("datos:$monteria", ahora) }
    }

    /** Bytes gastados desde que se empezó a compartir en esta montería, o null si no se sabe. */
    fun gastados(c: Context, monteria: String): Long? {
        val inicio = sp(c).getLong("datos:$monteria", -1)
        val ahora = total()
        return if (inicio < 0 || ahora < inicio) null else ahora - inicio
    }
}
