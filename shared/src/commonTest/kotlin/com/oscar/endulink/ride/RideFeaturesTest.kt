package com.oscar.endulink.ride

import com.oscar.endulink.trail.GPXPoint
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.SettingsStore
import com.oscar.endulink.trail.TrackProgress
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RideFeaturesTest {

    private fun buildSampleRoute(points: List<GPXPoint>, id: String = "route_1"): GPXRoute {
        val totalKm = points.lastOrNull()?.cumulativeKm ?: 0.0
        return GPXRoute(
            id = id,
            name = "Track Test",
            fileName = "test.gpx",
            points = points,
            waypoints = emptyList(),
            totalDistanceKm = totalKm,
            elevationGainM = 200.0,
            importedAtEpochMs = 1_700_000_000_000L
        )
    }

    @Test
    fun computeProgressCalculatesKilometersAndPercentAccurately() {
        val pts = listOf(
            GPXPoint(40.0, -3.0, 800.0, cumulativeKm = 0.0),
            GPXPoint(40.05, -3.0, 850.0, cumulativeKm = 10.0),
            GPXPoint(40.10, -3.0, 900.0, cumulativeKm = 20.0)
        )
        val route = buildSampleRoute(pts)
        val tp = TrackProgress(
            nearestIndex = 1,
            offTrackMeters = 5.0,
            remainingKm = 5.0,
            projectedCoordinate = GeoCoord(40.075, -3.0),
            reconnectCoordinate = GeoCoord(40.075, -3.0),
            bearingToReconnectDeg = 0.0,
            routeId = route.id
        )

        val prog = RouteProgressCalculator.computeProgress(route, tp)
        assertNotNull(prog)
        assertEquals(15.0, prog.traveledKm, 0.01)
        assertEquals(5.0, prog.remainingKm, 0.01)
        assertEquals(20.0, prog.totalKm, 0.01)
        assertEquals(75, prog.percent)
    }

    @Test
    fun computeProgressRejectsMismatchedRouteId() {
        val pts = listOf(
            GPXPoint(40.0, -3.0, 800.0, cumulativeKm = 0.0),
            GPXPoint(40.05, -3.0, 850.0, cumulativeKm = 10.0)
        )
        val route = buildSampleRoute(pts, id = "route_a")
        val tpOther = TrackProgress(
            nearestIndex = 0,
            offTrackMeters = 3.0,
            remainingKm = 4.0,
            projectedCoordinate = GeoCoord(40.02, -3.0),
            reconnectCoordinate = GeoCoord(40.02, -3.0),
            bearingToReconnectDeg = 0.0,
            routeId = "route_b"
        )

        assertNull(RouteProgressCalculator.computeProgress(route, tpOther))
    }

    @Test
    fun computeSlopeWarningDetectsUpcomingClimbAndDescentAndFiltersNoise() {
        // Rampa de subida del +16% a 120 m por delante (16 m de subida en 100 m horizontales)
        val climbPoints = listOf(
            GPXPoint(40.000, -3.0, 1000.0, cumulativeKm = 0.00),
            GPXPoint(40.001, -3.0, 1001.0, cumulativeKm = 0.12),
            GPXPoint(40.002, -3.0, 1017.0, cumulativeKm = 0.22),
            GPXPoint(40.003, -3.0, 1018.0, cumulativeKm = 0.35)
        )
        val climbRoute = buildSampleRoute(climbPoints)
        val tpAtStart = TrackProgress(
            nearestIndex = 0,
            offTrackMeters = 8.0,
            remainingKm = 0.35,
            projectedCoordinate = climbPoints.first().coordinate,
            reconnectCoordinate = climbPoints.first().coordinate,
            bearingToReconnectDeg = 0.0,
            routeId = climbRoute.id
        )

        val climbWarn = RouteProgressCalculator.computeSlopeWarning(
            route = climbRoute,
            trackProgress = tpAtStart,
            thresholdPct = 12
        )
        assertNotNull(climbWarn)
        assertTrue(climbWarn.isClimb)
        assertEquals(16, climbWarn.gradePercent)
        assertEquals(120, climbWarn.distanceAheadMeters)

        // Si el piloto está fuera del track (> 90 m), no debe lanzar avisos falsos de rampa
        val tpFarOff = tpAtStart.copy(offTrackMeters = 140.0)
        assertNull(RouteProgressCalculator.computeSlopeWarning(climbRoute, tpFarOff, thresholdPct = 12))

        // Bajada fuerte del -15% a 100 m por delante (-15 m en 100 m)
        val descentPoints = listOf(
            GPXPoint(40.000, -3.0, 1200.0, cumulativeKm = 0.00),
            GPXPoint(40.001, -3.0, 1200.0, cumulativeKm = 0.10),
            GPXPoint(40.002, -3.0, 1185.0, cumulativeKm = 0.20)
        )
        val descentRoute = buildSampleRoute(descentPoints, id = "route_desc")
        val tpDesc = tpAtStart.copy(remainingKm = 0.20, routeId = "route_desc")
        val descWarn = RouteProgressCalculator.computeSlopeWarning(descentRoute, tpDesc, thresholdPct = 12)
        assertNotNull(descWarn)
        assertFalse(descWarn.isClimb)
        assertEquals(-15, descWarn.gradePercent)

        // Ruido pequeño (< 6 m de desnivel) no debe disparar falso positivo
        val noisyPoints = listOf(
            GPXPoint(40.000, -3.0, 900.0, cumulativeKm = 0.00),
            GPXPoint(40.001, -3.0, 904.0, cumulativeKm = 0.02),
            GPXPoint(40.002, -3.0, 901.0, cumulativeKm = 0.10)
        )
        val noisyRoute = buildSampleRoute(noisyPoints, id = "route_noisy")
        val tpNoisy = tpAtStart.copy(remainingKm = 0.10, routeId = "route_noisy")
        assertNull(RouteProgressCalculator.computeSlopeWarning(noisyRoute, tpNoisy, thresholdPct = 12))
    }

    @Test
    fun sunCalculatorComputesDaylightSunsetWarningAndGradualNightMode() {
        val madridTz = TimeZone.of("Europe/Madrid")
        val madridLat = 40.4168
        val madridLon = -3.7038

        // Mediodía en junio: pleno sol, factor noche 0 y sin aviso de ocaso
        val middayJune = LocalDateTime(2026, 6, 21, 14, 0, 0).toInstant(madridTz).toEpochMilliseconds()
        val infoMidday = SunCalculator.compute(
            latitude = madridLat,
            longitude = madridLon,
            nowEpochMs = middayJune,
            warningMinutes = 60,
            timeZone = madridTz
        )
        assertEquals(0f, infoMidday.rawNightFactor, 0.001f)
        assertFalse(infoMidday.isWarningActive)
        assertTrue(infoMidday.minutesToSunset > 360)

        // 25 minutos antes del ocaso calculado ese mismo día: aviso activo y transición gradual iniciada
        val nearSunsetMs = infoMidday.sunsetEpochMs - 25 * 60_000L
        val infoDusk = SunCalculator.compute(
            latitude = madridLat,
            longitude = madridLon,
            nowEpochMs = nearSunsetMs,
            warningMinutes = 60,
            timeZone = madridTz
        )
        assertTrue(infoDusk.isWarningActive)
        assertTrue(infoDusk.minutesToSunset in 23..27)
        assertTrue(infoDusk.rawNightFactor > 0.01f && infoDusk.rawNightFactor < 0.35f)

        // Noche cerrada (2 horas después del ocaso): factor nocturno máximo
        val fullNightMs = infoMidday.sunsetEpochMs + 120 * 60_000L
        val infoNight = SunCalculator.compute(
            latitude = madridLat,
            longitude = madridLon,
            nowEpochMs = fullNightMs,
            warningMinutes = 60,
            timeZone = madridTz
        )
        assertEquals(0.44f, infoNight.rawNightFactor, 0.01f)

        // RideInfo respeta el interruptor ON/OFF de modo noche gradual
        val disabledRide = RideInfo(
            settings = RideSettings(gradualNightModeEnabled = false),
            daylight = infoNight
        )
        assertEquals(0f, disabledRide.effectiveNightFactor, 0.0001f)

        val enabledRide = RideInfo(
            settings = RideSettings(gradualNightModeEnabled = true),
            daylight = infoNight
        )
        assertEquals(0.44f, enabledRide.effectiveNightFactor, 0.01f)
    }

    @Test
    fun settingsStoreDecodesLegacyAndNormalizedRideSettings() {
        // Instalación previa sin campo rideSettings en user_settings.json
        val legacyJson = """{"selectedLayerRaw":"carreteras","lanTestingDefaultApplied":true}"""
        val decodedLegacy = SettingsStore.decodeSettings(legacyJson)
        assertEquals(RouteProgressFormat.PROGRESS_BAR, decodedLegacy.rideSettings.progressFormat)
        assertFalse(decodedLegacy.rideSettings.gradualNightModeEnabled)
        assertTrue(decodedLegacy.rideSettings.showSlopeWarnings)
        assertTrue(decodedLegacy.rideSettings.showSunsetWarning)

        // Valores personalizados y fuera de rango normalizados automáticamente
        val customJson = """
            {
              "selectedLayerRaw": "osmand",
              "lanTestingDefaultApplied": true,
              "rideSettings": {
                "progressFormat": "COMPACT",
                "showSlopeWarnings": true,
                "slopeWarningThresholdPct": 99,
                "showSunsetWarning": true,
                "sunsetWarningMinutes": 5,
                "gradualNightModeEnabled": true
              }
            }
        """.trimIndent()
        val decodedCustom = SettingsStore.decodeSettings(customJson)
        assertEquals(RouteProgressFormat.COMPACT, decodedCustom.rideSettings.progressFormat)
        assertEquals(25, decodedCustom.rideSettings.slopeWarningThresholdPct)
        assertEquals(15, decodedCustom.rideSettings.sunsetWarningMinutes)
        assertTrue(decodedCustom.rideSettings.gradualNightModeEnabled)
    }
}
