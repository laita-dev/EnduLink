package com.oscar.endulink.trail

import com.oscar.endulink.bike.BikeMapConfig
import com.oscar.endulink.bike.BikeQr
import com.oscar.endulink.bike.TftWaypointLayout
import com.oscar.endulink.bike.WifiSnapshot
import com.oscar.endulink.tiles.TileMath
import com.oscar.endulink.ui.PlaceSearchEngine
import com.oscar.endulink.ui.findTappedRoute
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.test.*

class RouteNavigatorTest {

    @Test
    fun testCompassBearing() {
        // De sur a norte = 0º / 360º
        val p1 = GeoCoord(40.0, 0.0)
        val p2 = GeoCoord(41.0, 0.0)
        val bNorth = RouteNavigator.compassBearing(p1, p2)
        assertTrue(abs(bNorth - 0.0) < 0.1 || abs(bNorth - 360.0) < 0.1)

        // De oeste a este = 90º
        val p3 = GeoCoord(40.0, 1.0)
        val bEast = RouteNavigator.compassBearing(p1, p3)
        assertTrue(abs(bEast - 90.0) < 1.0)
    }

    @Test
    fun testDMD2OrthogonalProjection() {
        val pts = mutableListOf(
            GPXPoint(40.000, 0.000),
            GPXPoint(40.010, 0.000),
            GPXPoint(40.020, 0.000)
        )
        val stats = GPXParser.computeStats(pts)
        val route = GPXRoute(
            id = "test_1",
            name = "Test Route",
            fileName = "test.gpx",
            points = pts,
            waypoints = emptyList(),
            totalDistanceKm = stats.first,
            elevationGainM = 0.0,
            importedAtEpochMs = 0L
        )

        // Posición del piloto ligeramente al este del segmento (desviado ~100m)
        val rider = GeoCoord(40.005, 0.001)
        val progress = RouteNavigator.calculateProgress(route, rider)

        assertEquals(0, progress.nearestIndex)
        assertTrue(progress.offTrackMeters > 50.0)
        assertTrue(progress.remainingKm > 1.0)

        // Proyección sobre la línea (lon debería ser prácticamente 0.0)
        assertTrue(abs(progress.projectedCoordinate.longitude) < 0.0001)

        // El punto de reconexión debe estar adelantado sobre la traza en sentido de avance (latitud > 40.005)
        assertTrue(progress.reconnectCoordinate.latitude > 40.005)
        // El rumbo directo al punto más cercano debe apuntar al oeste (~270°) desde lon 0.001 hacia 0.000
        assertTrue(abs(progress.bearingToNearestDeg - 270.0) < 3.0)
    }

    @Test
    fun testRoadInstructionNeverRevertsToPassedTurn() {
        val route = CalculatedRoadRoute(
            destinationName = "Destino",
            routeLabel = "Principal",
            destinationCoordinate = GeoCoord(40.020, 0.000),
            coordinates = listOf(
                GeoCoord(40.000, 0.000),
                GeoCoord(40.005, 0.000),
                GeoCoord(40.010, 0.000),
                GeoCoord(40.015, 0.000),
                GeoCoord(40.020, 0.000)
            ),
            distanceKm = 2.2,
            expectedMinutes = 5,
            hasTolls = false,
            firstInstruction = "Gira a la derecha por Calle 1",
            steps = listOf(
                RoadStep(GeoCoord(40.005, 0.000), "Gira a la derecha por Calle 1", 550.0),
                RoadStep(GeoCoord(40.015, 0.000), "Gira a la izquierda por Calle 2", 550.0)
            ),
            asGPXRoute = GPXRoute.fromCoordinates("Destino", listOf(GeoCoord(40.000, 0.000), GeoCoord(40.020, 0.000)))
        )

        // Antes de llegar a Calle 1 (40.004) debe mantener Calle 1
        val beforeFirstTurn = route.currentInstruction(GeoCoord(40.004, 0.000))
        assertNotNull(beforeFirstTurn)
        assertTrue(beforeFirstTurn.contains("Calle 1"), "Antes del cruce debe mantener Calle 1: $beforeFirstTurn")

        // Piloto a 40.006 (ya ha pasado Calle 1 en 40.005 por ~110 m, aunque Calle 1 sigue más cerca que Calle 2 en 40.015)
        val instruction = route.currentInstruction(GeoCoord(40.006, 0.000))
        assertNotNull(instruction)
        assertTrue(instruction.contains("Calle 2"), "Se esperaba la maniobra siguiente (Calle 2) y no volver atrás: $instruction")

        // Offline multi-parada debe avanzar al segundo tramo tras superar la parada 1
        val offline = RoadRouter.buildOfflineRoute(
            stops = listOf(GeoCoord(40.000, 0.000), GeoCoord(40.010, 0.000), GeoCoord(40.020, 0.000)),
            destinationName = "Destino"
        )
        assertNotNull(offline)
        assertTrue(offline.currentInstruction(GeoCoord(40.003, 0.000))?.contains("parada 1") == true)
        assertTrue(offline.currentInstruction(GeoCoord(40.014, 0.000))?.contains("destino") == true)
    }

    @Test
    fun testCrowFliesDirectHeading() {
        val from = GeoCoord(40.0, -3.0)
        val to = GeoCoord(40.0, -2.0)
        val crow = RouteNavigator.computeCrowFlies(from, to, "Pueblo")

        assertEquals("Pueblo", crow.targetName)
        assertTrue(crow.distanceKm > 70.0 && crow.distanceKm < 100.0)
        assertTrue(abs(crow.bearingDeg - 90.0) < 2.0)
    }

    @Test
    fun testFindTappedRouteRotatedHeadingAndPriority() {
        val zoom = 14.0
        val zInt = 14
        val baseTilePx = 256.0
        val center = GeoCoord(40.0, -3.0)
        val viewportW = 1000.0
        val viewportH = 1000.0

        val (cX, cY) = TileMath.latLonToFractionalTile(center.latitude, center.longitude, zInt)
        // Tramo situado ~80 px al ESTE del centro del mapa en coordenadas sin rotar
        val targetGeo = TileMath.fractionalTileToLatLon(cX + 80.0 / baseTilePx, cY, zInt)
        val targetStart = TileMath.fractionalTileToLatLon(cX + 80.0 / baseTilePx, cY - 120.0 / baseTilePx, zInt)
        val targetEnd = TileMath.fractionalTileToLatLon(cX + 80.0 / baseTilePx, cY + 120.0 / baseTilePx, zInt)

        val secondary = GPXRoute(
            id = "sec",
            name = "Secundario",
            fileName = "sec.gpx",
            points = listOf(GPXPoint(targetStart.first, targetStart.second), GPXPoint(targetEnd.first, targetEnd.second)),
            waypoints = emptyList(),
            totalDistanceKm = 1.0,
            elevationGainM = 0.0,
            importedAtEpochMs = 1L,
            color = TrackColor.BLUE,
            isVisible = true
        )
        val active = secondary.copy(id = "act", name = "Activo", color = TrackColor.ORANGE)
        val hidden = GPXRoute(
            id = "hid",
            name = "Oculto",
            fileName = "hid.gpx",
            points = listOf(GPXPoint(center.latitude, center.longitude), GPXPoint(targetGeo.first, targetGeo.second)),
            waypoints = emptyList(),
            totalDistanceKm = 0.5,
            elevationGainM = 0.0,
            importedAtEpochMs = 2L,
            isVisible = false
        )

        // Con heading = 90° (Este apunta ARRIBA en pantalla), el punto al Este cae en (500, 500 - 80) = (500, 420)
        val hitActive = findTappedRoute(
            routes = listOf(hidden, secondary, active),
            activeRouteId = "act",
            tapScreenX = 500.0,
            tapScreenY = 425.0,
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH,
            center = center,
            zoom = zoom,
            headingDeg = 90.0,
            baseTilePx = baseTilePx,
            hitRadiusPx = 24.0
        )
        assertEquals("act", hitActive?.id)

        // Pulsar en (500, 580) (Sur/Oeste tras rotar 90°) no debe capturar ni al track visible ni al oculto
        val missOpposite = findTappedRoute(
            routes = listOf(hidden, secondary, active),
            activeRouteId = "act",
            tapScreenX = 500.0,
            tapScreenY = 580.0,
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH,
            center = center,
            zoom = zoom,
            headingDeg = 90.0,
            baseTilePx = baseTilePx,
            hitRadiusPx = 24.0
        )
        assertNull(missOpposite)
    }

    @Test
    fun testGpxRouteNotesColorsAndLegacyJson() {
        val route = GPXRoute(
            id = "r_notes",
            name = "Enduro Trialera",
            fileName = "trialera.gpx",
            points = listOf(
                GPXPoint(39.15, -0.45, 120.0),
                GPXPoint(39.16, -0.44, 240.0)
            ),
            waypoints = emptyList(),
            totalDistanceKm = 1.4,
            elevationGainM = 120.0,
            importedAtEpochMs = 100L,
            color = TrackColor.YELLOW,
            notes = "Subida rota & piedra suelta"
        )

        val xml = route.toGPXXml()
        val parsed = GPXParser.parse(xml, fallbackName = "fallback", color = TrackColor.PURPLE)
        assertEquals("Enduro Trialera", parsed.name)
        assertEquals("Subida rota & piedra suelta", parsed.notes)
        assertEquals(TrackColor.PURPLE, parsed.color)

        val jsonCodec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val encoded = jsonCodec.encodeToString(route)
        val decoded = jsonCodec.decodeFromString<GPXRoute>(encoded)
        assertEquals(TrackColor.YELLOW, decoded.color)
        assertEquals("Subida rota & piedra suelta", decoded.notes)

        // Simular JSON antiguo sin el campo "notes"
        val legacyJson = """
            {"id":"legacy","name":"Antigua","fileName":"old.gpx","points":[{"latitude":40.0,"longitude":-3.0}],"waypoints":[],"totalDistanceKm":0.0,"elevationGainM":0.0,"importedAtEpochMs":1}
        """.trimIndent()
        val decodedLegacy = jsonCodec.decodeFromString<GPXRoute>(legacyJson)
        assertEquals("", decodedLegacy.notes)
        assertEquals(TrackColor.ORANGE, decodedLegacy.color)
        assertTrue(decodedLegacy.isVisible)
    }

    @Test
    fun testBikeQrRealUrlAndAccountCode() {
        val realUrl = "http://www.carbit.com.cn/down6/645/644/_ylqxos?modelid=37512&sn=g2wy&action=9&ssid=DIRECT-HJ-5G-064441&pwd=12345678&auth=WPA-PSK&name=HJ-064441"
        val parsed = BikeQr.parse(realUrl)
        assertNotNull(parsed)
        assertEquals("DIRECT-HJ-5G-064441", parsed.ssid)
        assertEquals("12345678", parsed.password)
        assertEquals("HJ-064441", parsed.name)
        assertEquals("37512", parsed.model)

        val accountParsed = BikeQr.parse("HJ-064441")
        assertNotNull(accountParsed)
        assertEquals("DIRECT-HJ-5G-064441", accountParsed.ssid)
        assertEquals("12345678", accountParsed.password)

        val numericParsed = BikeQr.parse("064441")
        assertNotNull(numericParsed)
        assertEquals("DIRECT-HJ-5G-064441", numericParsed.ssid)
    }

    @Test
    fun testConfigurableTftAutoZoomAndLegacyConfig() {
        val custom = BikeMapConfig(
            zoom = 14,
            autoZoomBySpeed = true,
            autoZoomLowSpeedKmh = 20,
            autoZoomMidSpeedKmh = 60,
            autoZoomLowLevel = 18,
            autoZoomMidLevel = 16,
            autoZoomHighLevel = 13
        )
        assertEquals(18, custom.resolveEffectiveZoom(10.0))
        assertEquals(16, custom.resolveEffectiveZoom(45.0))
        assertEquals(13, custom.resolveEffectiveZoom(85.0))
        assertEquals(14, custom.copy(autoZoomBySpeed = false).resolveEffectiveZoom(85.0))

        val jsonCodec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val legacyConfigJson = """{"zoom":15,"orientation":"heading","tileMagnification":1.45,"autoZoomBySpeed":true}"""
        val decoded = jsonCodec.decodeFromString<BikeMapConfig>(legacyConfigJson)
        assertEquals(30, decoded.autoZoomLowSpeedKmh)
        assertEquals(17, decoded.autoZoomLowLevel)
    }

    @Test
    fun testOfflineRouteBuilderAndLocalSearch() {
        val origin = GeoCoord(39.150, -0.450)
        val stop = GeoCoord(39.155, -0.445)
        val dest = GeoCoord(39.162, -0.440)
        val offline = RoadRouter.buildOfflineRoute(
            stops = listOf(origin, stop, dest),
            destinationName = "Inicio Track Prueba",
            color = TrackColor.CYAN,
            customSingleLabel = "Enlace"
        )
        assertNotNull(offline)
        assertTrue(offline.isOfflineFallback)
        assertTrue(offline.coordinates.size > 10)
        assertTrue(offline.distanceKm > 1.0)
        assertEquals(2, offline.steps.size)
        assertTrue(offline.firstInstruction?.contains("Rumbo") == true)

        val localWpt = GPXWaypoint(
            id = "w1",
            name = "Fuente Sierra Espadan",
            latitude = 39.85,
            longitude = -0.35
        )
        val offlineResults = PlaceSearchEngine.searchLocalCatalog(
            query = "Espadan",
            near = GeoCoord(39.5, -0.4),
            waypoints = listOf(localWpt)
        )
        assertTrue(offlineResults.any { it.title.contains("Fuente Sierra Espadan") })
    }

    @Test
    fun testTrimRemainingCoordinatesSlicesFromProjection() {
        val coords = listOf(
            GeoCoord(40.000, 0.000),
            GeoCoord(40.010, 0.000),
            GeoCoord(40.020, 0.000),
            GeoCoord(40.030, 0.000)
        )
        val gpx = GPXRoute.fromCoordinates("Enlace", coords)
        val rider = GeoCoord(40.015, 0.000)
        val progress = RouteNavigator.calculateProgress(gpx, rider)

        assertEquals(gpx.id, progress.routeId)
        assertEquals(1, progress.nearestIndex)

        val trimmed = RouteNavigator.trimRemainingCoordinates(
            coordinates = coords,
            progress = progress,
            expectedRouteId = gpx.id
        )
        assertEquals(3, trimmed.size)
        assertTrue(abs(trimmed.first().latitude - 40.015) < 0.0002)
        assertEquals(coords[2], trimmed[1])
        assertEquals(coords[3], trimmed[2])

        // Si el routeId no coincide, devuelve la polilínea completa sin recortar
        val untouched = RouteNavigator.trimRemainingCoordinates(
            coordinates = coords,
            progress = progress,
            expectedRouteId = "otra_ruta_distinta"
        )
        assertEquals(coords, untouched)
    }

    @Test
    fun testWifiSnapshotRecognizesKnownBikeGatewayWithoutSsid() {
        val snap = WifiSnapshot(
            phoneIP = "192.168.55.2",
            gatewayCandidateIP = "192.168.55.1",
            ssid = "<unknown ssid>",
            interfaceName = "wlan0"
        )
        assertFalse(snap.isLikelyBikeWifi(savedQr = null, knownBikeGateway = null))
        assertTrue(snap.isLikelyBikeWifi(savedQr = null, knownBikeGateway = "192.168.55.1"))
    }

    @Test
    fun testTftWaypointProjectionAndCullingAllHeadings() {
        val center = GeoCoord(40.0, -3.0)
        val zoom = 15
        val tileSizePx = (256.0 * 1.45).toFloat()
        val width = 592f
        val height = 816f
        val anchorX = width * 0.5f
        val anchorY = height * 0.67f
        val (cx, cy) = TileMath.latLonToFractionalTile(center.latitude, center.longitude, zoom)

        val headings = listOf(0.0, 90.0, 180.0, 270.0)
        for (hdg in headings) {
            // Waypoint situado 490 px hacia adelante según el rumbo actual
            val rad = hdg * kotlin.math.PI / 180.0
            val aheadFx = cx + (kotlin.math.sin(rad) * 490.0) / tileSizePx
            val aheadFy = cy - (kotlin.math.cos(rad) * 490.0) / tileSizePx
            val (wLat, wLon) = TileMath.fractionalTileToLatLon(aheadFx, aheadFy, zoom)

            val userWpt = GPXWaypoint(
                id = "u1",
                name = "Mi Gasolinera",
                latitude = wLat,
                longitude = wLon,
                symbol = "fuel"
            )
            // Llenar primero 25 waypoints del GPX lejos del usuario para verificar prioridad de etiqueta del usuario
            val routeWpts = (1..25).map { idx ->
                val (rLat, rLon) = TileMath.fractionalTileToLatLon(
                    cx + ((idx % 5) - 2) * 0.25,
                    cy + ((idx / 5) - 2) * 0.25,
                    zoom
                )
                GPXWaypoint(id = "r$idx", name = "GPX $idx", latitude = rLat, longitude = rLon)
            }

            val projected = TftWaypointLayout.computeWaypoints(
                userWaypoints = listOf(userWpt),
                routeWaypoints = routeWpts,
                mapCenter = center,
                zoom = zoom,
                tileSizePx = tileSizePx,
                mapHeadingDeg = hdg,
                anchorX = anchorX,
                anchorY = anchorY,
                width = width,
                height = height,
                scale = 1.0f,
                showLabels = true
            )

            val foundUser = projected.firstOrNull { it.waypoint.id == "u1" }
            assertNotNull(foundUser, "El waypoint al frente debe ser visible con rumbo $hdg°")
            assertTrue(foundUser.showLabel, "El waypoint de usuario debe tener etiqueta garantizada")
            assertTrue(foundUser.screenY in 0f..150f, "Esperado arriba en pantalla TFT: sy=${foundUser.screenY}")
        }
    }
}

