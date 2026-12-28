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
 * Works out how the 228 I/NAV page bits are packed into the 29 bytes Android delivers.
 *
 * The Android documentation puts them at the start, with the 4 unused bits at the end. Known
 * device quirks handled here:
 * - Pixel 8 Pro (Android 17) puts the 4 unused bits at the start instead (4-bit shift), reported
 *   as https://issuetracker.google.com/issues/580675649.
 * - MediaTek Dimensity 810 (MT6833, e.g. POCO M4 Pro 5G) deterministically shifts bytes 3, 7, 11
 *   left by 2 bits, places original byte 15 into byte 13, zeroes byte 15, and shifts byte 28 right
 *   by 4 bits; the 14 lost bits are uniquely recovered via CRC-24Q over GF(2), reported as
 *   https://github.com/barbeau/gpstest/issues/910.
 *
 * Each message is checked against the direct layouts first (documented and 4-bit shifted) and, if
 * neither passes the CRC, against the MediaTek CRC-recovered layout. A layout is adopted once
 * several pages pass the CRC with it and none with the others. Until then, the layout under which
 * a page passes the CRC is used for that page.
 */
class InavLayoutDetector {

    private val passes = IntArray(InavLayout.entries.size)

    /** The layout in use, or null while still undecided */
    var layout: InavLayout? = null
        private set

    /**
     * The bit offset in use (0 or 4), or null while undecided or when using a non-offset layout
     * such as [InavLayout.REPACKED_CRC_RECOVERED].
     */
    val offsetBits: Int?
        get() = when (layout) {
            InavLayout.STANDARD -> 0
            InavLayout.SHIFTED_4 -> 4
            else -> null
        }

    /** Returns the page read with the best layout for this message */
    fun read(data: ByteArray): InavPage? {
        layout?.let { return InavPage.fromAndroid(data, it) }

        val standard = InavPage.fromAndroid(data, InavLayout.STANDARD) ?: return null
        val shifted = InavPage.fromAndroid(data, InavLayout.SHIFTED_4) ?: return null

        val standardOk = standard.isNominal && standard.crcOk
        val shiftedOk = shifted.isNominal && shifted.crcOk
        if (standardOk != shiftedOk) {
            val chosen = if (standardOk) InavLayout.STANDARD else InavLayout.SHIFTED_4
            recordPass(chosen)
            return if (standardOk) standard else shifted
        }

        if (!standardOk) {
            val recovered = InavPage.fromAndroid(data, InavLayout.REPACKED_CRC_RECOVERED)
            if (recovered != null && recovered.isNominal && recovered.crcOk) {
                recordPass(InavLayout.REPACKED_CRC_RECOVERED)
                return recovered
            }
        }

        // Undecided and the CRC fails with all layouts: use the documented layout (rejected by CRC)
        return standard
    }

    private fun recordPass(chosen: InavLayout) {
        val i = chosen.ordinal
        passes[i]++
        if (passes[i] >= ADOPT_AFTER && passes.indices.all { it == i || passes[it] == 0 }) {
            layout = chosen
        }
    }

    fun reset() {
        passes.fill(0)
        layout = null
    }

    companion object {
        private const val ADOPT_AFTER = 5
    }
}
