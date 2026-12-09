package com.oscar.endulink.platform

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import com.oscar.endulink.bike.BikePicture
import com.oscar.endulink.bike.PictureRequest
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

actual class PlatformH264Encoder actual constructor(
    private val customBitrateKbps: () -> Int,
    private val renderFrameRgba: (width: Int, height: Int) -> ByteArray?,
    @Suppress("unused")
    private val renderFrameBgraInts: ((width: Int, height: Int) -> IntArray?)?,
    private val onStats: ((EncoderStats) -> Unit)?,
    private val log: (String) -> Unit
) : BikePicture {

    private val codecLock = Any()
    private var codec: MediaCodec? = null
    @kotlin.concurrent.Volatile
    private var isRunning = false
    private val chunkQueue = LinkedBlockingQueue<ByteArray>(MAX_BACKLOG)
    private var encoderJob: Job? = null
    private var spsPps: ByteArray? = null
    private var bytesEncodedWindow = 0L
    private var framesEncodedWindow = 0
    private var windowStartMs = 0L

    private val bitrateController = AdaptiveBitrateController()
    @kotlin.concurrent.Volatile
    private var appliedBitrateBps = AdaptiveBitrateController.DEFAULT_AUTO_BITRATE_BPS
    @kotlin.concurrent.Volatile
    private var lastQueuedFrameMs = 0L
    @kotlin.concurrent.Volatile
    private var lastForcedSyncMs = 0L

    companion object {
        private const val MIME_TYPE = "video/avc"
        private const val MAX_BACKLOG = 2
        private const val STALE_FRAME_TIMEOUT_MS = 450L
        private const val MIN_FORCED_SYNC_INTERVAL_MS = 1000L
    }

    actual override fun start(request: PictureRequest): Boolean {
        stop()
        val width = request.encodedWidth
        val height = request.encodedHeight
        val fps = if (request.fps in 5..30) request.fps else 15
        val customBit = customBitrateKbps()
        val bitrate = bitrateController.reset(request, customBit)
        appliedBitrateBps = bitrate

        if (customBit > 0 && customBit * 1000 > bitrate) {
            log("Ajustando bitrate solicitado (${customBit} kbps) al techo óptimo del TFT (${bitrate / 1000} kbps)")
        }

        return try {
            val encoder = createAndStartEncoder(width, height, fps, bitrate)
            codec = encoder
            isRunning = true
            spsPps = null
            chunkQueue.clear()
            lastQueuedFrameMs = 0L
            lastForcedSyncMs = 0L

            encoderJob = CoroutineScope(Dispatchers.Default).launch {
                runEncodingLoop(width, height, fps)
            }
            log("MediaCodec H.264 iniciado: ${width}x${height} a $fps FPS, ${bitrate / 1000} kbps")
            true
        } catch (e: Exception) {
            log("Fallo al iniciar MediaCodec H.264: ${e.message}")
            stop()
            false
        }
    }

    private fun createAndStartEncoder(width: Int, height: Int, fps: Int, bitrate: Int): MediaCodec {
        // 1. Intentar perfil Baseline + CBR + 0 B-frames (elimina picos VBR en I-frames y latencia de reordenación)
        try {
            val encoder = MediaCodec.createEncoderByType(MIME_TYPE)
            try {
                val caps = runCatching { encoder.codecInfo.getCapabilitiesForType(MIME_TYPE) }.getOrNull()
                val encCaps = caps?.encoderCapabilities
                val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)

                    if (encCaps != null) {
                        when {
                            encCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) ->
                                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                            encCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) ->
                                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                        }
                    }

                    val profiles = caps?.profileLevels
                    if (profiles != null) {
                        val hasConstrained = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
                            profiles.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline }
                        val hasBaseline = profiles.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline }
                        val chosenProfile = when {
                            hasConstrained -> MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline
                            hasBaseline -> MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline
                            else -> 0
                        }
                        if (chosenProfile != 0) {
                            setInteger(MediaFormat.KEY_PROFILE, chosenProfile)
                            val maxLevel = profiles
                                .filter { it.profile == chosenProfile }
                                .maxOfOrNull { it.level } ?: 0
                            if (maxLevel > 0) {
                                val targetLevel = minOf(maxLevel, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
                                setInteger(MediaFormat.KEY_LEVEL, targetLevel)
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    }
                    setInteger(MediaFormat.KEY_PRIORITY, 0)
                    setInteger(MediaFormat.KEY_OPERATING_RATE, fps)
                }
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                return encoder
            } catch (inner: Exception) {
                runCatching { encoder.release() }
                throw inner
            }
        } catch (_: Exception) {
            // 2. Fallback universal garantizado si el SoC rechaza claves opcionales de perfil/latencia
            val fallbackEncoder = MediaCodec.createEncoderByType(MIME_TYPE)
            val basicFormat = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            fallbackEncoder.configure(basicFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            fallbackEncoder.start()
            return fallbackEncoder
        }
    }

    actual override fun fresh() {
        chunkQueue.clear()
        lastQueuedFrameMs = 0L
        forceKeyFrame(respectCooldown = false)
    }

    actual override fun next(waitMs: Int): ByteArray? {
        return try {
            chunkQueue.poll(waitMs.toLong(), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            null
        }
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
            log("Bitrate H.264 actualizado en caliente: ${nextBps / 1000} kbps")
        }
    }

    private fun applyDynamicBitrate(targetBps: Int) {
        synchronized(codecLock) {
            if (!isRunning) return
            val active = codec ?: return
            try {
                val params = Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, targetBps)
                }
                active.setParameters(params)
                appliedBitrateBps = targetBps
            } catch (_: Exception) {}
        }
    }

    actual override fun stop() {
        isRunning = false
        encoderJob?.cancel()
        encoderJob = null
        synchronized(codecLock) {
            val active = codec
            codec = null
            if (active != null) {
                try {
                    active.stop()
                } catch (_: Exception) {}
                try {
                    active.release()
                } catch (_: Exception) {}
            }
        }
        chunkQueue.clear()
    }

    private fun forceKeyFrame(respectCooldown: Boolean = true) {
        val now = SystemClock.elapsedRealtime()
        if (respectCooldown && now - lastForcedSyncMs < MIN_FORCED_SYNC_INTERVAL_MS) return
        synchronized(codecLock) {
            if (!isRunning) return
            try {
                val params = Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                }
                codec?.setParameters(params)
                lastForcedSyncMs = now
            } catch (_: Exception) {}
        }
    }

    private suspend fun runEncodingLoop(width: Int, height: Int, fps: Int) {
        var frameIndex = 0L
        val yuvBuffer = ByteArray(width * height * 3 / 2)
        val bufferInfo = MediaCodec.BufferInfo()
        val frameIntervalMs = (1000L / fps.coerceAtLeast(5)).coerceAtLeast(16L)
        windowStartMs = SystemClock.elapsedRealtime()
        var nextTargetMs = windowStartMs
        bytesEncodedWindow = 0L
        framesEncodedWindow = 0

        try {
            while (isRunning && currentCoroutineContext().isActive) {
                drainOutput(bufferInfo, initialWaitUs = 0L)

                if (bitrateController.shouldApplyToHardware(appliedBitrateBps)) {
                    applyDynamicBitrate(bitrateController.currentTargetBps())
                }

                // Control de contrapresión (backpressure): si ya hay una trama lista sin consumir por el TFT,
                // esperamos a que la pida en lugar de sobreproducir, descartar P-frames y desatar tormentas de I-frames.
                if (chunkQueue.isNotEmpty()) {
                    val nowPre = SystemClock.elapsedRealtime()
                    val queuedAge = if (lastQueuedFrameMs > 0L) nowPre - lastQueuedFrameMs else 0L
                    if (queuedAge < STALE_FRAME_TIMEOUT_MS) {
                        reportStatsIfDue(nowPre)
                        delay(10L)
                        continue
                    } else {
                        // Solo si el receptor lleva >450 ms sin recoger la trama, renovamos con un I-frame limpio
                        chunkQueue.clear()
                        lastQueuedFrameMs = 0L
                        forceKeyFrame(respectCooldown = true)
                    }
                }

                val rgba = try {
                    renderFrameRgba(width, height)
                } catch (_: Exception) {
                    null
                }

                if (!isRunning) break

                if (rgba != null && rgba.size >= width * height * 4) {
                    rgbaToYuv420SemiPlanar(rgba, yuvBuffer, width, height)
                    feedInput(yuvBuffer, frameIndex * 1_000_000L / fps)
                    frameIndex++
                }

                drainOutput(bufferInfo, initialWaitUs = 12_000L)

                val now = SystemClock.elapsedRealtime()
                reportStatsIfDue(now)

                nextTargetMs += frameIntervalMs
                if (now > nextTargetMs + frameIntervalMs) {
                    nextTargetMs = now + frameIntervalMs
                }
                val sleepTime = nextTargetMs - now
                if (sleepTime > 0) {
                    delay(sleepTime)
                }
            }
        } catch (_: CancellationException) {
            // Cierre normal de la corrutina
        } catch (e: Exception) {
            if (isRunning) {
                log("Error en bucle H.264: ${e.message}")
            }
        }
    }

    private fun reportStatsIfDue(now: Long) {
        val windowElapsed = now - windowStartMs
        if (windowElapsed >= 1000L) {
            val actualFps = (framesEncodedWindow * 1000.0) / windowElapsed.toDouble()
            val actualKbps = ((bytesEncodedWindow * 8L) / windowElapsed).toInt()
            onStats?.invoke(EncoderStats(fps = actualFps, bitrateKbps = actualKbps))
            windowStartMs = now
            bytesEncodedWindow = 0L
            framesEncodedWindow = 0
        }
    }

    private fun feedInput(yuv: ByteArray, ptsUs: Long) {
        synchronized(codecLock) {
            if (!isRunning) return
            val encoder = codec ?: return
            try {
                val inIndex = encoder.dequeueInputBuffer(10_000L)
                if (inIndex >= 0) {
                    val buffer: ByteBuffer = encoder.getInputBuffer(inIndex) ?: return
                    buffer.clear()
                    buffer.put(yuv)
                    encoder.queueInputBuffer(inIndex, 0, yuv.size, ptsUs, 0)
                }
            } catch (_: Exception) {}
        }
    }

    private fun drainOutput(bufferInfo: MediaCodec.BufferInfo, initialWaitUs: Long = 0L) {
        synchronized(codecLock) {
            if (!isRunning) return
            val encoder = codec ?: return
            var waitUs = initialWaitUs
            try {
                while (isRunning) {
                    val outIndex = encoder.dequeueOutputBuffer(bufferInfo, waitUs)
                    waitUs = 0L
                    if (outIndex >= 0) {
                        val outBuffer = encoder.getOutputBuffer(outIndex)
                        if (outBuffer == null) {
                            encoder.releaseOutputBuffer(outIndex, false)
                            continue
                        }
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isKey = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0

                        outBuffer.position(bufferInfo.offset)
                        outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        val chunk = ByteArray(bufferInfo.size)
                        outBuffer.get(chunk)

                        if (isConfig) {
                            spsPps = chunk
                        } else {
                            val finalPayload = if (isKey && spsPps != null) {
                                val combined = ByteArray(spsPps!!.size + chunk.size)
                                spsPps!!.copyInto(combined, 0)
                                chunk.copyInto(combined, spsPps!!.size)
                                combined
                            } else {
                                chunk
                            }

                            if (chunkQueue.remainingCapacity() == 0) {
                                if (isKey) {
                                    // Un nuevo I-frame es autónomo: vaciar cola previa sin romper referencias
                                    chunkQueue.clear()
                                    chunkQueue.offer(finalPayload)
                                    lastQueuedFrameMs = SystemClock.elapsedRealtime()
                                } else {
                                    // Si excepcionalmente salieran >2 tramas de golpe, vaciar y pedir próximo I-frame con cooldown
                                    chunkQueue.clear()
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastForcedSyncMs >= MIN_FORCED_SYNC_INTERVAL_MS) {
                                        lastForcedSyncMs = now
                                        runCatching {
                                            val params = Bundle().apply {
                                                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                                            }
                                            encoder.setParameters(params)
                                        }
                                    }
                                }
                            } else {
                                if (chunkQueue.isEmpty()) {
                                    lastQueuedFrameMs = SystemClock.elapsedRealtime()
                                }
                                chunkQueue.offer(finalPayload)
                            }
                            bytesEncodedWindow += finalPayload.size
                            framesEncodedWindow++
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                    } else {
                        break
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun rgbaToYuv420SemiPlanar(rgba: ByteArray, yuv: ByteArray, width: Int, height: Int) {
        val frameSize = width * height
        var yIndex = 0
        var uvIndex = frameSize
        var rgbaIndex = 0

        for (j in 0 until height) {
            if ((j and 1) == 0) {
                var i = 0
                while (i + 1 < width) {
                    val r0 = rgba[rgbaIndex].toInt() and 0xFF
                    val g0 = rgba[rgbaIndex + 1].toInt() and 0xFF
                    val b0 = rgba[rgbaIndex + 2].toInt() and 0xFF
                    val y0 = (66 * r0 + 129 * g0 + 25 * b0 + 128 shr 8) + 16
                    yuv[yIndex++] = (if (y0 > 255) 255 else if (y0 < 0) 0 else y0).toByte()

                    val u = (-38 * r0 - 74 * g0 + 112 * b0 + 128 shr 8) + 128
                    val v = (112 * r0 - 94 * g0 - 18 * b0 + 128 shr 8) + 128
                    yuv[uvIndex++] = (if (u > 255) 255 else if (u < 0) 0 else u).toByte()
                    yuv[uvIndex++] = (if (v > 255) 255 else if (v < 0) 0 else v).toByte()

                    val r1 = rgba[rgbaIndex + 4].toInt() and 0xFF
                    val g1 = rgba[rgbaIndex + 5].toInt() and 0xFF
                    val b1 = rgba[rgbaIndex + 6].toInt() and 0xFF
                    val y1 = (66 * r1 + 129 * g1 + 25 * b1 + 128 shr 8) + 16
                    yuv[yIndex++] = (if (y1 > 255) 255 else if (y1 < 0) 0 else y1).toByte()

                    rgbaIndex += 8
                    i += 2
                }
                if (i < width) {
                    val r0 = rgba[rgbaIndex].toInt() and 0xFF
                    val g0 = rgba[rgbaIndex + 1].toInt() and 0xFF
                    val b0 = rgba[rgbaIndex + 2].toInt() and 0xFF
                    val y0 = (66 * r0 + 129 * g0 + 25 * b0 + 128 shr 8) + 16
                    yuv[yIndex++] = (if (y0 > 255) 255 else if (y0 < 0) 0 else y0).toByte()

                    val u = (-38 * r0 - 74 * g0 + 112 * b0 + 128 shr 8) + 128
                    val v = (112 * r0 - 94 * g0 - 18 * b0 + 128 shr 8) + 128
                    yuv[uvIndex++] = (if (u > 255) 255 else if (u < 0) 0 else u).toByte()
                    yuv[uvIndex++] = (if (v > 255) 255 else if (v < 0) 0 else v).toByte()
                    rgbaIndex += 4
                }
            } else {
                for (i in 0 until width) {
                    val r = rgba[rgbaIndex].toInt() and 0xFF
                    val g = rgba[rgbaIndex + 1].toInt() and 0xFF
                    val b = rgba[rgbaIndex + 2].toInt() and 0xFF
                    rgbaIndex += 4

                    val y = (66 * r + 129 * g + 25 * b + 128 shr 8) + 16
                    yuv[yIndex++] = (if (y > 255) 255 else if (y < 0) 0 else y).toByte()
                }
            }
        }
    }
}

