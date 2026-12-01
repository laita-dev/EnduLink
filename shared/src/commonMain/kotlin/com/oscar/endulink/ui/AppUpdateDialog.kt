package com.oscar.endulink.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oscar.endulink.platform.AppReleaseInfo
import com.oscar.endulink.platform.AppUpdateManager
import com.oscar.endulink.platform.PlatformAppUpdater
import com.oscar.endulink.platform.StoreUpdateCheckResult
import com.oscar.endulink.platform.getPlatformName
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class UpdateUiState {
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    ERROR
}

@Composable
fun AppUpdateDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAndroid = remember { getPlatformName().startsWith("Android", ignoreCase = true) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
            modifier = modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { onDismiss() }
                    ) {
                        CloseCrossIcon(color = EnduPalette.TextMuted, size = 14.dp)
                    }
                }

                AppUpdateSectionContent(
                    onInstallStarted = onDismiss,
                    showAcknowledgeButton = true,
                    onAcknowledgeIos = onDismiss
                )

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isAndroid) "EnduLink · Android" else "EnduLink · iOS",
                        color = EnduPalette.TextMuted,
                        fontSize = 10.5.sp
                    )

                    Text(
                        text = "Cerrar",
                        color = EnduPalette.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onDismiss() }
                            .padding(4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AppUpdateSectionCard(
    onUpdateAvailabilityChanged: (Boolean) -> Unit = {},
    onInstallStarted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "ACTUALIZACIONES Y VERSIÓN",
                color = EnduPalette.TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )

            AppUpdateSectionContent(
                onUpdateAvailabilityChanged = onUpdateAvailabilityChanged,
                onInstallStarted = onInstallStarted,
                showAcknowledgeButton = false
            )
        }
    }
}

@Composable
private fun AppUpdateSectionContent(
    onUpdateAvailabilityChanged: (Boolean) -> Unit = {},
    onInstallStarted: () -> Unit = {},
    showAcknowledgeButton: Boolean = false,
    onAcknowledgeIos: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    val currentVersion = remember { PlatformAppUpdater.getAppVersionName() }
    val isTestChannel = remember { PlatformAppUpdater.isTestChannel() || currentVersion.contains("-") }
    val isStoreManaged = remember { PlatformAppUpdater.isStoreManagedDistribution() }
    val isAndroid = remember { getPlatformName().startsWith("Android", ignoreCase = true) }

    if (isStoreManaged) {
        StoreManagedVersionBlock(
            currentVersion = currentVersion,
            isAndroid = isAndroid,
            onUpdateAvailabilityChanged = onUpdateAvailabilityChanged,
            onUpdateStarted = onInstallStarted
        )
        return
    }

    var state by remember { mutableStateOf(UpdateUiState.CHECKING) }
    var releaseInfo by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf(0f) }

    fun checkUpdates() {
        state = UpdateUiState.CHECKING
        errorMessage = null
        coroutineScope.launch {
            val result = AppUpdateManager.checkForUpdate()
            result.onSuccess { info ->
                releaseInfo = info
                onUpdateAvailabilityChanged(info.isNewer)
                state = if (info.isNewer) {
                    UpdateUiState.UPDATE_AVAILABLE
                } else {
                    UpdateUiState.UP_TO_DATE
                }
            }.onFailure { err ->
                errorMessage = err.message ?: "Error al conectar con GitHub"
                state = UpdateUiState.ERROR
            }
        }
    }

    LaunchedEffect(Unit) {
        checkUpdates()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Identidad y versión instalada
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(EnduPalette.Accent.copy(alpha = 0.18f))
            ) {
                MotorcycleSilhouetteIcon(
                    color = EnduPalette.Accent,
                    size = 18.dp
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        isAndroid && isTestChannel -> "EnduLink-test"
                        isAndroid -> "EnduLink"
                        isTestChannel -> "EnduLink-test"
                        else -> "EnduLink"
                    },
                    color = EnduPalette.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Versión instalada: v$currentVersion · ${if (isTestChannel) "Canal pruebas" else "Canal estable"}",
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        when (state) {
            UpdateUiState.CHECKING -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EnduPalette.SurfaceHigh)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = EnduPalette.Accent,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp
                    )
                    Text(
                        text = "Comprobando si hay nuevas versiones...",
                        color = EnduPalette.TextSecondary,
                        fontSize = 12.5.sp
                    )
                }
            }

            UpdateUiState.UP_TO_DATE -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EnduPalette.Success.copy(alpha = 0.12f))
                            .border(1.dp, EnduPalette.Success.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(EnduPalette.Success.copy(alpha = 0.2f))
                        ) {
                            CheckCircleIcon(color = EnduPalette.Success, size = 18.dp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Estás al día",
                                color = EnduPalette.TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tienes la versión más reciente (v$currentVersion).",
                                color = EnduPalette.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    val latestNotes = releaseInfo?.releaseNotes
                    if (!latestNotes.isNullOrBlank()) {
                        ReleaseNotesCard(
                            title = "Cambios en v${releaseInfo?.versionName ?: currentVersion}:",
                            notes = latestNotes
                        )
                    }

                    Button(
                        onClick = { checkUpdates() },
                        colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.SurfaceHigh),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RefreshArrowsIcon(color = EnduPalette.Accent, size = 15.dp)
                            Text(
                                text = "Buscar actualizaciones",
                                color = EnduPalette.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            UpdateUiState.UPDATE_AVAILABLE -> {
                val rel = releaseInfo
                if (rel != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(EnduPalette.Accent.copy(alpha = 0.18f))
                                .border(1.dp, EnduPalette.Accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(EnduPalette.Accent.copy(alpha = 0.22f))
                            ) {
                                DownloadTrayIcon(color = EnduPalette.Accent, size = 16.dp)
                            }
                            Column {
                                Text(
                                    text = "Nueva versión disponible: v${rel.versionName}",
                                    color = EnduPalette.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isAndroid) {
                                        rel.apkSizeMb?.let { "Tamaño APK: $it MB" } ?: "Lista para descargar"
                                    } else {
                                        "Actualización disponible para iOS"
                                    },
                                    color = EnduPalette.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        ReleaseNotesCard(
                            title = "Cambios en v${rel.versionName}:",
                            notes = rel.releaseNotes.ifBlank { "Mejoras de rendimiento y corrección de errores." }
                        )

                        if (isAndroid && rel.apkDownloadUrl != null) {
                            Button(
                                onClick = {
                                    state = UpdateUiState.DOWNLOADING
                                    coroutineScope.launch {
                                        val ok = PlatformAppUpdater.downloadAndInstallApk(rel.apkDownloadUrl) { p ->
                                            downloadProgress = p
                                        }
                                        if (!ok) {
                                            errorMessage = "Error al descargar o abrir el instalador del APK."
                                            state = UpdateUiState.ERROR
                                        } else {
                                            onInstallStarted()
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Success),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DownloadTrayIcon(color = Color.White, size = 16.dp)
                                    Text(
                                        text = "Descargar e Instalar APK",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EnduPalette.SurfaceHigh)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                InfoCircleIcon(
                                    color = EnduPalette.Accent,
                                    size = 16.dp,
                                    modifier = Modifier.padding(top = 1.dp)
                                )
                                Text(
                                    text = "Hay una nueva versión disponible (v${rel.versionName}). Descarga el nuevo IPA desde Releases y renuévalo con Sideloadly o SideStore.",
                                    color = EnduPalette.TextSecondary,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp
                                )
                            }
                            if (showAcknowledgeButton) {
                                Button(
                                    onClick = { onAcknowledgeIos() },
                                    colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Accent),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().height(40.dp)
                                ) {
                                    Text("Entendido", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                        }
                    }
                }
            }

            UpdateUiState.DOWNLOADING -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Descargando actualización...",
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = EnduPalette.Success,
                        trackColor = EnduPalette.SurfaceHigh
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${(downloadProgress * 100).roundToInt()}%",
                        color = EnduPalette.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            UpdateUiState.ERROR -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EnduPalette.SurfaceHigh)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WarningTriangleIcon(color = EnduPalette.Warning, size = 24.dp)
                    Text(
                        text = "No se pudo comprobar",
                        color = EnduPalette.Danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = errorMessage ?: "Comprueba tu conexión a Internet.",
                        color = EnduPalette.TextMuted,
                        fontSize = 11.5.sp
                    )
                    Button(
                        onClick = { checkUpdates() },
                        colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Surface),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RefreshArrowsIcon(color = EnduPalette.Accent, size = 14.dp)
                            Text("Reintentar", color = EnduPalette.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseNotesCard(
    title: String,
    notes: String
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            color = EnduPalette.TextMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 135.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(EnduPalette.SurfaceHigh)
                .padding(10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = notes,
                color = EnduPalette.TextSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun StoreManagedVersionBlock(
    currentVersion: String,
    isAndroid: Boolean,
    onUpdateAvailabilityChanged: (Boolean) -> Unit = {},
    onUpdateStarted: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    val storeName = if (isAndroid) "Google Play" else "App Store"

    var state by remember { mutableStateOf(UpdateUiState.CHECKING) }
    var storeInfo by remember { mutableStateOf<StoreUpdateCheckResult?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var launchingStore by remember { mutableStateOf(false) }

    fun checkStoreUpdates() {
        state = UpdateUiState.CHECKING
        errorMessage = null
        coroutineScope.launch {
            val result = PlatformAppUpdater.checkStoreUpdate()
            result.onSuccess { info ->
                storeInfo = info
                onUpdateAvailabilityChanged(info.isUpdateAvailable)
                state = if (info.isUpdateAvailable) {
                    UpdateUiState.UPDATE_AVAILABLE
                } else {
                    UpdateUiState.UP_TO_DATE
                }
            }.onFailure { err ->
                errorMessage = err.message ?: "No se pudo consultar $storeName."
                state = UpdateUiState.ERROR
            }
        }
    }

    LaunchedEffect(Unit) {
        checkStoreUpdates()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(EnduPalette.Accent.copy(alpha = 0.18f))
            ) {
                MotorcycleSilhouetteIcon(color = EnduPalette.Accent, size = 18.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "EnduLink",
                    color = EnduPalette.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Versión instalada: v$currentVersion · Edición oficial $storeName",
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        when (state) {
            UpdateUiState.CHECKING -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EnduPalette.SurfaceHigh)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = EnduPalette.Accent,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp
                    )
                    Text(
                        text = "Comprobando actualizaciones en $storeName...",
                        color = EnduPalette.TextSecondary,
                        fontSize = 12.5.sp
                    )
                }
            }

            UpdateUiState.UPDATE_AVAILABLE -> {
                val info = storeInfo
                val versionLabel = info?.availableVersionName?.takeIf { it.isNotBlank() }?.let { "v$it" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EnduPalette.Accent.copy(alpha = 0.18f))
                        .border(1.dp, EnduPalette.Accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(EnduPalette.Accent.copy(alpha = 0.22f))
                    ) {
                        DownloadTrayIcon(color = EnduPalette.Accent, size = 16.dp)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (versionLabel != null) {
                                "Nueva versión disponible: $versionLabel"
                            } else {
                                "Nueva versión disponible en $storeName"
                            },
                            color = EnduPalette.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isAndroid && info?.canStartInAppUpdate == true) {
                                "Actualización oficial lista mediante Google Play."
                            } else {
                                "Disponible para actualizar desde $storeName."
                            },
                            color = EnduPalette.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                val notes = info?.releaseNotes
                if (!notes.isNullOrBlank()) {
                    ReleaseNotesCard(
                        title = "Novedades${versionLabel?.let { " en $it" } ?: ""}:",
                        notes = notes
                    )
                }

                Button(
                    enabled = !launchingStore,
                    onClick = {
                        launchingStore = true
                        coroutineScope.launch {
                            val ok = PlatformAppUpdater.startStoreUpdate(info?.storeUrl)
                            launchingStore = false
                            if (ok) {
                                onUpdateStarted()
                            } else {
                                errorMessage = "No se pudo iniciar la actualización en $storeName."
                                state = UpdateUiState.ERROR
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Success),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DownloadTrayIcon(color = Color.White, size = 16.dp)
                        Text(
                            text = if (isAndroid && info?.canStartInAppUpdate == true) {
                                "Actualizar desde Google Play"
                            } else {
                                "Actualizar en $storeName"
                            },
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }

                if (isAndroid && info?.canStartInAppUpdate == true && !info.storeUrl.isNullOrBlank()) {
                    Button(
                        onClick = { PlatformAppUpdater.openExternalUrl(info.storeUrl) },
                        colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.SurfaceHigh),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(38.dp)
                    ) {
                        Text(
                            text = "Abrir ficha en Google Play",
                            color = EnduPalette.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            UpdateUiState.UP_TO_DATE, UpdateUiState.DOWNLOADING -> {
                val info = storeInfo
                val published = info?.isPublishedInStore == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EnduPalette.Success.copy(alpha = 0.12f))
                        .border(1.dp, EnduPalette.Success.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(EnduPalette.Success.copy(alpha = 0.2f))
                    ) {
                        CheckCircleIcon(color = EnduPalette.Success, size = 18.dp)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (published) "Estás al día" else "Actualizaciones por $storeName",
                            color = EnduPalette.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (published) {
                                "Tienes la última versión disponible en $storeName (v$currentVersion)."
                            } else {
                                info?.statusDetail
                                    ?: "Las actualizaciones de esta edición se gestionan de forma segura a través de $storeName."
                            },
                            color = EnduPalette.TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                val latestNotes = info?.releaseNotes
                if (!latestNotes.isNullOrBlank()) {
                    ReleaseNotesCard(
                        title = "Cambios en v${info.availableVersionName ?: currentVersion}:",
                        notes = latestNotes
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { checkStoreUpdates() },
                        colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.SurfaceHigh),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RefreshArrowsIcon(color = EnduPalette.Accent, size = 15.dp)
                            Text(
                                text = "Comprobar",
                                color = EnduPalette.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    val storeUrl = info?.storeUrl
                    if (!storeUrl.isNullOrBlank()) {
                        Button(
                            onClick = {
                                coroutineScope.launch {
                                    PlatformAppUpdater.startStoreUpdate(storeUrl)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.SurfaceHigh),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = "Abrir $storeName",
                                color = EnduPalette.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            UpdateUiState.ERROR -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EnduPalette.SurfaceHigh)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WarningTriangleIcon(color = EnduPalette.Warning, size = 24.dp)
                    Text(
                        text = "No se pudo consultar $storeName",
                        color = EnduPalette.Danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = errorMessage ?: "Comprueba tu conexión a Internet.",
                        color = EnduPalette.TextMuted,
                        fontSize = 11.5.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { checkStoreUpdates() },
                            colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Surface),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                RefreshArrowsIcon(color = EnduPalette.Accent, size = 14.dp)
                                Text("Reintentar", color = EnduPalette.TextPrimary, fontSize = 12.sp)
                            }
                        }
                        if (isAndroid) {
                            Button(
                                onClick = {
                                    coroutineScope.launch {
                                        PlatformAppUpdater.startStoreUpdate(null)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Surface),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Abrir $storeName", color = EnduPalette.Accent, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
