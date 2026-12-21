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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oscar.endulink.platform.getPlatformName

const val CURRENT_WHATS_NEW_VERSION = "0.6.0"

fun bundledReleaseNotesFor(versionName: String): String? {
    val base = versionName.trim().removePrefix("v").removePrefix("V").substringBefore("-")
    return when (base) {
        CURRENT_WHATS_NEW_VERSION -> buildString {
            appendLine("• Enrutado offline real (.rd5): calcula rutas por carreteras y pistas sin cobertura descargando datos BRouter desde Mapas Offline.")
            appendLine("• Marcador de ubicación personalizable: elige icono y color tocando tu marcador en el mapa o en Ajustes.")
            appendLine("• Conexión TFT y Wi-Fi más estable: evita bucles de reconexión y separa el tamaño del HUD y la escala de teselas.")
            append("• Gestión unificada del espacio offline (teselas + rutas) y acceso directo para valorar la app.")
        }
        else -> null
    }
}

@Composable
fun WhatsNewDialog(
    onDismiss: () -> Unit,
    onOpenBugReport: () -> Unit,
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
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Cabecera
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(EnduPalette.Accent.copy(alpha = 0.16f))
                        ) {
                            MotorcycleSilhouetteIcon(
                                color = EnduPalette.Accent,
                                size = 18.dp
                            )
                        }
                        Column {
                            Text(
                                text = "Novedades en v$CURRENT_WHATS_NEW_VERSION",
                                color = EnduPalette.TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isAndroid) "Lanzamiento oficial en Google Play" else "EnduLink para iOS",
                                color = EnduPalette.TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { onDismiss() }
                    ) {
                        CloseCrossIcon(color = EnduPalette.TextMuted, size = 13.dp)
                    }
                }

                // Agradecimiento exclusivo para usuarios de Android (beta cerrada -> producción)
                if (isAndroid) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(EnduPalette.Success.copy(alpha = 0.12f))
                            .border(1.dp, EnduPalette.Success.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        CheckCircleIcon(
                            color = EnduPalette.Success,
                            size = 18.dp,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Gracias por participar en la beta",
                                color = EnduPalette.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Gracias a quienes probasteis EnduLink en la beta cerrada de Android y enviasteis reportes en rutas reales. Ya estamos en producción en Google Play y seguiremos mejorando con vuestro feedback.",
                                color = EnduPalette.TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                // Novedades principales de v0.6.0
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(EnduPalette.SurfaceHigh)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WhatsNewHighlightItem(
                        title = "Enrutado offline real (.rd5)",
                        description = "Descarga datos de rutas por región desde Mapas Offline para calcular recorridos por carreteras y pistas sin cobertura."
                    )
                    HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))
                    WhatsNewHighlightItem(
                        title = "Marcador de ubicación personalizable",
                        description = "Toca tu marcador en el mapa o entra en Ajustes para elegir icono y color."
                    )
                    HorizontalDivider(color = EnduPalette.Outline.copy(alpha = 0.4f))
                    WhatsNewHighlightItem(
                        title = "Conexión TFT y controles refinados",
                        description = "Reconexión Wi-Fi más estable y ajuste independiente del tamaño de fuente del HUD y la escala de teselas."
                    )
                }

                // Acciones
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = EnduPalette.Accent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        Text(
                            text = "Empezar",
                            color = EnduPalette.OnAccent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EnduPalette.SurfaceHigh)
                            .clickable { onOpenBugReport() }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BugReportIcon(color = EnduPalette.Accent, size = 14.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Reportar un fallo o sugerir mejora",
                            color = EnduPalette.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WhatsNewHighlightItem(
    title: String,
    description: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            color = EnduPalette.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = description,
            color = EnduPalette.TextSecondary,
            fontSize = 11.5.sp,
            lineHeight = 15.5.sp
        )
    }
}
