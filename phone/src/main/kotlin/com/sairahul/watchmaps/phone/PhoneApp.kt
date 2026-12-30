package com.sairahul.watchmaps.phone

import android.app.Application

class PhoneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        configureOsmdroid(this)
    }
}
