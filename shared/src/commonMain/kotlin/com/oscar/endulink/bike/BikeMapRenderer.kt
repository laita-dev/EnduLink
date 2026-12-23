package com.oscar.endulink.bike

import androidx.compose.ui.graphics.ImageBitmap
import com.oscar.endulink.group.GroupMember
import com.oscar.endulink.platform.RiderTelemetry
import com.oscar.endulink.platform.TftPhoneNotification
import com.oscar.endulink.tiles.MapLayer
import com.oscar.endulink.tiles.TileMath
import com.oscar.endulink.tiles.TileStore
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GPXWaypoint
import com.oscar.endulink.trail.GeoCoord
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun currentTftClockHm(): String {
    val local = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    return "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}

internal fun formatTftEtaHm(remainingMinutes: Int): String {
    val etaInstant = Instant.fromEpochMilliseconds(
        Clock.System.now().toEpochMilliseconds() + remainingMinutes.coerceAtLeast(0) * 60_000L
    )
    val local = etaInstant.toLocalDateTime(TimeZone.currentSystemDefault())
    return "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}

internal fun formatTftDuration(remainingMinutes: Int): String {
    val mins = remainingMinutes.coerceAtLeast(0)
    return if (mins >= 60) {
        val h = mins / 60
        val m = mins % 60
        "${h}H ${m.toString().padStart(2, '0')}M"
    } else {
        "$mins MIN"
    }
}

@Serializable
enum class TftHudSlot(val label: String, val shortLabel: String) {
    TOP_LEFT("Arriba izq.", "Arr. I"),
    TOP_RIGHT("Arriba der.", "Arr. D"),
    BOTTOM_LEFT("Abajo izq.", "Abj. I"),
    BOTTOM_RIGHT("Abajo der.", "Abj. D");

    val isTop: Boolean get() = this == TOP_LEFT || this == TOP_RIGHT
    val isLeft: Boolean get() = this == TOP_LEFT || this == BOTTOM_LEFT
}

@Serializable
enum class TftTurnCardPosition(val label: String) {
    BOTTOM("Abajo centro"),
    TOP("Arriba centro")
}

@Serializable
enum class TftHudPreset(val label: String) {
    STANDARD("Estándar"),
    INVERTED("Invertido"),
    MINIMAL("Minimalista")
}

enum class TftHudBlock(val label: String) {
    SPEED("Velocidad"),
    ALTITUDE("Altitud"),
    STATUS("Hora y batería"),
    NAV_SUMMARY("Progreso ruta")
}

@Serializable
enum class AndroidVideoEncoderMode(val label: String, val shortLabel: String) {
    AUTO("Auto (Recomendado)", "Auto"),
    HARDWARE_YUV("Hardware YUV", "HW YUV"),
    HARDWARE_SURFACE("Surface directo", "Surface"),
    SOFTWARE("Software (Universal)", "SW")
}

@Serializable
data class TftHudLayoutConfig(
    val showSpeed: Boolean = true,
    val showAltitude: Boolean = true,
    val showClock: Boolean = true,
    val showBattery: Boolean = true,
    val showNavSummary: Boolean = true,
    val showNextTurn: Boolean = true,
    val speedSlot: TftHudSlot = TftHudSlot.BOTTOM_LEFT,
    val altitudeSlot: TftHudSlot = TftHudSlot.BOTTOM_RIGHT,
    val statusSlot: TftHudSlot = TftHudSlot.TOP_RIGHT,
    val navSummarySlot: TftHudSlot = TftHudSlot.TOP_LEFT,
    val turnCardPosition: TftTurnCardPosition = TftTurnCardPosition.BOTTOM
) {
    fun slotOf(block: TftHudBlock): TftHudSlot = when (block) {
        TftHudBlock.SPEED -> speedSlot
        TftHudBlock.ALTITUDE -> altitudeSlot
        TftHudBlock.STATUS -> statusSlot
        TftHudBlock.NAV_SUMMARY -> navSummarySlot
    }

    /**
     * Asigna `targetSlot` al bloque indicado e intercambia automáticamente con quien ocupaba
     * esa esquina para garantizar que nunca se solapen dos tarjetas en la TFT.
     */
    fun assignSlot(block: TftHudBlock, targetSlot: TftHudSlot): TftHudLayoutConfig {
        val norm = normalized()
        val prevSlot = norm.slotOf(block)
        if (prevSlot == targetSlot) return norm

        val occupant = TftHudBlock.entries.firstOrNull { it != block && norm.slotOf(it) == targetSlot }
        fun withSlot(cfg: TftHudLayoutConfig, b: TftHudBlock, s: TftHudSlot): TftHudLayoutConfig = when (b) {
            TftHudBlock.SPEED -> cfg.copy(speedSlot = s)
            TftHudBlock.ALTITUDE -> cfg.copy(altitudeSlot = s)
            TftHudBlock.STATUS -> cfg.copy(statusSlot = s)
            TftHudBlock.NAV_SUMMARY -> cfg.copy(navSummarySlot = s)
        }

        var updated = withSlot(norm, block, targetSlot)
        if (occupant != null) {
            updated = withSlot(updated, occupant, prevSlot)
        }
        return updated.normalized()
    }

    /** Garantiza 4 esquinas únicas sin colisiones incluso al cargar JSON editado o incompleto. */
    fun normalized(): TftHudLayoutConfig {
        val used = LinkedHashSet<TftHudSlot>()
        val allSlots = TftHudSlot.entries
        fun claim(preferred: TftHudSlot): TftHudSlot {
            if (used.add(preferred)) return preferred
            val free = allSlots.first { it !in used }
            used.add(free)
            return free
        }
        val sSpeed = claim(speedSlot)
        val sAlt = claim(altitudeSlot)
        val sStatus = claim(statusSlot)
        val sNav = claim(navSummarySlot)
        return copy(
            speedSlot = sSpeed,
            altitudeSlot = sAlt,
            statusSlot = sStatus,
            navSummarySlot = sNav
        )
    }

    fun matchesPreset(preset: TftHudPreset): Boolean = normalized() == fromPreset(preset)

    companion object {
        fun fromPreset(preset: TftHudPreset): TftHudLayoutConfig = when (preset) {
            TftHudPreset.STANDARD -> TftHudLayoutConfig()
            TftHudPreset.INVERTED -> TftHudLayoutConfig(
                showSpeed = true,
                showAltitude = true,
                showClock = true,
                showBattery = true,
                showNavSummary = true,
                showNextTurn = true,
                speedSlot = TftHudSlot.TOP_LEFT,
                altitudeSlot = TftHudSlot.TOP_RIGHT,
                navSummarySlot = TftHudSlot.BOTTOM_LEFT,
                statusSlot = TftHudSlot.BOTTOM_RIGHT,
                turnCardPosition = TftTurnCardPosition.TOP
            )
            TftHudPreset.MINIMAL -> TftHudLayoutConfig(
                showSpeed = true,
                showAltitude = false,
                showClock = true,
                showBattery = false,
                showNavSummary = true,
                showNextTurn = true,
                speedSlot = TftHudSlot.BOTTOM_LEFT,
                altitudeSlot = TftHudSlot.BOTTOM_RIGHT,
                statusSlot = TftHudSlot.TOP_RIGHT,
                navSummarySlot = TftHudSlot.TOP_LEFT,
                turnCardPosition = TftTurnCardPosition.BOTTOM
            )
        }
    }
}

data class TftHudRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun scaled(factor: Float): TftHudRect =
        TftHudRect(left * factor, top * factor, right * factor, bottom * factor)
}

data class TftHudSolvedLayout(
    val speedRect: TftHudRect?,
    val altitudeRect: TftHudRect?,
    val clockRect: TftHudRect?,
    val batteryRect: TftHudRect?,
    val statusGroupRect: TftHudRect?,
    val navSummaryRect: TftHudRect?,
    val groupBadgeRect: TftHudRect?,
    val topLeftBottom: Float,
    val topRightBottom: Float,
    val bottomLeftTop: Float,
    val bottomRightTop: Float,
    val bottomCenterLeft: Float,
    val bottomCenterRight: Float,
    val topCenterLeft: Float,
    val topCenterRight: Float,
    val turnCardPosition: TftTurnCardPosition,
    val vw: Float,
    val vh: Float
) {
    /**
     * Calcula el rectángulo para la tarjeta central (próximo giro o aviso fuera de GPX)
     * respetando `turnCardPosition` (`BOTTOM` o `TOP`) y aprovechando todo el ancho disponible
     * cuando las esquinas adyacentes están ocultas.
     */
    fun resolveCenterCardRect(cardHeight: Float, minInlineWidth: Float): TftHudRect? {
        val marginX = 14f
        val marginBottom = 14f
        val marginTop = 12f
        return when (turnCardPosition) {
            TftTurnCardPosition.BOTTOM -> {
                if (bottomCenterRight - bottomCenterLeft >= minInlineWidth) {
                    TftHudRect(bottomCenterLeft, vh - cardHeight - marginBottom, bottomCenterRight, vh - marginBottom)
                } else {
                    val stackBottom = minOf(bottomLeftTop, bottomRightTop) - 8f
                    val stackTop = stackBottom - cardHeight
                    if (stackTop > maxOf(topLeftBottom, topRightBottom) + 12f) {
                        TftHudRect(marginX, stackTop, vw - marginX, stackBottom)
                    } else {
                        null
                    }
                }
            }
            TftTurnCardPosition.TOP -> {
                if (topCenterRight - topCenterLeft >= minInlineWidth) {
                    TftHudRect(topCenterLeft, marginTop, topCenterRight, marginTop + cardHeight)
                } else {
                    val stackTop = maxOf(topLeftBottom, topRightBottom, groupBadgeRect?.bottom ?: marginTop) + 6f
                    val stackBottom = stackTop + cardHeight
                    if (stackBottom < minOf(bottomLeftTop, bottomRightTop) - 12f) {
                        TftHudRect(marginX, stackTop, vw - marginX, stackBottom)
                    } else {
                        null
                    }
                }
            }
        }
    }
}

/**
 * Motor compartido de geometría HUD TFT (Android e iOS 1:1) en coordenadas virtuales (`vw × vh`).
 */
object TftHudLayoutSolver {
    const val MARGIN_X = 14f
    const val MARGIN_TOP = 12f
    const val MARGIN_BOTTOM = 14f
    const val GAP = 10f
    const val PILL_GAP = 8f

    fun solve(
        vw: Float,
        vh: Float,
        rawLayout: TftHudLayoutConfig,
        speedVisible: Boolean,
        speedW: Float,
        speedH: Float,
        altitudeVisible: Boolean,
        altitudeW: Float,
        altitudeH: Float,
        clockVisible: Boolean,
        clockW: Float,
        batteryVisible: Boolean,
        batteryW: Float,
        statusH: Float,
        navVisible: Boolean,
        navDesiredW: Float,
        navH: Float,
        groupBadgeVisible: Boolean,
        groupBadgeW: Float = 86f,
        groupBadgeH: Float = 26f
    ): TftHudSolvedLayout {
        val layout = rawLayout.normalized()
        val hasStatus = clockVisible || batteryVisible
        val statusTotalW = when {
            clockVisible && batteryVisible -> clockW + PILL_GAP + batteryW
            clockVisible -> clockW
            batteryVisible -> batteryW
            else -> 0f
        }

        fun placeCorner(slot: TftHudSlot, width: Float, height: Float): TftHudRect {
            val left = if (slot.isLeft) MARGIN_X else vw - MARGIN_X - width
            val top = if (slot.isTop) MARGIN_TOP else vh - MARGIN_BOTTOM - height
            return TftHudRect(left, top, left + width, top + height)
        }

        val speedRect = if (speedVisible) placeCorner(layout.speedSlot, speedW, speedH) else null
        val altitudeRect = if (altitudeVisible) placeCorner(layout.altitudeSlot, altitudeW, altitudeH) else null

        val statusGroupRect = if (hasStatus) placeCorner(layout.statusSlot, statusTotalW, statusH) else null
        val clockRect: TftHudRect?
        val batteryRect: TftHudRect?
        if (statusGroupRect != null) {
            if (clockVisible && batteryVisible) {
                clockRect = TftHudRect(
                    statusGroupRect.left,
                    statusGroupRect.top,
                    statusGroupRect.left + clockW,
                    statusGroupRect.bottom
                )
                batteryRect = TftHudRect(
                    clockRect.right + PILL_GAP,
                    statusGroupRect.top,
                    statusGroupRect.right,
                    statusGroupRect.bottom
                )
            } else if (clockVisible) {
                clockRect = statusGroupRect
                batteryRect = null
            } else {
                clockRect = null
                batteryRect = statusGroupRect
            }
        } else {
            clockRect = null
            batteryRect = null
        }

        // Calcular el espacio libre horizontal para navSummary sin chocar con el bloque opuesto en su misma fila
        val navSlot = layout.navSummarySlot
        val oppositeSlot = when (navSlot) {
            TftHudSlot.TOP_LEFT -> TftHudSlot.TOP_RIGHT
            TftHudSlot.TOP_RIGHT -> TftHudSlot.TOP_LEFT
            TftHudSlot.BOTTOM_LEFT -> TftHudSlot.BOTTOM_RIGHT
            TftHudSlot.BOTTOM_RIGHT -> TftHudSlot.BOTTOM_LEFT
        }
        val oppositeRect = listOfNotNull(
            speedRect?.takeIf { layout.speedSlot == oppositeSlot },
            altitudeRect?.takeIf { layout.altitudeSlot == oppositeSlot },
            statusGroupRect?.takeIf { layout.statusSlot == oppositeSlot }
        ).firstOrNull()

        val maxNavW = if (oppositeRect != null) {
            if (navSlot.isLeft) {
                (oppositeRect.left - GAP - MARGIN_X).coerceAtLeast(116f)
            } else {
                (vw - MARGIN_X - (oppositeRect.right + GAP)).coerceAtLeast(116f)
            }
        } else {
            (vw - MARGIN_X * 2f).coerceAtLeast(140f)
        }
        val navSummaryRect = if (navVisible) {
            placeCorner(navSlot, navDesiredW.coerceAtMost(maxNavW), navH)
        } else {
            null
        }

        fun rectIn(slot: TftHudSlot): TftHudRect? = listOfNotNull(
            speedRect?.takeIf { layout.speedSlot == slot },
            altitudeRect?.takeIf { layout.altitudeSlot == slot },
            statusGroupRect?.takeIf { layout.statusSlot == slot },
            navSummaryRect?.takeIf { layout.navSummarySlot == slot }
        ).firstOrNull()

        val tl = rectIn(TftHudSlot.TOP_LEFT)
        val tr = rectIn(TftHudSlot.TOP_RIGHT)
        val bl = rectIn(TftHudSlot.BOTTOM_LEFT)
        val br = rectIn(TftHudSlot.BOTTOM_RIGHT)

        val topLeftBottom = tl?.bottom ?: MARGIN_TOP
        val topRightBottom = tr?.bottom ?: MARGIN_TOP
        val bottomLeftTop = bl?.top ?: (vh - MARGIN_BOTTOM)
        val bottomRightTop = br?.top ?: (vh - MARGIN_BOTTOM)

        val groupBadgeRect = if (groupBadgeVisible) {
            val gTop = if (tr != null) tr.bottom + 6f else MARGIN_TOP
            TftHudRect(vw - groupBadgeW - MARGIN_X, gTop, vw - MARGIN_X, gTop + groupBadgeH)
        } else {
            null
        }

        val bottomCenterLeft = if (bl != null) bl.right + GAP else MARGIN_X
        val bottomCenterRight = if (br != null) br.left - GAP else vw - MARGIN_X
        val topCenterLeft = if (tl != null) tl.right + GAP else MARGIN_X
        val topCenterRight = if (tr != null) tr.left - GAP else vw - MARGIN_X

        return TftHudSolvedLayout(
            speedRect = speedRect,
            altitudeRect = altitudeRect,
            clockRect = clockRect,
            batteryRect = batteryRect,
            statusGroupRect = statusGroupRect,
            navSummaryRect = navSummaryRect,
            groupBadgeRect = groupBadgeRect,
            topLeftBottom = topLeftBottom,
            topRightBottom = topRightBottom,
            bottomLeftTop = bottomLeftTop,
            bottomRightTop = bottomRightTop,
            bottomCenterLeft = bottomCenterLeft,
            bottomCenterRight = bottomCenterRight,
            topCenterLeft = topCenterLeft,
            topCenterRight = topCenterRight,
            turnCardPosition = layout.turnCardPosition,
            vw = vw,
            vh = vh
        )
    }
}

@Serializable
data class BikeMapConfig(
    val zoom: Int = 15,
    val orientation: String = "heading", // "heading" or "north"
    val tileMagnification: Double = 1.45, // 1.10 = Peq, 1.45 = Med, 1.80 = Grd
    val autoZoomBySpeed: Boolean = true,
    val bitrateKbps: Int = 0, // 0 = Auto (2500 kbps), 2000, 3000, 5000
    val mapLayerRaw: String? = null, // null = misma capa que el móvil
    val autoZoomLowSpeedKmh: Int = 30,
    val autoZoomMidSpeedKmh: Int = 75,
    val autoZoomLowLevel: Int = 17,
    val autoZoomMidLevel: Int = 15,
    val autoZoomHighLevel: Int = 13,
    val showGroupMembersOnTft: Boolean = true,
    val showGroupNamesOnTft: Boolean = true,
    val showGroupEdgeRadarOnTft: Boolean = true,
    val showGroupHudBadgeOnTft: Boolean = true,
    val showGroupAlertsOnTft: Boolean = true,
    val showPhoneNotificationsOnTft: Boolean = true,
    val tftNotificationDurationSeconds: Int = 6,
    val showGpxOffTrackWarning: Boolean = true,
    val tftHudFontScale: Float = 1.0f,
    val showWaypointLabelsOnTft: Boolean = true,
    val gpxOffTrackThresholdMeters: Int = 35,
    val trackStrokeScale: Float = 1.0f,
    val showTrackDirectionArrows: Boolean = true,
    val showWaypointsOnTft: Boolean = true,
    val tftHudLayout: TftHudLayoutConfig = TftHudLayoutConfig(),
    val androidVideoEncoderMode: AndroidVideoEncoderMode = AndroidVideoEncoderMode.AUTO,
    val preferSurfaceInAuto: Boolean = false,
    val adaptiveIdleFps: Boolean = true,
    val experimentalMainProfile: Boolean = false
) {
    fun resolveEffectiveZoom(speedKmh: Double): Int {
        if (!autoZoomBySpeed) return zoom.coerceIn(5, 18)
        val lowSpd = autoZoomLowSpeedKmh.coerceIn(5, 120)
        val midSpd = autoZoomMidSpeedKmh.coerceIn(lowSpd + 10, 180)
        return when {
            speedKmh < lowSpd -> autoZoomLowLevel
            speedKmh < midSpd -> autoZoomMidLevel
            else -> autoZoomHighLevel
        }.coerceIn(10, 18)
    }
}

data class WifiSnapshot(
    val phoneIP: String,
    val gatewayCandidateIP: String,
    val ssid: String? = null,
    val interfaceName: String? = null
) {
    fun isLikelyBikeWifi(savedQr: BikeQr? = null, knownBikeGateway: String? = null): Boolean {
        if (!knownBikeGateway.isNullOrBlank() && gatewayCandidateIP == knownBikeGateway) {
            return true
        }
        if (gatewayCandidateIP == "192.168.13.1" ||
            gatewayCandidateIP == "192.168.43.1" ||
            gatewayCandidateIP == "192.168.49.1" ||
            gatewayCandidateIP == "192.168.169.1" ||
            gatewayCandidateIP == "192.168.10.1"
        ) {
            return true
        }
        val cleanSsid = ssid?.trim()?.trim('"').orEmpty()
        if (cleanSsid.isNotEmpty() && !cleanSsid.equals("<unknown ssid>", ignoreCase = true)) {
            if (!savedQr?.ssid.isNullOrBlank() && cleanSsid.equals(savedQr!!.ssid.trim(), ignoreCase = true)) {
                return true
            }
            if (cleanSsid.startsWith("DIRECT-", ignoreCase = true) ||
                cleanSsid.startsWith("HJ-", ignoreCase = true) ||
                cleanSsid.contains("CARBIT", ignoreCase = true) ||
                cleanSsid.contains("RIEJU", ignoreCase = true)
            ) {
                return true
            }
        }
        return false
    }
}

expect fun getWifiSnapshot(): WifiSnapshot?

data class TftProjectedWaypoint(
    val waypoint: GPXWaypoint,
    val screenX: Float,
    val screenY: Float,
    val colorArgb: Long,
    val isUserWaypoint: Boolean,
    val showLabel: Boolean
)

/**
 * Proyección y selección unificada (Android + iOS) de waypoints para la pantalla TFT.
 * Proyecta directamente al espacio real de pantalla (evitando recortes al circular en E/O)
 * y prioriza siempre los waypoints propios del usuario frente a tracks GPX densos.
 */
object TftWaypointLayout {

    fun waypointColorArgb(symbol: String?): Long {
        val sym = symbol?.lowercase().orEmpty()
        return when {
            sym.contains("danger") || sym.contains("hazard") || sym.contains("alert") -> 0xFFFF1744L
            sym.contains("gate") || sym.contains("obstacle") -> 0xFFFF9800L
            sym.contains("rock") -> 0xFFFF5722L
            sym.contains("water") || sym.contains("fountain") -> 0xFF00E5FFL
            sym.contains("fuel") || sym.contains("gas") -> 0xFF00E676L
            sym.contains("camp") -> 0xFFAB47BCL
            else -> 0xFFFFC107L
        }
    }

    fun projectPoint(
        coord: GeoCoord,
        mapCenter: GeoCoord,
        zoom: Int,
        tileSizePx: Float,
        mapHeadingDeg: Double,
        anchorX: Float,
        anchorY: Float
    ): Pair<Float, Float> {
        val (centerFracX, centerFracY) = TileMath.latLonToFractionalTile(
            mapCenter.latitude,
            mapCenter.longitude,
            zoom
        )
        val (fx, fy) = TileMath.latLonToFractionalTile(coord.latitude, coord.longitude, zoom)
        val lx = (fx - centerFracX) * tileSizePx
        val ly = (fy - centerFracY) * tileSizePx
        val rad = -mapHeadingDeg * PI / 180.0
        val cosR = cos(rad)
        val sinR = sin(rad)
        val sx = (anchorX + (lx * cosR - ly * sinR)).toFloat()
        val sy = (anchorY + (lx * sinR + ly * cosR)).toFloat()
        return sx to sy
    }

    fun computeWaypoints(
        userWaypoints: List<GPXWaypoint>,
        routeWaypoints: List<GPXWaypoint>,
        mapCenter: GeoCoord,
        zoom: Int,
        tileSizePx: Float,
        mapHeadingDeg: Double,
        anchorX: Float,
        anchorY: Float,
        width: Float,
        height: Float,
        scale: Float,
        showLabels: Boolean,
        maxPins: Int = 60,
        maxLabels: Int = 20
    ): List<TftProjectedWaypoint> {
        if (userWaypoints.isEmpty() && routeWaypoints.isEmpty()) return emptyList()

        val (centerFracX, centerFracY) = TileMath.latLonToFractionalTile(
            mapCenter.latitude,
            mapCenter.longitude,
            zoom
        )
        val rad = -mapHeadingDeg * PI / 180.0
        val cosR = cos(rad)
        val sinR = sin(rad)
        val margin = 44f * scale

        val result = ArrayList<TftProjectedWaypoint>(minOf(maxPins, userWaypoints.size + routeWaypoints.size))
        val seenIds = HashSet<String>(userWaypoints.size + routeWaypoints.size)
        val seenCoords = ArrayList<Pair<Double, Double>>(minOf(maxPins, userWaypoints.size + routeWaypoints.size))
        val labelPositions = ArrayList<Pair<Float, Float>>(maxLabels)
        var labelCount = 0

        fun processList(list: List<GPXWaypoint>, isUser: Boolean) {
            for (wpt in list) {
                if (result.size >= maxPins) break
                if (wpt.id.isNotBlank() && !seenIds.add(wpt.id)) continue
                val duplicateCoord = seenCoords.any { (lat, lon) ->
                    abs(lat - wpt.latitude) < 1e-6 && abs(lon - wpt.longitude) < 1e-6
                }
                if (duplicateCoord) continue

                val (fx, fy) = TileMath.latLonToFractionalTile(wpt.latitude, wpt.longitude, zoom)
                val lx = (fx - centerFracX) * tileSizePx
                val ly = (fy - centerFracY) * tileSizePx
                val sx = (anchorX + (lx * cosR - ly * sinR)).toFloat()
                val sy = (anchorY + (lx * sinR + ly * cosR)).toFloat()

                if (sx !in -margin..(width + margin) || sy !in -margin..(height + margin)) continue

                seenCoords.add(wpt.latitude to wpt.longitude)

                var drawLabel = false
                if (showLabels && labelCount < maxLabels && wpt.name.isNotBlank()) {
                    val overlaps = labelPositions.any { (px, py) ->
                        abs(px - sx) < 88f * scale && abs(py - sy) < 26f * scale
                    }
                    if (!overlaps) {
                        drawLabel = true
                        labelPositions.add(sx to sy)
                        labelCount++
                    }
                }

                result.add(
                    TftProjectedWaypoint(
                        waypoint = wpt,
                        screenX = sx,
                        screenY = sy,
                        colorArgb = waypointColorArgb(wpt.symbol),
                        isUserWaypoint = isUser,
                        showLabel = drawLabel
                    )
                )
            }
        }

        // Prioridad 1: waypoints propios del usuario; Prioridad 2: waypoints del track GPX
        processList(userWaypoints, isUser = true)
        processList(routeWaypoints, isUser = false)
        return result
    }
}

/**
 * Renderizador de mapa y HUD dedicado e independiente para la pantalla de la moto (TFT EasyConn / Carbit).
 * Funciona de manera autónoma al móvil, exactamente como `BikeMapCanvas.swift` en iOS.
 */
expect class BikeMapRenderer(tileStore: TileStore) {
    fun renderRgba(
        width: Int,
        height: Int,
        config: BikeMapConfig,
        rider: RiderTelemetry,
        layer: MapLayer,
        activeRoute: GPXRoute?,
        roadRouteCoordinates: List<GeoCoord>?,
        isNavigating: Boolean,
        remainingKm: Double?,
        nextInstruction: String?,
        waypoints: List<GPXWaypoint> = emptyList(),
        intermediateStops: List<GeoCoord> = emptyList(),
        remainingMinutes: Int? = null,
        routeTypeLabel: String? = null,
        groupMembers: List<GroupMember> = emptyList(),
        groupActiveCount: Int = 0,
        activeNotification: TftPhoneNotification? = null,
        gpxOffTrackTarget: GeoCoord? = null,
        gpxOffTrackMeters: Double? = null,
        destinationPin: GeoCoord? = null
    ): ByteArray?

    fun renderBgraInts(
        width: Int,
        height: Int,
        config: BikeMapConfig,
        rider: RiderTelemetry,
        layer: MapLayer,
        activeRoute: GPXRoute?,
        roadRouteCoordinates: List<GeoCoord>?,
        isNavigating: Boolean,
        remainingKm: Double?,
        nextInstruction: String?,
        waypoints: List<GPXWaypoint> = emptyList(),
        intermediateStops: List<GeoCoord> = emptyList(),
        remainingMinutes: Int? = null,
        routeTypeLabel: String? = null,
        groupMembers: List<GroupMember> = emptyList(),
        groupActiveCount: Int = 0,
        activeNotification: TftPhoneNotification? = null,
        gpxOffTrackTarget: GeoCoord? = null,
        gpxOffTrackMeters: Double? = null,
        destinationPin: GeoCoord? = null
    ): IntArray?

    fun renderToNativeCanvas(
        nativeCanvas: Any,
        width: Int,
        height: Int,
        config: BikeMapConfig,
        rider: RiderTelemetry,
        layer: MapLayer,
        activeRoute: GPXRoute?,
        roadRouteCoordinates: List<GeoCoord>?,
        isNavigating: Boolean,
        remainingKm: Double?,
        nextInstruction: String?,
        waypoints: List<GPXWaypoint> = emptyList(),
        intermediateStops: List<GeoCoord> = emptyList(),
        remainingMinutes: Int? = null,
        routeTypeLabel: String? = null,
        groupMembers: List<GroupMember> = emptyList(),
        groupActiveCount: Int = 0,
        activeNotification: TftPhoneNotification? = null,
        gpxOffTrackTarget: GeoCoord? = null,
        gpxOffTrackMeters: Double? = null,
        destinationPin: GeoCoord? = null
    ): Boolean

    fun renderPreview(
        width: Int,
        height: Int,
        config: BikeMapConfig,
        rider: RiderTelemetry,
        layer: MapLayer,
        activeRoute: GPXRoute?,
        roadRouteCoordinates: List<GeoCoord>?,
        isNavigating: Boolean,
        remainingKm: Double?,
        nextInstruction: String?,
        waypoints: List<GPXWaypoint> = emptyList(),
        intermediateStops: List<GeoCoord> = emptyList(),
        remainingMinutes: Int? = null,
        routeTypeLabel: String? = null,
        groupMembers: List<GroupMember> = emptyList(),
        groupActiveCount: Int = 0,
        activeNotification: TftPhoneNotification? = null,
        gpxOffTrackTarget: GeoCoord? = null,
        gpxOffTrackMeters: Double? = null,
        destinationPin: GeoCoord? = null
    ): ImageBitmap?
}
