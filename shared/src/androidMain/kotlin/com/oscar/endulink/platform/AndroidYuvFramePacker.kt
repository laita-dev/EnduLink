package com.oscar.endulink.platform

import android.media.MediaCodecInfo
import java.nio.ByteBuffer

internal enum class YuvBufferLayout {
    SEMI_PLANAR_NV12,
    PLANAR_I420
}

internal data class YuvPlaneTarget(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int
)

/**
 * Empaquetador RGBA8888 -> YUV420 (NV12 / NV21 / I420 / YV12) respetando
 * `rowStride`, `pixelStride` y `sliceHeight` reales del codificador MediaCodec.
 */
internal object AndroidYuvFramePacker {

    private const val COLOR_FORMAT_YUV420_FLEXIBLE =
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    private const val COLOR_FORMAT_YUV420_SEMI_PLANAR =
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
    private const val COLOR_FORMAT_YUV420_PLANAR =
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
    @Suppress("DEPRECATION")
    private const val COLOR_FORMAT_YUV420_PACKED_SEMI_PLANAR =
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar
    @Suppress("DEPRECATION")
    private const val COLOR_FORMAT_YUV420_PACKED_PLANAR =
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar
    @Suppress("DEPRECATION")
    private const val COLOR_TI_YUV420_PACKED_SEMI_PLANAR =
        MediaCodecInfo.CodecCapabilities.COLOR_TI_FormatYUV420PackedSemiPlanar

    fun pickBestYuvColorFormat(supportedColorFormats: IntArray?): Int {
        if (supportedColorFormats == null || supportedColorFormats.isEmpty()) {
            return COLOR_FORMAT_YUV420_FLEXIBLE
        }
        val preferredOrder = intArrayOf(
            COLOR_FORMAT_YUV420_FLEXIBLE,
            COLOR_FORMAT_YUV420_SEMI_PLANAR,
            COLOR_FORMAT_YUV420_PLANAR,
            COLOR_FORMAT_YUV420_PACKED_SEMI_PLANAR,
            COLOR_FORMAT_YUV420_PACKED_PLANAR,
            COLOR_TI_YUV420_PACKED_SEMI_PLANAR
        )
        for (candidate in preferredOrder) {
            if (supportedColorFormats.any { it == candidate }) {
                return candidate
            }
        }
        return COLOR_FORMAT_YUV420_FLEXIBLE
    }

    fun supportsColorFormat(supportedColorFormats: IntArray?, colorFormat: Int): Boolean {
        return supportedColorFormats?.any { it == colorFormat } == true
    }

    fun resolveYuvBufferLayout(colorFormat: Int, supportedColorFormats: IntArray? = null): YuvBufferLayout {
        return when (colorFormat) {
            COLOR_FORMAT_YUV420_PLANAR,
            COLOR_FORMAT_YUV420_PACKED_PLANAR -> YuvBufferLayout.PLANAR_I420
            COLOR_FORMAT_YUV420_FLEXIBLE -> {
                val hasSemi = supportsColorFormat(supportedColorFormats, COLOR_FORMAT_YUV420_SEMI_PLANAR) ||
                    supportsColorFormat(supportedColorFormats, COLOR_FORMAT_YUV420_PACKED_SEMI_PLANAR)
                val hasPlanar = supportsColorFormat(supportedColorFormats, COLOR_FORMAT_YUV420_PLANAR) ||
                    supportsColorFormat(supportedColorFormats, COLOR_FORMAT_YUV420_PACKED_PLANAR)
                if (!hasSemi && hasPlanar) YuvBufferLayout.PLANAR_I420 else YuvBufferLayout.SEMI_PLANAR_NV12
            }
            else -> YuvBufferLayout.SEMI_PLANAR_NV12
        }
    }

    fun colorFormatName(colorFormat: Int): String = when (colorFormat) {
        COLOR_FORMAT_YUV420_FLEXIBLE -> "YUV420Flexible(0x7f420888)"
        COLOR_FORMAT_YUV420_SEMI_PLANAR -> "YUV420SemiPlanar(21)"
        COLOR_FORMAT_YUV420_PLANAR -> "YUV420Planar(19)"
        COLOR_FORMAT_YUV420_PACKED_SEMI_PLANAR -> "YUV420PackedSemiPlanar(39)"
        COLOR_FORMAT_YUV420_PACKED_PLANAR -> "YUV420PackedPlanar(20)"
        COLOR_TI_YUV420_PACKED_SEMI_PLANAR -> "TI_YUV420PackedSemiPlanar"
        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface -> "Surface(0x7f000789)"
        else -> "0x${colorFormat.toUInt().toString(16)}($colorFormat)"
    }

    /**
     * Escribe RGBA8888 sobre los 3 planos de un `android.media.Image` (YUV_420_888)
     * respetando exactamente `rowStride` y `pixelStride` (cubre NV12, NV21, I420 y YV12).
     */
    fun packRgbaIntoYuvPlanes(
        rgba: ByteArray,
        width: Int,
        height: Int,
        yPlane: YuvPlaneTarget,
        uPlane: YuvPlaneTarget,
        vPlane: YuvPlaneTarget,
        yRowScratch: ByteArray = ByteArray(width),
        uRowScratch: ByteArray = ByteArray((width + 1) / 2),
        vRowScratch: ByteArray = ByteArray((width + 1) / 2)
    ) {
        if (width <= 0 || height <= 0 || rgba.size < width * height * 4) return

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride.coerceAtLeast(width)
        val yPixelStride = yPlane.pixelStride.coerceAtLeast(1)
        val uRowStride = uPlane.rowStride.coerceAtLeast(1)
        val uPixelStride = uPlane.pixelStride.coerceAtLeast(1)
        val vRowStride = vPlane.rowStride.coerceAtLeast(1)
        val vPixelStride = vPlane.pixelStride.coerceAtLeast(1)

        val yCap = yBuf.capacity()
        val uCap = uBuf.capacity()
        val vCap = vBuf.capacity()

        val halfW = (width + 1) / 2
        val halfH = (height + 1) / 2
        val rowStrideRgba = width * 4
        val yFastBulk = yPixelStride == 1
        val uvFastBulk = uPixelStride == 1 && vPixelStride == 1

        for (j in 0 until height) {
            val rgbaRow = j * rowStrideRgba
            val yRowOffset = j * yRowStride

            if (yFastBulk) {
                var rIdx = rgbaRow
                for (i in 0 until width) {
                    val r = rgba[rIdx].toInt() and 0xFF
                    val g = rgba[rIdx + 1].toInt() and 0xFF
                    val b = rgba[rIdx + 2].toInt() and 0xFF
                    rIdx += 4
                    yRowScratch[i] = rgbToY(r, g, b)
                }
                if (yRowOffset + width <= yCap) {
                    yBuf.position(yRowOffset)
                    yBuf.put(yRowScratch, 0, width)
                } else {
                    val maxWritable = (yCap - yRowOffset).coerceAtLeast(0)
                    if (maxWritable > 0) {
                        yBuf.position(yRowOffset)
                        yBuf.put(yRowScratch, 0, maxWritable)
                    }
                }
            } else {
                var rIdx = rgbaRow
                var yPos = yRowOffset
                for (i in 0 until width) {
                    val r = rgba[rIdx].toInt() and 0xFF
                    val g = rgba[rIdx + 1].toInt() and 0xFF
                    val b = rgba[rIdx + 2].toInt() and 0xFF
                    rIdx += 4
                    if (yPos < yCap) {
                        yBuf.put(yPos, rgbToY(r, g, b))
                    }
                    yPos += yPixelStride
                }
            }

            if ((j and 1) == 0) {
                val cy = j ushr 1
                if (cy < halfH) {
                    val nextRow = if (j + 1 < height) rgbaRow + rowStrideRgba else rgbaRow
                    val uRowOffset = cy * uRowStride
                    val vRowOffset = cy * vRowStride

                    if (uvFastBulk) {
                        for (cx in 0 until halfW) {
                            val x0 = cx shl 1
                            val x1 = if (x0 + 1 < width) x0 + 1 else x0
                            val rgb = sample2x2RgbPacked(rgba, rgbaRow, nextRow, x0, x1)
                            val rAvg = (rgb ushr 16) and 0xFF
                            val gAvg = (rgb ushr 8) and 0xFF
                            val bAvg = rgb and 0xFF
                            uRowScratch[cx] = rgbToU(rAvg, gAvg, bAvg)
                            vRowScratch[cx] = rgbToV(rAvg, gAvg, bAvg)
                        }
                        if (uRowOffset + halfW <= uCap) {
                            uBuf.position(uRowOffset)
                            uBuf.put(uRowScratch, 0, halfW)
                        }
                        if (vRowOffset + halfW <= vCap) {
                            vBuf.position(vRowOffset)
                            vBuf.put(vRowScratch, 0, halfW)
                        }
                    } else {
                        var uPos = uRowOffset
                        var vPos = vRowOffset
                        for (cx in 0 until halfW) {
                            val x0 = cx shl 1
                            val x1 = if (x0 + 1 < width) x0 + 1 else x0
                            val rgb = sample2x2RgbPacked(rgba, rgbaRow, nextRow, x0, x1)
                            val rAvg = (rgb ushr 16) and 0xFF
                            val gAvg = (rgb ushr 8) and 0xFF
                            val bAvg = rgb and 0xFF
                            if (uPos < uCap) uBuf.put(uPos, rgbToU(rAvg, gAvg, bAvg))
                            if (vPos < vCap) vBuf.put(vPos, rgbToV(rAvg, gAvg, bAvg))
                            uPos += uPixelStride
                            vPos += vPixelStride
                        }
                    }
                }
            }
        }
    }

    /**
     * Calcula el tamaño exacto en bytes que debe pasarse a `MediaCodec.queueInputBuffer`
     * cuando se rellena el frame mediante `MediaCodec.getInputImage`.
     *
     * Respeta la convención de AOSP `MediaImage`/`CCodecBufferChannel` donde la última fila
     * activa del plano final NO incluye el padding horizontal sobrante (`rowStride - activeBytes`):
     * p. ej. `c2.exynos.h264.encoder` en 592x816 (stride=640, sliceHeight=816) asigna exactamente
     * `640*816 + 407*640 + 592 = 783.312` bytes (48 bytes menos que `640*816*3/2 = 783.360`).
     */
    fun computeInputImageQueueSize(
        width: Int,
        height: Int,
        inputFormatStride: Int,
        inputFormatSliceHeight: Int,
        yPlane: YuvPlaneTarget,
        uPlane: YuvPlaneTarget,
        vPlane: YuvPlaneTarget
    ): Int {
        val yStride = maxOf(width, inputFormatStride, yPlane.rowStride)
        val cap0 = yPlane.buffer.capacity()
        val cap1 = uPlane.buffer.capacity()
        val cap2 = vPlane.buffer.capacity()

        var sliceHeight = if (inputFormatSliceHeight >= height) inputFormatSliceHeight else height
        val maxChromaCap = maxOf(cap1, cap2)
        if (cap0 > maxChromaCap && yStride > 0) {
            val chromaStartOffset = cap0 - maxChromaCap
            val inferredSlice = chromaStartOffset / yStride
            if (inferredSlice in height..(height + 256) && inferredSlice > sliceHeight) {
                sliceHeight = inferredSlice
            }
        }

        val halfW = (width + 1) / 2
        val uvValidRows = (height + 1) / 2
        val uvSliceRows = (sliceHeight + 1) / 2
        val yPlaneBytes = yStride * sliceHeight

        val uvBytes = if (uPlane.pixelStride >= 2 || vPlane.pixelStride >= 2) {
            val uvRowStride = maxOf(uPlane.rowStride, vPlane.rowStride, yStride)
            val uvPixelStride = maxOf(uPlane.pixelStride, vPlane.pixelStride)
            val lastRowBytes = if (halfW > 0) {
                ((halfW - 1) * uvPixelStride + 2).coerceAtMost(uvRowStride)
            } else {
                0
            }
            if (uvValidRows > 0) (uvValidRows - 1) * uvRowStride + lastRowBytes else 0
        } else {
            val uStride = maxOf(uPlane.rowStride, (yStride + 1) / 2)
            val vStride = maxOf(vPlane.rowStride, (yStride + 1) / 2)
            val vLastRowBytes = halfW.coerceAtMost(vStride)
            val vExtent = if (uvValidRows > 0) (uvValidRows - 1) * vStride + vLastRowBytes else 0
            uStride * uvSliceRows + vExtent
        }

        val minTightSize = width * height + halfW * uvValidRows * 2
        var total = maxOf(yPlaneBytes + uvBytes, minTightSize)
        // Si planes[0] mapea el buffer completo (MediaImage estándar), su capacidad es el techo real
        if (cap0 > yPlaneBytes) {
            total = total.coerceAtMost(cap0)
        }
        return total
    }

    private val CODEC_CAP_REGEX = Regex("""\bcap\s*=\s*(\d+)""")

    /**
     * Extrae la capacidad real reportada por `CCodecBufferChannel` en errores del tipo
     * `buffer offset and size goes beyond the capacity: offset=0, size=783360, cap=783312`.
     */
    fun parseCapacityFromCodecError(message: String?): Int? {
        if (message.isNullOrBlank()) return null
        val match = CODEC_CAP_REGEX.find(message) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
    }

    /**
     * Fallback directo sobre `ByteBuffer` de entrada respetando `KEY_STRIDE`, `KEY_SLICE_HEIGHT`
     * y el layout (`SEMI_PLANAR_NV12` o `PLANAR_I420`). Rellena el padding UV con croma neutro (128).
     */
    fun packRgbaIntoByteBuffer(
        rgba: ByteArray,
        target: ByteBuffer,
        width: Int,
        height: Int,
        stride: Int,
        sliceHeight: Int,
        layout: YuvBufferLayout,
        yRowScratch: ByteArray = ByteArray(maxOf(width, stride)),
        uvRowScratch: ByteArray = ByteArray(maxOf(width, stride)),
        vRowScratch: ByteArray = ByteArray((maxOf(width, stride) + 1) / 2)
    ): Int {
        if (width <= 0 || height <= 0 || rgba.size < width * height * 4) return 0

        val effectiveStride = maxOf(width, stride)
        val effectiveSliceHeight = maxOf(height, sliceHeight)
        val yPlaneSize = effectiveStride * effectiveSliceHeight
        val uvRows = (effectiveSliceHeight + 1) / 2
        val halfW = (width + 1) / 2
        val halfH = (height + 1) / 2
        val cap = target.capacity()

        val yScratch = if (yRowScratch.size >= effectiveStride) yRowScratch else ByteArray(effectiveStride)
        val rowStrideRgba = width * 4

        target.clear()

        // 1. Plano Y con relleno horizontal hasta effectiveStride y vertical hasta effectiveSliceHeight
        for (i in width until effectiveStride) {
            yScratch[i] = 16.toByte()
        }
        for (j in 0 until height) {
            var rIdx = j * rowStrideRgba
            for (i in 0 until width) {
                val r = rgba[rIdx].toInt() and 0xFF
                val g = rgba[rIdx + 1].toInt() and 0xFF
                val b = rgba[rIdx + 2].toInt() and 0xFF
                rIdx += 4
                yScratch[i] = rgbToY(r, g, b)
            }
            val rowOffset = j * effectiveStride
            val writable = (cap - rowOffset).coerceIn(0, effectiveStride)
            if (writable > 0) {
                target.position(rowOffset)
                target.put(yScratch, 0, writable)
            }
        }
        if (effectiveSliceHeight > height) {
            for (i in 0 until effectiveStride) yScratch[i] = 16.toByte()
            for (j in height until effectiveSliceHeight) {
                val rowOffset = j * effectiveStride
                val writable = (cap - rowOffset).coerceIn(0, effectiveStride)
                if (writable > 0) {
                    target.position(rowOffset)
                    target.put(yScratch, 0, writable)
                }
            }
        }

        // 2. Planos UV
        return when (layout) {
            YuvBufferLayout.SEMI_PLANAR_NV12 -> {
                val uvScratch = if (uvRowScratch.size >= effectiveStride) uvRowScratch else ByteArray(effectiveStride)
                val uvRowUsed = halfW * 2
                for (i in uvRowUsed until effectiveStride) {
                    uvScratch[i] = 128.toByte()
                }
                for (cy in 0 until halfH) {
                    val j = cy shl 1
                    val rgbaRow = j * rowStrideRgba
                    val nextRow = if (j + 1 < height) rgbaRow + rowStrideRgba else rgbaRow
                    var outIdx = 0
                    for (cx in 0 until halfW) {
                        val x0 = cx shl 1
                        val x1 = if (x0 + 1 < width) x0 + 1 else x0
                        val rgb = sample2x2RgbPacked(rgba, rgbaRow, nextRow, x0, x1)
                        val rAvg = (rgb ushr 16) and 0xFF
                        val gAvg = (rgb ushr 8) and 0xFF
                        val bAvg = rgb and 0xFF
                        uvScratch[outIdx++] = rgbToU(rAvg, gAvg, bAvg)
                        uvScratch[outIdx++] = rgbToV(rAvg, gAvg, bAvg)
                    }
                    val rowOffset = yPlaneSize + cy * effectiveStride
                    val writable = (cap - rowOffset).coerceIn(0, effectiveStride)
                    if (writable > 0) {
                        target.position(rowOffset)
                        target.put(uvScratch, 0, writable)
                    }
                }
                if (uvRows > halfH) {
                    for (i in 0 until effectiveStride) uvScratch[i] = 128.toByte()
                    for (cy in halfH until uvRows) {
                        val rowOffset = yPlaneSize + cy * effectiveStride
                        val writable = (cap - rowOffset).coerceIn(0, effectiveStride)
                        if (writable > 0) {
                            target.position(rowOffset)
                            target.put(uvScratch, 0, writable)
                        }
                    }
                }
                (yPlaneSize + effectiveStride * uvRows).coerceAtMost(cap)
            }

            YuvBufferLayout.PLANAR_I420 -> {
                val uvStride = (effectiveStride + 1) / 2
                val uPlaneStart = yPlaneSize
                val vPlaneStart = yPlaneSize + uvStride * uvRows
                val uScratch = if (uvRowScratch.size >= uvStride) uvRowScratch else ByteArray(uvStride)
                val vScratch = if (vRowScratch.size >= uvStride) vRowScratch else ByteArray(uvStride)

                for (i in halfW until uvStride) {
                    uScratch[i] = 128.toByte()
                    vScratch[i] = 128.toByte()
                }
                for (cy in 0 until halfH) {
                    val j = cy shl 1
                    val rgbaRow = j * rowStrideRgba
                    val nextRow = if (j + 1 < height) rgbaRow + rowStrideRgba else rgbaRow
                    for (cx in 0 until halfW) {
                        val x0 = cx shl 1
                        val x1 = if (x0 + 1 < width) x0 + 1 else x0
                        val rgb = sample2x2RgbPacked(rgba, rgbaRow, nextRow, x0, x1)
                        val rAvg = (rgb ushr 16) and 0xFF
                        val gAvg = (rgb ushr 8) and 0xFF
                        val bAvg = rgb and 0xFF
                        uScratch[cx] = rgbToU(rAvg, gAvg, bAvg)
                        vScratch[cx] = rgbToV(rAvg, gAvg, bAvg)
                    }
                    val uOff = uPlaneStart + cy * uvStride
                    val uWritable = (cap - uOff).coerceIn(0, uvStride)
                    if (uWritable > 0) {
                        target.position(uOff)
                        target.put(uScratch, 0, uWritable)
                    }
                    val vOff = vPlaneStart + cy * uvStride
                    val vWritable = (cap - vOff).coerceIn(0, uvStride)
                    if (vWritable > 0) {
                        target.position(vOff)
                        target.put(vScratch, 0, vWritable)
                    }
                }
                if (uvRows > halfH) {
                    for (i in 0 until uvStride) {
                        uScratch[i] = 128.toByte()
                    }
                    for (cy in halfH until uvRows) {
                        val uOff = uPlaneStart + cy * uvStride
                        val uWritable = (cap - uOff).coerceIn(0, uvStride)
                        if (uWritable > 0) {
                            target.position(uOff)
                            target.put(uScratch, 0, uWritable)
                        }
                        val vOff = vPlaneStart + cy * uvStride
                        val vWritable = (cap - vOff).coerceIn(0, uvStride)
                        if (vWritable > 0) {
                            target.position(vOff)
                            target.put(uScratch, 0, vWritable)
                        }
                    }
                }
                (vPlaneStart + uvStride * uvRows).coerceAtMost(cap)
            }
        }
    }

    fun prependSpsPpsIfMissing(spsPps: ByteArray?, frame: ByteArray, isKeyFrame: Boolean): ByteArray {
        if (!isKeyFrame || spsPps == null || spsPps.isEmpty()) return frame
        if (startsWithBytes(frame, spsPps)) return frame
        val combined = ByteArray(spsPps.size + frame.size)
        spsPps.copyInto(combined, 0)
        frame.copyInto(combined, spsPps.size)
        return combined
    }

    fun extractCsdBytes(csd0: ByteBuffer?, csd1: ByteBuffer?): ByteArray? {
        val b0 = csd0?.let { copyRemaining(it) } ?: ByteArray(0)
        val b1 = csd1?.let { copyRemaining(it) } ?: ByteArray(0)
        if (b0.isEmpty() && b1.isEmpty()) return null
        val out = ByteArray(b0.size + b1.size)
        b0.copyInto(out, 0)
        b1.copyInto(out, b0.size)
        return out
    }

    private fun copyRemaining(buf: ByteBuffer): ByteArray {
        val dup = buf.duplicate()
        val arr = ByteArray(dup.remaining())
        dup.get(arr)
        return arr
    }

    private fun startsWithBytes(haystack: ByteArray, prefix: ByteArray): Boolean {
        if (haystack.size < prefix.size) return false
        for (i in prefix.indices) {
            if (haystack[i] != prefix[i]) return false
        }
        return true
    }

    private inline fun sample2x2RgbPacked(
        rgba: ByteArray,
        row0: Int,
        row1: Int,
        x0: Int,
        x1: Int
    ): Int {
        val i00 = row0 + (x0 shl 2)
        val i01 = row0 + (x1 shl 2)
        val i10 = row1 + (x0 shl 2)
        val i11 = row1 + (x1 shl 2)
        val r = ((rgba[i00].toInt() and 0xFF) +
            (rgba[i01].toInt() and 0xFF) +
            (rgba[i10].toInt() and 0xFF) +
            (rgba[i11].toInt() and 0xFF) + 2) ushr 2
        val g = ((rgba[i00 + 1].toInt() and 0xFF) +
            (rgba[i01 + 1].toInt() and 0xFF) +
            (rgba[i10 + 1].toInt() and 0xFF) +
            (rgba[i11 + 1].toInt() and 0xFF) + 2) ushr 2
        val b = ((rgba[i00 + 2].toInt() and 0xFF) +
            (rgba[i01 + 2].toInt() and 0xFF) +
            (rgba[i10 + 2].toInt() and 0xFF) +
            (rgba[i11 + 2].toInt() and 0xFF) + 2) ushr 2
        return (r shl 16) or (g shl 8) or b
    }

    internal fun rgbToY(r: Int, g: Int, b: Int): Byte {
        val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
        return (if (y > 255) 255 else if (y < 0) 0 else y).toByte()
    }

    internal fun rgbToU(r: Int, g: Int, b: Int): Byte {
        val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
        return (if (u > 255) 255 else if (u < 0) 0 else u).toByte()
    }

    internal fun rgbToV(r: Int, g: Int, b: Int): Byte {
        val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
        return (if (v > 255) 255 else if (v < 0) 0 else v).toByte()
    }
}
