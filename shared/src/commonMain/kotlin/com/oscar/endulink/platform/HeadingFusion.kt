package com.oscar.endulink.platform

import com.oscar.endulink.trail.GeoCoord
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

fun normalizeDegrees(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

fun shortestAngleDeltaDeg(fromDeg: Double, toDeg: Double): Double =
    ((toDeg - fromDeg + 540.0) % 360.0) - 180.0

/**
 * Calcula el rumbo geodésico inicial (azimut verdadero en [0, 360)) desde [from] hacia [to].
 */
fun bearingBetween(from: GeoCoord, to: GeoCoord): Double {
    val lat1 = from.latitude * PI / 180.0
    val lat2 = to.latitude * PI / 180.0
    val dLon = (to.longitude - from.longitude) * PI / 180.0
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return normalizeDegrees(atan2(y, x) * 180.0 / PI)
}

data class HeadingLocationResult(
    val headingDegrees: Double,
    val hasValidHeading: Boolean,
    val shouldEmitLive: Boolean,
    val usingGpsCourse: Boolean
)

/**
 * Fusión unificada (Android + iOS) de rumbo GPS en movimiento y brújula en parado/baja velocidad.
 * - Evita oscilaciones entre GPS y magnetómetro aplicando histéresis de velocidad (4.0 km/h / 2.2 km/h).
 * - Sincroniza el último rumbo GPS válido para que al detenerse en un cruce no salte a 0° Norte.
 * - Calcula rumbo geodésico entre fixes consecutivos si el chip GPS no entrega course/bearing fiable.
 * - Descarta lecturas magnéticas no fiables cuando ya existe un rumbo previo válido.
 */
class HeadingFusionTracker {

    companion object {
        const val GPS_ENTER_SPEED_KMH = 4.0
        const val GPS_EXIT_SPEED_KMH = 2.2
        private const val MIN_GEODESIC_STEP_M = 4.5
        private const val MAX_GEODESIC_ACC_M = 22.0
        private const val MAX_NATIVE_COURSE_ACC_DEG = 45.0
        private const val COMPASS_TAU_SEC = 0.085
    }

    var usingGpsCourse: Boolean = false
        private set

    var hasValidHeading: Boolean = false
        private set

    var currentHeadingDeg: Double = 0.0
        private set

    private var lastAnchorCoord: GeoCoord? = null
    private var lastCompassMs: Long = 0L

    fun onLocationUpdate(
        coord: GeoCoord,
        speedKmh: Double,
        horizontalAccuracyM: Double,
        nativeCourseDeg: Double?,
        nativeCourseAccuracyDeg: Double? = null
    ): HeadingLocationResult {
        usingGpsCourse = if (usingGpsCourse) {
            speedKmh >= GPS_EXIT_SPEED_KMH
        } else {
            speedKmh >= GPS_ENTER_SPEED_KMH
        }

        var resolvedGpsCourse: Double? = null
        if (usingGpsCourse) {
            val nativeOk = nativeCourseDeg != null &&
                nativeCourseDeg >= 0.0 &&
                !nativeCourseDeg.isNaN() &&
                (nativeCourseAccuracyDeg == null || nativeCourseAccuracyDeg <= MAX_NATIVE_COURSE_ACC_DEG)
            if (nativeOk) {
                resolvedGpsCourse = normalizeDegrees(nativeCourseDeg!!)
                if (horizontalAccuracyM <= MAX_GEODESIC_ACC_M) {
                    lastAnchorCoord = coord
                }
            } else {
                val anchor = lastAnchorCoord
                if (anchor != null && horizontalAccuracyM <= MAX_GEODESIC_ACC_M && anchor.distanceTo(coord) >= MIN_GEODESIC_STEP_M) {
                    resolvedGpsCourse = bearingBetween(anchor, coord)
                    lastAnchorCoord = coord
                } else if (anchor == null && horizontalAccuracyM <= 25.0) {
                    lastAnchorCoord = coord
                }
            }
        } else if (horizontalAccuracyM <= 20.0) {
            lastAnchorCoord = coord
        }

        val emittedLive = if (resolvedGpsCourse != null) {
            if (!hasValidHeading) {
                currentHeadingDeg = resolvedGpsCourse
                hasValidHeading = true
            } else {
                val delta = shortestAngleDeltaDeg(currentHeadingDeg, resolvedGpsCourse)
                currentHeadingDeg = normalizeDegrees(currentHeadingDeg + delta * 0.70)
            }
            true
        } else {
            false
        }

        return HeadingLocationResult(
            headingDegrees = currentHeadingDeg,
            hasValidHeading = hasValidHeading,
            shouldEmitLive = emittedLive,
            usingGpsCourse = usingGpsCourse
        )
    }

    /**
     * Procesa una muestra de brújula/giroscopio.
     * Devuelve el nuevo rumbo suavizado o `null` si debe ignorarse (por ir en modo GPS o por baja fiabilidad).
     */
    fun onCompassSample(
        rawTrueHeadingDeg: Double,
        isReliable: Boolean,
        nowMs: Long
    ): Double? {
        if (rawTrueHeadingDeg.isNaN() || rawTrueHeadingDeg < 0.0) return null
        if (usingGpsCourse) {
            lastCompassMs = nowMs
            return null
        }
        if (!isReliable && hasValidHeading) {
            return null
        }

        val normalized = normalizeDegrees(rawTrueHeadingDeg)
        if (!hasValidHeading) {
            currentHeadingDeg = normalized
            hasValidHeading = true
        } else {
            val dtSec = if (lastCompassMs > 0L && nowMs > lastCompassMs) {
                ((nowMs - lastCompassMs) / 1000.0).coerceIn(0.005, 0.25)
            } else {
                0.02
            }
            val alpha = 1.0 - exp(-dtSec / COMPASS_TAU_SEC)
            val delta = shortestAngleDeltaDeg(currentHeadingDeg, normalized)
            currentHeadingDeg = normalizeDegrees(currentHeadingDeg + delta * alpha)
        }
        lastCompassMs = nowMs
        return currentHeadingDeg
    }
}
