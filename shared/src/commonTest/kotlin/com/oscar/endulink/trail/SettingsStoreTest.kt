package com.oscar.endulink.trail

import com.oscar.endulink.bike.AndroidVideoEncoderMode
import com.oscar.endulink.bike.BikeMapConfig
import com.oscar.endulink.bike.TftHudLayoutConfig
import com.oscar.endulink.bike.TftHudPreset
import com.oscar.endulink.bike.TftHudSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsStoreTest {

    @Test
    fun testLegacySettingsWithoutAppDisplaySettingsUsesDefaults() {
        val legacyJson = """
            {
              "selectedLayerRaw": "ign_topo",
              "bikeMapConfig": { "zoom": 16, "orientation": "heading" },
              "allowLocalLanTesting": true,
              "lanTestingDefaultApplied": true
            }
        """.trimIndent()

        val decoded = SettingsStore.decodeSettings(legacyJson)
        val display = decoded.appDisplaySettings

        assertEquals(1.0f, display.hudFontScale)
        assertEquals(1.0f, display.tftHudFontScale)
        assertTrue(display.showWaypointLabelsOnMap)
        assertFalse(display.alwaysShowTelemetryBar)
        assertEquals(1.0f, display.trackStrokeScale)
        assertTrue(display.showTrackDirectionArrows)
        assertEquals(35, display.gpxOffTrackThresholdMeters)
        assertEquals(KeepScreenOnMode.OFF, display.keepScreenOnMode)
        assertEquals(DEFAULT_APP_ACCENT_ARGB, display.accentColorArgb)
        assertEquals(RiderMarkerIcon.ARROW, display.riderMarkerIcon)
        assertEquals(DEFAULT_RIDER_MARKER_ARGB, display.riderMarkerColorArgb)

        val customMarker = SettingsStore.decodeSettings(
            """{"lanTestingDefaultApplied":true,"appDisplaySettings":{"riderMarkerIcon":"MOTO","riderMarkerColorArgb":4294929152}}"""
        ).appDisplaySettings
        assertEquals(RiderMarkerIcon.MOTO, customMarker.riderMarkerIcon)
        assertEquals(0xFFFF6B00L, customMarker.riderMarkerColorArgb)

        assertEquals(1.0f, decoded.bikeMapConfig.tftHudFontScale)
        assertTrue(decoded.bikeMapConfig.showWaypointLabelsOnTft)
        assertEquals(35, decoded.bikeMapConfig.gpxOffTrackThresholdMeters)
        assertEquals(1.0f, decoded.bikeMapConfig.trackStrokeScale)
        assertTrue(decoded.bikeMapConfig.showTrackDirectionArrows)
        assertTrue(decoded.bikeMapConfig.showWaypointsOnTft)
        assertEquals("", decoded.lastSeenWhatsNewVersion)

        val seenWhatsNew = SettingsStore.decodeSettings(
            """{"lanTestingDefaultApplied":true,"lastSeenWhatsNewVersion":"0.6.0"}"""
        )
        assertEquals("0.6.0", seenWhatsNew.lastSeenWhatsNewVersion)
    }

    @Test
    fun testAppDisplaySettingsNormalizationClampsExtremeValues() {
        val outOfBoundsJson = """
            {
              "lanTestingDefaultApplied": true,
              "appDisplaySettings": {
                "hudFontScale": 4.2,
                "tftHudFontScale": 0.3,
                "showWaypointLabelsOnMap": false,
                "alwaysShowTelemetryBar": true,
                "trackStrokeScale": 3.5,
                "showTrackDirectionArrows": false,
                "gpxOffTrackThresholdMeters": 500,
                "keepScreenOnMode": "WHILE_ACTIVE"
              }
            }
        """.trimIndent()

        val decoded = SettingsStore.decodeSettings(outOfBoundsJson)
        val display = decoded.appDisplaySettings

        assertEquals(1.8f, display.hudFontScale)
        assertEquals(0.85f, display.tftHudFontScale)
        assertFalse(display.showWaypointLabelsOnMap)
        assertTrue(display.alwaysShowTelemetryBar)
        assertEquals(1.5f, display.trackStrokeScale)
        assertFalse(display.showTrackDirectionArrows)
        assertEquals(200, display.gpxOffTrackThresholdMeters)
        assertEquals(KeepScreenOnMode.WHILE_ACTIVE, display.keepScreenOnMode)

        val lowClamped = AppDisplaySettings(
            hudFontScale = 0.2f,
            tftHudFontScale = 2.5f,
            trackStrokeScale = 0.1f,
            gpxOffTrackThresholdMeters = 5,
            keepScreenOnMode = KeepScreenOnMode.ALWAYS
        ).normalized()

        assertEquals(0.9f, lowClamped.hudFontScale)
        assertEquals(1.4f, lowClamped.tftHudFontScale)
        assertEquals(0.75f, lowClamped.trackStrokeScale)
        assertEquals(20, lowClamped.gpxOffTrackThresholdMeters)
        assertEquals(KeepScreenOnMode.ALWAYS, lowClamped.keepScreenOnMode)
    }

    @Test
    fun testBikeMapConfigDisplayDefaultsRemainValid() {
        val cfg = BikeMapConfig(
            tftHudFontScale = 1.4f,
            showWaypointLabelsOnTft = false,
            gpxOffTrackThresholdMeters = 80,
            trackStrokeScale = 1.4f,
            showTrackDirectionArrows = false
        )
        assertEquals(1.4f, cfg.tftHudFontScale)
        assertFalse(cfg.showWaypointLabelsOnTft)
        assertEquals(80, cfg.gpxOffTrackThresholdMeters)
        assertEquals(1.4f, cfg.trackStrokeScale)
        assertFalse(cfg.showTrackDirectionArrows)
        assertEquals(AndroidVideoEncoderMode.AUTO, cfg.androidVideoEncoderMode)
        assertFalse(cfg.preferSurfaceInAuto)
        assertTrue(cfg.adaptiveIdleFps)
        assertFalse(cfg.experimentalMainProfile)
        assertTrue(cfg.tftHudLayout.matchesPreset(TftHudPreset.STANDARD))
    }

    @Test
    fun testBikeMapConfigV061DefaultsAndRoundTripPersistence() {
        // JSON heredado de v0.6.0 sin campos nuevos de v0.6.1
        val v060Json = """
            {
              "lanTestingDefaultApplied": true,
              "bikeMapConfig": {
                "zoom": 15,
                "orientation": "heading",
                "bitrateKbps": 3000
              }
            }
        """.trimIndent()
        val decoded = SettingsStore.decodeSettings(v060Json)
        assertEquals(AndroidVideoEncoderMode.AUTO, decoded.bikeMapConfig.androidVideoEncoderMode)
        assertFalse(decoded.bikeMapConfig.preferSurfaceInAuto)
        assertTrue(decoded.bikeMapConfig.adaptiveIdleFps)
        assertFalse(decoded.bikeMapConfig.experimentalMainProfile)
        assertTrue(decoded.bikeMapConfig.tftHudLayout.matchesPreset(TftHudPreset.STANDARD))

        // JSON nuevo con opciones activas y esquinas personalizadas
        val v061Json = """
            {
              "lanTestingDefaultApplied": true,
              "bikeMapConfig": {
                "androidVideoEncoderMode": "HARDWARE_SURFACE",
                "preferSurfaceInAuto": true,
                "adaptiveIdleFps": false,
                "experimentalMainProfile": true,
                "tftHudLayout": {
                  "showAltitude": false,
                  "speedSlot": "TOP_LEFT",
                  "altitudeSlot": "TOP_RIGHT",
                  "navSummarySlot": "BOTTOM_LEFT",
                  "statusSlot": "BOTTOM_RIGHT",
                  "turnCardPosition": "TOP"
                }
              }
            }
        """.trimIndent()
        val decodedNew = SettingsStore.decodeSettings(v061Json)
        assertEquals(AndroidVideoEncoderMode.HARDWARE_SURFACE, decodedNew.bikeMapConfig.androidVideoEncoderMode)
        assertTrue(decodedNew.bikeMapConfig.preferSurfaceInAuto)
        assertFalse(decodedNew.bikeMapConfig.adaptiveIdleFps)
        assertTrue(decodedNew.bikeMapConfig.experimentalMainProfile)
        assertFalse(decodedNew.bikeMapConfig.tftHudLayout.showAltitude)
        assertEquals(TftHudSlot.TOP_LEFT, decodedNew.bikeMapConfig.tftHudLayout.speedSlot)
    }

    @Test
    fun testHudButtonsLayoutPresetsAndNormalization() {
        val balanced = HudButtonsLayout.fromPreset(HudLayoutPreset.BALANCED)
        assertEquals(HudButtonSlot.BOTTOM, balanced.recSlot)
        assertEquals(HudButtonSlot.BOTTOM, balanced.routesSlot)
        assertEquals(HudButtonSlot.RIGHT, balanced.quickPinSlot)

        val minimal = HudButtonsLayout.fromPreset(HudLayoutPreset.MINIMAL_BAR)
        assertEquals(HudButtonSlot.RIGHT, minimal.recSlot)
        assertEquals(HudButtonSlot.BOTTOM, minimal.routesSlot)

        val leftHand = HudButtonsLayout.fromPreset(HudLayoutPreset.LEFT_HAND)
        assertEquals(HudButtonSlot.LEFT, leftHand.recSlot)
        assertEquals(HudButtonSlot.LEFT, leftHand.compassSlot)
        assertEquals(HudButtonSlot.LEFT, leftHand.gpsSide)

        // Normalización impide ocultar Rutas o colocar Brújula/Zoom/GPS en barra inferior
        val invalid = HudButtonsLayout(
            routesSlot = HudButtonSlot.HIDDEN,
            compassSlot = HudButtonSlot.BOTTOM,
            zoomSlot = HudButtonSlot.BOTTOM,
            gpsSide = HudButtonSlot.HIDDEN
        ).normalized()

        assertEquals(HudButtonSlot.BOTTOM, invalid.routesSlot)
        assertEquals(HudButtonSlot.RIGHT, invalid.compassSlot)
        assertEquals(HudButtonSlot.RIGHT, invalid.zoomSlot)
        assertEquals(HudButtonSlot.RIGHT, invalid.gpsSide)
    }

    @Test
    fun testAccentColorPersistenceNormalizationAndColorHelpers() {
        // 1. JSON con color personalizado se conserva exactamente
        val customJson = """
            {
              "lanTestingDefaultApplied": true,
              "appDisplaySettings": {
                "accentColorArgb": ${0xFFFF6B00L}
              }
            }
        """.trimIndent()
        val decodedCustom = SettingsStore.decodeSettings(customJson)
        assertEquals(0xFFFF6B00L, decodedCustom.appDisplaySettings.accentColorArgb)

        // 2. Valor 0 vuelve al azul EnduLink por defecto
        assertEquals(DEFAULT_APP_ACCENT_ARGB, normalizeAccentArgb(0L))

        // 3. Color semitransparente se normaliza a opaco
        assertEquals(0xFF00C2FFL, normalizeAccentArgb(0x4000C2FFL))

        // 4. Color demasiado oscuro eleva brillo mínimo para legibilidad en fondo oscuro
        val liftedDark = normalizeAccentArgb(0xFF050505L)
        val (_, _, liftedV) = argbToHsv(liftedDark)
        assertTrue(liftedV >= 0.34f, "Se esperaba brillo mínimo >= 0.34, obtenido $liftedV")

        // 5. Parseo y formato HEX
        assertEquals(0xFF0A84FFL, parseHexRgb("#0A84FF"))
        assertEquals(0xFF00C2FFL, parseHexRgb("00c2ff"))
        assertEquals(null, parseHexRgb("#123"))
        assertEquals(null, parseHexRgb("#ZZZZZZ"))
        assertEquals(null, parseHexRgb(""))
        assertEquals("#0A84FF", formatHexRgb(DEFAULT_APP_ACCENT_ARGB))
        assertEquals("#00E676", formatHexRgb(0xFF00E676L))

        // 6. Ida y vuelta HSV <-> ARGB y contraste automático en todos los presets
        assertEquals(6, APP_ACCENT_PRESETS.size)
        assertEquals(DEFAULT_APP_ACCENT_ARGB, APP_ACCENT_PRESETS.first().argb)
        APP_ACCENT_PRESETS.forEach { preset ->
            val (h, s, v) = argbToHsv(preset.argb)
            val roundTrip = hsvToOpaqueArgb(h, s, v)
            assertEquals(preset.argb, roundTrip, "Round-trip HSV falló para ${preset.label}")
        }
        assertFalse(isLightAccentColor(0xFF0A84FFL)) // Azul EnduLink -> texto blanco
        assertTrue(isLightAccentColor(0xFF00C2FFL))  // Cian Rally -> texto oscuro
        assertFalse(isLightAccentColor(0xFFFF6B00L)) // Naranja Trail -> texto blanco
        assertTrue(isLightAccentColor(0xFF00E676L))  // Verde Volt -> texto oscuro
        assertFalse(isLightAccentColor(0xFFFF3B30L)) // Rojo Racing -> texto blanco
        assertFalse(isLightAccentColor(0xFFA855F7L)) // Morado -> texto blanco
    }
}
