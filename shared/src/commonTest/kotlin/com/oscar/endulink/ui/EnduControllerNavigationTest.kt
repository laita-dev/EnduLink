package com.oscar.endulink.ui

import com.oscar.endulink.trail.CalculatedRoadRoute
import com.oscar.endulink.trail.GPXPoint
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.RouteTerrainProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnduControllerNavigationTest {

    private fun sampleCalculatedRoute(label: String): CalculatedRoadRoute {
        val start = GeoCoord(41.30, 2.00)
        val end = GeoCoord(41.35, 2.05)
        val gpx = GPXRoute(
            id = "id_$label",
            name = label,
            fileName = "$label.gpx",
            points = listOf(
                GPXPoint(start.latitude, start.longitude, 10.0, cumulativeKm = 0.0),
                GPXPoint(end.latitude, end.longitude, 20.0, cumulativeKm = 10.0)
            ),
            waypoints = emptyList(),
            totalDistanceKm = 10.0,
            elevationGainM = 50.0,
            importedAtEpochMs = 1_700_000_000_000L
        )
        return CalculatedRoadRoute(
            destinationName = "Loop",
            routeLabel = label,
            destinationCoordinate = end,
            coordinates = listOf(start, end),
            distanceKm = 10.0,
            expectedMinutes = 15,
            hasTolls = false,
            firstInstruction = null,
            asGPXRoute = gpx,
            profile = RouteTerrainProfile.ROAD_FAST
        )
    }

    @Test
    fun commitRouteSelectionKeepsOnlySelectedOption() {
        val opt0 = sampleCalculatedRoute("Loop NE")
        val opt1 = sampleCalculatedRoute("Loop SE")
        val opt2 = sampleCalculatedRoute("Loop W")
        val options = listOf(opt0, opt1, opt2)

        val committed = EnduController.commitRouteSelection(options, selectedIndex = 1)
        assertEquals(1, committed.size)
        assertEquals("Loop SE", committed.first().routeLabel)
    }

    @Test
    fun commitRouteSelectionHandlesOutOfRangeAndSingleOrEmpty() {
        val opt0 = sampleCalculatedRoute("Loop NE")
        val opt1 = sampleCalculatedRoute("Loop SE")

        val fallback = EnduController.commitRouteSelection(listOf(opt0, opt1), selectedIndex = 99)
        assertEquals(listOf(opt0), fallback)

        val single = EnduController.commitRouteSelection(listOf(opt0), selectedIndex = 0)
        assertEquals(listOf(opt0), single)

        val empty = EnduController.commitRouteSelection(emptyList(), selectedIndex = 0)
        assertTrue(empty.isEmpty())
    }
}
