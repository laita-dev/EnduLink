package com.oscar.endulink.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter

@OptIn(ExperimentalForeignApi::class)
actual object BackgroundServiceController {

    private const val OFFLINE_NOTIF_ID = "endulink_offline_download_status"

    private var isKeepAliveActive = false
    private var notifAuthRequested = false
    private var lastMilestoneBucket = -1

    actual fun startKeepAlive(highPower: Boolean, forOfflineDownload: Boolean) {
        IosH264BridgeHolder.bridge?.setKeepAlive(true)
        if (isKeepAliveActive) return
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(
                category = AVAudioSessionCategoryPlayback,
                withOptions = AVAudioSessionCategoryOptionMixWithOthers,
                error = null
            )
            session.setActive(true, error = null)
            isKeepAliveActive = true
        } catch (_: Exception) {}
    }

    actual fun stopKeepAlive() {
        IosH264BridgeHolder.bridge?.setKeepAlive(false)
        if (!isKeepAliveActive) return
        try {
            val session = AVAudioSession.sharedInstance()
            session.setActive(false, error = null)
            isKeepAliveActive = false
        } catch (_: Exception) {}
    }

    actual fun updateOfflineDownloadNotification(
        label: String,
        completed: Int,
        total: Int,
        isDownloading: Boolean,
        finishedSuccessfully: Boolean
    ) {
        try {
            val center = UNUserNotificationCenter.currentNotificationCenter()
            if (!notifAuthRequested) {
                notifAuthRequested = true
                center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert) { _, _ -> }
            }

            if (isDownloading) {
                val pct = if (total > 0) ((completed.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100) else 0
                val bucket = if (total <= 0) 0 else (pct / 25) + 1 // Inicio, 25%, 50%, 75%
                if (bucket == lastMilestoneBucket) return
                lastMilestoneBucket = bucket

                val content = UNMutableNotificationContent().apply {
                    setTitle("Descargando mapa offline")
                    setBody(
                        if (total > 0) "$label · $pct% ($completed / $total teselas)"
                        else "Preparando descarga de $label..."
                    )
                }
                val request = UNNotificationRequest.requestWithIdentifier(
                    identifier = OFFLINE_NOTIF_ID,
                    content = content,
                    trigger = null
                )
                center.addNotificationRequest(request, withCompletionHandler = null)
            } else {
                lastMilestoneBucket = -1
                if (finishedSuccessfully && label.isNotBlank()) {
                    val content = UNMutableNotificationContent().apply {
                        setTitle("Mapa offline listo")
                        setBody("$label ($completed teselas guardadas)")
                    }
                    val request = UNNotificationRequest.requestWithIdentifier(
                        identifier = OFFLINE_NOTIF_ID,
                        content = content,
                        trigger = null
                    )
                    center.addNotificationRequest(request, withCompletionHandler = null)
                } else {
                    center.removeDeliveredNotificationsWithIdentifiers(listOf(OFFLINE_NOTIF_ID))
                    center.removePendingNotificationRequestsWithIdentifiers(listOf(OFFLINE_NOTIF_ID))
                }
            }
        } catch (_: Exception) {}
    }
}

