package com.oscar.endulink.trail.offline

/**
 * CRC32 compatible 1:1 con btools.util.Crc32 de BRouter para validar cabeceras e índices .rd5.
 */
internal object Rd5Crc32 {
    private val table = IntArray(256) { i ->
        var c = i
        for (k in 0 until 8) {
            c = if ((c and 1) != 0) {
                (c ushr 1) xor 0xEDB88320.toInt()
            } else {
                c ushr 1
            }
        }
        c
    }

    fun crc(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = -1 // 0xFFFFFFFF
        val end = offset + length
        for (j in offset until end) {
            crc = (crc ushr 8) xor table[(crc xor data[j].toInt()) and 0xFF]
        }
        return crc
    }
}

/**
 * Lector big-endian ligero para cabeceras e índices de archivos .rd5.
 */
internal class Rd5ByteReader(
    private val ab: ByteArray,
    private var offset: Int = 0
) {
    fun readByte(): Byte = ab[offset++]

    fun readInt(): Int {
        val i3 = ab[offset++].toInt() and 0xFF
        val i2 = ab[offset++].toInt() and 0xFF
        val i1 = ab[offset++].toInt() and 0xFF
        val i0 = ab[offset++].toInt() and 0xFF
        return (i3 shl 24) or (i2 shl 16) or (i1 shl 8) or i0
    }

    fun readLong(): Long {
        val i7 = (ab[offset++].toInt() and 0xFF).toLong()
        val i6 = (ab[offset++].toInt() and 0xFF).toLong()
        val i5 = (ab[offset++].toInt() and 0xFF).toLong()
        val i4 = (ab[offset++].toInt() and 0xFF).toLong()
        val i3 = (ab[offset++].toInt() and 0xFF).toLong()
        val i2 = (ab[offset++].toInt() and 0xFF).toLong()
        val i1 = (ab[offset++].toInt() and 0xFF).toLong()
        val i0 = (ab[offset++].toInt() and 0xFF).toLong()
        return (i7 shl 56) or (i6 shl 48) or (i5 shl 40) or (i4 shl 32) or
            (i3 shl 24) or (i2 shl 16) or (i1 shl 8) or i0
    }
}

/**
 * Decodificador de flujo de bits compatible 1:1 con btools.util.BitCoderContext + btools.codec.StatCoderContext.
 */
internal class Rd5BitCoder(private var ab: ByteArray) {
    private var idxMax: Int = ab.size - 1
    private var idx: Int = -1
    private var bits: Int = 0
    private var b: Int = 0

    fun reset(bytes: ByteArray = ab) {
        ab = bytes
        idxMax = bytes.size - 1
        idx = -1
        bits = 0
        b = 0
    }

    fun getReadingBitPosition(): Int = (idx shl 3) + 8 - bits

    private fun fillBuffer() {
        while (bits < 24) {
            if (idx++ < idxMax) {
                b = b or ((ab[idx].toInt() and 0xFF) shl bits)
            }
            bits += 8
        }
    }

    fun decodeBit(): Boolean {
        if (bits == 0) {
            bits = 8
            b = if (++idx <= idxMax) ab[idx].toInt() and 0xFF else 0
        }
        val value = (b and 1) != 0
        b = b ushr 1
        bits--
        return value
    }

    fun decodeBounded(max: Int): Int {
        var value = 0
        var im = 1
        while ((value or im) <= max) {
            if (bits == 0) {
                bits = 8
                b = if (++idx <= idxMax) ab[idx].toInt() and 0xFF else 0
            }
            if ((b and 1) != 0) {
                value = value or im
            }
            b = b ushr 1
            bits--
            im = im shl 1
        }
        return value
    }

    fun decodeVarBits2(): Int {
        var range = 0
        while (!decodeBit()) {
            range = 2 * range + 1
        }
        return range + decodeBounded(range)
    }

    fun decodeVarBits(): Int {
        fillBuffer()
        val b12 = b and 0xFFF
        val len = vlLength[b12]
        if (len <= 12) {
            b = b ushr len
            bits -= len
            return vlValues[b12]
        }
        if (len <= 23) {
            val len2 = len shr 1
            b = b ushr (len2 + 1)
            var mask = -1 ushr (32 - len2)
            mask += b and mask
            b = b ushr len2
            bits -= len
            return mask
        }
        if ((b and 0xFFFFFF) != 0) {
            b = b ushr 12
            val len3 = 1 + (vlLength[b and 0xFFF] shr 1)
            b = b ushr len3
            val len2 = 11 + len3
            bits -= len2 + 1
            fillBuffer()
            var mask = -1 ushr (32 - len2)
            mask += b and mask
            b = b ushr len2
            bits -= len2
            return mask
        }
        return decodeVarBits2()
    }

    fun decodeBits(count: Int): Int {
        if (count == 0) return 0
        fillBuffer()
        val mask = -1 ushr (32 - count)
        val value = b and mask
        b = b ushr count
        bits -= count
        return value
    }

    fun decodeBitsReverse(countInit: Int): Int {
        var count = countInit
        fillBuffer()
        var value = 0
        while (count > 8) {
            value = (value shl 8) or reverseByte[b and 0xFF]
            b = b shr 8
            count -= 8
            bits -= 8
            fillBuffer()
        }
        value = (value shl count) or (reverseByte[b and 0xFF] shr (8 - count))
        bits -= count
        b = b shr count
        return value
    }

    fun decodeNoisyNumber(noisyBits: Int): Int {
        val value = decodeBits(noisyBits)
        return value or (decodeVarBits() shl noisyBits)
    }

    fun decodeNoisyDiff(noisyBits: Int): Int {
        var value = 0
        if (noisyBits > 0) {
            value = decodeBits(noisyBits) - (1 shl (noisyBits - 1))
        }
        var val2 = decodeVarBits() shl noisyBits
        if (val2 != 0) {
            if (decodeBit()) {
                val2 = -val2
            }
        }
        return value + val2
    }

    fun decodePredictedValue(predictor: Int): Int {
        var p = if (predictor < 0) -predictor else predictor
        var noisy = 0
        while (p > 1023) {
            noisy++
            p = p shr 1
        }
        return predictor + decodeNoisyDiff(noisy + noisyBitsTable[p])
    }

    fun decodeSortedArray(values: IntArray, offsetInit: Int, subsizeInit: Int, nextBitPos: Int, valueInit: Int) {
        if (subsizeInit == 1) {
            var v = valueInit
            if (nextBitPos >= 0) {
                v = v or decodeBitsReverse(nextBitPos + 1)
            }
            values[offsetInit] = v
            return
        }
        if (nextBitPos < 0) {
            var off = offsetInit
            var rem = subsizeInit
            while (rem-- > 0) {
                values[off++] = valueInit
            }
            return
        }

        val size1 = decodeBounded(subsizeInit)
        val size2 = subsizeInit - size1
        if (size1 > 0) {
            decodeSortedArray(values, offsetInit, size1, nextBitPos - 1, valueInit)
        }
        if (size2 > 0) {
            decodeSortedArray(values, offsetInit + size1, size2, nextBitPos - 1, valueInit or (1 shl nextBitPos))
        }
    }

    // ---- Métodos de codificación (usados también en tests unitarios para generar .rd5 sintéticos) ----

    fun encodeBit(value: Boolean) {
        if (bits > 31) {
            ab[++idx] = (b and 0xFF).toByte()
            b = b ushr 8
            bits -= 8
        }
        if (value) {
            b = b or (1 shl bits)
        }
        bits++
    }

    fun encodeBounded(maxInit: Int, value: Int) {
        var max = maxInit
        var im = 1
        while (im <= max) {
            if ((value and im) != 0) {
                encodeBit(true)
                max -= im
            } else {
                encodeBit(false)
            }
            im = im shl 1
        }
    }

    fun encodeVarBits(valueInit: Int) {
        var value = valueInit
        var range = 0
        while (value > range) {
            encodeBit(false)
            value -= range + 1
            range = 2 * range + 1
        }
        encodeBit(true)
        encodeBounded(range, value)
    }

    fun encodeNoisyNumber(valueInit: Int, noisyBits: Int) {
        var value = valueInit
        if (noisyBits > 0) {
            val mask = -1 ushr (32 - noisyBits)
            encodeBounded(mask, value and mask)
            value = value shr noisyBits
        }
        encodeVarBits(value)
    }

    fun encodeNoisyDiff(valueInit: Int, noisyBits: Int) {
        var value = valueInit
        if (noisyBits > 0) {
            value += 1 shl (noisyBits - 1)
            val mask = -1 ushr (32 - noisyBits)
            encodeBounded(mask, value and mask)
            value = value shr noisyBits
        }
        encodeVarBits(if (value < 0) -value else value)
        if (value != 0) {
            encodeBit(value < 0)
        }
    }

    fun encodePredictedValue(value: Int, predictor: Int) {
        var p = if (predictor < 0) -predictor else predictor
        var noisy = 0
        while (p > 2) {
            noisy++
            p = p shr 1
        }
        encodeNoisyDiff(value - predictor, noisy)
    }

    fun encodeSortedArray(values: IntArray, offset: Int, subsize: Int, nextBitInit: Int, maskInit: Int) {
        var nextBit = nextBitInit
        if (subsize == 1) {
            while (nextBit != 0) {
                encodeBit((values[offset] and nextBit) != 0)
                nextBit = nextBit shr 1
            }
            return
        }
        if (nextBit == 0) return

        val data = maskInit and values[offset]
        val mask = maskInit or nextBit
        var i = offset
        val end = offset + subsize
        while (i < end && (values[i] and mask) == data) {
            i++
        }
        val size1 = i - offset
        val size2 = subsize - size1
        encodeBounded(subsize, size1)
        if (size1 > 0) {
            encodeSortedArray(values, offset, size1, nextBit shr 1, mask)
        }
        if (size2 > 0) {
            encodeSortedArray(values, i, size2, nextBit shr 1, mask)
        }
    }

    fun closeAndGetEncodedLength(): Int {
        while (bits > 7) {
            ab[++idx] = (b and 0xFF).toByte()
            b = b ushr 8
            bits -= 8
        }
        if (bits > 0) {
            ab[++idx] = (b and 0xFF).toByte()
        }
        return idx + 1
    }

    companion object {
        private val vlValues = IntArray(4096)
        private val vlLength = IntArray(4096)
        private val reverseByte = IntArray(256)
        private val noisyBitsTable = IntArray(1024)

        init {
            val bc = Rd5BitCoder(ByteArray(4))
            for (i in 0 until 4096) {
                bc.reset()
                bc.bits = 14
                bc.b = 0x1000 + i
                val b0 = bc.getReadingBitPosition()
                vlValues[i] = bc.decodeVarBits2()
                vlLength[i] = bc.getReadingBitPosition() - b0
            }
            for (i in 0 until 256) {
                var r = 0
                for (bit in 0 until 8) {
                    if ((i and (1 shl bit)) != 0) r = r or (1 shl (7 - bit))
                }
                reverseByte[i] = r
            }
            for (i in 0 until 1024) {
                var p = i
                var n = 0
                while (p > 2) {
                    n++
                    p = p shr 1
                }
                noisyBitsTable[i] = n
            }
        }
    }
}

internal class Rd5NoisyDiffDecoder(private val bc: Rd5BitCoder) {
    private val noisyBits: Int = bc.decodeVarBits()
    fun decodeSignedValue(): Int = bc.decodeNoisyDiff(noisyBits)
}
