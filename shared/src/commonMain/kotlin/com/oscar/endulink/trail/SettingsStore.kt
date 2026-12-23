package com.oscar.endulink.trail

import com.oscar.endulink.bike.BikeMapConfig
import com.oscar.endulink.bike.BikeQr
import com.oscar.endulink.group.GroupConfig
import com.oscar.endulink.ride.RideSettings
import com.oscar.endulink.tiles.MapLayer
import com.oscar.endulink.tiles.PlatformPaths
import com.oscar.endulink.tiles.TileDiskStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class KeepScreenOnMode {
    OFF,
    WHILE_ACTIVE,
    ALWAYS
}

@Serializable
enum class HudButtonSlot(val label: String, val shortLabel: String) {
    BOTTOM("Barra inferior", "Abajo"),
    RIGHT("Lateral derecho", "Derecha"),
    LEFT("Lateral izquierdo", "Izquierda"),
    HIDDEN("Oculto", "Oculto")
}

@Serializable
enum class HudLayoutPreset(val title: String, val subtitle: String) {
    BALANCED("Equilibrado", "Abajo: REC, Tracks, Grupo, Moto · Derecha: Mapa y Puntos"),
    MINIMAL_BAR("Barra minimalista", "Abajo: Tracks, Grupo, Moto · Derecha: REC, Puntos y Mapa"),
    CLASSIC_FULL("Barra completa", "Abajo: REC, Tracks, Crear ruta, Puntos, Grupo, Moto"),
    LEFT_HAND("Controles a la izquierda", "Izquierda: Brújula, Zoom, REC, Puntos · Abajo: Tracks, Grupo, Moto")
}

@Serializable
data class HudButtonsLayout(
    val recSlot: HudButtonSlot = HudButtonSlot.BOTTOM,
    val routesSlot: HudButtonSlot = HudButtonSlot.BOTTOM,
    val routeGeneratorSlot: HudButtonSlot = HudButtonSlot.HIDDEN,
    val waypointsSlot: HudButtonSlot = HudButtonSlot.HIDDEN,
    val quickPinSlot: HudButtonSlot = HudButtonSlot.RIGHT,
    val groupSlot: HudButtonSlot = HudButtonSlot.BOTTOM,
    val bikeSlot: HudButtonSlot = HudButtonSlot.BOTTOM,
    val bugReportSlot: HudButtonSlot = HudButtonSlot.RIGHT,
    val compassSlot: HudButtonSlot = HudButtonSlot.RIGHT,
    val zoomSlot: HudButtonSlot = HudButtonSlot.RIGHT,
    val gpsSide: HudButtonSlot = HudButtonSlot.RIGHT
) {
    fun normalized(): HudButtonsLayout = copy(
        routesSlot = if (routesSlot == HudButtonSlot.HIDDEN) HudButtonSlot.BOTTOM else routesSlot,
        compassSlot = if (compassSlot == HudButtonSlot.BOTTOM) HudButtonSlot.RIGHT else compassSlot,
        zoomSlot = if (zoomSlot == HudButtonSlot.BOTTOM) HudButtonSlot.RIGHT else zoomSlot,
        gpsSide = if (gpsSide == HudButtonSlot.LEFT) HudButtonSlot.LEFT else HudButtonSlot.RIGHT
    )

    companion object {
        fun fromPreset(preset: HudLayoutPreset): HudButtonsLayout = when (preset) {
            HudLayoutPreset.BALANCED -> HudButtonsLayout()
            HudLayoutPreset.MINIMAL_BAR -> HudButtonsLayout(
                recSlot = HudButtonSlot.RIGHT,
                routesSlot = HudButtonSlot.BOTTOM,
                routeGeneratorSlot = HudButtonSlot.HIDDEN,
                waypointsSlot = HudButtonSlot.HIDDEN,
                quickPinSlot = HudButtonSlot.RIGHT,
                groupSlot = HudButtonSlot.BOTTOM,
                bikeSlot = HudButtonSlot.BOTTOM,
                bugReportSlot = HudButtonSlot.RIGHT,
                compassSlot = HudButtonSlot.RIGHT,
                zoomSlot = HudButtonSlot.RIGHT,
                gpsSide = HudButtonSlot.RIGHT
            )
            HudLayoutPreset.CLASSIC_FULL -> HudButtonsLayout(
                recSlot = HudButtonSlot.BOTTOM,
                routesSlot = HudButtonSlot.BOTTOM,
                routeGeneratorSlot = HudButtonSlot.BOTTOM,
                waypointsSlot = HudButtonSlot.BOTTOM,
                quickPinSlot = HudButtonSlot.RIGHT,
                groupSlot = HudButtonSlot.BOTTOM,
                bikeSlot = HudButtonSlot.BOTTOM,
                bugReportSlot = HudButtonSlot.RIGHT,
                compassSlot = HudButtonSlot.RIGHT,
                zoomSlot = HudButtonSlot.RIGHT,
                gpsSide = HudButtonSlot.RIGHT
            )
            HudLayoutPreset.LEFT_HAND -> HudButtonsLayout(
                recSlot = HudButtonSlot.LEFT,
                routesSlot = HudButtonSlot.BOTTOM,
                routeGeneratorSlot = HudButtonSlot.HIDDEN,
                waypointsSlot = HudButtonSlot.HIDDEN,
                quickPinSlot = HudButtonSlot.LEFT,
                groupSlot = HudButtonSlot.BOTTOM,
                bikeSlot = HudButtonSlot.BOTTOM,
                bugReportSlot = HudButtonSlot.LEFT,
                compassSlot = HudButtonSlot.LEFT,
                zoomSlot = HudButtonSlot.LEFT,
                gpsSide = HudButtonSlot.LEFT
            )
        }
    }
}

const val DEFAULT_APP_ACCENT_ARGB: Long = 0xFF0A84FFL
const val DEFAULT_RIDER_MARKER_ARGB: Long = 0xFFFFD700L

@Serializable
enum class RiderMarkerIcon(val label: String) {
    ARROW("Flecha"),
    CHEVRON("Punta"),
    MOTO("Moto"),
    DOT("Punto"),
    CROSSHAIR("Mira")
}

data class RiderMarkerColorPreset(
    val id: String,
    val label: String,
    val argb: Long
)

val RIDER_MARKER_COLOR_PRESETS: List<RiderMarkerColorPreset> = listOf(
    RiderMarkerColorPreset("yellow", "Amarillo", 0xFFFFD700L),
    RiderMarkerColorPreset("blue", "Azul", 0xFF0A84FFL),
    RiderMarkerColorPreset("cyan", "Cian", 0xFF00C2FFL),
    RiderMarkerColorPreset("orange", "Naranja", 0xFFFF6B00L),
    RiderMarkerColorPreset("green", "Verde", 0xFF00E676L),
    RiderMarkerColorPreset("red", "Rojo", 0xFFFF3B30L),
    RiderMarkerColorPreset("white", "Blanco", 0xFFFFFFFFL),
    RiderMarkerColorPreset("purple", "Morado", 0xFFA855F7L)
)

fun normalizeRiderMarkerArgb(argb: Long): Long {
    if (argb == 0L) return DEFAULT_RIDER_MARKER_ARGB
    return (argb and 0x00FFFFFFL) or 0xFF000000L
}

data class AppAccentPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val argb: Long
)

val APP_ACCENT_PRESETS: List<AppAccentPreset> = listOf(
    AppAccentPreset("blue", "Azul EnduLink", "Predeterminado", 0xFF0A84FFL),
    AppAccentPreset("cyan", "Cian Rally", "", 0xFF00C2FFL),
    AppAccentPreset("orange", "Naranja Trail", "", 0xFFFF6B00L),
    AppAccentPreset("green", "Verde Volt", "", 0xFF00E676L),
    AppAccentPreset("red", "Rojo Racing", "", 0xFFFF3B30L),
    AppAccentPreset("purple", "Morado", "", 0xFFA855F7L)
)

fun normalizeAccentArgb(argb: Long): Long {
    if (argb == 0L) return DEFAULT_APP_ACCENT_ARGB
    val opaque = (argb and 0x00FFFFFFL) or 0xFF000000L
    val (h, s, v) = argbToHsv(opaque)
    // Garantiza visibilidad mínima sobre fondo oscuro (#0E1117) si llega un color demasiado oscuro
    return if (v < 0.35f) hsvToOpaqueArgb(h, s, 0.35f) else opaque
}

fun formatHexRgb(argb: Long): String {
    val rgb = (argb and 0x00FFFFFFL).toInt()
    return "#" + rgb.toString(16).uppercase().padStart(6, '0')
}

fun parseHexRgb(raw: String): Long? {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    val rgb = cleaned.toLongOrNull(16) ?: return null
    return normalizeAccentArgb(0xFF000000L or rgb)
}

fun relativeLuminance(argb: Long): Float {
    fun linearize(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else kotlin.math.exp(2.4 * kotlin.math.ln((c + 0.055) / 1.055))
    }
    val r = ((argb shr 16) and 0xFF).toInt()
    val g = ((argb shr 8) and 0xFF).toInt()
    val b = (argb and 0xFF).toInt()
    return (0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b)).toFloat()
}

fun isLightAccentColor(argb: Long): Boolean = relativeLuminance(argb) > 0.42f

fun hsvToOpaqueArgb(hueDeg: Float, saturation: Float, value: Float): Long {
    val h = ((hueDeg % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
}

fun argbToHsv(argb: Long): Triple<Float, Float, Float> {
    val r = ((argb shr 16) and 0xFF).toFloat() / 255f
    val g = ((argb shr 8) and 0xFF).toFloat() / 255f
    val b = (argb and 0xFF).toFloat() / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta <= 1e-5f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val sat = if (max <= 1e-5f) 0f else delta / max
    return Triple(hue, sat, max)
}

@Serializable
data class AppDisplaySettings(
    val hudFontScale: Float = 1.0f,
    val tftHudFontScale: Float = 1.0f,
    val showWaypointLabelsOnMap: Boolean = true,
    val alwaysShowTelemetryBar: Boolean = false,
    val trackStrokeScale: Float = 1.0f,
    val showTrackDirectionArrows: Boolean = true,
    val gpxOffTrackThresholdMeters: Int = 35,
    val keepScreenOnMode: KeepScreenOnMode = KeepScreenOnMode.OFF,
    val hudLayout: HudButtonsLayout = HudButtonsLayout(),
    val bugRelayWebhookUrl: String = "",
    val accentColorArgb: Long = DEFAULT_APP_ACCENT_ARGB,
    val riderMarkerIcon: RiderMarkerIcon = RiderMarkerIcon.ARROW,
    val riderMarkerColorArgb: Long = DEFAULT_RIDER_MARKER_ARGB
) {
    fun normalized(): AppDisplaySettings = copy(
        hudFontScale = hudFontScale.coerceIn(0.9f, 1.8f),
        tftHudFontScale = tftHudFontScale.coerceIn(0.85f, 1.4f),
        trackStrokeScale = trackStrokeScale.coerceIn(0.75f, 1.5f),
        gpxOffTrackThresholdMeters = gpxOffTrackThresholdMeters.coerceIn(20, 200),
        hudLayout = hudLayout.normalized(),
        accentColorArgb = normalizeAccentArgb(accentColorArgb),
        riderMarkerColorArgb = normalizeRiderMarkerArgb(riderMarkerColorArgb)
    )
}

@Serializable
data class PersistedSettings(
    val selectedLayerRaw: String = MapLayer.CARRETERAS.raw,
    val bikeMapConfig: BikeMapConfig = BikeMapConfig(),
    val bikeQr: BikeQr? = null,
    val allowLocalLanTesting: Boolean = true,
    val lanTestingDefaultApplied: Boolean = false,
    val groupConfig: GroupConfig = GroupConfig(),
    val appDisplaySettings: AppDisplaySettings = AppDisplaySettings(),
    val rideSettings: RideSettings = RideSettings(),
    val lastKnownCoordinate: GeoCoord? = null,
    val lastSeenWhatsNewVersion: String = ""
)

object SettingsStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun getFilePath(): String {
        return PlatformPaths.getAppDataDir() + "/user_settings.json"
    }

    /** Decodifica ajustes aplicando el valor por defecto LAN=true a instalaciones previas sin migrar. */
    internal fun decodeSettings(rawJson: String): PersistedSettings {
        val parsed = json.decodeFromString<PersistedSettings>(rawJson)
        val normalizedDisplay = parsed.appDisplaySettings.normalized()
        val normalizedRide = parsed.rideSettings.normalized()
        val withNormalized = parsed.copy(
            bikeMapConfig = parsed.bikeMapConfig.copy(
                tftHudFontScale = parsed.bikeMapConfig.tftHudFontScale.coerceIn(0.85f, 1.4f),
                tftHudLayout = parsed.bikeMapConfig.tftHudLayout.normalized()
            ),
            appDisplaySettings = normalizedDisplay,
            rideSettings = normalizedRide
        )
        return if (withNormalized.lanTestingDefaultApplied) {
            withNormalized
        } else {
            withNormalized.copy(allowLocalLanTesting = true)
        }
    }

    fun loadSettings(): PersistedSettings {
        return try {
            val bytes = TileDiskStorage.readBytes(getFilePath())
                ?: return PersistedSettings(allowLocalLanTesting = true, lanTestingDefaultApplied = true)
            decodeSettings(bytes.decodeToString())
        } catch (_: Exception) {
            PersistedSettings(allowLocalLanTesting = true, lanTestingDefaultApplied = true)
        }
    }

    fun saveSettings(
        layer: MapLayer,
        bikeConfig: BikeMapConfig,
        bikeQr: BikeQr? = null,
        allowLocalLanTesting: Boolean = true,
        groupConfig: GroupConfig = GroupConfig(),
        appDisplaySettings: AppDisplaySettings = AppDisplaySettings(),
        rideSettings: RideSettings = RideSettings(),
        lastKnownCoordinate: GeoCoord? = null,
        lastSeenWhatsNewVersion: String = ""
    ) {
        try {
            val payload = PersistedSettings(
                selectedLayerRaw = layer.raw,
                bikeMapConfig = bikeConfig,
                bikeQr = bikeQr,
                allowLocalLanTesting = allowLocalLanTesting,
                lanTestingDefaultApplied = true,
                groupConfig = groupConfig,
                appDisplaySettings = appDisplaySettings.normalized(),
                rideSettings = rideSettings.normalized(),
                lastKnownCoordinate = lastKnownCoordinate,
                lastSeenWhatsNewVersion = lastSeenWhatsNewVersion
            )
            TileDiskStorage.writeBytes(getFilePath(), json.encodeToString(payload).encodeToByteArray())
        } catch (_: Exception) {}
    }
}

