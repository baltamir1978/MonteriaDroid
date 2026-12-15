package es.altamirano.monteria.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * El GPS del móvil por demanda (como en GpsDroid): lo encienden el mapa mientras se ve y el servicio
 * de envío mientras la montería está en curso; sin nadie que lo use, se apaga. `LocationManager`,
 * nada de Google (en GrapheneOS no hay `FusedLocationProviderClient`). Mientras el GPS no tiene fix,
 * la ubicación por red del sistema (si está encendida), sólo como aproximación.
 */
object Gps {
    private lateinit var app: Context
    private val lm by lazy { app.getSystemService(LocationManager::class.java) }
    private val usuarios = mutableSetOf<String>()
    private var encendido = false

    private val _posicion = MutableStateFlow<Location?>(null)
    /** La última posición: del GPS o, mientras no hay fix, por red. */
    val posicion: StateFlow<Location?> = _posicion.asStateFlow()

    fun init(context: Context) { app = context.applicationContext }

    fun tienePermiso(context: Context = app) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val gps = LocationListener { l -> _posicion.value = l }
    private val red = LocationListener { l ->
        val actual = _posicion.value
        // La de red sólo si no hay una de GPS reciente (de menos de 30 s).
        if (actual == null || actual.provider != LocationManager.GPS_PROVIDER ||
            l.elapsedRealtimeNanos - actual.elapsedRealtimeNanos > 30_000_000_000L) _posicion.value = l
    }

    @Synchronized fun acquire(quien: String) { usuarios += quien; actualizar() }
    @Synchronized fun release(quien: String) { usuarios -= quien; actualizar() }
    @Synchronized fun permisoCambiado() { encendido = false; runCatching { lm.removeUpdates(gps); lm.removeUpdates(red) }; actualizar() }

    @SuppressLint("MissingPermission")
    private fun actualizar() {
        val quiere = usuarios.isNotEmpty() && tienePermiso()
        if (quiere == encendido) return
        encendido = quiere
        runCatching {
            if (quiere) {
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { if (_posicion.value == null) _posicion.value = it }
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, gps, Looper.getMainLooper())
                if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false))
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 0f, red, Looper.getMainLooper())
            } else {
                lm.removeUpdates(gps)
                lm.removeUpdates(red)
            }
        }
    }
}
