package com.oscar.endulink.platform

import com.oscar.endulink.trail.GeoCoord
import kotlinx.cinterop.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Clock
import platform.CoreLocation.*
import platform.Foundation.NSError
import platform.Foundation.NSThread
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

@OptIn(ExperimentalForeignApi::class)
actual class LocationProvider actual constructor() : NSObject(), CLLocationManagerDelegateProtocol {

    private val _telemetryFlow = MutableStateFlow(RiderTelemetry())
    actual val telemetryFlow: StateFlow<RiderTelemetry> = _telemetryFlow.asStateFlow()

    actual val currentTelemetry: RiderTelemetry
        get() = _telemetryFlow.value

    private val _liveHeadingFlow = MutableStateFlow(0.0)
    actual val liveHeadingFlow: StateFlow<Double> = _liveHeadingFlow.asStateFlow()

    private var manager = CLLocationManager()
    private var currentHeading: Double = 0.0
    private var smoothedHeading: Double = 0.0
    @Volatile
    private var hasHeading: Boolean = false

    actual val hasLiveHeading: Boolean
        get() = hasHeading

    @Volatile
    private var highPowerMode: Boolean = false
    @Volatile
    private var headingFastMode: Boolean = false
    private var lastLocationMs: Long = 0L
    private var lastHeadingSampleMs: Long = 0L
    private var lastLiveHeadingEmitMs: Long = 0L
    private var lastLiveEmittedHeading: Double = -1.0
    private var lastHeadingEmitMs: Long = 0L
    private var lastEmittedHeading: Double = -1.0

    init {
        manager.delegate = this
        manager.activityType = CLActivityTypeOtherNavigation
        applyPowerProfile()
        seedFromCachedLocation()
    }

    private fun seedFromCachedLocation() {
        if (_telemetryFlow.value.coordinate != null) return
        val loc = manager.location ?: return
        if (loc.horizontalAccuracy < 0.0) return
        val coord = loc.coordinate.useContents { GeoCoord(latitude, longitude) }
        if (coord.latitude == 0.0 && coord.longitude == 0.0) return
        _telemetryFlow.value = _telemetryFlow.value.copy(
            coordinate = coord,
            altitudeM = loc.altitude,
            horizontalAccuracyM = loc.horizontalAccuracy
        )
    }

    actual fun setHighPowerMode(enabled: Boolean) {
        if (highPowerMode == enabled) return
        highPowerMode = enabled
        if (NSThread.isMainThread) {
            applyPowerProfile()
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                applyPowerProfile()
            }
        }
    }

    actual fun setHeadingFastMode(enabled: Boolean) {
        if (headingFastMode == enabled) return
        headingFastMode = enabled
        if (NSThread.isMainThread) {
            applyHeadingFilter()
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                applyHeadingFilter()
            }
        }
    }

    private fun applyHeadingFilter() {
        manager.headingFilter = when {
            headingFastMode -> 0.5
            highPowerMode -> 1.5
            else -> 6.0
        }
    }

    private fun applyPowerProfile() {
        if (highPowerMode) {
            manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
            manager.distanceFilter = kCLDistanceFilterNone
            manager.pausesLocationUpdatesAutomatically = false
            manager.allowsBackgroundLocationUpdates = true
            manager.showsBackgroundLocationIndicator = true
        } else {
            manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
            manager.distanceFilter = 5.0
            manager.pausesLocationUpdatesAutomatically = true
            manager.allowsBackgroundLocationUpdates = false
            manager.showsBackgroundLocationIndicator = false
        }
        applyHeadingFilter()
    }

    actual fun startTracking() {
        manager.requestWhenInUseAuthorization()
        seedFromCachedLocation()
        manager.startUpdatingLocation()
        if (CLLocationManager.headingAvailable()) {
            manager.startUpdatingHeading()
        }
    }

    actual fun stopTracking() {
        manager.stopUpdatingLocation()
        manager.stopUpdatingHeading()
    }

    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
        val loc = didUpdateLocations.lastOrNull() as? CLLocation ?: return
        val acc = loc.horizontalAccuracy
        if (acc < 0.0) return

        val prev = _telemetryFlow.value
        val prevCoord = prev.coordinate
        if (prevCoord != null && prev.horizontalAccuracyM in 0.1..45.0 && acc > 110.0) {
            return
        }

        val coord = loc.coordinate.useContents { GeoCoord(latitude, longitude) }
        val nowMs = Clock.System.now().toEpochMilliseconds()
        if (prevCoord != null && lastLocationMs > 0L) {
            val dtSec = ((nowMs - lastLocationMs) / 1000.0).coerceAtLeast(0.1)
            val jumpMeters = prevCoord.distanceTo(coord)
            if (dtSec < 5.0 && jumpMeters > maxOf(160.0, dtSec * 65.0) && acc > 25.0) {
                return
            }
        }
        lastLocationMs = nowMs

        val speedKmh = (loc.speed * 3.6).let { if (it < 0) 0.0 else (it * 10.0).roundToInt() / 10.0 }

        val course = if (loc.course >= 0.0 && speedKmh > 3.0) {
            loc.course
        } else {
            currentHeading
        }

        if (loc.course >= 0.0 && speedKmh > 3.0) {
            hasHeading = true
            _liveHeadingFlow.value = course
        }

        _telemetryFlow.value = RiderTelemetry(
            coordinate = coord,
            altitudeM = loc.altitude,
            speedKmh = speedKmh,
            headingDegrees = course,
            hasValidHeading = loc.course >= 0.0 || hasHeading,
            horizontalAccuracyM = acc
        )
    }

    override fun locationManager(manager: CLLocationManager, didUpdateHeading: CLHeading) {
        val h = if (didUpdateHeading.trueHeading >= 0.0) didUpdateHeading.trueHeading else didUpdateHeading.magneticHeading
        if (h >= 0.0) {
            val nowMs = Clock.System.now().toEpochMilliseconds()
            if (!hasHeading) {
                smoothedHeading = h
                hasHeading = true
            } else {
                val dtSec = if (lastHeadingSampleMs > 0L) {
                    ((nowMs - lastHeadingSampleMs) / 1000.0).coerceIn(0.005, 0.25)
                } else {
                    0.02
                }
                val alpha = 1.0 - exp(-dtSec / 0.085)
                val diff = ((h - smoothedHeading + 540.0) % 360.0) - 180.0
                smoothedHeading = (smoothedHeading + diff * alpha + 360.0) % 360.0
            }
            lastHeadingSampleMs = nowMs
            currentHeading = smoothedHeading
            val cur = _telemetryFlow.value
            if (cur.speedKmh <= 5.0) {
                val liveDelta = if (lastLiveEmittedHeading < 0.0) 999.0 else abs(((currentHeading - lastLiveEmittedHeading + 540.0) % 360.0) - 180.0)
                if (liveDelta >= 0.15 && (nowMs - lastLiveHeadingEmitMs >= 14L || lastLiveEmittedHeading < 0.0)) {
                    lastLiveHeadingEmitMs = nowMs
                    lastLiveEmittedHeading = currentHeading
                    _liveHeadingFlow.value = currentHeading
                }
            }
            val angularDelta = if (lastEmittedHeading < 0.0) 999.0 else abs(((currentHeading - lastEmittedHeading + 540.0) % 360.0) - 180.0)
            if (cur.speedKmh <= 5.0 && (!cur.hasValidHeading || (angularDelta >= 3.0 && nowMs - lastHeadingEmitMs >= 300L))) {
                lastHeadingEmitMs = nowMs
                lastEmittedHeading = currentHeading
                _telemetryFlow.value = cur.copy(
                    headingDegrees = currentHeading,
                    hasValidHeading = true
                )
            }
        }
    }

    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
        // Ignorar errores transitorios de señal GPS o autorización pendiente
    }
}

