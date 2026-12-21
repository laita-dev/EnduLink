package com.oscar.endulink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oscar.endulink.trail.RIDER_MARKER_COLOR_PRESETS
import com.oscar.endulink.trail.RiderMarkerIcon

/**
 * Dibuja la forma vectorial del marcador de ubicación del piloto en un DrawScope de Compose.
 * [radiusPx] corresponde aproximadamente al radio desde el centro hasta la punta superior (~13.dp en mapa).
 */
fun DrawScope.drawRiderMarkerShape(
    center: Offset,
    icon: RiderMarkerIcon,
    fillColor: Color,
    radiusPx: Float,
    angleDeg: Float = 0f,
    workPath: Path = Path()
) {
    val outlineColor = Color(0xFF0E1117)
    val outlineW = (radiusPx * 0.22f).coerceAtLeast(1.8f)

    rotate(degrees = angleDeg, pivot = center) {
        when (icon) {
            RiderMarkerIcon.ARROW -> {
                val tip = radiusPx
                val wingW = radiusPx * 0.70f
                val wingBack = radiusPx * 0.70f
                val tailIn = radiusPx * 0.34f
                workPath.reset()
                workPath.moveTo(center.x, center.y - tip)
                workPath.lineTo(center.x + wingW, center.y + wingBack)
                workPath.lineTo(center.x, center.y + tailIn)
                workPath.lineTo(center.x - wingW, center.y + wingBack)
                workPath.close()
                drawPath(
                    path = workPath,
                    color = outlineColor,
                    style = Stroke(width = outlineW, join = StrokeJoin.Round)
                )
                drawPath(path = workPath, color = fillColor)
            }

            RiderMarkerIcon.CHEVRON -> {
                val tip = radiusPx * 1.12f
                val wingW = radiusPx * 0.80f
                val wingBack = radiusPx * 0.72f
                val notchY = radiusPx * 0.14f
                workPath.reset()
                workPath.moveTo(center.x, center.y - tip)
                workPath.lineTo(center.x + wingW, center.y + wingBack)
                workPath.lineTo(center.x, center.y + notchY)
                workPath.lineTo(center.x - wingW, center.y + wingBack)
                workPath.close()
                drawPath(
                    path = workPath,
                    color = outlineColor,
                    style = Stroke(width = outlineW, join = StrokeJoin.Round)
                )
                drawPath(path = workPath, color = fillColor)
                // Nervio central de contraste
                drawLine(
                    color = outlineColor.copy(alpha = 0.55f),
                    start = Offset(center.x, center.y - tip * 0.55f),
                    end = Offset(center.x, center.y + notchY * 0.6f),
                    strokeWidth = (radiusPx * 0.10f).coerceAtLeast(1.2f),
                    cap = StrokeCap.Round
                )
            }

            RiderMarkerIcon.MOTO -> {
                // Silueta cenital de moto apuntando hacia -Y (Norte/Rumbo)
                val bodyW = radiusPx * 0.44f
                val bodyH = radiusPx * 1.55f
                val barW = radiusPx * 0.88f
                val barY = center.y - radiusPx * 0.30f
                val barThick = (radiusPx * 0.20f).coerceAtLeast(2.2f)

                // Manillar (borde + relleno)
                drawLine(
                    color = outlineColor,
                    start = Offset(center.x - barW, barY + radiusPx * 0.10f),
                    end = Offset(center.x + barW, barY + radiusPx * 0.10f),
                    strokeWidth = barThick + outlineW * 0.9f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = fillColor,
                    start = Offset(center.x - barW, barY + radiusPx * 0.10f),
                    end = Offset(center.x + barW, barY + radiusPx * 0.10f),
                    strokeWidth = barThick,
                    cap = StrokeCap.Round
                )

                // Ruedas delantera y trasera
                val wheelW = radiusPx * 0.24f
                val wheelH = radiusPx * 0.44f
                drawRoundRect(
                    color = outlineColor,
                    topLeft = Offset(center.x - wheelW * 0.5f, center.y - radiusPx * 1.05f),
                    size = Size(wheelW, wheelH),
                    cornerRadius = CornerRadius(wheelW * 0.45f)
                )
                drawRoundRect(
                    color = outlineColor,
                    topLeft = Offset(center.x - wheelW * 0.5f, center.y + radiusPx * 0.52f),
                    size = Size(wheelW, wheelH),
                    cornerRadius = CornerRadius(wheelW * 0.45f)
                )

                // Chasis / depósito / colín
                workPath.reset()
                workPath.moveTo(center.x, center.y - radiusPx * 0.86f)
                workPath.lineTo(center.x + bodyW, center.y - radiusPx * 0.22f)
                workPath.lineTo(center.x + bodyW * 0.68f, center.y + radiusPx * 0.66f)
                workPath.lineTo(center.x, center.y + bodyH * 0.52f)
                workPath.lineTo(center.x - bodyW * 0.68f, center.y + radiusPx * 0.66f)
                workPath.lineTo(center.x - bodyW, center.y - radiusPx * 0.22f)
                workPath.close()
                drawPath(
                    path = workPath,
                    color = outlineColor,
                    style = Stroke(width = outlineW, join = StrokeJoin.Round)
                )
                drawPath(path = workPath, color = fillColor)

                // Asiento central oscuro para legibilidad
                drawRoundRect(
                    color = outlineColor.copy(alpha = 0.78f),
                    topLeft = Offset(center.x - bodyW * 0.36f, center.y - radiusPx * 0.02f),
                    size = Size(bodyW * 0.72f, radiusPx * 0.54f),
                    cornerRadius = CornerRadius(bodyW * 0.32f)
                )
            }

            RiderMarkerIcon.DOT -> {
                val dotR = radiusPx * 0.62f
                val tipY = center.y - radiusPx * 1.08f
                val baseY = center.y - dotR * 0.58f
                val baseW = dotR * 0.58f

                // Puntero direccional superior
                workPath.reset()
                workPath.moveTo(center.x, tipY)
                workPath.lineTo(center.x + baseW, baseY)
                workPath.lineTo(center.x - baseW, baseY)
                workPath.close()
                drawPath(
                    path = workPath,
                    color = outlineColor,
                    style = Stroke(width = outlineW, join = StrokeJoin.Round)
                )
                drawPath(path = workPath, color = fillColor)

                // Círculo principal
                drawCircle(color = outlineColor, radius = dotR + outlineW * 0.55f, center = center)
                drawCircle(color = Color.White, radius = dotR + outlineW * 0.18f, center = center)
                drawCircle(color = fillColor, radius = dotR * 0.78f, center = center)
            }

            RiderMarkerIcon.CROSSHAIR -> {
                val ringR = radiusPx * 0.66f
                val ringStroke = (radiusPx * 0.20f).coerceAtLeast(2.0f)
                val tipY = center.y - radiusPx * 1.15f
                val triBaseY = center.y - ringR * 0.82f
                val triW = radiusPx * 0.36f

                // Anillo exterior
                drawCircle(
                    color = outlineColor,
                    radius = ringR,
                    center = center,
                    style = Stroke(width = ringStroke + outlineW * 0.9f)
                )
                drawCircle(
                    color = fillColor,
                    radius = ringR,
                    center = center,
                    style = Stroke(width = ringStroke)
                )

                // Triángulo frontal de rumbo
                workPath.reset()
                workPath.moveTo(center.x, tipY)
                workPath.lineTo(center.x + triW, triBaseY)
                workPath.lineTo(center.x - triW, triBaseY)
                workPath.close()
                drawPath(
                    path = workPath,
                    color = outlineColor,
                    style = Stroke(width = outlineW * 0.85f, join = StrokeJoin.Round)
                )
                drawPath(path = workPath, color = fillColor)

                // Punto central exacto
                drawCircle(color = outlineColor, radius = radiusPx * 0.24f, center = center)
                drawCircle(color = fillColor, radius = radiusPx * 0.16f, center = center)
            }
        }
    }
}

/**
 * Dibuja la misma forma del marcador de ubicación sobre un Canvas de Compose (pantalla TFT de la moto),
 * asumiendo que el canvas ya está trasladado al origen (0, 0) y rotado al ángulo deseado.
 */
fun drawRiderMarkerOnTftCanvas(
    canvas: ComposeCanvas,
    icon: RiderMarkerIcon,
    fillColor: Color,
    radiusPx: Float,
    workPath: Path,
    corePath: Path,
    fillPaint: Paint,
    strokePaint: Paint,
    corePaint: Paint
) {
    val outlineColor = Color(0xFF0E1117)
    fillPaint.color = fillColor
    strokePaint.color = outlineColor
    strokePaint.strokeWidth = (radiusPx * 0.22f).coerceAtLeast(2.2f)
    corePaint.color = outlineColor

    when (icon) {
        RiderMarkerIcon.ARROW -> {
            workPath.reset()
            workPath.moveTo(0f, -radiusPx)
            workPath.lineTo(radiusPx * 0.72f, radiusPx * 0.78f)
            workPath.lineTo(0f, radiusPx * 0.45f)
            workPath.lineTo(-radiusPx * 0.72f, radiusPx * 0.78f)
            workPath.close()
            canvas.drawPath(workPath, strokePaint)
            canvas.drawPath(workPath, fillPaint)
        }

        RiderMarkerIcon.CHEVRON -> {
            workPath.reset()
            workPath.moveTo(0f, -radiusPx * 1.10f)
            workPath.lineTo(radiusPx * 0.80f, radiusPx * 0.74f)
            workPath.lineTo(0f, radiusPx * 0.14f)
            workPath.lineTo(-radiusPx * 0.80f, radiusPx * 0.74f)
            workPath.close()
            canvas.drawPath(workPath, strokePaint)
            canvas.drawPath(workPath, fillPaint)
        }

        RiderMarkerIcon.MOTO -> {
            val barW = radiusPx * 0.88f
            val barY = -radiusPx * 0.22f
            strokePaint.strokeWidth = (radiusPx * 0.34f).coerceAtLeast(3.5f)
            canvas.drawLine(Offset(-barW, barY), Offset(barW, barY), strokePaint)
            strokePaint.color = fillColor
            strokePaint.strokeWidth = (radiusPx * 0.18f).coerceAtLeast(2.2f)
            canvas.drawLine(Offset(-barW, barY), Offset(barW, barY), strokePaint)

            strokePaint.color = outlineColor
            strokePaint.strokeWidth = (radiusPx * 0.22f).coerceAtLeast(2.2f)
            val bodyW = radiusPx * 0.44f
            workPath.reset()
            workPath.moveTo(0f, -radiusPx * 0.90f)
            workPath.lineTo(bodyW, -radiusPx * 0.22f)
            workPath.lineTo(bodyW * 0.68f, radiusPx * 0.68f)
            workPath.lineTo(0f, radiusPx * 0.84f)
            workPath.lineTo(-bodyW * 0.68f, radiusPx * 0.68f)
            workPath.lineTo(-bodyW, -radiusPx * 0.22f)
            workPath.close()
            canvas.drawPath(workPath, strokePaint)
            canvas.drawPath(workPath, fillPaint)
        }

        RiderMarkerIcon.DOT -> {
            val dotR = radiusPx * 0.62f
            workPath.reset()
            workPath.moveTo(0f, -radiusPx * 1.08f)
            workPath.lineTo(dotR * 0.58f, -dotR * 0.55f)
            workPath.lineTo(-dotR * 0.58f, -dotR * 0.55f)
            workPath.close()
            canvas.drawPath(workPath, strokePaint)
            canvas.drawPath(workPath, fillPaint)

            canvas.drawCircle(Offset.Zero, dotR + radiusPx * 0.14f, corePaint)
            corePaint.color = Color.White
            canvas.drawCircle(Offset.Zero, dotR + radiusPx * 0.04f, corePaint)
            canvas.drawCircle(Offset.Zero, dotR * 0.78f, fillPaint)
        }

        RiderMarkerIcon.CROSSHAIR -> {
            val ringR = radiusPx * 0.66f
            strokePaint.color = outlineColor
            strokePaint.strokeWidth = (radiusPx * 0.34f).coerceAtLeast(3.5f)
            canvas.drawCircle(Offset.Zero, ringR, strokePaint)
            strokePaint.color = fillColor
            strokePaint.strokeWidth = (radiusPx * 0.18f).coerceAtLeast(2.2f)
            canvas.drawCircle(Offset.Zero, ringR, strokePaint)

            strokePaint.color = outlineColor
            strokePaint.strokeWidth = (radiusPx * 0.18f).coerceAtLeast(2.0f)
            workPath.reset()
            workPath.moveTo(0f, -radiusPx * 1.12f)
            workPath.lineTo(radiusPx * 0.36f, -ringR * 0.80f)
            workPath.lineTo(-radiusPx * 0.36f, -ringR * 0.80f)
            workPath.close()
            canvas.drawPath(workPath, strokePaint)
            canvas.drawPath(workPath, fillPaint)

            corePaint.color = outlineColor
            canvas.drawCircle(Offset.Zero, radiusPx * 0.24f, corePaint)
            canvas.drawCircle(Offset.Zero, radiusPx * 0.16f, fillPaint)
        }
    }
}

/**
 * Selector reutilizable de icono y color del marcador del piloto.
 * Usado tanto en la tarjeta flotante al tocar el marcador en el mapa como en Ajustes.
 */
@Composable
fun RiderMarkerStyleControls(
    selectedIcon: RiderMarkerIcon,
    selectedColorArgb: Long,
    onSelectIcon: (RiderMarkerIcon) -> Unit,
    onSelectColorArgb: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = remember(selectedColorArgb) { Color(selectedColorArgb) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Icono",
            color = EnduPalette.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RiderMarkerIcon.entries.forEach { icon ->
                val isSelected = icon == selectedIcon
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) EnduPalette.Accent.copy(alpha = 0.16f)
                            else EnduPalette.SurfaceHigh
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) EnduPalette.Accent else EnduPalette.Outline.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectIcon(icon) }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                ) {
                    Canvas(modifier = Modifier.size(28.dp)) {
                        drawRiderMarkerShape(
                            center = Offset(size.width / 2f, size.height / 2f),
                            icon = icon,
                            fillColor = activeColor,
                            radiusPx = size.minDimension * 0.38f
                        )
                    }
                    Text(
                        text = icon.label,
                        color = if (isSelected) EnduPalette.TextPrimary else EnduPalette.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Text(
            text = "Color",
            color = EnduPalette.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RIDER_MARKER_COLOR_PRESETS.forEach { preset ->
                val isSelected = preset.argb == selectedColorArgb
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) Color.White else EnduPalette.Outline.copy(alpha = 0.6f),
                            shape = CircleShape
                        )
                        .clickable { onSelectColorArgb(preset.argb) }
                        .padding(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(Color(preset.argb))
                    )
                }
            }
        }
    }
}

/**
 * Tarjeta flotante que aparece al pulsar directamente sobre tu marcador de ubicación en el mapa.
 */
@Composable
fun RiderMarkerPickerCard(
    selectedIcon: RiderMarkerIcon,
    selectedColorArgb: Long,
    onSelectIcon: (RiderMarkerIcon) -> Unit,
    onSelectColorArgb: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(EnduPalette.Surface)
            .border(1.dp, EnduPalette.Outline.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Marcador de ubicación",
                color = EnduPalette.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Cerrar",
                color = EnduPalette.Accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onDismiss() }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }

        RiderMarkerStyleControls(
            selectedIcon = selectedIcon,
            selectedColorArgb = selectedColorArgb,
            onSelectIcon = onSelectIcon,
            onSelectColorArgb = onSelectColorArgb
        )
    }
}
