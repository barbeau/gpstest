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
 * Recovers Galileo E1-B I/NAV pages affected by deterministic HAL subword/byte-packing corruption
 * (observed on MediaTek Dimensity 810 / MT6833 devices,
 * https://github.com/barbeau/gpstest/issues/910):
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
 * preserve 10 bits of residual CRC integrity checking, supplemented by structural zero-bit and
 * Galileo Secondary Synchronization Pattern (SSP) validation.
 */
internal object InavCrcRecovery {
    private val MISSING_BITS = intArrayOf(
        24, 25,
        56, 57,
        88, 89,
        104, 105, 106, 107, 108, 109, 110, 111
    )
    private const val CRC_BITS = 24
    private const val NUM_MISSING = 14
    private const val DUMMY_WORD_TYPE = 63

    // Galileo OS SIS ICD section 4.3.2.3.5 (Table 40): E1-B Secondary Synchronization Patterns
    private const val SSP_1 = 0x04
    private const val SSP_2 = 0x2B
    private const val SSP_3 = 0x2F
    // Transmitted when SSP is not provided (e.g. IOV and eccentric-orbit satellites)
    private const val SSP_NOT_AVAILABLE = 0xFD
    // Alternating tail/SSP fill used on dummy pages (word type 63)
    private const val SSP_DUMMY = 0x55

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
     * Attempts to recover a standard 29-byte Galileo I/NAV page from repacked HAL [data].
     * Returns null if the structural byte-packing invariants, SSP, or residual 10-bit CRC checks
     * fail.
     */
    fun recover(data: ByteArray): ByteArray? {
        if (data.size < InavPage.SIZE_BYTES) return null
        // Verify deterministic zero-bit invariants of the repacked HAL layout
        if ((data[3].toInt() and 0x03) != 0 ||
            (data[7].toInt() and 0x03) != 0 ||
            (data[11].toInt() and 0x03) != 0 ||
            data[15].toInt() != 0 ||
            (data[28].toInt() and 0xF0) != 0
        ) {
            return null
        }

        // Verify the reconstructed 8-bit SSP (bits 220..227) before running CRC recovery.
        // Byte 0 (carrying wordType in bits 2..7) and byte 27's low nibble are untouched.
        val ssp = ((data[27].toInt() and 0x0F) shl 4) or (data[28].toInt() and 0x0F)
        val wordType = Bits.readInt(data, 2, 6)
        if (!isValidSsp(ssp, wordType)) return null

        // Undo the deterministic byte shifts and swap, leaving the 14 lost bits cleared to 0
        val out = data.copyOf(InavPage.SIZE_BYTES)
        out[3] = ((data[3].toInt() and 0xFF) ushr 2).toByte()
        out[7] = ((data[7].toInt() and 0xFF) ushr 2).toByte()
        out[11] = ((data[11].toInt() and 0xFF) ushr 2).toByte()
        out[15] = data[13]
        out[13] = 0
        out[28] = ((data[28].toInt() and 0x0F) shl 4).toByte()

        val expectedCrc = Bits.readInt(out, InavPage.CRC_OFFSET, CRC_BITS)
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

    internal fun isValidSsp(ssp: Int, wordType: Int): Boolean =
        ssp == SSP_1 || ssp == SSP_2 || ssp == SSP_3 || ssp == SSP_NOT_AVAILABLE ||
                (wordType == DUMMY_WORD_TYPE && ssp == SSP_DUMMY)
}
