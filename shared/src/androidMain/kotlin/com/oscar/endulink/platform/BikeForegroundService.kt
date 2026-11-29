package com.oscar.endulink.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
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

    companion object {
        const val CHANNEL_ID = "endulink_bike_service"
        const val NOTIFICATION_ID = 10920
        const val EXTRA_HIGH_POWER = "high_power"

        fun start(context: Context, highPower: Boolean = true) {
            val intent = Intent(context, BikeForegroundService::class.java).apply {
                putExtra(EXTRA_HIGH_POWER, highPower)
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
    }

    private fun buildNotification(highPower: Boolean) = NotificationCompat.Builder(this, CHANNEL_ID)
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
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val notification = buildNotification(highPower = true)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasLocation = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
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

        applyPowerMode(highPower = true, updateNotification = false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestedHighPower = intent?.getBooleanExtra(EXTRA_HIGH_POWER, true) ?: true
        if (requestedHighPower != isHighPower) {
            applyPowerMode(highPower = requestedHighPower, updateNotification = true)
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun applyPowerMode(highPower: Boolean, updateNotification: Boolean) {
        isHighPower = highPower
        if (highPower) {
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
                manager?.notify(NOTIFICATION_ID, buildNotification(highPower))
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

