package com.sairahul.watchmaps.phone

import android.app.Application
import org.maplibre.android.MapLibre

class PhoneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        configureOsmdroid(this)
        // MapLibre only renders the Los Santos vector style. It needs no API key.
        runCatching { MapLibre.getInstance(this) }
    }
}
