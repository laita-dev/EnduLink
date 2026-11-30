package com.oscar.endulink.ride

import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.TrackProgress
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Calcula el progreso sobre el track GPX activo y detecta rampas pronunciadas próximas
 * a partir del perfil de elevación del GPX filtrando ruido puntual de altitud.
 */
object RouteProgressCalculator {

    private const val MIN_LOOKAHEAD_METERS = 25.0
    private const val MAX_LOOKAHEAD_METERS = 360.0
    private const val MIN_CHORD_METERS = 55.0
    private const val MAX_CHORD_METERS = 165.0
    private const val MIN_ELEVATION_DELTA_M = 6.0
    private const val MAX_REALISTIC_GRADE_PCT = 60

    fun computeProgress(
        route: GPXRoute?,
        trackProgress: TrackProgress?
    ): RouteProgressInfo? {
        if (route == null || trackProgress == null) return null
        if (route.points.size < 2 || route.totalDistanceKm <= 0.01) return null
        if (trackProgress.routeId.isNotEmpty() && trackProgress.routeId != route.id) return null

        val totalKm = route.totalDistanceKm.coerceAtLeast(0.01)
        val remainingKm = trackProgress.remainingKm.coerceIn(0.0, totalKm)
        val traveledKm = (totalKm - remainingKm).coerceIn(0.0, totalKm)
        val fraction = (traveledKm / totalKm).toFloat().coerceIn(0f, 1f)
        val percent = (fraction * 100f).roundToInt().coerceIn(0, 100)

        return RouteProgressInfo(
            traveledKm = traveledKm,
            remainingKm = remainingKm,
            totalKm = totalKm,
            percent = percent,
            fraction = fraction
        )
    }

    fun computeSlopeWarning(
        route: GPXRoute?,
        trackProgress: TrackProgress?,
        thresholdPct: Int,
        maxOffTrackMeters: Double = 90.0
    ): SlopeWarning? {
        if (route == null || trackProgress == null) return null
        val pts = route.points
        if (pts.size < 2 || route.totalDistanceKm <= 0.02) return null
        if (trackProgress.routeId.isNotEmpty() && trackProgress.routeId != route.id) return null
        if (trackProgress.offTrackMeters > maxOffTrackMeters) return null

        val cleanThreshold = thresholdPct.coerceIn(8, 25)
        val startIdx = trackProgress.nearestIndex.coerceIn(0, pts.lastIndex - 1)
        val riderCumulativeKm = (route.totalDistanceKm - trackProgress.remainingKm)
            .coerceIn(0.0, route.totalDistanceKm)

        var bestWarning: SlopeWarning? = null
        var bestScore = 0.0

        for (i in startIdx until pts.lastIndex) {
            val pStart = pts[i]
            val eleStart = pStart.elevation ?: continue
            val distFromRiderM = (pStart.cumulativeKm - riderCumulativeKm) * 1000.0
            if (distFromRiderM > MAX_LOOKAHEAD_METERS) break
            if (distFromRiderM < -20.0) continue

            for (j in (i + 1)..pts.lastIndex) {
                val pEnd = pts[j]
                val chordM = (pEnd.cumulativeKm - pStart.cumulativeKm) * 1000.0
                if (chordM < MIN_CHORD_METERS) continue
                if (chordM > MAX_CHORD_METERS) break

                val eleEnd = pEnd.elevation ?: continue
                val deltaEle = eleEnd - eleStart
                if (abs(deltaEle) < MIN_ELEVATION_DELTA_M) continue

                val rawGrade = ((deltaEle / chordM) * 100.0).roundToInt()
                val absGrade = abs(rawGrade)
                if (absGrade < cleanThreshold || absGrade > MAX_REALISTIC_GRADE_PCT) continue

                val effectiveAheadM = distFromRiderM.coerceAtLeast(MIN_LOOKAHEAD_METERS)
                if (effectiveAheadM > MAX_LOOKAHEAD_METERS) continue

                // Prioriza rampas cercanas y más pronunciadas sin saltar erráticamente
                val proximityFactor = 1.0 - (effectiveAheadM / (MAX_LOOKAHEAD_METERS + 120.0)) * 0.28
                val score = absGrade * proximityFactor
                if (score > bestScore) {
                    bestScore = score
                    val roundedDistM = (((effectiveAheadM / 10.0).roundToInt()) * 10).coerceAtLeast(20)
                    bestWarning = SlopeWarning(
                        gradePercent = rawGrade,
                        distanceAheadMeters = roundedDistM,
                        elevationDeltaM = deltaEle.roundToInt()
                    )
                }
            }
        }

        return bestWarning
    }
}
