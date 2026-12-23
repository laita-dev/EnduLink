package com.oscar.endulink.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oscar.endulink.bike.BikeMapConfig
import com.oscar.endulink.bike.BikeQr
import com.oscar.endulink.bike.BikeState
import com.oscar.endulink.bike.WifiSnapshot
import com.oscar.endulink.bike.openPlatformWifiSettings
import com.oscar.endulink.bike.rememberBikeQrScanner
import com.oscar.endulink.platform.EncoderStats
import com.oscar.endulink.platform.isPhoneNotificationAccessGranted
import com.oscar.endulink.platform.openPhoneNotificationAccessSettings
import com.oscar.endulink.platform.showPlatformToast
import com.oscar.endulink.platform.supportsSystemWideNotificationCapture
import com.oscar.endulink.tiles.MapLayer
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun BikeConnectionSheet(
    state: BikeState,
    bikeQr: BikeQr?,
    stats: EncoderStats,
    logs: List<String>,
    config: BikeMapConfig,
    phoneLayer: MapLayer,
    livePreviewBitmap: ImageBitmap?,
    allowLocalLanTesting: Boolean,
    wifiSnapshot: WifiSnapshot?,
    onSetZoom: (Int) -> Unit,
    onSetOrientation: (String) -> Unit,
    onSetTileMagnification: (Double) -> Unit,
    onSetTftHudFontScale: (Float) -> Unit = {},
    riderSpeedKmh: Double = 0.0,
    onSetAutoZoomBySpeed: (Boolean) -> Unit,
    onSetAutoZoomConfig: (lowSpeedKmh: Int, midSpeedKmh: Int, lowZoom: Int, midZoom: Int, highZoom: Int) -> Unit,
    onSetBitrate: (Int) -> Unit,
    onSetBikeMapLayer: (MapLayer?) -> Unit,
    onSetBikeWaypointsDisplayConfig: (showWaypoints: Boolean, showLabels: Boolean) -> Unit = { _, _ -> },
    onSetBikeGroupDisplayConfig: (showMembers: Boolean, showNames: Boolean, showEdgeRadar: Boolean, showHudBadge: Boolean, showAlerts: Boolean) -> Unit = { _, _, _, _, _ -> },
    onSetBikePhoneNotificationsConfig: (enabled: Boolean, durationSeconds: Int) -> Unit = { _, _ -> },
    onSetGpxOffTrackWarning: (Boolean) -> Unit = {},
    onTriggerTestTftNotification: () -> Unit = {},
    onOpenTftSettings: () -> Unit = {},
    onSetAllowLocalLanTesting: (Boolean) -> Unit,
    onSaveQr: (String) -> Boolean,
    onClearQr: () -> Unit = {},
    onConnectBikeWifi: () -> Unit = {},
    searchRemainingSeconds: Int? = null,
    onStartStream: () -> Unit,
    onStopStream: () -> Unit,
    onClearLogs: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showQrInputDialog by remember { mutableStateOf(false) }
    var qrTextInput by remember { mutableStateOf("") }
    var qrError by remember { mutableStateOf<String?>(null) }
    var copiedPassword by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(copiedPassword) {
        if (copiedPassword) {
            kotlinx.coroutines.delay(2000)
            copiedPassword = false
        }
    }
    val clipboardManager = LocalClipboardManager.current
    val scrollState = rememberScrollState()
    val uiScope = rememberCoroutineScope()
    var wifiCardScrollY by remember { mutableIntStateOf(0) }
    val showSystemNotifAccess = remember { supportsSystemWideNotificationCapture() }
    var hasNotificationAccess by remember { mutableStateOf(isPhoneNotificationAccessGranted()) }

    LaunchedEffect(showSystemNotifAccess) {
        if (!showSystemNotifAccess) return@LaunchedEffect
        while (true) {
            hasNotificationAccess = isPhoneNotificationAccessGranted()
            kotlinx.coroutines.delay(1000L)
        }
    }

    val launchQrScanner = rememberBikeQrScanner(
        requireBikeWifiQr = true,
        onQrScanned = { scanned ->
            val ok = onSaveQr(scanned)
            if (!ok) {
                qrTextInput = scanned
                qrError = "El QR escaneado no contiene un SSID y clave Wi-Fi válidos de la pantalla."
                showQrInputDialog = true
            }
        },
        onManualInputRequested = {
            qrError = null
            showQrInputDialog = true
        },
        onScannerError = { msg ->
            qrError = msg
            showPlatformToast(msg)
        }
    )

    val isRunning = (state != BikeState.CLOSED)

    val (statusColor, statusTitle, statusSubtitle) = when {
        !isRunning -> Triple(
            EnduPalette.TextMuted,
            "Sin conectar",
            "Listo para transmitir por Wi-Fi"
        )
        state == BikeState.SHOWING -> Triple(
            EnduPalette.Success,
            "Enviando mapa a la moto",
            "Vídeo H.264 activo en segundo plano"
        )
        state == BikeState.GREETED -> Triple(
            EnduPalette.Accent,
            "Pantalla detectada, negociando",
            "Sesión establecida"
        )
        state == BikeState.LISTENING -> Triple(
            EnduPalette.Warning,
            if (searchRemainingSeconds != null) "Buscando pantalla Wi-Fi..." else "En espera del Wi-Fi de la moto",
            if (searchRemainingSeconds != null) {
                val m = searchRemainingSeconds / 60
                val s = (searchRemainingSeconds % 60).toString().padStart(2, '0')
                "Al conectar al Wi-Fi se enviará la pantalla · pausa en $m:$s"
            } else {
                "La pantalla se pondrá sola en cuanto el móvil se conecte al Wi-Fi"
            }
        )
        else -> Triple(
            EnduPalette.TextMuted,
            "Cerrado",
            "Detenido"
        )
    }

    Card(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Background),
        modifier = modifier.fillMaxWidth().fillMaxHeight(0.92f)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {

            // ==========================================
            // BARRA SUPERIOR (1:1 con MotIOS NavigationBar)
            // ==========================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Cerrar",
                    color = EnduPalette.Accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClose() }
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                )

                Text(
                    text = "Enviar a pantalla de moto",
                    color = EnduPalette.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 68.dp)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showLogsDialog = true }
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                ) {
                    Text(
                        text = "Registro",
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.5f))

            // ==========================================
            // CONTENIDO DESPLAZABLE (Tarjetas 1:1 MotIOS)
            // ==========================================
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

                // ------------------------------------------
                // TARJETA 1: Estado de Transmisión
                // ------------------------------------------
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ESTADO DE TRANSMISIÓN",
                                color = EnduPalette.TextMuted,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )

                            if (bikeQr != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier
                                            .widthIn(max = 164.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(EnduPalette.Success.copy(alpha = 0.16f))
                                            .border(1.dp, EnduPalette.Success.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                uiScope.launch {
                                                    scrollState.animateScrollTo(wifiCardScrollY)
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        CheckCircleIcon(color = EnduPalette.Success, size = 13.dp)
                                        Text(
                                            text = bikeQr.ssid,
                                            color = EnduPalette.Success,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(EnduPalette.SurfaceHigh)
                                            .clickable { launchQrScanner() }
                                    ) {
                                        QrScannerIcon(color = EnduPalette.Accent, size = 14.dp)
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(EnduPalette.Accent.copy(alpha = 0.18f))
                                        .border(1.dp, EnduPalette.Accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .clickable { launchQrScanner() }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    QrScannerIcon(color = EnduPalette.Accent, size = 14.dp)
                                    Text(
                                        text = "Escanear QR",
                                        color = EnduPalette.Accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Fila de estado
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )

                            Spacer(modifier = Modifier.width(10.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = statusTitle,
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = statusSubtitle,
                                    color = EnduPalette.TextMuted,
                                    fontSize = 11.5.sp
                                )
                            }

                            if (state == BikeState.SHOWING) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${stats.fps.toInt()} FPS",
                                        color = EnduPalette.Success,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${stats.bitrateKbps} kbps",
                                        color = EnduPalette.TextMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Botón de Acción Principal (Conectar / Detener)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isRunning) EnduPalette.Danger else EnduPalette.Accent)
                                .clickable {
                                    if (isRunning) onStopStream() else onStartStream()
                                }
                        ) {
                            Text(
                                text = if (isRunning) "Detener envío a la moto" else "Conectar y enviar mapa",
                                color = if (isRunning) Color.White else EnduPalette.OnAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        Text(
                            text = "El mapa de la moto sigue tu GPS aunque muevas el del teléfono o bloquees la pantalla.",
                            color = EnduPalette.TextMuted,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp
                        )
                    }
                }

                // ------------------------------------------
                // TARJETA 2: Ajustes Independientes en la Pantalla de la Moto
                // ------------------------------------------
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
                            text = "AJUSTES EN PANTALLA MOTO",
                            color = EnduPalette.TextMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )

                        // Fila con Preview y Controles de Zoom/Orientación/Tamaño alineados en altura
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 1. VISTA PREVIA (Aspect ratio exacto 592 / 816)
                            Box(
                                modifier = Modifier
                                    .width(124.dp)
                                    .height(171.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EnduPalette.SurfaceHigh)
                                    .border(1.dp, EnduPalette.Outline, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (livePreviewBitmap != null) {
                                    Image(
                                        bitmap = livePreviewBitmap,
                                        contentDescription = "Vista Previa Pantalla Moto",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit
                                    )
                                } else {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(8.dp)
                                    ) {
                                        MotorcycleSilhouetteIcon(
                                            color = EnduPalette.TextMuted,
                                            size = 26.dp
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Vista previa TFT",
                                            color = EnduPalette.TextMuted,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }

                            // 2. CONTROLES INDEPENDIENTES LATERALES
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Zoom en moto
                                val effectiveZoom = config.resolveEffectiveZoom(riderSpeedKmh)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Zoom del mapa",
                                        color = EnduPalette.TextMuted,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = if (config.autoZoomBySpeed) "Auto · Z$effectiveZoom" else "Z${config.zoom}",
                                        color = EnduPalette.Accent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(EnduPalette.SurfaceHigh)
                                            .clickable { onSetZoom(max(8, effectiveZoom - 1)) }
                                    ) {
                                        Text("−", color = EnduPalette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(EnduPalette.SurfaceHigh)
                                            .clickable { onSetZoom(min(18, effectiveZoom + 1)) }
                                    ) {
                                        Text("+", color = EnduPalette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // Orientación en moto
                                Text(
                                    text = "Orientación",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val isNorth = (config.orientation == "north")
                                    val isHeading = (config.orientation == "heading")

                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(if (isNorth) EnduPalette.Accent else EnduPalette.SurfaceHigh)
                                            .clickable { onSetOrientation("north") }
                                    ) {
                                        Text(
                                            text = "Norte",
                                            color = if (isNorth) EnduPalette.OnAccent else EnduPalette.TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }

                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(if (isHeading) EnduPalette.Accent else EnduPalette.SurfaceHigh)
                                            .clickable { onSetOrientation("heading") }
                                    ) {
                                        Text(
                                            text = "Rumbo",
                                            color = if (isHeading) EnduPalette.OnAccent else EnduPalette.TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                // Tamaño de texto del HUD en moto
                                Text(
                                    text = "Texto del HUD",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val hudOptions = listOf(
                                        Triple("Peq", 1.0f, config.tftHudFontScale < 1.1f),
                                        Triple("Med", 1.2f, config.tftHudFontScale in 1.1f..1.3f),
                                        Triple("Grd", 1.4f, config.tftHudFontScale > 1.3f)
                                    )

                                    hudOptions.forEach { (label, value, isSelected) ->
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(30.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isSelected) EnduPalette.Accent else EnduPalette.SurfaceHigh)
                                                .clickable { onSetTftHudFontScale(value) }
                                        ) {
                                            Text(
                                                text = label,
                                                color = if (isSelected) EnduPalette.OnAccent else EnduPalette.TextPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        // Escala de teselas del mapa (amplía las etiquetas impresas en la cartografía)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Escala de teselas",
                                color = EnduPalette.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val magOptions = listOf(
                                    Triple("1.1x", 1.10, abs(config.tileMagnification - 1.10) < 0.12),
                                    Triple("1.45x", 1.45, abs(config.tileMagnification - 1.45) < 0.12),
                                    Triple("1.8x", 1.80, abs(config.tileMagnification - 1.80) < 0.12)
                                )
                                magOptions.forEach { (label, value, isSelected) ->
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isSelected) EnduPalette.Accent else EnduPalette.SurfaceHigh)
                                            .clickable { onSetTileMagnification(value) }
                                            .padding(horizontal = 10.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (isSelected) EnduPalette.OnAccent else EnduPalette.TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        // Acceso directo a la pestaña Ajustes → TFT (datos visibles, posición, tamaño y vídeo)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(EnduPalette.SurfaceHigh)
                                .border(1.dp, EnduPalette.Outline.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .clickable { onOpenTftSettings() }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Personalizar datos y vídeo TFT",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Elige qué datos mostrar, su posición, tamaño y opciones H.264",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 10.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ajustes →",
                                color = EnduPalette.Accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        // Bitrate de vídeo H.264 (cabecera + rejilla de 4 columnas iguales sin desbordamiento)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Bitrate vídeo H.264",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = if (config.bitrateKbps <= 0) {
                                        "Auto adaptativo"
                                    } else {
                                        "Máx. ${config.bitrateKbps / 1000} Mbps"
                                    },
                                    color = EnduPalette.Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val bitrateOptions = listOf(
                                    "Auto" to 0,
                                    "2 Mbps" to 2000,
                                    "3 Mbps" to 3000,
                                    "5 Mbps" to 5000
                                )
                                bitrateOptions.forEach { (label, br) ->
                                    val selected = (config.bitrateKbps == br)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) EnduPalette.Accent.copy(alpha = 0.25f) else EnduPalette.SurfaceHigh)
                                            .border(
                                                1.dp,
                                                if (selected) EnduPalette.Accent else Color.Transparent,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onSetBitrate(br) }
                                            .padding(horizontal = 4.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (selected) EnduPalette.Accent else EnduPalette.TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        // Mapa independiente en la pantalla TFT (por defecto = igual que el móvil)
                        val selectedBikeLayer = config.mapLayerRaw?.let { MapLayer.fromRaw(it) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Mapa en la moto",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                                Text(
                                    text = selectedBikeLayer?.shortBadge ?: "Igual que el móvil (${phoneLayer.shortBadge})",
                                    color = EnduPalette.Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val sameAsPhoneSelected = (selectedBikeLayer == null)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (sameAsPhoneSelected) EnduPalette.Accent.copy(alpha = 0.25f) else EnduPalette.SurfaceHigh)
                                        .border(
                                            1.dp,
                                            if (sameAsPhoneSelected) EnduPalette.Accent else Color.Transparent,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { onSetBikeMapLayer(null) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Móvil (${phoneLayer.shortBadge})",
                                        color = if (sameAsPhoneSelected) EnduPalette.Accent else EnduPalette.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (sameAsPhoneSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }

                                MapLayer.entries.forEach { layerOption ->
                                    val isSel = (selectedBikeLayer == layerOption)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSel) EnduPalette.Accent.copy(alpha = 0.25f) else EnduPalette.SurfaceHigh)
                                            .border(
                                                1.dp,
                                                if (isSel) EnduPalette.Accent else Color.Transparent,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onSetBikeMapLayer(layerOption) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = layerOption.shortBadge,
                                            color = if (isSel) EnduPalette.Accent else EnduPalette.TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        // Toggle Auto-Zoom dinámico por velocidad
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-zoom dinámico por velocidad",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Z${config.autoZoomLowLevel} (<${config.autoZoomLowSpeedKmh} km/h) · Z${config.autoZoomMidLevel} (<${config.autoZoomMidSpeedKmh} km/h) · Z${config.autoZoomHighLevel} (≥${config.autoZoomMidSpeedKmh} km/h)",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                            Switch(
                                checked = config.autoZoomBySpeed,
                                onCheckedChange = { onSetAutoZoomBySpeed(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EnduPalette.Accent,
                                    uncheckedThumbColor = EnduPalette.TextMuted,
                                    uncheckedTrackColor = EnduPalette.SurfaceHigh
                                )
                            )
                        }

                        if (config.autoZoomBySpeed) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(EnduPalette.SurfaceHigh.copy(alpha = 0.65f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "CONFIGURACIÓN VELOCIDAD Y ZOOM",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                // Tramo 1: Lento (< autoZoomLowSpeedKmh)
                                AutoZoomTierRow(
                                    label = "Lento / Trialera",
                                    speedText = "< ${config.autoZoomLowSpeedKmh} km/h",
                                    zoomLevel = config.autoZoomLowLevel,
                                    canDecSpeed = config.autoZoomLowSpeedKmh > 10,
                                    canIncSpeed = config.autoZoomLowSpeedKmh + 5 <= config.autoZoomMidSpeedKmh - 10,
                                    onDecSpeed = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh - 5,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel
                                        )
                                    },
                                    onIncSpeed = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh + 5,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel
                                        )
                                    },
                                    onDecZoom = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel - 1,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel
                                        )
                                    },
                                    onIncZoom = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel + 1,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel
                                        )
                                    }
                                )

                                // Tramo 2: Medio (< autoZoomMidSpeedKmh)
                                AutoZoomTierRow(
                                    label = "Medio / Pista",
                                    speedText = "< ${config.autoZoomMidSpeedKmh} km/h",
                                    zoomLevel = config.autoZoomMidLevel,
                                    canDecSpeed = config.autoZoomMidSpeedKmh - 5 >= config.autoZoomLowSpeedKmh + 10,
                                    canIncSpeed = config.autoZoomMidSpeedKmh + 5 <= 150,
                                    onDecSpeed = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh - 5,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel
                                        )
                                    },
                                    onIncSpeed = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh + 5,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel
                                        )
                                    },
                                    onDecZoom = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel - 1,
                                            config.autoZoomHighLevel
                                        )
                                    },
                                    onIncZoom = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel + 1,
                                            config.autoZoomHighLevel
                                        )
                                    }
                                )

                                // Tramo 3: Rápido (>= autoZoomMidSpeedKmh)
                                AutoZoomTierRow(
                                    label = "Rápido / Ctra",
                                    speedText = "≥ ${config.autoZoomMidSpeedKmh} km/h",
                                    zoomLevel = config.autoZoomHighLevel,
                                    canDecSpeed = false,
                                    canIncSpeed = false,
                                    showSpeedButtons = false,
                                    onDecSpeed = {},
                                    onIncSpeed = {},
                                    onDecZoom = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel - 1
                                        )
                                    },
                                    onIncZoom = {
                                        onSetAutoZoomConfig(
                                            config.autoZoomLowSpeedKmh,
                                            config.autoZoomMidSpeedKmh,
                                            config.autoZoomLowLevel,
                                            config.autoZoomMidLevel,
                                            config.autoZoomHighLevel + 1
                                        )
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        TftWaypointsDisplaySwitches(
                            config = config,
                            onUpdate = onSetBikeWaypointsDisplayConfig
                        )

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        TftGroupDisplaySwitches(
                            config = config,
                            onUpdate = onSetBikeGroupDisplayConfig
                        )

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        TftPhoneNotificationSettings(
                            config = config,
                            showSystemAccess = showSystemNotifAccess,
                            hasNotificationAccess = hasNotificationAccess,
                            onUpdate = onSetBikePhoneNotificationsConfig,
                            onOpenAccessSettings = { openPhoneNotificationAccessSettings() },
                            onTestNotification = onTriggerTestTftNotification
                        )

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Aviso fuera de GPX",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Avisa en móvil y TFT al salir del track",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                            Switch(
                                checked = config.showGpxOffTrackWarning,
                                onCheckedChange = { onSetGpxOffTrackWarning(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EnduPalette.Accent,
                                    uncheckedThumbColor = EnduPalette.TextMuted,
                                    uncheckedTrackColor = EnduPalette.SurfaceHigh
                                )
                            )
                        }
                    }
                }

                // ------------------------------------------
                // TARJETA 3: Red Wi-Fi de la Pantalla
                // ------------------------------------------
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            wifiCardScrollY = coords.positionInParent().y.roundToInt()
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "RED WI-FI DE LA PANTALLA",
                            color = EnduPalette.TextMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )

                        if (bikeQr != null) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = bikeQr.ssid,
                                            color = EnduPalette.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val details = buildList {
                                            if (bikeQr.password.isNotEmpty()) add("Clave: ${bikeQr.password}")
                                            if (bikeQr.model.isNotEmpty()) add("Modelo ${bikeQr.model}")
                                            if (bikeQr.serial.isNotEmpty()) add("SN ${bikeQr.serial}")
                                        }.joinToString(" · ")
                                        Text(
                                            text = if (details.isNotEmpty()) details else "Red Wi-Fi abierta",
                                            color = EnduPalette.TextMuted,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))

                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(EnduPalette.SurfaceHigh)
                                            .clickable { launchQrScanner() }
                                    ) {
                                        QrScannerIcon(color = EnduPalette.Accent, size = 18.dp)
                                    }
                                }

                                // Rejilla 2x2 de acciones Wi-Fi (sin desbordes en pantallas estrechas)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(EnduPalette.Accent.copy(alpha = 0.22f))
                                            .border(1.dp, EnduPalette.Accent.copy(alpha = 0.65f), RoundedCornerShape(9.dp))
                                            .clickable { onConnectBikeWifi() }
                                            .padding(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = "Conectar Wi-Fi",
                                            color = EnduPalette.Accent,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(EnduPalette.SurfaceHigh)
                                            .border(1.dp, EnduPalette.Outline.copy(alpha = 0.5f), RoundedCornerShape(9.dp))
                                            .clickable { openPlatformWifiSettings() }
                                            .padding(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = "Ajustes Wi-Fi",
                                            color = EnduPalette.TextPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (bikeQr.password.isNotEmpty()) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(34.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (copiedPassword) EnduPalette.Success.copy(alpha = 0.2f)
                                                    else EnduPalette.SurfaceHigh
                                                )
                                                .clickable {
                                                    clipboardManager.setText(AnnotatedString(bikeQr.password))
                                                    copiedPassword = true
                                                    showPlatformToast("Contraseña copiada: ${bikeQr.password}")
                                                }
                                                .padding(horizontal = 8.dp)
                                        ) {
                                            Text(
                                                text = if (copiedPassword) "Clave copiada" else "Copiar clave",
                                                color = if (copiedPassword) EnduPalette.Success else EnduPalette.TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(EnduPalette.Danger.copy(alpha = 0.12f))
                                            .border(1.dp, EnduPalette.Danger.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                            .clickable { onClearQr() }
                                            .padding(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = "Borrar QR",
                                            color = EnduPalette.Danger,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EnduPalette.SurfaceHigh)
                                        .clickable { launchQrScanner() }
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        QrScannerIcon(color = EnduPalette.Accent, size = 18.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Escanear QR Wi-Fi de la pantalla",
                                            color = EnduPalette.Accent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Text(
                                    text = "Introducir o pegar texto del QR manualmente",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            qrError = null
                                            showQrInputDialog = true
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))

                        // Estado de red IP alineado sin partir direcciones IPv4 a mitad de línea
                        if (wifiSnapshot != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EnduPalette.SurfaceHigh.copy(alpha = 0.6f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "IP Wi-Fi teléfono",
                                        color = EnduPalette.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = wifiSnapshot.phoneIP,
                                        color = EnduPalette.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Puerta de enlace TFT",
                                        color = EnduPalette.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = wifiSnapshot.gatewayCandidateIP,
                                        color = EnduPalette.Accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Conecta el Wi-Fi del teléfono a la red de la pantalla antes de enviar.",
                                color = EnduPalette.Warning,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
                        }

                        // Toggle Simulador LAN
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = "Simulador en red local",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Permite recibir la conexión desde simulador PC o redes locales personalizadas",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                            Switch(
                                checked = allowLocalLanTesting,
                                onCheckedChange = { onSetAllowLocalLanTesting(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EnduPalette.Accent,
                                    uncheckedThumbColor = EnduPalette.TextMuted,
                                    uncheckedTrackColor = EnduPalette.SurfaceHigh
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // ==========================================
    // MODAL DE REGISTRO COMPLETO (1:1 con MotIOS LogSheetView)
    // ==========================================
    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Registro de transmisión",
                        color = EnduPalette.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Borrar",
                        color = EnduPalette.Danger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onClearLogs() }
                            .padding(4.dp)
                    )
                }
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(8.dp)
                ) {
                    if (logs.isEmpty()) {
                        Text(
                            text = "Sin eventos registrados.\nPulsa «Conectar y enviar mapa» para iniciar la conexión con la moto.",
                            color = EnduPalette.TextMuted,
                            fontSize = 11.5.sp
                        )
                    } else {
                        LazyColumn(reverseLayout = true) {
                            items(logs.reversed()) { line ->
                                Text(
                                    text = line,
                                    color = when {
                                        line.contains("error", ignoreCase = true) || line.contains("corta", ignoreCase = true) || line.contains("fallo", ignoreCase = true) -> EnduPalette.Danger
                                        line.contains("aceptado", ignoreCase = true) || line.contains("iniciado", ignoreCase = true) || line.contains("conectado", ignoreCase = true) -> EnduPalette.Success
                                        line.contains("knock", ignoreCase = true) || line.contains("reconocido", ignoreCase = true) || line.contains("bitrate", ignoreCase = true) -> EnduPalette.Accent
                                        else -> EnduPalette.TextSecondary
                                    },
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showLogsDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.SurfaceHigh)
                ) {
                    Text("Cerrar", color = EnduPalette.TextPrimary)
                }
            },
            containerColor = EnduPalette.Surface
        )
    }

    // ==========================================
    // DIÁLOGO PARA INTRODUCIR O PEGAR QR
    // ==========================================
    if (showQrInputDialog) {
        AlertDialog(
            onDismissRequest = {
                showQrInputDialog = false
                qrError = null
            },
            title = {
                Text(
                    text = "Código QR de la Pantalla",
                    color = EnduPalette.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Pega el enlace del QR de la pantalla o escribe directamente el código de Cuenta (ej. HJ-064441):",
                        color = EnduPalette.TextMuted,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = qrTextInput,
                        onValueChange = {
                            qrTextInput = it
                            qrError = null
                        },
                        placeholder = { Text("http://www.carbit.com.cn/... o HJ-064441", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = EnduPalette.Accent,
                            unfocusedBorderColor = EnduPalette.Outline
                        )
                    )
                    if (qrError != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(text = qrError!!, color = EnduPalette.Danger, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ok = onSaveQr(qrTextInput.trim())
                        if (ok) {
                            showQrInputDialog = false
                            qrTextInput = ""
                            qrError = null
                        } else {
                            qrError = "El texto no contiene un QR válido de Carbit/EasyConn con SSID y clave"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Accent)
                ) {
                    Text("Guardar QR", color = EnduPalette.OnAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showQrInputDialog = false }) {
                    Text("Cancelar", color = EnduPalette.TextMuted)
                }
            },
            containerColor = EnduPalette.Surface
        )
    }
}

@Composable
private fun AutoZoomTierRow(
    label: String,
    speedText: String,
    zoomLevel: Int,
    canDecSpeed: Boolean,
    canIncSpeed: Boolean,
    showSpeedButtons: Boolean = true,
    onDecSpeed: () -> Unit,
    onIncSpeed: () -> Unit,
    onDecZoom: () -> Unit,
    onIncZoom: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = EnduPalette.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (showSpeedButtons) {
                    CompactStepButton(text = "−", enabled = canDecSpeed, onClick = onDecSpeed)
                }
                Text(
                    text = speedText,
                    color = EnduPalette.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    textAlign = if (showSpeedButtons) TextAlign.Center else TextAlign.Start,
                    modifier = if (showSpeedButtons) Modifier.widthIn(min = 66.dp) else Modifier
                )
                if (showSpeedButtons) {
                    CompactStepButton(text = "+", enabled = canIncSpeed, onClick = onIncSpeed)
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactStepButton(text = "−", enabled = zoomLevel > 10, onClick = onDecZoom)
            Text(
                text = "Z$zoomLevel",
                color = EnduPalette.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 32.dp)
            )
            CompactStepButton(text = "+", enabled = zoomLevel < 18, onClick = onIncZoom)
        }
    }
}

@Composable
private fun TftWaypointsDisplaySwitches(
    config: BikeMapConfig,
    onUpdate: (showWaypoints: Boolean, showLabels: Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "WAYPOINTS EN PANTALLA TFT",
            color = EnduPalette.TextMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Mostrar waypoints en el TFT",
                    color = EnduPalette.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Dibuja tus puntos guardados y los del track GPX sobre el mapa de la moto",
                    color = EnduPalette.TextMuted,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp
                )
            }
            Switch(
                checked = config.showWaypointsOnTft,
                onCheckedChange = { onUpdate(it, config.showWaypointLabelsOnTft) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = EnduPalette.Accent,
                    uncheckedThumbColor = EnduPalette.TextMuted,
                    uncheckedTrackColor = EnduPalette.SurfaceHigh
                )
            )
        }

        if (config.showWaypointsOnTft) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Mostrar nombres de waypoints",
                        color = EnduPalette.TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Switch(
                    checked = config.showWaypointLabelsOnTft,
                    onCheckedChange = { onUpdate(config.showWaypointsOnTft, it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = EnduPalette.Accent,
                        uncheckedThumbColor = EnduPalette.TextMuted,
                        uncheckedTrackColor = EnduPalette.SurfaceHigh
                    )
                )
            }
        }
    }
}

@Composable
private fun TftPhoneNotificationSettings(
    config: BikeMapConfig,
    showSystemAccess: Boolean,
    hasNotificationAccess: Boolean,
    onUpdate: (enabled: Boolean, durationSeconds: Int) -> Unit,
    onOpenAccessSettings: () -> Unit,
    onTestNotification: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = if (showSystemAccess) {
                "NOTIFICACIONES EN PANTALLA TFT"
            } else {
                "AVISOS EN PANTALLA TFT"
            },
            color = EnduPalette.TextMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = "Mostrar notificaciones en el TFT",
                    color = EnduPalette.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (showSystemAccess) {
                        "WhatsApp, llamadas, Telegram, SMS y avisos"
                    } else {
                        "Alertas de grupo, rutas compartidas y avisos de la app"
                    },
                    color = EnduPalette.TextMuted,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp
                )
            }
            Switch(
                checked = config.showPhoneNotificationsOnTft,
                onCheckedChange = { onUpdate(it, config.tftNotificationDurationSeconds) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = EnduPalette.Accent,
                    uncheckedThumbColor = EnduPalette.TextMuted,
                    uncheckedTrackColor = EnduPalette.SurfaceHigh
                )
            )
        }

        if (config.showPhoneNotificationsOnTft) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Duración en pantalla",
                    color = EnduPalette.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(4, 6, 10).forEach { seconds ->
                        val selected = (config.tftNotificationDurationSeconds == seconds)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) EnduPalette.Accent.copy(alpha = 0.25f) else EnduPalette.SurfaceHigh)
                                .border(
                                    1.dp,
                                    if (selected) EnduPalette.Accent else Color.Transparent,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { onUpdate(config.showPhoneNotificationsOnTft, seconds) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "$seconds s",
                                color = if (selected) EnduPalette.Accent else EnduPalette.TextSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (showSystemAccess) {
                if (hasNotificationAccess) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.Success.copy(alpha = 0.14f))
                            .border(1.dp, EnduPalette.Success.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Permiso de lectura de notificaciones activo",
                            color = EnduPalette.Success,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(EnduPalette.SurfaceHigh)
                                .clickable { onTestNotification() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Probar en TFT",
                                color = EnduPalette.TextPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EnduPalette.Warning.copy(alpha = 0.12f))
                            .border(1.dp, EnduPalette.Warning.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Activa el acceso a notificaciones de EnduLink en Android para ver WhatsApp, llamadas y mensajes en el TFT.",
                            color = EnduPalette.TextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 14.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EnduPalette.Accent)
                                    .clickable { onOpenAccessSettings() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Activar permiso",
                                    color = EnduPalette.OnAccent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EnduPalette.SurfaceHigh)
                                    .clickable { onTestNotification() }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Probar en TFT",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.SurfaceHigh)
                            .clickable { onTestNotification() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Probar en TFT",
                            color = EnduPalette.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactStepButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (enabled) EnduPalette.Surface else EnduPalette.Surface.copy(alpha = 0.45f))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Text(
            text = text,
            color = if (enabled) EnduPalette.TextPrimary else EnduPalette.TextMuted.copy(alpha = 0.5f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
