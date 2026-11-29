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
    val showWaypointsOnTft: Boolean = true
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
        if (gatewayCandidateIP == "192.168.43.1" ||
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
