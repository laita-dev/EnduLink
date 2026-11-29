package com.oscar.endulink.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.oscar.endulink.trail.DEFAULT_APP_ACCENT_ARGB
import com.oscar.endulink.trail.isLightAccentColor
import com.oscar.endulink.trail.normalizeAccentArgb
import kotlin.concurrent.Volatile

object EnduPalette {
    val Background = Color(0xFF0E, 0x11, 0x17)
    val Surface = Color(0xFF18, 0x1C, 0x24)
    val SurfaceElevated = Color(0xFF22, 0x27, 0x33)
    val SurfaceHigh = Color(0xFF22, 0x27, 0x33)
    val Outline = Color(0xFF2D, 0x33, 0x43)

    private val DarkInkOnAccent = Color(0xFF0A0E14)

    @Volatile
    var accentArgb: Long = DEFAULT_APP_ACCENT_ARGB
        private set

    private var accentState by mutableStateOf(Color(DEFAULT_APP_ACCENT_ARGB))
    private var onAccentState by mutableStateOf(Color.White)

    val Accent: Color
        get() = accentState

    val OnAccent: Color
        get() = onAccentState

    val AccentBlue = Color(0x00, 0xC2, 0xFF) // Cian secundario / datos técnicos
    val AlertOrange = Color(0xFF, 0x7A, 0x00) // Naranja semántico reservado para avería mecánica
    val Success = Color(0x00, 0xD0, 0x84)
    val Danger = Color(0xFF, 0x3B, 0x30)
    val Warning = Color(0xFF, 0xCC, 0x00)

    val TextPrimary = Color(0xFF, 0xFF, 0xFF)
    val TextSecondary = Color(0x8E, 0x95, 0xA5)
    val TextMuted = Color(0x5A, 0x62, 0x73)

    fun applyAccentArgb(argb: Long) {
        val normalized = normalizeAccentArgb(argb)
        accentArgb = normalized
        val next = Color(normalized)
        if (accentState != next) {
            accentState = next
        }
        val nextOn = if (isLightAccentColor(normalized)) DarkInkOnAccent else Color.White
        if (onAccentState != nextOn) {
            onAccentState = nextOn
        }
    }
}

@Composable
fun EnduLinkTheme(
    accentColorArgb: Long = EnduPalette.accentArgb,
    content: @Composable () -> Unit
) {
    EnduPalette.applyAccentArgb(accentColorArgb)
    val colorScheme = darkColorScheme(
        primary = EnduPalette.Accent,
        onPrimary = EnduPalette.OnAccent,
        secondary = EnduPalette.AccentBlue,
        background = EnduPalette.Background,
        surface = EnduPalette.Surface,
        onBackground = EnduPalette.TextPrimary,
        onSurface = EnduPalette.TextPrimary,
        outline = EnduPalette.Outline
    )
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

