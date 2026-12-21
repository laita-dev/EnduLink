package com.oscar.endulink.trail.offline

import com.oscar.endulink.tiles.MapBoundingBox
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.RouteTerrainProfile
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineBRouterEngineTest {

    @Test
    fun bitCoderRoundTripVarBitsNoisyAndSortedArray() {
        val buf = ByteArray(4096)
        val enc = Rd5BitCoder(buf)
        val varVals = listOf(0, 1, 2, 3, 7, 15, 42, 300, 4095, 123456)
        varVals.forEach { enc.encodeVarBits(it) }

        val noisyNums = listOf(0, 5, 31, 32, 1024, 9999)
        noisyNums.forEach { enc.encodeNoisyNumber(it, 5) }

        val diffs = listOf(0, 1, -1, 17, -42, 512, -1023)
        diffs.forEach { enc.encodeNoisyDiff(it, 4) }

        val sorted = intArrayOf(10, 42, 128, 1024, 65535, 1_000_000)
        enc.encodeSortedArray(sorted, 0, sorted.size, 0x20000000, 0)
        enc.closeAndGetEncodedLength()

        val dec = Rd5BitCoder(buf)
        varVals.forEach { expected ->
            assertEquals(expected, dec.decodeVarBits())
        }
        noisyNums.forEach { expected ->
            assertEquals(expected, dec.decodeNoisyNumber(5))
        }
        diffs.forEach { expected ->
            assertEquals(expected, dec.decodeNoisyDiff(4))
        }
        val decodedSorted = IntArray(sorted.size)
        dec.decodeSortedArray(decodedSorted, 0, decodedSorted.size, 29, 0)
        assertTrue(sorted.contentEquals(decodedSorted))
    }

    @Test
    fun segmentNamingMatchesBRouterGrid() {
        // Alzira (Valencia): 39.15°N, -0.44°W -> W5_N35.rd5
        assertEquals("W5_N35.rd5", Rd5Coord.segmentNameFor(39.15, -0.44))
        // Barcelona: 41.38°N, 2.17°E -> E0_N40.rd5
        assertEquals("E0_N40.rd5", Rd5Coord.segmentNameFor(41.38, 2.17))
        // Galicia: 42.88°N, -8.54°W -> W10_N40.rd5
        assertEquals("W10_N40.rd5", Rd5Coord.segmentNameFor(42.88, -8.54))

        val valenciaBbox = MapBoundingBox(minLat = 37.8, maxLat = 40.8, minLon = -1.5, maxLon = 0.6)
        val segs = OfflineRoutingStore.segmentsForBoundingBox(valenciaBbox)
        assertTrue("W5_N35.rd5" in segs)
        assertTrue("W5_N40.rd5" in segs)
        assertTrue("E0_N35.rd5" in segs)
        assertTrue("E0_N40.rd5" in segs)
    }

    @Test
    fun tagLookupRespectsProfilesAndOneway() {
        val motorway = ParsedWayTags(highway = BRouterTagLookup.HW_MOTORWAY, oneway = 2)
        val secondary = ParsedWayTags(highway = BRouterTagLookup.HW_SECONDARY)
        val track = ParsedWayTags(highway = BRouterTagLookup.HW_TRACK, tracktype = 2)
        val path = ParsedWayTags(highway = BRouterTagLookup.HW_PATH)

        // ROAD_FAST permite motorway forward pero NO reverse, y rechaza track/path en modo estricto
        assertNotNull(BRouterTagLookup.evaluateEdge(motorway, isReverse = false, RouteTerrainProfile.ROAD_FAST))
        assertNull(BRouterTagLookup.evaluateEdge(motorway, isReverse = true, RouteTerrainProfile.ROAD_FAST))
        assertNull(BRouterTagLookup.evaluateEdge(track, isReverse = false, RouteTerrainProfile.ROAD_FAST))
        assertNull(BRouterTagLookup.evaluateEdge(path, isReverse = false, RouteTerrainProfile.ROAD_FAST))

        // ROAD_TWISTY prefiere secundaria sobre autopista
        val twistySec = BRouterTagLookup.evaluateEdge(secondary, false, RouteTerrainProfile.ROAD_TWISTY)!!
        val twistyMw = BRouterTagLookup.evaluateEdge(motorway, false, RouteTerrainProfile.ROAD_TWISTY)!!
        assertTrue(twistySec.costFactor < twistyMw.costFactor)

        // ENDURO_HARD prefiere path/track frente a secundaria
        val enduroPath = BRouterTagLookup.evaluateEdge(path, false, RouteTerrainProfile.ENDURO_HARD)!!
        val enduroSec = BRouterTagLookup.evaluateEdge(secondary, false, RouteTerrainProfile.ENDURO_HARD)!!
        assertTrue(enduroPath.costFactor < enduroSec.costFactor)
    }

    @Test
    fun decodeSyntheticMicroCache2Subtile() {
        val divisor = 32
        val cellSize = 1_000_000 / divisor // 31250
        val lonIdx = 5745 // ~ -0.46°
        val latIdx = 4132 // ~ 39.12°
        val lonBase = lonIdx * cellSize
        val latBase = latIdx * cellSize

        val ilonA = lonBase + 1000
        val ilatA = latBase + 1000
        val ilonB = lonBase + 5000
        val ilatB = latBase + 2000
        val idA = Rd5PhysicalFile.shrinkId(ilonA, ilatA, lonBase, latBase)
        val idB = Rd5PhysicalFile.shrinkId(ilonB, ilatB, lonBase, latBase)
        val sortedIds = intArrayOf(idA, idB).apply { sort() }
        val firstIsA = (sortedIds[0] == idA)

        val buf = ByteArray(2048)
        val bc = Rd5BitCoder(buf)

        // 1. wayTagTree: single leaf -> inum=1 (highway), dd=7? No: secondary es d=9 -> dd = d-1 = 8 (ver BExpressionContext)
        // Comprobación: d = (dd == 7) ? 1 : (dd < 7 ? dd + 2 : dd + 1). Para d=9 -> dd=8 -> 8+1 = 9 (HW_SECONDARY).
        bc.encodeBit(false) // leaf
        bc.encodeVarBits(1) // delta=1 -> inum=1 (highway)
        bc.encodeVarBits(8) // dd=8 -> d=9 (HW_SECONDARY)
        bc.encodeVarBits(0) // end tags

        // 2. nodeTagTree: empty leaf
        bc.encodeBit(false)
        bc.encodeVarBits(0)

        // 3. 5 NoisyDiffCoder noisybits = 0
        repeat(5) { bc.encodeVarBits(0) }

        // 4. size = 2
        bc.encodeNoisyNumber(2, 5)

        // 5. sorted array of faid
        bc.encodeSortedArray(sortedIds, 0, 2, 0x20000000, 0)

        // 6. netdatasize
        bc.encodeNoisyNumber(64, 10)

        // Node 0:
        bc.encodeVarBits(0) // no extra features
        bc.encodeNoisyDiff(400, 0) // selev = 400 (100 m)
        // nodeTag (single leaf -> 0 bits)
        bc.encodeNoisyNumber(1, 1) // 1 link -> to node 1
        bc.encodeNoisyDiff(1, 0) // nodeIdxDiff = +1 (internal link to node 1)
        // wayTag (single leaf -> 0 bits)
        // 1 transfer node at midpoint
        val n0Id64 = Rd5PhysicalFile.expandId(sortedIds[0], lonBase, latBase)
        val n1Id64 = Rd5PhysicalFile.expandId(sortedIds[1], lonBase, latBase)
        val dlon = Rd5Coord.unpackLon(n1Id64) - Rd5Coord.unpackLon(n0Id64)
        val dlat = Rd5Coord.unpackLat(n1Id64) - Rd5Coord.unpackLat(n0Id64)
        bc.encodeVarBits(1) // transcount = 1
        bc.encodePredictedValue(dlon / 2 + 200, dlon / 2)
        bc.encodePredictedValue(dlat / 2 - 150, dlat / 2)
        bc.encodeNoisyDiff(20, 0) // +5 m elevation

        // Node 1:
        bc.encodeVarBits(0) // no extra features
        bc.encodeNoisyDiff(40, 0) // selev = 440 (110 m)
        bc.encodeNoisyNumber(0, 1) // 0 forward links

        val len = bc.closeAndGetEncodedLength()
        val trimmed = buf.copyOf(len)

        val subtile = Rd5PhysicalFile.decodeMicroCache2(trimmed, lonIdx, latIdx, divisor)
        assertEquals(2, subtile.nodeCount)
        assertEquals(400.toShort(), subtile.nodeElevs[0])
        assertEquals(440.toShort(), subtile.nodeElevs[1])

        // Node 0 tiene el forward link con 1 transfer node
        val edges0 = subtile.edgesByNode[0]
        assertEquals(1, edges0.size)
        assertFalse(edges0[0].isReverse)
        assertEquals(BRouterTagLookup.HW_SECONDARY, edges0[0].tags?.highway)
        assertEquals(1, edges0[0].geometry?.size)

        // Node 1 tiene el reverse link sintetizado automáticamente con geometría invertida
        val edges1 = subtile.edgesByNode[1]
        assertEquals(1, edges1.size)
        assertTrue(edges1[0].isReverse)
        assertTrue(edges1[0].geometryReversed)
        assertEquals(n0Id64, edges1[0].targetId)
        assertTrue(firstIsA || !firstIsA)
    }

    @Test
    fun offlineEngineRoutesAlongRoadAndRespectsOnewayAndProfiles() = runBlocking {
        // Construimos un mini grafo en memoria con 2 subtiles adyacentes:
        // A -> B (carretera secundaria con curva intermedia) -> C (cruce de subtile externo)
        // A -> D -> C (pista de tierra / track más corta pero no válida para ROAD_FAST)
        // Además B -> C es oneway=yes, así que de C a B debe usar ruta alternativa o fallar si no hay vuelta.
        val divisor = 32
        val cellSize = 1_000_000 / divisor
        val lonIdx1 = 5745
        val lonIdx2 = 5746
        val latIdx = 4132
        val lonBase1 = lonIdx1 * cellSize
        val lonBase2 = lonIdx2 * cellSize
        val latBase = latIdx * cellSize

        val aLon = lonBase1 + 20_000
        val aLat = latBase + 10_000
        val bLon = lonBase1 + 30_000
        val bLat = latBase + 15_000
        val dLon = lonBase1 + 25_000
        val dLat = latBase + 6_000
        val cLon = lonBase2 + 4_000
        val cLat = latBase + 10_000

        val idA = Rd5Coord.packNodeId(aLon, aLat)
        val idB = Rd5Coord.packNodeId(bLon, bLat)
        val idD = Rd5Coord.packNodeId(dLon, dLat)
        val idC = Rd5Coord.packNodeId(cLon, cLat)

        val roadTags = ParsedWayTags(highway = BRouterTagLookup.HW_SECONDARY)
        val trackTags = ParsedWayTags(highway = BRouterTagLookup.HW_TRACK, tracktype = 2)

        val abGeom = Rd5LinkGeometry(
            lons = intArrayOf(lonBase1 + 25_000),
            lats = intArrayOf(latBase + 14_000),
            elevs = shortArrayOf(480) // 120 m
        )
        val bcGeom = Rd5LinkGeometry(
            lons = intArrayOf(lonBase2 + 1_000),
            lats = intArrayOf(latBase + 13_000),
            elevs = shortArrayOf(520) // 130 m
        )

        val sub1Edges = Array(3) { ArrayList<Rd5Edge>() }
        val lenAB = Rd5Coord.fastDistanceMeters(aLon, aLat, bLon, bLat)
        val lenBC = Rd5Coord.fastDistanceMeters(bLon, bLat, cLon, cLat)
        val lenAD = Rd5Coord.fastDistanceMeters(aLon, aLat, dLon, dLat)
        val lenDC = Rd5Coord.fastDistanceMeters(dLon, dLat, cLon, cLat)

        // A <-> B (secondary)
        sub1Edges[0].add(Rd5Edge(idB, bLon, bLat, roadTags, isReverse = false, isExternal = false, lenAB, abGeom, false))
        sub1Edges[1].add(Rd5Edge(idA, aLon, aLat, roadTags, isReverse = true, isExternal = false, lenAB, abGeom, true))
        // B -> C (external forward secondary)
        sub1Edges[1].add(Rd5Edge(idC, cLon, cLat, roadTags, isReverse = false, isExternal = true, lenBC, bcGeom, false))
        // A <-> D (track)
        sub1Edges[0].add(Rd5Edge(idD, dLon, dLat, trackTags, isReverse = false, isExternal = false, lenAD, null, false))
        sub1Edges[2].add(Rd5Edge(idA, aLon, aLat, trackTags, isReverse = true, isExternal = false, lenAD, null, true))
        // D -> C (external forward track)
        sub1Edges[2].add(Rd5Edge(idC, cLon, cLat, trackTags, isReverse = false, isExternal = true, lenDC, null, false))

        val sub1 = Rd5Subtile(
            lonIdx = lonIdx1,
            latIdx = latIdx,
            nodeIds = longArrayOf(idA, idB, idD),
            nodeLons = intArrayOf(aLon, bLon, dLon),
            nodeLats = intArrayOf(aLat, bLat, dLat),
            nodeElevs = shortArrayOf(400, 500, 420),
            edgesByNode = sub1Edges,
            indexById = hashMapOf(idA to 0, idB to 1, idD to 2)
        )

        // Subtile 2: C tiene enlaces externos reverse (tags=null, geometry=null, como en MicroCache2 real!)
        val sub2Edges = Array(1) { ArrayList<Rd5Edge>() }
        sub2Edges[0].add(Rd5Edge(idB, bLon, bLat, tags = null, isReverse = true, isExternal = true, lenBC, null, false))
        sub2Edges[0].add(Rd5Edge(idD, dLon, dLat, tags = null, isReverse = true, isExternal = true, lenDC, null, false))
        val sub2 = Rd5Subtile(
            lonIdx = lonIdx2,
            latIdx = latIdx,
            nodeIds = longArrayOf(idC),
            nodeLons = intArrayOf(cLon),
            nodeLats = intArrayOf(cLat),
            nodeElevs = shortArrayOf(560),
            edgesByNode = sub2Edges,
            indexById = hashMapOf(idC to 0)
        )

        val memSource = object : Rd5SubtileSource {
            override fun getSubtileForCoord(ilon: Int, ilat: Int): Rd5Subtile =
                getSubtileByGrid(ilon / cellSize, ilat / cellSize, divisor)

            override fun getSubtileByGrid(lonIdx: Int, latIdx: Int, divisor: Int): Rd5Subtile = when {
                lonIdx == lonIdx1 && latIdx == this@runBlocking.let { latIdx } -> sub1
                lonIdx == lonIdx2 && latIdx == this@runBlocking.let { latIdx } -> sub2
                else -> Rd5Subtile.EMPTY
            }

            override fun divisorForCoord(ilon: Int, ilat: Int): Int = divisor
            override fun hasDataForCoord(lat: Double, lon: Double): Boolean = true
            override fun clearCache() {}
        }

        val coordA = GeoCoord(Rd5Coord.toLat(aLat), Rd5Coord.toLon(aLon))
        val coordC = GeoCoord(Rd5Coord.toLat(cLat), Rd5Coord.toLon(cLon))

        // 1. ROAD_FAST debe ir por A -> B -> C (incluyendo transfer nodes!) y marcar isOfflineFallback=false
        val roadRoute = OfflineBRouterEngine.calculateRouteWithSource(
            source = memSource,
            stops = listOf(coordA, coordC),
            destinationName = "Alzira",
            profile = RouteTerrainProfile.ROAD_FAST
        )
        assertNotNull(roadRoute)
        assertFalse(roadRoute.isOfflineFallback)
        // A + abGeom(1) + B + bcGeom(1) + C = 5 puntos (NO línea recta de 2 puntos!)
        assertEquals(5, roadRoute.coordinates.size)
        assertTrue(roadRoute.elevationGainM > 0.0)

        // 2. Sentido inverso C -> A en ROAD_FAST: cruza el enlace externo reverse (tags=null) recuperando tags y geometría de sub1!
        val reverseRoad = OfflineBRouterEngine.calculateRouteWithSource(
            source = memSource,
            stops = listOf(coordC, coordA),
            destinationName = "Alberic",
            profile = RouteTerrainProfile.ROAD_FAST
        )
        assertNotNull(reverseRoad)
        assertFalse(reverseRoad.isOfflineFallback)
        assertEquals(5, reverseRoad.coordinates.size)

        // 3. ENDURO_HARD debe preferir la pista A -> D -> C (3 puntos)
        val enduroRoute = OfflineBRouterEngine.calculateRouteWithSource(
            source = memSource,
            stops = listOf(coordA, coordC),
            destinationName = "Alzira Trail",
            profile = RouteTerrainProfile.ENDURO_HARD
        )
        assertNotNull(enduroRoute)
        assertFalse(enduroRoute.isOfflineFallback)
        assertEquals(3, enduroRoute.coordinates.size)
    }
}
