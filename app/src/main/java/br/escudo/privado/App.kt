package br.escudo.privado

import android.app.Application
import br.escudo.privado.data.Notifs

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifs.createChannels(this)
    }
}
