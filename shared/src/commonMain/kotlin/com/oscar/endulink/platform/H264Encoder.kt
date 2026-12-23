package com.oscar.endulink.platform

import com.oscar.endulink.bike.AndroidVideoEncoderMode
import com.oscar.endulink.bike.BikePicture
import com.oscar.endulink.bike.PictureRequest
import kotlinx.datetime.Clock
import kotlin.math.abs

/**
 * Controlador adaptativo de bitrate H.264 compartido entre Android (MediaCodec) e iOS (VideoToolbox).
 *
 * - Respeta el techo de buffer VBV del receptor Carbit / EasyConn (p. ej. 0x400000 = 4.19 Mbps en Rieju 307,
 *   o el `request.bitRate` explícito si la pantalla reporta un decodificador menor) para evitar que seleccionar
 *   el bitrate máximo desborde el buffer del cuadro TFT.
 * - Monitoriza el tiempo real de escritura TCP (`onFrameSent`): si el enlace Wi-Fi sufre interferencias y el
 *   envío empieza a bloquearse (> 75-140 ms), reduce dinámicamente el bitrate antes de que se agote el timeout
 *   de los sockets o se pierdan los heartbeats PXC/RV, y recupera suavemente cuando el canal vuelve a ir fluido.
 */
class AdaptiveBitrateController(
    private val minBitrateBps: Int = MIN_BITRATE_BPS
) {
    private val lock = SynchronizedLock()
    private var activeRequest: PictureRequest? = null
    private var ceilingBitrateBps: Int = DEFAULT_AUTO_BITRATE_BPS
    private var targetBitrateBps: Int = DEFAULT_AUTO_BITRATE_BPS
    private var consecutiveSlowSends: Int = 0
    private var consecutiveFastSends: Int = 0
    private var lastAdjustmentMs: Long = 0L

    companion object {
        const val MIN_BITRATE_BPS = 900_000
        const val DEFAULT_AUTO_BITRATE_BPS = 2_500_000
        const val CARBIT_SD_VBV_MAX_BPS = 4_194_304 // 4 * 1024 * 1024 (límite nativo ring-buffer EasyConn 592x816)
        const val CARBIT_HD_VBV_MAX_BPS = 4_800_000
        const val SIGNIFICANT_DELTA_BPS = 150_000

        fun computeCeilingBps(request: PictureRequest, customBitrateKbps: Int): Int {
            val pixels = (request.encodedWidth * request.encodedHeight).coerceAtLeast(1)
            val defaultHwCap = if (pixels <= 600_000) CARBIT_SD_VBV_MAX_BPS else CARBIT_HD_VBV_MAX_BPS
            val tftSafeCap = if (request.hasExplicitBitRate && request.bitRate > 500_000) {
                request.bitRate.coerceIn(1_500_000, CARBIT_HD_VBV_MAX_BPS)
            } else {
                defaultHwCap
            }

            return if (customBitrateKbps <= 0) {
                // Modo Auto: 2.5 Mbps nominales (o el límite del TFT si es inferior), equilibrio óptimo nitidez/aire Wi-Fi
                val desiredAuto = if (request.hasExplicitBitRate && request.bitRate in 800_000..DEFAULT_AUTO_BITRATE_BPS) {
                    request.bitRate
                } else {
                    DEFAULT_AUTO_BITRATE_BPS
                }
                desiredAuto.coerceIn(MIN_BITRATE_BPS, tftSafeCap)
            } else {
                val desiredManual = customBitrateKbps * 1000
                desiredManual.coerceIn(MIN_BITRATE_BPS, tftSafeCap)
            }
        }
    }

    fun reset(request: PictureRequest, customBitrateKbps: Int): Int = lock.withLock {
        activeRequest = request
        val ceiling = computeCeilingBps(request, customBitrateKbps)
        ceilingBitrateBps = ceiling
        targetBitrateBps = ceiling
        consecutiveSlowSends = 0
        consecutiveFastSends = 0
        lastAdjustmentMs = 0L
        targetBitrateBps
    }

    fun updateUserPreference(customBitrateKbps: Int): Int = lock.withLock {
        val req = activeRequest ?: return@withLock targetBitrateBps
        val newCeiling = computeCeilingBps(req, customBitrateKbps)
        ceilingBitrateBps = newCeiling
        targetBitrateBps = newCeiling
        consecutiveSlowSends = 0
        consecutiveFastSends = 0
        lastAdjustmentMs = 0L
        targetBitrateBps
    }

    fun currentTargetBps(): Int = lock.withLock { targetBitrateBps }

    fun currentCeilingBps(): Int = lock.withLock { ceilingBitrateBps }

    fun onFrameSent(
        sendDurationMs: Long,
        nowMs: Long = Clock.System.now().toEpochMilliseconds()
    ): Int = lock.withLock {
        when {
            sendDurationMs >= 140L -> {
                consecutiveFastSends = 0
                consecutiveSlowSends++
                if (nowMs - lastAdjustmentMs >= 350L) {
                    targetBitrateBps = ((targetBitrateBps * 70L) / 100L).toInt().coerceAtLeast(minBitrateBps)
                    lastAdjustmentMs = nowMs
                    consecutiveSlowSends = 0
                }
            }
            sendDurationMs >= 75L -> {
                consecutiveFastSends = 0
                consecutiveSlowSends++
                if (consecutiveSlowSends >= 2 && nowMs - lastAdjustmentMs >= 450L) {
                    targetBitrateBps = ((targetBitrateBps * 82L) / 100L).toInt().coerceAtLeast(minBitrateBps)
                    lastAdjustmentMs = nowMs
                    consecutiveSlowSends = 0
                }
            }
            sendDurationMs <= 28L -> {
                consecutiveSlowSends = 0
                if (targetBitrateBps < ceilingBitrateBps) {
                    consecutiveFastSends++
                    if (consecutiveFastSends >= 24 && nowMs - lastAdjustmentMs >= 1500L) {
                        val step = maxOf((targetBitrateBps * 15) / 100, 220_000)
                        targetBitrateBps = (targetBitrateBps + step).coerceAtMost(ceilingBitrateBps)
                        lastAdjustmentMs = nowMs
                        consecutiveFastSends = 0
                    }
                }
            }
            else -> {
                consecutiveSlowSends = 0
                consecutiveFastSends = 0
            }
        }
        targetBitrateBps
    }

    fun shouldApplyToHardware(appliedBps: Int): Boolean = lock.withLock {
        abs(targetBitrateBps - appliedBps) >= SIGNIFICANT_DELTA_BPS
    }
}

/**
 * Interfaz nativa de codificación de vídeo H.264 por hardware a 15 FPS para la pantalla TFT de la moto.
 * - Android: Acelerado por MediaCodec (OMX/C2).
 * - iOS: Acelerado por VideoToolbox (VTCompressionSession).
 */
expect class PlatformH264Encoder(
    customBitrateKbps: () -> Int = { 0 },
    renderFrameRgba: (width: Int, height: Int) -> ByteArray?,
    renderFrameBgraInts: ((width: Int, height: Int) -> IntArray?)? = null,
    renderFrameToNativeCanvas: ((nativeCanvas: Any, width: Int, height: Int) -> Boolean)? = null,
    preferredEncoderMode: () -> AndroidVideoEncoderMode = { AndroidVideoEncoderMode.AUTO },
    preferSurfaceInAuto: () -> Boolean = { false },
    adaptiveIdleFpsEnabled: () -> Boolean = { true },
    isMotionOrSceneActive: () -> Boolean = { true },
    useExperimentalMainProfile: () -> Boolean = { false },
    onStats: ((EncoderStats) -> Unit)? = null,
    log: (String) -> Unit = {}
) : BikePicture {
    override fun start(request: PictureRequest): Boolean
    override fun fresh()
    override fun next(waitMs: Int): ByteArray?
    override fun onFrameSent(bytes: Int, sendDurationMs: Long)
    fun refreshTargetBitrate()
    override fun stop()
}
