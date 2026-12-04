package com.oscar.endulink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oscar.endulink.trail.GPXRoute
import com.oscar.endulink.trail.GPXWaypoint
import com.oscar.endulink.trail.GeoCoord
import com.oscar.endulink.trail.RouteTerrainProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PlaceSearchSheet(
    riderCoord: GeoCoord?,
    routes: List<GPXRoute> = emptyList(),
    waypoints: List<GPXWaypoint> = emptyList(),
    title: String = "Buscar destino",
    hasActiveRoute: Boolean = false,
    isSearchingForStop: Boolean = false,
    selectedProfile: RouteTerrainProfile = RouteTerrainProfile.ROAD_FAST,
    showTerrainSelector: Boolean = true,
    onSelectProfile: (RouteTerrainProfile) -> Unit = {},
    onOpenRouteGenerator: () -> Unit = {},
    onSelectDestination: (SearchResultItem) -> Unit,
    onAddIntermediateStop: (SearchResultItem) -> Unit = {},
    onPickOnMap: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResultItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var searchJob by remember { mutableStateOf<Job?>(null) }

    // Auto-focus al abrir
    LaunchedEffect(Unit) {
        delay(100)
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {}
    }

    // Búsqueda reactiva con debounce ágil de 200 ms conforme el usuario escribe
    LaunchedEffect(query) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            isLoading = false
            errorMessage = null
            return@LaunchedEffect
        }
        searchJob = scope.launch {
            delay(200) // Debounce ágil para tecleo fluido
            isLoading = true
            errorMessage = null
            val list = PlaceSearchEngine.autocomplete(
                query = q,
                near = riderCoord,
                routes = routes,
                waypoints = waypoints
            )
            isLoading = false
            results = list
            if (list.isEmpty()) {
                errorMessage = "No se encontraron resultados cercanos para «$q»"
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = EnduPalette.Background
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Barra superior con título y botón Cerrar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = EnduPalette.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(EnduPalette.SurfaceHigh)
                            .clickable { onClose() }
                    ) {
                        CloseCrossIcon(color = EnduPalette.TextPrimary, size = 13.dp)
                    }
                }

                // Cuadro de texto de búsqueda en la parte SUPERIOR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(EnduPalette.Surface)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchLensIcon(color = EnduPalette.TextSecondary, size = 16.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = "Pueblo, calle, puerto o coord...",
                            color = EnduPalette.TextMuted,
                            fontSize = 14.sp
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        val parsed = PlaceSearchEngine.parseCoordinateInput(query)
                        if (parsed != null) {
                            if (isSearchingForStop) {
                                onAddIntermediateStop(parsed)
                            } else {
                                onSelectDestination(parsed)
                            }
                            onClose()
                        }
                    }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = EnduPalette.TextPrimary,
                        unfocusedTextColor = EnduPalette.TextPrimary
                    ),
                    modifier = Modifier.weight(1f).focusRequester(focusRequester)
                )

                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = EnduPalette.Accent,
                        strokeWidth = 2.dp
                    )
                } else if (query.isNotEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clickable { query = "" }
                            .padding(6.dp)
                    ) {
                        CloseCrossIcon(color = EnduPalette.TextMuted, size = 13.dp)
                    }
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage!!,
                    color = EnduPalette.TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (showTerrainSelector && !isSearchingForStop) {
                Text(
                    text = "Perfil de ruta",
                    color = EnduPalette.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                TerrainProfileSelectorRow(
                    selectedProfile = selectedProfile,
                    onSelectProfile = onSelectProfile,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            // Botón destacado para seleccionar directamente en el mapa
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(EnduPalette.SurfaceHigh)
                    .border(1.dp, EnduPalette.Accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .clickable {
                        onPickOnMap()
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MapPinTargetIcon(color = EnduPalette.Accent, size = 16.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Seleccionar ubicación en el mapa",
                    color = EnduPalette.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            if (showTerrainSelector && !isSearchingForStop) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(EnduPalette.Surface)
                        .border(1.dp, EnduPalette.Outline, RoundedCornerShape(12.dp))
                        .clickable { onOpenRouteGenerator() }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LoopRouteIcon(color = EnduPalette.Accent, size = 16.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Generador de rutas",
                            color = EnduPalette.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Ruta A→B o bucle Trail/Enduro",
                            color = EnduPalette.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Lista de resultados filtrados y ordenados por cercanía
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(EnduPalette.Surface)
                            .clickable {
                                if (isSearchingForStop) {
                                    onAddIntermediateStop(item)
                                    onClose()
                                } else if (!hasActiveRoute) {
                                    onSelectDestination(item)
                                    onClose()
                                }
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QuickPinIcon(color = EnduPalette.TextSecondary, size = 16.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = EnduPalette.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                text = item.subtitle,
                                color = EnduPalette.TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }

                        if (item.distanceKm != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${(item.distanceKm * 10.0).roundToInt() / 10.0} km",
                                color = EnduPalette.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Si ya hay una ruta o track activo y no venimos de pulsar "Añadir parada",
                        // ofrecemos explícitamente elegir entre parada intermedia o nuevo destino.
                        if (hasActiveRoute && !isSearchingForStop) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF00D4FF).copy(alpha = 0.2f))
                                    .border(1.dp, Color(0xFF00D4FF), RoundedCornerShape(6.dp))
                                    .clickable {
                                        onAddIntermediateStop(item)
                                        onClose()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                PlusAddIcon(color = Color(0xFF00D4FF), size = 11.dp)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Parada",
                                    color = Color(0xFF00D4FF),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EnduPalette.Accent)
                                    .clickable {
                                        onSelectDestination(item)
                                        onClose()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                FlagDestinationIcon(color = Color.White, size = 11.dp)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Destino",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
