package es.altamirano.monteria.data

import android.content.Context
import androidx.core.content.edit

/** Lo poco que la app guarda en el móvil (lo demás vive en Supabase). */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("monteria", Context.MODE_PRIVATE)

    /** El nombre con el que entro en las monterías (se pide una vez). */
    var nombre: String
        get() = sp.getString("nombre", "") ?: ""
        set(v) = sp.edit { putString("nombre", v.trim()) }

    /** La montería abierta la última vez (para volver a ella al abrir la app). */
    var abierta: String?
        get() = sp.getString("abierta", null)
        set(v) = sp.edit { putString("abierta", v) }

    /** Mapa: "topo" o "pnoa". */
    var mapa: String
        get() = sp.getString("mapa", "topo") ?: "topo"
        set(v) = sp.edit { putString("mapa", v) }

    /** El último mensaje leído del chat de cada montería (para el número de «sin leer»). */
    fun visto(monteria: String): Long = sp.getLong("visto:$monteria", 0L)
    fun guardarVisto(monteria: String, id: Long) = sp.edit { putLong("visto:$monteria", id) }

    /** Teléfono de SOS de cada montería, guardado al entrar (para tenerlo sin datos). */
    fun sos(monteria: String): String? = sp.getString("sos:$monteria", null)
    fun guardarSos(monteria: String, telefono: String?) =
        sp.edit { if (telefono == null) remove("sos:$monteria") else putString("sos:$monteria", telefono) }
}
