package com.oscar.endulink.ride

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

/**
 * Formato visual para mostrar el avance del track GPX tanto en el móvil como en la pantalla TFT.
 */
@Serializable
enum class RouteProgressFormat(val label: String, val subtitle: String) {
    COMPACT(
        label = "Compacto (clásico)",
        subtitle = "Muestra únicamente los kilómetros restantes como hasta ahora"
    ),
    PROGRESS_BAR(
        label = "Barra completa (nuevo)",
        subtitle = "Añade barra de progreso, km recorridos/totales y porcentaje en móvil y TFT"
    )
}

/**
 * Ajustes persistidos de las funciones de asistencia en ruta y visibilidad solar.
 */
@Serializable
data class RideSettings(
    val progressFormat: RouteProgressFormat = RouteProgressFormat.PROGRESS_BAR,
    val showSlopeWarnings: Boolean = true,
    val slopeWarningThresholdPct: Int = 12,
    val showSunsetWarning: Boolean = true,
    val sunsetWarningMinutes: Int = 60,
    val gradualNightModeEnabled: Boolean = false
) {
    fun normalized(): RideSettings = copy(
        slopeWarningThresholdPct = slopeWarningThresholdPct.coerceIn(8, 25),
        sunsetWarningMinutes = sunsetWarningMinutes.coerceIn(15, 120)
    )
}

/**
 * Estado calculado del avance sobre el track GPX activo.
 */
data class RouteProgressInfo(
    val traveledKm: Double,
    val remainingKm: Double,
    val totalKm: Double,
    val percent: Int,
    val fraction: Float
)

/**
 * Aviso anticipado de rampa fuerte (subida o bajada) en los próximos metros del track GPX.
 */
data class SlopeWarning(
    val gradePercent: Int,
    val distanceAheadMeters: Int,
    val elevationDeltaM: Int
) {
    val isClimb: Boolean get() = gradePercent > 0
}

/**
 * Estado solar calculado localmente sin conexión para la posición actual.
 */
data class DaylightInfo(
    val sunsetEpochMs: Long,
    val sunsetLocalHm: String,
    val minutesToSunset: Int,
    val isWarningActive: Boolean,
    val rawNightFactor: Float
)

/**
 * Instantánea inmutable consumida tanto por la UI móvil como por el hilo de render TFT (Android e iOS).
 */
data class RideInfo(
    val settings: RideSettings = RideSettings(),
    val progress: RouteProgressInfo? = null,
    val slope: SlopeWarning? = null,
    val daylight: DaylightInfo? = null
) {
    /**
     * Factor de oscurecimiento gradual nocturno [0f..0.46f].
     * Vale siempre 0f si el usuario tiene desactivado el interruptor de modo noche gradual.
     */
    val effectiveNightFactor: Float
        get() = if (settings.gradualNightModeEnabled) {
            (daylight?.rawNightFactor ?: 0f).coerceIn(0f, 0.46f)
        } else {
            0f
        }
}

/**
 * Punto de encuentro sin bloqueos entre `EnduController` (productor) y los renderizadores móvil/TFT (lectores).
 */
object RideInfoHub {
    private val _state = MutableStateFlow(RideInfo())
    val state: StateFlow<RideInfo> = _state.asStateFlow()

    val current: RideInfo
        get() = _state.value

    fun update(transform: (RideInfo) -> RideInfo) {
        _state.update(transform)
    }
}
