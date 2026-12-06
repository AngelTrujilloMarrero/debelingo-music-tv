package com.debelingo.musictv

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        YtMusic.init()
    }
}
