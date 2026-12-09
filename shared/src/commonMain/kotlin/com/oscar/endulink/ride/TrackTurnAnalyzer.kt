package com.oscar.endulink.ride

import com.oscar.endulink.trail.GPXPoint
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.RouteNavigator
import com.oscar.endulink.trail.TrackProgress
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Analizador geométrico del próximo giro relevante sobre un track GPX activo.
 * Usa ventanas por distancia acumulada para ser inmune al ruido GPS y a la densidad de puntos.
 */
object TrackTurnAnalyzer {

    private const val DEFAULT_LOOKAHEAD_METERS = 900.0
    private const val DEFAULT_MAX_OFF_TRACK_METERS = 90.0
    private const val INCOMING_CHORD_METERS = 32.0
    private const val OUTGOING_CHORD_METERS = 38.0
    private const val MIN_EFFECTIVE_CHORD_METERS = 15.0
    private const val TURN_CLUSTER_WINDOW_KM = 0.030
    private const val MIN_TURN_ANGLE_DEG = 35.0

    fun computeNextTurn(
        route: GPXRoute?,
        trackProgress: TrackProgress?,
        maxLookaheadMeters: Double = DEFAULT_LOOKAHEAD_METERS,
        maxOffTrackMeters: Double = DEFAULT_MAX_OFF_TRACK_METERS
    ): NextTurnCue? {
        if (route == null || trackProgress == null) return null
        val pts = route.points
        if (pts.size < 3 || route.totalDistanceKm <= 0.03) return null
        if (trackProgress.routeId.isNotEmpty() && trackProgress.routeId != route.id) return null
        if (trackProgress.offTrackMeters > maxOffTrackMeters) return null

        val riderCumKm = (route.totalDistanceKm - trackProgress.remainingKm)
            .coerceIn(0.0, route.totalDistanceKm)
        val startIdx = trackProgress.nearestIndex.coerceIn(0, pts.lastIndex - 1)

        for (i in startIdx until pts.lastIndex) {
            val pt = pts[i]
            val distAheadM = (pt.cumulativeKm - riderCumKm) * 1000.0
            if (distAheadM > maxLookaheadMeters) break
            if (distAheadM < 0.0) continue

            val delta = measureTurnDeltaAt(pts, i) ?: continue
            if (abs(delta) < MIN_TURN_ANGLE_DEG) continue

            // Agrupa el ápice de la curva dentro de una ventana corta para elegir el punto más pronunciado
            var apexIdx = i
            var apexDelta = delta
            val clusterEndKm = pt.cumulativeKm + TURN_CLUSTER_WINDOW_KM
            for (k in (i + 1) until pts.lastIndex) {
                if (pts[k].cumulativeKm > clusterEndKm) break
                val nextDelta = measureTurnDeltaAt(pts, k) ?: continue
                if (nextDelta * delta > 0.0 && abs(nextDelta) > abs(apexDelta)) {
                    apexIdx = k
                    apexDelta = nextDelta
                }
            }

            val apexPoint = pts[apexIdx]
            val apexAheadM = ((apexPoint.cumulativeKm - riderCumKm) * 1000.0).coerceAtLeast(0.0)
            val roundedDistM = formatStepDistanceMeters(apexAheadM)
            val (direction, instruction) = classifyTurn(apexDelta)

            return NextTurnCue(
                direction = direction,
                instruction = instruction,
                distanceMeters = roundedDistM,
                targetCoordinate = apexPoint.coordinate
            )
        }

        val remainingM = trackProgress.remainingKm * 1000.0
        if (remainingM in 1.0..maxLookaheadMeters) {
            return NextTurnCue(
                direction = TurnDirection.ARRIVE,
                instruction = "Fin del track",
                distanceMeters = formatStepDistanceMeters(remainingM),
                targetCoordinate = pts.last().coordinate
            )
        }

        return null
    }

    private fun measureTurnDeltaAt(pts: List<GPXPoint>, idx: Int): Double? {
        if (idx <= 0 || idx >= pts.lastIndex) return null
        val vertex = pts[idx]
        val inCoord = walkChordPoint(pts, idx, step = -1, targetMeters = INCOMING_CHORD_METERS)
        val outCoord = walkChordPoint(pts, idx, step = 1, targetMeters = OUTGOING_CHORD_METERS)

        if (inCoord.distanceTo(vertex.coordinate) < MIN_EFFECTIVE_CHORD_METERS) return null
        if (vertex.coordinate.distanceTo(outCoord) < MIN_EFFECTIVE_CHORD_METERS) return null

        val inBearing = RouteNavigator.compassBearing(inCoord, vertex.coordinate)
        val outBearing = RouteNavigator.compassBearing(vertex.coordinate, outCoord)
        return ((outBearing - inBearing + 540.0) % 360.0) - 180.0
    }

    private fun walkChordPoint(
        pts: List<GPXPoint>,
        fromIdx: Int,
        step: Int,
        targetMeters: Double
    ): GeoCoord {
        val originKm = pts[fromIdx].cumulativeKm
        var idx = fromIdx + step
        var bestIdx = fromIdx
        while (idx in pts.indices) {
            bestIdx = idx
            val movedM = abs(pts[idx].cumulativeKm - originKm) * 1000.0
            if (movedM >= targetMeters) break
            idx += step
        }
        return pts[bestIdx].coordinate
    }

    private fun classifyTurn(deltaDeg: Double): Pair<TurnDirection, String> {
        val absDelta = abs(deltaDeg)
        val isRight = deltaDeg > 0.0
        return when {
            absDelta >= 155.0 -> TurnDirection.U_TURN to "Cambio de sentido"
            absDelta >= 120.0 -> if (isRight) {
                TurnDirection.SHARP_RIGHT to "Giro cerrado derecha"
            } else {
                TurnDirection.SHARP_LEFT to "Giro cerrado izquierda"
            }
            absDelta >= 60.0 -> if (isRight) {
                TurnDirection.RIGHT to "Gira a la derecha"
            } else {
                TurnDirection.LEFT to "Gira a la izquierda"
            }
            else -> if (isRight) {
                TurnDirection.SLIGHT_RIGHT to "Desvío a la derecha"
            } else {
                TurnDirection.SLIGHT_LEFT to "Desvío a la izquierda"
            }
        }
    }

    private fun formatStepDistanceMeters(rawMeters: Double): Int {
        if (rawMeters < 35.0) return 0
        return ((rawMeters / 10.0).roundToInt() * 10).coerceAtLeast(10)
    }
}
