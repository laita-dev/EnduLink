package com.oscar.endulink.trail.offline

import com.oscar.endulink.platform.SynchronizedLock
import com.oscar.endulink.platform.withLock
import com.oscar.endulink.trail.CalculatedRoadRoute
import com.oscar.endulink.trail.GPXPoint
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.RoadRouter
import com.oscar.endulink.trail.RouteTerrainProfile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fuente abstracta de subtiles .rd5 (permite inyección en memoria para tests unitarios).
 */
internal interface Rd5SubtileSource {
    fun getSubtileForCoord(ilon: Int, ilat: Int): Rd5Subtile
    fun getSubtileByGrid(lonIdx: Int, latIdx: Int, divisor: Int = 32): Rd5Subtile
    fun divisorForCoord(ilon: Int, ilat: Int): Int
    fun hasDataForCoord(lat: Double, lon: Double): Boolean
    fun clearCache()
}

/**
 * Implementación en disco con caché LRU de archivos .rd5 abiertos y subtiles decodificados.
 */
internal class DiskRd5SubtileSource(
    private val store: OfflineRoutingStore = OfflineRoutingStore.shared,
    private val maxCachedSubtiles: Int = 96
) : Rd5SubtileSource {
    private val lock = SynchronizedLock()
    private val openFiles = LinkedHashMap<String, Rd5PhysicalFile>()
    private val missingFiles = HashSet<String>()
    private val subtileCache = LinkedHashMap<Long, Rd5Subtile>()

    private fun openFileLocked(segmentName: String): Rd5PhysicalFile? {
        if (segmentName in missingFiles) return null
        openFiles.remove(segmentName)?.let { existing ->
            openFiles[segmentName] = existing
            return existing
        }
        val opened = store.openPhysicalFile(segmentName)
        if (opened == null) {
            missingFiles.add(segmentName)
            return null
        }
        openFiles[segmentName] = opened
        if (openFiles.size > 6) {
            val eldestKey = openFiles.keys.firstOrNull()
            if (eldestKey != null) {
                openFiles.remove(eldestKey)?.close()
            }
        }
        return opened
    }

    override fun hasDataForCoord(lat: Double, lon: Double): Boolean {
        val seg = Rd5Coord.segmentNameFor(lat, lon)
        return store.hasSegment(seg)
    }

    override fun divisorForCoord(ilon: Int, ilat: Int): Int {
        val lonDeg = ilon / 1_000_000
        val latDeg = ilat / 1_000_000
        val segName = Rd5Coord.segmentNameForDegrees(lonDeg, latDeg)
        return lock.withLock { openFileLocked(segName)?.divisor ?: 32 }
    }

    override fun getSubtileForCoord(ilon: Int, ilat: Int): Rd5Subtile {
        val lonDeg = ilon / 1_000_000
        val latDeg = ilat / 1_000_000
        val segName = Rd5Coord.segmentNameForDegrees(lonDeg, latDeg)
        return lock.withLock {
            val file = openFileLocked(segName) ?: return@withLock Rd5Subtile.EMPTY
            val cellSize = file.cellSize
            val lonIdx = ilon / cellSize
            val latIdx = ilat / cellSize
            getSubtileLocked(file, lonDeg, latDeg, lonIdx, latIdx)
        }
    }

    override fun getSubtileByGrid(lonIdx: Int, latIdx: Int, divisor: Int): Rd5Subtile {
        if (lonIdx < 0 || latIdx < 0) return Rd5Subtile.EMPTY
        val lonDeg = lonIdx / divisor
        val latDeg = latIdx / divisor
        if (lonDeg !in 0..359 || latDeg !in 0..179) return Rd5Subtile.EMPTY
        val segName = Rd5Coord.segmentNameForDegrees(lonDeg, latDeg)
        return lock.withLock {
            val file = openFileLocked(segName) ?: return@withLock Rd5Subtile.EMPTY
            if (file.divisor != divisor) return@withLock Rd5Subtile.EMPTY
            getSubtileLocked(file, lonDeg, latDeg, lonIdx, latIdx)
        }
    }

    private fun getSubtileLocked(
        file: Rd5PhysicalFile,
        lonDeg: Int,
        latDeg: Int,
        lonIdx: Int,
        latIdx: Int
    ): Rd5Subtile {
        val key = (lonIdx.toLong() shl 32) or (latIdx.toLong() and 0xFFFFFFFFL)
        subtileCache.remove(key)?.let { cached ->
            subtileCache[key] = cached
            return cached
        }
        val decoded = try {
            file.readSubtile(lonDeg, latDeg, lonIdx, latIdx)
        } catch (_: Exception) {
            Rd5Subtile.EMPTY
        }
        subtileCache[key] = decoded
        if (subtileCache.size > maxCachedSubtiles) {
            val eldest = subtileCache.keys.firstOrNull()
            if (eldest != null) subtileCache.remove(eldest)
        }
        return decoded
    }

    override fun clearCache() {
        lock.withLock {
            subtileCache.clear()
            missingFiles.clear()
            openFiles.values.forEach { it.close() }
            openFiles.clear()
        }
    }
}

/**
 * Min-heap primitivo para A* (evita allocaciones y boxing de Node/Pair durante la búsqueda).
 */
private class AStarMinHeap(initialCapacity: Int = 1024) {
    private var ids = LongArray(initialCapacity)
    private var fScores = DoubleArray(initialCapacity)
    var size: Int = 0
        private set

    fun push(nodeId: Long, fScore: Double) {
        if (size == ids.size) {
            val newCap = ids.size * 2
            ids = ids.copyOf(newCap)
            fScores = fScores.copyOf(newCap)
        }
        var idx = size++
        ids[idx] = nodeId
        fScores[idx] = fScore
        while (idx > 0) {
            val parent = (idx - 1) ushr 1
            if (fScores[parent] <= fScores[idx]) break
            swap(parent, idx)
            idx = parent
        }
    }

    fun popNodeId(): Long {
        val top = ids[0]
        size--
        if (size > 0) {
            ids[0] = ids[size]
            fScores[0] = fScores[size]
            siftDown(0)
        }
        return top
    }

    fun peekF(): Double = fScores[0]

    private fun siftDown(startIdx: Int) {
        var idx = startIdx
        val half = size ushr 1
        while (idx < half) {
            var child = (idx shl 1) + 1
            val right = child + 1
            if (right < size && fScores[right] < fScores[child]) {
                child = right
            }
            if (fScores[idx] <= fScores[child]) break
            swap(idx, child)
            idx = child
        }
    }

    private fun swap(i: Int, j: Int) {
        val ti = ids[i]
        ids[i] = ids[j]
        ids[j] = ti
        val tf = fScores[i]
        fScores[i] = fScores[j]
        fScores[j] = tf
    }
}

private data class SnapNode(
    val nodeId: Long,
    val ilon: Int,
    val ilat: Int,
    val distMeters: Double
)

private data class LegRouteResult(
    val points: List<GPXPoint>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val hasTolls: Boolean
)

/**
 * Motor de enrutado offline multiplataforma (Android + iOS) sobre archivos .rd5 de BRouter.
 * Usa A* con caché LRU de subtiles para calcular rutas reales por carreteras, pistas y senderos
 * sin conexión a Internet.
 */
object OfflineBRouterEngine {
    private val defaultSource = DiskRd5SubtileSource(OfflineRoutingStore.shared)
    private const val MAX_SNAP_DISTANCE_M = 2_500.0
    private const val MAX_EXPANDED_NODES = 160_000

    fun invalidateCache() {
        defaultSource.clearCache()
    }

    /**
     * Comprueba si existen archivos .rd5 descargados que cubran los puntos indicados.
     */
    fun hasCoverageFor(stops: List<GeoCoord>): Boolean {
        if (stops.size < 2) return false
        return stops.all { defaultSource.hasDataForCoord(it.latitude, it.longitude) }
    }

    /**
     * Calcula una ruta offline real entre [stops] siguiendo carreteras/pistas del grafo .rd5.
     * Devuelve `null` si no hay datos .rd5 descargados para la zona o si no existe camino conectado.
     */
    suspend fun calculateRoute(
        stops: List<GeoCoord>,
        destinationName: String,
        profile: RouteTerrainProfile,
        customLabel: String? = null
    ): CalculatedRoadRoute? = calculateRouteWithSource(
        source = defaultSource,
        stops = stops,
        destinationName = destinationName,
        profile = profile,
        customLabel = customLabel
    )

    internal suspend fun calculateRouteWithSource(
        source: Rd5SubtileSource,
        stops: List<GeoCoord>,
        destinationName: String,
        profile: RouteTerrainProfile,
        customLabel: String? = null
    ): CalculatedRoadRoute? {
        if (stops.size < 2) return null
        if (!stops.all { source.hasDataForCoord(it.latitude, it.longitude) }) return null

        val allPoints = mutableListOf<GPXPoint>()
        var totalDistM = 0.0
        var totalDurS = 0.0
        var hasTolls = false

        for (i in 0 until stops.size - 1) {
            currentCoroutineContext().ensureActive()
            val from = stops[i]
            val to = stops[i + 1]
            val leg = routeSingleLeg(source, from, to, profile, relaxedAccess = false)
                ?: routeSingleLeg(source, from, to, profile, relaxedAccess = true)
                ?: return null

            if (allPoints.isEmpty()) {
                allPoints.addAll(leg.points)
            } else if (leg.points.isNotEmpty()) {
                allPoints.addAll(leg.points.drop(1))
            }
            totalDistM += leg.distanceMeters
            totalDurS += leg.durationSeconds
            if (leg.hasTolls) hasTolls = true
        }

        if (allPoints.size < 2) return null

        val coords = allPoints.map { GeoCoord(it.latitude, it.longitude) }
        val gpxRoute = GPXRoute.fromPoints(
            name = destinationName,
            points = allPoints,
            color = profile.trackColor,
            notes = "${profile.title} · Offline (.rd5)"
        )
        val distKm = if (totalDistM > 0.0) totalDistM / 1000.0 else gpxRoute.totalDistanceKm
        val expectedMinutes = if (totalDurS > 30.0) {
            max(1, (totalDurS / 60.0).roundToInt())
        } else {
            max(1, ((distKm / profile.avgSpeedKmh) * 60.0).roundToInt())
        }
        val steps = RoadRouter.buildGeometricTurnSteps(coords, gpxRoute.points, profile)
        val label = if (customLabel != null) "$customLabel (Offline)" else "${profile.shortLabel} (Offline)"

        return CalculatedRoadRoute(
            destinationName = destinationName,
            routeLabel = label,
            destinationCoordinate = stops.last(),
            coordinates = coords,
            distanceKm = distKm,
            expectedMinutes = expectedMinutes,
            hasTolls = hasTolls,
            firstInstruction = steps.firstOrNull()?.instruction ?: "Sigue el trazado ${profile.shortLabel}",
            steps = steps,
            asGPXRoute = gpxRoute,
            isOfflineFallback = false,
            profile = profile,
            elevationGainM = gpxRoute.elevationGainM
        )
    }

    private suspend fun routeSingleLeg(
        source: Rd5SubtileSource,
        from: GeoCoord,
        to: GeoCoord,
        profile: RouteTerrainProfile,
        relaxedAccess: Boolean
    ): LegRouteResult? {
        val startSnap = findNearestAccessibleNode(source, from, profile, relaxedAccess) ?: return null
        val goalSnap = findNearestAccessibleNode(source, to, profile, relaxedAccess) ?: return null

        if (startSnap.nodeId == goalSnap.nodeId) {
            val pts = listOf(
                GPXPoint(from.latitude, from.longitude, null),
                GPXPoint(to.latitude, to.longitude, null)
            )
            val d = from.distanceTo(to)
            return LegRouteResult(pts, d, d / 1000.0 / profile.avgSpeedKmh * 3600.0, false)
        }

        val minFactor = minCostFactorFor(profile)
        val heuristicScale = minFactor * 1.06

        val heap = AStarMinHeap(1024)
        val gScore = HashMap<Long, Double>(4096)
        val parentNode = HashMap<Long, Long>(4096)
        val parentEdge = HashMap<Long, Rd5Edge>(4096)
        val closed = HashSet<Long>(4096)

        gScore[startSnap.nodeId] = 0.0
        val startH = Rd5Coord.fastDistanceMeters(startSnap.ilon, startSnap.ilat, goalSnap.ilon, goalSnap.ilat) * heuristicScale
        heap.push(startSnap.nodeId, startH)

        var expanded = 0
        var found = false

        while (heap.size > 0 && expanded < MAX_EXPANDED_NODES) {
            if ((expanded and 1023) == 0) {
                currentCoroutineContext().ensureActive()
            }
            val currentId = heap.popNodeId()
            if (!closed.add(currentId)) continue
            if (currentId == goalSnap.nodeId) {
                found = true
                break
            }
            expanded++

            val curLon = Rd5Coord.unpackLon(currentId)
            val curLat = Rd5Coord.unpackLat(currentId)
            val curG = gScore[currentId] ?: continue
            val subtile = source.getSubtileForCoord(curLon, curLat)
            val edges = subtile.edgesOf(currentId) ?: continue

            for (edge in edges) {
                if (edge.targetId in closed) continue
                val resolved = resolveEdgeForEval(source, currentId, edge)
                val eval = BRouterTagLookup.evaluateEdge(
                    tags = resolved.tags,
                    isReverse = edge.isReverse,
                    profile = profile,
                    relaxedAccess = relaxedAccess
                ) ?: continue

                val edgeLen = resolved.lengthMeters
                val tentativeG = curG + edgeLen * eval.costFactor
                val prevG = gScore[edge.targetId]
                if (prevG == null || tentativeG < prevG) {
                    gScore[edge.targetId] = tentativeG
                    parentNode[edge.targetId] = currentId
                    parentEdge[edge.targetId] = edge
                    val h = Rd5Coord.fastDistanceMeters(edge.targetLon, edge.targetLat, goalSnap.ilon, goalSnap.ilat) * heuristicScale
                    heap.push(edge.targetId, tentativeG + h)
                }
            }
        }

        if (!found) return null

        // Reconstruir cadena de nodos y aristas desde startSnap hasta goalSnap
        val chainNodes = ArrayList<Long>()
        val chainEdges = ArrayList<Rd5Edge>()
        var cursor = goalSnap.nodeId
        while (cursor != startSnap.nodeId) {
            val prev = parentNode[cursor] ?: return null
            val edge = parentEdge[cursor] ?: return null
            chainNodes.add(cursor)
            chainEdges.add(edge)
            cursor = prev
        }
        chainNodes.add(startSnap.nodeId)
        chainNodes.reverse()
        chainEdges.reverse()

        val points = ArrayList<GPXPoint>(chainNodes.size * 3)
        var totalDistM = 0.0
        var totalDurS = 0.0
        var hasTolls = false

        // Conectar origen real si está a > 15 m del nodo snapped
        if (startSnap.distMeters > 15.0) {
            points.add(GPXPoint(from.latitude, from.longitude, null))
            totalDistM += startSnap.distMeters
            totalDurS += (startSnap.distMeters / 1000.0 / 25.0) * 3600.0
        }

        val startSubtile = source.getSubtileForCoord(startSnap.ilon, startSnap.ilat)
        val startEle = Rd5Coord.selevToMeters(startSubtile.elevationOf(startSnap.nodeId))
        points.add(GPXPoint(Rd5Coord.toLat(startSnap.ilat), Rd5Coord.toLon(startSnap.ilon), startEle))

        for (i in chainEdges.indices) {
            val uId = chainNodes[i]
            val vId = chainNodes[i + 1]
            val edge = chainEdges[i]
            val resolved = resolveEdgeForEval(source, uId, edge)
            val eval = BRouterTagLookup.evaluateEdge(resolved.tags, edge.isReverse, profile, relaxedAccess)
            val edgeLen = resolved.lengthMeters
            val speedKmh = eval?.speedKmh ?: profile.avgSpeedKmh
            totalDistM += edgeLen
            totalDurS += (edgeLen / 1000.0 / speedKmh) * 3600.0
            if (eval?.isToll == true) hasTolls = true

            // Geometría intermedia (transfer nodes)
            val geom: Rd5LinkGeometry?
            val reversed: Boolean
            if (edge.geometry != null) {
                geom = edge.geometry
                reversed = edge.geometryReversed
            } else if (edge.isExternal && edge.isReverse) {
                geom = resolved.geometry
                reversed = true
            } else {
                geom = null
                reversed = false
            }

            if (geom != null && geom.size > 0) {
                if (!reversed) {
                    for (k in 0 until geom.size) {
                        points.add(
                            GPXPoint(
                                latitude = Rd5Coord.toLat(geom.lats[k]),
                                longitude = Rd5Coord.toLon(geom.lons[k]),
                                elevation = Rd5Coord.selevToMeters(geom.elevs[k])
                            )
                        )
                    }
                } else {
                    for (k in geom.size - 1 downTo 0) {
                        points.add(
                            GPXPoint(
                                latitude = Rd5Coord.toLat(geom.lats[k]),
                                longitude = Rd5Coord.toLon(geom.lons[k]),
                                elevation = Rd5Coord.selevToMeters(geom.elevs[k])
                            )
                        )
                    }
                }
            }

            val vLon = Rd5Coord.unpackLon(vId)
            val vLat = Rd5Coord.unpackLat(vId)
            val vSubtile = source.getSubtileForCoord(vLon, vLat)
            val vEle = Rd5Coord.selevToMeters(vSubtile.elevationOf(vId))
            points.add(GPXPoint(Rd5Coord.toLat(vLat), Rd5Coord.toLon(vLon), vEle))
        }

        // Conectar destino real si está a > 15 m del nodo snapped
        if (goalSnap.distMeters > 15.0) {
            points.add(GPXPoint(to.latitude, to.longitude, null))
            totalDistM += goalSnap.distMeters
            totalDurS += (goalSnap.distMeters / 1000.0 / 25.0) * 3600.0
        }

        return LegRouteResult(
            points = points,
            distanceMeters = totalDistM,
            durationSeconds = totalDurS,
            hasTolls = hasTolls
        )
    }

    /**
     * Para aristas externas en sentido inverso sin tags propios (convención de compresión MicroCache2),
     * recupera el enlace forward equivalente desde el subtile del nodo destino.
     */
    private fun resolveEdgeForEval(
        source: Rd5SubtileSource,
        sourceNodeId: Long,
        edge: Rd5Edge
    ): Rd5Edge {
        if (edge.tags != null || !edge.isExternal || !edge.isReverse) return edge
        val targetSubtile = source.getSubtileForCoord(edge.targetLon, edge.targetLat)
        return targetSubtile.findForwardEdge(edge.targetId, sourceNodeId) ?: edge
    }

    private fun findNearestAccessibleNode(
        source: Rd5SubtileSource,
        coord: GeoCoord,
        profile: RouteTerrainProfile,
        relaxedAccess: Boolean
    ): SnapNode? {
        val ilon = Rd5Coord.toILon(coord.longitude)
        val ilat = Rd5Coord.toILat(coord.latitude)
        val divisor = source.divisorForCoord(ilon, ilat)
        val cellSize = 1_000_000 / divisor
        val centerLonIdx = ilon / cellSize
        val centerLatIdx = ilat / cellSize

        var best: SnapNode? = null

        fun scanSubtile(subtile: Rd5Subtile) {
            if (subtile.nodeCount == 0) return
            for (n in 0 until subtile.nodeCount) {
                val nLon = subtile.nodeLons[n]
                val nLat = subtile.nodeLats[n]
                val dist = Rd5Coord.fastDistanceMeters(ilon, ilat, nLon, nLat)
                if (dist > MAX_SNAP_DISTANCE_M) continue
                if (best != null && dist >= best!!.distMeters) continue

                val edges = subtile.edgesByNode[n]
                val nodeId = subtile.nodeIds[n]
                val hasAccessibleEdge = edges.any { e ->
                    val resolved = resolveEdgeForEval(source, nodeId, e)
                    BRouterTagLookup.evaluateEdge(resolved.tags, e.isReverse, profile, relaxedAccess) != null
                }
                if (hasAccessibleEdge) {
                    best = SnapNode(nodeId, nLon, nLat, dist)
                }
            }
        }

        // Primero subtile central
        scanSubtile(source.getSubtileByGrid(centerLonIdx, centerLatIdx, divisor))
        if (best != null && best!!.distMeters <= 120.0) return best

        // Si el punto está cerca del borde de subtile o lejos de vías, escanear los 8 vecinos
        for (dlon in -1..1) {
            for (dlat in -1..1) {
                if (dlon == 0 && dlat == 0) continue
                scanSubtile(source.getSubtileByGrid(centerLonIdx + dlon, centerLatIdx + dlat, divisor))
            }
        }
        return best
    }

    private fun minCostFactorFor(profile: RouteTerrainProfile): Double = when (profile) {
        RouteTerrainProfile.ROAD_FAST -> 1.00
        RouteTerrainProfile.ROAD_TWISTY -> 1.00
        RouteTerrainProfile.TRAIL_EASY -> 0.92
        RouteTerrainProfile.OFFROAD_MEDIUM -> 0.85
        RouteTerrainProfile.ENDURO_HARD -> 0.82
    }
}
