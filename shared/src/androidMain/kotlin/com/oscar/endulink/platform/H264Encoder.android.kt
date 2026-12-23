package com.oscar.endulink.platform

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Surface
import com.oscar.endulink.bike.AndroidVideoEncoderMode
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
    private val renderFrameToNativeCanvas: ((nativeCanvas: Any, width: Int, height: Int) -> Boolean)?,
    private val preferredEncoderMode: () -> AndroidVideoEncoderMode,
    private val preferSurfaceInAuto: () -> Boolean,
    private val adaptiveIdleFpsEnabled: () -> Boolean,
    private val isMotionOrSceneActive: () -> Boolean,
    private val useExperimentalMainProfile: () -> Boolean,
    private val onStats: ((EncoderStats) -> Unit)?,
    private val log: (String) -> Unit
) : BikePicture {

    private enum class EncoderTier(val label: String) {
        HW_YUV_OPT("hw-yuv-opt"),
        HW_YUV_BASIC("hw-yuv-basic"),
        HW_SURFACE("hw-surface"),
        SW_YUV("sw-yuv")
    }

    private data class EncoderSession(
        val codec: MediaCodec,
        val codecName: String,
        val tierPlan: List<EncoderTier>,
        val planPos: Int,
        val tier: EncoderTier,
        val profileLabel: String,
        val configuredColorFormat: Int,
        val inputSurface: Surface?,
        val inputStride: Int,
        val inputSliceHeight: Int,
        val inputColorFormat: Int,
        val bufferLayout: YuvBufferLayout
    )

    private val codecLock = Any()
    private var codec: MediaCodec? = null
    private var activeSession: EncoderSession? = null
    private var inputSurface: Surface? = null
    private var surfaceBitmap: Bitmap? = null
    @kotlin.concurrent.Volatile
    private var isRunning = false
    private val chunkQueue = LinkedBlockingQueue<ByteArray>(MAX_BACKLOG)
    private var encoderJob: Job? = null
    private var spsPps: ByteArray? = null
    private var bytesEncodedWindow = 0L
    private var framesEncodedWindow = 0
    private var windowStartMs = 0L
    private var loggedInputPath = false
    private var loggedFeedError = false
    private var learnedMaxQueueCap: Int? = null
    private var consecutiveFeedFailures = 0
    private var framesFedWithoutOutput = 0
    private var totalEncodedFrames = 0L

    private val bitrateController = AdaptiveBitrateController()
    @kotlin.concurrent.Volatile
    private var appliedBitrateBps = AdaptiveBitrateController.DEFAULT_AUTO_BITRATE_BPS
    @kotlin.concurrent.Volatile
    private var lastQueuedFrameMs = 0L
    @kotlin.concurrent.Volatile
    private var lastForcedSyncMs = 0L

    companion object {
        private const val MIME_TYPE = "video/avc"
        private const val I_FRAME_INTERVAL_SEC = 4
        private const val IDLE_FRAME_INTERVAL_MS = 333L // ~3 FPS en parado
        private const val IDLE_WAKE_SLICE_MS = 25L
        private const val MAX_BACKLOG = 2
        private const val STALE_FRAME_TIMEOUT_MS = 450L
        private const val MIN_FORCED_SYNC_INTERVAL_MS = 1000L
        private const val MAX_CONSECUTIVE_FEED_FAILURES = 5
        private const val MAX_FRAMES_WITHOUT_OUTPUT_BEFORE_FAILOVER = 30
    }

    actual override fun start(request: PictureRequest): Boolean {
        stop()
        val width = request.encodedWidth
        val height = request.encodedHeight
        val fps = if (request.fps in 5..30) request.fps else 15
        val allowAdaptiveIdle = request.fps <= 0
        val customBit = customBitrateKbps()
        val bitrate = bitrateController.reset(request, customBit)
        appliedBitrateBps = bitrate

        if (customBit > 0 && customBit * 1000 > bitrate) {
            log("Ajustando bitrate solicitado (${customBit} kbps) al techo óptimo del TFT (${bitrate / 1000} kbps)")
        }

        val modePref = preferredEncoderMode()
        val preferSurf = preferSurfaceInAuto()
        val useMain = useExperimentalMainProfile()
        val tierPlan = buildTierPlan(modePref, preferSurf)

        return try {
            val session = createAndStartEncoder(
                width = width,
                height = height,
                fps = fps,
                bitrate = bitrate,
                tierPlan = tierPlan,
                startPos = 0,
                wantMainProfile = useMain
            )
            synchronized(codecLock) {
                codec = session.codec
                activeSession = session
                inputSurface = session.inputSurface
                spsPps = null
                loggedInputPath = false
                loggedFeedError = false
                learnedMaxQueueCap = null
                consecutiveFeedFailures = 0
                framesFedWithoutOutput = 0
                totalEncodedFrames = 0L
            }
            isRunning = true
            chunkQueue.clear()
            lastQueuedFrameMs = 0L
            lastForcedSyncMs = 0L

            encoderJob = CoroutineScope(Dispatchers.Default).launch {
                runEncodingLoop(session, width, height, fps, allowAdaptiveIdle, useMain)
            }
            logSessionStarted(session, width, height, fps, bitrate, modePref, allowAdaptiveIdle)
            true
        } catch (e: Exception) {
            log("Fallo al iniciar MediaCodec H.264: ${e.message}")
            stop()
            false
        }
    }

    private fun buildTierPlan(
        mode: AndroidVideoEncoderMode,
        preferSurfaceInAuto: Boolean
    ): List<EncoderTier> = when (mode) {
        AndroidVideoEncoderMode.AUTO -> if (preferSurfaceInAuto) {
            listOf(EncoderTier.HW_SURFACE, EncoderTier.HW_YUV_OPT, EncoderTier.HW_YUV_BASIC, EncoderTier.SW_YUV)
        } else {
            listOf(EncoderTier.HW_YUV_OPT, EncoderTier.HW_YUV_BASIC, EncoderTier.HW_SURFACE, EncoderTier.SW_YUV)
        }
        AndroidVideoEncoderMode.HARDWARE_YUV ->
            listOf(EncoderTier.HW_YUV_OPT, EncoderTier.HW_YUV_BASIC, EncoderTier.SW_YUV)
        AndroidVideoEncoderMode.HARDWARE_SURFACE ->
            listOf(EncoderTier.HW_SURFACE, EncoderTier.HW_YUV_OPT, EncoderTier.SW_YUV)
        AndroidVideoEncoderMode.SOFTWARE ->
            listOf(EncoderTier.SW_YUV)
    }

    private fun logSessionStarted(
        session: EncoderSession,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        modePref: AndroidVideoEncoderMode,
        allowAdaptiveIdle: Boolean
    ) {
        val modeDesc = if (session.inputSurface != null) {
            "Surface"
        } else {
            AndroidYuvFramePacker.colorFormatName(session.configuredColorFormat)
        }
        val idleFlag = if (allowAdaptiveIdle && adaptiveIdleFpsEnabled()) "on" else "off"
        log(
            "MediaCodec H.264 iniciado: ${width}x${height} a $fps FPS, ${bitrate / 1000} kbps · " +
                "codec=${session.codecName} (${session.tier.label}, pref=${modePref.shortLabel}) · " +
                "perfil=${session.profileLabel} · I-frame=${I_FRAME_INTERVAL_SEC}s · idleFPS=$idleFlag · " +
                "modo=$modeDesc · input={stride=${session.inputStride}, sliceHeight=${session.inputSliceHeight}, " +
                "color=${AndroidYuvFramePacker.colorFormatName(session.inputColorFormat)}}"
        )
    }

    private fun createAndStartEncoder(
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        tierPlan: List<EncoderTier>,
        startPos: Int,
        wantMainProfile: Boolean
    ): EncoderSession {
        var lastError: Exception? = null
        for (pos in startPos until tierPlan.size) {
            val tier = tierPlan[pos]
            try {
                return when (tier) {
                    EncoderTier.HW_YUV_OPT -> startCodecSession(
                        codecFactory = { MediaCodec.createEncoderByType(MIME_TYPE) },
                        tierPlan = tierPlan,
                        planPos = pos,
                        tier = tier,
                        width = width,
                        height = height,
                        fps = fps,
                        bitrate = bitrate,
                        useSurface = false,
                        applyAdvancedTuning = true,
                        wantMainProfile = wantMainProfile
                    )
                    EncoderTier.HW_YUV_BASIC -> startCodecSession(
                        codecFactory = { MediaCodec.createEncoderByType(MIME_TYPE) },
                        tierPlan = tierPlan,
                        planPos = pos,
                        tier = tier,
                        width = width,
                        height = height,
                        fps = fps,
                        bitrate = bitrate,
                        useSurface = false,
                        applyAdvancedTuning = false,
                        wantMainProfile = false
                    )
                    EncoderTier.HW_SURFACE -> startCodecSession(
                        codecFactory = { MediaCodec.createEncoderByType(MIME_TYPE) },
                        tierPlan = tierPlan,
                        planPos = pos,
                        tier = tier,
                        width = width,
                        height = height,
                        fps = fps,
                        bitrate = bitrate,
                        useSurface = true,
                        applyAdvancedTuning = true,
                        wantMainProfile = wantMainProfile
                    )
                    EncoderTier.SW_YUV -> {
                        val softwareCodecName = findSoftwareAvcEncoderName()
                            ?: throw IllegalStateException("No se encontró codificador H.264 por software")
                        startCodecSession(
                            codecFactory = { MediaCodec.createByCodecName(softwareCodecName) },
                            tierPlan = tierPlan,
                            planPos = pos,
                            tier = tier,
                            width = width,
                            height = height,
                            fps = fps,
                            bitrate = bitrate,
                            useSurface = false,
                            applyAdvancedTuning = false,
                            wantMainProfile = false
                        )
                    }
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Ningún codificador H.264 disponible para ${width}x${height}")
    }

    private fun startCodecSession(
        codecFactory: () -> MediaCodec,
        tierPlan: List<EncoderTier>,
        planPos: Int,
        tier: EncoderTier,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        useSurface: Boolean,
        applyAdvancedTuning: Boolean,
        wantMainProfile: Boolean
    ): EncoderSession {
        val encoder = codecFactory()
        var createdSurface: Surface? = null
        try {
            val codecInfo = runCatching { encoder.codecInfo }.getOrNull()
            val codecName = runCatching { encoder.name }.getOrNull() ?: codecInfo?.name ?: "desconocido"
            val caps = runCatching { codecInfo?.getCapabilitiesForType(MIME_TYPE) }.getOrNull()

            val configuredColorFormat = if (useSurface) {
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            } else {
                AndroidYuvFramePacker.pickBestYuvColorFormat(caps?.colorFormats)
            }

            var profileLabel = "Default"
            val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, configuredColorFormat)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL_SEC)

                if (applyAdvancedTuning) {
                    profileLabel = applyOptimalH264Tuning(caps, fps, wantMainProfile, useSurface)
                }
            }

            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            if (useSurface) {
                createdSurface = encoder.createInputSurface()
            }
            encoder.start()

            val negotiatedFormat = runCatching { encoder.inputFormat }.getOrNull()
            val inputStride = negotiatedFormat.readPositiveInt(MediaFormat.KEY_STRIDE, width).coerceAtLeast(width)
            val inputSliceHeight = negotiatedFormat.readPositiveInt(MediaFormat.KEY_SLICE_HEIGHT, height).coerceAtLeast(height)
            val inputColorFormat = negotiatedFormat.readPositiveInt(MediaFormat.KEY_COLOR_FORMAT, configuredColorFormat)
            val bufferLayout = AndroidYuvFramePacker.resolveYuvBufferLayout(inputColorFormat, caps?.colorFormats)

            return EncoderSession(
                codec = encoder,
                codecName = codecName,
                tierPlan = tierPlan,
                planPos = planPos,
                tier = tier,
                profileLabel = profileLabel,
                configuredColorFormat = configuredColorFormat,
                inputSurface = createdSurface,
                inputStride = inputStride,
                inputSliceHeight = inputSliceHeight,
                inputColorFormat = inputColorFormat,
                bufferLayout = bufferLayout
            )
        } catch (e: Exception) {
            runCatching { createdSurface?.release() }
            runCatching { encoder.release() }
            throw e
        }
    }

    private fun tryFailoverToNextTier(
        current: EncoderSession,
        width: Int,
        height: Int,
        fps: Int,
        wantMainProfile: Boolean,
        allowAdaptiveIdle: Boolean,
        reason: String
    ): EncoderSession? {
        if (!isRunning || current.planPos + 1 >= current.tierPlan.size) return null
        val nextPos = current.planPos + 1
        log("MediaCodec (${current.tier.label}) $reason · cambiando automáticamente a ${current.tierPlan[nextPos].label}...")
        return try {
            val nextSession = createAndStartEncoder(
                width = width,
                height = height,
                fps = fps,
                bitrate = appliedBitrateBps,
                tierPlan = current.tierPlan,
                startPos = nextPos,
                wantMainProfile = wantMainProfile
            )
            synchronized(codecLock) {
                if (!isRunning) {
                    runCatching { nextSession.inputSurface?.release() }
                    runCatching { nextSession.codec.stop() }
                    runCatching { nextSession.codec.release() }
                    return null
                }
                val oldCodec = codec
                val oldSurface = inputSurface
                codec = nextSession.codec
                activeSession = nextSession
                inputSurface = nextSession.inputSurface
                spsPps = null
                loggedInputPath = false
                loggedFeedError = false
                learnedMaxQueueCap = null
                consecutiveFeedFailures = 0
                framesFedWithoutOutput = 0
                totalEncodedFrames = 0L
                if (oldCodec != null) {
                    runCatching { oldCodec.stop() }
                    runCatching { oldCodec.release() }
                }
                if (oldSurface != null) {
                    runCatching { oldSurface.release() }
                }
            }
            chunkQueue.clear()
            lastQueuedFrameMs = 0L
            logSessionStarted(nextSession, width, height, fps, appliedBitrateBps, preferredEncoderMode(), allowAdaptiveIdle)
            nextSession
        } catch (e: Exception) {
            log("Fallo al escalar MediaCodec al siguiente modo: ${e.message}")
            null
        }
    }

    private fun MediaFormat.applyOptimalH264Tuning(
        caps: MediaCodecInfo.CodecCapabilities?,
        fps: Int,
        wantMainProfile: Boolean,
        useSurface: Boolean
    ): String {
        val encCaps = caps?.encoderCapabilities
        if (encCaps != null) {
            when {
                encCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) ->
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                encCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) ->
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            }
        }

        var chosenLabel = "Auto"
        val profiles = caps?.profileLevels
        if (profiles != null) {
            val hasMain = profiles.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileMain }
            val hasConstrained = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
                profiles.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline }
            val hasBaseline = profiles.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline }
            val chosenProfile = when {
                wantMainProfile && hasMain -> {
                    chosenLabel = "Main"
                    MediaCodecInfo.CodecProfileLevel.AVCProfileMain
                }
                hasConstrained -> {
                    chosenLabel = "ConstrainedBaseline"
                    MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline
                }
                hasBaseline -> {
                    chosenLabel = "Baseline"
                    MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline
                }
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

        // Etiquetado explícito BT.601 rango limitado (16..235) acorde a nuestra conversión RGBA->YUV
        if (!useSurface) {
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_PAL)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        setInteger(MediaFormat.KEY_PRIORITY, 0)
        setInteger(MediaFormat.KEY_OPERATING_RATE, fps)
        return chosenLabel
    }

    private fun findSoftwareAvcEncoderName(): String? {
        return runCatching {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            codecs.firstOrNull { info ->
                if (!info.isEncoder) return@firstOrNull false
                if (!info.supportedTypes.any { it.equals(MIME_TYPE, ignoreCase = true) }) return@firstOrNull false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isSoftwareOnly
                } else {
                    val name = info.name.lowercase()
                    name.startsWith("c2.android.") || name.startsWith("omx.google.")
                }
            }?.name
        }.getOrNull()
    }

    private fun MediaFormat?.readPositiveInt(key: String, fallback: Int): Int {
        if (this == null) return fallback
        return try {
            if (containsKey(key)) {
                val value = getInteger(key)
                if (value > 0) value else fallback
            } else {
                fallback
            }
        } catch (_: Exception) {
            fallback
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
            val surface = inputSurface
            val bmp = surfaceBitmap
            codec = null
            activeSession = null
            inputSurface = null
            surfaceBitmap = null
            if (active != null) {
                try {
                    active.stop()
                } catch (_: Exception) {}
                try {
                    active.release()
                } catch (_: Exception) {}
            }
            if (surface != null) {
                runCatching { surface.release() }
            }
            if (bmp != null) {
                runCatching { bmp.recycle() }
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

    private suspend fun runEncodingLoop(
        initialSession: EncoderSession,
        width: Int,
        height: Int,
        fps: Int,
        allowAdaptiveIdle: Boolean,
        wantMainProfile: Boolean
    ) {
        var session = initialSession
        var scratchWidth = maxOf(width, session.inputStride)
        var yRowScratch = ByteArray(scratchWidth)
        var uvRowScratch = ByteArray(scratchWidth)
        var vRowScratch = ByteArray((scratchWidth + 1) / 2)
        val bufferInfo = MediaCodec.BufferInfo()
        val activeFrameIntervalMs = (1000L / fps.coerceAtLeast(5)).coerceAtLeast(16L)
        windowStartMs = SystemClock.elapsedRealtime()
        val streamStartMs = windowStartMs
        var lastPtsUs = -1L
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

                val nowFeedMs = SystemClock.elapsedRealtime()
                val rawPtsUs = (nowFeedMs - streamStartMs) * 1000L
                val ptsUs = if (rawPtsUs > lastPtsUs) rawPtsUs else lastPtsUs + 1000L

                val fedOk = if (session.inputSurface != null) {
                    feedSurfaceInput(width, height)
                } else {
                    val rgba = try {
                        renderFrameRgba(width, height)
                    } catch (_: Exception) {
                        null
                    }
                    if (!isRunning) break
                    if (rgba != null && rgba.size >= width * height * 4) {
                        feedYuvInput(
                            session = session,
                            rgba = rgba,
                            width = width,
                            height = height,
                            ptsUs = ptsUs,
                            yRowScratch = yRowScratch,
                            uvRowScratch = uvRowScratch,
                            vRowScratch = vRowScratch
                        )
                    } else {
                        false
                    }
                }

                if (!isRunning) break

                if (fedOk) {
                    lastPtsUs = ptsUs
                    if (totalEncodedFrames == 0L) {
                        framesFedWithoutOutput++
                    }
                }

                drainOutput(bufferInfo, initialWaitUs = 12_000L)

                // Failover automático si el códec hardware falla repetidamente al alimentar o no produce salida
                val failoverReason = when {
                    consecutiveFeedFailures >= MAX_CONSECUTIVE_FEED_FAILURES ->
                        "acumuló $consecutiveFeedFailures errores consecutivos al alimentar frames"
                    totalEncodedFrames == 0L && framesFedWithoutOutput >= MAX_FRAMES_WITHOUT_OUTPUT_BEFORE_FAILOVER ->
                        "no emitió tramas H.264 tras $framesFedWithoutOutput frames"
                    else -> null
                }
                if (failoverReason != null && session.planPos + 1 < session.tierPlan.size) {
                    val upgraded = tryFailoverToNextTier(
                        current = session,
                        width = width,
                        height = height,
                        fps = fps,
                        wantMainProfile = wantMainProfile,
                        allowAdaptiveIdle = allowAdaptiveIdle,
                        reason = failoverReason
                    )
                    if (upgraded != null) {
                        session = upgraded
                        val nextScratchWidth = maxOf(width, session.inputStride)
                        if (nextScratchWidth > scratchWidth) {
                            scratchWidth = nextScratchWidth
                            yRowScratch = ByteArray(scratchWidth)
                            uvRowScratch = ByteArray(scratchWidth)
                            vRowScratch = ByteArray((scratchWidth + 1) / 2)
                        }
                        continue
                    }
                }

                val now = SystemClock.elapsedRealtime()
                reportStatsIfDue(now)

                // FPS adaptativos en parado: ~3 FPS (333 ms) sin movimiento ni cambios recientes; despertar instantáneo a 15 FPS
                val isIdleNow = allowAdaptiveIdle &&
                    totalEncodedFrames >= 10L &&
                    adaptiveIdleFpsEnabled() &&
                    !isMotionOrSceneActive()
                val targetIntervalMs = if (isIdleNow) IDLE_FRAME_INTERVAL_MS else activeFrameIntervalMs

                nextTargetMs += targetIntervalMs
                if (now > nextTargetMs + activeFrameIntervalMs) {
                    nextTargetMs = now + targetIntervalMs
                }
                if (isIdleNow) {
                    while (isRunning && currentCoroutineContext().isActive) {
                        val rem = nextTargetMs - SystemClock.elapsedRealtime()
                        if (rem <= 0L) break
                        if (!adaptiveIdleFpsEnabled() || isMotionOrSceneActive()) {
                            nextTargetMs = SystemClock.elapsedRealtime()
                            break
                        }
                        delay(minOf(rem, IDLE_WAKE_SLICE_MS))
                        reportStatsIfDue(SystemClock.elapsedRealtime())
                    }
                } else {
                    val sleepTime = nextTargetMs - now
                    if (sleepTime > 0) {
                        delay(sleepTime)
                    }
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

    private fun feedSurfaceInput(width: Int, height: Int): Boolean {
        synchronized(codecLock) {
            if (!isRunning) return false
            val surface = inputSurface ?: return false
            return try {
                val directDrawer = renderFrameToNativeCanvas
                if (directDrawer != null) {
                    val canvas = surface.lockCanvas(null)
                    val drewDirect = try {
                        directDrawer.invoke(canvas, width, height)
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }
                    if (drewDirect) {
                        consecutiveFeedFailures = 0
                        if (!loggedInputPath) {
                            loggedInputPath = true
                            log("MediaCodec entrada Surface DIRECTA a Canvas activa (${width}x${height} · cero copia RGBA->YUV)")
                        }
                        return true
                    }
                }

                // Fallback si no hay drawer directo: renderRgba -> Bitmap -> Surface
                val rgba = renderFrameRgba(width, height) ?: return false
                if (rgba.size < width * height * 4) return false
                var bmp = surfaceBitmap
                if (bmp == null || bmp.width != width || bmp.height != height || bmp.isRecycled) {
                    bmp?.recycle()
                    bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    surfaceBitmap = bmp
                }
                bmp.copyPixelsFromBuffer(ByteBuffer.wrap(rgba))
                val canvas = surface.lockCanvas(null)
                try {
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                consecutiveFeedFailures = 0
                if (!loggedInputPath) {
                    loggedInputPath = true
                    log("MediaCodec entrada Surface activa (${width}x${height})")
                }
                true
            } catch (e: Exception) {
                consecutiveFeedFailures++
                if (!loggedFeedError) {
                    loggedFeedError = true
                    log("Error alimentando Surface MediaCodec: ${e.message}")
                }
                false
            }
        }
    }

    private fun feedYuvInput(
        session: EncoderSession,
        rgba: ByteArray,
        width: Int,
        height: Int,
        ptsUs: Long,
        yRowScratch: ByteArray,
        uvRowScratch: ByteArray,
        vRowScratch: ByteArray
    ): Boolean {
        synchronized(codecLock) {
            if (!isRunning) return false
            val encoder = codec ?: return false
            try {
                val inIndex = encoder.dequeueInputBuffer(10_000L)
                if (inIndex < 0) return false

                // 1. Ruta preferida: MediaCodec.getInputImage() -> respeta rowStride, pixelStride y layout (NV12/NV21/I420/YV12)
                val inputImage = if (session.configuredColorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) {
                    runCatching { encoder.getInputImage(inIndex) }.getOrNull()
                } else {
                    null
                }

                if (inputImage != null && inputImage.planes.size >= 3) {
                    val planes = inputImage.planes
                    val yTarget = YuvPlaneTarget(planes[0].buffer, planes[0].rowStride, planes[0].pixelStride)
                    val uTarget = YuvPlaneTarget(planes[1].buffer, planes[1].rowStride, planes[1].pixelStride)
                    val vTarget = YuvPlaneTarget(planes[2].buffer, planes[2].rowStride, planes[2].pixelStride)

                    AndroidYuvFramePacker.packRgbaIntoYuvPlanes(
                        rgba = rgba,
                        width = width,
                        height = height,
                        yPlane = yTarget,
                        uPlane = uTarget,
                        vPlane = vTarget,
                        yRowScratch = yRowScratch,
                        uRowScratch = uvRowScratch,
                        vRowScratch = vRowScratch
                    )

                    val computedSize = AndroidYuvFramePacker.computeInputImageQueueSize(
                        width = width,
                        height = height,
                        inputFormatStride = session.inputStride,
                        inputFormatSliceHeight = session.inputSliceHeight,
                        yPlane = yTarget,
                        uPlane = uTarget,
                        vPlane = vTarget
                    )
                    val queueSize = learnedMaxQueueCap?.let { minOf(computedSize, it) } ?: computedSize

                    if (!loggedInputPath) {
                        loggedInputPath = true
                        log(
                            "MediaCodec InputImage activo: " +
                                "Y(row=${yTarget.rowStride}, px=${yTarget.pixelStride}) " +
                                "U(row=${uTarget.rowStride}, px=${uTarget.pixelStride}) " +
                                "V(row=${vTarget.rowStride}, px=${vTarget.pixelStride}) · " +
                                "caps=(${yTarget.buffer.capacity()},${uTarget.buffer.capacity()},${vTarget.buffer.capacity()}) · " +
                                "queueBytes=$queueSize"
                        )
                    }

                    runCatching { inputImage.close() }
                    queueInputWithCapacityRecovery(
                        encoder = encoder,
                        inIndex = inIndex,
                        queueSize = queueSize,
                        minTightSize = width * height * 3 / 2,
                        ptsUs = ptsUs
                    )
                    consecutiveFeedFailures = 0
                    return true
                }

                // 2. Fallback alineado sobre ByteBuffer usando KEY_STRIDE, KEY_SLICE_HEIGHT y KEY_COLOR_FORMAT
                val buffer: ByteBuffer = encoder.getInputBuffer(inIndex) ?: return false
                val queueSize = AndroidYuvFramePacker.packRgbaIntoByteBuffer(
                    rgba = rgba,
                    target = buffer,
                    width = width,
                    height = height,
                    stride = session.inputStride,
                    sliceHeight = session.inputSliceHeight,
                    layout = session.bufferLayout,
                    yRowScratch = yRowScratch,
                    uvRowScratch = uvRowScratch,
                    vRowScratch = vRowScratch
                )

                if (!loggedInputPath) {
                    loggedInputPath = true
                    log(
                        "MediaCodec ByteBuffer alineado: layout=${session.bufferLayout} " +
                            "stride=${session.inputStride} sliceHeight=${session.inputSliceHeight} · " +
                            "queueBytes=$queueSize (cap=${buffer.capacity()})"
                    )
                }

                encoder.queueInputBuffer(inIndex, 0, queueSize, ptsUs, 0)
                consecutiveFeedFailures = 0
                return true
            } catch (e: Exception) {
                consecutiveFeedFailures++
                if (!loggedFeedError) {
                    loggedFeedError = true
                    log("Error alimentando frame YUV a MediaCodec: ${e.message}")
                }
                return false
            }
        }
    }

    private fun queueInputWithCapacityRecovery(
        encoder: MediaCodec,
        inIndex: Int,
        queueSize: Int,
        minTightSize: Int,
        ptsUs: Long
    ) {
        try {
            encoder.queueInputBuffer(inIndex, 0, queueSize, ptsUs, 0)
        } catch (iae: IllegalArgumentException) {
            val parsedCap = AndroidYuvFramePacker.parseCapacityFromCodecError(iae.message)
            val fallbackSize = when {
                parsedCap != null && parsedCap in 1 until queueSize -> parsedCap
                minTightSize in 1 until queueSize -> minTightSize
                else -> throw iae
            }
            learnedMaxQueueCap = fallbackSize
            log("Ajustando queueBytes MediaCodec de $queueSize a $fallbackSize (cap real del códec)")
            encoder.queueInputBuffer(inIndex, 0, fallbackSize, ptsUs, 0)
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
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFmt = runCatching { encoder.outputFormat }.getOrNull()
                        if (outFmt != null && spsPps == null) {
                            val csd0 = runCatching { outFmt.getByteBuffer("csd-0") }.getOrNull()
                            val csd1 = runCatching { outFmt.getByteBuffer("csd-1") }.getOrNull()
                            val extracted = AndroidYuvFramePacker.extractCsdBytes(csd0, csd1)
                            if (extracted != null && extracted.isNotEmpty()) {
                                spsPps = extracted
                            }
                        }
                        continue
                    }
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
                            val finalPayload = AndroidYuvFramePacker.prependSpsPpsIfMissing(
                                spsPps = spsPps,
                                frame = chunk,
                                isKeyFrame = isKey
                            )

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
                            totalEncodedFrames++
                            framesFedWithoutOutput = 0
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                    } else {
                        break
                    }
                }
            } catch (_: Exception) {}
        }
    }
}
