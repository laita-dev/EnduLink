package com.oscar.endulink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oscar.endulink.ride.DaylightInfo
import com.oscar.endulink.ride.RouteProgressInfo
import com.oscar.endulink.ride.SlopeWarning
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Barra de progreso integrada dentro de la tarjeta superior de telemetría cuando hay un track GPX activo.
 */
@Composable
fun RouteProgressInlineSection(
    progress: RouteProgressInfo,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val doneStr = "${(progress.traveledKm * 10.0).roundToInt() / 10.0}"
    val totalStr = "${(progress.totalKm * 10.0).roundToInt() / 10.0}"
    val barColor = if (progress.percent >= 90) EnduPalette.Success else EnduPalette.Accent

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PROGRESO · $doneStr / $totalStr km",
                color = EnduPalette.TextSecondary,
                fontSize = (10.5f * fontScale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${progress.percent}%",
                color = barColor,
                fontSize = (11.5f * fontScale).sp,
                fontWeight = FontWeight.Black
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(EnduPalette.SurfaceHigh)
        ) {
            if (progress.fraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.fraction.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
    }
}

/**
 * Tarjeta independiente de progreso GPX cuando la barra de telemetría general está oculta
 * pero hay un track activo y el formato «Barra completa» está seleccionado.
 */
@Composable
fun StandaloneRouteProgressCard(
    progress: RouteProgressInfo,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val doneStr = "${(progress.traveledKm * 10.0).roundToInt() / 10.0}"
    val totalStr = "${(progress.totalKm * 10.0).roundToInt() / 10.0}"
    val remStr = "${(progress.remainingKm * 10.0).roundToInt() / 10.0}"
    val barColor = if (progress.percent >= 90) EnduPalette.Success else EnduPalette.Accent

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EnduPalette.Surface.copy(alpha = 0.95f))
            .border(1.dp, EnduPalette.Outline.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "GPX · $doneStr / $totalStr km",
                color = EnduPalette.TextPrimary,
                fontSize = (11.5f * fontScale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Restan $remStr km · ${progress.percent}%",
                color = barColor,
                fontSize = (11.5f * fontScale).sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(EnduPalette.SurfaceHigh)
        ) {
            if (progress.fraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.fraction.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
    }
}

/**
 * Fila superior de avisos de pendiente próxima y/o luz restante hasta el ocaso.
 */
@Composable
fun RideEnvironmentAlertsSection(
    slope: SlopeWarning?,
    daylight: DaylightInfo?,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val activeDaylight = daylight?.takeIf { it.isWarningActive }
    if (slope == null && activeDaylight == null) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (slope != null) {
            SlopeWarningBanner(slope = slope, fontScale = fontScale)
        }
        if (activeDaylight != null) {
            SunsetWarningBanner(daylight = activeDaylight, fontScale = fontScale)
        }
    }
}

@Composable
private fun SlopeWarningBanner(
    slope: SlopeWarning,
    fontScale: Float
) {
    val isClimb = slope.isClimb
    val absPct = abs(slope.gradePercent)
    val isExtreme = absPct >= 18
    val bgColor = when {
        isClimb && isExtreme -> Color(0xFF471616)
        isClimb -> Color(0xFF3E2010)
        else -> Color(0xFF39270D)
    }
    val accentColor = when {
        isClimb && isExtreme -> Color(0xFFFF5252)
        isClimb -> Color(0xFFFF8A34)
        else -> Color(0xFFFFCA28)
    }
    val signStr = if (isClimb) "+$absPct%" else "-$absPct%"
    val titleStr = if (isClimb) "SUBIDA $signStr" else "BAJADA $signStr"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(bgColor.copy(alpha = 0.95f))
            .border(1.5.dp, accentColor, RoundedCornerShape(9.dp))
            .padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            SlopeTriangleIcon(isClimb = isClimb, color = accentColor, size = 15.dp)
            Text(
                text = titleStr,
                color = Color.White,
                fontSize = (12.5f * fontScale).sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }
        Text(
            text = "en ${slope.distanceAheadMeters} m",
            color = accentColor,
            fontSize = (12f * fontScale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun SunsetWarningBanner(
    daylight: DaylightInfo,
    fontScale: Float
) {
    val mins = daylight.minutesToSunset
    val label = when {
        mins <= 0 -> "Anocheciendo ahora (${daylight.sunsetLocalHm})"
        mins >= 60 -> {
            val h = mins / 60
            val m = mins % 60
            if (m == 0) "Ocaso en ${h} h (${daylight.sunsetLocalHm})"
            else "Ocaso en ${h} h ${m} min (${daylight.sunsetLocalHm})"
        }
        else -> "Ocaso en $mins min (${daylight.sunsetLocalHm})"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFF33210B).copy(alpha = 0.94f))
            .border(1.dp, Color(0xFFFFB340), RoundedCornerShape(9.dp))
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SunsetHorizonIcon(color = Color(0xFFFFB340), size = 15.dp)
        Text(
            text = label,
            color = Color(0xFFFFE7BA),
            fontSize = (11.5f * fontScale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Veladura cálida y oscura no interactiva sobre el mapa para reducir deslumbramiento al anochecer
 * sin restar contraste ni nitidez a los botones y tarjetas del HUD.
 */
@Composable
fun GradualNightMapVeil(
    nightFactor: Float,
    modifier: Modifier = Modifier
) {
    val clamped = nightFactor.coerceIn(0f, 0.48f)
    if (clamped <= 0.01f) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070B14).copy(alpha = clamped))
    )
}

@Composable
private fun SlopeTriangleIcon(
    isClimb: Boolean,
    color: Color,
    size: Dp
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size + 6.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.2f))
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val p = Path()
            if (isClimb) {
                p.moveTo(w * 0.5f, h * 0.14f)
                p.lineTo(w * 0.9f, h * 0.84f)
                p.lineTo(w * 0.1f, h * 0.84f)
            } else {
                p.moveTo(w * 0.1f, h * 0.18f)
                p.lineTo(w * 0.9f, h * 0.18f)
                p.lineTo(w * 0.5f, h * 0.88f)
            }
            p.close()
            drawPath(p, color)
        }
    }
}

@Composable
private fun SunsetHorizonIcon(
    color: Color,
    size: Dp
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val horizonY = h * 0.72f
        drawLine(
            color = color,
            start = Offset(w * 0.08f, horizonY),
            end = Offset(w * 0.92f, horizonY),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.28f),
            size = androidx.compose.ui.geometry.Size(w * 0.56f, h * 0.88f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
