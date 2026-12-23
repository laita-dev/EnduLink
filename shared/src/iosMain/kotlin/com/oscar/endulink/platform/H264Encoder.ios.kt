package com.oscar.endulink.platform

import com.oscar.endulink.bike.AndroidVideoEncoderMode
import com.oscar.endulink.bike.BikePicture
import com.oscar.endulink.bike.PictureRequest
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.*
import kotlinx.datetime.Clock

/**
 * Puente nativo hacia VideoToolbox (hardware H.264 de Apple en iOS).
 * Se registra al arrancar `iOSApp.swift`.
 * Usa tipos primitivos (`Int`, `Long`, `Boolean`, `String?`) y puntero en memoria fijada (zero-copy)
 * para máxima velocidad y compatibilidad 100% garantizada con Swift.
 */
interface IosH264HardwareBridge {
    fun startSession(width: Int, height: Int, fps: Int, bitrateBps: Int, useMainProfile: Boolean): Boolean
    fun updateBitrate(bitrateBps: Int)
    fun encodeRgbaPtr(rgbaPtr: Long, width: Int, height: Int, ptsMs: Long, forceKeyFrame: Boolean): String?
    fun encodeBgraInto(
        bgraPtr: Long,
        width: Int,
        height: Int,
        ptsMs: Long,
        forceKeyFrame: Boolean,
        outPtr: Long,
        outCapacity: Int
    ): Int
    fun stopSession()
    fun setKeepAlive(active: Boolean)
}

object IosH264BridgeHolder {
    @Volatile
    var bridge: IosH264HardwareBridge? = null
}

@OptIn(ExperimentalForeignApi::class)
actual class PlatformH264Encoder actual constructor(
    private val customBitrateKbps: () -> Int,
    private val renderFrameRgba: (width: Int, height: Int) -> ByteArray?,
    private val renderFrameBgraInts: ((width: Int, height: Int) -> IntArray?)?,
    @Suppress("unused")
    private val renderFrameToNativeCanvas: ((nativeCanvas: Any, width: Int, height: Int) -> Boolean)?,
    @Suppress("unused")
    private val preferredEncoderMode: () -> AndroidVideoEncoderMode,
    @Suppress("unused")
    private val preferSurfaceInAuto: () -> Boolean,
    private val adaptiveIdleFpsEnabled: () -> Boolean,
    private val isMotionOrSceneActive: () -> Boolean,
    private val useExperimentalMainProfile: () -> Boolean,
    private val onStats: ((EncoderStats) -> Unit)?,
    private val log: (String) -> Unit
) : BikePicture {

    @Volatile
    private var isRunning = false

    @Volatile
    private var forceNextKeyFrame = true

    @Volatile
    private var waitingForWholeFrame = true

    private val bitrateController = AdaptiveBitrateController()

    @Volatile
    private var appliedBitrateBps = AdaptiveBitrateController.DEFAULT_AUTO_BITRATE_BPS

    @Volatile
    private var lastQueuedFrameMs = 0L

    @Volatile
    private var lastForcedKeyMs = 0L

    private val queueLock = SynchronizedLock()
    private val chunkQueue = ArrayDeque<ByteArray>()
    private var encoderJob: Job? = null
    private var encodedOutBuffer = ByteArray(1024 * 1024)

    companion object {
        private const val MAX_BACKLOG = 2
        private const val STALE_FRAME_TIMEOUT_MS = 450L
        private const val MIN_FORCED_KEY_INTERVAL_MS = 1000L
        private const val KEYFRAME_INTERVAL_MS = 4000L
        private const val IDLE_FRAME_INTERVAL_MS = 333L
        private const val IDLE_WAKE_SLICE_MS = 25L
    }

    actual override fun start(request: PictureRequest): Boolean {
        stop()
        val width = request.encodedWidth
        val height = request.encodedHeight
        val fps = if (request.fps in 5..30) request.fps else 15
        val allowAdaptiveIdle = request.fps <= 0
        val useMain = useExperimentalMainProfile()
        val customBit = customBitrateKbps()
        val bitrate = bitrateController.reset(request, customBit)
        appliedBitrateBps = bitrate

        if (customBit > 0 && customBit * 1000 > bitrate) {
            log("Ajustando bitrate solicitado (${customBit} kbps) al techo óptimo del TFT (${bitrate / 1000} kbps)")
        }

        val hwBridge = IosH264BridgeHolder.bridge
        if (hwBridge == null) {
            log("Error H264Encoder iOS: Puente VideoToolbox no registrado")
            return false
        }

        val ok = hwBridge.startSession(width, height, fps, bitrate, useMain)
        if (!ok) {
            log("Fallo al iniciar VideoToolbox H.264 en iOS (${width}x${height})")
            return false
        }

        isRunning = true
        forceNextKeyFrame = true
        waitingForWholeFrame = true
        lastQueuedFrameMs = 0L
        lastForcedKeyMs = 0L
        queueLock.withLock { chunkQueue.clear() }

        encoderJob = CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            runEncodingLoop(hwBridge, width, height, fps, allowAdaptiveIdle)
        }
        val profileLabel = if (useMain) "Main" else "Baseline"
        val idleLabel = if (allowAdaptiveIdle && adaptiveIdleFpsEnabled()) "on" else "off"
        log("VideoToolbox H.264 iniciado en iOS: ${width}x${height} a $fps FPS, ${bitrate / 1000} kbps · perfil=$profileLabel · I-frame=4s · idleFPS=$idleLabel")
        return true
    }

    actual override fun fresh() {
        queueLock.withLock {
            chunkQueue.clear()
            waitingForWholeFrame = true
            lastQueuedFrameMs = 0L
        }
        forceNextKeyFrame = true
    }

    actual override fun next(waitMs: Int): ByteArray? {
        val deadline = Clock.System.now().toEpochMilliseconds() + waitMs.coerceAtLeast(5)
        while (isRunning) {
            val item = queueLock.withLock {
                if (chunkQueue.isNotEmpty()) {
                    val first = chunkQueue.removeFirst()
                    if (chunkQueue.isEmpty()) lastQueuedFrameMs = 0L
                    first
                } else {
                    null
                }
            }
            if (item != null) return item
            if (Clock.System.now().toEpochMilliseconds() >= deadline) break
            platformSleep(2)
        }
        return null
    }

    actual override fun onFrameSent(bytes: Int, sendDurationMs: Long) {
        val nextBps = bitrateController.onFrameSent(sendDurationMs)
        if (bitrateController.shouldApplyToHardware(appliedBitrateBps)) {
            applyDynamicBitrate(nextBps)
        }
    }

    actual fun refreshTargetBitrate() {
        val customBit = customBitrateKbps()
        val nextBps = bitrateController.updateUserPreference(customBit)
        if (isRunning) {
            applyDynamicBitrate(nextBps)
            log("Bitrate VideoToolbox actualizado en caliente: ${nextBps / 1000} kbps")
        }
    }

    private fun applyDynamicBitrate(targetBps: Int) {
        if (!isRunning) return
        try {
            IosH264BridgeHolder.bridge?.updateBitrate(targetBps)
            appliedBitrateBps = targetBps
        } catch (_: Exception) {}
    }

    actual override fun stop() {
        isRunning = false
        encoderJob?.cancel()
        encoderJob = null
        try {
            IosH264BridgeHolder.bridge?.stopSession()
        } catch (_: Exception) {}
        queueLock.withLock { chunkQueue.clear() }
    }

    private suspend fun runEncodingLoop(
        hwBridge: IosH264HardwareBridge,
        width: Int,
        height: Int,
        fps: Int,
        allowAdaptiveIdle: Boolean
    ) {
        val activeFrameIntervalMs = (1000L / fps.coerceAtLeast(5)).coerceAtLeast(16L)
        var frameIndex = 0L
        var windowStartMs = Clock.System.now().toEpochMilliseconds()
        val streamStartMs = windowStartMs
        var lastPtsMs = -1L
        var lastPeriodicKeyMs = windowStartMs
        var nextTargetMs = windowStartMs
        var bytesEncodedWindow = 0L
        var framesEncodedWindow = 0
        var loggedFirstFrame = false

        while (isRunning && currentCoroutineContext().isActive) {
            try {
                if (bitrateController.shouldApplyToHardware(appliedBitrateBps)) {
                    applyDynamicBitrate(bitrateController.currentTargetBps())
                }

                // Control de contrapresión (backpressure): no sobreproducir ni forzar tormentas de I-frames
                // mientras el TFT aún no haya consumido la trama recién codificada.
                val nowPre = Clock.System.now().toEpochMilliseconds()
                var shouldWaitForPull = false
                queueLock.withLock {
                    if (chunkQueue.isNotEmpty()) {
                        val age = if (lastQueuedFrameMs > 0L) nowPre - lastQueuedFrameMs else 0L
                        if (age < STALE_FRAME_TIMEOUT_MS) {
                            shouldWaitForPull = true
                        } else {
                            chunkQueue.clear()
                            lastQueuedFrameMs = 0L
                            waitingForWholeFrame = true
                            if (nowPre - lastForcedKeyMs >= MIN_FORCED_KEY_INTERVAL_MS) {
                                lastForcedKeyMs = nowPre
                                forceNextKeyFrame = true
                            }
                        }
                    }
                }
                if (shouldWaitForPull) {
                    val windowElapsed = nowPre - windowStartMs
                    if (windowElapsed >= 1000L) {
                        val actualFps = (framesEncodedWindow * 1000.0) / windowElapsed.toDouble()
                        val actualKbps = ((bytesEncodedWindow * 8L) / windowElapsed).toInt()
                        onStats?.invoke(EncoderStats(fps = actualFps, bitrateKbps = actualKbps))
                        windowStartMs = nowPre
                        bytesEncodedWindow = 0L
                        framesEncodedWindow = 0
                    }
                    delay(10L)
                    continue
                }

                val bgraInts = renderFrameBgraInts?.invoke(width, height)
                var chunk: ByteArray? = null
                val rawPtsMs = (nowPre - streamStartMs).coerceAtLeast(0L)
                val ptsMs = if (rawPtsMs > lastPtsMs) rawPtsMs else lastPtsMs + 1L

                if (bgraInts != null && bgraInts.size >= width * height) {
                    val wantKey = forceNextKeyFrame || waitingForWholeFrame || (nowPre - lastPeriodicKeyMs >= KEYFRAME_INTERVAL_MS)
                    forceNextKeyFrame = false
                    if (wantKey) {
                        lastForcedKeyMs = nowPre
                        lastPeriodicKeyMs = nowPre
                    }

                    val written = bgraInts.usePinned { pinnedBg ->
                        val bgraPtr = pinnedBg.addressOf(0).toLong()
                        encodedOutBuffer.usePinned { pinnedOut ->
                            val outPtr = pinnedOut.addressOf(0).toLong()
                            hwBridge.encodeBgraInto(
                                bgraPtr = bgraPtr,
                                width = width,
                                height = height,
                                ptsMs = ptsMs,
                                forceKeyFrame = wantKey,
                                outPtr = outPtr,
                                outCapacity = encodedOutBuffer.size
                            )
                        }
                    }
                    if (written > 0) {
                        chunk = encodedOutBuffer.copyOf(written)
                    } else if (written < 0) {
                        // Si un I-frame excepcional excediera 1 MB, redimensionamos el buffer para el siguiente frame
                        val needed = (-written).coerceAtMost(4 * 1024 * 1024)
                        if (needed > encodedOutBuffer.size) {
                            encodedOutBuffer = ByteArray(needed)
                        }
                        forceNextKeyFrame = true
                    }
                    lastPtsMs = ptsMs
                    frameIndex++
                } else {
                    val rgba = renderFrameRgba(width, height)
                    if (rgba != null && rgba.size >= width * height * 4) {
                        val wantKey = forceNextKeyFrame || waitingForWholeFrame || (nowPre - lastPeriodicKeyMs >= KEYFRAME_INTERVAL_MS)
                        forceNextKeyFrame = false
                        if (wantKey) {
                            lastForcedKeyMs = nowPre
                            lastPeriodicKeyMs = nowPre
                        }

                        val encodedB64 = rgba.usePinned { pinned ->
                            val ptrAddr = pinned.addressOf(0).toLong()
                            hwBridge.encodeRgbaPtr(ptrAddr, width, height, ptsMs, wantKey)
                        }
                        if (!encodedB64.isNullOrEmpty()) {
                            chunk = decodeBase64Fast(encodedB64)
                        }
                        lastPtsMs = ptsMs
                        frameIndex++
                    }
                }

                if (chunk != null && chunk.isNotEmpty()) {
                    val encodedAt = Clock.System.now().toEpochMilliseconds()
                    queueLock.withLock {
                        if (chunkQueue.size >= MAX_BACKLOG) {
                            chunkQueue.clear()
                        }
                        waitingForWholeFrame = false
                        if (chunkQueue.isEmpty()) {
                            lastQueuedFrameMs = encodedAt
                        }
                        chunkQueue.addLast(chunk)
                    }
                    if (!loggedFirstFrame) {
                        loggedFirstFrame = true
                        log("VideoToolbox: primera trama H.264 codificada (${chunk.size} bytes)")
                    }
                    bytesEncodedWindow += chunk.size
                    framesEncodedWindow++
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                log("Error en frame H.264 iOS: ${e.message}")
            }

            val now = Clock.System.now().toEpochMilliseconds()
            val windowElapsed = now - windowStartMs
            if (windowElapsed >= 1000L) {
                val actualFps = (framesEncodedWindow * 1000.0) / windowElapsed.toDouble()
                val actualKbps = ((bytesEncodedWindow * 8L) / windowElapsed).toInt()
                onStats?.invoke(EncoderStats(fps = actualFps, bitrateKbps = actualKbps))
                windowStartMs = now
                bytesEncodedWindow = 0L
                framesEncodedWindow = 0
            }

            val isIdleNow = allowAdaptiveIdle &&
                frameIndex >= 10L &&
                adaptiveIdleFpsEnabled() &&
                !isMotionOrSceneActive()
            val targetIntervalMs = if (isIdleNow) IDLE_FRAME_INTERVAL_MS else activeFrameIntervalMs

            nextTargetMs += targetIntervalMs
            if (now > nextTargetMs + activeFrameIntervalMs) {
                nextTargetMs = now + targetIntervalMs
            }
            if (isIdleNow) {
                while (isRunning && currentCoroutineContext().isActive) {
                    val rem = nextTargetMs - Clock.System.now().toEpochMilliseconds()
                    if (rem <= 0L) break
                    if (!adaptiveIdleFpsEnabled() || isMotionOrSceneActive()) {
                        nextTargetMs = Clock.System.now().toEpochMilliseconds()
                        break
                    }
                    delay(minOf(rem, IDLE_WAKE_SLICE_MS))
                }
            } else {
                val sleepTime = nextTargetMs - now
                if (sleepTime > 0) {
                    delay(sleepTime)
                }
            }
        }
    }

    private fun rgbaToYuv420SemiPlanar(rgba: ByteArray, yuv: ByteArray, width: Int, height: Int) {
        val frameSize = width * height
        var yIndex = 0
        var uvIndex = frameSize
        var rgbaIndex = 0

        for (j in 0 until height) {
            for (i in 0 until width) {
                val r = rgba[rgbaIndex].toInt() and 0xFF
                val g = rgba[rgbaIndex + 1].toInt() and 0xFF
                val b = rgba[rgbaIndex + 2].toInt() and 0xFF
                rgbaIndex += 4

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yuv[yIndex++] = y.coerceIn(0, 255).toByte()

                if (j % 2 == 0 && i % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    yuv[uvIndex++] = u.coerceIn(0, 255).toByte()
                    yuv[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
    }

    private fun decodeBase64Fast(input: String): ByteArray {
        val len = input.length
        if (len == 0) return ByteArray(0)
        var pad = 0
        if (len >= 1 && input[len - 1] == '=') pad++
        if (len >= 2 && input[len - 2] == '=') pad++
        val outLen = (len * 3) / 4 - pad
        if (outLen <= 0) return ByteArray(0)
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i + 3 < len) {
            val b0 = b64Val(input[i])
            val b1 = b64Val(input[i + 1])
            val b2 = b64Val(input[i + 2])
            val b3 = b64Val(input[i + 3])
            i += 4
            val triplet = (b0 shl 18) or (b1 shl 12) or (b2 shl 6) or b3
            if (outIdx < outLen) out[outIdx++] = ((triplet shr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triplet shr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triplet and 0xFF).toByte()
        }
        return out
    }

    private fun b64Val(c: Char): Int = when (c) {
        in 'A'..'Z' -> c.code - 'A'.code
        in 'a'..'z' -> c.code - 'a'.code + 26
        in '0'..'9' -> c.code - '0'.code + 52
        '+' -> 62
        '/' -> 63
        else -> 0
    }
}
