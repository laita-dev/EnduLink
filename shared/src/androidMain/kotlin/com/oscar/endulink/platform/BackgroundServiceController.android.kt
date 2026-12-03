package com.oscar.endulink.platform

import com.oscar.endulink.bike.AndroidBikeKeysStorage

actual object BackgroundServiceController {
    @kotlin.concurrent.Volatile
    private var isServiceRunning = false

    @kotlin.concurrent.Volatile
    private var currentHighPower = true

    @kotlin.concurrent.Volatile
    private var currentOfflineDownload = false

    actual fun startKeepAlive(highPower: Boolean, forOfflineDownload: Boolean) {
        if (isServiceRunning && currentHighPower == highPower && currentOfflineDownload == forOfflineDownload) return
        val ctx = AndroidBikeKeysStorage.appContext ?: return
        try {
            BikeForegroundService.start(ctx, highPower = highPower, forOfflineDownload = forOfflineDownload)
            isServiceRunning = true
            currentHighPower = highPower
            currentOfflineDownload = forOfflineDownload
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
        currentOfflineDownload = false
    }

    actual fun updateOfflineDownloadNotification(
        label: String,
        completed: Int,
        total: Int,
        isDownloading: Boolean,
        finishedSuccessfully: Boolean
    ) {
        val ctx = AndroidBikeKeysStorage.appContext ?: return
        try {
            BikeForegroundService.updateDownloadNotification(
                context = ctx,
                label = label,
                completed = completed,
                total = total,
                isDownloading = isDownloading,
                finishedSuccessfully = finishedSuccessfully
            )
        } catch (_: Exception) {}
    }
}

