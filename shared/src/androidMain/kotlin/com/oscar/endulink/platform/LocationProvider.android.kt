package com.oscar.endulink.platform

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.oscar.endulink.bike.AndroidBikeKeysStorage
import com.oscar.endulink.trail.GeoCoord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

actual class LocationProvider actual constructor() : LocationListener, SensorEventListener {

    private val _telemetryFlow = MutableStateFlow(RiderTelemetry())
    actual val telemetryFlow: StateFlow<RiderTelemetry> = _telemetryFlow.asStateFlow()

    actual val currentTelemetry: RiderTelemetry
        get() = _telemetryFlow.value

    private val _liveHeadingFlow = MutableStateFlow(0.0)
    actual val liveHeadingFlow: StateFlow<Double> = _liveHeadingFlow.asStateFlow()

    private val headingFusion = HeadingFusionTracker()

    actual val hasLiveHeading: Boolean
        get() = headingFusion.hasValidHeading

    private val context: Context?
        get() = AndroidBikeKeysStorage.appContext

    private var locationManager: LocationManager? = null
    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null

    // Buffers preasignados para cero allocations en onSensorChanged (50-100 Hz)
    private val rotationMatrix = FloatArray(9)
    private val adjustedMatrix = FloatArray(9)
    private val uprightMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var isDeviceUpright: Boolean = false
    private var rotationSensorAccuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
    private var geomagneticField: GeomagneticField? = null

    private var lastAcceptedLocation: Location? = null
    private var lastAcceptedElapsedMs: Long = 0L
    private var lastGpsFixMs: Long = 0L
    private var lastOutlierLocation: Location? = null
    private var consecutiveOutliers: Int = 0
    private var lastLiveHeadingEmitMs: Long = 0L
    private var lastLiveEmittedHeading: Double = -1.0
    private var lastHeadingEmitMs: Long = 0L
    private var cachedDisplayRotation: Int = Surface.ROTATION_0
    private var lastDisplayRotationCheckMs: Long = 0L
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @kotlin.concurrent.Volatile
    private var isTrackingActive: Boolean = false
    @kotlin.concurrent.Volatile
    private var highPowerMode: Boolean = false
    @kotlin.concurrent.Volatile
    private var headingFastMode: Boolean = false

    init {
        seedFromLastKnownLocation()
    }

    @SuppressLint("MissingPermission")
    private fun seedFromLastKnownLocation() {
        if (_telemetryFlow.value.coordinate != null) return
        val ctx = context ?: return
        val lm = (locationManager ?: ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager) ?: return
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            } ?: continue
            if (loc.latitude == 0.0 && loc.longitude == 0.0) continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        best?.let { loc ->
            _telemetryFlow.value = _telemetryFlow.value.copy(
                coordinate = GeoCoord(loc.latitude, loc.longitude),
                altitudeM = if (loc.hasAltitude()) loc.altitude else _telemetryFlow.value.altitudeM,
                horizontalAccuracyM = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 50.0
            )
        }
    }

    private fun getCachedDisplayRotation(nowMs: Long): Int {
        if (nowMs - lastDisplayRotationCheckMs < 500L && lastDisplayRotationCheckMs != 0L) {
            return cachedDisplayRotation
        }
        lastDisplayRotationCheckMs = nowMs
        val ctx = context ?: return cachedDisplayRotation
        cachedDisplayRotation = try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val defaultDisplay = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (defaultDisplay != null) {
                defaultDisplay.rotation
            } else {
                @Suppress("DEPRECATION")
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                @Suppress("DEPRECATION")
                wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        } catch (_: Exception) {
            Surface.ROTATION_0
        }
        return cachedDisplayRotation
    }

    @SuppressLint("MissingPermission")
    actual fun startTracking() {
        val ctx = context ?: return
        locationManager = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        sensorManager = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        seedFromLastKnownLocation()
        isTrackingActive = true
        runOnMainLooper { applyTrackingConfiguration() }
    }

    actual fun setHighPowerMode(enabled: Boolean) {
        if (highPowerMode == enabled) return
        highPowerMode = enabled
        if (isTrackingActive) {
            runOnMainLooper {
                if (isTrackingActive) {
                    applyTrackingConfiguration()
                }
            }
        }
    }

    actual fun setHeadingFastMode(enabled: Boolean) {
        if (headingFastMode == enabled) return
        headingFastMode = enabled
        if (isTrackingActive) {
            runOnMainLooper {
                if (isTrackingActive) {
                    registerRotationSensor()
                }
            }
        }
    }

    private fun runOnMainLooper(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    private fun registerRotationSensor() {
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Exception) {}
        val sensorDelay = when {
            headingFastMode -> SensorManager.SENSOR_DELAY_GAME
            highPowerMode -> SensorManager.SENSOR_DELAY_UI
            else -> SensorManager.SENSOR_DELAY_NORMAL
        }
        try {
            rotationSensor?.let {
                sensorManager?.registerListener(this, it, sensorDelay, mainHandler)
            }
        } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun applyTrackingConfiguration() {
        val mainLooper = android.os.Looper.getMainLooper()
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {}

        registerRotationSensor()

        val gpsIntervalMs = if (highPowerMode) 500L else 1500L
        val gpsMinDistM = if (highPowerMode) 0.0f else 3.0f
        val netIntervalMs = if (highPowerMode) 5000L else 8000L
        val netMinDistM = if (highPowerMode) 15.0f else 25.0f

        try {
            if (locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                locationManager?.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    gpsIntervalMs,
                    gpsMinDistM,
                    this,
                    mainLooper
                )
            }
            if (locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true) {
                locationManager?.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    netIntervalMs,
                    netMinDistM,
                    this,
                    mainLooper
                )
            }
        } catch (_: Exception) {}
    }

    actual fun stopTracking() {
        isTrackingActive = false
        runOnMainLooper {
            try {
                locationManager?.removeUpdates(this)
                sensorManager?.unregisterListener(this)
            } catch (_: Exception) {}
        }
    }

    override fun onLocationChanged(location: Location) {
        val nowMs = SystemClock.elapsedRealtime()
        val isGps = location.provider == LocationManager.GPS_PROVIDER
        val accuracy = if (location.hasAccuracy()) location.accuracy else 999f

        // 1. Nunca permitir que lecturas imprecisas de antenas/Wi-Fi sobrescriban un fix satelital GPS reciente
        if (!isGps) {
            if (lastGpsFixMs > 0L && (nowMs - lastGpsFixMs) < 15_000L) return
            if (lastAcceptedLocation != null && accuracy > 60f) return
        }

        // 2. Descartar lecturas muy degradadas si ya teníamos una posición precisa
        val prev = lastAcceptedLocation
        if (prev != null && (!prev.hasAccuracy() || prev.accuracy <= 45f) && accuracy > 110f) {
            return
        }

        // 3. Filtro cinemático anti-saltos aleatorios (teletransporte > 160 m en pocos segundos)
        if (prev != null && lastAcceptedElapsedMs > 0L) {
            val dtSec = ((nowMs - lastAcceptedElapsedMs) / 1000.0).coerceAtLeast(0.1)
            val jumpMeters = prev.distanceTo(location).toDouble()
            val maxReasonableMeters = maxOf(160.0, dtSec * 65.0)
            if (dtSec < 5.0 && jumpMeters > maxReasonableMeters) {
                if (!isGps || accuracy > 25f) {
                    return
                }
                val prevOutlier = lastOutlierLocation
                if (prevOutlier != null && prevOutlier.distanceTo(location) <= 90f) {
                    consecutiveOutliers++
                } else {
                    consecutiveOutliers = 1
                }
                lastOutlierLocation = location
                if (consecutiveOutliers < 3) {
                    return
                }
            }
        }

        if (isGps) {
            lastGpsFixMs = nowMs
        }
        lastAcceptedLocation = location
        lastAcceptedElapsedMs = nowMs
        lastOutlierLocation = null
        consecutiveOutliers = 0

        val coord = GeoCoord(location.latitude, location.longitude)

        try {
            geomagneticField = GeomagneticField(
                location.latitude.toFloat(),
                location.longitude.toFloat(),
                location.altitude.toFloat(),
                location.time
            )
        } catch (_: Exception) {}

        val speedKmh = (location.speed * 3.6).let { (it * 10.0).roundToInt() / 10.0 }
        val nativeCourseAcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasBearingAccuracy()) {
            location.bearingAccuracyDegrees.toDouble()
        } else {
            null
        }
        val headingRes = headingFusion.onLocationUpdate(
            coord = coord,
            speedKmh = speedKmh,
            horizontalAccuracyM = accuracy.toDouble(),
            nativeCourseDeg = if (location.hasBearing()) location.bearing.toDouble() else null,
            nativeCourseAccuracyDeg = nativeCourseAcc
        )

        if (headingRes.shouldEmitLive) {
            lastLiveEmittedHeading = headingRes.headingDegrees
            lastLiveHeadingEmitMs = nowMs
            _liveHeadingFlow.value = headingRes.headingDegrees
        }

        _telemetryFlow.value = RiderTelemetry(
            coordinate = coord,
            altitudeM = location.altitude,
            speedKmh = speedKmh,
            headingDegrees = headingRes.headingDegrees,
            hasValidHeading = headingRes.hasValidHeading,
            horizontalAccuracyM = location.accuracy.toDouble()
        )
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            val nowMs = SystemClock.elapsedRealtime()
            if (event.accuracy != SensorManager.SENSOR_STATUS_NO_CONTACT) {
                rotationSensorAccuracy = event.accuracy
            }
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)

            // Remapear los ejes del sensor según la orientación visual de la pantalla (cacheada cada 500ms)
            val axisX: Int
            val axisY: Int
            when (getCachedDisplayRotation(nowMs)) {
                Surface.ROTATION_90 -> {
                    axisX = SensorManager.AXIS_Y
                    axisY = SensorManager.AXIS_MINUS_X
                }
                Surface.ROTATION_180 -> {
                    axisX = SensorManager.AXIS_MINUS_X
                    axisY = SensorManager.AXIS_MINUS_Y
                }
                Surface.ROTATION_270 -> {
                    axisX = SensorManager.AXIS_MINUS_Y
                    axisY = SensorManager.AXIS_X
                }
                else -> {
                    axisX = SensorManager.AXIS_X
                    axisY = SensorManager.AXIS_Y
                }
            }

            SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, adjustedMatrix)
            // Evitar inversión de 180° (gimbal lock) cuando el móvil va erguido en el soporte de la moto
            val yWorldZ = adjustedMatrix[7]
            val zWorldZ = adjustedMatrix[8]
            isDeviceUpright = if (isDeviceUpright) {
                yWorldZ > 0.58f || (zWorldZ < -0.15f && yWorldZ > 0.25f)
            } else {
                yWorldZ > 0.70f || (zWorldZ < -0.15f && yWorldZ > 0.35f)
            }
            val finalMatrix = if (isDeviceUpright) {
                SensorManager.remapCoordinateSystem(adjustedMatrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, uprightMatrix)
                uprightMatrix
            } else {
                adjustedMatrix
            }
            SensorManager.getOrientation(finalMatrix, orientation)
            val rawAzimuthDeg = (Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0

            // Corrección de Norte Magnético a Norte Verdadero con la declinación local
            val declination = geomagneticField?.declination ?: 0.0f
            val trueAzimuthDeg = (rawAzimuthDeg + declination + 360.0) % 360.0

            val isReliable = rotationSensorAccuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
            val fusedHeading = headingFusion.onCompassSample(
                rawTrueHeadingDeg = trueAzimuthDeg,
                isReliable = isReliable,
                nowMs = nowMs
            ) ?: return

            // 1. Canal ligero de alta frecuencia (~60 Hz) solo para la rotación visual del mapa/flecha
            val current = _telemetryFlow.value
            val liveDelta = if (lastLiveEmittedHeading < 0.0) {
                999.0
            } else {
                abs(shortestAngleDeltaDeg(lastLiveEmittedHeading, fusedHeading))
            }
            if (liveDelta >= 0.15 && (nowMs - lastLiveHeadingEmitMs >= 14L || lastLiveEmittedHeading < 0.0)) {
                lastLiveHeadingEmitMs = nowMs
                lastLiveEmittedHeading = fusedHeading
                _liveHeadingFlow.value = fusedHeading
            }

            // 2. Telemetría general (TFT / grupo) con throttling conservador para no disparar recomposiciones ni recálculos
            val angularDelta = abs(shortestAngleDeltaDeg(current.headingDegrees, fusedHeading))
            if (!current.hasValidHeading || (angularDelta >= 3.0 && nowMs - lastHeadingEmitMs >= 300L)) {
                lastHeadingEmitMs = nowMs
                _telemetryFlow.value = current.copy(
                    headingDegrees = fusedHeading,
                    hasValidHeading = true
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            rotationSensorAccuracy = accuracy
        }
    }
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
