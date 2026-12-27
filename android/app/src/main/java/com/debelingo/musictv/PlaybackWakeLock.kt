package com.debelingo.musictv

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/**
 * Mantiene CPU y Wi-Fi despiertos mientras se resuelve y reproduce audio con
 * la pantalla apagada. ExoPlayer suelta su propio wake lock al entrar en
 * STATE_ENDED, justo antes de resolver la siguiente canción por red: sin este
 * respaldo el móvil se suspende y el autoavance no llega a ejecutarse.
 */
class PlaybackWakeLock(context: Context) {
    private val appContext = context.applicationContext
    private val cpuLock: PowerManager.WakeLock? = runCatching {
        (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "debelingo:audio")
            ?.apply { setReferenceCounted(false) }
    }.getOrNull()
    private val wifiLock: WifiManager.WifiLock? = runCatching {
        (appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "debelingo:audio")
            ?.apply { setReferenceCounted(false) }
    }.getOrNull()

    @Volatile
    private var held = false

    fun acquire() {
        if (held) return
        synchronized(this) {
            if (held) return
            runCatching { cpuLock?.acquire() }
            runCatching { wifiLock?.acquire() }
            held = true
        }
    }

    fun release() {
        if (!held) return
        synchronized(this) {
            if (!held) return
            runCatching { if (cpuLock?.isHeld == true) cpuLock.release() }
            runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
            held = false
        }
    }
}
