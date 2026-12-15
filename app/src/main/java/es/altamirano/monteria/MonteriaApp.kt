package es.altamirano.monteria

import android.app.Application
import es.altamirano.monteria.data.Directo
import es.altamirano.monteria.data.Gps
import es.altamirano.monteria.data.Nube

class MonteriaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Gps.init(this)
        Nube.init(this)
        Directo.init(this)
    }
}
