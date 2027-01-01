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
 * The parity check of a GPS L1 C/A (LNAV) subframe (IS-GPS-200 section 20.3.5). Android delivers
 * a subframe as 10 words of 30 bits, each in the last 30 bits of 4 bytes.
 */
internal object GpsWords {

    /**
     * The satellite inverts the 24 data bits of a word if the previous word ended with a 1.
     * Phones differ in what they make of that; seen in recorded logs:
     */
    enum class Format {
        /** As sent (Pixel 10 Pro XL) */
        AS_SENT,

        /** Data bits turned back, parity bits as sent (Pixel 11 Pro) */
        DATA_RESTORED,

        /** The whole word turned over together with its parity bits (Pixel 8 Pro) */
        WORD_INVERTED
    }

    const val WORDS = 10

    // Data bits each parity bit covers, incl. the last two bits of the previous word
    private val PARITY_MASKS = intArrayOf(
        0xBB1F3480.toInt(), 0x5D8F9A40, 0xAEC7CD00.toInt(), 0x5763E680, 0x6BB1F340,
        0x8B7A89C0.toInt()
    )

    /** Whether the parity of words 2 to 10 of a [message] is right if it's in this [format] */
    fun parityOk(message: ByteArray, format: Format): Boolean {
        if (message.size < WORDS * 4) return false
        // Last two bits of the previous word, which the parity of a word includes
        var previous = 0
        for (w in 0 until WORDS) {
            val raw = Bits.readInt(message, w * 32 + 2, 30)
            var word = (previous shl 30) or raw
            if (format == Format.AS_SENT && previous and 1 == 1) word = word xor 0x3FFFFFC0
            var parity = 0
            for (mask in PARITY_MASKS) {
                parity = (parity shl 1) or (Integer.bitCount(word and mask) and 1)
            }
            // Not the first word: some phones deliver it with a wrong parity for some satellites
            if (w > 0 && parity != raw and 0x3F) return false
            previous = if (format == Format.WORD_INVERTED) {
                // What the next word needs is only whether the last two bits differ, which stays
                // the same when a word is inverted
                ((raw ushr 1) xor raw and 1) shl 1
            } else {
                raw and 3
            }
        }
        return true
    }
}
