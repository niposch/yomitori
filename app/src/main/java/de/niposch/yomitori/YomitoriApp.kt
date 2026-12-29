package de.niposch.yomitori

import android.app.Application

/** The app, which starts what the lookup needs */
class YomitoriApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Embedded.start(this)
    }
}
