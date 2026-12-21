package com.oscar.endulink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.oscar.endulink.ride.TurnDirection
import com.oscar.endulink.trail.LoopDirection
import com.oscar.endulink.trail.RouteTerrainProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Colección de iconos vectoriales limpios y minimalistas en Canvas para EnduLink.
 * Reemplazan emojis inconsistentes con gráficos nítidos y vectoriales estilo rally/GPS.
 */

@Composable
fun LayersIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 19.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()

        // Rombo superior (capa activa) — centrado verticalmente (0.16..0.84 -> centro 0.50)
        val topPath = Path().apply {
            moveTo(w * 0.5f, h * 0.16f)
            lineTo(w * 0.90f, h * 0.38f)
            lineTo(w * 0.5f, h * 0.60f)
            lineTo(w * 0.10f, h * 0.38f)
            close()
        }
        drawPath(
            path = topPath,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Chevron inferior (segunda capa superpuesta)
        val bottomPath = Path().apply {
            moveTo(w * 0.12f, h * 0.62f)
            lineTo(w * 0.5f, h * 0.84f)
            lineTo(w * 0.88f, h * 0.62f)
        }
        drawPath(
            path = bottomPath,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun DownloadTrayIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 19.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()

        // Flecha hacia abajo (0.14..0.86 -> centro 0.50)
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.14f),
            end = Offset(w * 0.5f, h * 0.60f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Punta de la flecha
        val arrowHead = Path().apply {
            moveTo(w * 0.28f, h * 0.42f)
            lineTo(w * 0.5f, h * 0.62f)
            lineTo(w * 0.72f, h * 0.42f)
        }
        drawPath(
            path = arrowHead,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Bandeja de recepción inferior
        val tray = Path().apply {
            moveTo(w * 0.14f, h * 0.66f)
            lineTo(w * 0.14f, h * 0.86f)
            lineTo(w * 0.86f, h * 0.86f)
            lineTo(w * 0.86f, h * 0.66f)
        }
        drawPath(
            path = tray,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun SettingsGearIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 19.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w / 2f, h / 2f)
        val outerR = w * 0.38f
        val innerR = w * 0.20f
        val strokeW = 1.8f.dp.toPx()

        // Círculo central con hueco
        drawCircle(color = color, radius = innerR, center = c, style = Stroke(strokeW))

        // 6 dientes engranados limpios
        for (i in 0 until 6) {
            val angleRad = (i * 60.0) * (PI / 180.0)
            val x1 = (c.x + (innerR + 1.dp.toPx()) * cos(angleRad)).toFloat()
            val y1 = (c.y + (innerR + 1.dp.toPx()) * sin(angleRad)).toFloat()
            val x2 = (c.x + outerR * cos(angleRad)).toFloat()
            val y2 = (c.y + outerR * sin(angleRad)).toFloat()
            drawLine(
                color = color,
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = strokeW * 1.5f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun SearchLensIcon(
    color: Color = EnduPalette.TextSecondary,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()
        val c = Offset(w * 0.42f, h * 0.42f)
        val r = w * 0.30f

        drawCircle(
            color = color,
            radius = r,
            center = c,
            style = Stroke(width = strokeW)
        )

        // Mango en 45 grados
        drawLine(
            color = color,
            start = Offset(w * 0.64f, h * 0.64f),
            end = Offset(w * 0.92f, h * 0.92f),
            strokeWidth = strokeW * 1.1f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun MapPinTargetIcon(
    color: Color = EnduPalette.Accent,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w / 2f, h / 2f)
        val r = w * 0.36f
        val strokeW = 1.6f.dp.toPx()

        drawCircle(color = color, radius = r, center = c, style = Stroke(strokeW))
        drawCircle(color = color, radius = r * 0.30f, center = c)

        val tick = 2.5f.dp.toPx()
        drawLine(color = color, start = Offset(c.x, c.y - r - tick), end = Offset(c.x, c.y - r + 1f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(c.x, c.y + r - 1f), end = Offset(c.x, c.y + r + tick), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(c.x - r - tick, c.y), end = Offset(c.x - r + 1f, c.y), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(c.x + r - 1f, c.y), end = Offset(c.x + r + tick, c.y), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

@Composable
fun ZoomPlusIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 2.dp.toPx()

        // Línea horizontal
        drawLine(
            color = color,
            start = Offset(w * 0.16f, h * 0.5f),
            end = Offset(w * 0.84f, h * 0.5f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Línea vertical
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.16f),
            end = Offset(w * 0.5f, h * 0.84f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ZoomMinusIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 2.dp.toPx()

        // Línea horizontal
        drawLine(
            color = color,
            start = Offset(w * 0.16f, h * 0.5f),
            end = Offset(w * 0.84f, h * 0.5f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun FitRouteBoundsIcon(
    color: Color = EnduPalette.Accent,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()

        // Esquina superior izquierda
        val tl = Path().apply {
            moveTo(w * 0.12f, h * 0.40f)
            lineTo(w * 0.12f, h * 0.12f)
            lineTo(w * 0.40f, h * 0.12f)
        }
        drawPath(tl, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Esquina superior derecha
        val tr = Path().apply {
            moveTo(w * 0.60f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.40f)
        }
        drawPath(tr, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Esquina inferior izquierda
        val bl = Path().apply {
            moveTo(w * 0.12f, h * 0.60f)
            lineTo(w * 0.12f, h * 0.88f)
            lineTo(w * 0.40f, h * 0.88f)
        }
        drawPath(bl, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Esquina inferior derecha
        val br = Path().apply {
            moveTo(w * 0.60f, h * 0.88f)
            lineTo(w * 0.88f, h * 0.88f)
            lineTo(w * 0.88f, h * 0.60f)
        }
        drawPath(br, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Punto central
        drawCircle(color = color, radius = 2.dp.toPx(), center = Offset(w / 2f, h / 2f))
    }
}

@Composable
fun QuickPinIcon(
    color: Color = Color(0xFF00E5FF),
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cX = w * 0.5f
        val topY = h * 0.36f
        val r = w * 0.30f

        val pinPath = Path().apply {
            moveTo(cX, h * 0.90f)
            cubicTo(cX - r * 0.8f, h * 0.65f, cX - r, topY + r * 0.5f, cX - r, topY)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(cX - r, topY - r, cX + r, topY + r),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false
            )
            cubicTo(cX + r, topY + r * 0.5f, cX + r * 0.8f, h * 0.65f, cX, h * 0.90f)
            close()
        }
        drawPath(pinPath, color)
        drawCircle(color = Color.Black.copy(alpha = 0.7f), radius = r * 0.42f, center = Offset(cX, topY))
    }
}

@Composable
fun NavArrowIcon(
    color: Color = Color.White,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.05f)
            lineTo(w * 0.95f, h * 0.90f)
            lineTo(w * 0.5f, h * 0.68f)
            lineTo(w * 0.05f, h * 0.90f)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
fun StopSquareIcon(
    color: Color = Color.White,
    modifier: Modifier = Modifier,
    size: Dp = 12.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.12f, h * 0.12f),
            size = Size(w * 0.76f, h * 0.76f),
            cornerRadius = CornerRadius(2.5f.dp.toPx(), 2.5f.dp.toPx())
        )
    }
}

@Composable
fun MotorcycleSilhouetteIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.5f.dp.toPx()
        val wheelR = w * 0.18f

        // Rueda trasera (centrada verticalmente: 0.18..0.83 -> centro ~0.50)
        val rearWheel = Offset(w * 0.22f, h * 0.65f)
        drawCircle(color = color, radius = wheelR, center = rearWheel, style = Stroke(strokeW))

        // Rueda delantera
        val frontWheel = Offset(w * 0.78f, h * 0.65f)
        drawCircle(color = color, radius = wheelR, center = frontWheel, style = Stroke(strokeW))

        // Cuadro moto / chasis / horquilla
        val frame = Path().apply {
            moveTo(rearWheel.x, rearWheel.y)
            lineTo(w * 0.40f, h * 0.45f) // Asiento / basculante
            lineTo(w * 0.62f, h * 0.28f) // Manillar / dirección
            lineTo(frontWheel.x, frontWheel.y) // Horquilla delantera
        }
        drawPath(frame, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Depósito y manillar
        drawLine(
            color = color,
            start = Offset(w * 0.55f, h * 0.18f),
            end = Offset(w * 0.70f, h * 0.24f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ShareUploadIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()

        // Vástago vertical hacia arriba (0.14..0.86 -> centro 0.50)
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.62f),
            end = Offset(w * 0.5f, h * 0.16f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Punta de flecha superior
        val arrowHead = Path().apply {
            moveTo(w * 0.28f, h * 0.36f)
            lineTo(w * 0.5f, h * 0.14f)
            lineTo(w * 0.72f, h * 0.36f)
        }
        drawPath(
            path = arrowHead,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Bandeja inferior
        val tray = Path().apply {
            moveTo(w * 0.14f, h * 0.64f)
            lineTo(w * 0.14f, h * 0.86f)
            lineTo(w * 0.86f, h * 0.86f)
            lineTo(w * 0.86f, h * 0.64f)
        }
        drawPath(
            path = tray,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun ElevationChartIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()

        // Base horizontal del perfil (0.18..0.82 -> centro 0.50)
        drawLine(
            color = color.copy(alpha = 0.5f),
            start = Offset(w * 0.10f, h * 0.82f),
            end = Offset(w * 0.90f, h * 0.82f),
            strokeWidth = strokeW * 0.85f,
            cap = StrokeCap.Round
        )

        // Curva de cumbres / altitud
        val chart = Path().apply {
            moveTo(w * 0.10f, h * 0.74f)
            lineTo(w * 0.34f, h * 0.36f)
            lineTo(w * 0.52f, h * 0.56f)
            lineTo(w * 0.76f, h * 0.18f)
            lineTo(w * 0.90f, h * 0.46f)
        }
        drawPath(
            path = chart,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun InvertRouteArrowsIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()

        // Flecha superior hacia la derecha
        drawLine(
            color = color,
            start = Offset(w * 0.14f, h * 0.32f),
            end = Offset(w * 0.84f, h * 0.32f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        val topHead = Path().apply {
            moveTo(w * 0.66f, h * 0.16f)
            lineTo(w * 0.86f, h * 0.32f)
            lineTo(w * 0.66f, h * 0.48f)
        }
        drawPath(topHead, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Flecha inferior hacia la izquierda
        drawLine(
            color = color,
            start = Offset(w * 0.86f, h * 0.68f),
            end = Offset(w * 0.16f, h * 0.68f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        val bottomHead = Path().apply {
            moveTo(w * 0.34f, h * 0.52f)
            lineTo(w * 0.14f, h * 0.68f)
            lineTo(w * 0.34f, h * 0.84f)
        }
        drawPath(bottomHead, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun EyeVisibilityIcon(
    visible: Boolean,
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()

        // Contorno almendrado del ojo
        val eyePath = Path().apply {
            moveTo(w * 0.08f, h * 0.5f)
            quadraticTo(w * 0.5f, h * 0.14f, w * 0.92f, h * 0.5f)
            quadraticTo(w * 0.5f, h * 0.86f, w * 0.08f, h * 0.5f)
            close()
        }
        drawPath(
            path = eyePath,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Pupila central
        drawCircle(
            color = color,
            radius = w * 0.13f,
            center = Offset(w * 0.5f, h * 0.5f)
        )

        // Línea diagonal si está oculto
        if (!visible) {
            drawLine(
                color = color,
                start = Offset(w * 0.16f, h * 0.84f),
                end = Offset(w * 0.84f, h * 0.16f),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun TrashDeleteIcon(
    color: Color = EnduPalette.Danger,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()

        // Tapa superior
        drawLine(
            color = color,
            start = Offset(w * 0.16f, h * 0.24f),
            end = Offset(w * 0.84f, h * 0.24f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Asa de la tapa
        drawLine(
            color = color,
            start = Offset(w * 0.38f, h * 0.14f),
            end = Offset(w * 0.62f, h * 0.14f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Cuerpo de la papelera
        val body = Path().apply {
            moveTo(w * 0.24f, h * 0.28f)
            lineTo(w * 0.28f, h * 0.86f)
            lineTo(w * 0.72f, h * 0.86f)
            lineTo(w * 0.76f, h * 0.28f)
        }
        drawPath(
            path = body,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Líneas interiores
        drawLine(
            color = color,
            start = Offset(w * 0.42f, h * 0.42f),
            end = Offset(w * 0.43f, h * 0.72f),
            strokeWidth = strokeW * 0.85f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.58f, h * 0.42f),
            end = Offset(w * 0.57f, h * 0.72f),
            strokeWidth = strokeW * 0.85f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun FolderImportIcon(
    color: Color = Color.White,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()

        val folder = Path().apply {
            moveTo(w * 0.10f, h * 0.18f)
            lineTo(w * 0.38f, h * 0.18f)
            lineTo(w * 0.48f, h * 0.32f)
            lineTo(w * 0.90f, h * 0.32f)
            lineTo(w * 0.90f, h * 0.82f)
            lineTo(w * 0.10f, h * 0.82f)
            close()
        }
        drawPath(
            path = folder,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun EditPencilIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()

        // Cuerpo del lápiz inclinado (0.14..0.86 -> centro 0.50)
        val pencil = Path().apply {
            moveTo(w * 0.68f, h * 0.14f)
            lineTo(w * 0.86f, h * 0.32f)
            lineTo(w * 0.34f, h * 0.84f)
            lineTo(w * 0.14f, h * 0.86f)
            lineTo(w * 0.16f, h * 0.66f)
            close()
        }
        drawPath(
            path = pencil,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Línea del cabezal
        drawLine(
            color = color,
            start = Offset(w * 0.56f, h * 0.26f),
            end = Offset(w * 0.74f, h * 0.44f),
            strokeWidth = strokeW * 0.9f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun CompassNorthIcon(
    isHeadingMode: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    mapHeadingDeg: Double = 0.0,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 2.0f.dp.toPx()

        if (isHeadingMode) {
            // Flecha de rumbo centrada exactamente en (0.50, 0.50)
            val arrow = Path().apply {
                moveTo(w * 0.50f, h * 0.14f)
                lineTo(w * 0.86f, h * 0.84f)
                lineTo(w * 0.50f, h * 0.66f)
                lineTo(w * 0.14f, h * 0.84f)
                close()
            }
            drawPath(arrow, color)
        } else {
            // Letra "N" vectorial centrada geométricamente y rotada según el giro manual del mapa
            val nPath = Path().apply {
                moveTo(w * 0.22f, h * 0.82f)
                lineTo(w * 0.22f, h * 0.18f)
                lineTo(w * 0.78f, h * 0.82f)
                lineTo(w * 0.78f, h * 0.18f)
            }
            rotate(degrees = -mapHeadingDeg.toFloat(), pivot = Offset(w * 0.5f, h * 0.5f)) {
                drawPath(
                    path = nPath,
                    color = color,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
    }
}

@Composable
fun CloseCrossIcon(
    color: Color = EnduPalette.TextMuted,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()

        drawLine(
            color = color,
            start = Offset(w * 0.20f, h * 0.20f),
            end = Offset(w * 0.80f, h * 0.80f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.80f, h * 0.20f),
            end = Offset(w * 0.20f, h * 0.80f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun RefreshArrowsIcon(
    color: Color = Color.White,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()
        val rect = androidx.compose.ui.geometry.Rect(w * 0.16f, h * 0.16f, w * 0.84f, h * 0.84f)
        drawArc(
            color = color,
            startAngle = -55f,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = rect.topLeft,
            size = rect.size,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Punta de flecha superior derecha
        val tipX = w * 0.82f
        val tipY = h * 0.28f
        val arrow = Path().apply {
            moveTo(tipX - w * 0.18f, tipY - h * 0.02f)
            lineTo(tipX, tipY)
            lineTo(tipX + w * 0.02f, tipY - h * 0.18f)
        }
        drawPath(
            path = arrow,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun CheckCircleIcon(
    color: Color = EnduPalette.Success,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.9f.dp.toPx()
        drawCircle(
            color = color,
            radius = w * 0.40f,
            style = Stroke(width = strokeW)
        )
        val check = Path().apply {
            moveTo(w * 0.30f, h * 0.52f)
            lineTo(w * 0.44f, h * 0.66f)
            lineTo(w * 0.72f, h * 0.36f)
        }
        drawPath(
            path = check,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun InfoCircleIcon(
    color: Color = EnduPalette.Accent,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        drawCircle(
            color = color,
            radius = w * 0.40f,
            style = Stroke(width = strokeW)
        )
        drawCircle(
            color = color,
            radius = strokeW * 0.65f,
            center = Offset(w * 0.50f, h * 0.32f)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.50f, h * 0.46f),
            end = Offset(w * 0.50f, h * 0.70f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun WarningTriangleIcon(
    color: Color = EnduPalette.Warning,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()
        val tri = Path().apply {
            moveTo(w * 0.50f, h * 0.14f)
            lineTo(w * 0.88f, h * 0.82f)
            lineTo(w * 0.12f, h * 0.82f)
            close()
        }
        drawPath(
            path = tri,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.50f, h * 0.38f),
            end = Offset(w * 0.50f, h * 0.58f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = strokeW * 0.60f,
            center = Offset(w * 0.50f, h * 0.70f)
        )
    }
}

@Composable
fun QrScannerIcon(
    color: Color = EnduPalette.Accent,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()

        // 4 esquinas exteriores estilo visor QR
        val tl = Path().apply {
            moveTo(w * 0.12f, h * 0.34f)
            lineTo(w * 0.12f, h * 0.12f)
            lineTo(w * 0.34f, h * 0.12f)
        }
        val tr = Path().apply {
            moveTo(w * 0.66f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.34f)
        }
        val bl = Path().apply {
            moveTo(w * 0.12f, h * 0.66f)
            lineTo(w * 0.12f, h * 0.88f)
            lineTo(w * 0.34f, h * 0.88f)
        }
        val br = Path().apply {
            moveTo(w * 0.66f, h * 0.88f)
            lineTo(w * 0.88f, h * 0.88f)
            lineTo(w * 0.88f, h * 0.66f)
        }
        val st = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(tl, color, style = st)
        drawPath(tr, color, style = st)
        drawPath(bl, color, style = st)
        drawPath(br, color, style = st)

        // Cuadros interiores tipo código QR
        drawRect(
            color = color,
            topLeft = Offset(w * 0.27f, h * 0.27f),
            size = Size(w * 0.17f, h * 0.17f)
        )
        drawRect(
            color = color,
            topLeft = Offset(w * 0.56f, h * 0.27f),
            size = Size(w * 0.17f, h * 0.17f)
        )
        drawRect(
            color = color,
            topLeft = Offset(w * 0.27f, h * 0.56f),
            size = Size(w * 0.17f, h * 0.17f)
        )
        drawRect(
            color = color,
            topLeft = Offset(w * 0.56f, h * 0.56f),
            size = Size(w * 0.17f, h * 0.17f)
        )
    }
}

@Composable
fun GroupRidersIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()

        // Piloto principal (izquierda/centro)
        drawCircle(
            color = color,
            radius = w * 0.15f,
            center = Offset(w * 0.36f, h * 0.30f),
            style = Stroke(width = strokeW)
        )
        val mainBody = Path().apply {
            moveTo(w * 0.12f, h * 0.84f)
            quadraticTo(w * 0.14f, h * 0.54f, w * 0.36f, h * 0.54f)
            quadraticTo(w * 0.58f, h * 0.54f, w * 0.60f, h * 0.84f)
        }
        drawPath(
            path = mainBody,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Segundo compañero (derecha)
        drawCircle(
            color = color,
            radius = w * 0.13f,
            center = Offset(w * 0.70f, h * 0.34f),
            style = Stroke(width = strokeW)
        )
        val secondBody = Path().apply {
            moveTo(w * 0.62f, h * 0.58f)
            quadraticTo(w * 0.84f, h * 0.58f, w * 0.88f, h * 0.84f)
        }
        drawPath(
            path = secondBody,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun QrCodeIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()
        val box = w * 0.30f
        drawRect(color = color, topLeft = Offset(w * 0.12f, h * 0.12f), size = Size(box, box), style = Stroke(strokeW))
        drawRect(color = color, topLeft = Offset(w * 0.58f, h * 0.12f), size = Size(box, box), style = Stroke(strokeW))
        drawRect(color = color, topLeft = Offset(w * 0.12f, h * 0.58f), size = Size(box, box), style = Stroke(strokeW))
        drawRect(color = color, topLeft = Offset(w * 0.58f, h * 0.58f), size = Size(w * 0.13f, h * 0.13f))
        drawRect(color = color, topLeft = Offset(w * 0.75f, h * 0.75f), size = Size(w * 0.13f, h * 0.13f))
    }
}

@Composable
fun RecordDotIcon(
    isRecording: Boolean,
    color: Color = if (isRecording) EnduPalette.Danger else EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 17.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w / 2f, h / 2f)
        val strokeW = 1.7f.dp.toPx()
        drawCircle(color = color, radius = w * 0.40f, center = c, style = Stroke(strokeW))
        drawCircle(
            color = if (isRecording) EnduPalette.Danger else color,
            radius = if (isRecording) w * 0.22f else w * 0.16f,
            center = c
        )
    }
}

@Composable
fun RoutePathIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        val r = w * 0.11f
        drawCircle(color = color, radius = r, center = Offset(w * 0.22f, h * 0.76f), style = Stroke(strokeW))
        drawCircle(color = color, radius = r, center = Offset(w * 0.78f, h * 0.24f))
        val curve = Path().apply {
            moveTo(w * 0.30f, h * 0.68f)
            cubicTo(w * 0.52f, h * 0.68f, w * 0.44f, h * 0.24f, w * 0.68f, h * 0.24f)
        }
        drawPath(curve, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun LoopRouteIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        val rect = androidx.compose.ui.geometry.Rect(w * 0.18f, h * 0.18f, w * 0.82f, h * 0.82f)
        drawArc(
            color = color,
            startAngle = -60f,
            sweepAngle = 285f,
            useCenter = false,
            topLeft = rect.topLeft,
            size = rect.size,
            style = Stroke(strokeW, cap = StrokeCap.Round)
        )
        val arrow = Path().apply {
            moveTo(w * 0.60f, h * 0.12f)
            lineTo(w * 0.76f, h * 0.22f)
            lineTo(w * 0.62f, h * 0.34f)
        }
        drawPath(arrow, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun RoadHighwayIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        drawLine(color, Offset(w * 0.32f, h * 0.16f), Offset(w * 0.16f, h * 0.84f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.68f, h * 0.16f), Offset(w * 0.84f, h * 0.84f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.22f), Offset(w * 0.50f, h * 0.36f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.50f, h * 0.64f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.76f), Offset(w * 0.50f, h * 0.84f), strokeW * 0.9f, StrokeCap.Round)
    }
}

@Composable
fun RoadTwistyIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.9f.dp.toPx()
        val sCurve = Path().apply {
            moveTo(w * 0.24f, h * 0.84f)
            cubicTo(w * 0.24f, h * 0.56f, w * 0.78f, h * 0.62f, w * 0.76f, h * 0.42f)
            cubicTo(w * 0.74f, h * 0.22f, w * 0.26f, h * 0.30f, w * 0.54f, h * 0.14f)
        }
        drawPath(sCurve, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun TrailGravelIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        val wave = Path().apply {
            moveTo(w * 0.12f, h * 0.62f)
            quadraticTo(w * 0.34f, h * 0.28f, w * 0.54f, h * 0.54f)
            quadraticTo(w * 0.72f, h * 0.74f, w * 0.88f, h * 0.36f)
        }
        drawPath(wave, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val dotR = 1.2f.dp.toPx()
        drawCircle(color, dotR, Offset(w * 0.26f, h * 0.78f))
        drawCircle(color, dotR, Offset(w * 0.50f, h * 0.80f))
        drawCircle(color, dotR, Offset(w * 0.74f, h * 0.76f))
    }
}

@Composable
fun OffroadForestIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        val tree = Path().apply {
            moveTo(w * 0.50f, h * 0.14f)
            lineTo(w * 0.76f, h * 0.46f)
            lineTo(w * 0.62f, h * 0.46f)
            lineTo(w * 0.82f, h * 0.72f)
            lineTo(w * 0.18f, h * 0.72f)
            lineTo(w * 0.38f, h * 0.46f)
            lineTo(w * 0.24f, h * 0.46f)
            close()
        }
        drawPath(tree, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.50f, h * 0.72f), Offset(w * 0.50f, h * 0.88f), strokeW, StrokeCap.Round)
    }
}

@Composable
fun EnduroMountainIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        val peaks = Path().apply {
            moveTo(w * 0.10f, h * 0.82f)
            lineTo(w * 0.38f, h * 0.26f)
            lineTo(w * 0.56f, h * 0.60f)
            lineTo(w * 0.70f, h * 0.38f)
            lineTo(w * 0.90f, h * 0.82f)
            close()
        }
        drawPath(peaks, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun TerrainProfileIcon(
    profile: RouteTerrainProfile,
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    when (profile) {
        RouteTerrainProfile.ROAD_FAST -> RoadHighwayIcon(color = color, modifier = modifier, size = size)
        RouteTerrainProfile.ROAD_TWISTY -> RoadTwistyIcon(color = color, modifier = modifier, size = size)
        RouteTerrainProfile.TRAIL_EASY -> TrailGravelIcon(color = color, modifier = modifier, size = size)
        RouteTerrainProfile.OFFROAD_MEDIUM -> OffroadForestIcon(color = color, modifier = modifier, size = size)
        RouteTerrainProfile.ENDURO_HARD -> EnduroMountainIcon(color = color, modifier = modifier, size = size)
    }
}

@Composable
fun LoopDirectionIcon(
    direction: LoopDirection,
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        when (direction) {
            LoopDirection.AUTO -> {
                drawCircle(color, w * 0.38f, Offset(w / 2f, h / 2f), style = Stroke(strokeW))
                drawCircle(color, w * 0.11f, Offset(w / 2f, h / 2f))
            }
            LoopDirection.NORTH -> {
                drawLine(color, Offset(w * 0.5f, h * 0.82f), Offset(w * 0.5f, h * 0.20f), strokeW, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.26f, h * 0.44f); lineTo(w * 0.5f, h * 0.18f); lineTo(w * 0.74f, h * 0.44f)
                }
                drawPath(head, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            LoopDirection.SOUTH -> {
                drawLine(color, Offset(w * 0.5f, h * 0.18f), Offset(w * 0.5f, h * 0.80f), strokeW, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.26f, h * 0.56f); lineTo(w * 0.5f, h * 0.82f); lineTo(w * 0.74f, h * 0.56f)
                }
                drawPath(head, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            LoopDirection.EAST -> {
                drawLine(color, Offset(w * 0.18f, h * 0.5f), Offset(w * 0.80f, h * 0.5f), strokeW, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.56f, h * 0.26f); lineTo(w * 0.82f, h * 0.5f); lineTo(w * 0.56f, h * 0.74f)
                }
                drawPath(head, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            LoopDirection.WEST -> {
                drawLine(color, Offset(w * 0.82f, h * 0.5f), Offset(w * 0.20f, h * 0.5f), strokeW, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.44f, h * 0.26f); lineTo(w * 0.18f, h * 0.5f); lineTo(w * 0.44f, h * 0.74f)
                }
                drawPath(head, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
fun SaveBookmarkIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.14f)
            lineTo(w * 0.76f, h * 0.14f)
            lineTo(w * 0.76f, h * 0.86f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.24f, h * 0.86f)
            close()
        }
        drawPath(path, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PlusAddIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()
        drawLine(color, Offset(w * 0.18f, h * 0.5f), Offset(w * 0.82f, h * 0.5f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.5f, h * 0.18f), Offset(w * 0.5f, h * 0.82f), strokeW, StrokeCap.Round)
    }
}

@Composable
fun FlagDestinationIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()
        drawLine(color, Offset(w * 0.24f, h * 0.16f), Offset(w * 0.24f, h * 0.86f), strokeW, StrokeCap.Round)
        val flag = Path().apply {
            moveTo(w * 0.24f, h * 0.18f)
            lineTo(w * 0.80f, h * 0.30f)
            lineTo(w * 0.24f, h * 0.52f)
            close()
        }
        drawPath(flag, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun CheckMarkIcon(
    color: Color = EnduPalette.Success,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 2.0f.dp.toPx()
        val p = Path().apply {
            moveTo(w * 0.18f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.76f)
            lineTo(w * 0.84f, h * 0.26f)
        }
        drawPath(p, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ChevronRightIcon(
    color: Color = EnduPalette.TextMuted,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8f.dp.toPx()
        val p = Path().apply {
            moveTo(w * 0.34f, h * 0.20f)
            lineTo(w * 0.68f, h * 0.50f)
            lineTo(w * 0.34f, h * 0.80f)
        }
        drawPath(p, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun GateBarrierIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        drawLine(color, Offset(w * 0.18f, h * 0.22f), Offset(w * 0.18f, h * 0.84f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.82f, h * 0.22f), Offset(w * 0.82f, h * 0.84f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.18f, h * 0.36f), Offset(w * 0.82f, h * 0.36f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.18f, h * 0.60f), Offset(w * 0.82f, h * 0.60f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, h * 0.36f), Offset(w * 0.68f, h * 0.60f), strokeW * 0.85f, StrokeCap.Round)
    }
}

@Composable
fun WaterDropIcon(
    color: Color = EnduPalette.AccentBlue,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        val drop = Path().apply {
            moveTo(w * 0.50f, h * 0.14f)
            cubicTo(w * 0.78f, h * 0.46f, w * 0.82f, h * 0.84f, w * 0.50f, h * 0.86f)
            cubicTo(w * 0.18f, h * 0.84f, w * 0.22f, h * 0.46f, w * 0.50f, h * 0.14f)
            close()
        }
        drawPath(drop, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ListLinesIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.7f.dp.toPx()
        drawLine(color, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.84f, h * 0.26f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), strokeW, StrokeCap.Round)
        drawLine(color, Offset(w * 0.18f, h * 0.74f), Offset(w * 0.64f, h * 0.74f), strokeW, StrokeCap.Round)
    }
}

@Composable
fun BugReportIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()

        // Cuerpo ovalado
        drawOval(
            color = color,
            topLeft = Offset(w * 0.28f, h * 0.34f),
            size = Size(w * 0.44f, h * 0.50f),
            style = Stroke(width = strokeW)
        )
        // Cabeza
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.35f, h * 0.22f),
            size = Size(w * 0.30f, h * 0.24f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Antenas
        drawLine(color, Offset(w * 0.42f, h * 0.24f), Offset(w * 0.30f, h * 0.12f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, h * 0.24f), Offset(w * 0.70f, h * 0.12f), strokeW * 0.9f, StrokeCap.Round)
        // División dorsal
        drawLine(color, Offset(w * 0.50f, h * 0.42f), Offset(w * 0.50f, h * 0.80f), strokeW * 0.8f, StrokeCap.Round)
        // Patas simétricas
        drawLine(color, Offset(w * 0.28f, h * 0.48f), Offset(w * 0.12f, h * 0.42f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.28f, h * 0.62f), Offset(w * 0.10f, h * 0.62f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.28f, h * 0.76f), Offset(w * 0.14f, h * 0.84f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.72f, h * 0.48f), Offset(w * 0.88f, h * 0.42f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.72f, h * 0.62f), Offset(w * 0.90f, h * 0.62f), strokeW * 0.9f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.72f, h * 0.76f), Offset(w * 0.86f, h * 0.84f), strokeW * 0.9f, StrokeCap.Round)
    }
}

@Composable
fun FuelPumpIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.18f, h * 0.20f),
            size = Size(w * 0.44f, h * 0.66f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = Stroke(width = strokeW)
        )
        drawLine(color, Offset(w * 0.26f, h * 0.44f), Offset(w * 0.54f, h * 0.44f), strokeW * 0.9f, StrokeCap.Round)
        val hose = Path().apply {
            moveTo(w * 0.62f, h * 0.38f)
            lineTo(w * 0.78f, h * 0.38f)
            lineTo(w * 0.78f, h * 0.72f)
            quadraticTo(w * 0.78f, h * 0.82f, w * 0.70f, h * 0.82f)
            lineTo(w * 0.62f, h * 0.82f)
        }
        drawPath(hose, color, style = Stroke(strokeW * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun CampTentIcon(
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.6f.dp.toPx()
        val tent = Path().apply {
            moveTo(w * 0.12f, h * 0.82f)
            lineTo(w * 0.50f, h * 0.20f)
            lineTo(w * 0.88f, h * 0.82f)
            close()
        }
        drawPath(tent, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.38f, h * 0.82f), strokeW * 0.85f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.62f, h * 0.82f), strokeW * 0.85f, StrokeCap.Round)
    }
}

@Composable
fun TurnDirectionIcon(
    direction: TurnDirection,
    color: Color = EnduPalette.Accent,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = (w * 0.14f).coerceAtLeast(1.7f.dp.toPx())
        val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val head = w * 0.20f

        when (direction) {
            TurnDirection.STRAIGHT -> {
                val cx = w * 0.50f
                drawLine(color, Offset(cx, h * 0.84f), Offset(cx, h * 0.18f), strokeW, StrokeCap.Round)
                val tip = Path().apply {
                    moveTo(cx - head, h * 0.38f)
                    lineTo(cx, h * 0.16f)
                    lineTo(cx + head, h * 0.38f)
                }
                drawPath(tip, color, style = stroke)
            }
            TurnDirection.RIGHT, TurnDirection.LEFT -> {
                val isRight = direction == TurnDirection.RIGHT
                val stemX = if (isRight) w * 0.30f else w * 0.70f
                val tipX = if (isRight) w * 0.82f else w * 0.18f
                val turnY = h * 0.34f
                val path = Path().apply {
                    moveTo(stemX, h * 0.84f)
                    lineTo(stemX, turnY)
                    lineTo(tipX, turnY)
                }
                drawPath(path, color, style = stroke)
                val dx = if (isRight) -head else head
                val tip = Path().apply {
                    moveTo(tipX + dx, turnY - head)
                    lineTo(tipX, turnY)
                    lineTo(tipX + dx, turnY + head)
                }
                drawPath(tip, color, style = stroke)
            }
            TurnDirection.SLIGHT_RIGHT, TurnDirection.SLIGHT_LEFT -> {
                val isRight = direction == TurnDirection.SLIGHT_RIGHT
                val startX = if (isRight) w * 0.34f else w * 0.66f
                val tipX = if (isRight) w * 0.74f else w * 0.26f
                val tipY = h * 0.20f
                val path = Path().apply {
                    moveTo(startX, h * 0.84f)
                    lineTo(startX, h * 0.50f)
                    lineTo(tipX, tipY)
                }
                drawPath(path, color, style = stroke)
                val tip = Path().apply {
                    moveTo(if (isRight) tipX - head * 1.05f else tipX + head * 1.05f, tipY + head * 0.25f)
                    lineTo(tipX, tipY)
                    lineTo(tipX + (if (isRight) -head * 0.15f else head * 0.15f), tipY + head * 1.15f)
                }
                drawPath(tip, color, style = stroke)
            }
            TurnDirection.SHARP_RIGHT, TurnDirection.SHARP_LEFT -> {
                val isRight = direction == TurnDirection.SHARP_RIGHT
                val stemX = if (isRight) w * 0.30f else w * 0.70f
                val tipX = if (isRight) w * 0.76f else w * 0.24f
                val tipY = h * 0.64f
                val path = Path().apply {
                    moveTo(stemX, h * 0.84f)
                    lineTo(stemX, h * 0.24f)
                    lineTo(tipX, tipY)
                }
                drawPath(path, color, style = stroke)
                val tip = Path().apply {
                    moveTo(if (isRight) tipX - head * 1.05f else tipX + head * 1.05f, tipY - head * 0.15f)
                    lineTo(tipX, tipY)
                    lineTo(tipX + (if (isRight) -head * 0.20f else head * 0.20f), tipY - head * 1.15f)
                }
                drawPath(tip, color, style = stroke)
            }
            TurnDirection.U_TURN -> {
                val path = Path().apply {
                    moveTo(w * 0.30f, h * 0.84f)
                    lineTo(w * 0.30f, h * 0.34f)
                    cubicTo(w * 0.30f, h * 0.14f, w * 0.70f, h * 0.14f, w * 0.70f, h * 0.34f)
                    lineTo(w * 0.70f, h * 0.72f)
                }
                drawPath(path, color, style = stroke)
                val tip = Path().apply {
                    moveTo(w * 0.70f - head * 0.85f, h * 0.56f)
                    lineTo(w * 0.70f, h * 0.74f)
                    lineTo(w * 0.70f + head * 0.85f, h * 0.56f)
                }
                drawPath(tip, color, style = stroke)
            }
            TurnDirection.ROUNDABOUT -> {
                drawCircle(
                    color = color,
                    radius = w * 0.19f,
                    center = Offset(w * 0.50f, h * 0.48f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.50f, h * 0.86f), Offset(w * 0.50f, h * 0.67f), strokeW, StrokeCap.Round)
                drawLine(color, Offset(w * 0.69f, h * 0.48f), Offset(w * 0.86f, h * 0.48f), strokeW, StrokeCap.Round)
                val tip = Path().apply {
                    moveTo(w * 0.75f, h * 0.37f)
                    lineTo(w * 0.88f, h * 0.48f)
                    lineTo(w * 0.75f, h * 0.59f)
                }
                drawPath(tip, color, style = stroke)
            }
            TurnDirection.ARRIVE -> {
                drawCircle(
                    color = color,
                    radius = w * 0.24f,
                    center = Offset(w * 0.50f, h * 0.44f),
                    style = stroke
                )
                drawCircle(
                    color = color,
                    radius = w * 0.08f,
                    center = Offset(w * 0.50f, h * 0.44f)
                )
                drawLine(color, Offset(w * 0.50f, h * 0.68f), Offset(w * 0.50f, h * 0.86f), strokeW, StrokeCap.Round)
            }
        }
    }
}

@Composable
fun WaypointCategoryIcon(
    categoryId: String,
    color: Color = EnduPalette.TextPrimary,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    when (categoryId) {
        "gate" -> GateBarrierIcon(color = color, modifier = modifier, size = size)
        "rock" -> EnduroMountainIcon(color = color, modifier = modifier, size = size)
        "water" -> WaterDropIcon(color = color, modifier = modifier, size = size)
        "danger" -> WarningTriangleIcon(color = color, modifier = modifier, size = size)
        "fuel" -> FuelPumpIcon(color = color, modifier = modifier, size = size)
        "camp" -> CampTentIcon(color = color, modifier = modifier, size = size)
        else -> QuickPinIcon(color = color, modifier = modifier, size = size)
    }
}

@Composable
fun StarRatingIcon(
    color: Color = EnduPalette.Warning,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.52f
        val outerR = minOf(w, h) * 0.44f
        val innerR = outerR * 0.44f
        val path = Path()
        for (i in 0 until 10) {
            val angleDeg = -90.0 + i * 36.0
            val angleRad = angleDeg * kotlin.math.PI / 180.0
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + (r * kotlin.math.cos(angleRad)).toFloat()
            val y = cy + (r * kotlin.math.sin(angleRad)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path = path, color = color)
    }
}




