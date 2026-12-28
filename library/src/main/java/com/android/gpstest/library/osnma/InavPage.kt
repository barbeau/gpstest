/*
 * Copyright (C) 2026 The GPSTest contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.library.osnma

/**
 * A Galileo E1-B I/NAV nominal page (even + odd page part), as delivered by Android's
 * GnssNavigationMessage for TYPE_GAL_I: 2 x 114 bits (sync and tail removed) packed MSB first
 * into 29 bytes.
 *
 * Layout (bit offsets into the 228 bits):
 * - even part:  0 E/O, 1 page type, 2..113 data k (112 bits)
 * - odd part: 114 E/O, 115 page type, 116..131 data j (16 bits), 132..171 OSNMA (40 bits),
 *   172..193 SAR, 194..195 spare, 196..219 CRC-24Q, 220..227 SSP
 *
 * See the Galileo OS SIS ICD, section 4.3.2.
 */
/**
 * How a platform packs the 228 Galileo E1-B I/NAV page bits into the 29-byte Android
 * `TYPE_GAL_I` message. See [InavLayoutDetector].
 */
enum class InavLayout {
    /** Documented Android layout: 228 page bits starting at bit 0, 4 unused bits at the end */
    STANDARD,

    /** 4 unused bits at the start, 228 page bits shifted by 4 bits (e.g. Pixel 8 Pro) */
    SHIFTED_4,

    /**
     * MediaTek Dimensity 810 (MT6833) HAL byte-packing quirk where bytes 3, 7 and 11 are shifted
     * left by 2 bits, byte 13 holds original byte 15, byte 15 is 0x00 and byte 28 is shifted right
     * by 4 bits. The 14 lost bits are uniquely recovered via CRC-24Q over GF(2)
     * (https://github.com/barbeau/gpstest/issues/910).
     */
    MEDIATEK_RECOVERED
}

class InavPage private constructor(
    private val bits: ByteArray,
    private val layoutValid: Boolean = true
) {

    val isEvenFirst: Boolean get() = Bits.get(bits, 0) == 0 && Bits.get(bits, ODD_START) == 1

    /** 0 = nominal page, 1 = alert page */
    val pageType: Int get() = Bits.get(bits, 1)

    val isNominal: Boolean
        get() = isEvenFirst && pageType == 0 && Bits.get(bits, ODD_START + 1) == 0

    /** The CRC-24Q covers the even part and the odd part up to (excluding) the CRC */
    val crcOk: Boolean
        get() {
            if (!layoutValid) return false
            val computed = Crc24q.compute(bits, 0, CRC_OFFSET)
            val received = Bits.read(bits, CRC_OFFSET, 24).toInt()
            return computed == received
        }

    /** The 128-bit I/NAV word (data k + data j) */
    val word: ByteArray
        get() {
            val w = ByteArray(16)
            Bits.copy(bits, 2, w, 0, 112)
            Bits.copy(bits, ODD_START + 2, w, 112, 16)
            return w
        }

    val wordType: Int get() = Bits.readInt(bits, 2, 6)

    /** The 40-bit OSNMA field: 8 bits HKROOT section followed by 32 bits MACK section */
    val osnma: ByteArray get() = Bits.slice(bits, OSNMA_OFFSET, 40)

    /** True if the OSNMA field is all zeros, meaning this satellite doesn't transmit OSNMA */
    val osnmaEmpty: Boolean
        get() = (0 until 40).all { Bits.get(bits, OSNMA_OFFSET + it) == 0 }

    /**
     * GST at the start of this page, if the word carries a complete time stamp (word types 0 with
     * time field '10', 5, and 6 when the week number is known). Returns null otherwise.
     */
    fun gstFromWord(knownWn: Int?): Gst? {
        val w = word
        return when (Bits.readInt(w, 0, 6)) {
            0 -> if (Bits.readInt(w, 6, 2) == 2) {
                gstOrNull(Bits.readInt(w, 96, 12), Bits.readInt(w, 108, 20))
            } else null
            5 -> gstOrNull(Bits.readInt(w, 73, 12), Bits.readInt(w, 85, 20))
            6 -> if (knownWn != null) gstOrNull(knownWn, Bits.readInt(w, 105, 20)) else null
            else -> null
        }
    }

    private fun gstOrNull(wn: Int, tow: Int): Gst? =
        if (tow < Gst.SECS_IN_WEEK) Gst(wn, tow) else null

    fun toByteArray(): ByteArray = bits.copyOf()

    companion object {
        const val SIZE_BYTES = 29
        private const val ODD_START = 114
        private const val OSNMA_OFFSET = ODD_START + 18
        internal const val CRC_OFFSET = ODD_START + 82

        /** Wraps the 29-byte Android TYPE_GAL_I data. Returns null if the size is wrong. */
        fun fromAndroid(data: ByteArray): InavPage? = fromAndroid(data, 0)

        /**
         * Wraps Android TYPE_GAL_I data whose 228 page bits start [offsetBits] into the data.
         * The documented layout has the 4 unused bits at the end (offset 0), but some devices
         * (seen on a Pixel 8 Pro) put them at the start (offset 4). See [InavLayoutDetector].
         */
        fun fromAndroid(data: ByteArray, offsetBits: Int): InavPage? {
            if (data.size < SIZE_BYTES || offsetBits < 0 || offsetBits > 4) return null
            if (offsetBits == 0) return InavPage(data.copyOf(SIZE_BYTES))
            val out = ByteArray(SIZE_BYTES)
            Bits.copy(data, offsetBits, out, 0, PAGE_BITS)
            return InavPage(out)
        }

        /**
         * Wraps Android TYPE_GAL_I data interpreted with [layout]. Returns null only if [data] is
         * shorter than [SIZE_BYTES]; if a layout-specific recovery fails, returns an [InavPage]
         * whose [crcOk] is false.
         */
        fun fromAndroid(data: ByteArray, layout: InavLayout): InavPage? = when (layout) {
            InavLayout.STANDARD -> fromAndroid(data, 0)
            InavLayout.SHIFTED_4 -> fromAndroid(data, 4)
            InavLayout.MEDIATEK_RECOVERED -> {
                if (data.size < SIZE_BYTES) {
                    null
                } else {
                    MediaTekInavRecovery.recover(data)?.let { InavPage(it) }
                        ?: InavPage(data.copyOf(SIZE_BYTES), layoutValid = false)
                }
            }
        }

        /** Number of page bits (2 x 114) */
        const val PAGE_BITS = 228

        /**
         * Converts a full 240-bit nominal page (2 x 120 bits including tail bits, as used by the
         * GSC OSNMA test vectors) into the Android layout.
         */
        fun fromFullPage(page: ByteArray): InavPage {
            require(page.size >= 30)
            val out = ByteArray(SIZE_BYTES)
            Bits.copy(page, 0, out, 0, 114)
            Bits.copy(page, 120, out, 114, 114)
            return InavPage(out)
        }
    }
}

/**
 * Recovers Galileo I/NAV pages affected by the deterministic MediaTek Dimensity 810 (MT6833) HAL
 * byte-packing corruption (https://github.com/barbeau/gpstest/issues/910):
 * - `hal[3]  = (orig[3] << 2) & 0xFF`  (bits 24..25 lost; low 2 bits are 00)
 * - `hal[7]  = (orig[7] << 2) & 0xFF`  (bits 56..57 lost; low 2 bits are 00)
 * - `hal[11] = (orig[11] << 2) & 0xFF` (bits 88..89 lost; low 2 bits are 00)
 * - `hal[13] = orig[15]`               (bits 104..111 of `orig[13]` lost)
 * - `hal[15] = 0x00`
 * - `hal[28] = (orig[28] ushr 4) & 0x0F` (SSP low nibble placed in low nibble; high nibble is 0)
 *
 * The 24-bit CRC-24Q (bits 196..219) is intact and linear over GF(2). The 24x14 syndrome matrix
 * for the 14 fixed lost bit positions has full rank 14, yielding 14 precomputed inverse masks to
 * reconstruct every lost bit uniquely in O(1) time and 10 null-space parity check masks that
 * preserve 10 bits of residual CRC integrity checking.
 */
internal object MediaTekInavRecovery {
    private val MISSING_BITS = intArrayOf(
        24, 25,
        56, 57,
        88, 89,
        104, 105, 106, 107, 108, 109, 110, 111
    )
    private const val CRC_BITS = 24
    private const val NUM_MISSING = 14

    private val inverseMasks: IntArray
    private val checkMasks: IntArray

    init {
        // Compute the 24-bit CRC-24Q syndrome column for each of the 14 missing bit positions
        val cols = IntArray(NUM_MISSING) { c ->
            val v = ByteArray(InavPage.SIZE_BYTES)
            Bits.set(v, MISSING_BITS[c], 1)
            Crc24q.compute(v, 0, InavPage.CRC_OFFSET)
        }

        // Gauss-Jordan elimination over GF(2) on the 24x14 syndrome matrix augmented with I_24
        val rowMat = IntArray(CRC_BITS) { r ->
            var m = 0
            for (c in 0 until NUM_MISSING) {
                if ((cols[c] ushr r) and 1 != 0) m = m or (1 shl c)
            }
            m
        }
        val rowAug = IntArray(CRC_BITS) { r -> 1 shl r }

        var pivot = 0
        for (c in 0 until NUM_MISSING) {
            var found = -1
            for (r in pivot until CRC_BITS) {
                if ((rowMat[r] ushr c) and 1 != 0) {
                    found = r
                    break
                }
            }
            check(found >= 0) { "CRC-24Q syndrome matrix is rank-deficient at column $c" }
            if (found != pivot) {
                val tmpM = rowMat[pivot]
                rowMat[pivot] = rowMat[found]
                rowMat[found] = tmpM
                val tmpA = rowAug[pivot]
                rowAug[pivot] = rowAug[found]
                rowAug[found] = tmpA
            }
            for (r in 0 until CRC_BITS) {
                if (r != pivot && ((rowMat[r] ushr c) and 1 != 0)) {
                    rowMat[r] = rowMat[r] xor rowMat[pivot]
                    rowAug[r] = rowAug[r] xor rowAug[pivot]
                }
            }
            pivot++
        }

        inverseMasks = IntArray(NUM_MISSING) { c -> rowAug[c] }
        checkMasks = IntArray(CRC_BITS - NUM_MISSING) { r -> rowAug[NUM_MISSING + r] }
    }

    /**
     * Attempts to recover a standard 29-byte Galileo I/NAV page from MediaTek HAL [data].
     * Returns null if the structural byte-packing invariants or residual 10-bit CRC checks fail.
     */
    fun recover(data: ByteArray): ByteArray? {
        if (data.size < InavPage.SIZE_BYTES) return null
        // Verify deterministic zero-bit invariants of the MediaTek HAL packing pattern
        if ((data[3].toInt() and 0x03) != 0 ||
            (data[7].toInt() and 0x03) != 0 ||
            (data[11].toInt() and 0x03) != 0 ||
            data[15].toInt() != 0 ||
            (data[28].toInt() and 0xF0) != 0
        ) {
            return null
        }

        // Undo the deterministic byte shifts and swap, leaving the 14 lost bits cleared to 0
        val out = data.copyOf(InavPage.SIZE_BYTES)
        out[3] = ((data[3].toInt() and 0xFF) ushr 2).toByte()
        out[7] = ((data[7].toInt() and 0xFF) ushr 2).toByte()
        out[11] = ((data[11].toInt() and 0xFF) ushr 2).toByte()
        out[15] = data[13]
        out[13] = 0
        out[28] = ((data[28].toInt() and 0x0F) shl 4).toByte()

        val expectedCrc = Bits.read(out, InavPage.CRC_OFFSET, CRC_BITS).toInt()
        val syndrome = Crc24q.compute(out, 0, InavPage.CRC_OFFSET) xor expectedCrc

        // Verify all 10 null-space parity checks (residual CRC-24Q integrity)
        for (mask in checkMasks) {
            if (((syndrome and mask).countOneBits() and 1) != 0) return null
        }

        // Reconstruct each of the 14 missing bits
        for (i in 0 until NUM_MISSING) {
            if (((syndrome and inverseMasks[i]).countOneBits() and 1) != 0) {
                Bits.set(out, MISSING_BITS[i], 1)
            }
        }
        return out
    }
}

/** CRC-24Q as used by Galileo I/NAV (generator 0x1864CFB, init 0) */
internal object Crc24q {
    private val table = IntArray(256).also { t ->
        for (i in 0 until 256) {
            var crc = i shl 16
            repeat(8) {
                crc = crc shl 1
                if (crc and 0x1000000 != 0) crc = crc xor 0x1864CFB
            }
            t[i] = crc and 0xFFFFFF
        }
    }

    fun compute(data: ByteArray, offsetBits: Int, lengthBits: Int): Int {
        // The CRC is defined over a bit string; left-pad with zeros to a byte boundary, which
        // doesn't change a CRC with zero initial value.
        val pad = (8 - lengthBits % 8) % 8
        val total = lengthBits + pad
        val buf = ByteArray(total / 8)
        Bits.copy(data, offsetBits, buf, pad, lengthBits)
        var crc = 0
        for (b in buf) {
            val index = ((crc ushr 16) xor (b.toInt() and 0xFF)) and 0xFF
            crc = ((crc shl 8) xor table[index]) and 0xFFFFFF
        }
        return crc
    }
}
