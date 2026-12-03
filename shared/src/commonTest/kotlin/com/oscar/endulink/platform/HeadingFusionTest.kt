package com.oscar.endulink.platform

import com.oscar.endulink.trail.GeoCoord
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeadingFusionTest {

    @Test
    fun testBearingBetweenCardinalDirections() {
        val origin = GeoCoord(40.0, -3.0)
        val north = GeoCoord(40.01, -3.0)
        val east = GeoCoord(40.0, -2.99)
        val south = GeoCoord(39.99, -3.0)
        val west = GeoCoord(40.0, -3.01)

        assertTrue(abs(shortestAngleDeltaDeg(0.0, bearingBetween(origin, north))) < 0.5)
        assertTrue(abs(shortestAngleDeltaDeg(90.0, bearingBetween(origin, east))) < 0.5)
        assertTrue(abs(shortestAngleDeltaDeg(180.0, bearingBetween(origin, south))) < 0.5)
        assertTrue(abs(shortestAngleDeltaDeg(270.0, bearingBetween(origin, west))) < 0.5)
    }

    @Test
    fun testGpsHysteresisAndStopPreservesHeading() {
        val fusion = HeadingFusionTracker()

        // Parado inicialmente: acepta brújula fiable
        val stationary = fusion.onCompassSample(rawTrueHeadingDeg = 90.0, isReliable = true, nowMs = 1000L)
        assertNotNull(stationary)
        assertEquals(90.0, stationary, 0.1)

        // Sube por encima de 4.0 km/h -> entra en modo GPS y actualiza rumbo
        val moving = fusion.onLocationUpdate(
            coord = GeoCoord(40.0, -3.0),
            speedKmh = 12.0,
            horizontalAccuracyM = 5.0,
            nativeCourseDeg = 180.0
        )
        assertTrue(moving.usingGpsCourse)
        assertTrue(moving.shouldEmitLive)
        assertTrue(moving.headingDegrees in 140.0..185.0)

        // Segundo fix a 180° termina de converger y las lecturas magnéticas se ignoran en marcha
        val moving2 = fusion.onLocationUpdate(
            coord = GeoCoord(39.9995, -3.0),
            speedKmh = 14.0,
            horizontalAccuracyM = 5.0,
            nativeCourseDeg = 180.0
        )
        assertTrue(moving2.headingDegrees in 165.0..185.0)
        assertNull(fusion.onCompassSample(rawTrueHeadingDeg = 20.0, isReliable = true, nowMs = 2000L))

        // Desacelera a 3.0 km/h (histéresis): sigue en modo GPS sin saltar a brújula
        val slowing = fusion.onLocationUpdate(
            coord = GeoCoord(39.9994, -3.0),
            speedKmh = 3.0,
            horizontalAccuracyM = 5.0,
            nativeCourseDeg = 180.0
        )
        assertTrue(slowing.usingGpsCourse)

        // Se detiene en cruce (< 2.2 km/h): conserva el último rumbo real (no salta a 0° Norte)
        val stopped = fusion.onLocationUpdate(
            coord = GeoCoord(39.9994, -3.0),
            speedKmh = 0.0,
            horizontalAccuracyM = 5.0,
            nativeCourseDeg = null
        )
        assertFalse(stopped.usingGpsCourse)
        assertTrue(stopped.hasValidHeading)
        assertTrue(abs(shortestAngleDeltaDeg(180.0, stopped.headingDegrees)) < 15.0)

        // Lectura magnética no fiable (interferencia de manillar) se descarta
        assertNull(fusion.onCompassSample(rawTrueHeadingDeg = 10.0, isReliable = false, nowMs = 3000L))
    }

    @Test
    fun testGeodesicFallbackAndWraparound() {
        val fusion = HeadingFusionTracker()
        // Primer fix en marcha sin bearing nativo: fija ancla
        val first = fusion.onLocationUpdate(
            coord = GeoCoord(40.0, -3.0),
            speedKmh = 8.0,
            horizontalAccuracyM = 6.0,
            nativeCourseDeg = null
        )
        assertFalse(first.shouldEmitLive)

        // Segundo fix ~111 m hacia el Oeste (270°) sin bearing nativo -> calcula rumbo geodésico
        val second = fusion.onLocationUpdate(
            coord = GeoCoord(40.0, -3.0013),
            speedKmh = 9.0,
            horizontalAccuracyM = 6.0,
            nativeCourseDeg = null
        )
        assertTrue(second.shouldEmitLive)
        assertTrue(abs(shortestAngleDeltaDeg(270.0, second.headingDegrees)) < 2.0)

        // Cruce por 358° -> 2° sin salto inverso
        val wrapFusion = HeadingFusionTracker()
        wrapFusion.onCompassSample(358.0, isReliable = true, nowMs = 1000L)
        val next = wrapFusion.onCompassSample(2.0, isReliable = true, nowMs = 1100L)
        assertNotNull(next)
        assertTrue(next > 358.0 || next < 3.0)
    }
}
