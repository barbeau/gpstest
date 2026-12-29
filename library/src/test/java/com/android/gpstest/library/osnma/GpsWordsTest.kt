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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** One GPS subframe from each phone, in the three ways the words are delivered */
class GpsWordsTest {

    private fun words(hex: String): ByteArray {
        val out = ByteArray(40)
        hex.split(' ').forEachIndexed { i, w ->
            val v = w.toLong(16)
            for (k in 0 until 4) out[i * 4 + k] = (v shr (24 - 8 * k)).toByte()
        }
        return out
    }

    @Test
    fun parityOk_onlyInTheFormatOfThePhone() {
        for ((format, message) in MESSAGES) {
            val fits = GpsWords.Format.entries.filter { GpsWords.parityOk(words(message), it) }
            assertEquals(listOf(format), fits)
        }
    }

    /** Any single wrong bit from the second word on is noticed */
    @Test
    fun parityOk_wrongBits() {
        for ((format, message) in MESSAGES) {
            val data = words(message)
            for (bit in 32 until 320) {
                if (bit % 32 < 2) continue
                val damaged = data.copyOf()
                damaged[bit / 8] = (damaged[bit / 8].toInt() xor (0x80 shr (bit % 8))).toByte()
                assertFalse("$format bit $bit", GpsWords.parityOk(damaged, format))
            }
        }
        assertFalse(GpsWords.parityOk(ByteArray(39), GpsWords.Format.AS_SENT))
    }

    private companion object {
        val MESSAGES = mapOf(
            GpsWords.Format.AS_SENT to
                "22c18b37 ddfd7584 0c41d82e 8c4d115e 99a366eb " +
                "fe68be39 446d925c 0606285a 838bdcf9 661260cc",
            GpsWords.Format.DATA_RESTORED to
                "22c18b37 229baa54 127e80bc 0e3cf33d 11a639fd " +
                "3ebb4109 0d1570cf 03e2a879 033d5b25 1a5e1fc0",
            GpsWords.Format.WORD_INVERTED to
                "22c18a3c 2f048a98 17833877 0a73dbef 0919c4b8 " +
                "02cd00aa 01ebad9e 0357a857 0393e1e8 23989f3f"
        )
    }
}
