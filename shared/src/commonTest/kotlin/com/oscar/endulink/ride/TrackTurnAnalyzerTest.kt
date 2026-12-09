package com.oscar.endulink.ride

import com.oscar.endulink.trail.CalculatedRoadRoute
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.RoadStep
import com.oscar.endulink.trail.RouteNavigator
import com.oscar.endulink.trail.RouteTerrainProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackTurnAnalyzerTest {

    private fun buildSubdividedLine(waypoints: List<GeoCoord>, stepMeters: Double = 25.0): GPXRoute {
        val coords = mutableListOf<GeoCoord>()
        for (i in 0 until waypoints.lastIndex) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            val dist = a.distanceTo(b)
            val steps = (dist / stepMeters).toInt().coerceAtLeast(1)
            if (i == 0) coords.add(a)
            for (k in 1..steps) {
                val t = k.toDouble() / steps.toDouble()
                coords.add(
                    GeoCoord(
                        latitude = a.latitude + (b.latitude - a.latitude) * t,
                        longitude = a.longitude + (b.longitude - a.longitude) * t
                    )
                )
            }
        }
        return GPXRoute.fromCoordinates(name = "Test Track", coordinates = coords)
    }

    @Test
    fun detectsRightTurnAheadOnGpxTrack() {
        val start = GeoCoord(40.0000, -3.0000)
        val corner = GeoCoord(40.0025, -3.0000) // ~278 m al norte
        val end = GeoCoord(40.0025, -2.9960)    // ~340 m al este (giro 90° derecha)
        val route = buildSubdividedLine(listOf(start, corner, end))
        val progress = RouteNavigator.calculateProgress(route, GeoCoord(40.0005, -3.0000))

        val cue = TrackTurnAnalyzer.computeNextTurn(route, progress)
        assertNotNull(cue)
        assertEquals(TurnDirection.RIGHT, cue.direction)
        assertEquals("Gira a la derecha", cue.instruction)
        assertTrue(cue.distanceMeters in 180..260, "Expected ~220m, got ${cue.distanceMeters}")
    }

    @Test
    fun detectsLeftTurnAheadOnGpxTrack() {
        val start = GeoCoord(40.0000, -3.0000)
        val corner = GeoCoord(40.0020, -3.0000) // norte
        val end = GeoCoord(40.0020, -3.0035)    // oeste (giro 90° izquierda)
        val route = buildSubdividedLine(listOf(start, corner, end))
        val progress = RouteNavigator.calculateProgress(route, GeoCoord(40.0002, -3.0000))

        val cue = TrackTurnAnalyzer.computeNextTurn(route, progress)
        assertNotNull(cue)
        assertEquals(TurnDirection.LEFT, cue.direction)
        assertEquals("Gira a la izquierda", cue.instruction)
    }

    @Test
    fun ignoresGentleBendAndDetectsArriveNearFinish() {
        val p0 = GeoCoord(40.0000, -3.0000)
        val p1 = GeoCoord(40.0020, -3.0000)
        val p2 = GeoCoord(40.0040, -2.9994) // desviación suave (~13°)
        val route = buildSubdividedLine(listOf(p0, p1, p2))
        val progress = RouteNavigator.calculateProgress(route, GeoCoord(40.0002, -3.0000))

        val cue = TrackTurnAnalyzer.computeNextTurn(route, progress)
        assertNotNull(cue)
        assertEquals(TurnDirection.ARRIVE, cue.direction)
        assertEquals("Fin del track", cue.instruction)
    }

    @Test
    fun returnsNullWhenOffTrackBeyondThreshold() {
        val route = buildSubdividedLine(
            listOf(
                GeoCoord(40.0000, -3.0000),
                GeoCoord(40.0025, -3.0000),
                GeoCoord(40.0025, -2.9960)
            )
        )
        val farOffTrack = GeoCoord(40.0010, -2.9960) // ~340 m fuera del track
        val progress = RouteNavigator.calculateProgress(route, farOffTrack)

        assertNull(TrackTurnAnalyzer.computeNextTurn(route, progress))
    }

    @Test
    fun calculatedRoadRouteCurrentTurnCuePreservesDirectionAndDistance() {
        val p0 = GeoCoord(40.0000, -3.0000)
        val p1 = GeoCoord(40.0020, -3.0000)
        val p2 = GeoCoord(40.0020, -2.9970)
        val gpx = GPXRoute.fromCoordinates("Ruta", listOf(p0, p1, p2))
        val roadRoute = CalculatedRoadRoute(
            destinationName = "Destino",
            routeLabel = "Ruta",
            destinationCoordinate = p2,
            coordinates = listOf(p0, p1, p2),
            distanceKm = gpx.totalDistanceKm,
            expectedMinutes = 5,
            hasTolls = false,
            firstInstruction = "En la rotonda, toma la 2ª salida",
            steps = listOf(
                RoadStep(
                    coordinate = p1,
                    instruction = "En la rotonda, toma la 2ª salida",
                    distanceMeters = 220.0,
                    direction = TurnDirection.ROUNDABOUT
                )
            ),
            asGPXRoute = gpx,
            profile = RouteTerrainProfile.ROAD_FAST
        )

        val cue = roadRoute.currentTurnCue(GeoCoord(40.0002, -3.0000))
        assertNotNull(cue)
        assertEquals(TurnDirection.ROUNDABOUT, cue.direction)
        assertTrue(cue.distanceMeters in 170..230, "Expected ~200m, got ${cue.distanceMeters}")
        assertEquals("200 m", NextTurnCue(TurnDirection.RIGHT, "Gira a la derecha", 198, p1).formatDistanceLabel())
        assertEquals("AHORA", NextTurnCue(TurnDirection.RIGHT, "Gira a la derecha", 20, p1).formatDistanceLabel(uppercase = true))
    }
}
