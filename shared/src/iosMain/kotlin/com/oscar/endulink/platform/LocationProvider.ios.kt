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
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortrait
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIWindow
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.concurrent.Volatile
import kotlin.math.abs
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
    private val headingFusion = HeadingFusionTracker()

    actual val hasLiveHeading: Boolean
        get() = headingFusion.hasValidHeading

    @Volatile
    private var highPowerMode: Boolean = false
    @Volatile
    private var headingFastMode: Boolean = false
    private var lastLocationMs: Long = 0L
    private var lastOrientationSyncMs: Long = 0L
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

    private fun syncHeadingOrientation(nowMs: Long = 0L) {
        if (!NSThread.isMainThread) return
        if (nowMs > 0L && nowMs - lastOrientationSyncMs < 400L) return
        lastOrientationSyncMs = nowMs
        val app = UIApplication.sharedApplication
        val keyWin = app.keyWindow ?: (app.windows.firstOrNull() as? UIWindow)
        val uiOrient = keyWin?.windowScene?.interfaceOrientation ?: app.statusBarOrientation
        val target = when (uiOrient) {
            UIInterfaceOrientationPortraitUpsideDown -> CLDeviceOrientationPortraitUpsideDown
            UIInterfaceOrientationLandscapeRight -> CLDeviceOrientationLandscapeLeft
            UIInterfaceOrientationLandscapeLeft -> CLDeviceOrientationLandscapeRight
            UIInterfaceOrientationPortrait -> CLDeviceOrientationPortrait
            else -> null
        }
        if (target != null && manager.headingOrientation != target) {
            manager.headingOrientation = target
        }
    }

    actual fun startTracking() {
        manager.requestWhenInUseAuthorization()
        seedFromCachedLocation()
        syncHeadingOrientation()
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
        val headingRes = headingFusion.onLocationUpdate(
            coord = coord,
            speedKmh = speedKmh,
            horizontalAccuracyM = acc,
            nativeCourseDeg = loc.course.takeIf { it >= 0.0 }
        )

        if (headingRes.shouldEmitLive) {
            lastLiveEmittedHeading = headingRes.headingDegrees
            lastLiveHeadingEmitMs = nowMs
            _liveHeadingFlow.value = headingRes.headingDegrees
        }

        _telemetryFlow.value = RiderTelemetry(
            coordinate = coord,
            altitudeM = loc.altitude,
            speedKmh = speedKmh,
            headingDegrees = headingRes.headingDegrees,
            hasValidHeading = headingRes.hasValidHeading,
            horizontalAccuracyM = acc
        )
    }

    override fun locationManager(manager: CLLocationManager, didUpdateHeading: CLHeading) {
        val nowMs = Clock.System.now().toEpochMilliseconds()
        syncHeadingOrientation(nowMs)
        val h = if (didUpdateHeading.trueHeading >= 0.0) didUpdateHeading.trueHeading else didUpdateHeading.magneticHeading
        if (h >= 0.0) {
            val isReliable = didUpdateHeading.headingAccuracy in 0.0..35.0
            val fusedHeading = headingFusion.onCompassSample(
                rawTrueHeadingDeg = h,
                isReliable = isReliable,
                nowMs = nowMs
            ) ?: return

            val cur = _telemetryFlow.value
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

            val angularDelta = if (lastEmittedHeading < 0.0) {
                999.0
            } else {
                abs(shortestAngleDeltaDeg(lastEmittedHeading, fusedHeading))
            }
            if (!cur.hasValidHeading || (angularDelta >= 3.0 && nowMs - lastHeadingEmitMs >= 300L)) {
                lastHeadingEmitMs = nowMs
                lastEmittedHeading = fusedHeading
                _telemetryFlow.value = cur.copy(
                    headingDegrees = fusedHeading,
                    hasValidHeading = true
                )
            }
        }
    }

    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
        // Ignorar errores transitorios de señal GPS o autorización pendiente
    }
}

