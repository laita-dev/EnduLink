package com.oscar.endulink.platform

import com.oscar.endulink.bike.AndroidBikeKeysStorage

actual object BackgroundServiceController {
    @kotlin.concurrent.Volatile
    private var isServiceRunning = false

    @kotlin.concurrent.Volatile
    private var currentHighPower = true

    actual fun startKeepAlive(highPower: Boolean) {
        if (isServiceRunning && currentHighPower == highPower) return
        val ctx = AndroidBikeKeysStorage.appContext ?: return
        try {
            BikeForegroundService.start(ctx, highPower = highPower)
            isServiceRunning = true
            currentHighPower = highPower
        } catch (_: Exception) {}
    }

    actual fun stopKeepAlive() {
        if (!isServiceRunning) return
        val ctx = AndroidBikeKeysStorage.appContext ?: return
        try {
            BikeForegroundService.stop(ctx)
        } catch (_: Exception) {}
        isServiceRunning = false
        currentHighPower = true
    }
}

