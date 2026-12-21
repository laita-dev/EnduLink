package com.oscar.endulink.ui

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oscar.endulink.tiles.MapBoundingBox
import com.oscar.endulink.tiles.MapLayer
import com.oscar.endulink.tiles.OfflineDownloadProgress
import com.oscar.endulink.tiles.OfflinePackageSpec
import com.oscar.endulink.tiles.OfflineRegionPreset
import com.oscar.endulink.tiles.TileMath
import com.oscar.endulink.trail.offline.OfflineRoutingDownloadProgress
import com.oscar.endulink.trail.offline.OfflineRoutingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class OfflineSheetTab {
    DOWNLOAD,
    MANAGE
}

/**
 * Pantalla completa del gestor de Mapas Offline para EnduLink / motillOS.
 * Todos los controles (pestañas, capa, zoom, categorías, buscador y lista) viven dentro
 * de una única LazyColumn para que funcione igual de fluida tanto en vertical como en horizontal.
 */
@Composable
fun OfflineMapsSheet(
    selectedLayer: MapLayer,
    onSelectLayer: (MapLayer) -> Unit,
    downloadedPackages: Set<String>,
    progress: OfflineDownloadProgress,
    onDownloadRegion: (OfflineRegionPreset, MapLayer, Int?) -> Unit,
    onRemovePackage: (String) -> Unit,
    onClearLayerCache: (MapLayer) -> Unit,
    getCacheSizeBytes: (MapLayer?) -> Long,
    onCancelDownload: () -> Unit,
    onClearCache: () -> Unit,
    onClose: () -> Unit,
    downloadedRoutingSegments: Set<String> = emptySet(),
    routingProgress: OfflineRoutingDownloadProgress = OfflineRoutingDownloadProgress(),
    onDownloadRoutingForPreset: (OfflineRegionPreset) -> Unit = {},
    onCancelRoutingDownload: () -> Unit = {},
    onDeleteRoutingSegment: (String) -> Unit = {},
    onClearRoutingSegments: () -> Unit = {},
    getRoutingSegmentSizeBytes: (String) -> Long = { 0L },
    getRoutingTotalSizeBytes: () -> Long = { 0L },
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(OfflineSheetTab.DOWNLOAD) }
    var offlineTargetLayer by remember {
        mutableStateOf(
            if (selectedLayer.supportsOfflineDownload) selectedLayer else MapLayer.OSMAND
        )
    }
    var selectedCategory by remember { mutableStateOf("Comunidades España") }
    var selectedMaxZoomOverride by remember { mutableStateOf<Int?>(null) }
    var filterQuery by remember { mutableStateOf("") }
    var storageRevision by remember { mutableStateOf(0) }

    var totalBytes by remember { mutableStateOf(0L) }
    var routingTotalBytes by remember { mutableStateOf(0L) }
    var layerStorage by remember { mutableStateOf<List<Triple<MapLayer, Int, Long>>>(emptyList()) }
    var isScanningStorage by remember { mutableStateOf(false) }

    val parsedDownloadedItems = remember(downloadedPackages) {
        downloadedPackages.mapNotNull { key ->
            MapLayer.parseOfflinePackageSpec(key)?.let { spec -> key to spec }
        }.sortedWith(compareBy({ it.second.preset.name }, { it.second.layer.shortBadge }))
    }

    // Cálculo de caché en disco fuera del hilo de UI y solo cuando cambia la pestaña, descarga terminada o limpieza
    LaunchedEffect(
        activeTab,
        downloadedPackages,
        downloadedRoutingSegments,
        progress.isDownloading,
        routingProgress.isDownloading,
        storageRevision
    ) {
        isScanningStorage = true
        val needPerLayer = (activeTab == OfflineSheetTab.MANAGE)
        val (computedTotal, computedRouting, computedPerLayer) = withContext(Dispatchers.Default) {
            val tot = getCacheSizeBytes(null)
            val rTot = getRoutingTotalSizeBytes()
            val perLayer = if (needPerLayer) {
                MapLayer.entries.mapNotNull { lay ->
                    val size = getCacheSizeBytes(lay)
                    val count = parsedDownloadedItems.count { it.second.layer == lay }
                    if (size > 0L || count > 0) Triple(lay, count, size) else null
                }
            } else {
                emptyList()
            }
            Triple(tot, rTot, perLayer)
        }
        totalBytes = computedTotal
        routingTotalBytes = computedRouting
        if (needPerLayer) {
            layerStorage = computedPerLayer
        }
        isScanningStorage = false
    }

    val downloadedPackageByPresetLayer = remember(parsedDownloadedItems) {
        buildMap {
            for ((key, spec) in parsedDownloadedItems) {
                put(spec.preset.id to spec.layer, key to spec)
            }
        }
    }

    val categories = remember { listOf("Comunidades España", "Países", "Zonas Trail", "Todas") }

    val filteredPresets = remember(selectedCategory, filterQuery) {
        OfflineRegionPreset.catalog.filter { preset ->
            val matchesCategory = (selectedCategory == "Todas" || preset.category == selectedCategory)
            val matchesQuery = filterQuery.isBlank() ||
                preset.name.contains(filterQuery, ignoreCase = true) ||
                preset.subtitle.contains(filterQuery, ignoreCase = true)
            matchesCategory && matchesQuery
        }
    }

    Surface(
        color = EnduPalette.Background,
        modifier = modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Barra superior fija y compacta (compatible con vertical y horizontal)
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

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Mapas Offline",
                        color = EnduPalette.TextPrimary,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val combinedBytes = totalBytes + routingTotalBytes
                    val sizeText = if (isScanningStorage && combinedBytes == 0L) "calculando..." else "${formatBytesCompact(combinedBytes)} ocupados"
                    val summaryPrefix = if (downloadedRoutingSegments.isNotEmpty()) {
                        "${downloadedPackages.size} zonas · ${downloadedRoutingSegments.size} rutas"
                    } else {
                        "${downloadedPackages.size} zonas"
                    }
                    Text(
                        text = "$summaryPrefix · $sizeText",
                        color = if (downloadedPackages.isNotEmpty() || downloadedRoutingSegments.isNotEmpty()) EnduPalette.Success else EnduPalette.TextMuted,
                        fontSize = 11.sp
                    )
                }

                // Espaciador equilibrado a la derecha para centrar el título
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(EnduPalette.Accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    DownloadTrayIcon(color = EnduPalette.Accent, size = 17.dp)
                }
            }

            HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.5f))

            // 2. Contenido completo desplazable en una sola LazyColumn (vertical y horizontal)
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Selector de pestañas: Descargar vs Descargados
                    item(key = "offline_tabs") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(EnduPalette.Surface)
                                .border(0.5.dp, EnduPalette.Outline, RoundedCornerShape(10.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OfflineTabButton(
                                label = "Descargar zonas",
                                isSelected = (activeTab == OfflineSheetTab.DOWNLOAD),
                                badge = null,
                                onClick = { activeTab = OfflineSheetTab.DOWNLOAD },
                                modifier = Modifier.weight(1f)
                            )
                            OfflineTabButton(
                                label = "Descargados",
                                isSelected = (activeTab == OfflineSheetTab.MANAGE),
                                badge = "${downloadedPackages.size + downloadedRoutingSegments.size}",
                                onClick = { activeTab = OfflineSheetTab.MANAGE },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Tarjeta de descarga en curso (visible en ambas pestañas)
                    if (progress.isDownloading) {
                        item(key = "download_progress") {
                            OfflineProgressCard(
                                progress = progress,
                                onCancelDownload = onCancelDownload
                            )
                        }
                    }

                    if (routingProgress.isDownloading) {
                        item(key = "routing_download_progress") {
                            OfflineRoutingProgressCard(
                                progress = routingProgress,
                                onCancelDownload = onCancelRoutingDownload
                            )
                        }
                    }

                    if (activeTab == OfflineSheetTab.DOWNLOAD) {
                        // Controles de capa, zoom, categorías y buscador (desplazables en horizontal)
                        item(key = "download_controls") {
                            OfflineDownloadControlsCard(
                                offlineTargetLayer = offlineTargetLayer,
                                selectedMaxZoomOverride = selectedMaxZoomOverride,
                                categories = categories,
                                selectedCategory = selectedCategory,
                                filterQuery = filterQuery,
                                onSelectTargetLayer = { lay ->
                                    offlineTargetLayer = lay
                                    onSelectLayer(lay)
                                },
                                onSelectMaxZoom = { selectedMaxZoomOverride = it },
                                onSelectCategory = { selectedCategory = it },
                                onFilterQueryChange = { filterQuery = it }
                            )
                        }

                        if (filteredPresets.isEmpty()) {
                            item(key = "empty_search") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No se encontraron regiones con '$filterQuery'",
                                        color = EnduPalette.TextMuted,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        } else {
                            items(filteredPresets, key = { it.id }) { preset ->
                                val existingEntry = downloadedPackageByPresetLayer[preset.id to offlineTargetLayer]
                                val requiredRoutingSegs = remember(preset.id) {
                                    OfflineRoutingStore.segmentsForPreset(preset)
                                }
                                val hasRoutingCoverage = requiredRoutingSegs.isNotEmpty() &&
                                    requiredRoutingSegs.all { it in downloadedRoutingSegments }
                                OfflinePresetRow(
                                    preset = preset,
                                    offlineTargetLayer = offlineTargetLayer,
                                    selectedMaxZoomOverride = selectedMaxZoomOverride,
                                    existingEntry = existingEntry,
                                    hasRoutingCoverage = hasRoutingCoverage,
                                    routingSegmentCount = requiredRoutingSegs.size,
                                    isRoutingDownloading = routingProgress.isDownloading && routingProgress.label == preset.name,
                                    progress = progress,
                                    onDownload = { effMaxZ -> onDownloadRegion(preset, offlineTargetLayer, effMaxZ) },
                                    onDownloadRouting = { onDownloadRoutingForPreset(preset) },
                                    onCancelDownload = onCancelDownload,
                                    onRemove = { key ->
                                        onRemovePackage(key)
                                        storageRevision++
                                    }
                                )
                            }
                        }
                    } else {
                        // Pestaña 2: Administrar mapas descargados
                        item(key = "storage_summary") {
                            OfflineStorageSummaryCard(
                                isScanningStorage = isScanningStorage,
                                totalBytes = totalBytes,
                                downloadedCount = downloadedPackages.size,
                                layerStorage = layerStorage,
                                onClearCache = {
                                    onClearCache()
                                    storageRevision++
                                },
                                onClearLayerCache = { lay ->
                                    onClearLayerCache(lay)
                                    storageRevision++
                                }
                            )
                        }

                        // Tarjeta de datos de enrutado offline (.rd5)
                        item(key = "routing_storage_card") {
                            OfflineRoutingStorageCard(
                                segments = downloadedRoutingSegments.sorted(),
                                totalBytes = routingTotalBytes,
                                getSegmentSizeBytes = getRoutingSegmentSizeBytes,
                                onDeleteSegment = { seg ->
                                    onDeleteRoutingSegment(seg)
                                    storageRevision++
                                },
                                onClearAll = {
                                    onClearRoutingSegments()
                                    storageRevision++
                                }
                            )
                        }

                        if (parsedDownloadedItems.isEmpty()) {
                            item(key = "empty_downloaded") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    DownloadTrayIcon(color = EnduPalette.TextMuted, size = 30.dp)
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "No tienes zonas descargadas",
                                        color = EnduPalette.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Descarga una comunidad, país o zona trail para navegar sin cobertura.",
                                        color = EnduPalette.TextMuted,
                                        fontSize = 11.5.sp
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = { activeTab = OfflineSheetTab.DOWNLOAD },
                                        colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Accent),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Explorar zonas para descargar", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else {
                            items(parsedDownloadedItems, key = { it.first }) { (packageKey, spec) ->
                                OfflineDownloadedPackageRow(
                                    packageKey = packageKey,
                                    spec = spec,
                                    progress = progress,
                                    onRefresh = { onDownloadRegion(spec.preset, spec.layer, spec.maxZoom) },
                                    onCancelDownload = onCancelDownload,
                                    onRemove = {
                                        onRemovePackage(packageKey)
                                        storageRevision++
                                    }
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
private fun OfflineProgressCard(
    progress: OfflineDownloadProgress,
    onCancelDownload: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EnduPalette.Accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Descargando ${progress.label}...",
                    color = EnduPalette.Accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Cancelar",
                    color = EnduPalette.Danger,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { onCancelDownload() }
                        .padding(4.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            val pct = if (progress.total > 0) progress.completed.toFloat() / progress.total.toFloat() else 0f
            LinearProgressIndicator(
                progress = { pct },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = EnduPalette.Accent,
                trackColor = EnduPalette.Outline
            )
            Spacer(modifier = Modifier.height(4.dp))
            val totalText = if (progress.total > 0) "${progress.completed} / ${progress.total} teselas (${(pct * 100).toInt()}%)" else "Preparando teselas..."
            Text(
                text = totalText,
                color = EnduPalette.TextSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun OfflineDownloadControlsCard(
    offlineTargetLayer: MapLayer,
    selectedMaxZoomOverride: Int?,
    categories: List<String>,
    selectedCategory: String,
    filterQuery: String,
    onSelectTargetLayer: (MapLayer) -> Unit,
    onSelectMaxZoom: (Int?) -> Unit,
    onSelectCategory: (String) -> Unit,
    onFilterQueryChange: (String) -> Unit
) {
    val row1Layers = remember {
        listOf(
            Triple(MapLayer.OSMAND, "OsmAnd", "Pistas y curvas"),
            Triple(MapLayer.TRAIL_OSM, "Trail OSM", "Caminos y relieve"),
            Triple(MapLayer.IGN_TOPO, "IGN Topo", "MTN25 España")
        )
    }
    val row2Layers = remember {
        listOf(
            Triple(MapLayer.ESRI_STREET, "Esri Street", "Vial clásico"),
            Triple(MapLayer.SATELITE_PURO, "Satélite puro", "Ortofoto Esri"),
            Triple(MapLayer.SATELITE_HIBRIDO, "Sat + calles", "Híbrido")
        )
    }
    val zoomOptions = remember { listOf<Int?>(null, 11, 12, 13, 14, 15, 16) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cartografía a descargar",
                    color = EnduPalette.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = offlineTargetLayer.shortBadge,
                    color = EnduPalette.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(row1Layers, row2Layers).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for ((lay, title, sub) in rowItems) {
                            val isSel = (offlineTargetLayer == lay)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSel) EnduPalette.Accent.copy(alpha = 0.20f) else EnduPalette.SurfaceHigh)
                                    .border(
                                        width = if (isSel) 1.5.dp else 0.5.dp,
                                        color = if (isSel) EnduPalette.Accent else EnduPalette.Outline,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onSelectTargetLayer(lay) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Column {
                                    Text(
                                        text = title,
                                        color = if (isSel) EnduPalette.Accent else EnduPalette.TextPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = sub,
                                        color = EnduPalette.TextMuted,
                                        fontSize = 9.5.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Selector de detalle / zoom máximo a descargar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Nivel de zoom máximo",
                    color = EnduPalette.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = selectedMaxZoomOverride?.let { "Hasta Z$it (máx. capa Z${offlineTargetLayer.maxNativeZoom})" }
                        ?: "Estándar por región",
                    color = EnduPalette.TextMuted,
                    fontSize = 10.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                zoomOptions.forEach { zOpt ->
                    val isSel = (selectedMaxZoomOverride == zOpt)
                    val isSupported = zOpt == null || zOpt <= offlineTargetLayer.maxNativeZoom
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    !isSupported -> EnduPalette.SurfaceHigh.copy(alpha = 0.45f)
                                    isSel -> EnduPalette.Accent
                                    else -> EnduPalette.SurfaceHigh
                                }
                            )
                            .border(
                                width = if (isSel) 1.dp else 0.5.dp,
                                color = if (isSel) EnduPalette.Accent else EnduPalette.Outline,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable(enabled = isSupported) { onSelectMaxZoom(zOpt) }
                            .padding(vertical = 6.dp)
                    ) {
                        Text(
                            text = zOpt?.let { "Z$it" } ?: "Auto",
                            color = when {
                                !isSupported -> EnduPalette.TextMuted.copy(alpha = 0.45f)
                                isSel -> Color.White
                                else -> EnduPalette.TextSecondary
                            },
                            fontSize = 11.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // Selector de Categorías
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    val isSelected = (selectedCategory == cat)
                    val label = when (cat) {
                        "Comunidades España" -> "Comunidades (${OfflineRegionPreset.catalog.count { it.category == cat }})"
                        "Países" -> "Países"
                        "Zonas Trail" -> "Zonas Trail"
                        else -> "Todas (${OfflineRegionPreset.catalog.size})"
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) EnduPalette.Accent else EnduPalette.SurfaceHigh)
                            .clickable { onSelectCategory(cat) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color.White else EnduPalette.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // Buscador de regiones
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(EnduPalette.SurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SearchLensIcon(color = EnduPalette.TextMuted, size = 14.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicTextField(
                        value = filterQuery,
                        onValueChange = onFilterQueryChange,
                        textStyle = TextStyle(color = EnduPalette.TextPrimary, fontSize = 12.sp),
                        cursorBrush = SolidColor(EnduPalette.Accent),
                        modifier = Modifier.weight(1f),
                        decorationBox = { innerTextField ->
                            if (filterQuery.isEmpty()) {
                                Text(
                                    text = "Buscar región (ej. Valencia, Pirineos, Portugal...)",
                                    color = EnduPalette.TextMuted,
                                    fontSize = 11.5.sp
                                )
                            }
                            innerTextField()
                        }
                    )
                    if (filterQuery.isNotEmpty()) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { onFilterQueryChange("") }
                        ) {
                            CloseCrossIcon(color = EnduPalette.TextMuted, size = 11.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflinePresetRow(
    preset: OfflineRegionPreset,
    offlineTargetLayer: MapLayer,
    selectedMaxZoomOverride: Int?,
    existingEntry: Pair<String, OfflinePackageSpec>?,
    hasRoutingCoverage: Boolean,
    routingSegmentCount: Int,
    isRoutingDownloading: Boolean,
    progress: OfflineDownloadProgress,
    onDownload: (Int) -> Unit,
    onDownloadRouting: () -> Unit,
    onCancelDownload: () -> Unit,
    onRemove: (String) -> Unit
) {
    val isDownloaded = existingEntry != null
    val effMaxZ = minOf(
        maxOf(selectedMaxZoomOverride ?: preset.maxZoom, preset.minZoom),
        offlineTargetLayer.maxNativeZoom
    )
    val expectedPrefix = "${preset.id}_${offlineTargetLayer.raw}@"
    val isThisDownloading = progress.isDownloading && progress.packageKey?.startsWith(expectedPrefix) == true
    val pct = if (progress.total > 0) (progress.completed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) else 0f

    val estimate = remember(preset.id, offlineTargetLayer, effMaxZ) {
        val bbox = MapBoundingBox(preset.minLat, preset.maxLat, preset.minLon, preset.maxLon)
        val tiles = TileMath.countBoundingBoxTilesLong(
            bbox = bbox,
            minZ = preset.minZoom,
            maxZ = effMaxZ,
            maxNativeZ = offlineTargetLayer.maxNativeZoom
        )
        tiles to (tiles * offlineTargetLayer.estimatedTileBytes)
    }
    val estTiles = estimate.first
    val estBytes = estimate.second

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EnduPalette.Surface)
            .border(
                width = when {
                    isThisDownloading -> 1.5.dp
                    isDownloaded -> 1.dp
                    else -> 0.5.dp
                },
                color = when {
                    isThisDownloading -> EnduPalette.Accent
                    isDownloaded -> EnduPalette.Success.copy(alpha = 0.65f)
                    else -> EnduPalette.Outline
                },
                shape = RoundedCornerShape(10.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = preset.name,
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isDownloaded && !isThisDownloading) {
                        CheckCircleIcon(color = EnduPalette.Success, size = 14.dp)
                    }
                }
                Text(
                    text = "Z${preset.minZoom}–Z$effMaxZ · ~${formatTileCountCompact(estTiles)} teselas · ~${formatBytesCompact(estBytes)}",
                    color = EnduPalette.AccentBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                val routingStatusText = when {
                    isRoutingDownloading -> "Descargando rutas offline..."
                    hasRoutingCoverage -> "Rutas offline listas ($routingSegmentCount seg.)"
                    else -> "Sin datos de rutas offline"
                }
                Text(
                    text = if (existingEntry != null) {
                        "Guardado hasta Z${existingEntry.second.maxZoom} · $routingStatusText"
                    } else {
                        "${preset.category} · $routingStatusText"
                    },
                    color = if (hasRoutingCoverage) EnduPalette.Success else EnduPalette.TextMuted,
                    fontSize = 10.sp
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isThisDownloading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.Accent.copy(alpha = 0.18f))
                            .border(1.dp, EnduPalette.Accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = if (progress.total > 0) "${(pct * 100).toInt()}%" else "Preparando...",
                            color = EnduPalette.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.Danger.copy(alpha = 0.16f))
                            .clickable { onCancelDownload() }
                    ) {
                        CloseCrossIcon(color = EnduPalette.Danger, size = 12.dp)
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { onDownload(effMaxZ) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDownloaded) EnduPalette.SurfaceHigh else EnduPalette.Accent
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isDownloaded) {
                                RefreshArrowsIcon(color = EnduPalette.TextPrimary, size = 12.dp)
                            } else {
                                DownloadTrayIcon(
                                    color = Color.White,
                                    size = 12.dp
                                )
                            }
                            Text(
                                text = if (isDownloaded) "Actualizar" else "Descargar",
                                color = if (isDownloaded) EnduPalette.TextPrimary else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!hasRoutingCoverage && !isRoutingDownloading && existingEntry != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(EnduPalette.Accent.copy(alpha = 0.16f))
                                .border(0.8.dp, EnduPalette.Accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .clickable { onDownloadRouting() }
                                .padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = "+ Rutas",
                                color = EnduPalette.Accent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (existingEntry != null) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(EnduPalette.Danger.copy(alpha = 0.12f))
                                .clickable { onRemove(existingEntry.first) },
                            contentAlignment = Alignment.Center
                        ) {
                            TrashDeleteIcon(color = EnduPalette.Danger, size = 14.dp)
                        }
                    }
                }
            }
        }

        if (isThisDownloading) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = EnduPalette.Accent,
                    trackColor = EnduPalette.Outline
                )
                Text(
                    text = if (progress.total > 0) {
                        "Descargando · ${progress.completed} / ${progress.total} teselas (${(pct * 100).toInt()}%)"
                    } else {
                        "Preparando descarga de teselas..."
                    },
                    color = EnduPalette.Accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun OfflineStorageSummaryCard(
    isScanningStorage: Boolean,
    totalBytes: Long,
    downloadedCount: Int,
    layerStorage: List<Triple<MapLayer, Int, Long>>,
    onClearCache: () -> Unit,
    onClearLayerCache: (MapLayer) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(EnduPalette.Surface)
            .border(0.5.dp, EnduPalette.Outline, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val usedStr = if (isScanningStorage && totalBytes == 0L) "calculando..." else formatBytesCompact(totalBytes)
            Text(
                text = "Espacio usado: $usedStr",
                color = EnduPalette.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold
            )
            if (totalBytes > 0L || downloadedCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(EnduPalette.Danger.copy(alpha = 0.14f))
                        .clickable { onClearCache() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    TrashDeleteIcon(color = EnduPalette.Danger, size = 12.dp)
                    Text(
                        text = "Vaciar todo",
                        color = EnduPalette.Danger,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (layerStorage.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                layerStorage.forEach { (lay, count, size) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.SurfaceHigh)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${lay.shortBadge}: ${formatBytesCompact(size)}" + if (count > 0) " ($count)" else "",
                            color = EnduPalette.TextSecondary,
                            fontSize = 10.5.sp
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onClearLayerCache(lay) }
                        ) {
                            CloseCrossIcon(color = EnduPalette.TextMuted, size = 10.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineDownloadedPackageRow(
    packageKey: String,
    spec: OfflinePackageSpec,
    progress: OfflineDownloadProgress,
    onRefresh: () -> Unit,
    onCancelDownload: () -> Unit,
    onRemove: () -> Unit
) {
    val isThisDownloading = progress.isDownloading && progress.packageKey == packageKey
    val pct = if (progress.total > 0) (progress.completed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) else 0f
    val estBytes = remember(packageKey) {
        val bbox = MapBoundingBox(spec.preset.minLat, spec.preset.maxLat, spec.preset.minLon, spec.preset.maxLon)
        val tiles = TileMath.countBoundingBoxTilesLong(bbox, spec.preset.minZoom, spec.maxZoom, spec.layer.maxNativeZoom)
        tiles * spec.layer.estimatedTileBytes
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EnduPalette.Surface)
            .border(
                width = if (isThisDownloading) 1.5.dp else 0.8.dp,
                color = if (isThisDownloading) EnduPalette.Accent else EnduPalette.Success.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CheckCircleIcon(color = EnduPalette.Success, size = 14.dp)
                    Text(
                        text = spec.preset.name,
                        color = EnduPalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(EnduPalette.Accent.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = spec.layer.shortBadge,
                            color = EnduPalette.Accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Z${spec.preset.minZoom}–Z${spec.maxZoom} · ~${formatBytesCompact(estBytes)} · ${spec.preset.category}",
                        color = EnduPalette.TextMuted,
                        fontSize = 10.5.sp
                    )
                }
            }

            if (isThisDownloading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.Accent.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = if (progress.total > 0) "${(pct * 100).toInt()}%" else "...",
                            color = EnduPalette.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.Danger.copy(alpha = 0.16f))
                            .clickable { onCancelDownload() }
                    ) {
                        CloseCrossIcon(color = EnduPalette.Danger, size = 12.dp)
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.SurfaceHigh)
                            .clickable { onRefresh() }
                    ) {
                        RefreshArrowsIcon(color = EnduPalette.Accent, size = 14.dp)
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.Danger.copy(alpha = 0.14f))
                            .clickable { onRemove() }
                    ) {
                        TrashDeleteIcon(color = EnduPalette.Danger, size = 14.dp)
                    }
                }
            }
        }

        if (isThisDownloading) {
            LinearProgressIndicator(
                progress = { pct },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                color = EnduPalette.Accent,
                trackColor = EnduPalette.Outline
            )
        }
    }
}

@Composable
private fun OfflineRoutingProgressCard(
    progress: OfflineRoutingDownloadProgress,
    onCancelDownload: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = EnduPalette.Surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EnduPalette.Success.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Rutas offline (${progress.segmentIndex}/${progress.totalSegments}): ${progress.currentSegment}",
                    color = EnduPalette.Success,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Cancelar",
                    color = EnduPalette.Danger,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { onCancelDownload() }
                        .padding(4.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (progress.totalBytes > 0L) {
                val pct = (progress.downloadedBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = EnduPalette.Success,
                    trackColor = EnduPalette.Outline
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${formatBytesCompact(progress.downloadedBytes)} / ${formatBytesCompact(progress.totalBytes)} (${(pct * 100).toInt()}%) · ${progress.label}",
                    color = EnduPalette.TextSecondary,
                    fontSize = 10.5.sp
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = EnduPalette.Success,
                    trackColor = EnduPalette.Outline
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Conectando con servidor de rutas BRouter...",
                    color = EnduPalette.TextSecondary,
                    fontSize = 10.5.sp
                )
            }
        }
    }
}

@Composable
private fun OfflineRoutingStorageCard(
    segments: List<String>,
    totalBytes: Long,
    getSegmentSizeBytes: (String) -> Long,
    onDeleteSegment: (String) -> Unit,
    onClearAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(EnduPalette.Surface)
            .border(0.5.dp, EnduPalette.Outline, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Datos de rutas offline (${segments.size})",
                    color = EnduPalette.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (segments.isEmpty()) {
                        "Sin segmentos descargados · Sin cobertura los enlaces serán en línea recta"
                    } else {
                        "Carreteras, pistas y senderos · ${formatBytesCompact(totalBytes)}"
                    },
                    color = if (segments.isEmpty()) EnduPalette.TextMuted else EnduPalette.Success,
                    fontSize = 10.5.sp
                )
            }
            if (segments.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(EnduPalette.Danger.copy(alpha = 0.14f))
                        .clickable { onClearAll() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    TrashDeleteIcon(color = EnduPalette.Danger, size = 12.dp)
                    Text(
                        text = "Borrar",
                        color = EnduPalette.Danger,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        if (segments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                segments.forEach { seg ->
                    val sz = remember(seg, totalBytes) { getSegmentSizeBytes(seg) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.SurfaceHigh)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${seg.removeSuffix(".rd5")}: ${formatBytesCompact(sz)}",
                            color = EnduPalette.TextSecondary,
                            fontSize = 10.5.sp
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onDeleteSegment(seg) }
                        ) {
                            CloseCrossIcon(color = EnduPalette.TextMuted, size = 10.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineTabButton(
    label: String,
    isSelected: Boolean,
    badge: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) EnduPalette.Accent else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (isSelected) Color.White else EnduPalette.TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
        )
        if (badge != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isSelected) Color.White.copy(alpha = 0.22f) else EnduPalette.SurfaceHigh)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    color = if (isSelected) Color.White else EnduPalette.TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun formatTileCountCompact(count: Long): String {
    return when {
        count >= 1_000_000L -> "${((count / 100_000.0).roundToInt() / 10.0)}M"
        count >= 10_000L -> "${(count / 1000.0).roundToInt()}k"
        count >= 1_000L -> "${((count / 100.0).roundToInt() / 10.0)}k"
        else -> "$count"
    }
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) {
        return "${((gb * 10.0).roundToInt() / 10.0)} GB"
    }
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 100.0) {
        "${mb.roundToInt()} MB"
    } else if (mb >= 0.1) {
        "${(mb * 10.0).roundToInt() / 10.0} MB"
    } else {
        val kb = (bytes / 1024.0).roundToInt().coerceAtLeast(1)
        "$kb KB"
    }
}
