package com.oscar.endulink.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class BikeForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var isHighPower: Boolean = true
    private var isOfflineDownloadMode: Boolean = false

    companion object {
        const val CHANNEL_ID = "endulink_bike_service"
        const val DOWNLOAD_CHANNEL_ID = "endulink_offline_downloads"
        const val NOTIFICATION_ID = 10920
        const val DOWNLOAD_DONE_NOTIFICATION_ID = 10921
        const val EXTRA_HIGH_POWER = "high_power"
        const val EXTRA_OFFLINE_DOWNLOAD = "offline_download"

        @kotlin.concurrent.Volatile
        private var lastDownloadNotifyMs: Long = 0L

        @kotlin.concurrent.Volatile
        private var activeDownloadLabel: String = ""

        @kotlin.concurrent.Volatile
        private var activeDownloadCompleted: Int = 0

        @kotlin.concurrent.Volatile
        private var activeDownloadTotal: Int = 0

        @kotlin.concurrent.Volatile
        private var activeDownloadRunning: Boolean = false

        fun start(context: Context, highPower: Boolean = true, forOfflineDownload: Boolean = false) {
            val intent = Intent(context, BikeForegroundService::class.java).apply {
                putExtra(EXTRA_HIGH_POWER, highPower)
                putExtra(EXTRA_OFFLINE_DOWNLOAD, forOfflineDownload)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BikeForegroundService::class.java)
            context.stopService(intent)
        }

        private fun launchAppPendingIntent(context: Context): PendingIntent? {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
            launchIntent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            return PendingIntent.getActivity(context, 0, launchIntent, flags)
        }

        private fun ensureDownloadChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    "Descargas de Mapas Offline",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Muestra el progreso de descarga de mapas offline en segundo plano"
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun updateDownloadNotification(
            context: Context,
            label: String,
            completed: Int,
            total: Int,
            isDownloading: Boolean,
            finishedSuccessfully: Boolean
        ) {
            activeDownloadLabel = label
            activeDownloadCompleted = completed
            activeDownloadTotal = total
            activeDownloadRunning = isDownloading

            ensureDownloadChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val openAppIntent = launchAppPendingIntent(context)

            if (isDownloading) {
                val now = System.currentTimeMillis()
                if (completed > 0 && completed < total && (now - lastDownloadNotifyMs) < 600L) {
                    return
                }
                lastDownloadNotifyMs = now

                val pct = if (total > 0) ((completed.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100) else 0
                val contentText = if (total > 0) {
                    "$label · $pct% ($completed / $total teselas)"
                } else {
                    "Preparando descarga de $label..."
                }
                val builder = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
                    .setContentTitle("Descargando mapa offline")
                    .setContentText(contentText)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setProgress(total.coerceAtLeast(0), completed.coerceAtLeast(0), total <= 0)
                if (openAppIntent != null) builder.setContentIntent(openAppIntent)
                try {
                    manager.notify(NOTIFICATION_ID, builder.build())
                } catch (_: Exception) {}
            } else {
                lastDownloadNotifyMs = 0L
                if (finishedSuccessfully && label.isNotBlank()) {
                    val doneBuilder = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
                        .setContentTitle("Mapa offline listo")
                        .setContentText("$label ($completed teselas guardadas)")
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setOngoing(false)
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_LOW)
                    if (openAppIntent != null) doneBuilder.setContentIntent(openAppIntent)
                    try {
                        manager.notify(DOWNLOAD_DONE_NOTIFICATION_ID, doneBuilder.build())
                    } catch (_: Exception) {}
                }
            }
        }
    }

    private fun buildNotification(highPower: Boolean, forOfflineDownload: Boolean): android.app.Notification {
        val openAppIntent = launchAppPendingIntent(this)
        if (forOfflineDownload || activeDownloadRunning) {
            ensureDownloadChannel(this)
            val total = activeDownloadTotal
            val completed = activeDownloadCompleted
            val label = activeDownloadLabel.ifBlank { "mapa offline" }
            val pct = if (total > 0) ((completed.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100) else 0
            val text = if (total > 0) "$label · $pct% ($completed / $total teselas)" else "Preparando descarga de $label..."
            return NotificationCompat.Builder(this, DOWNLOAD_CHANNEL_ID)
                .setContentTitle("Descargando mapa offline")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(total.coerceAtLeast(0), completed.coerceAtLeast(0), total <= 0)
                .apply { if (openAppIntent != null) setContentIntent(openAppIntent) }
                .build()
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("EnduLink")
            .setContentText(
                if (highPower) {
                    "Navegación y conexión con la moto activa"
                } else {
                    "En espera de reconexión automática con la moto"
                }
            )
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply { if (openAppIntent != null) setContentIntent(openAppIntent) }
            .build()
    }

    private fun startForegroundWithTypes(notification: android.app.Notification, forOfflineDownload: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasLocation = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                var fgsType = if (forOfflineDownload) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                }
                if (hasLocation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        ensureDownloadChannel(this)

        val notification = buildNotification(highPower = true, forOfflineDownload = activeDownloadRunning)
        startForegroundWithTypes(notification, forOfflineDownload = activeDownloadRunning)
        applyPowerMode(highPower = true, forOfflineDownload = activeDownloadRunning, updateNotification = false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestedHighPower = intent?.getBooleanExtra(EXTRA_HIGH_POWER, true) ?: true
        val requestedOffline = intent?.getBooleanExtra(EXTRA_OFFLINE_DOWNLOAD, false) ?: false
        val needsFgsTypeUpdate = (requestedOffline != isOfflineDownloadMode)
        if (needsFgsTypeUpdate) {
            val notification = buildNotification(highPower = requestedHighPower, forOfflineDownload = requestedOffline)
            startForegroundWithTypes(notification, forOfflineDownload = requestedOffline)
        }
        if (requestedHighPower != isHighPower || requestedOffline != isOfflineDownloadMode) {
            applyPowerMode(
                highPower = requestedHighPower,
                forOfflineDownload = requestedOffline,
                updateNotification = !needsFgsTypeUpdate
            )
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun applyPowerMode(highPower: Boolean, forOfflineDownload: Boolean, updateNotification: Boolean) {
        isHighPower = highPower
        isOfflineDownloadMode = forOfflineDownload
        val keepAwake = highPower || forOfflineDownload
        if (keepAwake) {
            if (wakeLock == null) {
                val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "endulink:keepalive")
            }
            try {
                if (wakeLock?.isHeld != true) {
                    wakeLock?.acquire(8 * 60 * 60 * 1000L) // 8 horas máximo
                }
            } catch (_: Exception) {}

            if (wifiLock == null) {
                val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wifiManager?.createWifiLock(lockMode, "endulink:wifilock")
            }
            try {
                if (wifiLock?.isHeld != true) {
                    wifiLock?.acquire()
                }
            } catch (_: Exception) {}
        } else {
            try {
                if (wakeLock?.isHeld == true) wakeLock?.release()
                if (wifiLock?.isHeld == true) wifiLock?.release()
            } catch (_: Exception) {}
        }

        if (updateNotification) {
            try {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.notify(NOTIFICATION_ID, buildNotification(highPower, forOfflineDownload))
            } catch (_: Exception) {}
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        try {
            com.oscar.endulink.ui.EnduController.shared.stop()
        } catch (_: Exception) {}
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Conexión Pantalla Moto EnduLink",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene activa la transmisión de vídeo y GPS con el móvil bloqueado"
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }
}

