package com.oscar.endulink.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oscar.endulink.bike.AndroidVideoEncoderMode
import com.oscar.endulink.bike.BikeMapConfig
import com.oscar.endulink.bike.TftHudBlock
import com.oscar.endulink.bike.TftHudLayoutConfig
import com.oscar.endulink.bike.TftHudPreset
import com.oscar.endulink.bike.TftHudSlot
import com.oscar.endulink.bike.TftTurnCardPosition
import com.oscar.endulink.platform.ENDULINK_PRIVACY_POLICY_URL
import com.oscar.endulink.platform.PlatformAppUpdater
import com.oscar.endulink.platform.getPlatformName
import com.oscar.endulink.ride.RideSettings
import com.oscar.endulink.ride.RouteProgressFormat
import com.oscar.endulink.trail.APP_ACCENT_PRESETS
import com.oscar.endulink.trail.AppDisplaySettings
import com.oscar.endulink.trail.DEFAULT_APP_ACCENT_ARGB
import com.oscar.endulink.trail.HudButtonSlot
import com.oscar.endulink.trail.HudButtonsLayout
import com.oscar.endulink.trail.HudLayoutPreset
import com.oscar.endulink.trail.KeepScreenOnMode
import com.oscar.endulink.trail.RiderMarkerIcon
import com.oscar.endulink.trail.argbToHsv
import com.oscar.endulink.trail.formatHexRgb
import com.oscar.endulink.trail.hsvToOpaqueArgb
import com.oscar.endulink.trail.isLightAccentColor
import com.oscar.endulink.trail.parseHexRgb
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SettingsTab(val label: String) {
    DISPLAY("Pantalla"),
    ROUTE("Ruta"),
    TFT("TFT"),
    HUD("Botones"),
    SYSTEM("Sistema")
}

@Composable
fun AppSettingsScreen(
    settings: AppDisplaySettings,
    rideSettings: RideSettings = RideSettings(),
    bikeMapConfig: BikeMapConfig = BikeMapConfig(),
    liveTftPreviewBitmap: ImageBitmap? = null,
    initialTab: SettingsTab = SettingsTab.DISPLAY,
    showGpxOffTrackWarning: Boolean,
    downloadedPackagesCount: Int,
    pendingBugReportsCount: Int = 0,
    hasPendingCrashLog: Boolean = false,
    hasUpdateAvailable: Boolean = false,
    onUpdateSettings: ((AppDisplaySettings) -> AppDisplaySettings) -> Unit,
    onUpdateRideSettings: ((RideSettings) -> RideSettings) -> Unit = {},
    onUpdateBikeTftHudLayout: ((TftHudLayoutConfig) -> TftHudLayoutConfig) -> Unit = {},
    onSetAndroidVideoEncoderMode: (AndroidVideoEncoderMode) -> Unit = {},
    onSetPreferSurfaceInAuto: (Boolean) -> Unit = {},
    onSetAdaptiveIdleFps: (Boolean) -> Unit = {},
    onSetExperimentalMainProfile: (Boolean) -> Unit = {},
    onRefreshTftPreview: () -> Unit = {},
    onSetGpxOffTrackWarning: (Boolean) -> Unit,
    onResetSettings: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onOpenBugReport: () -> Unit = {},
    onUpdateAvailabilityChanged: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    val scrollState = rememberScrollState()
    val isAndroid = remember { getPlatformName().startsWith("Android", ignoreCase = true) }

    LaunchedEffect(selectedTab) {
        scrollState.scrollTo(0)
        if (selectedTab == SettingsTab.TFT) {
            onRefreshTftPreview()
        }
    }

    Surface(
        color = EnduPalette.Background,
        modifier = modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ==========================================
            // BARRA SUPERIOR A PANTALLA COMPLETA
            // ==========================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Volver",
                    color = EnduPalette.Accent,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClose() }
                        .padding(vertical = 4.dp)
                )

                Text(
                    text = "Ajustes",
                    color = EnduPalette.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "Restablecer",
                    color = EnduPalette.TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onResetSettings() }
                        .padding(vertical = 4.dp)
                )
            }

            // ==========================================
            // PESTAÑAS DE NAVEGACIÓN DE AJUSTES
            // ==========================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(EnduPalette.Surface)
                        .border(1.dp, EnduPalette.Outline.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SettingsTab.entries.forEach { tab ->
                        val isSelected = selectedTab == tab
                        val showSystemDot = tab == SettingsTab.SYSTEM && (hasUpdateAvailable || hasPendingCrashLog)
                        val dotColor = if (hasPendingCrashLog) EnduPalette.Danger else EnduPalette.Success

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) EnduPalette.Accent else Color.Transparent)
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = tab.label,
                                    color = if (isSelected) EnduPalette.OnAccent else EnduPalette.TextSecondary,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (showSystemDot) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.5f))

            // ==========================================
            // CONTENIDO DESPLAZABLE POR PESTAÑA
            // ==========================================
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (selectedTab) {
                        SettingsTab.DISPLAY -> {
                            LiveTypographyPreviewCard(
                                settings = settings,
                                rideSettings = rideSettings
                            )

                            AppColorAppearanceCard(
                                accentColorArgb = settings.accentColorArgb,
                                onSelectAccentArgb = { newArgb ->
                                    onUpdateSettings { it.copy(accentColorArgb = newArgb) }
                                }
                            )

                            RiderMarkerSettingsCard(
                                selectedIcon = settings.riderMarkerIcon,
                                selectedColorArgb = settings.riderMarkerColorArgb,
                                onSelectIcon = { newIcon ->
                                    onUpdateSettings { it.copy(riderMarkerIcon = newIcon) }
                                },
                                onSelectColorArgb = { newArgb ->
                                    onUpdateSettings { it.copy(riderMarkerColorArgb = newArgb) }
                                }
                            )

                            DisplayAndLegibilitySection(
                                settings = settings,
                                onUpdateSettings = onUpdateSettings
                            )
                        }

                        SettingsTab.ROUTE -> {
                            RouteProgressAndSlopesSection(
                                rideSettings = rideSettings,
                                onUpdateRideSettings = onUpdateRideSettings
                            )

                            DaylightAndNightSection(
                                rideSettings = rideSettings,
                                onUpdateRideSettings = onUpdateRideSettings
                            )

                            GpxMapAndTrackSection(
                                settings = settings,
                                showGpxOffTrackWarning = showGpxOffTrackWarning,
                                onUpdateSettings = onUpdateSettings,
                                onSetGpxOffTrackWarning = onSetGpxOffTrackWarning
                            )
                        }

                        SettingsTab.TFT -> {
                            TftDisplayAndVideoSettingsSection(
                                settings = settings,
                                bikeMapConfig = bikeMapConfig,
                                livePreviewBitmap = liveTftPreviewBitmap,
                                isAndroid = isAndroid,
                                onUpdateSettings = onUpdateSettings,
                                onUpdateBikeTftHudLayout = onUpdateBikeTftHudLayout,
                                onSetAndroidVideoEncoderMode = onSetAndroidVideoEncoderMode,
                                onSetPreferSurfaceInAuto = onSetPreferSurfaceInAuto,
                                onSetAdaptiveIdleFps = onSetAdaptiveIdleFps,
                                onSetExperimentalMainProfile = onSetExperimentalMainProfile
                            )
                        }

                        SettingsTab.HUD -> {
                            HudLayoutSettingsCard(
                                layout = settings.hudLayout.normalized(),
                                onUpdateLayout = { updatedLayout ->
                                    onUpdateSettings { it.copy(hudLayout = updatedLayout.normalized()) }
                                }
                            )
                        }

                        SettingsTab.SYSTEM -> {
                            SettingsSectionCard(title = "MAPAS OFFLINE") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EnduPalette.SurfaceHigh)
                                        .clickable { onOpenOfflineMaps() }
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        DownloadTrayIcon(color = EnduPalette.Accent, size = 18.dp)
                                        Column {
                                            Text(
                                                text = "Gestionar mapas descargados",
                                                color = EnduPalette.TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (downloadedPackagesCount == 0) {
                                                    "Ningún paquete offline descargado aún"
                                                } else {
                                                    "$downloadedPackagesCount paquete${if (downloadedPackagesCount > 1) "s" else ""} disponible${if (downloadedPackagesCount > 1) "s" else ""} sin cobertura"
                                                },
                                                color = EnduPalette.TextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Abrir",
                                        color = EnduPalette.Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            SupportBugReportSectionCard(
                                isAndroid = isAndroid,
                                pendingReportsCount = pendingBugReportsCount,
                                hasPendingCrashLog = hasPendingCrashLog,
                                onOpenBugReport = onOpenBugReport
                            )

                            AppUpdateSectionCard(
                                onUpdateAvailabilityChanged = onUpdateAvailabilityChanged,
                                onInstallStarted = onClose
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (isAndroid) "EnduLink para Android" else "EnduLink para iOS",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "© 2026 Oscar Laita (laita-dev) · Todos los derechos reservados",
                                    color = EnduPalette.TextMuted.copy(alpha = 0.75f),
                                    fontSize = 10.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayAndLegibilitySection(
    settings: AppDisplaySettings,
    onUpdateSettings: ((AppDisplaySettings) -> AppDisplaySettings) -> Unit
) {
    SettingsSectionCard(title = "PANTALLA Y LEGIBILIDAD") {
        val hudPct = (settings.hudFontScale * 100f).roundToInt()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tamaño de fuente en pantalla",
                    color = EnduPalette.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Amplía km, velocidad, altitud, avisos y waypoints en el móvil",
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(EnduPalette.Accent.copy(alpha = 0.2f))
                    .border(1.dp, EnduPalette.Accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "$hudPct%",
                    color = EnduPalette.Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Slider(
            value = settings.hudFontScale,
            onValueChange = { raw ->
                val stepped = (raw * 20f).roundToInt() / 20f
                onUpdateSettings { it.copy(hudFontScale = stepped) }
            },
            valueRange = 0.9f..1.8f,
            steps = 17,
            colors = SliderDefaults.colors(
                thumbColor = EnduPalette.Accent,
                activeTrackColor = EnduPalette.Accent,
                inactiveTrackColor = EnduPalette.SurfaceHigh
            ),
            modifier = Modifier.fillMaxWidth()
        )

        val mobilePresets = listOf(
            "Normal" to 1.0f,
            "Grande" to 1.25f,
            "Muy grd." to 1.5f,
            "XL" to 1.75f
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            mobilePresets.forEach { (label, scale) ->
                val selected = abs(settings.hudFontScale - scale) < 0.03f
                SettingsChoiceChip(
                    label = label,
                    selected = selected,
                    onClick = { onUpdateSettings { it.copy(hudFontScale = scale) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Tamaño de datos TFT",
                color = EnduPalette.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Amplía progreso GPX, avisos de pendiente, velocidad, altitud y hora en el TFT",
                color = EnduPalette.TextMuted,
                fontSize = 11.sp
            )
            val tftPresets = listOf(
                "Peq 0.85x" to 0.85f,
                "Normal" to 1.0f,
                "Grd 1.2x" to 1.2f,
                "XL 1.4x" to 1.4f
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tftPresets.forEach { (label, scale) ->
                    val selected = abs(settings.tftHudFontScale - scale) < 0.05f
                    SettingsChoiceChip(
                        label = label,
                        selected = selected,
                        onClick = { onUpdateSettings { it.copy(tftHudFontScale = scale) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Telemetría siempre visible",
            subtitle = "Muestra velocidad y altitud arriba aunque no tengas una ruta iniciada",
            checked = settings.alwaysShowTelemetryBar,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(alwaysShowTelemetryBar = checked) }
            }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Mantener pantalla encendida",
                color = EnduPalette.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsChoiceChip(
                    label = "No",
                    selected = settings.keepScreenOnMode == KeepScreenOnMode.OFF,
                    onClick = { onUpdateSettings { it.copy(keepScreenOnMode = KeepScreenOnMode.OFF) } },
                    modifier = Modifier.weight(1f)
                )
                SettingsChoiceChip(
                    label = "En ruta / REC",
                    selected = settings.keepScreenOnMode == KeepScreenOnMode.WHILE_ACTIVE,
                    onClick = { onUpdateSettings { it.copy(keepScreenOnMode = KeepScreenOnMode.WHILE_ACTIVE) } },
                    modifier = Modifier.weight(1.3f)
                )
                SettingsChoiceChip(
                    label = "Siempre",
                    selected = settings.keepScreenOnMode == KeepScreenOnMode.ALWAYS,
                    onClick = { onUpdateSettings { it.copy(keepScreenOnMode = KeepScreenOnMode.ALWAYS) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun RouteProgressAndSlopesSection(
    rideSettings: RideSettings,
    onUpdateRideSettings: ((RideSettings) -> RideSettings) -> Unit
) {
    SettingsSectionCard(title = "PROGRESO DE RUTA Y PENDIENTES") {
        SettingsSwitchRow(
            title = "Próximo giro en ruta",
            subtitle = "Muestra dirección y distancia en móvil y TFT",
            checked = rideSettings.showNextTurnCue,
            onCheckedChange = { checked ->
                onUpdateRideSettings { it.copy(showNextTurnCue = checked) }
            }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Formato de progreso GPX",
                color = EnduPalette.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )

            RouteProgressFormat.entries.forEach { fmt ->
                val isSelected = rideSettings.progressFormat == fmt
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) EnduPalette.Accent.copy(alpha = 0.16f) else EnduPalette.SurfaceHigh
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) EnduPalette.Accent else EnduPalette.Outline,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onUpdateRideSettings { it.copy(progressFormat = fmt) } }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = fmt.label,
                            color = if (isSelected) EnduPalette.Accent else EnduPalette.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (isSelected) {
                            Text(
                                text = "Activo",
                                color = EnduPalette.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = fmt.subtitle,
                        color = EnduPalette.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Aviso de pendientes próximas",
            subtitle = "Alerta anticipada en móvil y TFT cuando viene una subida o bajada fuerte en el GPX",
            checked = rideSettings.showSlopeWarnings,
            onCheckedChange = { checked ->
                onUpdateRideSettings { it.copy(showSlopeWarnings = checked) }
            }
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Pendiente mínima para avisar",
                color = if (rideSettings.showSlopeWarnings) EnduPalette.TextPrimary else EnduPalette.TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Porcentaje de desnivel a partir del cual se muestra el aviso (ej. +15% en 180 m)",
                color = EnduPalette.TextMuted,
                fontSize = 11.sp
            )
            val slopePresets = listOf(10, 12, 15, 18)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                slopePresets.forEach { pct ->
                    SettingsChoiceChip(
                        label = "$pct%",
                        selected = rideSettings.slopeWarningThresholdPct == pct,
                        onClick = { onUpdateRideSettings { it.copy(slopeWarningThresholdPct = pct) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DaylightAndNightSection(
    rideSettings: RideSettings,
    onUpdateRideSettings: ((RideSettings) -> RideSettings) -> Unit
) {
    SettingsSectionCard(title = "LUZ SOLAR Y MODO NOCHE") {
        SettingsSwitchRow(
            title = "Modo noche gradual",
            subtitle = "Atenúa el brillo del mapa al anochecer en móvil y TFT",
            checked = rideSettings.gradualNightModeEnabled,
            onCheckedChange = { checked ->
                onUpdateRideSettings { it.copy(gradualNightModeEnabled = checked) }
            }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Aviso antes del ocaso",
            subtitle = "Calcula la puesta de sol sin necesidad de internet y avisa en móvil y TFT",
            checked = rideSettings.showSunsetWarning,
            onCheckedChange = { checked ->
                onUpdateRideSettings { it.copy(showSunsetWarning = checked) }
            }
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Avisar antes de anochecer",
                color = if (rideSettings.showSunsetWarning) EnduPalette.TextPrimary else EnduPalette.TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            val sunsetOptions = listOf(
                "30 min" to 30,
                "45 min" to 45,
                "1 h" to 60,
                "1 h 30" to 90
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sunsetOptions.forEach { (label, mins) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = rideSettings.sunsetWarningMinutes == mins,
                        onClick = { onUpdateRideSettings { it.copy(sunsetWarningMinutes = mins) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun GpxMapAndTrackSection(
    settings: AppDisplaySettings,
    showGpxOffTrackWarning: Boolean,
    onUpdateSettings: ((AppDisplaySettings) -> AppDisplaySettings) -> Unit,
    onSetGpxOffTrackWarning: (Boolean) -> Unit
) {
    SettingsSectionCard(title = "TRAZA GPX Y WAYPOINTS") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Grosor del track GPX",
                color = EnduPalette.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            val strokePresets = listOf(
                "Fino" to 0.8f,
                "Normal" to 1.0f,
                "Grueso" to 1.4f
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                strokePresets.forEach { (label, scale) ->
                    val selected = abs(settings.trackStrokeScale - scale) < 0.08f
                    SettingsChoiceChip(
                        label = label,
                        selected = selected,
                        onClick = { onUpdateSettings { it.copy(trackStrokeScale = scale) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Flechas de sentido",
            subtitle = "Dibuja chevrones blancos indicando la dirección de avance",
            checked = settings.showTrackDirectionArrows,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(showTrackDirectionArrows = checked) }
            }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Mostrar nombres de waypoints",
            subtitle = "",
            checked = settings.showWaypointLabelsOnMap,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(showWaypointLabelsOnMap = checked) }
            }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Aviso fuera de track GPX",
            subtitle = "Muestra alerta y línea directa al track tanto en móvil como en TFT",
            checked = showGpxOffTrackWarning,
            onCheckedChange = onSetGpxOffTrackWarning
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Tolerancia fuera de track",
                color = if (showGpxOffTrackWarning) EnduPalette.TextPrimary else EnduPalette.TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Distancia para activar el aviso",
                color = EnduPalette.TextMuted,
                fontSize = 11.sp
            )
            val thresholds = listOf(35, 50, 80, 100)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                thresholds.forEach { meters ->
                    val selected = settings.gpxOffTrackThresholdMeters == meters
                    SettingsChoiceChip(
                        label = "$meters m",
                        selected = selected,
                        onClick = { onUpdateSettings { it.copy(gpxOffTrackThresholdMeters = meters) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTypographyPreviewCard(
    settings: AppDisplaySettings,
    rideSettings: RideSettings
) {
    val s = settings.hudFontScale
    val labelSp = (9f * s.coerceAtMost(1.45f)).sp
    val valueSp = (16f * s).sp
    val unitSp = (10f * s.coerceAtMost(1.5f)).sp
    val wptSp = (10f * s).sp

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EnduPalette.Accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "VISTA PREVIA",
                    color = EnduPalette.Accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Móvil ${(s * 100f).roundToInt()}% · TFT ${(settings.tftHudFontScale * 100f).roundToInt()}%",
                    color = EnduPalette.TextMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EnduPalette.Background)
                    .border(1.dp, EnduPalette.Outline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PreviewTelemetryCol("VEL", "64", "km/h", EnduPalette.TextPrimary, labelSp, valueSp, unitSp)
                    PreviewTelemetryCol("RESTAN", "18.4", "km", EnduPalette.Success, labelSp, valueSp, unitSp)
                    PreviewTelemetryCol("ALT", "1240", "m", EnduPalette.Accent, labelSp, valueSp, unitSp)
                }

                if (rideSettings.progressFormat == RouteProgressFormat.PROGRESS_BAR) {
                    RouteProgressInlineSection(
                        progress = com.oscar.endulink.ride.RouteProgressInfo(
                            traveledKm = 27.6,
                            remainingKm = 18.4,
                            totalKm = 46.0,
                            percent = 60,
                            fraction = 0.6f
                        ),
                        fontScale = s.coerceAtMost(1.45f)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EnduPalette.Background)
                    .border(1.dp, EnduPalette.Outline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val pinScale = 1f + (s - 1f) * 0.45f
                    Box(
                        modifier = Modifier
                            .size((14f * pinScale).dp)
                            .clip(CircleShape)
                            .background(Color(0xFF00E676))
                            .border(2.dp, Color.Black, CircleShape)
                    )
                    if (settings.showWaypointLabelsOnMap) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xEE0B111A))
                                .border(1.dp, Color(0xFF00E676), RoundedCornerShape(5.dp))
                                .padding(horizontal = (6f * pinScale).dp, vertical = (3f * pinScale).dp)
                        ) {
                            Text(
                                text = "Gasolinera · 4.2 km",
                                color = Color.White,
                                fontSize = wptSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = "Nombres ocultos (solo chincheta)",
                            color = EnduPalette.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height((4.5f * settings.trackStrokeScale).dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(EnduPalette.Accent)
                )
            }
        }
    }
}

@Composable
private fun PreviewTelemetryCol(
    label: String,
    value: String,
    unit: String,
    color: Color,
    labelSp: androidx.compose.ui.unit.TextUnit,
    valueSp: androidx.compose.ui.unit.TextUnit,
    unitSp: androidx.compose.ui.unit.TextUnit
) {
    Column {
        Text(
            text = label,
            color = EnduPalette.TextMuted,
            fontSize = labelSp,
            fontWeight = FontWeight.Bold
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = color,
                fontSize = valueSp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = unit,
                color = EnduPalette.TextMuted,
                fontSize = unitSp,
                modifier = Modifier.padding(bottom = 1.dp)
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                color = EnduPalette.TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = EnduPalette.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = EnduPalette.OnAccent,
                checkedTrackColor = EnduPalette.Accent,
                uncheckedThumbColor = EnduPalette.TextSecondary,
                uncheckedTrackColor = EnduPalette.SurfaceHigh
            )
        )
    }
}

@Composable
private fun SettingsChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) EnduPalette.Accent else EnduPalette.SurfaceHigh)
            .border(
                width = 1.dp,
                color = if (selected) EnduPalette.Accent else EnduPalette.Outline,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) EnduPalette.OnAccent else EnduPalette.TextPrimary,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppColorAppearanceCard(
    accentColorArgb: Long,
    onSelectAccentArgb: (Long) -> Unit
) {
    val activePreset = remember(accentColorArgb) {
        APP_ACCENT_PRESETS.firstOrNull { it.argb == accentColorArgb }
    }
    var customExpanded by remember { mutableStateOf(activePreset == null) }
    val (initialH, initialS, initialV) = remember(accentColorArgb) { argbToHsv(accentColorArgb) }
    var hue by remember { mutableStateOf(initialH) }
    var saturation by remember { mutableStateOf(initialS.coerceIn(0f, 1f)) }
    var brightness by remember { mutableStateOf(initialV.coerceIn(0.35f, 1f)) }
    var hexInput by remember { mutableStateOf(formatHexRgb(accentColorArgb)) }
    var hexError by remember { mutableStateOf(false) }

    LaunchedEffect(accentColorArgb) {
        val (h, s, v) = argbToHsv(accentColorArgb)
        val recomputed = hsvToOpaqueArgb(hue, saturation, brightness)
        if (recomputed != accentColorArgb) {
            hue = h
            saturation = s.coerceIn(0f, 1f)
            brightness = v.coerceIn(0.35f, 1f)
        }
        val formatted = formatHexRgb(accentColorArgb)
        if (parseHexRgb(hexInput) != accentColorArgb) {
            hexInput = formatted
            hexError = false
        }
    }

    val rainbowBrush = remember {
        Brush.horizontalGradient(
            colors = listOf(
                Color(0xFFFF0000),
                Color(0xFFFFFF00),
                Color(0xFF00FF00),
                Color(0xFF00FFFF),
                Color(0xFF0000FF),
                Color(0xFFFF00FF),
                Color(0xFFFF0000)
            )
        )
    }

    SettingsSectionCard(title = "APARIENCIA Y COLOR") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Color principal de la app",
                    color = EnduPalette.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Se aplica en toda la interfaz, el HUD TFT y el escáner QR",
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(EnduPalette.Accent.copy(alpha = 0.18f))
                    .border(1.dp, EnduPalette.Accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(EnduPalette.Accent)
                )
                Text(
                    text = formatHexRgb(accentColorArgb),
                    color = EnduPalette.Accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            APP_ACCENT_PRESETS.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pair.forEach { preset ->
                        val isSelected = accentColorArgb == preset.argb
                        val presetColor = Color(preset.argb)
                        val checkColor = if (isLightAccentColor(preset.argb)) Color(0xFF0A0E14) else Color.White
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) presetColor.copy(alpha = 0.16f) else EnduPalette.SurfaceHigh
                                )
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) presetColor else EnduPalette.Outline,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectAccentArgb(preset.argb) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(presetColor)
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                                        shape = CircleShape
                                    )
                            ) {
                                if (isSelected) {
                                    CheckMarkIcon(color = checkColor, size = 12.dp)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.label,
                                    color = if (isSelected) presetColor else EnduPalette.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (preset.subtitle.isNotBlank()) {
                                    Text(
                                        text = preset.subtitle,
                                        color = EnduPalette.TextMuted,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { customExpanded = !customExpanded }
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "Color personalizado (HSV / HEX)",
                    color = if (activePreset == null) EnduPalette.Accent else EnduPalette.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (accentColorArgb != DEFAULT_APP_ACCENT_ARGB) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(EnduPalette.SurfaceHigh)
                        .border(1.dp, EnduPalette.Outline, RoundedCornerShape(7.dp))
                        .clickable { onSelectAccentArgb(DEFAULT_APP_ACCENT_ARGB) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Azul por defecto",
                        color = EnduPalette.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (customExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EnduPalette.Background)
                    .border(1.dp, EnduPalette.Outline, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Tono (Hue)", color = EnduPalette.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("${hue.roundToInt()}°", color = EnduPalette.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(rainbowBrush)
                )
                Slider(
                    value = hue,
                    onValueChange = { newHue ->
                        hue = newHue
                        val argb = hsvToOpaqueArgb(hue, saturation, brightness)
                        hexInput = formatHexRgb(argb)
                        hexError = false
                        onSelectAccentArgb(argb)
                    },
                    valueRange = 0f..360f,
                    colors = SliderDefaults.colors(
                        thumbColor = EnduPalette.Accent,
                        activeTrackColor = EnduPalette.Accent,
                        inactiveTrackColor = EnduPalette.SurfaceHigh
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Saturación", color = EnduPalette.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("${(saturation * 100f).roundToInt()}%", color = EnduPalette.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = saturation,
                    onValueChange = { newSat ->
                        saturation = newSat
                        val argb = hsvToOpaqueArgb(hue, saturation, brightness)
                        hexInput = formatHexRgb(argb)
                        hexError = false
                        onSelectAccentArgb(argb)
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = EnduPalette.Accent,
                        activeTrackColor = EnduPalette.Accent,
                        inactiveTrackColor = EnduPalette.SurfaceHigh
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Brillo", color = EnduPalette.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("${(brightness * 100f).roundToInt()}%", color = EnduPalette.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = brightness,
                    onValueChange = { newVal ->
                        brightness = newVal
                        val argb = hsvToOpaqueArgb(hue, saturation, brightness)
                        hexInput = formatHexRgb(argb)
                        hexError = false
                        onSelectAccentArgb(argb)
                    },
                    valueRange = 0.35f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = EnduPalette.Accent,
                        activeTrackColor = EnduPalette.Accent,
                        inactiveTrackColor = EnduPalette.SurfaceHigh
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            val filtered = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(7)
                            hexInput = filtered
                            val parsed = parseHexRgb(filtered)
                            if (parsed != null) {
                                hexError = false
                                val (h, s, v) = argbToHsv(parsed)
                                hue = h
                                saturation = s
                                brightness = v.coerceIn(0.35f, 1f)
                                onSelectAccentArgb(parsed)
                            } else {
                                hexError = filtered.isNotEmpty()
                            }
                        },
                        singleLine = true,
                        isError = hexError,
                        label = { Text("Código HEX", fontSize = 11.sp) },
                        placeholder = { Text("#0A84FF", fontSize = 12.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = EnduPalette.Accent,
                            unfocusedBorderColor = EnduPalette.Outline,
                            focusedTextColor = EnduPalette.TextPrimary,
                            unfocusedTextColor = EnduPalette.TextPrimary,
                            cursorColor = EnduPalette.Accent,
                            focusedLabelColor = EnduPalette.Accent,
                            unfocusedLabelColor = EnduPalette.TextMuted,
                            errorBorderColor = EnduPalette.Danger,
                            errorLabelColor = EnduPalette.Danger
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(EnduPalette.Accent)
                            .padding(horizontal = 14.dp)
                    ) {
                        Text(
                            text = "Vista previa",
                            color = EnduPalette.OnAccent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (hexError) {
                    Text(
                        text = "Introduce 6 dígitos hexadecimales válidos (ej. #0A84FF)",
                        color = EnduPalette.Danger,
                        fontSize = 10.5.sp
                    )
                } else {
                    Text(
                        text = "Las alertas de seguridad (SOS rojo, avería naranja, avisos amarillo y OK verde) mantienen siempre su color fijo.",
                        color = EnduPalette.TextMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun HudLayoutSettingsCard(
    layout: HudButtonsLayout,
    onUpdateLayout: (HudButtonsLayout) -> Unit
) {
    SettingsSectionCard(title = "BOTONES EN PANTALLA (HUD)") {
        HudLayoutMiniPreview(layout = layout)

        Text(
            text = "Plantillas predeterminadas",
            color = EnduPalette.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HudLayoutPreset.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pair.forEach { preset ->
                        val presetLayout = HudButtonsLayout.fromPreset(preset)
                        val isSelected = layout == presetLayout
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) EnduPalette.Accent.copy(alpha = 0.16f) else EnduPalette.SurfaceHigh)
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) EnduPalette.Accent else EnduPalette.Outline,
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clickable { onUpdateLayout(presetLayout) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = preset.title,
                                color = if (isSelected) EnduPalette.Accent else EnduPalette.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = preset.subtitle,
                                color = EnduPalette.TextMuted,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Text(
            text = "Posición individual por botón",
            color = EnduPalette.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )

        val actionSlots = listOf(HudButtonSlot.BOTTOM, HudButtonSlot.RIGHT, HudButtonSlot.LEFT, HudButtonSlot.HIDDEN)
        val requiredActionSlots = listOf(HudButtonSlot.BOTTOM, HudButtonSlot.RIGHT, HudButtonSlot.LEFT)
        val sideOnlySlots = listOf(HudButtonSlot.RIGHT, HudButtonSlot.LEFT, HudButtonSlot.HIDDEN)
        val gpsSlots = listOf(HudButtonSlot.RIGHT, HudButtonSlot.LEFT)

        HudSlotConfigRow("Grabación REC", layout.recSlot, actionSlots) { onUpdateLayout(layout.copy(recSlot = it)) }
        HudSlotConfigRow("Tracks", layout.routesSlot, requiredActionSlots) { onUpdateLayout(layout.copy(routesSlot = it)) }
        HudSlotConfigRow("Crear ruta", layout.routeGeneratorSlot, actionSlots) { onUpdateLayout(layout.copy(routeGeneratorSlot = it)) }
        HudSlotConfigRow("Marcador rápido", layout.quickPinSlot, actionSlots) { onUpdateLayout(layout.copy(quickPinSlot = it)) }
        HudSlotConfigRow("Lista de puntos", layout.waypointsSlot, actionSlots) { onUpdateLayout(layout.copy(waypointsSlot = it)) }
        HudSlotConfigRow("Grupo en vivo", layout.groupSlot, actionSlots) { onUpdateLayout(layout.copy(groupSlot = it)) }
        HudSlotConfigRow("Pantalla moto", layout.bikeSlot, actionSlots) { onUpdateLayout(layout.copy(bikeSlot = it)) }
        HudSlotConfigRow("Reportar bug", layout.bugReportSlot, actionSlots) { onUpdateLayout(layout.copy(bugReportSlot = it)) }
        HudSlotConfigRow("Brújula", layout.compassSlot, sideOnlySlots) { onUpdateLayout(layout.copy(compassSlot = it)) }
        HudSlotConfigRow("Zoom + / -", layout.zoomSlot, sideOnlySlots) { onUpdateLayout(layout.copy(zoomSlot = it)) }
        HudSlotConfigRow("Centrar GPS", layout.gpsSide, gpsSlots) { onUpdateLayout(layout.copy(gpsSide = it)) }
    }
}

@Composable
private fun HudLayoutMiniPreview(layout: HudButtonsLayout) {
    fun itemsIn(slot: HudButtonSlot): List<String> {
        val list = mutableListOf<String>()
        if (slot != HudButtonSlot.BOTTOM) {
            if (layout.compassSlot == slot) list.add("N")
            if (layout.zoomSlot == slot) list.add("+/-")
        }
        if (layout.recSlot == slot) list.add("REC")
        if (layout.routesSlot == slot) list.add("Tracks")
        if (layout.routeGeneratorSlot == slot) list.add("Crear")
        if (layout.quickPinSlot == slot) list.add("Pin")
        if (layout.waypointsSlot == slot) list.add("Pts")
        if (layout.groupSlot == slot) list.add("Grupo")
        if (layout.bikeSlot == slot) list.add("Moto")
        if (layout.bugReportSlot == slot) list.add("Bug")
        if (slot != HudButtonSlot.BOTTOM && layout.gpsSide == slot) list.add("Centrar")
        return list
    }

    val leftItems = itemsIn(HudButtonSlot.LEFT)
    val rightItems = itemsIn(HudButtonSlot.RIGHT)
    val bottomItems = itemsIn(HudButtonSlot.BOTTOM)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EnduPalette.Background)
            .border(1.dp, EnduPalette.Outline, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Izq: ${leftItems.joinToString(" · ").ifEmpty { "Vacía" }}",
                color = if (leftItems.isNotEmpty()) EnduPalette.TextPrimary else EnduPalette.TextMuted,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Der: ${rightItems.joinToString(" · ").ifEmpty { "Vacía" }}",
                color = if (rightItems.isNotEmpty()) EnduPalette.TextPrimary else EnduPalette.TextMuted,
                fontSize = 10.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(EnduPalette.SurfaceHigh)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Abajo:",
                color = EnduPalette.Accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = bottomItems.joinToString(" · ").ifEmpty { "Oculta cuando no hay ruta" },
                color = EnduPalette.TextPrimary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HudSlotConfigRow(
    label: String,
    selectedSlot: HudButtonSlot,
    options: List<HudButtonSlot>,
    onSelect: (HudButtonSlot) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = EnduPalette.TextSecondary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { slot ->
                val selected = slot == selectedSlot
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(29.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) EnduPalette.Accent else EnduPalette.SurfaceHigh)
                        .clickable { onSelect(slot) }
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = slot.shortLabel,
                        color = if (selected) EnduPalette.OnAccent else EnduPalette.TextMuted,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SupportBugReportSectionCard(
    isAndroid: Boolean,
    pendingReportsCount: Int,
    hasPendingCrashLog: Boolean,
    onOpenBugReport: () -> Unit
) {
    SettingsSectionCard(title = "SOPORTE Y REPORTES") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(EnduPalette.SurfaceHigh)
                .clickable { onOpenBugReport() }
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                BugReportIcon(
                    color = if (hasPendingCrashLog) EnduPalette.Danger else EnduPalette.Accent,
                    size = 18.dp
                )
                Column {
                    Text(
                        text = "Reportar bug o sugerir mejora",
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    val statusSubtitle = when {
                        hasPendingCrashLog -> "Hay un registro de cierre inesperado listo para enviar"
                        pendingReportsCount > 0 -> "$pendingReportsCount reporte${if (pendingReportsCount > 1) "s" else ""} esperando conexión"
                        else -> null
                    }
                    if (statusSubtitle != null) {
                        Text(
                            text = statusSubtitle,
                            color = if (hasPendingCrashLog) EnduPalette.Danger else EnduPalette.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
            Text(
                text = "Abrir",
                color = EnduPalette.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(EnduPalette.SurfaceHigh)
                .clickable { PlatformAppUpdater.openStoreListing(null) }
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                StarRatingIcon(color = EnduPalette.Warning, size = 18.dp)
                Column {
                    Text(
                        text = if (isAndroid) "Valorar EnduLink en Google Play" else "Valorar EnduLink en App Store",
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Tu valoración ayuda a otros pilotos a encontrar la app",
                        color = EnduPalette.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
            Text(
                text = "Valorar ↗",
                color = EnduPalette.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(EnduPalette.SurfaceHigh)
                .clickable { PlatformAppUpdater.openExternalUrl(ENDULINK_PRIVACY_POLICY_URL) }
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                InfoCircleIcon(color = EnduPalette.Accent, size = 18.dp)
                Column {
                    Text(
                        text = "Política de privacidad",
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Uso de ubicación GPS, cámara QR, pantalla TFT y grupos",
                        color = EnduPalette.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
            Text(
                text = "Web ↗",
                color = EnduPalette.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun RiderMarkerSettingsCard(
    selectedIcon: RiderMarkerIcon,
    selectedColorArgb: Long,
    onSelectIcon: (RiderMarkerIcon) -> Unit,
    onSelectColorArgb: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(EnduPalette.Surface)
            .border(1.dp, EnduPalette.Outline.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Marcador de ubicación",
            color = EnduPalette.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        RiderMarkerStyleControls(
            selectedIcon = selectedIcon,
            selectedColorArgb = selectedColorArgb,
            onSelectIcon = onSelectIcon,
            onSelectColorArgb = onSelectColorArgb
        )
    }
}

@Composable
private fun TftDisplayAndVideoSettingsSection(
    settings: AppDisplaySettings,
    bikeMapConfig: BikeMapConfig,
    livePreviewBitmap: ImageBitmap?,
    isAndroid: Boolean,
    onUpdateSettings: ((AppDisplaySettings) -> AppDisplaySettings) -> Unit,
    onUpdateBikeTftHudLayout: ((TftHudLayoutConfig) -> TftHudLayoutConfig) -> Unit,
    onSetAndroidVideoEncoderMode: (AndroidVideoEncoderMode) -> Unit,
    onSetPreferSurfaceInAuto: (Boolean) -> Unit,
    onSetAdaptiveIdleFps: (Boolean) -> Unit,
    onSetExperimentalMainProfile: (Boolean) -> Unit
) {
    val hudLayout = bikeMapConfig.tftHudLayout.normalized()

    // 1. Vista previa en vivo del cuadro TFT
    SettingsSectionCard(title = "VISTA PREVIA EN VIVO TFT") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(126.dp)
                    .height(174.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(16, 20, 26))
                    .border(1.dp, EnduPalette.Outline.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            ) {
                if (livePreviewBitmap != null) {
                    Image(
                        bitmap = livePreviewBitmap,
                        contentDescription = "Vista previa TFT",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "Generando\nvista previa…",
                        color = EnduPalette.TextMuted,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Distribución rápida",
                    color = EnduPalette.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                TftHudPreset.entries.forEach { preset ->
                    SettingsChoiceChip(
                        label = preset.label,
                        selected = hudLayout.matchesPreset(preset),
                        onClick = { onUpdateBikeTftHudLayout { TftHudLayoutConfig.fromPreset(preset) } },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // 2. Tamaño, datos visibles y posición en las 4 esquinas
    SettingsSectionCard(title = "DATOS Y POSICIÓN EN PANTALLA TFT") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tamaño de tarjetas y textos",
                    color = EnduPalette.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${(settings.tftHudFontScale * 100f).roundToInt()}%",
                    color = EnduPalette.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            val sizePresets = listOf(
                "Peq" to 0.85f,
                "Normal" to 1.0f,
                "Grande" to 1.2f,
                "Extra" to 1.4f
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sizePresets.forEach { (label, scale) ->
                    SettingsChoiceChip(
                        label = label,
                        selected = abs(settings.tftHudFontScale - scale) < 0.05f,
                        onClick = { onUpdateSettings { it.copy(tftHudFontScale = scale) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        Text(
            text = "Al mover un dato a una esquina ocupada, se intercambia automáticamente para evitar solapamientos.",
            color = EnduPalette.TextMuted,
            fontSize = 11.sp
        )

        TftBlockPositionRow(
            title = "Velocidad GPS",
            subtitle = "Velocímetro en km/h",
            checked = hudLayout.showSpeed,
            selectedSlot = hudLayout.speedSlot,
            onCheckedChange = { v -> onUpdateBikeTftHudLayout { it.copy(showSpeed = v) } },
            onSelectSlot = { slot -> onUpdateBikeTftHudLayout { it.assignSlot(TftHudBlock.SPEED, slot) } }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.35f))

        TftBlockPositionRow(
            title = "Altitud",
            subtitle = "Altura actual en metros",
            checked = hudLayout.showAltitude,
            selectedSlot = hudLayout.altitudeSlot,
            onCheckedChange = { v -> onUpdateBikeTftHudLayout { it.copy(showAltitude = v) } },
            onSelectSlot = { slot -> onUpdateBikeTftHudLayout { it.assignSlot(TftHudBlock.ALTITUDE, slot) } }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.35f))

        TftBlockPositionRow(
            title = "Progreso de ruta / GPX",
            subtitle = "Distancia restante, llegada y barra GPX",
            checked = hudLayout.showNavSummary,
            selectedSlot = hudLayout.navSummarySlot,
            onCheckedChange = { v -> onUpdateBikeTftHudLayout { it.copy(showNavSummary = v) } },
            onSelectSlot = { slot -> onUpdateBikeTftHudLayout { it.assignSlot(TftHudBlock.NAV_SUMMARY, slot) } }
        )

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.35f))

        // Bloque Hora y Batería (comparten esquina para no fragmentar la pantalla)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSwitchRow(
                title = "Hora del móvil",
                subtitle = "Reloj actual en la pantalla TFT",
                checked = hudLayout.showClock,
                onCheckedChange = { v -> onUpdateBikeTftHudLayout { it.copy(showClock = v) } }
            )
            SettingsSwitchRow(
                title = "Batería del móvil",
                subtitle = "Nivel e indicador de carga",
                checked = hudLayout.showBattery,
                onCheckedChange = { v -> onUpdateBikeTftHudLayout { it.copy(showBattery = v) } }
            )
            if (hudLayout.showClock || hudLayout.showBattery) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TftHudSlot.entries.forEach { slot ->
                        SettingsChoiceChip(
                            label = slot.shortLabel,
                            selected = hudLayout.statusSlot == slot,
                            onClick = { onUpdateBikeTftHudLayout { it.assignSlot(TftHudBlock.STATUS, slot) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.35f))

        // Próximo giro (franja central superior o inferior)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSwitchRow(
                title = "Tarjeta de próximo giro",
                subtitle = "Flecha de maniobra y distancia en navegación activa",
                checked = hudLayout.showNextTurn,
                onCheckedChange = { v -> onUpdateBikeTftHudLayout { it.copy(showNextTurn = v) } }
            )
            if (hudLayout.showNextTurn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TftTurnCardPosition.entries.forEach { pos ->
                        SettingsChoiceChip(
                            label = pos.label,
                            selected = hudLayout.turnCardPosition == pos,
                            onClick = { onUpdateBikeTftHudLayout { it.copy(turnCardPosition = pos) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    // 3. Rendimiento y motor de vídeo H.264
    SettingsSectionCard(title = "RENDIMIENTO Y VÍDEO H.264") {
        SettingsSwitchRow(
            title = "FPS adaptativos en parado",
            subtitle = "Reduce a ~3 FPS cuando la moto está parada (<2 km/h) y sube al instante a 15 FPS al moverse o aparecer avisos",
            checked = bikeMapConfig.adaptiveIdleFps,
            onCheckedChange = onSetAdaptiveIdleFps
        )

        if (isAndroid) {
            HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Motor de codificación H.264",
                    color = EnduPalette.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Auto selecciona la mejor ruta hardware con respaldo automático. Úsalo manualmente solo para diagnóstico o pruebas.",
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AndroidVideoEncoderMode.entries.forEach { mode ->
                        SettingsChoiceChip(
                            label = mode.shortLabel,
                            selected = bikeMapConfig.androidVideoEncoderMode == mode,
                            onClick = { onSetAndroidVideoEncoderMode(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (bikeMapConfig.androidVideoEncoderMode == AndroidVideoEncoderMode.AUTO) {
                HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.35f))
                SettingsSwitchRow(
                    title = "Priorizar Surface directo en Auto (pruebas)",
                    subtitle = "Dibuja directamente sobre el Surface de MediaCodec sin copia RGBA→YUV y hace fallback a HW YUV si falla",
                    checked = bikeMapConfig.preferSurfaceInAuto,
                    onCheckedChange = onSetPreferSurfaceInAuto
                )
            }
        }

        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.45f))

        SettingsSwitchRow(
            title = "Perfil H.264 Main (experimental)",
            subtitle = "Activa codificación CABAC (~15–20% más nitidez en textos). Desactívalo si tu cuadro TFT solo acepta Baseline.",
            checked = bikeMapConfig.experimentalMainProfile,
            onCheckedChange = onSetExperimentalMainProfile
        )

        Text(
            text = "Si ya estás proyectando en la moto, detén y reanuda el envío para aplicar cambios de motor o perfil H.264.",
            color = EnduPalette.TextMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun TftBlockPositionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    selectedSlot: TftHudSlot,
    onCheckedChange: (Boolean) -> Unit,
    onSelectSlot: (TftHudSlot) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSwitchRow(
            title = title,
            subtitle = subtitle,
            checked = checked,
            onCheckedChange = onCheckedChange
        )
        if (checked) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TftHudSlot.entries.forEach { slot ->
                    SettingsChoiceChip(
                        label = slot.shortLabel,
                        selected = selectedSlot == slot,
                        onClick = { onSelectSlot(slot) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
