package com.oscar.endulink.ride

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Cálculo astronómico solar local (ecuaciones NOAA) 100 % offline:
 * - Estima hora de salida y puesta de sol para la coordenada actual.
 * - Activa el aviso de luz restante configurable antes del ocaso.
 * - Calcula una curva suave de oscurecimiento (`rawNightFactor`) en crepúsculo y noche.
 */
object SunCalculator {

    private const val ZENITH_DEG = 90.833
    private const val MAX_NIGHT_FACTOR = 0.44f
    private const val DUSK_START_BEFORE_SUNSET_MIN = 40.0
    private const val DUSK_FULL_AFTER_SUNSET_MIN = 30.0
    private const val DAWN_START_BEFORE_SUNRISE_MIN = 30.0
    private const val DAWN_END_AFTER_SUNRISE_MIN = 35.0

    fun compute(
        latitude: Double,
        longitude: Double,
        nowEpochMs: Long,
        warningMinutes: Int = 60,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): DaylightInfo {
        val clampedLat = latitude.coerceIn(-65.0, 65.0)
        val clampedLon = longitude.coerceIn(-180.0, 180.0)
        val cleanWarnMin = warningMinutes.coerceIn(15, 120)

        val nowInstant = Instant.fromEpochMilliseconds(nowEpochMs)
        val localDt = nowInstant.toLocalDateTime(timeZone)
        val dayOfYear = localDt.dayOfYear

        val daysInYear = if (isLeapYear(localDt.year)) 366.0 else 365.0
        val gamma = (2.0 * PI / daysInYear) * (dayOfYear - 1 + 0.5)

        // Ecuación del tiempo (minutos) y declinación solar (radianes) — serie de Fourier NOAA
        val eqTimeMin = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) -
                0.032077 * sin(gamma) -
                0.014615 * cos(2.0 * gamma) -
                0.040849 * sin(2.0 * gamma)
            )

        val declRad = 0.006918 -
            0.399912 * cos(gamma) +
            0.070257 * sin(gamma) -
            0.006758 * cos(2.0 * gamma) +
            0.000907 * sin(2.0 * gamma) -
            0.002697 * cos(3.0 * gamma) +
            0.00148 * sin(3.0 * gamma)

        val latRad = clampedLat * PI / 180.0
        val zenithRad = ZENITH_DEG * PI / 180.0
        val denom = (cos(latRad) * cos(declRad)).let { if (kotlin.math.abs(it) < 1e-6) 1e-6 else it }
        val cosH = (cos(zenithRad) / denom) - tan(latRad) * tan(declRad)

        val baseUtcMidnightMs = LocalDateTime(
            year = localDt.year,
            monthNumber = localDt.monthNumber,
            dayOfMonth = localDt.dayOfMonth,
            hour = 0,
            minute = 0,
            second = 0
        ).toInstant(TimeZone.UTC).toEpochMilliseconds()

        if (cosH >= 1.0) {
            // Noche polar
            return DaylightInfo(
                sunsetEpochMs = nowEpochMs,
                sunsetLocalHm = "--:--",
                minutesToSunset = -60,
                isWarningActive = false,
                rawNightFactor = MAX_NIGHT_FACTOR
            )
        }
        if (cosH <= -1.0) {
            // Sol de medianoche
            return DaylightInfo(
                sunsetEpochMs = nowEpochMs + 12 * 3_600_000L,
                sunsetLocalHm = "--:--",
                minutesToSunset = 720,
                isWarningActive = false,
                rawNightFactor = 0f
            )
        }

        val haDeg = acos(cosH.coerceIn(-1.0, 1.0)) * 180.0 / PI
        val sunriseUtcMin = 720.0 - 4.0 * (clampedLon + haDeg) - eqTimeMin
        val sunsetUtcMin = 720.0 - 4.0 * (clampedLon - haDeg) - eqTimeMin

        val sunriseEpochMs = baseUtcMidnightMs + (sunriseUtcMin * 60_000.0).toLong()
        val sunsetEpochMs = baseUtcMidnightMs + (sunsetUtcMin * 60_000.0).toLong()

        val sunsetLocal = Instant.fromEpochMilliseconds(sunsetEpochMs).toLocalDateTime(timeZone)
        val sunsetHm = "${sunsetLocal.hour.toString().padStart(2, '0')}:${sunsetLocal.minute.toString().padStart(2, '0')}"

        val diffToSunsetMin = (sunsetEpochMs - nowEpochMs) / 60_000.0
        val minutesToSunset = diffToSunsetMin.roundToInt()
        val isWarningActive = minutesToSunset in -5..cleanWarnMin

        val diffFromSunriseMin = (nowEpochMs - sunriseEpochMs) / 60_000.0
        val nightFactor = computeSmoothNightFactor(
            diffFromSunriseMin = diffFromSunriseMin,
            diffToSunsetMin = diffToSunsetMin
        )

        return DaylightInfo(
            sunsetEpochMs = sunsetEpochMs,
            sunsetLocalHm = sunsetHm,
            minutesToSunset = minutesToSunset,
            isWarningActive = isWarningActive,
            rawNightFactor = nightFactor
        )
    }

    private fun computeSmoothNightFactor(
        diffFromSunriseMin: Double,
        diffToSunsetMin: Double
    ): Float {
        // Antes del amanecer o durante la transición matinal
        if (diffFromSunriseMin < DAWN_END_AFTER_SUNRISE_MIN) {
            if (diffFromSunriseMin <= -DAWN_START_BEFORE_SUNRISE_MIN) {
                return MAX_NIGHT_FACTOR
            }
            val t = ((diffFromSunriseMin + DAWN_START_BEFORE_SUNRISE_MIN) /
                (DAWN_START_BEFORE_SUNRISE_MIN + DAWN_END_AFTER_SUNRISE_MIN)).coerceIn(0.0, 1.0)
            val smooth = smoothStep(t)
            return ((1.0 - smooth) * MAX_NIGHT_FACTOR).toFloat().coerceIn(0f, MAX_NIGHT_FACTOR)
        }

        // Pleno día
        if (diffToSunsetMin > DUSK_START_BEFORE_SUNSET_MIN) {
            return 0f
        }

        // Transición gradual de atardecer hasta noche cerrada
        if (diffToSunsetMin > -DUSK_FULL_AFTER_SUNSET_MIN) {
            val elapsed = DUSK_START_BEFORE_SUNSET_MIN - diffToSunsetMin
            val totalSpan = DUSK_START_BEFORE_SUNSET_MIN + DUSK_FULL_AFTER_SUNSET_MIN
            val t = (elapsed / totalSpan).coerceIn(0.0, 1.0)
            val smooth = smoothStep(t)
            return (smooth * MAX_NIGHT_FACTOR).toFloat().coerceIn(0f, MAX_NIGHT_FACTOR)
        }

        // Noche cerrada tras el crepúsculo
        return MAX_NIGHT_FACTOR
    }

    private fun smoothStep(x: Double): Double {
        val c = x.coerceIn(0.0, 1.0)
        return c * c * (3.0 - 2.0 * c)
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }
}
