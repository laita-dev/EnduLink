package com.oscar.endulink.trail.offline

import com.oscar.endulink.tiles.RandomAccessFileHandle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Utilidades de coordenadas y nombrado de segmentos .rd5 de BRouter.
 * Convención BRouter:
 * - ilon = ((lon + 180.0) * 1_000_000.0).toInt()  (rango 0 .. 360_000_000)
 * - ilat = ((lat + 90.0) * 1_000_000.0).toInt()   (rango 0 .. 180_000_000)
 * - nodeId = (ilon.toLong() shl 32) or (ilat.toLong() and 0xFFFFFFFFL)
 */
internal object Rd5Coord {
    fun toILon(lon: Double): Int = ((lon + 180.0) * 1_000_000.0).toInt().coerceIn(0, 359_999_999)
    fun toILat(lat: Double): Int = ((lat + 90.0) * 1_000_000.0).toInt().coerceIn(0, 179_999_999)

    fun toLon(ilon: Int): Double = ilon / 1_000_000.0 - 180.0
    fun toLat(ilat: Int): Double = ilat / 1_000_000.0 - 90.0

    fun packNodeId(ilon: Int, ilat: Int): Long =
        (ilon.toLong() shl 32) or (ilat.toLong() and 0xFFFFFFFFL)

    fun unpackLon(nodeId: Long): Int = (nodeId ushr 32).toInt()
    fun unpackLat(nodeId: Long): Int = (nodeId and 0xFFFFFFFFL).toInt()

    fun selevToMeters(selev: Short): Double? =
        if (selev == Short.MIN_VALUE) null else selev.toDouble() / 4.0

    /** Nombre de segmento .rd5 de 5°x5° para unas coordenadas geográficas (ej. "W5_N35.rd5"). */
    fun segmentNameFor(lat: Double, lon: Double): String {
        val lon5 = floor(lon / 5.0).toInt() * 5
        val lat5 = floor(lat / 5.0).toInt() * 5
        val lonPart = if (lon5 < 0) "W${-lon5}" else "E$lon5"
        val latPart = if (lat5 < 0) "S${-lat5}" else "N$lat5"
        return "${lonPart}_${latPart}.rd5"
    }

    /** Nombre de segmento .rd5 a partir de grados enteros BRouter (lonDegree 0..359, latDegree 0..179). */
    fun segmentNameForDegrees(lonDegree: Int, latDegree: Int): String {
        val lon5 = ((lonDegree / 5) * 5) - 180
        val lat5 = ((latDegree / 5) * 5) - 90
        val lonPart = if (lon5 < 0) "W${-lon5}" else "E$lon5"
        val latPart = if (lat5 < 0) "S${-lat5}" else "N$lat5"
        return "${lonPart}_${latPart}.rd5"
    }

    /** Distancia rápida en metros (aproximación equirectangular precisa para tramos locales). */
    fun fastDistanceMeters(ilon1: Int, ilat1: Int, ilon2: Int, ilat2: Int): Double {
        val midLatRad = ((ilat1 + ilat2) * 0.5 / 1_000_000.0 - 90.0) * PI / 180.0
        val dy = (ilat2 - ilat1) * 0.111195 // 1e-6 deg ≈ 0.111195 m
        val dx = (ilon2 - ilon1) * 0.111195 * cos(midLatRad)
        return sqrt(dx * dx + dy * dy)
    }
}

/**
 * Geometría intermedia (transfer nodes) de un enlace entre dos nodos del grafo .rd5.
 * Almacenada siempre en el sentido del enlace forward (del origen forward hacia el destino forward).
 */
internal class Rd5LinkGeometry(
    val lons: IntArray,
    val lats: IntArray,
    val elevs: ShortArray
) {
    val size: Int get() = lons.size
}

/**
 * Arista dirigida en un subtile decodificado.
 */
internal class Rd5Edge(
    val targetId: Long,
    val targetLon: Int,
    val targetLat: Int,
    val tags: ParsedWayTags?,
    val isReverse: Boolean,
    val isExternal: Boolean,
    val lengthMeters: Double,
    val geometry: Rd5LinkGeometry?,
    val geometryReversed: Boolean
)

/**
 * Subtile decodificado (1/32° × 1/32° en formato .rd5 v4).
 */
internal class Rd5Subtile(
    val lonIdx: Int,
    val latIdx: Int,
    val nodeIds: LongArray,
    val nodeLons: IntArray,
    val nodeLats: IntArray,
    val nodeElevs: ShortArray,
    val edgesByNode: Array<ArrayList<Rd5Edge>>,
    val indexById: HashMap<Long, Int>
) {
    val nodeCount: Int get() = nodeIds.size

    fun edgesOf(nodeId: Long): List<Rd5Edge>? {
        val idx = indexById[nodeId] ?: return null
        return edgesByNode[idx]
    }

    fun elevationOf(nodeId: Long): Short {
        val idx = indexById[nodeId] ?: return Short.MIN_VALUE
        return nodeElevs[idx]
    }

    /** Busca el enlace forward de [sourceId] hacia [targetId] para recuperar geometría de un enlace externo reverse. */
    fun findForwardEdge(sourceId: Long, targetId: Long): Rd5Edge? {
        val idx = indexById[sourceId] ?: return null
        for (edge in edgesByNode[idx]) {
            if (!edge.isReverse && edge.targetId == targetId) return edge
        }
        return null
    }

    companion object {
        val EMPTY = Rd5Subtile(
            lonIdx = -1,
            latIdx = -1,
            nodeIds = LongArray(0),
            nodeLons = IntArray(0),
            nodeLats = IntArray(0),
            nodeElevs = ShortArray(0),
            edgesByNode = emptyArray(),
            indexById = HashMap(0)
        )
    }
}

/**
 * Lector de acceso aleatorio para un archivo .rd5 de BRouter (5° × 5°).
 */
internal class Rd5PhysicalFile(
    val fileName: String,
    private val handle: RandomAccessFileHandle
) {
    val fileIndex = LongArray(25)
    var fileHeaderCrcs: IntArray? = null
        private set
    var divisor: Int = 80
        private set
    var lookupVersion: Short = -1
        private set

    // Caché de índices posIdx por cada uno de los 25 grados (1°×1°) del archivo
    private val degreePosIdx = arrayOfNulls<IntArray>(25)
    private val degreeOffsets = LongArray(25) { -1L }
    private val degreeEmpty = BooleanArray(25)

    init {
        val header = handle.readAt(0L, 200)
            ?: throw IllegalStateException("No se pudo leer cabecera de $fileName")
        val fileIndexCrc = Rd5Crc32.crc(header, 0, 200)
        val dis = Rd5ByteReader(header)
        for (i in 0 until 25) {
            val lv = dis.readLong()
            if (i == 0) {
                lookupVersion = (lv shr 48).toShort()
            }
            fileIndex[i] = lv and 0x0000FFFFFFFFFFFFL
        }

        val totalLen = handle.length
        val pos = fileIndex[24]
        if (totalLen > pos) {
            var extraLen = 8 + 26 * 4
            if (totalLen - pos > extraLen) {
                extraLen++
            }
            if (totalLen < pos + extraLen) {
                throw IllegalStateException("Archivo .rd5 truncado ($fileName)")
            }
            val extra = handle.readAt(pos, extraLen)
                ?: throw IllegalStateException("No se pudo leer footer de $fileName")
            val edis = Rd5ByteReader(extra)
            edis.readLong() // creationTime
            val crcData = edis.readInt()
            divisor = when {
                crcData == fileIndexCrc -> 80
                (crcData xor 2) == fileIndexCrc -> 32
                else -> throw IllegalStateException("CRC de cabecera inválido en $fileName")
            }
            val crcs = IntArray(25)
            for (i in 0 until 25) {
                crcs[i] = edis.readInt()
            }
            fileHeaderCrcs = crcs
        }
    }

    val cellSize: Int get() = 1_000_000 / divisor

    fun readSubtile(lonDegree: Int, latDegree: Int, lonIdx: Int, latIdx: Int): Rd5Subtile {
        val lonMod5 = ((lonDegree % 5) + 5) % 5
        val latMod5 = ((latDegree % 5) + 5) % 5
        val tileIndex = lonMod5 * 5 + latMod5

        val posIdx = loadDegreeIndex(tileIndex) ?: return Rd5Subtile.EMPTY
        val fileOffset = degreeOffsets[tileIndex]
        val indexSize = divisor * divisor * 4
        val subIdx = (latIdx - divisor * latDegree) * divisor + (lonIdx - divisor * lonDegree)
        if (subIdx < 0 || subIdx >= posIdx.size) return Rd5Subtile.EMPTY

        val startPos = if (subIdx == 0) indexSize else posIdx[subIdx - 1]
        val endPos = posIdx[subIdx]
        val size = endPos - startPos
        if (size <= 0) return Rd5Subtile.EMPTY

        val data = handle.readAt(fileOffset + startPos.toLong(), size) ?: return Rd5Subtile.EMPTY
        return decodeMicroCache2(data, lonIdx, latIdx, divisor)
    }

    private fun loadDegreeIndex(tileIndex: Int): IntArray? {
        if (degreeEmpty[tileIndex]) return null
        degreePosIdx[tileIndex]?.let { return it }

        val offset = if (tileIndex > 0) fileIndex[tileIndex - 1] else 200L
        if (offset == fileIndex[tileIndex]) {
            degreeEmpty[tileIndex] = true
            return null
        }

        val ncaches = divisor * divisor
        val indexSize = ncaches * 4
        val raw = handle.readAt(offset, indexSize) ?: run {
            degreeEmpty[tileIndex] = true
            return null
        }
        val expectedCrcs = fileHeaderCrcs
        if (expectedCrcs != null) {
            val actualCrc = Rd5Crc32.crc(raw, 0, indexSize)
            if (actualCrc != expectedCrcs[tileIndex]) {
                throw IllegalStateException("CRC de subíndice inválido en $fileName tile=$tileIndex")
            }
        }
        val dis = Rd5ByteReader(raw)
        val arr = IntArray(ncaches) { dis.readInt() }
        degreeOffsets[tileIndex] = offset
        degreePosIdx[tileIndex] = arr
        return arr
    }

    fun close() {
        handle.close()
    }

    companion object {
        /**
         * Decodifica un bloque MicroCache2 exactamente según btools.codec.MicroCache2.
         */
        fun decodeMicroCache2(
            data: ByteArray,
            lonIdx: Int,
            latIdx: Int,
            divisor: Int
        ): Rd5Subtile {
            val cellSize = 1_000_000 / divisor
            val lonBase = lonIdx * cellSize
            val latBase = latIdx * cellSize
            val bc = Rd5BitCoder(data)

            val wayTagTree = BRouterTagLookup.decodeWayTagTree(bc)
            val nodeTagTree = BRouterTagLookup.skipTagTree(bc)
            val nodeIdxDiff = Rd5NoisyDiffDecoder(bc)
            val nodeEleDiff = Rd5NoisyDiffDecoder(bc)
            val extLonDiff = Rd5NoisyDiffDecoder(bc)
            val extLatDiff = Rd5NoisyDiffDecoder(bc)
            val transEleDiff = Rd5NoisyDiffDecoder(bc)

            val size = bc.decodeNoisyNumber(5)
            if (size <= 0) return Rd5Subtile.EMPTY

            val faid = IntArray(size)
            bc.decodeSortedArray(faid, 0, size, 29, 0)

            val nodeIds = LongArray(size)
            val nodeLons = IntArray(size)
            val nodeLats = IntArray(size)
            val nodeElevs = ShortArray(size)
            val indexById = HashMap<Long, Int>(size * 2)

            for (n in 0 until size) {
                val id64 = expandId(faid[n], lonBase, latBase)
                nodeIds[n] = id64
                nodeLons[n] = Rd5Coord.unpackLon(id64)
                nodeLats[n] = Rd5Coord.unpackLat(id64)
                indexById[id64] = n
            }

            bc.decodeNoisyNumber(10) // netdatasize (no lo necesitamos para nuestra estructura en memoria)

            val edgesByNode = Array(size) { ArrayList<Rd5Edge>(4) }
            var selev = 0

            for (n in 0 until size) {
                val ilon = nodeLons[n]
                val ilat = nodeLats[n]
                val sourceId = nodeIds[n]

                var featureId = bc.decodeVarBits()
                if (featureId == 13) {
                    // Empty node escape (delta files)
                    nodeElevs[n] = Short.MIN_VALUE
                    continue
                }
                while (featureId != 0) {
                    val bitSize = bc.decodeNoisyNumber(5)
                    if (featureId == 2) {
                        bc.decodeBounded(1023)
                    } else if (featureId == 1) {
                        bc.decodeBit() // isPositive
                        bc.decodeNoisyDiff(10) // fromLon
                        bc.decodeNoisyDiff(10) // fromLat
                        bc.decodeNoisyDiff(10) // toLon
                        bc.decodeNoisyDiff(10) // toLat
                    } else {
                        for (i in 0 until bitSize) bc.decodeBit()
                    }
                    featureId = bc.decodeVarBits()
                }

                selev += nodeEleDiff.decodeSignedValue()
                nodeElevs[n] = selev.toShort()
                BRouterTagLookup.skipFromTree(nodeTagTree, bc)

                val links = bc.decodeNoisyNumber(1)
                for (li in 0 until links) {
                    val nodeIdx = n + nodeIdxDiff.decodeSignedValue()
                    val isExternal = (nodeIdx == n)
                    val isReverse: Boolean
                    var dlonRemaining: Int
                    var dlatRemaining: Int

                    if (!isExternal) {
                        isReverse = false
                        dlonRemaining = nodeLons[nodeIdx] - ilon
                        dlatRemaining = nodeLats[nodeIdx] - ilat
                    } else {
                        isReverse = bc.decodeBit()
                        dlonRemaining = extLonDiff.decodeSignedValue()
                        dlatRemaining = extLatDiff.decodeSignedValue()
                    }

                    val targetLon = ilon + dlonRemaining
                    val targetLat = ilat + dlatRemaining
                    val targetId = Rd5Coord.packNodeId(targetLon, targetLat)
                    val wayTags = BRouterTagLookup.decodeFromTree(wayTagTree, bc)

                    var geom: Rd5LinkGeometry? = null
                    var lengthM = 0.0

                    if (!isReverse) {
                        val transCount = bc.decodeVarBits()
                        if (transCount > 0) {
                            val tLons = IntArray(transCount)
                            val tLats = IntArray(transCount)
                            val tElevs = ShortArray(transCount)
                            var curLon = ilon
                            var curLat = ilat
                            var curEle = selev
                            var count = transCount + 1
                            for (i in 0 until transCount) {
                                val dlon = bc.decodePredictedValue(dlonRemaining / count)
                                val dlat = bc.decodePredictedValue(dlatRemaining / count)
                                dlonRemaining -= dlon
                                dlatRemaining -= dlat
                                count--
                                val eleDiff = transEleDiff.decodeSignedValue()
                                val nextLon = curLon + dlon
                                val nextLat = curLat + dlat
                                curEle += eleDiff
                                lengthM += Rd5Coord.fastDistanceMeters(curLon, curLat, nextLon, nextLat)
                                tLons[i] = nextLon
                                tLats[i] = nextLat
                                tElevs[i] = curEle.toShort()
                                curLon = nextLon
                                curLat = nextLat
                            }
                            lengthM += Rd5Coord.fastDistanceMeters(curLon, curLat, targetLon, targetLat)
                            geom = Rd5LinkGeometry(tLons, tLats, tElevs)
                        } else {
                            lengthM = Rd5Coord.fastDistanceMeters(ilon, ilat, targetLon, targetLat)
                        }
                    } else {
                        lengthM = Rd5Coord.fastDistanceMeters(ilon, ilat, targetLon, targetLat)
                    }

                    if (wayTags != null || (isExternal && isReverse)) {
                        edgesByNode[n].add(
                            Rd5Edge(
                                targetId = targetId,
                                targetLon = targetLon,
                                targetLat = targetLat,
                                tags = wayTags,
                                isReverse = isReverse,
                                isExternal = isExternal,
                                lengthMeters = lengthM.coerceAtLeast(0.5),
                                geometry = geom,
                                geometryReversed = false
                            )
                        )
                        // Para enlaces internos, BRouter solo codifica el forward; sintetizamos el reverse compartiendo geometría y tags
                        if (!isExternal && wayTags != null && nodeIdx in 0 until size) {
                            edgesByNode[nodeIdx].add(
                                Rd5Edge(
                                    targetId = sourceId,
                                    targetLon = ilon,
                                    targetLat = ilat,
                                    tags = wayTags,
                                    isReverse = true,
                                    isExternal = false,
                                    lengthMeters = lengthM.coerceAtLeast(0.5),
                                    geometry = geom,
                                    geometryReversed = true
                                )
                            )
                        }
                    }
                }
            }

            return Rd5Subtile(
                lonIdx = lonIdx,
                latIdx = latIdx,
                nodeIds = nodeIds,
                nodeLons = nodeLons,
                nodeLats = nodeLats,
                nodeElevs = nodeElevs,
                edgesByNode = edgesByNode,
                indexById = indexById
            )
        }

        internal fun expandId(id32Init: Int, lonBase: Int, latBase: Int): Long {
            var id32 = id32Init
            var dlon = 0
            var dlat = 0
            var bm = 1
            while (bm < 0x8000) {
                if ((id32 and 1) != 0) dlon = dlon or bm
                if ((id32 and 2) != 0) dlat = dlat or bm
                id32 = id32 shr 2
                bm = bm shl 1
            }
            val lon32 = lonBase + dlon
            val lat32 = latBase + dlat
            return Rd5Coord.packNodeId(lon32, lat32)
        }

        internal fun shrinkId(ilon: Int, ilat: Int, lonBase: Int, latBase: Int): Int {
            val dlon = ilon - lonBase
            val dlat = ilat - latBase
            var id32 = 0
            var bm = 0x4000
            while (bm > 0) {
                id32 = id32 shl 2
                if ((dlon and bm) != 0) id32 = id32 or 1
                if ((dlat and bm) != 0) id32 = id32 or 2
                bm = bm shr 1
            }
            return id32
        }
    }
}
