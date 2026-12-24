package io.github.seeramsujay.errands

import android.app.Application

class ErrandsApp : Application() {
    val controller: AppController by lazy { AppController(this) }

    override fun onCreate() {
        super.onCreate()
        org.maplibre.android.MapLibre.getInstance(this)
    }
}
