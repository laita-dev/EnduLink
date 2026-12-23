package com.oscar.endulink.platform

import android.media.MediaCodecInfo
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AndroidYuvFramePackerTest {

    private fun solidRgba(width: Int, height: Int, r: Int, g: Int, b: Int): ByteArray {
        val out = ByteArray(width * height * 4)
        var i = 0
        while (i < out.size) {
            out[i] = r.toByte()
            out[i + 1] = g.toByte()
            out[i + 2] = b.toByte()
            out[i + 3] = 255.toByte()
            i += 4
        }
        return out
    }

    @Test
    fun `packRgbaIntoYuvPlanes handles Rieju 592x816 with 640 stride and 832 sliceHeight in NV12`() {
        val width = 592
        val height = 816
        val stride = 640
        val sliceHeight = 832
        val totalCapacity = stride * sliceHeight * 3 / 2 // 798,720 bytes

        val backing = ByteBuffer.allocate(totalCapacity)
        // Simula MediaImage estándar de AOSP para NV12 (pixelStride=2, U en uvStart, V en uvStart+1)
        val yBuf = backing.duplicate().apply { position(0) }.slice()
        val uvStart = stride * sliceHeight
        val uBuf = backing.duplicate().apply { position(uvStart) }.slice()
        val vBuf = backing.duplicate().apply { position(uvStart + 1) }.slice()

        val yPlane = YuvPlaneTarget(yBuf, rowStride = stride, pixelStride = 1)
        val uPlane = YuvPlaneTarget(uBuf, rowStride = stride, pixelStride = 2)
        val vPlane = YuvPlaneTarget(vBuf, rowStride = stride, pixelStride = 2)

        // Color gris cálido de mapa OSM (240, 236, 224)
        val rgba = solidRgba(width, height, 240, 236, 224)
        val expectedY = AndroidYuvFramePacker.rgbToY(240, 236, 224)
        val expectedU = AndroidYuvFramePacker.rgbToU(240, 236, 224)
        val expectedV = AndroidYuvFramePacker.rgbToV(240, 236, 224)

        AndroidYuvFramePacker.packRgbaIntoYuvPlanes(
            rgba = rgba,
            width = width,
            height = height,
            yPlane = yPlane,
            uPlane = uPlane,
            vPlane = vPlane
        )

        // Verificar primera y última fila útil de Y respetando stride=640
        assertEquals(expectedY, backing.get(0))
        assertEquals(expectedY, backing.get(width - 1))
        assertEquals(expectedY, backing.get((height - 1) * stride))
        assertEquals(expectedY, backing.get((height - 1) * stride + width - 1))

        // Verificar que la última fila útil de UV (cy = 407) NO se quedó a 0 (sin franja verde inferior)
        val lastUvRowOffset = uvStart + (height / 2 - 1) * stride
        val lastU = backing.get(lastUvRowOffset + (width / 2 - 1) * 2)
        val lastV = backing.get(lastUvRowOffset + (width / 2 - 1) * 2 + 1)
        assertEquals(expectedU, lastU)
        assertEquals(expectedV, lastV)
        assertNotEquals(0.toByte(), lastU)
        assertNotEquals(0.toByte(), lastV)

        // Verificar que queueSize llega hasta el último píxel útil de UV (640*832 + 407*640 + 592 = 793.552 <= cap)
        val queueSize = AndroidYuvFramePacker.computeInputImageQueueSize(
            width = width,
            height = height,
            inputFormatStride = stride,
            inputFormatSliceHeight = sliceHeight,
            yPlane = yPlane,
            uPlane = uPlane,
            vPlane = vPlane
        )
        assertEquals(stride * sliceHeight + (height / 2 - 1) * stride + width, queueSize)
        assertTrue(queueSize <= totalCapacity)
    }

    @Test
    fun `computeInputImageQueueSize matches exact c2 exynos 783312 byte capacity for 592x816 stride 640`() {
        // Caso real reportado en Issue #17: c2.exynos.h264.encoder en Rieju 307R 2027
        val width = 592
        val height = 816
        val stride = 640
        val sliceHeight = 816
        val exynosCap = 783_312 // 640*816 + 407*640 + 592 (48 bytes menos que 640*816*3/2 = 783.360)

        // 1) MediaImage estándar (planes[0] cubre todo el buffer de 783.312 bytes)
        val backing = ByteBuffer.allocate(exynosCap)
        val uvStart = stride * sliceHeight
        val yBufFull = backing.duplicate().apply { position(0) }.slice()
        val uBuf = backing.duplicate().apply { position(uvStart) }.slice()
        val vBuf = backing.duplicate().apply { position(uvStart + 1) }.slice()

        val yPlaneFull = YuvPlaneTarget(yBufFull, rowStride = stride, pixelStride = 1)
        val uPlane = YuvPlaneTarget(uBuf, rowStride = stride, pixelStride = 2)
        val vPlane = YuvPlaneTarget(vBuf, rowStride = stride, pixelStride = 2)

        val rgba = solidRgba(width, height, 235, 230, 215)
        AndroidYuvFramePacker.packRgbaIntoYuvPlanes(rgba, width, height, yPlaneFull, uPlane, vPlane)

        val queueSizeFull = AndroidYuvFramePacker.computeInputImageQueueSize(
            width = width,
            height = height,
            inputFormatStride = stride,
            inputFormatSliceHeight = sliceHeight,
            yPlane = yPlaneFull,
            uPlane = uPlane,
            vPlane = vPlane
        )
        assertEquals(exynosCap, queueSizeFull)

        // 2) MediaImage2 recortado (planes[0] limitado solo al plano Y = 522.192 bytes)
        val yNarrowCap = (height - 1) * stride + width
        val yBufNarrow = backing.duplicate().apply { position(0); limit(yNarrowCap) }.slice()
        val yPlaneNarrow = YuvPlaneTarget(yBufNarrow, rowStride = stride, pixelStride = 1)

        val queueSizeNarrow = AndroidYuvFramePacker.computeInputImageQueueSize(
            width = width,
            height = height,
            inputFormatStride = stride,
            inputFormatSliceHeight = sliceHeight,
            yPlane = yPlaneNarrow,
            uPlane = uPlane,
            vPlane = vPlane
        )
        assertEquals(exynosCap, queueSizeNarrow)
    }

    @Test
    fun `parseCapacityFromCodecError extracts real capacity from CCodecBufferChannel error`() {
        val issue17Error =
            "buffer offset and size goes beyond the capacity: offset=0, size=783360, cap=783312"
        assertEquals(783_312, AndroidYuvFramePacker.parseCapacityFromCodecError(issue17Error))
        assertEquals(null, AndroidYuvFramePacker.parseCapacityFromCodecError("generic codec error"))
        assertEquals(null, AndroidYuvFramePacker.parseCapacityFromCodecError(null))
    }

    @Test
    fun `packRgbaIntoYuvPlanes handles NV21 where V precedes U`() {
        val width = 16
        val height = 16
        val stride = 32
        val sliceHeight = 16
        val backing = ByteBuffer.allocate(stride * sliceHeight * 3 / 2)

        val yBuf = backing.duplicate().apply { position(0) }.slice()
        val uvStart = stride * sliceHeight
        // En NV21, V está en offset 0 y U en offset +1
        val vBuf = backing.duplicate().apply { position(uvStart) }.slice()
        val uBuf = backing.duplicate().apply { position(uvStart + 1) }.slice()

        val rgba = solidRgba(width, height, 200, 50, 30)
        val expectedU = AndroidYuvFramePacker.rgbToU(200, 50, 30)
        val expectedV = AndroidYuvFramePacker.rgbToV(200, 50, 30)

        AndroidYuvFramePacker.packRgbaIntoYuvPlanes(
            rgba = rgba,
            width = width,
            height = height,
            yPlane = YuvPlaneTarget(yBuf, stride, 1),
            uPlane = YuvPlaneTarget(uBuf, stride, 2),
            vPlane = YuvPlaneTarget(vBuf, stride, 2)
        )

        assertEquals(expectedV, backing.get(uvStart))
        assertEquals(expectedU, backing.get(uvStart + 1))
    }

    @Test
    fun `packRgbaIntoYuvPlanes handles planar I420 with padded rowStride`() {
        val width = 16
        val height = 16
        val stride = 32
        val sliceHeight = 20
        val uvStride = 16
        val uvRows = sliceHeight / 2
        val backing = ByteBuffer.allocate(stride * sliceHeight + 2 * uvStride * uvRows)

        val yBuf = backing.duplicate().apply { position(0) }.slice()
        val uStart = stride * sliceHeight
        val vStart = uStart + uvStride * uvRows
        val uBuf = backing.duplicate().apply { position(uStart) }.slice()
        val vBuf = backing.duplicate().apply { position(vStart) }.slice()

        val rgba = solidRgba(width, height, 30, 140, 240)
        val expectedY = AndroidYuvFramePacker.rgbToY(30, 140, 240)
        val expectedU = AndroidYuvFramePacker.rgbToU(30, 140, 240)
        val expectedV = AndroidYuvFramePacker.rgbToV(30, 140, 240)

        val yPlane = YuvPlaneTarget(yBuf, stride, 1)
        val uPlane = YuvPlaneTarget(uBuf, uvStride, 1)
        val vPlane = YuvPlaneTarget(vBuf, uvStride, 1)

        AndroidYuvFramePacker.packRgbaIntoYuvPlanes(
            rgba = rgba,
            width = width,
            height = height,
            yPlane = yPlane,
            uPlane = uPlane,
            vPlane = vPlane
        )

        assertEquals(expectedY, backing.get((height - 1) * stride + width - 1))
        assertEquals(expectedU, backing.get(uStart + (height / 2 - 1) * uvStride + (width / 2 - 1)))
        assertEquals(expectedV, backing.get(vStart + (height / 2 - 1) * uvStride + (width / 2 - 1)))

        val queueSize = AndroidYuvFramePacker.computeInputImageQueueSize(
            width = width,
            height = height,
            inputFormatStride = 0, // Incluso si inputFormat omite stride/sliceHeight, debe inferirlo del Image
            inputFormatSliceHeight = 0,
            yPlane = yPlane,
            uPlane = uPlane,
            vPlane = vPlane
        )
        val expectedExactPlanar = stride * sliceHeight + uvStride * uvRows + (height / 2 - 1) * uvStride + (width / 2)
        assertEquals(expectedExactPlanar, queueSize)
    }

    @Test
    fun `packRgbaIntoByteBuffer pads NV12 and fills neutral chroma in unused padding`() {
        val width = 16
        val height = 16
        val stride = 32
        val sliceHeight = 20
        val expectedBytes = stride * sliceHeight * 3 / 2
        val target = ByteBuffer.allocate(expectedBytes)

        val rgba = solidRgba(width, height, 250, 250, 250)
        val written = AndroidYuvFramePacker.packRgbaIntoByteBuffer(
            rgba = rgba,
            target = target,
            width = width,
            height = height,
            stride = stride,
            sliceHeight = sliceHeight,
            layout = YuvBufferLayout.SEMI_PLANAR_NV12
        )

        assertEquals(expectedBytes, written)
        // Padding horizontal de Y -> 16 (negro)
        assertEquals(16.toByte(), target.get(width))
        // Padding vertical de Y -> 16 (negro)
        assertEquals(16.toByte(), target.get(height * stride))
        // Padding vertical de UV -> 128 (gris neutro, nunca 0 verde)
        val uvPaddingOffset = stride * sliceHeight + (height / 2) * stride
        assertEquals(128.toByte(), target.get(uvPaddingOffset))
        assertEquals(128.toByte(), target.get(uvPaddingOffset + 1))
    }

    @Test
    fun `packRgbaIntoByteBuffer pads planar I420 properly`() {
        val width = 16
        val height = 16
        val stride = 32
        val sliceHeight = 20
        val uvStride = stride / 2
        val uvRows = sliceHeight / 2
        val expectedBytes = stride * sliceHeight + 2 * uvStride * uvRows
        val target = ByteBuffer.allocate(expectedBytes)

        val rgba = solidRgba(width, height, 10, 132, 255)
        val expectedU = AndroidYuvFramePacker.rgbToU(10, 132, 255)
        val expectedV = AndroidYuvFramePacker.rgbToV(10, 132, 255)

        val written = AndroidYuvFramePacker.packRgbaIntoByteBuffer(
            rgba = rgba,
            target = target,
            width = width,
            height = height,
            stride = stride,
            sliceHeight = sliceHeight,
            layout = YuvBufferLayout.PLANAR_I420
        )

        assertEquals(expectedBytes, written)
        val uStart = stride * sliceHeight
        val vStart = uStart + uvStride * uvRows
        assertEquals(expectedU, target.get(uStart))
        assertEquals(expectedV, target.get(vStart))
        assertEquals(128.toByte(), target.get(uStart + width / 2))
        assertEquals(128.toByte(), target.get(vStart + width / 2))
    }

    @Test
    fun `pickBestYuvColorFormat prefers YUV420Flexible over SemiPlanar and Planar`() {
        val allSupported = intArrayOf(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        )
        assertEquals(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            AndroidYuvFramePacker.pickBestYuvColorFormat(allSupported)
        )

        val planarOnly = intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar)
        assertEquals(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
            AndroidYuvFramePacker.pickBestYuvColorFormat(planarOnly)
        )
        assertEquals(
            YuvBufferLayout.PLANAR_I420,
            AndroidYuvFramePacker.resolveYuvBufferLayout(
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
                planarOnly
            )
        )
    }

    @Test
    fun `prependSpsPpsIfMissing avoids duplicating headers already inline`() {
        val spsPps = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0, 0, 0, 1, 0x68, 0x11)
        val rawIdr = byteArrayOf(0, 0, 0, 1, 0x65, 0x88.toByte())
        val inlineIdr = spsPps + rawIdr

        assertContentEquals(spsPps + rawIdr, AndroidYuvFramePacker.prependSpsPpsIfMissing(spsPps, rawIdr, true))
        assertContentEquals(inlineIdr, AndroidYuvFramePacker.prependSpsPpsIfMissing(spsPps, inlineIdr, true))
        assertContentEquals(rawIdr, AndroidYuvFramePacker.prependSpsPpsIfMissing(spsPps, rawIdr, false))
    }

    @Test
    fun `extractCsdBytes concatenates csd-0 and csd-1 without mutating positions`() {
        val csd0 = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x67, 0x42))
        val csd1 = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x68, 0x11))
        val extracted = AndroidYuvFramePacker.extractCsdBytes(csd0, csd1)
        assertTrue(extracted != null)
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0, 0, 0, 1, 0x68, 0x11), extracted)
        assertEquals(0, csd0.position())
        assertEquals(0, csd1.position())
    }
}
